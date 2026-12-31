package zes.grh.core.theme

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.core.graphics.ColorUtils
import zes.grh.core.icon.sampled
import java.io.File
import java.util.LinkedHashMap
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin StackBlur (Gaussian-approximating O(W×H) blur, zero native/RenderScript/API-31
 * dependencies) operating cleanly on downsampled bitmaps (`<=180px` max side) across API 21–35.
 */
internal object StackBlur {
    fun blur(pixels: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1 || w <= 0 || h <= 0 || pixels.size < w * h) return
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in dv.indices) dv[i] = i / divsum

        val stack = Array(div) { IntArray(3) }
        val r1 = radius + 1

        var yw = 0
        var yi = 0
        for (y in 0 until h) {
            var rinsum = 0; var ginsum = 0; var binsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0
            var rsum = 0; var gsum = 0; var bsum = 0
            for (i in -radius..radius) {
                val p = pixels[yi + min(wm, max(i, 0))]
                val sir = stack[i + radius]
                sir[0] = (p and 0xFF0000) shr 16
                sir[1] = (p and 0x00FF00) shr 8
                sir[2] = p and 0x0000FF
                val rbs = r1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
            }
            var stackpointer = radius
            for (x in 0 until w) {
                r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                val stackstart = stackpointer - radius + div
                val sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                val p = pixels[yw + vmin[x]]
                sir[0] = (p and 0xFF0000) shr 16
                sir[1] = (p and 0x00FF00) shr 8
                sir[2] = p and 0x0000FF
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                val nextSir = stack[stackpointer]
                routsum += nextSir[0]; goutsum += nextSir[1]; boutsum += nextSir[2]
                rinsum -= nextSir[0]; ginsum -= nextSir[1]; binsum -= nextSir[2]
                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            var rinsum = 0; var ginsum = 0; var binsum = 0
            var routsum = 0; var goutsum = 0; var boutsum = 0
            var rsum = 0; var gsum = 0; var bsum = 0
            var yp = -radius * w
            for (i in -radius..radius) {
                yi = max(0, yp) + x
                val sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                val rbs = r1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
            }
            yi = x
            var stackpointer = radius
            for (y in 0 until h) {
                pixels[yi] = (0xFF shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                val stackstart = stackpointer - radius + div
                val sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                val p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                val nextSir = stack[stackpointer]
                routsum += nextSir[0]; goutsum += nextSir[1]; boutsum += nextSir[2]
                rinsum -= nextSir[0]; ginsum -= nextSir[1]; binsum -= nextSir[2]
                yi += w
            }
        }
    }
}

/**
 * Layered Safe Backdrop Engine + bounded Bitmap cache for Internal UI screens.
 *
 * Strictly zero dangerous permissions (never requests `READ_EXTERNAL_STORAGE`), zero crashes on
 * Android 10+ (KYF42), zero main-thread bitmap decoding/blurring, and instant `0ms` reuse across
 * sub-pages and sub-dialogs.
 *
 * Resolution layers:
 *  - **Layer A (App-owned surfaces)**: user-imported custom wallpaper (`wall.png` / `dynamic-wall.png`)
 *    downsampled to `<=180px` and StackBlurred off-thread, OR Home's solid/Light-Grey color directly.
 *  - **Layer B (System wallpaper safe read)**: best-effort `runCatching { WallpaperManager.getDrawable() }`
 *    on a background thread without prompting for permissions -> downsampled StackBlur cached bitmap.
 *  - **Layer C (OEM/OS restricted fallback)**: when Android 10+ denies wallpaper pixel reads without
 *    storage permission, never crashes and never shows opaque white. Full-screen panels use an
 *    independent solid tonal panel (base + calibrated scrim) — never `FLAG_SHOW_WALLPAPER`, whose
 *    live Home icons/clock used to ghost through 5% Settings/Control Centre rows.
 */
internal object BackdropBlurCache {
    enum class ResolvedLayer {
        NONE_SOLID_MODE,
        LAYER_A_HOME_SOLID,
        LAYER_A_CUSTOM_WALL_BLUR,
        LAYER_B_SYSTEM_WALL_BLUR,
        LAYER_C_LIVE_WALLPAPER_SCRIM,
        LAYER_C_SOLID_PANEL
    }

    data class CacheKey(
        val signature: String,
        val blurPercent: Int,
        val widthBucket: Int,
        val heightBucket: Int
    )

    data class ResolvedBackdrop(
        val layer: ResolvedLayer,
        val bitmap: Bitmap?,
        val solidColor: Int,
        val scrimColor: Int,
        val useLiveSystemWallpaper: Boolean
    )

    private const val MAX_CACHE_ENTRIES = 2
    private const val MAX_DOWNSAMPLE_SIDE = 180

    private val lock = Any()
    private val cache = object : LinkedHashMap<CacheKey, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Bitmap>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "garaho-backdrop-blur").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var lastResolvedLayer: ResolvedLayer = ResolvedLayer.NONE_SOLID_MODE
        private set

    /** Call on wallpaper change, orientation/configuration change, or `onTrimMemory`. */
    fun invalidate() {
        synchronized(lock) {
            cache.clear()
        }
    }

    /** Current cache entry count (for JVM tests / memory audit). */
    fun cachedSize(): Int = synchronized(lock) { cache.size }

    private fun homeSourceSignature(context: Context, material: Material): String {
        return when (material.source) {
            2 -> {
                val file = customWallFile(context, material)
                val stamp = if (file.exists()) "${file.length()}:${file.lastModified()}" else "missing"
                "custom:${file.name}:$stamp:dim=${material.wallDim}:dark=${material.dark}"
            }
            1 -> "system:dark=${material.dark}:dim=${material.wallDim}"
            else -> "solid:${material.base}:dark=${material.dark}"
        }
    }

    private fun customWallFile(context: Context, material: Material): File =
        Backdrop.image(context, material.palette != null)

    /**
     * Synchronously returns an instant cached result (for 0ms flash-free dialog opening) or kicks
     * off background decoding + StackBlur and invokes [onReady] on the main thread when complete.
     */
    fun resolve(
        context: Context,
        prefs: SharedPreferences,
        viewportW: Int,
        viewportH: Int,
        onReady: (ResolvedBackdrop) -> Unit
    ): ResolvedBackdrop {
        if (!InternalBackdropPolicy.isFollowHome(prefs)) {
            val sysNight = (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
            lastResolvedLayer = ResolvedLayer.NONE_SOLID_MODE
            return ResolvedBackdrop(
                layer = ResolvedLayer.NONE_SOLID_MODE,
                bitmap = null,
                solidColor = tokens.surface,
                scrimColor = Color.TRANSPARENT,
                useLiveSystemWallpaper = false
            )
        }

        val density = context.resources.displayMetrics.density
        val material = Material(prefs, density, context)
        val blurPct = InternalBackdropPolicy.blurPercent(prefs)
        val textIsBlack = InternalBackdropPolicy.isTextBlack(prefs)
        val w = viewportW.coerceAtLeast(1)
        val h = viewportH.coerceAtLeast(1)
        val wBucket = ((w + 31) / 32) * 32
        val hBucket = ((h + 31) / 32) * 32

        // Layer A (Solid / Light-Grey Home surface — instant, zero allocation, zero permission).
        if (material.source == 0) {
            val baseScrim = InternalBackdropPolicy.frostedScrimColor(textIsBlack, blurPct, isLiveFallback = false)
            val scrim = InternalBackdropPolicy.contrastSafeScrimForSolid(material.base, textIsBlack, baseScrim)
            val result = ResolvedBackdrop(
                layer = ResolvedLayer.LAYER_A_HOME_SOLID,
                bitmap = null,
                solidColor = material.base,
                scrimColor = scrim,
                useLiveSystemWallpaper = false
            )
            lastResolvedLayer = result.layer
            return result
        }

        val sig = homeSourceSignature(context, material)
        val key = CacheKey(sig, blurPct, wBucket, hBucket)
        val cached = synchronized(lock) { cache[key]?.takeIf { !it.isRecycled } }
        if (cached != null) {
            val layer = if (material.source == 2) ResolvedLayer.LAYER_A_CUSTOM_WALL_BLUR
            else ResolvedLayer.LAYER_B_SYSTEM_WALL_BLUR
            val baseScrim = InternalBackdropPolicy.frostedScrimColor(
                textIsBlack, blurPct, isLiveFallback = false, wallpaperOnly = true
            )
            val result = ResolvedBackdrop(
                layer = layer,
                bitmap = cached,
                solidColor = material.base,
                scrimColor = contrastSafeScrimForBitmap(cached, textIsBlack, baseScrim),
                useLiveSystemWallpaper = false
            )
            lastResolvedLayer = layer
            return result
        }

        // Immediate flash-free placeholder while background worker renders/blurs (<=15ms on KYF42).
        val immediateFallback = if (material.source == 1) {
            val baseScrim = InternalBackdropPolicy.frostedScrimColor(textIsBlack, blurPct, isLiveFallback = true)
            ResolvedBackdrop(
                // Never use FLAG_SHOW_WALLPAPER/Home as the backdrop of Settings/CC: at 5% blur
                // the live Home icons and clock ghosted through the rows. If the OS blocks a
                // wallpaper-only pixel read, use an independent solid tonal panel instead.
                layer = ResolvedLayer.LAYER_C_SOLID_PANEL,
                bitmap = null,
                solidColor = material.base,
                scrimColor = InternalBackdropPolicy.contrastSafeScrimForSolid(material.base, textIsBlack, baseScrim),
                useLiveSystemWallpaper = false
            )
        } else {
            val baseScrim = InternalBackdropPolicy.frostedScrimColor(
                textIsBlack, blurPct, isLiveFallback = false, wallpaperOnly = true
            )
            ResolvedBackdrop(
                layer = ResolvedLayer.LAYER_A_HOME_SOLID,
                bitmap = null,
                solidColor = material.base,
                scrimColor = InternalBackdropPolicy.contrastSafeScrimForSolid(material.base, textIsBlack, baseScrim),
                useLiveSystemWallpaper = false
            )
        }
        lastResolvedLayer = immediateFallback.layer

        val appCtx = context.applicationContext
        worker.execute {
            val built = buildBlurredBackdrop(appCtx, material, w, h, blurPct, textIsBlack, key)
            lastResolvedLayer = built.layer
            mainHandler.post { onReady(built) }
        }
        return immediateFallback
    }

    /**
     * Shared App-Drawer blur resolver. Uses the identical <=180 px center-crop + StackBlur +
     * 2-slot LRU pipeline as [resolve], but does NOT require InternalBackdropPolicy follow-home
     * mode and leaves the Drawer's own opacity / colour-mode / tint composition to the caller.
     * The blurred bitmap is cache-owned and shared by reference (the Drawer never copies or
     * recycles it). Returns a cached result synchronously when available; otherwise schedules
     * one IO pass and invokes [onReady] on the main thread. Returns null for a solid Home and
     * while a result is still being built.
     */
    fun resolveForDrawer(
        context: Context,
        material: Material,
        viewportW: Int,
        viewportH: Int,
        blurPercent: Int,
        fallbackSnapshot: Bitmap? = null,
        onReady: (ResolvedBackdrop) -> Unit
    ): ResolvedBackdrop? {
        if (material.source == 0) return null
        val w = viewportW.coerceAtLeast(1)
        val h = viewportH.coerceAtLeast(1)
        val wBucket = ((w + 31) / 32) * 32
        val hBucket = ((h + 31) / 32) * 32
        val pct = InternalBackdropPolicy.normalizeBlur(blurPercent)
        val snapshotUsable = material.source == 1 && fallbackSnapshot != null && !fallbackSnapshot.isRecycled
        val sig = homeSourceSignature(context, material) + if (snapshotUsable) ":snap" else ""
        val key = CacheKey(sig, pct, wBucket, hBucket)
        val layer = if (material.source == 2) ResolvedLayer.LAYER_A_CUSTOM_WALL_BLUR
        else ResolvedLayer.LAYER_B_SYSTEM_WALL_BLUR
        val cached = synchronized(lock) { cache[key]?.takeIf { !it.isRecycled } }
        if (cached != null) {
            lastResolvedLayer = layer
            return ResolvedBackdrop(
                layer = layer,
                bitmap = cached,
                solidColor = material.base,
                scrimColor = Color.TRANSPARENT,
                useLiveSystemWallpaper = false
            )
        }
        val appCtx = context.applicationContext
        val snap = if (snapshotUsable) fallbackSnapshot else null
        worker.execute {
            val built = buildBlurredBackdrop(appCtx, material, w, h, pct, textIsBlack = false, key = key,
                transparentScrim = true, layerCFallback = snap)
            lastResolvedLayer = built.layer
            mainHandler.post { onReady(built) }
        }
        return null
    }

    private fun buildBlurredBackdrop(
        context: Context,
        material: Material,
        viewportW: Int,
        viewportH: Int,
        blurPct: Int,
        textIsBlack: Boolean,
        key: CacheKey,
        transparentScrim: Boolean = false,
        layerCFallback: Bitmap? = null
    ): ResolvedBackdrop {
        fun scrim(isLiveFallback: Boolean): Int =
            if (transparentScrim) Color.TRANSPARENT
            else InternalBackdropPolicy.frostedScrimColor(
                textIsBlack, blurPct, isLiveFallback = isLiveFallback,
                // A real wallpaper bitmap (source 1 read / source 2 custom) uses the deeper
                // wallpaper-only veil; a solid source-0 Home never reaches this builder.
                wallpaperOnly = !isLiveFallback && material.source != 0
            )

        var ownsRaw = false
        val raw: Bitmap? = when (material.source) {
            2 -> {
                val file = customWallFile(context, material)
                if (file.exists()) {
                    runCatching { sampled(512) { file.inputStream() } }.getOrNull()?.also { ownsRaw = true }
                } else null
            }
            1 -> {
                val fallback = layerCFallback?.takeUnless { it.isRecycled }
                if (fallback != null) fallback
                else readSystemWallpaperSafely(context)?.also { (bmp, owned) -> ownsRaw = owned }?.first
            }
            else -> null
        }

        if (raw == null || raw.isRecycled || raw.width <= 0 || raw.height <= 0) {
            return if (material.source == 1) {
                // Layer C: OS/OEM restricted system wallpaper pixel access without storage
                // permission. A solid independent panel avoids compositing the transparent
                // Home window (icons/clock) under Settings/CC text at low blur.
                val baseScrim = scrim(true)
                ResolvedBackdrop(
                    layer = ResolvedLayer.LAYER_C_SOLID_PANEL,
                    bitmap = null,
                    solidColor = material.base,
                    scrimColor = InternalBackdropPolicy.contrastSafeScrimForSolid(
                        material.base, textIsBlack, baseScrim
                    ),
                    useLiveSystemWallpaper = false
                )
            } else {
                val baseScrim = scrim(false)
                ResolvedBackdrop(
                    layer = ResolvedLayer.LAYER_A_HOME_SOLID,
                    bitmap = null,
                    solidColor = material.base,
                    scrimColor = InternalBackdropPolicy.contrastSafeScrimForSolid(
                        material.base, textIsBlack, baseScrim
                    ),
                    useLiveSystemWallpaper = false
                )
            }
        }

        val target = BackdropGeometry.downsampleSize(viewportW, viewportH, MAX_DOWNSAMPLE_SIDE)
        val targetW = target[0]
        val targetH = target[1]
        val small = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        canvas.drawColor(material.base)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val crop = BackdropGeometry.centerCropSource(raw.width, raw.height, targetW, targetH)
        val srcRect = Rect(
            crop[0].roundToInt().coerceIn(0, raw.width),
            crop[1].roundToInt().coerceIn(0, raw.height),
            crop[2].roundToInt().coerceIn(0, raw.width),
            crop[3].roundToInt().coerceIn(0, raw.height)
        )
        try {
            canvas.drawBitmap(
                raw,
                srcRect,
                RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()),
                paint
            )
        } finally {
            if (ownsRaw && !raw.isRecycled) raw.recycle()
        }
        // Settings-style resolve() keeps the legacy black wallDim bake. Drawer blur passes
        // transparentScrim=true and applies BackdropScrimPolicy (tone + per-surface ink) in
        // drawDrawerBackdrop, so Lighten/Auto polarity stays consistent with Home.
        if (material.wallDim > 0 && !transparentScrim) {
            val dimAlpha = (material.wallDim.coerceIn(0, 100) * 255 / 100)
            canvas.drawColor((dimAlpha shl 24))
        }

        val radius = InternalBackdropPolicy.stackBlurRadius(blurPct, max(targetW, targetH))
        if (radius > 0) {
            val pixels = IntArray(targetW * targetH)
            small.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            StackBlur.blur(pixels, targetW, targetH, radius)
            small.setPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        }

        synchronized(lock) {
            cache[key] = small
        }
        val layer = if (material.source == 2) ResolvedLayer.LAYER_A_CUSTOM_WALL_BLUR
        else ResolvedLayer.LAYER_B_SYSTEM_WALL_BLUR
        return ResolvedBackdrop(
            layer = layer,
            bitmap = small,
            solidColor = material.base,
            scrimColor = if (transparentScrim) Color.TRANSPARENT
            else contrastSafeScrimForBitmap(small, textIsBlack, scrim(false)),
            useLiveSystemWallpaper = false
        )
    }

    /** Up to ~2K evenly spaced pixels from the pre-scrim blurred bitmap for contrast checks. */
    private fun scrimSampleColors(bitmap: Bitmap, maxSamples: Int = 2048): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val total = w * h
        if (w <= 0 || h <= 0 || total <= 0 || bitmap.isRecycled) return IntArray(0)
        val count = min(total, maxSamples)
        val out = IntArray(count)
        for (i in 0 until count) {
            val idx = ((i.toLong() * total) / count).toInt().coerceIn(0, total - 1)
            out[i] = bitmap.getPixel(idx % w, idx / w)
        }
        return out
    }

    /**
     * Contrast guard: keep the baseline scrim when ≥95% of the sampled wallpaper pixels
     * already meet 4.5:1 against the chosen ink; otherwise raise the same tint's alpha
     * until they do.
     */
    private fun contrastSafeScrimForBitmap(bitmap: Bitmap, textIsBlack: Boolean, baseScrim: Int): Int {
        val samples = scrimSampleColors(bitmap)
        if (samples.isEmpty()) return baseScrim
        return InternalBackdropPolicy.contrastSafeScrimForBackgrounds(
            samples, textIsBlack, baseScrim
        )
    }

    /**
     * Layer B: best-effort system wallpaper pixel read with strict zero-permission guarantee.
     * Catches `SecurityException` silently on Android 10+ / KYF42 so we fall cleanly into Layer C.
     * Returns `(bitmap, ownedByCaller)` so freshly rendered copies can be recycled after downsampling
     * without ever recycling `WallpaperManager`'s shared `BitmapDrawable` bitmap.
     */
    private fun readSystemWallpaperSafely(context: Context): Pair<Bitmap, Boolean>? {
        return runCatching {
            val wm = WallpaperManager.getInstance(context)
            @Suppress("MissingPermission")
            val drawable = runCatching { wm.fastDrawable }.getOrNull()
                ?: runCatching { wm.drawable }.getOrNull()
                ?: return@runCatching null
            if (drawable is BitmapDrawable) {
                val bmp = drawable.bitmap
                if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) return@runCatching bmp to false
            }
            val w = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(256) ?: 180
            val h = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(256) ?: 180
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(c)
            out to true
        }.getOrNull()
    }

    /** Applies a resolved backdrop to a dialog window + root container cleanly. */
    fun applyToWindow(
        context: Context,
        window: Window?,
        root: View,
        resolved: ResolvedBackdrop,
        cornerRadiusPx: Float = 0f
    ) {
        if (window != null) {
            if (resolved.useLiveSystemWallpaper) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                window.setBackgroundDrawable(
                    if (cornerRadiusPx <= 0f) ColorDrawable(resolved.scrimColor)
                    else ColorDrawable(Color.TRANSPARENT)
                )
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            }
        }
        when {
            resolved.bitmap != null && !resolved.bitmap.isRecycled -> {
                fun makeBitmapLayer(): Drawable {
                    val bmpDrawable = CenterCropBitmapDrawable(resolved.bitmap)
                    return if (resolved.scrimColor != Color.TRANSPARENT) {
                        LayerDrawable(arrayOf(bmpDrawable, ColorDrawable(resolved.scrimColor)))
                    } else bmpDrawable
                }
                if (window != null && cornerRadiusPx <= 0f) {
                    // Paint on the Window itself so the status-bar area above decorFitsSystemWindows
                    // content matches the dialog body seamlessly with zero horizontal seam.
                    window.setBackgroundDrawable(makeBitmapLayer())
                    root.background = ColorDrawable(Color.TRANSPARENT)
                } else {
                    root.background = makeBitmapLayer()
                    window?.setBackgroundDrawable(makeBitmapLayer())
                }
            }
            resolved.useLiveSystemWallpaper -> {
                // Avoid double-compositing the translucent scrim when the Window already draws it.
                root.background = if (window != null && cornerRadiusPx <= 0f) {
                    ColorDrawable(Color.TRANSPARENT)
                } else {
                    ColorDrawable(resolved.scrimColor)
                }
            }
            else -> {
                val composed = if (resolved.scrimColor != Color.TRANSPARENT) {
                    ColorUtils.compositeColors(resolved.scrimColor, resolved.solidColor or 0xFF000000.toInt())
                } else {
                    resolved.solidColor
                }
                root.background = zes.grh.ui.settings.DialogCorners.roundedBackground(composed, cornerRadiusPx)
                window?.setBackgroundDrawable(
                    zes.grh.ui.settings.DialogCorners.roundedBackground(composed, cornerRadiusPx)
                )
            }
        }
        root.invalidate()
    }

    /** Zero-allocation center-crop bitmap drawable so downsampled blurred bitmaps fill any aspect ratio. */
    private class CenterCropBitmapDrawable(private val bitmap: Bitmap) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val dst = Rect()

        override fun draw(canvas: Canvas) {
            if (bitmap.isRecycled) return
            val b = bounds
            if (b.isEmpty) return
            val bw = bitmap.width.toFloat()
            val bh = bitmap.height.toFloat()
            val vw = b.width().toFloat()
            val vh = b.height().toFloat()
            val scale = max(vw / bw, vh / bh)
            val dw = (bw * scale).roundToInt()
            val dh = (bh * scale).roundToInt()
            val left = b.left + (b.width() - dw) / 2
            val top = b.top + (b.height() - dh) / 2
            dst.set(left, top, left + dw, top + dh)
            val saved = canvas.save()
            canvas.clipRect(b)
            canvas.drawBitmap(bitmap, null, dst, paint)
            canvas.restoreToCount(saved)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
    }
}
