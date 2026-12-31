package zes.grh.core.icon

import androidx.annotation.RequiresApi
import kotlinx.coroutines.isActive
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.*

internal fun keyId(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal fun writeBitmap(file: File, image: Bitmap) {
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val output = atomic.startWrite()
    try {
        check(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        atomic.finishWrite(output)
    } catch (ex: Throwable) {
        atomic.failWrite(output)
        throw ex
    }
}

/** Two passes keep the full resolution source out of the Java heap. */
internal fun sampled(maxSide: Int, open: () -> InputStream?): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    open()?.use { BitmapFactory.decodeStream(it, null, opts) }
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    val side = max(opts.outWidth, opts.outHeight)
    while (side / opts.inSampleSize > maxSide) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    opts.inPreferredConfig = Bitmap.Config.ARGB_8888
    return open()?.use { BitmapFactory.decodeStream(it, null, opts) }
}

internal data class IconOptions(
    val pack: String, val uniform: Boolean, val shape: Int, val corner: Int,
    val zoom: Int, val adapt: Boolean
) {
    companion object {
        fun read(p: SharedPreferences) = IconOptions(
            p.getString("visual.pack", "").orEmpty(), p.getBoolean("visual.uniform", false),
            p.getInt("visual.shape", 0).coerceIn(0, 4), p.getInt("visual.corner", zes.grh.garaho.FactoryDefaults.ICON_CORNER_PCT).coerceIn(0, 50),
            p.getInt("visual.zoom", 100).coerceIn(50, 140), p.getBoolean("visual.tint", false)
        )
    }
}

internal class IconStore(
    private val context: Context, private val prefs: SharedPreferences, private val scope: CoroutineScope,
    private val changed: () -> Unit
) {
    private val bytes = (Runtime.getRuntime().maxMemory() / 8).coerceIn(3L shl 20, 18L shl 20).toInt()
    // A full 15×15 page plus adjacent tiles must fit even when the heap is small.
    private val side = sqrt(bytes / 4.0 / 256).toInt().coerceIn(48, 160)
    private var generation = 0
    private val componentVersions = HashMap<String, Long>()
    private val failed = HashSet<ComponentName>()
    private val pending = HashMap<ComponentName, Job>()
    private val gate = Semaphore(2)
    private var options = IconOptions.read(prefs)
    // Lazy is shared only within the current generation. Its first evaluation is on IO,
    // never in get() or clear(), even when two icon requests arrive together.
    private fun selection(pkg: String) = lazy { IconPack.open(context, pkg) }
    private var pack = selection(options.pack)
    private var sweepCount = 0
    private val dir by lazy { AppIconCache.diskDir(context) }

    private fun componentKey(component: ComponentName): String = component.flattenToString()

    /** Complete style/format signature; changing any axis produces a distinct cache key. */
    private fun styleKey(): String =
        "${options.pack}|${options.uniform}|${options.shape}|${options.corner}|${options.zoom}|" +
            "${options.adapt}|$side|${Build.VERSION.SDK_INT}"

    private fun memoryKey(component: ComponentName): String = AppIconCache.memoryKey(
        componentKey(component),
        styleKey(),
        generation,
        componentVersions[componentKey(component)] ?: 0L,
        custom(component).lastModified(),
        side
    )

    fun clear() {
        main.removeCallbacks(drain)
        requests.fill(null)
        queued=0
        options = IconOptions.read(prefs)
        pending.values.forEach { it.cancel() }
        pending.clear()
        failed.clear()
        pack = selection(options.pack)
        generation++
        componentVersions.clear()
        AppIconCache.clearMemory()
    }

    /** Full invalidation for icon-pack/shape/tint switches: RAM + stale disk files. */
    fun invalidateAll() {
        clear()
        AppIconCache.clearDisk(dir)
    }

    /** Target one package (install/update/remove): only its RAM + disk entries are dropped. */
    fun invalidatePackage(packageName: String) {
        val comps = HashSet<ComponentName>()
        pending.keys.forEach { if (it.packageName == packageName) comps.add(it) }
        failed.forEach { if (it.packageName == packageName) comps.add(it) }
        for (i in 0 until queued) requests[i]?.let { if (it.packageName == packageName) comps.add(it) }
        for (c in comps) {
            pending.remove(c)?.cancel()
            failed.remove(c)
            componentVersions[componentKey(c)] = (componentVersions[componentKey(c)] ?: 0L) + 1L
        }
        AppIconCache.invalidateComponentMemory("$packageName/")
        AppIconCache.deletePackageDisk(dir, packageName)
        changed()
    }

    /** Gentle low-priority pre-warm: fills RAM for a page/launcher before the user sees it. */
    fun prewarm(components: List<ComponentName>) {
        for (c in components) {
            if (AppIconCache.getMemory(memoryKey(c)) != null) continue
            if (c in pending || c in failed) continue
            get(c)
        }
    }

    /** RUNNING_LOW: keep the hotter half of the RAM cache; disk stays untouched. */
    fun trimToHalf() = AppIconCache.trimToHalf()

    /** RUNNING_CRITICAL / onLowMemory: drop RAM only; reopening restores from disk instantly. */
    fun clearMemoryCache() = AppIconCache.clearMemory()

    /** Sample the active pack or replacement icon. Ignore transparent margins and downweight white plates. */
    suspend fun colorGroup(c:ComponentName):Int {
        val image=AppIconCache.getMemory(memoryKey(c)) ?:
            gate.withPermit { runCatching { load(c,options,pack) }.getOrNull() } ?: return 7
        // Coarse index: 6 hue groups of 60° plus dark and gray/white/other-neutral.
        val bins=FloatArray(8)
        val hsv=FloatArray(3)
        for(y in 0 until image.height step max(1,image.height/20)) {
            for(x in 0 until image.width step max(1,image.width/20)) {
                val color=image.getPixel(x,y)
                if(Color.alpha(color)<96) continue
                Color.colorToHSV(color,hsv)
                if(hsv[1]<.17f || hsv[2]<.15f) {
                    val group=if(hsv[2]<.32f)6 else 7
                    bins[group]+=.24f
                } else bins[((hsv[0]+30f)/60f).toInt()%6]+=.5f+hsv[1]
            }
        }
        return bins.indices.maxByOrNull { bins[it] } ?: 7
    }

    private val requests = arrayOfNulls<ComponentName>(256)
    private var queued = 0
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val drain = Runnable {
        val count = queued
        queued = 0
        for (i in 0 until count) {
            val item = requests[i]
            requests[i] = null
            if (item != null && scope.isActive && item !in pending && item !in failed &&
                AppIconCache.getMemory(memoryKey(item)) == null) startLoad(item)
        }
    }

    fun get(component: ComponentName): Bitmap? {
        AppIconCache.getMemory(memoryKey(component))?.let { return it }
        if (component in pending || component in failed) return null
        for (i in 0 until queued) if(requests[i]==component) return null
        if (queued < requests.size) {
            requests[queued++] = component
            if (queued==1) main.post(drain)
        }
        return null
    }

    private fun startLoad(component:ComponentName) {
        val opt = options
        val selectedPack = pack
        val keyAtStart = memoryKey(component)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val image = withContext(Dispatchers.IO) {
                gate.withPermit { runCatching { load(component, opt, selectedPack) }.getOrNull() }
            }
            pending.remove(component)
            if (image != null) {
                // Strict generation/version verification: a slow load that raced with
                // invalidation can never repopulate a stale cache slot.
                if (keyAtStart == memoryKey(component)) AppIconCache.putMemory(keyAtStart, image)
            } else failed.add(component)
            changed()
        }
        pending[component] = job
        job.start()
    }

    private fun custom(component: ComponentName) = File(context.filesDir, "icons/" + keyId(component.flattenToString()) + ".png")
    /** Synthetic component keys let the settings & drawer glyphs reuse the same custom-icon pipeline. */
    private val gear = ComponentName("zes.grh.glyph", "settings")
    private val drawer = ComponentName("zes.grh.glyph", "drawer")
    fun glyphComponent(id: String) = if (id=="settings") gear else drawer
    fun glyph(id: String): Bitmap? {
        val component = glyphComponent(id)
        return get(component)
    }
    fun importGlyph(id: String, uri: Uri) = importFile(glyphComponent(id), uri)
    fun resetGlyph(id: String) = reset(glyphComponent(id))
    fun reset(component: ComponentName) {
        custom(component).delete()
    }

    fun importFile(component: ComponentName, uri: Uri) {
        val resolver = context.contentResolver
        fun open() = resolver.openInputStream(uri)
        val isIco = open()?.use { it.read() == 0 && it.read() == 0 && it.read() == 1 && it.read() == 0 } == true
        val decoded = if (isIco) {
            val bytes = requireNotNull(open()).use { stream ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16384)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    require(buffer.size() + n <= 8 * 1024 * 1024)
                    buffer.write(chunk, 0, n)
                }
                buffer.toByteArray()
            }
            IcoDecoder.decode(bytes)
        } else sampled(512, ::open)
        val image = requireNotNull(decoded)
        try {
            writeBitmap(custom(component), image)
        } finally {
            image.recycle()
        }
    }

    fun set(component: ComponentName, drawable: Drawable) {
        val bitmap = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), drawable, 1f)
        writeBitmap(custom(component), bitmap)
    }

    private fun stamp(pkg: String): Long = if (pkg.isEmpty()) 0L else
        runCatching { context.packageManager.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0)

    private fun load(c: ComponentName, opt: IconOptions, selectedPack: Lazy<IconPack?>): Bitmap? {
        val custom = custom(c)
        val user = if (custom.exists()) sampled(512) { custom.inputStream() } else null
        if (user==null && c.packageName=="zes.grh.glyph") return null
        val disk = if (user != null) null else {
            val signature = "$c|$opt|$side|${stamp(c.packageName)}|${stamp(opt.pack)}|${Build.VERSION.SDK_INT}"
            AppIconCache.diskFile(dir, c.flattenToString(), c.packageName, signature)
        }
        if (disk != null) AppIconCache.readDisk(disk)?.let { return it }

        val selected = if (opt.pack.isEmpty() || user != null) null else selectedPack.value
        val exact = selected?.drawable(selected.match(c))
        val source = when {
            user != null -> android.graphics.drawable.BitmapDrawable(context.resources, user)
            exact != null -> exact
            else -> context.packageManager.getActivityIcon(c)
        }.mutate()

        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val out = Canvas(bitmap)
        val shape = if (opt.uniform) outline(opt) else null
        val layer = if (shape == null) null else Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = if (layer == null) out else Canvas(layer)
        val usingLayers = selected != null && exact == null &&
            (selected.backs.isNotEmpty() || selected.mask.isNotBlank() || selected.upon.isNotBlank() || selected.scale != 1f)
        val zoom = if (opt.uniform) opt.zoom / 100f else 1f
        if (opt.uniform) {
            val plate = if (opt.adapt) tint(source) else Color.WHITE
            canvas.drawColor(plate)
        }
        when {
            usingLayers -> {
                if (selected.backs.isNotEmpty()) {
                    val idx = (c.hashCode() and Int.MAX_VALUE) % selected.backs.size
                    selected.drawable(selected.backs[idx])?.let { draw(canvas, it, 1f) }
                }
                val base = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                draw(Canvas(base), source, selected.scale * zoom)
                selected.drawable(selected.mask)?.let {
                    val mask = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                    draw(Canvas(mask), it, 1f)
                    Canvas(base).drawBitmap(mask, 0f, 0f, Paint().apply {
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    })
                }
                canvas.drawBitmap(base, 0f, 0f, null)
                selected.drawable(selected.upon)?.let { draw(canvas, it, 1f) }
            }
            Build.VERSION.SDK_INT >= 26 && opt.uniform && source is AdaptiveIconDrawable -> layers(canvas, source, zoom)
            else -> draw(canvas, source, zoom)
        }
        if (shape != null) {
            // Clip via an antialiased shader, including on old software canvases.
            out.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(requireNotNull(layer), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            })
        }
        if (disk != null) runCatching {
            AppIconCache.writeDisk(disk, bitmap)
            if (synchronized(this) { sweepCount++ % 32 == 0 }) {
                var total = 0L
                dir.listFiles()?.filter { it.extension == "png" }?.sortedByDescending { it.lastModified() }?.forEach {
                    total += it.length()
                    if (total > 24L * 1024 * 1024) it.delete()
                }
            }
        }
        return bitmap
    }

    private fun tint(drawable: Drawable): Int {
        val tiny = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        draw(Canvas(tiny), drawable, 1f)
        val avg = Bitmap.createScaledBitmap(tiny, 1, 1, true).getPixel(0, 0)
        return Color.rgb(235 + Color.red(avg) / 13, 235 + Color.green(avg) / 13, 235 + Color.blue(avg) / 13)
    }

    @RequiresApi(26)
    private fun layers(c: Canvas, icon: AdaptiveIconDrawable, scale: Float) {
        icon.background?.let { draw(c, it, 1.5f) }
        icon.foreground?.let { draw(c, it, 1.5f * scale) }
    }

    private fun draw(c: Canvas, d: Drawable, scale: Float) {
        val ratio = if (d.intrinsicWidth > 0 && d.intrinsicHeight > 0) d.intrinsicWidth.toFloat() / d.intrinsicHeight else 1f
        val w = (c.width * scale * min(ratio, 1f)).roundToInt().coerceAtLeast(1)
        val h = (c.height * scale * min(1 / ratio, 1f)).roundToInt().coerceAtLeast(1)
        val left = (c.width - w) / 2
        val top = (c.height - h) / 2
        d.setBounds(left, top, left + w, top + h)
        d.draw(c)
    }

    private fun outline(opt: IconOptions) = Path().apply {
        val s = side.toFloat()
        val h = s / 2
        when (opt.shape) {
            0 -> addCircle(h, h, h, Path.Direction.CW)
            1 -> addRect(0f, 0f, s, s, Path.Direction.CW)
            2 -> {
                // The radial form of x^4+y^4=1 has uniform samples near the axes.
                for (i in 0 until 160) {
                    val theta = Math.PI * i / 80
                    val x = cos(theta)
                    val y = sin(theta)
                    val r = h / (x.pow(4) + y.pow(4)).pow(.25)
                    val px = (h + x * r).toFloat()
                    val py = (h + y * r).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            3 -> {
                // Two tangent cubic arcs per corner, with zero curvature at each straight segment.
                val a = .39f * s
                val b = .19f * s
                val d = .105f * s
                val e = .0525f * s
                moveTo(a, 0f)
                lineTo(s-a, 0f)
                cubicTo(s-b, 0f, s-d, 0f, s-e, e)
                cubicTo(s, d, s, b, s, a)
                lineTo(s, s-a)
                cubicTo(s, s-b, s, s-d, s-e, s-e)
                cubicTo(s-d, s, s-b, s, s-a, s)
                lineTo(a, s)
                cubicTo(b, s, d, s, e, s-e)
                cubicTo(0f, s-d, 0f, s-b, 0f, s-a)
                lineTo(0f, a)
                cubicTo(0f, b, 0f, d, e, e)
                cubicTo(d, 0f, b, 0f, a, 0f)
                close()
            }
            else -> {
                val radius = s * opt.corner / 100
                addRoundRect(0f, 0f, s, s, radius, radius, Path.Direction.CW)
            }
        }
    }
}
