package zes.grh.ui.launcher

import android.appwidget.*
import android.content.*
import android.content.res.ColorStateList
import android.content.pm.*
import android.content.res.Configuration
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.content.ContextCompat
import androidx.core.view.*
import kotlinx.coroutines.*
import zes.grh.R
import zes.grh.core.grid.*
import zes.grh.core.Localization
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.systembars.SystemBarsHelper
import zes.grh.core.theme.Visuals
import zes.grh.core.anim.Motion
import zes.grh.core.anim.Fx
import zes.grh.core.anim.MotionSpec
import zes.grh.core.anim.NonHomeAppAnim
import zes.grh.core.anim.NonHomeAppAnimConfig
import zes.grh.core.anim.MaskExitController
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.garaho.PanelMotion
import zes.grh.core.anim.NativeWindowLaunch
import zes.grh.widget.Widgets
import zes.grh.widget.WidgetSpacing
import zes.grh.widget.controls.*
import zes.grh.widget.weather.Weather
import zes.grh.core.theme.FontManager
import zes.grh.ui.settings.*
import zes.grh.ui.drawer.ReadingIndex
import zes.grh.garaho.ContextMenuDialog
import zes.grh.garaho.GlobalHomeNavigator
import zes.grh.garaho.HomeHangupNoopPolicy
import zes.grh.garaho.HangupTopActionPolicy
import zes.grh.garaho.HangupTopMode
import zes.grh.garaho.BlackScreenActivity
import zes.grh.garaho.HangupDeviceAdminReceiver
import zes.grh.garaho.CallLogLauncher
import zes.grh.garaho.CallKeyAction
import zes.grh.garaho.WidgetProviderPickerModel
import zes.grh.core.input.TouchpadDpadProcessor
import zes.grh.core.input.TouchpadDpadSettings
import zes.grh.core.input.TouchpadMotionAdapter
import zes.grh.core.input.TouchpadScene
import org.json.JSONObject
import kotlin.math.*

private const val KEY_LOCK_SHOWING="lockscreen.showing"
private const val REQUEST_PICK_APPWIDGET=540
private const val REQUEST_CONFIGURE_APPWIDGET=542
private const val REQUEST_BIND_APPWIDGET=543
private const val REQUEST_RECONFIGURE_APPWIDGET=544

class Home:AppCompatActivity() {
    val p by lazy { getSharedPreferences("desktop",MODE_PRIVATE) }
    val model by lazy { Desktop(p) }
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val launcher by lazy { getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps }
    private val user=android.os.Process.myUserHandle()
    lateinit var board:Board
    private val garahoLazy = lazy { zes.grh.garaho.GarahoHomeCoordinator(this, root) }
    internal val garaho by garahoLazy
    /**
     * One touchpad → D-pad processor for the Home window. Config is re-read from
     * [TouchpadDpadSettings] on every motion event (only assigned when it actually changed, so
     * an in-flight gesture survives unrelated preference writes).
     */
    private val touchpadDpad by lazy { TouchpadDpadProcessor(TouchpadDpadSettings.read(p)) }
    private val homeTouchGestures by lazy {
        HomeTouchGestures(this, garaho) { ev -> forwardCancelToChildren(ev) }
    }
    /** Forwards the recogniser's ACTION_CANCEL straight to the Board (bypasses gesture hook). */
    internal fun forwardCancelToChildren(ev: MotionEvent) { super.dispatchTouchEvent(ev) }
    val visuals by lazy { Visuals(this,p,::changed) }
    val motion by lazy { Motion(this,p,root,board) }
    val widgets by lazy { Widgets(this,p,::changed) }
    val controls by lazy { Controls(this,p,::changed) }
    val weather by lazy { Weather(this,p,::changed) }
    private val tileClip=Path()
    val ink get() = visuals.ink
    /** Home text ink only (labels/widgets); glyphs, softkeys and dialogs keep [ink]. */
    val textInk get() = visuals.textInk
    val textAutoShadow get() = visuals.textAutoShadow
    val accent get() = visuals.accent
    fun icon(a:App)=visuals.icon(a.component)
    private val caption=Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign=Paint.Align.CENTER }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dest=RectF()
    private val rectPainter=RectTilePainter()
    private val rectSpecs=HashMap<String,RectTileSpec>(4)
    private val root by lazy { FrameLayout(this) }
    /** One reusable outline provider for the global Screen Corner Radius (default OFF). */
    private val screenCornerOutline by lazy {
        zes.grh.ui.settings.DialogCorners.ScreenCornerOutlineProvider()
    }
    /** Apply the optional global screen corner to the Home root; OFF restores square edges. */
    fun applyScreenCorners() {
        zes.grh.ui.settings.DialogCorners.applyScreenCorner(
            root, screenCornerOutline, p, resources.displayMetrics.density
        )
    }
    // --- third-party app widget hosting ----------------------------------------------
    private val host by lazy { BoardWidgetHost(this,0x0A) { widgetInflationContext() } }
    private var widgetLightCtx:Context?=null
    private var widgetDarkCtx:Context?=null
    /**
     * Inflation context for hosted AppWidgets. The Activity's LayoutInflater carries the
     * AppCompat Factory2, which on Android 5–9 swaps RemoteViews' ImageView/TextView/
     * ImageButton for AppCompat subclasses; RemoteViews then rejects setImageBitmap /
     * setImageResource etc. with ActionException, leaving widgets blank, half-drawn or stuck
     * on "loading" list rows. This wrapper keeps the Activity as base (clicks and configure
     * flows still start from the launcher task), follows the launcher's dark/light mode, and
     * hands out a factory-free inflater cloned from applicationContext.
     */
    private fun widgetInflationContext():Context {
        val darkMode=runCatching { visuals.dark }.getOrDefault(false)
        val cached=if(darkMode) widgetDarkCtx else widgetLightCtx
        if(cached!=null) return cached
        val themeRes=if(darkMode) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar
        val created=object:android.view.ContextThemeWrapper(this@Home,themeRes) {
            private var plain:LayoutInflater?=null
            override fun getSystemService(name:String):Any? {
                if(name==Context.LAYOUT_INFLATER_SERVICE) {
                    return plain ?: LayoutInflater.from(applicationContext).cloneInContext(this).also { plain=it }
                }
                return super.getSystemService(name)
            }
        }
        if(darkMode) widgetDarkCtx=created else widgetLightCtx=created
        return created
    }
    private var modelLoaded=false
    private val pendingAddedWidgets=ArrayList<Pair<Int,AppWidgetProviderInfo>>()
    private val activeAddingWidgetIds=HashSet<Int>()
    private var pendingWidgetIdMem=0
    private var pendingBindWidgetIdMem=0
    private var pendingConfigureWidgetIdMem=0
    private var pendingBindProviderMem:ComponentName?=null
    private var pendingBindProfileMem:UserHandle?=null
    private var pendingBindOptionsMem:Bundle?=null
    private var hostListening=false
    private var ensureWidgetsPosted=false
    private val widgetLayer by lazy { FrameLayout(this) }
    val widgetViews=HashMap<String,BoardWidgetView>()
    private val widgetUpdated=HashSet<Int>()
    // The host still listens while the return runs. Defer explicit provider refreshes
    // so they cannot race the first frame or relayout a tile during its handoff.
    private var widgetRefreshDue=false
    private val refreshHostedWidgets=Runnable {
        if(widgetRefreshDue && !isFinishing && !isDestroyed) {
            widgetRefreshDue=false
            for(tile in model.tiles) {
                if(tile.id.startsWith("widget/")) {
                    tile.id.substringAfter('/').toIntOrNull()?.let { forceWidgetUpdate(it) }
                }
            }
        }
    }
    private val widgetMissing=HashSet<String>()
    /** Last in-memory AppWidget bind/configure/view-load error for on-device diagnostics. */
    var lastWidgetError:String?=null
    private fun recordWidgetError(stage:String, err:Throwable?=null) {
        lastWidgetError=if(err!=null) "$stage (${err.javaClass.simpleName})" else stage
    }
    /** Set whenever the board invalidates; gates the per-frame host-view sync. */
    var widgetsDirty=true
    private val widgetRect=RectF()
    private val widgetFx=FloatArray(2)
    private val widgetLive=ArrayList<String>()
    private val widgetStale=ArrayList<String>()
    private val ensureWidgetsRunnable=Runnable {
        ensureWidgetsPosted=false
        ensureWidgetViews()
    }
    private var hiddenSettingsDialog:android.app.Dialog?=null
    private var homeResetPending=false
    /** Non-Home-tile app launch: dedicated open/return animation routing (never tile-zoom). */
    private var nonHomeReturnPending=false
    private var nonHomeReturnAnimId=NonHomeAppAnimConfig.DEFAULT_CLOSE
    private var callKeyDown=false
    private var scan:Job?=null
    private var lockScreen:LockScreen?=null
    private var lockArmed=false
    private var lockUnlockWaveStarted=false
    private val lockReceiver=object:BroadcastReceiver() {
        override fun onReceive(context:Context?,intent:Intent?) {
            if(intent?.action==Intent.ACTION_SCREEN_OFF && p.getBoolean("lockscreen.enabled",false)) lockArmed=true
        }
    }
    private val glyphs by lazy { mapOf("settings" to R.drawable.ic_settings,"drawer" to R.drawable.ic_drawer).mapValues { getDrawable(it.value)!!.mutate() } }
    private val callback=object:LauncherApps.Callback() {
        override fun onPackageAdded(pkg:String,u:UserHandle){visuals.invalidateIcons(pkg);reload()}
        override fun onPackageChanged(pkg:String,u:UserHandle){visuals.invalidateIcons(pkg);reload()}
        override fun onPackageRemoved(pkg:String,u:UserHandle){visuals.invalidateIcons(pkg);reload()}
        override fun onPackagesAvailable(names:Array<String>,u:UserHandle,replacing:Boolean){
            names.forEach { visuals.invalidateIcons(it) };reload()
        }
        override fun onPackagesUnavailable(names:Array<String>,u:UserHandle,replacing:Boolean){
            names.forEach { visuals.invalidateIcons(it) };reload()
        }
        override fun onShortcutsChanged(pkg:String,shortcuts:MutableList<ShortcutInfo>,u:UserHandle)=reload()
    }
    override fun attachBaseContext(base:Context) {
        // Exact BCP-47 app locale (zh-Hans-CN / zh-Hant-TW / zh-Hant-HK / zh-Hant-MO) on every
        // API level: API 24+ installs a LocaleList, API 21-23 uses Configuration.setLocale.
        // Migration: legacy script-free Chinese tags are normalised and written back once.
        val prefs=base.getSharedPreferences("desktop",MODE_PRIVATE)
        val raw=prefs.getString("lang","").orEmpty()
        val tag=Localization.canonicalTag(raw)
        if(tag!=raw) prefs.edit().putString("lang",tag).apply()
        Localization.installProcessLocale(tag)
        super.attachBaseContext(Localization.wrap(base,tag))
    }
    private var systemWindowAnimations = 0
    private var notificationWindowPending = false

    // Called only after a successful OEM Activity launch. The system shade owns its own motion.
    internal fun onNotificationPanelLaunched() {
        notificationWindowPending = true
        motion.suppressNextReturn = true
        nonHomeReturnPending = false
        window.setWindowAnimations(PanelMotion.notificationReturn(
            PanelMotion.effective(p, PanelMotion.CLOSE), systemWindowAnimations))
    }

    private val windowPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in NativeMotionPolicy.engineKeys || key == NativeMotionPolicy.RETURN_STYLE ||
            key == "motion.openEnabled" || key == "motion.closeEnabled" || key == Fx.ALL_OFF ||
            key == NativeMotionPolicy.LOW_PERF_KEY) syncWindowTransitions()
        if (key == zes.grh.core.systembars.OrientationPolicyHelper.KEY_ORIENTATION) {
            zes.grh.core.systembars.OrientationPolicyHelper.apply(this, p)
            zes.grh.core.theme.BackdropBlurCache.invalidate()
        }
        if (key == "visual.wall" || key == "visual.dynamicWall" || key == "visual.base" ||
            key == "visual.darkMode" || key == "visual.wallDim" || key == "visual.theme") {
            zes.grh.core.theme.BackdropBlurCache.invalidate()
        }
        if (key == zes.grh.core.theme.TextColorPolicy.KEY_HOME_MODE ||
            key == zes.grh.core.theme.TextColorPolicy.KEY_HOME_VALUE ||
            key == zes.grh.core.theme.TextColorPolicy.KEY_DRAWER_MODE ||
            key == zes.grh.core.theme.TextColorPolicy.KEY_DRAWER_VALUE ||
            key == zes.grh.core.theme.BackdropScrimPolicy.KEY_TONE) {
            visuals.update()
            garaho.syncThemeAndInsets()
            board.postInvalidateOnAnimation()
            lockScreen?.invalidate()
        }
    }

    private fun syncWindowTransitions() {
        val style = when (NativeMotionPolicy.resolveHomeTheme(p)) {
            NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE -> when (NativeMotionPolicy.returnStyle(p)) {
                zes.grh.core.anim.NativeReturnStyle.CENTER -> R.style.NativeCenterReturn
                else -> systemWindowAnimations
            }
            NativeMotionPolicy.HomeThemeKind.NATIVE_OPEN_ONLY -> R.style.HomeWindowAnimationNativeOpen
            NativeMotionPolicy.HomeThemeKind.MASK_BOTH -> R.style.HomeWindowAnimation
        }
        if (window.attributes.windowAnimations != style) window.setWindowAnimations(style)
        visuals.updateWindow()
    }

    override fun onCreate(state:Bundle?) {
        // Capture the ROM's own animation style once. Restore it when leaving instant or mask mode.
        setTheme(R.style.HomeThemeNativeAnim)
        super.onCreate(state)
        zes.grh.core.systembars.OrientationPolicyHelper.apply(this, p)
        zes.grh.garaho.SubGridWidgetModel.migrateLegacySubGridIfNeeded(p)
        zes.grh.ui.settings.SettingsHistory.trimLegacy(p)
        board=Board(this)
        onBackPressedDispatcher.addCallback(this,object:androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if(lockScreen!=null || motion.cancelOpening()) return
                if(spacePicker!=null) { finishSpacePicker(); return }
                if(garaho.isGarahoDrawerOpen()) garaho.closeGarahoDrawer()
                else if(!board.finishEdit()) board.first()
            }
        })
        root.fitsSystemWindows=false
        root.clipToPadding=false
        root.clipChildren=false
        root.setPadding(0,0,0,0)
        root.addView(board,-1,-1)
        // Widget host views render above the board but below drawer/lock/panels; the
        // layer never consumes touches so the board keeps every gesture.
        widgetLayer.isClickable=false
        root.addView(widgetLayer,-1,-1)
        garaho.attachToHome()
        GlobalHomeNavigator.installHomeReset(this) { performGlobalHomeReturn() }
        GlobalHomeNavigator.installTopAction(this) { performHangupTopAction() }
        // F-03L's OEM idle lock (無操作ロック) is a non-secure keyguard that keeps Home
        // visible but takes input focus and hides the OEM NavigationBar. The standard
        // window flag asks the system to dismiss a non-secure keyguard when this window is
        // shown (secure keyguards ignore it and still prompt for credentials).
        window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        setContentView(root)
        // Pin regional Han glyph selection for every TextView in the Home tree (dialogs do the
        // same in KeypadDialog; custom Canvas text sets textLocale on its TextPaint).
        Localization.applyTextLocale(root)
        clearSystemWindowFits()
        attachStatusBarShadow()
        systemWindowAnimations = window.attributes.windowAnimations
        syncWindowTransitions()
        p.registerOnSharedPreferenceChangeListener(windowPrefs)
        bars()
        runCatching {
            zes.grh.core.systembars.ProtectedSystemBroadcastReceiver.register(
                this, lockReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF)
            )
        }
        launcher.registerCallback(callback,Handler(Looper.getMainLooper()))
        reload()
        loadFont()
        val restoreLock=state?.getBoolean(KEY_LOCK_SHOWING,false)==true
        if(state!=null) {
            pendingWidgetIdMem=state.getInt("pendingWidgetId",0)
            pendingBindWidgetIdMem=state.getInt("pendingBindWidgetId",0)
            pendingConfigureWidgetIdMem=state.getInt("pendingConfigureWidgetId",0)
            state.getString("pendingBindProvider")?.let { pendingBindProviderMem=ComponentName.unflattenFromString(it) }
        }
        if(restoreLock || (state==null && p.getBoolean("lockscreen.enabled",false))) showLockScreen()

    }
    fun loadFont() {
        scope.launch {
            withContext(Dispatchers.IO) {
                FontManager.load(this@Home, p.getInt("font", 0), p.getInt("font.weight", 2))
            }
            changed()
        }
    }
    fun reload() {
        scan?.cancel()
        scan=scope.launch {
            val apps=withContext(Dispatchers.IO) {
                val readingLocale=Localization.localeFor(Localization.appTag(this@Home)) ?: resources.configuration.locale
                val index=ReadingIndex(applicationContext,readingLocale)
                val readings=runCatching { JSONObject(p.getString("readings","{}")!!) }.getOrDefault(JSONObject())
                launcher.getActivityList(null,user).filter { it.componentName.packageName!=packageName }
                    .map {
                        val name=runCatching { it.label.toString() }.getOrDefault(it.componentName.packageName)
                        val reading=readings.optString(it.componentName.flattenToString(),name)
                        App(it.componentName,name,index.key(reading),index.group(reading))
                    }.distinctBy { it.id }.sortedWith(compareBy<App> { it.key }.thenBy { it.name })
            }
            model.load(apps);board.rebuild()
            // Gentle pre-warm after the app list is loaded (IO-bound, never blocks UI). This
            // makes the first drawer open and adjacent-page turns synchronous RAM hits.
            visuals.prewarmIcons(apps.map { it.component })
            modelLoaded=true
            if(pendingAddedWidgets.isNotEmpty()) {
                val queued=ArrayList(pendingAddedWidgets)
                pendingAddedWidgets.clear()
                for((wid,info) in queued) addWidgetTile(wid,info)
            }
            purgeOrphanWidgetIds()
            reconcileWidgetViews()
            ensureWidgetViews()
            garaho.reloadGarahoDrawer()
        }
    }
    fun changed() {
        if(!::board.isInitialized) return
        glyphs.values.forEach { it.setTint(ink) }
        garaho.syncThemeAndInsets()
        board.postInvalidateOnAnimation()
        lockScreen?.invalidate()
    }
    /** Propagates focus-frame & badge config reloads synchronously from Home to App Drawer. */
    fun syncDrawerFocusAndTheme() {
        garaho.syncThemeAndInsets()
    }
    private var labelGap=0f
    private val tileAlphas=HashMap<String,Int>()
    private val widgetPads=HashMap<String,FloatArray>()
    private val widgetTune=HashMap<String,FloatArray>()
    private fun readWidgetPads() {
        widgetPads.clear()
        val d=resources.displayMetrics.density
        for(id in WidgetSpacing.IDS) {
            val dp=WidgetSpacing.resolve(p,id)
            widgetPads[id]=floatArrayOf(dp[0]*d,dp[1]*d,dp[2]*d,dp[3]*d)
        }
    }
    fun applyWidgetPadding() {
        readWidgetPads()
        board.invalidate()
    }
    private fun readWidgetTune() {
        widgetTune.clear()
        val d=resources.displayMetrics.density
        for(id in WidgetTargets.WIDGETS) {
            widgetTune[id]=floatArrayOf(
                WidgetTune.scale(p,id)/100f,
                WidgetTune.dx(p,id)*d,
                WidgetTune.dy(p,id)*d
            )
        }
    }
    fun applyWidgetTune() {
        readWidgetTune()
        board.invalidate()
    }
    private val builtinLabels by lazy { mapOf("settings" to getString(title("settings")), "drawer" to getString(title("drawer"))) }
    private val missingWidgetLabel by lazy { getString(R.string.widget_host_failed) }
    private fun readRectTileSpecs() {
        for(key in RectTileSpec.SIZES) rectSpecs[key]=RectTileSpec.load(p,key)
    }
    private fun rectSpecFor(s:Span?):RectTileSpec? {
        if(s==null) return null
        val key=RectTileSpec.sizeKeyFor(s.w,s.h) ?: return null
        return rectSpecs[key] ?: RectTileSpec.load(p,key).also { rectSpecs[key]=it }
    }
    fun prepare() {
        readRectTileSpecs()
        builtinLabels
        labelGap=p.getInt("labelGap",14)*resources.displayMetrics.density
        readWidgetPads()
        readWidgetTune()
        tileAlphas.clear()
        runCatching { JSONObject(p.getString("tile.opacity","{}") ?: "{}") }.getOrNull()?.let { obj ->
            val keys=obj.keys()
            while(keys.hasNext()) {
                val key=keys.next()
                val value=obj.optInt(key,-1)
                if(key.length in 1..512 && value in 0..100) tileAlphas[key]=value
            }
        }
        glyphs.values.forEach { it.setTint(ink) }
        if(!isDrawerOpen()) visuals.prepare(board.width,board.height,board.sizes)
    }
    fun background(c:Canvas, scrimInk:Int = textInk) {
        // A live-system-wallpaper Home (source 1) has a transparent window and, with Modern's
        // transparent tiles, may paint only a translucent tint. Nothing then overwrites the
        // previous frame, so stale tile pixels survived scrolling / Drawer return (ghosting).
        // Clear the full target clip first: the system wallpaper is a separate window behind
        // this transparent surface, so it still shows through. Home.background() is the path
        // used by Board (Home) and LockScreen; the Drawer paints through visuals.background()
        // directly and keeps its own layered base/tint composition.
        if (visuals.clearsSystemWallpaperFrame) {
            c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        }
        visuals.background(c, scrimInk)
    }
    private fun iconBounds(r:RectF,hasLabel:Boolean=visuals.labels) {
        val u=min(r.width(),r.height())
        caption.textSize=HomeLabelPolicy.baseTextSize(u,visuals.labelSp,resources.displayMetrics.scaledDensity)
        val gap=if(hasLabel) min(labelGap,u*.25f) else 0f
        val reserve=if(hasLabel) caption.descent()-caption.ascent()+gap else 0f
        val side=min(u*visuals.iconScale,max(1f,u*(if(hasLabel) .91f else 1f)-reserve))
        val cx=r.centerX();val cy=r.centerY()-reserve/2
        dest.set(cx-side/2,cy-side/2,cx+side/2,cy+side/2)
    }
    /** The transition anchor must coincide with the painted icon, including custom rectangular spans. */
    private fun measureAppIcon(r:RectF,show:Boolean,s:Span?):Boolean {
        val rectSpec=rectSpecFor(s)
        if(rectSpec!=null) {
            rectPainter.measureIcon(rectSpec,r,dest)
            return true
        }
        iconBounds(r,show)
        return false
    }

    internal fun displayLabelForTile(id: String): String {
        val app = model.installed[id]
        if (app != null) return app.name
        return builtinLabels[id] ?: when (id) {
            "clock", "weather", "music", "controls", "alarm", "calendar", "drawer", "settings" -> getString(title(id))
            "control_center" -> getString(R.string.gui_s_047)
            else -> id
        }
    }

    fun paintTile(c:Canvas,s:Span,r:RectF,pressed:Boolean,showLabels:Boolean=visuals.labels,
                  press:Float=if(pressed) 1f else 0f,ignoreMotion:Boolean=false,
                  previewContent: ((Canvas, Float, Float) -> Unit)? = null) {
        // Tile labels are drawn through custom Paint/TextPaint: pin their text locale to the
        // exact app locale so TW/HK/MO pick regional Han glyphs instead of the process default.
        val tileTextLocale=Localization.textLocale(this)
        Localization.applyTextLocale(caption,tileTextLocale)
        rectPainter.setTextLocale(tileTextLocale)
        // Third-party widgets render through a layered AppWidgetHostView. When healthy, leave
        // the backdrop unobstructed (unless the user explicitly set a custom tile opacity); if
        // the provider was uninstalled or came from another device's backup, draw a clear card
        // so the tile is never an invisible hole and can still be long-pressed or removed.
        if(s.tile.id.startsWith("widget/")) {
            val bgAlpha = zes.grh.garaho.WidgetBgPrefs.effectiveOpacity(p, s.tile.id, tileAlphas[s.tile.id])
            val missing = s.tile.id in widgetMissing
            if(!missing && bgAlpha == null) return
            val sc=c.save()
            if(!ignoreMotion) motion.transform(c,r,s.tile.id,s.x)
            visuals.tile(c,r,pressed,bgAlpha)
            if(missing) {
                caption.typeface=FontManager.current
                caption.textAlign=Paint.Align.CENTER
                caption.textSize=min(min(r.width(),r.height())*.16f,13f*resources.displayMetrics.scaledDensity)
                caption.color=textInk
                val msg=missingWidgetLabel
                c.drawText(msg,r.centerX(),r.centerY()-(caption.ascent()+caption.descent())*.5f,caption)
            }
            c.restoreToCount(sc)
            return
        }
        val saveCount=c.save()
        if(!ignoreMotion) motion.transform(c,r,s.tile.id,s.x)
        if(press>0f) {
            val p=press.coerceIn(0f,1f)
            val pressScale=1f-.03f*p
            c.scale(pressScale,pressScale,r.centerX(),r.centerY())
        }
        val effectiveBg = tileAlphas[s.tile.id] ?: board.layerConfig.effectiveBgOpacity(s.tile.id)
        visuals.tile(c,r,pressed,if (effectiveBg != 100) effectiveBg else tileAlphas[s.tile.id])
        val id=s.tile.id
        val fgOpacity = board.layerConfig.effectiveFgOpacity(id)
        val fgAlphaFactor = (fgOpacity / 100f).coerceIn(0f, 1f)
        if(!s.tile.app && id!="drawer" && id!="settings" && id!="control_center") {
            tileClip.rewind()
            val radius=min(visuals.radius,min(r.width(),r.height())/2)
            if(radius>0) {
                tileClip.addRoundRect(r,radius,radius,Path.Direction.CW)
                c.clipPath(tileClip)
            } else c.clipRect(r)
            val pad=widgetPads[id]
            val maxX=r.width()*.45f; val maxY=r.height()*.45f
            val pl=min(pad?.get(0) ?: 0f,maxX); val pr=min(pad?.get(2) ?: 0f,maxX)
            val pt=min(pad?.get(1) ?: 0f,maxY); val pb=min(pad?.get(3) ?: 0f,maxY)
            val tune=widgetTune[id]
            val tuned=tune!=null && (tune[0]!=1f || tune[1]!=0f || tune[2]!=0f)
            if(tuned) {
                // Tune only the widget content, around the tile centre; the tile background
                // and its rounded clip above stay in place.
                c.save()
                c.translate(tune!![1],tune[2])
                c.scale(tune[0],tune[0],r.centerX(),r.centerY())
            }
            c.translate(r.left+pl,r.top+pt)
            val w=(r.width()-pl-pr).coerceAtLeast(1f); val h=(r.height()-pt-pb).coerceAtLeast(1f)
            if (previewContent != null) previewContent(c, w, h) else when(id) {
                "music","controls" -> controls.draw(id,c,w,h,s.h==4,textInk,accent,FontManager.current)
                "weather" -> weather.draw(c,w,h,textInk,accent,FontManager.current,s.h==4,
                    oneByOne = s.w==1 && s.h==1)
                else -> widgets.draw(id,c,w,h,s.w,s.h,textInk,accent,FontManager.current)
            }
            if(tuned) c.restore()
            c.restoreToCount(saveCount)
            return
        }
        val app=model.installed[id]
        val label=if (id == "control_center") displayLabelForTile(id) else (app?.name ?: builtinLabels[id].orEmpty())
        val tileOv = board.layerConfig.perTileOverrides[id]
        val show = showLabels && (tileOv?.hideLabel != true)
        val hideIcon = (tileOv?.hideIcon ?: board.layerConfig.hideIconsGlobal) && app != null
        val u=min(r.width(),r.height())
        val cx=r.centerX()
        val tileIconAlpha = (if(ignoreMotion) 1f else motion.tileIconAlpha(id)) * fgAlphaFactor
        val rectSpec = if(app!=null) rectSpecFor(s) else null
        if(app!=null && rectSpec!=null && !hideIcon) {
            rectPainter.draw(c,rectSpec,r,icon(app),label,textInk,FontManager.current,show,visuals,tileIconAlpha,
                shadow = textAutoShadow)
            c.restoreToCount(saveCount)
            return
        }
        caption.typeface=FontManager.current
        caption.textAlign=Paint.Align.CENTER
        measureAppIcon(r,show,if (app!=null) s else null)
        if(app!=null && !hideIcon) {
            val bmp=icon(app)
            if(bmp!=null && tileIconAlpha>0.005f) {
                val forceIconShadow = board.layerConfig.iconShadow
                if(tileIconAlpha>=0.995f) {
                    visuals.drawIconShadow(c,bmp,dest,forceIconShadow)
                    c.drawBitmap(bmp,null,dest,paint)
                } else {
                    val pad=max(dest.width(),dest.height())*.25f
                    val layer=c.saveLayerAlpha(dest.left-pad,dest.top-pad,dest.right+pad,dest.bottom+pad,(tileIconAlpha*255f).roundToInt().coerceIn(0,255))
                    visuals.drawIconShadow(c,bmp,dest,forceIconShadow)
                    c.drawBitmap(bmp,null,dest,paint)
                    c.restoreToCount(layer)
                }
            }
        } else if(app==null && tileIconAlpha>0.005f) {
            val customGlyph=if(id=="settings"||id=="drawer") visuals.glyphIcon(id) else null
            if(customGlyph!=null) {
                if(tileIconAlpha>=0.995f) {
                    visuals.drawIconShadow(c,customGlyph,dest,board.layerConfig.iconShadow)
                    c.drawBitmap(customGlyph,null,dest,paint)
                } else {
                    val pad=max(dest.width(),dest.height())*.25f
                    val layer=c.saveLayerAlpha(dest.left-pad,dest.top-pad,dest.right+pad,dest.bottom+pad,(tileIconAlpha*255f).roundToInt().coerceIn(0,255))
                    visuals.drawIconShadow(c,customGlyph,dest,board.layerConfig.iconShadow)
                    c.drawBitmap(customGlyph,null,dest,paint)
                    c.restoreToCount(layer)
                }
            } else (glyphs[id] ?: if (id == "control_center") glyphs["settings"] else null)?.let {
                it.alpha=(tileIconAlpha*255f).roundToInt().coerceIn(0,255)
                it.setBounds(dest.left.roundToInt(),dest.top.roundToInt(),dest.right.roundToInt(),dest.bottom.roundToInt())
                it.draw(c)
                it.alpha=255
            }
        }
        if(show) {
            val fgInk = androidx.core.graphics.ColorUtils.setAlphaComponent(textInk, (fgAlphaFactor * 255f).roundToInt().coerceIn(0, 255))
            if (board.layerConfig.textShadow) {
                caption.setShadowLayer(3f * resources.displayMetrics.density, 0f, 1.5f * resources.displayMetrics.density, 0xCC000000.toInt())
            } else if (textAutoShadow) {
                caption.setShadowLayer(
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_RADIUS_DP * resources.displayMetrics.density,
                    0f,
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_DY_DP * resources.displayMetrics.density,
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_COLOR
                )
            } else {
                caption.clearShadowLayer()
            }
            caption.color=fgInk
            // Long desktop app names shrink toward HomeLabelPolicy.MIN_SP to fit the tile
            // before falling back to ellipsis truncation.
            val labelAvail=HomeLabelPolicy.availableWidth(r.width())
            val baseLabelSize=caption.textSize
            if(label.isNotEmpty()) {
                val fitted=HomeLabelPolicy.fittedTextSize(
                    caption.measureText(label),baseLabelSize,labelAvail,
                    HomeLabelPolicy.MIN_SP*resources.displayMetrics.scaledDensity
                )
                if(fitted!=baseLabelSize) caption.textSize=fitted
            }
            val n=caption.breakText(label,true,labelAvail,null)
            val y=if (hideIcon) (r.centerY() - (caption.ascent() + caption.descent()) * 0.5f) else (dest.bottom+min(labelGap,u*.25f)-caption.ascent())
            if (board.layerConfig.textStroke) {
                caption.style = Paint.Style.STROKE
                caption.strokeWidth = 2.2f * resources.displayMetrics.density
                caption.color = 0xCC000000.toInt()
                if(n==label.length) c.drawText(label,cx,y,caption)
                caption.style = Paint.Style.FILL
                caption.color = fgInk
            }
            if(n==label.length) c.drawText(label,cx,y,caption)
            else {
                val ell=caption.measureText("…")
                var k=caption.breakText(label,true,max(0f,labelAvail-ell),null)
                if(k>0 && Character.isHighSurrogate(label[k-1])) k--
                val tw=caption.measureText(label,0,k)
                c.drawText(label,0,k,cx-ell*.5f,y,caption)
                c.drawText("…",cx+tw*.5f,y,caption)
            }
            caption.clearShadowLayer()
        }
        c.restoreToCount(saveCount)
    }
    fun title(id:String)=when(id) {
        "clock" -> R.string.z_clock
        "weather" -> R.string.z_weather
        "music" -> R.string.z_music
        "controls" -> R.string.z_controls
        "alarm" -> R.string.z_alarm
        "calendar" -> R.string.z_calendar
        "drawer" -> R.string.z_drawer
        else -> R.string.z_settings
    }
    fun toast(id:Int) { Toast.makeText(this,id,Toast.LENGTH_LONG).show() }
    fun toast(msg:String) { Toast.makeText(this,msg,Toast.LENGTH_LONG).show() }
    /** Fallback for the down-swipe when "swipe down for settings" is disabled. */
    // STATUS_BAR_SERVICE is a public Context constant omitted from lint's service list.
    @android.annotation.SuppressLint("WrongConstant")
    fun notificationShade() {
        val ok=runCatching {
            val bar=getSystemService(Context.STATUS_BAR_SERVICE)
                ?: throw IllegalStateException("status bar service unavailable")
            val method=bar.javaClass.getMethod("expandNotificationsPanel")
            method.invoke(bar)
        }.isSuccess
        if(!ok) toast(R.string.z_unavailable)
    }
    fun launchIntent(intent:Intent) {
        runCatching { startActivity(intent) }.onFailure { toast(R.string.z_unavailable) }
    }
    private fun failedLaunch() {
        motion.stopAllAnimations()
        toast(R.string.z_unavailable)
    }

    /** Exact icon rectangle inside [tileRect] (board local coordinates) for seamless return transitions. */
    fun iconRectFor(id:String, tileRect:RectF, out:RectF) {
        val span=model.layout.spans.firstOrNull { it.tile.id==id }
        val app=model.installed[id]
        if(app!=null) measureAppIcon(tileRect,visuals.labels,span) else iconBounds(tileRect,false)
        out.set(dest)
    }

    /** Exact icon rectangle inside [tileRect] (Drawer page local coordinates) for seamless Drawer returns. */
    fun iconRectForDrawer(span:Span, tileRect:RectF, showLabels:Boolean, out:RectF) {
        measureAppIcon(tileRect,showLabels,span)
        out.set(dest)
    }

    fun iconForTile(id:String):Bitmap? = model.installed[id]?.let { icon(it) }

    /** Render an exact visual snapshot of an App Drawer tile card for Drawer icon-following returns. */
    fun renderDrawerTileSnapshot(span:Span, tileRect:RectF, showLabels:Boolean):Bitmap? {
        if(tileRect.width()<2f || tileRect.height()<2f) return null
        val maxEdge=768f
        val scale=min(1f,maxEdge/max(tileRect.width(),tileRect.height()))
        val bw=(tileRect.width()*scale).roundToInt().coerceAtLeast(2)
        val bh=(tileRect.height()*scale).roundToInt().coerceAtLeast(2)
        return runCatching {
            val bmp=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888)
            val c=Canvas(bmp)
            c.save()
            if(scale<0.999f) c.scale(scale,scale)
            c.translate(-tileRect.left,-tileRect.top)
            paintTile(c,span,tileRect,pressed=false,showLabels=showLabels,press=0f,ignoreMotion=true)
            c.restore()
            bmp
        }.getOrNull()
    }

    fun renderDrawerTileSnapshotById(tileId:String, tileRect:RectF):Bitmap? {
        val showLabels=p.getBoolean("drawer.showLabels",true)
        return renderDrawerTileSnapshot(Span(Tile(tileId),2,2,0,0),tileRect,showLabels)
    }

    /**
     * Render an exact visual snapshot of a desktop tile (themed card surface + relief/glass +
     * icon + label, rectangular custom layout, built-in widget, or third-party widget view)
     * in board coordinates so tile-following Close transitions carry the real tile home.
     */
    fun renderTileSnapshot(id:String, boardRect:RectF):Bitmap? {
        if(id.startsWith("widget/") && id !in widgetMissing) {
            val host = widgetViews[id] ?: return null
            if(host.width <= 0 || host.height <= 0) return null
        }
        if(!::board.isInitialized || boardRect.width()<2f || boardRect.height()<2f) return null
        val span=model.layout.spans.firstOrNull { it.tile.id==id } ?: return null
        val maxEdge=768f
        val scale=min(1f,maxEdge/max(boardRect.width(),boardRect.height()))
        val bw=(boardRect.width()*scale).roundToInt().coerceAtLeast(2)
        val bh=(boardRect.height()*scale).roundToInt().coerceAtLeast(2)
        return runCatching {
            val bmp=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888)
            val c=Canvas(bmp)
            c.save()
            if(scale<0.999f) c.scale(scale,scale)
            c.translate(-boardRect.left,-boardRect.top)
            paintTile(c,span,boardRect,pressed=false,showLabels=visuals.labels,press=0f,ignoreMotion=true)
            c.restore()
            if(id.startsWith("widget/")) {
                widgetViews[id]?.takeIf { it.width>0 && it.height>0 }?.let { wv ->
                    c.save()
                    c.scale(bw.toFloat()/wv.width.toFloat(),bh.toFloat()/wv.height.toFloat())
                    wv.draw(c)
                    c.restore()
                }
            }
            bmp
        }.getOrNull()
    }

    /** Hosted content is a view above the grid and must obey the same handoff as canvas tiles. */
    internal fun setHostedMotionAlpha(id:String, value:Float) {
        val view = widgetViews[id] ?: return
        view.alpha = value
        view.visibility = if(value <= .004f) View.INVISIBLE else View.VISIBLE
    }

    fun iconForPackage(pkg:String?):Bitmap? {
        if(pkg.isNullOrEmpty()) return null
        val match=model.installed.values.firstOrNull { it.component.packageName==pkg } ?: return null
        return icon(match)
    }

    fun isWidgetTileId(id:String?):Boolean =
        id!=null && (id.startsWith("widget/") || id in WidgetTargets.WIDGETS)

    data class DrawerReturnTarget(val tileId:String, val pageView:View, val span:Span, val showLabels:Boolean)

    /** True while the live Garaho App Drawer covers the Home board. */
    fun isDrawerOpen():Boolean = garaho.isGarahoDrawerOpen()

    /** The attached Garaho App Drawer view, used for return-transition mask/zoom bounds. */
    fun currentDrawerView():View? = garaho.currentGarahoDrawerView()

    /** Snap an in-flight drawer enter animation before an app launch measures the drawer. */
    fun settleOpenDrawer() { garaho.settleGarahoDrawerOpen() }

    /** Repaint the live Garaho drawer after Home-side visual changes (theme sync runs via coordinator). */
    @Suppress("UNUSED_PARAMETER")
    fun redrawDrawer(immediate:Boolean=false) {
        if(!isDrawerOpen()) return
        garaho.currentGarahoDrawerView()?.invalidate()
    }

    /**
     * Legacy Span/page-based return target for the retired touch Drawer. The live
     * [zes.grh.garaho.GarahoDrawerView] paints its own entries (there is no [Span] target to return), so
     * Motion's drawer-return fallback uses the saved id / drawer mask icon instead.
     */
    @Suppress("UNUSED_PARAMETER")
    fun resolveDrawerReturnTarget(
        detectedPkg:String?,
        detectedCls:String?,
        savedId:String?,
        savedPkg:String?,
        outRect:RectF
    ):DrawerReturnTarget? = null

    /**
     * Deterministic visibility/transform invariant: whenever neither the lock screen nor the
     * live Garaho drawer covers the home board, guarantee that [board], [widgetLayer] and
     * [root] are visible, opaque and unscaled so returning never leaves a black screen.
     */
    fun ensureDesktopVisible() {
        if(!::board.isInitialized) return
        root.alpha=1f
        root.scaleX=1f; root.scaleY=1f
        root.translationX=0f; root.translationY=0f
        if(lockScreen!=null) return
        val drawerShowing=isDrawerOpen()
        if(!drawerShowing) {
            if(board.visibility!=View.VISIBLE) board.visibility=View.VISIBLE
            board.alpha=1f
            board.scaleX=1f; board.scaleY=1f
            board.translationX=0f; board.translationY=0f
            if(board.width>0 && board.height>0) {
                board.pivotX=board.width*0.5f; board.pivotY=board.height*0.5f
            }
            if(widgetLayer.visibility!=View.VISIBLE) widgetLayer.visibility=View.VISIBLE
            widgetLayer.alpha=1f
            widgetLayer.scaleX=1f; widgetLayer.scaleY=1f
            widgetLayer.translationX=0f; widgetLayer.translationY=0f
            board.invalidate()
        }
    }

    /** Immediately detach the live Garaho drawer when Home is pressed so return plays on the desktop. */
    fun dismissDrawerForReturn() {
        garaho.dismissGarahoDrawerNow()
    }

    /**
     * Resolve which desktop tile (if any) owns the closing app.
     * Preserves exact launched tiles/widgets when the same package returns, matches desktop
     * tiles by exact component or package when switched via Recents, and returns null for
     * drawer-only / non-desktop apps so return animations never follow a wrong icon.
     */
    fun resolveReturnTile(detectedPkg:String?, detectedCls:String?, savedId:String?, savedPkg:String?):String? {
        if(detectedPkg==null) return savedId
        if(savedId!=null && savedPkg!=null && savedPkg==detectedPkg) return savedId
        if(!::board.isInitialized) return null
        if(!detectedCls.isNullOrEmpty()) {
            val comp=ComponentName(detectedPkg,detectedCls)
            val full=comp.flattenToString()
            if(board.hasTile(full)) return full
            val short=comp.flattenToShortString()
            if(board.hasTile(short)) return short
        }
        val prefix="$detectedPkg/"
        val byPkg=model.tiles.firstOrNull { it.id.startsWith(prefix) && board.hasTile(it.id) }
        if(byPkg!=null) return byPkg.id
        for(wid in WidgetTargets.WIDGETS) {
            if(!board.hasTile(wid)) continue
            val raw=WidgetTargets.stored(p,wid)
            if(raw.isNotEmpty() && raw!=WidgetTargets.NONE && raw.startsWith(prefix)) return wid
        }
        val mgr=runCatching { AppWidgetManager.getInstance(this) }.getOrNull()
        if(mgr!=null) {
            for(t in model.tiles) {
                if(!t.id.startsWith("widget/") || !board.hasTile(t.id)) continue
                val appWidgetId=t.id.substringAfter('/').toIntOrNull() ?: continue
                val pkg=runCatching { mgr.getAppWidgetInfo(appWidgetId)?.provider?.packageName }.getOrNull()
                if(pkg==detectedPkg) return t.id
            }
        }
        return null
    }

    private fun screenBoundsFor(source:View, local:RectF):Rect {
        val loc=IntArray(2)
        if(source.isAttachedToWindow) source.getLocationOnScreen(loc)
        return Rect(
            (local.left+loc[0]).roundToInt(),
            (local.top+loc[1]).roundToInt(),
            (local.right+loc[0]).roundToInt(),
            (local.bottom+loc[1]).roundToInt()
        )
    }

    private fun nativeOptions(bounds: Rect?): Bundle? =
        NativeWindowLaunch.options(window.decorView, bounds, NativeMotionPolicy.openStyle(p))

    private fun startNativeIntent(intent: Intent, bounds: Rect?): Boolean {
        val enabled = NativeMotionPolicy.shouldUseNativeOpen(
            p, NativeMotionPolicy.isOpenEnabled(p), p.getBoolean(Fx.ALL_OFF, false))
        val options = if (enabled) nativeOptions(bounds) else null
        if (!enabled) intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        return try {
            if (options == null) startActivity(intent) else startActivity(intent, options)
            true
        } catch (_: android.content.ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            // Unsupported options must not make an otherwise launchable target inaccessible.
            options != null && runCatching { startActivity(intent) }.isSuccess
        }
    }

    private fun startAppNative(app: App, bounds: Rect?) {
        val intent = Intent.makeMainActivity(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (startNativeIntent(intent, bounds)) return
        if (runCatching { launcher.startMainActivity(app.component, user, null, null) }.isFailure) {
            nonHomeReturnPending = false
            motion.suppressNextReturn = false
            failedLaunch()
        }
    }

    fun launch(app:App, rect:RectF?=null, source:Span?=null, sourceView:View=board,
               labels:Boolean=visuals.labels, tileId:String=app.id, sourceIconRect:RectF?=null) {
        val nativeOpen = NativeMotionPolicy.isNativeOpen(p)
        val onHome = appHasHomeTile(app.id)
        val fromDrawer = sourceView !== board
        if (nativeOpen && fromDrawer) settleOpenDrawer()
        // GarahoDrawerView already supplies *screen* coordinates. Board tiles use local ones.
        val nativeBounds = when {
            !nativeOpen -> null
            sourceIconRect != null -> Rect().also { sourceIconRect.roundOut(it) }
            rect != null && !rect.isEmpty -> {
                if (tileId == app.id) measureAppIcon(rect, labels, source) else dest.set(rect)
                screenBoundsFor(sourceView, dest)
            }
            else -> null
        }
        if (!onHome) {
            launchNonHomeApp(app, sourceView, nativeBounds)
            return
        }
        val bounds=if(!nativeOpen && rect!=null && !rect.isEmpty) screenBoundsFor(sourceView,rect) else null
        fun open(options:Bundle?) {
            if (nativeOpen) {
                startAppNative(app, nativeBounds)
                return
            }
            val launchOptions = MaskExitController.launchOptions(this, p, options)
            val maskColor = p.getInt("motion.maskColor", 0).let { if (it == 0) visuals.surface else it }
            runCatching { launcher.startMainActivity(app.component,user,bounds,launchOptions) }
                .onSuccess { MaskExitController.afterLaunched(this, p, maskColor) }
                .onFailure { failedLaunch() }
        }
        if(rect==null) {
            motion.rememberLaunched(tileId,app.component.packageName,sourceView!==board)
            open(null)
            return
        }
        val isAppTile=tileId==app.id
        // Drawer launches supply the EXACT painted drawer-icon rect (DrawerSizePolicy + list
        // inset). Never reuse Home icon math inside a drawer cell: that caused the size jump.
        if(sourceIconRect != null) dest.set(sourceIconRect)
        else if(isAppTile) measureAppIcon(rect,labels,source) else iconBounds(rect,false)
        // Built-in widget tiles (clock/calendar/weather/alarm/music/controls) render live
        // widget surfaces rather than an app icon; never flash the launched target app's icon on them.
        motion.open(rect,dest,tileId,sourceView,if(isAppTile && (!nativeOpen || !NativeMotionPolicy.isNativeClose(p))) icon(app) else null,app.component.packageName,::open)
    }

    /** True only when the app actually has a visible, non-removed Home tile that can anchor zoom. */
    fun appHasHomeTile(id:String):Boolean =
        id !in model.removed && id !in model.hidden && model.tiles.any { it.id==id }

    /**
     * Launch an app that is NOT on the Home grid. Open uses the configured non-home animation
     * (default Slide Up) or pure system native animation when Native Open is selected; on resume,
     * [playNonHomeReturn] plays the configured close style unless Native Close is selected.
     */
    private fun launchNonHomeApp(app:App, sourceView:View, nativeBounds: Rect?) {
        val nativeOpen = NativeMotionPolicy.isNativeOpen(p)
        val nativeClose = NativeMotionPolicy.isNativeClose(p)
        nonHomeReturnPending = !nativeClose
        nonHomeReturnAnimId = NonHomeAppAnimConfig.readClose(p).id
        motion.suppressNextReturn = true
        motion.rememberLaunched(app.id, app.component.packageName, sourceView !== board)
        if (nativeOpen) {
            startAppNative(app, nativeBounds)
            return
        }
        val openAnim = NonHomeAppAnimConfig.openRoute(p, homePresent = false)
        var started = false
        val maskColor = p.getInt("motion.maskColor", 0).let { if (it == 0) visuals.surface else it }
        val maskOptions = MaskExitController.launchOptions(this, p, null)
        runCatching {
            launcher.startMainActivity(app.component, user, null, maskOptions)
            started = true
        }.onFailure { failedLaunch() }
        if (!started) {
            nonHomeReturnPending = false
            motion.suppressNextReturn = false
            return
        }
        MaskExitController.afterLaunched(this, p, maskColor)
        if (maskOptions != null) {
            runCatching { @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
            return
        }
        runCatching {
            if (openAnim != null) {
                @Suppress("DEPRECATION")
                overridePendingTransition(
                    NonHomeAppAnimConfig.enterAnimRes(openAnim),
                    R.anim.launcher_exit_hold
                )
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }

    /**
     * Home physical Call key. Starts the selected system target with the configured non-home
     * open/return animation and mask-exit path (or pure system native when Native mode is active).
     */
    internal fun launchCallKeyAction(): Boolean {
        val action = CallLogLauncher.action(p)
        if (action == CallKeyAction.OFF) return false
        val nativeOpen = NativeMotionPolicy.isNativeOpen(p)
        val nativeClose = NativeMotionPolicy.isNativeClose(p)
        nonHomeReturnPending = !nativeClose
        nonHomeReturnAnimId = NonHomeAppAnimConfig.readClose(p).id
        motion.suppressNextReturn = true
        motion.rememberLaunched("call_log", "call_log", true)
        val target = CallLogLauncher.launchWithFallback(this, p)
        if (target == null) {
            nonHomeReturnPending = false
            motion.suppressNextReturn = false
            return false
        }
        if (nativeOpen) {
            val useSys = NativeMotionPolicy.shouldUseNativeOpen(
                p, NativeMotionPolicy.isOpenEnabled(p), p.getBoolean(Fx.ALL_OFF, false)
            )
            if (!useSys) {
                runCatching { @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
            }
            return true
        }
        runCatching {
            val open = NonHomeAppAnimConfig.openRoute(p, homePresent = false)
            if (open != null) {
                @Suppress("DEPRECATION")
                overridePendingTransition(NonHomeAppAnimConfig.enterAnimRes(open), R.anim.launcher_exit_hold)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
        val maskColor = p.getInt("motion.maskColor", 0).let { if (it == 0) visuals.surface else it }
        MaskExitController.afterLaunched(this, p, maskColor)
        return true
    }

    /** Plays the configured non-home return style on the Home window after an external app. */
    private fun playNonHomeReturn() {
        if (!nonHomeReturnPending) return
        nonHomeReturnPending = false
        if (lockScreen != null || isFinishing || isDestroyed) return
        if (NativeMotionPolicy.isNativeClose(p)) return
        if (p.getBoolean("motion.allOff", false) || p.getBoolean("perf.lowSpecMode", false)) return
        if (!NonHomeAppAnimConfig.closeEnabled(p)) return
        val anim = NonHomeAppAnim.fromId(nonHomeReturnAnimId)
        val dur = (MotionSpec(p).closeDuration * 0.82f).toLong().coerceAtLeast(80L)
        val v = root
        v.animate().cancel()
        v.translationX = 0f; v.translationY = 0f
        v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
        val a = v.animate().setDuration(dur)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.3f))
        when (anim) {
            NonHomeAppAnim.SLIDE_DOWN -> {
                v.translationY = -resources.displayMetrics.heightPixels * 0.10f
                v.alpha = 0.82f
                a.translationY(0f).alpha(1f).start()
            }
            NonHomeAppAnim.SLIDE_UP -> {
                v.translationY = resources.displayMetrics.heightPixels * 0.10f
                v.alpha = 0.82f
                a.translationY(0f).alpha(1f).start()
            }
            NonHomeAppAnim.FADE -> {
                v.alpha = 0f
                a.alpha(1f).start()
            }
            NonHomeAppAnim.SCALE -> {
                v.scaleX = .88f; v.scaleY = .88f; v.alpha = 0f
                a.scaleX(1f).scaleY(1f).alpha(1f).start()
            }
            NonHomeAppAnim.NONE -> {
                v.translationY = 0f; v.alpha = 1f
            }
        }
    }
    fun launchIntentAnimated(intent:Intent,rect:RectF?,tileId:String) {
        val pkg=intent.component?.packageName ?: intent.`package`
            ?: runCatching { packageManager.resolveActivity(intent,0)?.activityInfo?.packageName }.getOrNull()
        val native = NativeMotionPolicy.isNativeOpen(p)
        if (rect == null || rect.isEmpty) {
            motion.rememberLaunched(tileId, pkg, false)
            if (!native) launchIntent(intent)
            else if (!startNativeIntent(intent, null)) failedLaunch()
            return
        }
        iconBounds(rect, false)
        motion.open(rect, dest, tileId, board, null, pkg) { options ->
            if (native) {
                if (!startNativeIntent(intent, screenBoundsFor(board, rect))) failedLaunch()
            } else {
                val launchOptions = MaskExitController.launchOptions(this, p, options)
                val maskColor = p.getInt("motion.maskColor", 0).let { if (it == 0) visuals.surface else it }
                runCatching { startActivity(intent, launchOptions) }
                    .onSuccess { MaskExitController.afterLaunched(this, p, maskColor) }
                    .onFailure { failedLaunch() }
            }
        }
    }
    /** The level widget keeps its drawn buttons actionable; its gaps/edges are tap-target space. */
    private fun onControlButton(px:Float,py:Float,w:Float,h:Float,n:Int,layout:Int):Boolean {
        if(n<=0) return false
        for(i in 0 until n) {
            val cx=ControlsLayout.x(i,n,layout,w)
            val cy=ControlsLayout.y(i,n,layout,h)
            val half=ControlsLayout.side(w,h,layout)*.5f*1.55f
            if(abs(px-cx)<=half && abs(py-cy)<=half) return true
        }
        return false
    }
    fun tap(s:Span,r:RectF,x:Float,y:Float) {
        val id=s.tile.id
        var tx=x; var ty=y
        val tune=widgetTune[id]
        if(tune!=null && r.width()>0f && r.height()>0f && (tune[0]!=1f || tune[1]!=0f || tune[2]!=0f)) {
            // Invert the studio transform before applying the existing padding-normalized
            // hit tests. Taps outside a shrunken/offset content box are background taps.
            val ix=((x*r.width()-tune[1]-r.width()/2f)/tune[0]+r.width()/2f)/r.width()
            val iy=((y*r.height()-tune[2]-r.height()/2f)/tune[0]+r.height()/2f)/r.height()
            if((id=="music" || id=="controls") && (ix !in 0f..1f || iy !in 0f..1f)) {
                WidgetTargets.launch(this,id,r)
                return
            }
            tx=ix; ty=iy
        }
        val pad=widgetPads[id]
        if(pad!=null && r.width()>0f && r.height()>0f) {
            val cw=(r.width()-pad[0]-pad[2]).coerceAtLeast(1f)
            val ch=(r.height()-pad[1]-pad[3]).coerceAtLeast(1f)
            tx=((tx*r.width()-pad[0])/cw).coerceIn(0f,1f)
            ty=((ty*r.height()-pad[1])/ch).coerceIn(0f,1f)
        }
        when(id) {
            "settings" -> settings()
            "drawer" -> drawer()
            "control_center" -> garaho.openControlCenter()
            "weather" -> if(!weather.isConfigured()) weather.settings() else WidgetTargets.launch(this,id,r)
            "clock","calendar","alarm" -> WidgetTargets.launch(this,id,r)
            // The button-free music tile opens the dedicated Music Control page from any
            // spot (the same destination as the keypad OK path in the coordinator).
            "music" -> garaho.openMusicControlScreen()
            "controls" -> {
                val active=ControlsLayout.ordered(ControlsLayout.mask(p.getString(CONTROLS_BUTTONS_KEY,null)))
                val layout=ControlsLayout.layoutOf(p.getInt(CONTROLS_LAYOUT_KEY,ControlsLayout.ROW))
                val cw=(r.width()-(pad?.get(0) ?: 0f)-(pad?.get(2) ?: 0f)).coerceAtLeast(1f)
                val ch=(r.height()-(pad?.get(1) ?: 0f)-(pad?.get(3) ?: 0f)).coerceAtLeast(1f)
                val onButton=ControlsLayout.hit(tx,ty,active.size,layout)>=0 &&
                    onControlButton(tx*cw,ty*ch,cw,ch,active.size,layout)
                if(onButton) controls.click(id,tx,ty,s.h==4) else WidgetTargets.launch(this,id,r)
            }
            else -> model.installed[id]?.let { launch(it,r,source=s) }
        }
    }
    private var spacePicker:SpacePicker?=null
    fun spaceMenu() {
        if(!model.layout.infinite || spacePicker!=null) return
        board.finishEdit()
        Panel(this,getString(R.string.board_infinite)).apply {
            noDraft()
            row(getString(R.string.board_go_space_home),R.drawable.ic_home) { board.first() }
            row(getString(R.string.board_choose_space_home),R.drawable.ic_grid) { chooseSpaceHome() }
            if(!model.all) row(getString(R.string.z_drawer),R.drawable.ic_drawer) { drawer() }
            row(getString(R.string.z_settings),R.drawable.ic_settings) { settings() }
            show()
        }
    }
    fun chooseSpaceHome() {
        if(!model.layout.infinite || spacePicker!=null || lockScreen!=null || isFinishing || isDestroyed) return
        board.finishEdit()
        spacePicker=SpacePicker(this,board,widgetLayer,::finishSpacePicker).also { root.addView(it,-1,-1) }
    }
    private fun finishSpacePicker() {
        val picker=spacePicker ?: return
        spacePicker=null
        root.removeView(picker)
    }
    val locked get()=p.getBoolean("locked",false)
    fun settings() {
        board.finishEdit()
        garaho.openGarahoSettings()
    }
    fun drawer() {
        garaho.openGarahoDrawer()
    }
    // ---------------------------------------------------------------- lock screen
    fun isLockShowing() = lockScreen != null
    fun refreshLockScreen() { lockScreen?.invalidate() }
    /** While the lock page slides up, show the desk underneath (curtain-lift style) and scrub tile entrance. */
    fun revealDeskBehindLock(show:Boolean) {
        if(lockScreen==null) return
        if(::board.isInitialized) board.visibility=if(show) View.VISIBLE else View.INVISIBLE
        widgetLayer.visibility=if(show) View.VISIBLE else View.INVISIBLE
    }
    /** Interactive upward drag on the in-app lock page: softly stage tiles so release has zero snap. */
    fun onLockDrag(progress:Float) {
        if(lockScreen==null) return
        revealDeskBehindLock(true)
        motion.scrubLockEntrance(progress)
    }
    /** Restore desktop state if the user cancelled dragging the in-app lock page. */
    fun cancelLockDrag() {
        motion.cancelLockEntrance()
        revealDeskBehindLock(false)
    }
    /** Show the optional in-launcher lock page above everything (also used by Lock now). */
    fun showLockScreen() {
        if(isFinishing || isDestroyed || lockScreen != null) return
        motion.cancelOpening()
        finishSpacePicker()
        Panel.closeAll()
        motion.closeSettings()
        hiddenSettingsDialog?.dismiss();hiddenSettingsDialog=null
        if(garaho.isGarahoDrawerOpen()) garaho.dismissGarahoDrawerNow()
        board.finishEdit()
        val lock=LockScreen(this,preview=false) { hideLockScreen() }
        lockScreen=lock
        lockArmed=false
        lockUnlockWaveStarted=false
        // The lock page paints the same backdrop itself. Hide the desktop underneath so
        // a system wallpaper (which the page cannot sample) shows through instead of the
        // previous board frame leaking through the transparent parts of the page.
        if(::board.isInitialized) board.visibility=View.INVISIBLE
        widgetLayer.visibility=View.INVISIBLE
        root.addView(lock,FrameLayout.LayoutParams(-1,-1))
        root.bringChildToFront(lock)
        applyLockBars()
        garaho.syncSoftkeys()
        lock.requestApplyInsets()
        lock.invalidate()
    }
    /** Called when the in-app lock page commits its upward unlock slide for a continuous tile entrance. */
    fun beginLockUnlock() {
        if(lockScreen==null || lockUnlockWaveStarted) return
        lockUnlockWaveStarted=true
        revealDeskBehindLock(true)
        motion.commitLockUnlock()
    }
    /** Remove the lock page and restore the desktop's own bar preferences. */
    fun hideLockScreen() {
        lockArmed=false
        val lock=lockScreen ?: return
        val started=lockUnlockWaveStarted
        lockUnlockWaveStarted=false
        lockScreen=null
        (lock.parent as? ViewGroup)?.removeView(lock)
        ensureDesktopVisible()
        bars()
        garaho.syncSoftkeys()
        if(!started) motion.playUnlockEntrance(continuous=false)
    }
    /**
     * Lock screen has independent bar toggles. While it is visible these override
     * Home.bars(); unlocking always restores the desktop preference.
     */
    fun applyLockBars() {
        // Use the lock page's resolved follow-theme ink (LockScreen.currentBarInk) instead of
        // Home's chrome ink so light wallpapers and Glass lightgrey resolve accurately.
        val lockInk = lockScreen?.currentBarInk ?: ink
        val lockLightSurface = androidx.core.graphics.ColorUtils.calculateLuminance(lockInk) < .4
        val light=zes.grh.garaho.StatusBarIconPolicy.darkIcons(p, lockLightSurface)
        val oem=zes.grh.core.keypad.OemSoftkeyBridge.hasOemLockedWhiteStatusIcons(this,window)
        val actualLight=oem || !light
        val showStatus=p.getBoolean("lockscreen.showStatus", false)
        // On the OEM's white-only status icons a light lock surface needs the same soft top
        // shadow Home uses; without it the newly-working showStatus toggle was white-on-light.
        statusBarShadow?.setActive(showStatus && actualLight && lockLightSurface)
        SystemBarsHelper.apply(window, SystemBarsHelper.edgeToEdgeSpec(
            lightIcons = light,
            statusBarColor = Color.TRANSPARENT,
            navigationBarColor = Color.TRANSPARENT,
            hideStatusBars = !showStatus,
            hideNavigationBars = !p.getBoolean("lockscreen.showNav", false)
        ))
        root.requestApplyInsets()
        lockScreen?.requestApplyInsets()
    }
    fun refresh() { model.reflow();board.rebuild();garaho.reloadGarahoDrawer();reconcileWidgetViews();ensureWidgetViews() }
    fun focus(tile:Tile) { refresh();board.goTo(tile.id) }
    /** Remove with the rise-and-fade motion; the model commit runs when it finishes. */
    fun removeTileAnimated(t:Tile) {
        if(!Fx.enabled(p) || !::board.isInitialized) { model.removeTile(t);releaseWidgetTile(t.id);refresh();return }
        board.finishEdit()
        board.animateRemoval(t.id) { model.removeTile(t);releaseWidgetTile(t.id);refresh() }
    }
    fun pin(id:String) {
        if(locked) { toast(R.string.z_locked);return }
        if(id=="settings") p.edit().putBoolean("hideSettings",false).apply()
        val tile=model.tiles.firstOrNull { it.id==id } ?: run {
            val (pw, ph) = zes.grh.core.grid.GarahoGrid.defaultPinSize(id, model.layout.cols)
            Tile(id, pw, ph)
        }.also { model.tiles.add(it) }
        model.removed.remove(id)
        model.hidden.remove(id)
        if(isDrawerOpen()) {
            // Pinning from the drawer must not close it, jump back to the home page, or reset drawer page.
            model.reflow();board.rebuild();reconcileWidgetViews();ensureWidgetViews()
            redrawDrawer()
            toast(R.string.z_pinned)
            board.post { board.animateArrival(id) }
        } else {
            focus(tile)
            board.post { board.animateArrival(tile.id) }
        }
    }
    // ------------------------------------------------------- third-party app widgets
    private fun startWidgetListening() {
        if(hostListening) return
        runCatching { host.startListening() }
            .onSuccess { hostListening=true }
            .onFailure { recordWidgetError("host.startListening", it) }
    }
    private fun stopWidgetListening() {
        if(!hostListening) return
        hostListening=false
        runCatching { host.stopListening() }
    }
    /** Open our in-app widget picker (avoids inconsistent system ACTION_APPWIDGET_PICK dialogs across Android 5–15). */
    fun pickAppWidget() {
        if(locked) { toast(R.string.z_locked); return }
        board.finishEdit()
        val id=runCatching { host.allocateAppWidgetId() }.getOrElse {
            recordWidgetError("allocateAppWidgetId", it)
            toast(R.string.widget_host_failed); return
        }
        pendingWidgetIdMem=id
        p.edit().putInt("pendingWidgetId",id).commit()
        openInAppWidgetPicker(id)
    }
    /** Themed in-app widget picker using AppWidgetManager + bindAppWidgetIdIfAllowed / ACTION_APPWIDGET_BIND. */
    private fun openInAppWidgetPicker(appWidgetId:Int) {
        val mgr=AppWidgetManager.getInstance(this)
        val rawProviders=ArrayList<AppWidgetProviderInfo>()
        runCatching {
            val um=getSystemService(Context.USER_SERVICE) as? android.os.UserManager
            val profiles=um?.userProfiles
            if(!profiles.isNullOrEmpty()) {
                for(prof in profiles) {
                    runCatching { mgr.getInstalledProvidersForProfile(prof) }.getOrNull()?.let { rawProviders.addAll(it) }
                }
            }
        }
        if(rawProviders.isEmpty()) {
            runCatching { mgr.installedProviders }.getOrNull()?.let { rawProviders.addAll(it) }
        }
        val providers=rawProviders
            .filter { it.provider!=null && (it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)!=0 }
            .distinctBy { WidgetProviderPickerModel.dedupeKey(it.profile.toString(),it.provider.flattenToString()) }
            .sortedWith(compareBy<AppWidgetProviderInfo>(
                { runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(it.provider.packageName,0)).toString() }.getOrDefault(it.provider.packageName) },
                { runCatching { it.loadLabel(packageManager) }.getOrDefault("") }
            ))
        if(providers.isEmpty()) {
            pendingWidgetIdMem=0
            p.edit().remove("pendingWidgetId").commit()
            runCatching { host.deleteAppWidgetId(appWidgetId) }
            toast(R.string.widget_host_failed)
            return
        }
        // Keypad-first provider list: the shared vertical ContextMenuDialog (D-pad Up/Down
        // with hold-repeat, 1..9 direct pick, OK select, Back cancel, hang-up handled by
        // KeypadDialog). Binding still goes through the same bindOrRequestWidget flow.
        var picked=false
        val menu=ContextMenuDialog(
            this,KeyConfig(p),getString(R.string.widget_host_add),null,
            visuals.surface,ink,accent,
            onDismissCallback = {
                // ContextMenuDialog dismisses its window and then runs the chosen item's
                // action; the dismiss callback itself is queued. Post the orphan cleanup so a
                // provider choice can claim the allocated ID first and never lose its bind.
                Handler(Looper.getMainLooper()).post {
                    if(WidgetProviderPickerModel.shouldAbandonPendingWidget(
                            picked,appWidgetId,pendingWidgetIdMem,p.getInt("pendingWidgetId",0))) {
                        pendingWidgetIdMem=0
                        p.edit().remove("pendingWidgetId").commit()
                        runCatching { host.deleteAppWidgetId(appWidgetId) }
                    }
                }
            }
        )
        for(info in providers) {
            val appLabel=runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(info.provider.packageName,0)).toString()
            }.getOrDefault(info.provider.packageName)
            val widgetLabel=runCatching { info.loadLabel(packageManager) }.getOrDefault("").trim()
            val (cw,ch)=widgetCells(info)
            menu.add(WidgetProviderPickerModel.rowTitle(appLabel,widgetLabel,cw,ch)) {
                picked=true
                pendingWidgetIdMem=0
                p.edit().remove("pendingWidgetId").commit()
                bindOrRequestWidget(appWidgetId,info)
            }
        }
        menu.show()
    }
    /** Build realistic initial DP dimensions so a widget's very first onUpdate() never sees 0×0. */
    private fun initialWidgetOptions(info:AppWidgetProviderInfo?):Bundle {
        val density=resources.displayMetrics.density.coerceAtLeast(1f)
        val pitch=board.cellPitch()
        val cellDp=if(pitch>0f) pitch/density else 72f
        val (cw,ch)=if(info!=null) widgetCells(info) else (4 to 2)
        val wDp=(cw*cellDp).roundToInt().coerceAtLeast(40)
        val hDp=(ch*cellDp).roundToInt().coerceAtLeast(40)
        return Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        }
    }
    /** Bind an allocated widget ID directly if permitted, else ask Android via ACTION_APPWIDGET_BIND. */
    private fun bindOrRequestWidget(id:Int,info:AppWidgetProviderInfo) {
        bindOrRequestWidget(id,info.provider,info.profile,initialWidgetOptions(info))
    }
    private fun bindOrRequestWidget(
        id:Int,
        provider:ComponentName,
        profile:UserHandle?=null,
        options:Bundle=initialWidgetOptions(null)
    ) {
        val mgr=AppWidgetManager.getInstance(this)
        val bound=runCatching {
            if(profile!=null) mgr.bindAppWidgetIdIfAllowed(id,profile,provider,options)
            else mgr.bindAppWidgetIdIfAllowed(id,provider,options)
        }.getOrDefault(false)
        if(bound) {
            val boundInfo=runCatching { mgr.getAppWidgetInfo(id) }.getOrNull()
            if(boundInfo!=null) configureOrAddWidget(id,boundInfo)
            else { recordWidgetError("bind direct: info==null"); runCatching { host.deleteAppWidgetId(id) }; toast(R.string.widget_host_failed) }
            return
        }
        pendingBindWidgetIdMem=id
        pendingBindProviderMem=provider
        pendingBindProfileMem=profile
        pendingBindOptionsMem=options
        p.edit().putInt("pendingBindWidgetId",id)
            .putString("pendingBindProvider",provider.flattenToString())
            .commit()
        val bindAttempt=runCatching {
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,provider)
                    if(profile!=null) putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE,profile)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS,options)
                },
                REQUEST_BIND_APPWIDGET
            )
        }
        if(bindAttempt.isFailure) {
            recordWidgetError("ACTION_APPWIDGET_BIND", bindAttempt.exceptionOrNull())
            pendingBindWidgetIdMem=0
            pendingBindProviderMem=null
            pendingBindProfileMem=null
            pendingBindOptionsMem=null
            p.edit().remove("pendingBindWidgetId").remove("pendingBindProvider").commit()
            runCatching { host.deleteAppWidgetId(id) }
            toast(R.string.widget_host_failed)
        }
    }
    /** Pick result: verify the id, bind if needed, configure if required, and add a `widget/<id>` tile. */
    private fun widgetPickResult(result:Int,data:Intent?) {
        val id=pendingWidgetIdMem.takeIf { it>0 } ?: p.getInt("pendingWidgetId",0)
        pendingWidgetIdMem=0
        p.edit().remove("pendingWidgetId").commit()
        fun abandon() { if(id!=0) runCatching { host.deleteAppWidgetId(id) } }
        if(result!=RESULT_OK || data==null || id==0) { if(id!=0) abandon(); return }
        val returnedId=data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
        if(returnedId!=id) { abandon(); toast(R.string.widget_host_failed); return }
        val mgr=AppWidgetManager.getInstance(this)
        val info=runCatching { mgr.getAppWidgetInfo(id) }.getOrNull()
        if(info!=null) {
            configureOrAddWidget(id,info)
            return
        }
        // Some system pickers return EXTRA_APPWIDGET_PROVIDER without binding the ID first.
        @Suppress("DEPRECATION")
        val provider=data.getParcelableExtra<ComponentName>(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER)
        if(provider!=null) {
            bindOrRequestWidget(id,provider)
            return
        }
        abandon()
        toast(R.string.widget_host_failed)
    }
    private fun widgetBindResult(result:Int,data:Intent?) {
        val savedId=pendingBindWidgetIdMem.takeIf { it>0 } ?: p.getInt("pendingBindWidgetId",0)
        val id=data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,savedId)?.takeIf { it>0 } ?: savedId
        val savedProv=pendingBindProviderMem
            ?: p.getString("pendingBindProvider",null)?.let { ComponentName.unflattenFromString(it) }
        val savedProfile=pendingBindProfileMem
        val savedOpts=pendingBindOptionsMem ?: initialWidgetOptions(null)
        pendingBindWidgetIdMem=0
        pendingBindProviderMem=null
        pendingBindProfileMem=null
        pendingBindOptionsMem=null
        p.edit().remove("pendingBindWidgetId").remove("pendingBindProvider").commit()
        if(result!=RESULT_OK || id==0) {
            if(id!=0) {
                recordWidgetError("ACTION_APPWIDGET_BIND canceled")
                runCatching { host.deleteAppWidgetId(id) }
            }
            return
        }
        val mgr=AppWidgetManager.getInstance(this)
        var info=runCatching { mgr.getAppWidgetInfo(id) }.getOrNull()
        // Some Android 11-15 builds grant bind permission via ACTION_APPWIDGET_BIND without
        // automatically binding the id; finalize binding once if getAppWidgetInfo is still null.
        if(info==null && savedProv!=null) {
            val finalized=runCatching {
                if(savedProfile!=null) mgr.bindAppWidgetIdIfAllowed(id,savedProfile,savedProv,savedOpts)
                else mgr.bindAppWidgetIdIfAllowed(id,savedProv,savedOpts)
            }.getOrDefault(false)
            if(finalized) info=runCatching { mgr.getAppWidgetInfo(id) }.getOrNull()
        }
        if(info!=null) configureOrAddWidget(id,info)
        else { recordWidgetError("bind result: info==null"); runCatching { host.deleteAppWidgetId(id) }; toast(R.string.widget_host_failed) }
    }
    /** Launch the widget's configuration Activity via AppWidgetHost when required, else add tile now. */
    private fun configureOrAddWidget(id:Int,info:AppWidgetProviderInfo) {
        val optional=Build.VERSION.SDK_INT>=28 &&
            (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)!=0
        if(info.configure!=null && !optional) {
            pendingConfigureWidgetIdMem=id
            p.edit().putInt("pendingConfigureWidgetId",id).commit()
            val ok=launchWidgetConfigure(id,info,REQUEST_CONFIGURE_APPWIDGET)
            if(!ok) {
                recordWidgetError("configure launch failed")
                pendingConfigureWidgetIdMem=0
                p.edit().remove("pendingConfigureWidgetId").commit()
                runCatching { host.deleteAppWidgetId(id) }
                toast(R.string.widget_host_failed)
            }
            return
        }
        addWidgetTile(id,info)
    }
    private fun widgetConfigureOptions():Bundle? {
        if(Build.VERSION.SDK_INT>=34) {
            return runCatching {
                android.app.ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    ).toBundle()
            }.getOrNull()
        }
        return null
    }
    private fun launchWidgetConfigure(id:Int,info:AppWidgetProviderInfo,requestCode:Int):Boolean {
        // AppWidgetHost.startAppWidgetConfigureActivityForResult routes through AppWidgetService
        // so non-exported or profile-owned configure activities work across Android 5–15.
        // Android 14+ requires explicit BAL allowance on the PendingIntent options bundle.
        val opts=widgetConfigureOptions()
        val viaHost=runCatching {
            host.startAppWidgetConfigureActivityForResult(this,id,0,requestCode,opts)
        }.isSuccess
        if(viaHost) return true
        val cmp=info.configure ?: return false
        return runCatching {
            val intent=Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
                component=cmp
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
            }
            if(opts!=null) startActivityForResult(intent,requestCode,opts)
            else startActivityForResult(intent,requestCode)
        }.isSuccess
    }
    /** Create the `widget/<id>` tile and bring its host view to life immediately. */
    private fun addWidgetTile(id:Int,info:AppWidgetProviderInfo) {
        activeAddingWidgetIds.add(id)
        try {
            lastWidgetError=null
            widgetMissing.remove("widget/$id")
            widgetUpdated.remove(id)
            startWidgetListening()
            if(!modelLoaded) {
                // Activity was recreated while the user was in Bind/Configure: wait for reload()
                // so we never save a half-loaded model over the user's real desktop layout.
                pendingAddedWidgets.add(id to info)
                Panel.closeAll()
                return
            }
            val tileId="widget/$id"
            val tile=model.tiles.firstOrNull { it.id==tileId } ?: run {
                val (w,h)=widgetCells(info)
                Tile(tileId,w,h).also { model.tiles.add(it) }
            }
            // Persist the new tile BEFORE closing any open panels so nothing can treat `id` as an orphan.
            model.reflow()
            Panel.closeAll()
            focus(tile)
            board.post {
                ensureWidgetViews()
                widgetsDirty=true
                board.animateArrival(tile.id)
                board.invalidate()
                forceWidgetUpdate(id)
            }
        } finally {
            activeAddingWidgetIds.remove(id)
        }
    }

    /** Long-press on an interactive widget hands the drag to the board. */
    fun beginWidgetDrag(id:String, rawX:Float, rawY:Float) {
        val loc=IntArray(2)
        board.getLocationOnScreen(loc)
        board.beginExternalDrag(id, rawX-loc[0], rawY-loc[1])
    }

    /** Ask the provider to (re)send its RemoteViews via official AppWidgetService options IPC. */
    private fun forceWidgetUpdate(id:Int) {
        if(!widgetUpdated.add(id)) return
        val info=runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(id) }.getOrNull() ?: return
        widgetViews["widget/$id"]?.let { view ->
            val w=if(view.appliedW>0) view.appliedW else view.width
            val h=if(view.appliedH>0) view.appliedH else view.height
            if(w>0 && h>0) {
                commitWidgetSize(view,w,h)
            } else {
                runCatching { AppWidgetManager.getInstance(this).updateAppWidgetOptions(id,initialWidgetOptions(info)) }
            }
        }
        if(Build.VERSION.SDK_INT<31) {
            runCatching {
                sendBroadcast(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                    component=info.provider
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS,intArrayOf(id))
                })
            }
        }
    }
    /** Choose a separate image for the in-app lock page. */
    fun chooseLockWallpaper() {
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type="image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        runCatching { startActivityForResult(intent,541) }.onFailure { toast(R.string.z_unavailable) }
    }
    /**
     * Cell span for a provider's minWidth/minHeight (both in pixels per AppWidgetProviderInfo).
     * Uses the measured grid cell pitch in px when laid out, otherwise 72dp in px; snaps to a
     * size [Tile.parse] accepts so the tile survives a save/load round trip.
     */
    private fun widgetCells(info:AppWidgetProviderInfo):Pair<Int,Int> {
        val pitch=board.cellPitch()
        val density=resources.displayMetrics.density.coerceAtLeast(1f)
        val cellPx=if(pitch>0f) pitch else 72f*density
        val w=max(1,ceil(info.minWidth/cellPx).toInt()).coerceIn(1,16)
        val h=max(1,ceil(info.minHeight/cellPx).toInt()).coerceIn(1,16)
        val sizes=listOf(1 to 1,2 to 2,2 to 1,4 to 2,1 to 2,2 to 4,4 to 4,8 to 8)
        return sizes.minByOrNull { abs(it.first-w)+abs(it.second-h) } ?: (4 to 4)
    }
    /** Commit real DP dimensions to the widget provider so responsive layouts render properly. */
    private fun commitWidgetSize(view:BoardWidgetView,wPx:Int,hPx:Int) {
        if(wPx<=0 || hPx<=0) return
        val d=resources.displayMetrics.density.coerceAtLeast(1f)
        val wDp=(wPx/d).roundToInt().coerceAtLeast(1)
        val hDp=(hPx/d).roundToInt().coerceAtLeast(1)
        view.appliedW=wPx
        view.appliedH=hPx
        val opts=Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,wDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,hDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        }
        runCatching {
            if(Build.VERSION.SDK_INT>=31) {
                view.updateAppWidgetSize(opts,listOf(android.util.SizeF(wDp.toFloat(),hDp.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                view.updateAppWidgetSize(opts,wDp,hDp,wDp,hDp)
            }
        }
    }
    /** Create (and register) the host view for one `widget/<id>` tile; null if provider is missing. */
    private fun createWidgetView(id:String):BoardWidgetView? {
        val appWidgetId=id.substringAfter('/').toIntOrNull() ?: return null
        val info=runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId) }.getOrNull()
        if(info==null) {
            widgetMissing.add(id)
            recordWidgetError("createView($appWidgetId): info==null")
            return null
        }
        widgetMissing.remove(id)
        startWidgetListening()
        val created=runCatching { host.createView(widgetInflationContext(),appWidgetId,info) as? BoardWidgetView }
        if(created.isFailure) {
            recordWidgetError("host.createView($appWidgetId)", created.exceptionOrNull())
            return null
        }
        return created.getOrNull()?.also {
            it.attach(this,board)
            it.tileId=id
            it.widgetId=appWidgetId
            it.setPadding(0,0,0,0)
        }
    }
    /**
     * Inflate and attach any missing [BoardWidgetView]s outside of `onDraw`, giving each one
     * real non-zero `FrameLayout.LayoutParams(w, h)` so its inflated `RemoteViews` children are
     * measured at full tile size rather than collapsing to 0×0.
     */
    fun ensureWidgetViews() {
        if(isFinishing || isDestroyed || !::board.isInitialized) return
        val tiles=model.tiles
        var added=false
        var i=0
        while(i<tiles.size) {
            val id=tiles[i].id
            i++
            if(!id.startsWith("widget/")) continue
            if(widgetViews.containsKey(id)) continue
            val made=createWidgetView(id) ?: continue
            val hasRect=board.tileScreenRect(id,widgetRect,widgetFx)
            val l=if(hasRect) widgetRect.left.roundToInt() else 0
            val t=if(hasRect) widgetRect.top.roundToInt() else 0
            val w=if(hasRect) (widgetRect.right.roundToInt()-l).coerceAtLeast(1)
                else (160f*resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
            val h=if(hasRect) (widgetRect.bottom.roundToInt()-t).coerceAtLeast(1)
                else (160f*resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
            val lp=FrameLayout.LayoutParams(w,h,Gravity.TOP or Gravity.START)
            widgetViews[id]=made
            widgetLayer.addView(made,lp)
            made.measure(
                View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY)
            )
            made.layout(0,0,w,h)
            made.translationX=l.toFloat()
            made.translationY=t.toFloat()
            made.applyCornerRadius(min(visuals.radius,min(w,h)*.5f))
            val alpha=if(hasRect) widgetFx[0] else 0f
            made.alpha=alpha
            made.visibility=if(!hasRect || alpha<=0.004f) View.INVISIBLE else View.VISIBLE
            if(hasRect) commitWidgetSize(made,w,h)
            added=true
        }
        if(added) {
            widgetsDirty=true
            board.invalidate()
        }
    }
    /**
     * Free system app-widget ids that this host still holds but no tile references (left by
     * cancelled bind/configure flows or crashed providers), so they never accumulate as
     * provider-less zombies. Ids currently in a pick/bind/configure flow are kept.
     */
    private fun purgeOrphanWidgetIds() {
        if(Build.VERSION.SDK_INT<26) return
        if(pendingWidgetIdMem>0 || pendingBindWidgetIdMem>0 || pendingConfigureWidgetIdMem>0
            || pendingAddedWidgets.isNotEmpty() || activeAddingWidgetIds.isNotEmpty()) return
        val held=runCatching { host.appWidgetIds }.getOrNull() ?: return
        if(held.isEmpty()) return
        val pending=HashSet<Int>().apply {
            add(p.getInt("pendingWidgetId",0))
            add(p.getInt("pendingBindWidgetId",0))
            add(p.getInt("pendingConfigureWidgetId",0))
            add(pendingWidgetIdMem)
            add(pendingBindWidgetIdMem)
            add(pendingConfigureWidgetIdMem)
            addAll(activeAddingWidgetIds)
            for((wid,_) in pendingAddedWidgets) add(wid)
        }
        val used=HashSet<Int>()
        for(key in listOf("tiles","tilesAll")) {
            val raw=p.getString(key,null) ?: continue
            runCatching {
                val arr=org.json.JSONArray(raw)
                for(i in 0 until arr.length()) {
                    val id=arr.optJSONObject(i)?.optString("id").orEmpty()
                    if(id.startsWith("widget/")) id.substringAfter('/').toIntOrNull()?.let { used.add(it) }
                }
            }.onFailure { return }
        }
        for(t in model.tiles) if(t.id.startsWith("widget/")) t.id.substringAfter('/').toIntOrNull()?.let { used.add(it) }
        for(wid in held) if(wid !in used && wid !in pending) runCatching { host.deleteAppWidgetId(wid) }
    }
    /** Release a widget tile's host view and its system app-widget id. */
    private fun releaseWidgetTile(id:String) {
        if(!id.startsWith("widget/")) return
        zes.grh.garaho.WidgetBgPrefs.remove(p, id)
        widgetMissing.remove(id)
        widgetViews.remove(id)?.let { widgetLayer.removeView(it) }
        val appWidgetId=id.substringAfter('/').toIntOrNull() ?: return
        runCatching { host.deleteAppWidgetId(appWidgetId) }
    }
    /** Drop host views (and free system ids) for widget tiles that left the model. */
    private fun reconcileWidgetViews() {
        if(widgetViews.isEmpty() && widgetMissing.isEmpty()) return
        widgetLive.clear()
        val tiles=model.tiles
        var i=0
        while(i<tiles.size) { val id=tiles[i].id; if(id.startsWith("widget/")) widgetLive.add(id); i++ }
        widgetStale.clear()
        for(key in widgetViews.keys) if(key !in widgetLive) widgetStale.add(key)
        i=0
        while(i<widgetStale.size) { releaseWidgetTile(widgetStale[i]); i++ }
        widgetMissing.retainAll(widgetLive.toSet())
    }
    /**
     * Position and size host views over their tiles. Called from Board.onDraw; gated by
     * [widgetsDirty] and per-view change detection. Uses real LayoutParams + GPU translationX/Y
     * so RemoteViews updates never collapse to 0×0 and scrolling never triggers layout passes.
     * Allocates nothing on the animation path; view creation & size broadcasts are posted outside draw.
     */
    fun syncAppWidgets() {
        if(!widgetsDirty) return
        widgetsDirty=false
        if(isFinishing || isDestroyed || !::board.isInitialized) return
        val tiles=model.tiles
        var any=false
        var i=0
        while(i<tiles.size) { if(tiles[i].id.startsWith("widget/")) { any=true;break }; i++ }
        if(!any && widgetViews.isEmpty()) return
        var needEnsure=false
        widgetLive.clear()
        i=0
        while(i<tiles.size) {
            val id=tiles[i].id
            i++
            if(!id.startsWith("widget/")) continue
            val view=widgetViews[id]
            if(view==null) {
                if(id !in widgetMissing) needEnsure=true
                continue
            }
            if(!board.tileScreenRect(id,widgetRect,widgetFx)) {
                if(view.visibility!=View.INVISIBLE) view.visibility=View.INVISIBLE
                continue
            }
            val l=widgetRect.left.roundToInt(); val t=widgetRect.top.roundToInt()
            val r=widgetRect.right.roundToInt(); val b=widgetRect.bottom.roundToInt()
            val w=r-l; val h=b-t
            if(w<=0 || h<=0) {
                if(view.visibility!=View.INVISIBLE) view.visibility=View.INVISIBLE
                continue
            }
            widgetLive.add(id)
            val alpha=widgetFx[0]*motion.tileAlpha(id)
            val vis=if(alpha<=0.004f) View.INVISIBLE else View.VISIBLE
            if(view.visibility!=vis) view.visibility=vis
            if(view.alpha!=alpha) view.alpha=alpha
            val tx=l.toFloat(); val ty=t.toFloat()
            if(view.translationX!=tx) view.translationX=tx
            if(view.translationY!=ty) view.translationY=ty
            val lp=view.layoutParams as? FrameLayout.LayoutParams
            if(lp!=null && (lp.width!=w || lp.height!=h || view.measuredWidth!=w || view.measuredHeight!=h)) {
                lp.width=w; lp.height=h; lp.gravity=Gravity.TOP or Gravity.START
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY)
                )
                view.layout(0,0,w,h)
                view.post { view.requestLayout() }
            }
            view.applyCornerRadius(min(visuals.radius,min(w,h)*.5f))
            // Commit DP size to the provider only after a resize morph (fx kind 2) settles.
            if(widgetFx[1]==0f && (view.appliedW!=w || view.appliedH!=h)) {
                view.appliedW=w; view.appliedH=h
                view.post { commitWidgetSize(view,w,h) }
            }
        }
        for((key,view) in widgetViews) {
            if(key !in widgetLive && view.visibility!=View.INVISIBLE) view.visibility=View.INVISIBLE
        }
        if(needEnsure && !ensureWidgetsPosted) {
            ensureWidgetsPosted=true
            widgetLayer.post(ensureWidgetsRunnable)
        }
    }

    /** Reused by the keypad sub-grid editor's tile-size chooser so both paths resize identically. */
    internal fun applyTileSize(t:Tile,w:Int,h:Int) {
        val layout=model.layout
        val s=layout.spans.firstOrNull { it.tile.id==t.id }
        val from=board.visibleRect(t.id)
        t.w=w;t.h=h
        model.place(t,s?.x ?: 0,s?.y ?: 0);board.rebuild();board.goTo(t.id)
        if(from!=null) board.post { board.animateResize(t.id,from) }
        val placed=model.layout.spans.firstOrNull { it.tile.id==t.id }
        if(placed!=null && (placed.w!=w || placed.h!=h) && !layout.infinite) {
            val needCols=if(layout.paged) max(layout.cols,w) else layout.cols
            val needRows=max(layout.rows,h)
            toast(getString(R.string.tile_size_grid_too_small,layout.cols,layout.rows,w,h,needCols,needRows))
        }
    }

    /** Opens the provider's configure activity for a hosted AppWidget; keypad-safe entry point. */
    fun configureHostedWidget(tile: Tile): Boolean {
        if (!tile.id.startsWith("widget/")) return false
        val widgetId = tile.id.substringAfter('/').toIntOrNull() ?: return false
        val info = runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId) }.getOrNull()
            ?: return false
        if (info.configure == null) return false
        return launchWidgetConfigure(widgetId, info, REQUEST_RECONFIGURE_APPWIDGET)
    }

    private var lastWindowBarSig=Int.MIN_VALUE
    private var pendingBarsRefresh=false
    private var statusBarShadow:zes.grh.garaho.StatusBarShadowView?=null
    /**
     * Last status-bar top inset actually measured from WindowInsets (0 while hidden, >0 while
     * visible); seeded once from the pre-fix framework fit padding in [clearSystemWindowFits]
     * and refreshed by [statusBarLayoutInsetPx]. Cold-start timing note: this is 0 (or the
     * one-off padding value) before the first inset dispatch, so it is only a fallback cache —
     * it must never override a measured answer or an explicit hide request.
     */
    private var capturedStatusBarInsetPx=0

    /**
     * Layout top inset for Board/Drawer `statusBarTopInsetPx` / Drawer padding, decided by
     * [StatusBarLayoutInsetPolicy] (pure, JVM-tested across API tiers):
     *  - measured WindowInsets: hidden bar -> 0; visible -> the real top (dimen fallback while 0);
     *  - cold start before the first inset dispatch: an explicit `status` hide request means
     *    intentional fullscreen -> 0, otherwise fall back to the real `status_bar_height`
     *    dimen until the measured inset arrives;
     *  - API 21–29 cannot tell "hidden" from "not delivered yet" when the top is 0 (their
     *    compat visibility is derived from the inset), so only an explicit hide request is 0;
     *    API 30+ trusts the platform visibility flag.
     * A measured-visible bar always wins over the hide preference: KYF31's ROM keeps drawing
     * the 54 px bar even when `status=true`, and the grid must still clear it.
     */
    fun statusBarLayoutInsetPx(): Int {
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
        val measured = insets != null
        val visible = insets?.isVisible(androidx.core.view.WindowInsetsCompat.Type.statusBars()) ?: false
        val top = insets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
        if (measured) capturedStatusBarInsetPx = if (visible) top.coerceAtLeast(0) else 0
        val dimen = zes.grh.core.keypad.OemSoftkeyBridge.systemStatusBarHeightPx(this)
        return zes.grh.core.systembars.StatusBarLayoutInsetPolicy.resolve(
            sdkInt = Build.VERSION.SDK_INT,
            insetsMeasured = measured,
            statusBarsVisible = visible,
            measuredTopPx = top,
            hideRequested = p.getBoolean("status", false),
            systemBarHeightPx = if (dimen > 0) dimen else capturedStatusBarInsetPx
        )
    }

    /**
     * API 21–29: AppTheme sets `android:windowActionModeOverlay=true`, so PhoneWindow inflates
     * `screen_simple_overlay_action_mode.xml`, whose framework content root FrameLayout has
     * `android:fitsSystemWindows="true"`. Even though WindowCompat/SystemBarsHelper set
     * the edge-to-edge layout flags and `root.fitsSystemWindows=false`, that non-optional
     * child consumes the 54 px status-bar inset as padding: on KYF31 the content frame started
     * at [0,54] and the window background showed through as the #DDDDDD band, while Board was
     * only 480x704. Clear the flag (and any inset padding already applied) on every ancestor
     * between root and DecorView, then re-dispatch insets. Content then starts at y=0, Board is
     * 480x758 for both Home and Drawer, and its own background covers the status-bar band
     * behind the transparent bar. Board still adds statusBarTopInsetPx to its grid geometry, so
     * the intended top inset below the bar is preserved.
     */
    private fun clearSystemWindowFits() {
        // API 30+ honours WindowCompat.setDecorFitsSystemWindows(false) and needs no walk.
        if (Build.VERSION.SDK_INT >= 30) return
        val decor = window.decorView
        var changed = false
        var observedTop = capturedStatusBarInsetPx
        var p: ViewParent? = root.parent
        while (p is View && p !== decor) {
            val v = p as View
            if (v.paddingTop > observedTop) observedTop = v.paddingTop
            if (v.fitsSystemWindows) {
                v.fitsSystemWindows = false
                changed = true
                // On API 22 fitSystemWindowsInt() had already stored the top inset as padding;
                // clearing the flag alone does not reset that padding on a later dispatch.
                if (v.paddingTop > 0) v.setPadding(v.paddingLeft, 0, v.paddingRight, v.paddingBottom)
            }
            p = v.parent
        }
        if (observedTop > capturedStatusBarInsetPx) capturedStatusBarInsetPx = observedTop
        if (::board.isInitialized) {
            val target = statusBarLayoutInsetPx()
            if (board.statusBarTopInsetPx != target) {
                board.statusBarTopInsetPx = target
                board.rebuild()
            }
        }
        if (changed) decor.requestApplyInsets()
    }

    /** Adds the native status-bar shadow overlay above Home (hidden unless needed). */
    private fun attachStatusBarShadow() {
        if(statusBarShadow!=null) return
        // Anchor at the window top (DecorView), same pattern as KeypadDialog: after the fits
        // fix the old root.parent also starts at 0, but using DecorView keeps the scrim on the
        // real y=0..54 band even if a framework/inset pass repositions the content parent.
        val host=(window.decorView as? ViewGroup) ?: (root.parent as? ViewGroup)
        val lp=FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP)
        val shadow=zes.grh.garaho.StatusBarShadowView(this)
        if(host!=null) host.addView(shadow,lp) else root.addView(shadow,lp)
        statusBarShadow=shadow
    }

    /** True when the native transparent bar needs a soft gradient for light glyphs on a light page. */
    private fun syncStatusBarShadow() {
        val shadow=statusBarShadow ?: return
        val statusHidden=p.getBoolean("status",false)
        if(statusHidden || lockScreen!=null) { shadow.setActive(false); return }
        val style=zes.grh.garaho.SettingsModel.statusBarStyle(p)
        // Keep the transparent bar in true immersive mode, while applying the light-surface
        // readability shadow whenever status icons are light glyphs over a light backdrop.
        // AUTO polarity follows the actual resolved surface (including non-dark Glass solid/custom
        // Home, which resolves light via glassLightAutoDark even when lightGrey is true).
        val customNonFollow=style==zes.grh.garaho.SettingsModel.STATUS_BAR_CUSTOM && !zes.grh.garaho.SettingsModel.statusBarFollowDesktop(p)
        val drawerSurface=if(garahoLazy.isInitialized()) garaho.activeDrawerStatusSurface() else null
        val autoLightSurface=visuals.homeSurfaceIsLight
        val resolvedAutoLight=when {
            customNonFollow -> zes.grh.garaho.OemStatusBarPolicy.autoDarkIcons(zes.grh.garaho.SettingsModel.statusBarCustomColor(p))
            drawerSurface!=null -> drawerSurface.second
            else -> autoLightSurface
        }
        val lightBars=zes.grh.garaho.StatusBarIconPolicy.darkIcons(p,resolvedAutoLight)
        val oem=zes.grh.core.keypad.OemSoftkeyBridge.hasOemLockedWhiteStatusIcons(this,window)
        val actualLight=oem || !lightBars
        val need=if(customNonFollow) {
            val c=zes.grh.garaho.SettingsModel.statusBarCustomColor(p)
            actualLight && zes.grh.garaho.OemStatusBarPolicy.luminance(c)>0.5
        } else if(drawerSurface!=null) {
            actualLight && drawerSurface.second
        } else if(visuals.homeSurfaceIsLight) {
            // A light resolved Home surface always needs the white-icon shadow on OEM panels,
            // including Glass lightgrey solid whose flatBackground colour is the legacy grey.
            actualLight
        } else {
            val wallpaper=visuals.hasWallpaperBackdrop
            zes.grh.garaho.OemStatusBarPolicy.homeShadowNeeded(oem,lightBars,wallpaper,visuals.flatBackground)
        }
        if(need) { shadow.setActive(true); shadow.bringToFront() } else shadow.setActive(false)
    }

    fun applyBarsTo(w:Window, force:Boolean=false) {
        val sc=zes.grh.core.keypad.SoftkeyConfig(p)
        val effEngine=zes.grh.core.keypad.OemSoftkeyBridge.effectiveEngine(this, sc, w)
        val barStyle=zes.grh.garaho.SettingsModel.statusBarStyle(p)
        val pseudo=barStyle==zes.grh.garaho.SettingsModel.STATUS_BAR_PSEUDO ||
            (barStyle==zes.grh.garaho.SettingsModel.STATUS_BAR_CUSTOM && zes.grh.garaho.SettingsModel.statusBarFollowDesktop(p))
        val customNonFollow=barStyle==zes.grh.garaho.SettingsModel.STATUS_BAR_CUSTOM && !zes.grh.garaho.SettingsModel.statusBarFollowDesktop(p)
        val hideStatus=p.getBoolean("status",false)
        val isMain=(w===window)
        val homeBarHidden=isMain && garahoLazy.isInitialized() && garaho.isHomeBottomBarHidden()
        val hideNav=if(effEngine==zes.grh.core.keypad.SoftkeyBarEngine.OEM_NATIVE) homeBarHidden
            else (sc.autoHideSystemNavInCustom || p.getBoolean("nav",true))
        val drawerSurface=if(isMain && garahoLazy.isInitialized()) garaho.activeDrawerStatusSurface() else null
        // AUTO polarity follows the resolved Home/Drawer surface (or explicit custom bar colour when
        // custom non-follow is active): light -> dark icons; dark/legacy lightgrey -> light icons.
        val autoLightSurface = visuals.homeSurfaceIsLight
        val resolvedAutoLight = when {
            customNonFollow -> zes.grh.garaho.OemStatusBarPolicy.autoDarkIcons(zes.grh.garaho.SettingsModel.statusBarCustomColor(p))
            drawerSurface != null -> drawerSurface.second
            else -> autoLightSurface
        }
        val lightBars=zes.grh.garaho.StatusBarIconPolicy.darkIcons(p, resolvedAutoLight)
        val oemLockedWhite=zes.grh.core.keypad.OemSoftkeyBridge.hasOemLockedWhiteStatusIcons(this, w)
        val actualLightIcons=oemLockedWhite || !lightBars
        val targetStatusColor = when {
            hideStatus -> Color.TRANSPARENT
            customNonFollow -> {
                val c=zes.grh.garaho.SettingsModel.statusBarCustomColor(p)
                if(actualLightIcons && zes.grh.garaho.OemStatusBarPolicy.luminance(c)>0.5 &&
                    zes.grh.garaho.OemStatusBarPolicy.shadowEnabled(p)) Color.TRANSPARENT else c
            }
            pseudo -> when {
                drawerSurface != null -> {
                    if (drawerSurface.second && actualLightIcons &&
                        zes.grh.garaho.OemStatusBarPolicy.shadowEnabled(p)) Color.TRANSPARENT
                    else (drawerSurface.first or 0xFF000000.toInt())
                }
                visuals.hasWallpaperBackdrop -> Color.BLACK
                visuals.homeSurfaceIsLight && actualLightIcons &&
                    zes.grh.garaho.OemStatusBarPolicy.shadowEnabled(p) -> Color.TRANSPARENT
                else -> zes.grh.garaho.OemStatusBarPolicy.homeBarColor(false, visuals.flatBackground)
            }
            else -> zes.grh.garaho.StatusBarIconPolicy.statusBarColor(
                prefs = p,
                autoLightSurface = autoLightSurface,
                oemLockedWhiteIcons = oemLockedWhite,
                isDialogSurface = false,
                surfaceColor = visuals.flatBackground
            )
        }
        val sig = (if(hideStatus) 1 else 0) or (if(hideNav) 2 else 0) or (if(lightBars) 4 else 0) or
            (effEngine.id shl 4) xor (targetStatusColor * 31)
        if(effEngine==zes.grh.core.keypad.SoftkeyBarEngine.OEM_NATIVE) {
            if(homeBarHidden) zes.grh.core.keypad.OemSoftkeyBridge.hideSystemGuide(this, w)
            else zes.grh.core.keypad.OemSoftkeyBridge.showSystemGuide(this, w)
        } else if(hideNav) {
            zes.grh.core.keypad.OemSoftkeyBridge.hideSystemGuide(this, w)
        }
        if(isMain && !force && lastWindowBarSig==sig && Build.VERSION.SDK_INT>=30) {
            // Ensure bars stay hidden/shown only if insets genuinely drifted, without forcing WindowManager relayout.
            SystemBarsHelper.syncVisibility(w, hideStatus, hideNav)
            syncStatusBarShadow()
            return
        }
        val targetNavColor=if(effEngine==zes.grh.core.keypad.SoftkeyBarEngine.OEM_NATIVE) Color.BLACK else Color.TRANSPARENT
        SystemBarsHelper.apply(w, SystemBarsHelper.edgeToEdgeSpec(
            lightIcons = lightBars,
            statusBarColor = targetStatusColor,
            navigationBarColor = targetNavColor,
            hideStatusBars = hideStatus,
            hideNavigationBars = hideNav
        ))
        if(isMain) lastWindowBarSig=sig
        if(isMain) syncStatusBarShadow()
    }
    /** Hide system bars on a floating dialog window without altering its dialog frame or layout. */
    private fun applyDialogBars(w:Window) {
        val sc=zes.grh.core.keypad.SoftkeyConfig(p)
        val hideStatus=p.getBoolean("status",false)
        SystemBarsHelper.applyDialogWindowChrome(this, w, sc, hideStatusBar = hideStatus)
    }
    /** Show a dialog without transiently popping out hidden status or navigation bars. */
    fun showDialogKeepingBars(dialog:android.app.Dialog, performShow:()->Unit={ dialog.show() }) {
        // Every caller of this helper is a Settings/child/picker/confirm dialog (or a legacy
        // Home-owned sheet), never one of the four top-level panel roots. Enforce 0ms window
        // transitions here so a plain AlertDialog / legacy Panel cannot inherit a pop-up or
        // bottom-slide animation by default (NumberEdit has its own direct show and also
        // calls applyInstant explicitly).
        zes.grh.garaho.PanelMotion.applyInstant(dialog)
        val w=dialog.window
        val sc=zes.grh.core.keypad.SoftkeyConfig(p)
        val eff=zes.grh.core.keypad.OemSoftkeyBridge.effectiveEngine(this, sc, w)
        val needHide=p.getBoolean("status",false) || (eff==zes.grh.core.keypad.SoftkeyBarEngine.APP_CUSTOM && sc.autoHideSystemNavInCustom)
        val preShowAlert = dialog is android.app.AlertDialog && !dialog.isShowing
        if(w!=null && needHide) {
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            if (!preShowAlert) applyDialogBars(w)
        }
        performShow()
        if(w!=null) {
            applyDialogBars(w)
            if(needHide) w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
    }
    fun bars() {
        applyScreenCorners()
        // Preserve the lock page's independent status-bar flags whenever callers invoke
        // Home.bars() while the lock screen is visible, until hideLockScreen() clears it.
        if (lockScreen != null) {
            applyLockBars()
            return
        }
        applyBarsTo(window, force = true)
    }

    fun font(mode:Int) {
        p.edit().putInt("font",mode).apply()
        if(mode==0 && !FontManager.bundled) toast(R.string.z_missing)
        loadFont()
    }
    fun language(tag:String) {
        // Persist the exact BCP-47 tag (legacy zh-CN/zh-TW/zh-HK/zh-MO values are migrated).
        val canonical=Localization.canonicalTag(tag)
        p.edit().putString("lang",canonical).apply()
        Localization.installProcessLocale(canonical)
        val list=LocaleListCompat.forLanguageTags(canonical)
        if(AppCompatDelegate.getApplicationLocales()==list) recreate()
        else AppCompatDelegate.setApplicationLocales(list)
    }
    fun chooseBackup(read:Boolean) {
        val intent=Intent(if(read) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT)
        intent.type=if(read) "*/*" else "application/json"
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        if(!read) intent.putExtra(Intent.EXTRA_TITLE,"35Garaho.json")
        runCatching { startActivityForResult(intent,if(read) 410 else 411) }.onFailure { toast(R.string.z_unavailable) }
    }
    private fun backupResult(uri:Uri,read:Boolean) {
        scope.launch {
            val result=withContext(Dispatchers.IO) {
                runCatching {
                    if(read) contentResolver.openInputStream(uri)!!.use { Backup.read(it) }
                    else {
                        val wire=Backup.encode(p.all)
                        contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use { it.write(wire) }
                        emptyMap()
                    }
                }
            }
            val data=result.getOrNull()
            if(data==null) toast(R.string.z_failed)
            else if(!read) toast(R.string.z_done)
            else {
                val confirm=android.app.AlertDialog.Builder(this@Home).setTitle(R.string.z_import)
                    .setMessage(R.string.z_confirm).setNegativeButton(R.string.z_cancel,null)
                    .setPositiveButton(R.string.gui_s_023) { _,_ ->
                        val previous=p.getString("lang","")
                        Backup.apply(p,data)
                        val tag=p.getString("lang","").orEmpty()
                        if(previous!=tag) language(tag) else recreate()
                    }.create()
                // Hang-up / global home = Cancel: Backup.apply is not called.
                GlobalHomeNavigator.wirePlainDialog(confirm)
                showDialogKeepingBars(confirm)
            }
        }
    }
    /** Refresh every surface immediately after a fine-grained restore and show its detail. */
    fun afterRestore(previousLanguage:String,message:String) {
        visuals.reload()
        loadFont()
        bars()
        reload()
        weather.start()
        controls.start()
        prepare()
        board.postInvalidateOnAnimation()
        val resultDialog=android.app.AlertDialog.Builder(this)
            .setTitle(R.string.backup_restore_success)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.gui_s_023) { _,_ ->
                val current=p.getString("lang","").orEmpty()
                if(current!=previousLanguage) language(current) else recreate()
            }.create()
        // Hang-up / global home dismisses the result box (no language/full recreate shortcut).
        GlobalHomeNavigator.wirePlainDialog(resultDialog)
        showDialogKeepingBars(resultDialog)
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?) {
        super.onActivityResult(code,result,data)
        if(code==REQUEST_PICK_APPWIDGET) { widgetPickResult(result,data); return }
        if(code==REQUEST_BIND_APPWIDGET) { widgetBindResult(result,data); return }
        if(code==REQUEST_RECONFIGURE_APPWIDGET) {
            widgetMissing.clear()
            widgetsDirty=true
            widgetUpdated.clear()
            startWidgetListening()
            ensureWidgetViews()
            board.invalidate()
            return
        }
        if(code==REQUEST_CONFIGURE_APPWIDGET) {
            val savedId=pendingConfigureWidgetIdMem.takeIf { it>0 } ?: p.getInt("pendingConfigureWidgetId",0)
            val id=data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,savedId)?.takeIf { it>0 } ?: savedId
            pendingConfigureWidgetIdMem=0
            p.edit().remove("pendingConfigureWidgetId").commit()
            if(result==RESULT_OK && id!=0) {
                val info=runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(id) }.getOrNull()
                if(info!=null) addWidgetTile(id,info)
                else { recordWidgetError("configure result: info==null"); runCatching { host.deleteAppWidgetId(id) }; toast(R.string.widget_host_failed) }
            } else if(id!=0) {
                recordWidgetError("configure canceled")
                runCatching { host.deleteAppWidgetId(id) }
            }
            return
        }
        val uri=data?.data?.takeIf { result==RESULT_OK }
        if(code==541 && uri!=null) {
            scope.launch {
                val result=withContext(Dispatchers.IO) { runCatching { BackupArchive.installLockImage(this@Home,uri) } }
                result.onSuccess { lockScreen?.loadWall();refreshLockScreen();toast(R.string.lock_screen_wall_saved) }
                    .onFailure { toast(R.string.z_failed) }
            }
            return
        }
        if(code==BACKUP_EXPORT_REQUEST || code==BACKUP_IMPORT_REQUEST || code==BACKUP_LOCAL_EXPORT_REQUEST) {
            onBackupPickerResult(this,code,uri)
            return
        }
        if(code in 410..411 && uri!=null) backupResult(uri,code==410)
        if(code in 600..699) visuals.result(code,uri)
        if(code==401 && uri!=null) scope.launch {
            val ok=withContext(Dispatchers.IO) { runCatching { FontManager.install(this@Home,uri) }.isSuccess }
            if(ok) font(2) else toast(R.string.z_failed)
        }
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,grants:IntArray) {
        super.onRequestPermissionsResult(code,permissions,grants)
        when(code) {
            502 -> widgets.onPermissionResult()
            503 -> weather.onPermissionResult()
        }
        PermissionsPanel.refreshVisible()
    }
    override fun onStart() {
        super.onStart()
        widgets.start()
        weather.start()
        controls.start()
        widgetMissing.clear()
        startWidgetListening()
        widgetsDirty=true
        widgetUpdated.clear()
        widgetRefreshDue=true
        if(::board.isInitialized) {
            ensureWidgetViews()
            board.invalidate()
        }
    }
    override fun onStop() {
        if(::board.isInitialized) board.removeCallbacks(refreshHostedWidgets)
        motion.stop()
        widgets.stop()
        weather.stop()
        controls.stop()
        stopWidgetListening()
        super.onStop()
    }
    override fun onResume() {
        super.onResume()
        // Re-assert the API 21–29 framework fits fix after dialogs/settings/configuration changes.
        clearSystemWindowFits()
        // Re-assert the window surface contract on every resume. F-03L's OEM idle keyguard
        // keeps Home as the resumed activity and hides the OEM NavigationBar; a solid/custom
        // Home must have no FLAG_SHOW_WALLPAPER + opaque background before it can redraw.
        visuals.updateWindow()
        MaskExitController.cancel()
        if (p.getLong("garaho.blackscreen.wakeAt", 0L) > 0L) {
            p.edit().remove("garaho.blackscreen.wakeAt").apply()
            if (::board.isInitialized) { garaho.keyController.barrier(); garaho.guardHangupTop() }
        }
        PermissionsPanel.refreshVisible()
        if(p.getBoolean("lockscreen.enabled",false) && lockArmed) {
            lockArmed=false
            showLockScreen()
        }
        lockScreen?.armWakeGuard()
        if(::board.isInitialized) garaho.onResume()
        if(homeResetPending && isDrawerOpen()) {
            dismissDrawerForReturn()
        }
        if(::board.isInitialized) {
            ensureDesktopVisible()
            prepare()
        }
        motion.resume(lockScreen!=null, returningToHome=homeResetPending) { keepPage ->
            if(homeResetPending) resetToStart(keepPage)
            ensureDesktopVisible()
            if(pendingBarsRefresh) {
                pendingBarsRefresh=false
                if(lockScreen!=null) applyLockBars() else bars()
            }
            if(widgetRefreshDue && ::board.isInitialized) {
                board.removeCallbacks(refreshHostedWidgets)
                board.postOnAnimation(refreshHostedWidgets)
            }
        }
        playNonHomeReturn()
    }
    override fun dispatchTouchEvent(ev:MotionEvent):Boolean {
        if(::board.isInitialized) garaho.onUserActivity()
        // Any new touch interaction is a "slide": it cancels a pending QWERTY long-press.
        if(::board.isInitialized && ev.actionMasked==MotionEvent.ACTION_DOWN) garaho.cancelQwertyPending()
        if(::board.isInitialized && motion.isTransitioning) return true
        if(::board.isInitialized && homeTouchGestures.onTouch(ev)) return true
        return super.dispatchTouchEvent(ev)
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(::board.isInitialized) garaho.onUserActivity()
        // Physical Call/Dial key on Home → configurable Call Log / Dialer (fresh press only).
        if (lockScreen==null && event.keyCode==KeyEvent.KEYCODE_CALL && ::board.isInitialized) {
            if (event.action==KeyEvent.ACTION_DOWN) { callKeyDown=true; return true }
            if (event.action==KeyEvent.ACTION_UP && callKeyDown) {
                callKeyDown=false
                garaho.launchCallKey()
            }
            return true
        }
        // Global hang-up / end-call → return to Home root. The lock page keeps its own
        // unlock policy and is intentionally not bypassed by this hardware shortcut.
        if(lockScreen==null) {
            // Capture the ALREADY-at-root snapshot on the fresh ACTION_DOWN, before any reset
            // can run. This makes the normal-return and lock branches strictly exclusive.
            var rootAtDown = false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                GlobalHomeNavigator.isHangupKey(event.keyCode, event.scanCode) && ::board.isInitialized) {
                rootAtDown = garaho.isAtHomeTopReady()
            }
            // Consume the ENDCALL DOWN as well as the UP for every hang-up Home owns. On KYF42
            // an unhandled ENDCALL lets KCfpEndKeyManagerService move the Home task to back and
            // system-start a NEW Home task (new Activity => visible theme/wallpaper rebind).
            // Long holds still resolve to "consumed, no action" at UP (never a short action).
            if (GlobalHomeNavigator.handleHangupKey(event, atRootSnapshot = rootAtDown, consumeDown = true)) return true
        }
        if(::board.isInitialized && garaho.dispatchKeyEvent(event, lockScreen)) return true
        return super.dispatchKeyEvent(event)
    }

    /**
     * Touchpad / optical pad / trackball → D-pad. Runs before the default View hierarchy and
     * reads [TouchpadDpadSettings] on every event so a Settings change applies immediately
     * (the accumulator is only reset when the config actually changed). Touchscreen sources are
     * rejected by the policy before any state change, so ordinary touch behaviour is untouched.
     */
    private fun touchpadSceneOrNull():TouchpadScene? = when {
        !::board.isInitialized || lockScreen != null -> null
        garaho.isWidgetKeypadFocusActive() -> null
        garaho.isGarahoDrawerOpen() -> TouchpadScene.DRAWER
        else -> TouchpadScene.HOME
    }

    private fun reloadTouchpadConfig() {
        val cfg = TouchpadDpadSettings.read(p)
        if (cfg != touchpadDpad.config) touchpadDpad.config = cfg
    }

    private fun routeTouchpadResult(result:TouchpadMotionAdapter.Result):Boolean {
        result.step?.let { step -> garaho.onTouchpadStep(step) }
        return result.consumed
    }

    override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean {
        val scene = touchpadSceneOrNull()
        if (scene != null) {
            reloadTouchpadConfig()
            if (touchpadDpad.config.allows(scene)) {
                val result = TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)
                if (routeTouchpadResult(result)) return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchTrackballEvent(event:MotionEvent):Boolean {
        val scene = touchpadSceneOrNull()
        if (scene != null) {
            reloadTouchpadConfig()
            if (touchpadDpad.config.allows(scene)) {
                val result = TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)
                if (routeTouchpadResult(result)) return true
            }
        }
        return super.dispatchTrackballEvent(event)
    }

    override fun onPause() {
        if(::board.isInitialized) garaho.onPause()
        if(::board.isInitialized) touchpadDpad.onGestureEnd()
        if(::board.isInitialized) homeTouchGestures.cancel()
        motion.pause()
        super.onPause()
    }
    /** Called from Motion's (protected) USER_PRESENT receiver after a system unlock. */
    internal fun reassertSurfaceAfterUnlock() {
        visuals.updateWindow()
    }

    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus) return
        clearSystemWindowFits()
        // Keyguard dismiss can return focus without a new onResume (F-03L keeps Home resumed
        // under the idle lock). Re-assert the opaque/solid surface before bars are applied.
        visuals.updateWindow()
        if (notificationWindowPending) {
            notificationWindowPending = false
            syncWindowTransitions()
        }
        if(::board.isInitialized) motion.onWindowReady()
        // Never mutate WindowManager insets/status-bar flags mid-Close animation (which causes
        // Android to flash a transient status-bar shadow strip); defer until transition settles.
        if(lockScreen!=null) applyLockBars()
        else if(::board.isInitialized && motion.isReturning) pendingBarsRefresh=true
        else applyBarsTo(window, force = true)
        if(::board.isInitialized) garaho.onWindowFocusChanged(true)
    }
    private fun isHomeIntent(intent:Intent?) = intent!=null && intent.action==Intent.ACTION_MAIN &&
        intent.hasCategory(Intent.CATEGORY_HOME)

    /**
     * Plain state snapshot for the Hangup no-op fast path. Reads fields only — no layout,
     * window-flag, inset, scroll or drawing work happens here (see [HomeHangupNoopPolicy]).
     */
    private fun hangupNoopState(): HomeHangupNoopPolicy.State = HomeHangupNoopPolicy.State(
        boardReady = ::board.isInitialized,
        finishing = isFinishing || isDestroyed,
        homeResetPending = homeResetPending,
        hiddenSettingsOpen = hiddenSettingsDialog != null,
        spacePickerOpen = spacePicker != null,
        drawerOpen = isDrawerOpen(),
        globalScreensOpen = GlobalHomeNavigator.hasOpenScreens(),
        motionOpening = ::board.isInitialized && motion.isOpening,
        motionReturning = ::board.isInitialized && motion.isReturning,
        livePreviewActive = ::board.isInitialized && garaho.isLivePreviewActive(),
        widgetFocusActive = ::board.isInitialized && garaho.isWidgetKeypadFocusActive(),
        twoLayerGroup = if (::board.isInitialized) garaho.twoLayerGroup() else 0,
        editing = ::board.isInitialized && board.isEditing,
        selectionState = ::board.isInitialized && board.isSelectionState,
        keypadMoving = ::board.isInitialized && board.isKeypadMoving,
        keypadResizing = ::board.isInitialized && board.isKeypadResizing,
        scrolledDown = ::board.isInitialized && board.isScrolledDown(),
        scrollIdle = !::board.isInitialized || board.isScrollIdle(),
        dismissedByThisReturn = GlobalHomeNavigator.lastReturnDismissedCount
    )

    /**
     * True when the current material draws pre-built relief / glass-rim stamps whose size set
     * is prepared in [Visuals] (and therefore overridden while the App Drawer is open).
     * Flat/Modern do not use those stamps.
     */
    private fun materialUsesPreparedStamps(): Boolean {
        val theme = zes.grh.core.theme.ThemePolicy.normalizeTheme(p.getInt("visual.theme", 0))
        return theme == zes.grh.core.theme.ThemePolicy.NEUMORPHISM ||
            theme == zes.grh.core.theme.ThemePolicy.GLASS
    }

    /**
     * Single Home-root reset shared by the hardware hang-up shortcut and the HOME / internal
     * reset intent. All open modals have already been dismissed by [GlobalHomeNavigator].
     * Legacy panels, uncommitted edit / move / resize / live-preview state and the Garaho
     * drawer are closed here; music playback is never stopped, and fresh-press barriers are
     * applied after every transition so the hang-up ACTION_UP cannot activate anything.
     */
    private fun performGlobalHomeReturn() {
        if(!::board.isInitialized) return
        homeResetPending=false
        // Fast path 1 — Hangup at the settled Home root (default state, top, no modal/drawer/
        // edit/preview/selection/scroll): a true visual no-op. Re-applying SystemBarsHelper
        // (window flags + requestApplyInsets), prepare() (wallpaper/stamp rebind),
        // resetForGlobalHome() and the 0-distance smoothScrollToTopForHangup() (moveTo +
        // full board invalidate) was the wallpaper twitch. Only the non-visual fresh-press
        // barrier/guard is refreshed here.
        if (HomeHangupNoopPolicy.isCleanRoot(hangupNoopState())) {
            garaho.onHangupAtSettledRoot()
            return
        }
        motion.cancelOpening()
        finishSpacePicker()
        Panel.closeAll()
        motion.closeSettings()
        hiddenSettingsDialog?.dismiss();hiddenSettingsDialog=null
        val hadDrawer = isDrawerOpen()
        dismissDrawerForReturn()
        board.finishEdit()
        // Fast path 2 — the only transient surface was the in-root App Drawer. Its synchronous
        // dismiss already removed the overlay, restored the desktop view state and re-synced
        // softkeys. Restore Home's own material sizes (the Drawer had prepared its stamp sizes)
        // and stop: no window-flag re-apply, inset pass, scroll animator or full reset needed.
        if (hadDrawer && !isDrawerOpen() && HomeHangupNoopPolicy.isCleanRoot(hangupNoopState())) {
            // Only Neumorphism/Glass hold per-size prebuilt stamps in Visuals; the Drawer
            // prepared its own cell sizes there. Flat/Modern carry no stamps (Modern's
            // wallpaper bitmap is already full-viewport), so re-preparing them would only
            // trigger an async wallpaper/backdrop rebind + changed()->bars() pass.
            if (materialUsesPreparedStamps()) prepare()
            garaho.onHangupAtSettledRoot()
            return
        }
        // Coordinator reset: rollback move/resize/live-preview, leave selection/status-bar/
        // two-layer modes, close Garaho drawer, scroll to top, and re-sync bars.
        garaho.resetForGlobalHome()
        ensureDesktopVisible()
        bars()
        prepare()
        GlobalHomeNavigator.resetHangupTracker()
        garaho.guardHangupTop()
        // A second barrier after the window-focus handoff covers OEM input dispatchers that
        // re-send a trailing ACTION_UP when the modal window is removed.
        board.post { garaho.barrierAfterHomeReturn() }
    }

    /** Executes the configured Home-top Hangup action (only called for a verified ready short press). */
    private fun performHangupTopAction(): Boolean {
        return when (HangupTopActionPolicy.mode(p)) {
            HangupTopMode.OFF -> false
            HangupTopMode.BLACK_SCREEN -> {
                runCatching { startActivity(Intent(this, BlackScreenActivity::class.java)) }
                    .onSuccess { @Suppress("DEPRECATION") overridePendingTransition(0, 0) }
                    .isSuccess
            }
            HangupTopMode.BUILTIN_LOCK -> {
                if (lockScreen != null) false else { showLockScreen(); lockScreen != null }
            }
            HangupTopMode.SYSTEM_LOCK -> {
                val dpm = androidx.core.content.ContextCompat.getSystemService(this, android.app.admin.DevicePolicyManager::class.java)
                val admin = android.content.ComponentName(this, HangupDeviceAdminReceiver::class.java)
                if (dpm != null && runCatching { dpm.isAdminActive(admin) }.getOrDefault(false)) {
                    val ok = runCatching { dpm.lockNow() }.isSuccess
                    if (ok) true else { showHangupLockPermissionPrompt(); true }
                } else {
                    showHangupLockPermissionPrompt()
                    true
                }
            }
        }
    }

    /** Keypad-friendly prompt; one OK jumps to the system Device-Admin authorization screen. */
    private fun showHangupLockPermissionPrompt() {
        val admin = android.content.ComponentName(this, HangupDeviceAdminReceiver::class.java)
        val d = android.app.AlertDialog.Builder(this)
            .setTitle(R.string.settings_v2_hangup_prompt_title)
            .setMessage(R.string.settings_v2_hangup_prompt_msg)
            .setPositiveButton(R.string.settings_v2_hangup_grant) { _, _ ->
                runCatching {
                    startActivity(
                        Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                            .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                            .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                getString(R.string.settings_v2_hangup_prompt_msg))
                    )
                }
            }
            .setNegativeButton(R.string.z_cancel, null)
            .create()
        GlobalHomeNavigator.wirePlainDialog(d)
        runCatching { showDialogKeepingBars(d) }
    }

    /** HOME while already on the launcher: close transient surfaces and optionally return to start page. */
    private fun resetToStart(keepPage:Boolean=false) {
        if(!::board.isInitialized) return
        homeResetPending=false
        Panel.closeAll()
        motion.closeSettings()
        hiddenSettingsDialog?.dismiss();hiddenSettingsDialog=null
        // Let the drawer slide away with its normal closing animation while the desk
        // glides back to the first page underneath, instead of teleporting both.
        if(garaho.isGarahoDrawerOpen()) garaho.closeGarahoDrawer()
        board.finishEdit()
        if(!keepPage) board.first()
        ensureDesktopVisible()
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        motion.cancelOpening()
        finishSpacePicker()
        if(GlobalHomeNavigator.isHomeResetIntent(intent)) {
            // On Kyocera / NextFP feature phones, KCfpEndKeyManagerService intercepts hardware
            // KEYCODE_ENDCALL (scan 116) with ENDKEY_ACTION_GO_HOME and delivers ACTION_MAIN +
            // CATEGORY_HOME directly to onNewIntent() without forwarding ENDCALL to dispatchKeyEvent.
            // When Home is ALREADY focused at top root with zero overlays/dialogs/drawer/edit state
            // and outside the post-navigation guard, route directly into the configured Hangup action
            // (e.g. DevicePolicyManager.lockNow()). Returning from another app has hasWindowFocus()==false
            // so isAtHomeTopReady() is false and never falsely locks.
            if (isHomeIntent(intent) && lockScreen == null && ::board.isInitialized &&
                !isDrawerOpen() && !board.isEditing && garaho.isAtHomeTopReady() &&
                HangupTopActionPolicy.mode(p) != HangupTopMode.OFF
            ) {
                garaho.guardHangupTop()
                if (performHangupTopAction()) {
                    homeResetPending = false
                    return
                }
            }
            // Both ACTION_MAIN+CATEGORY_HOME and our explicit reset action take the same
            // route: close all registered modals, rollback uncommitted edits, reset Home.
            GlobalHomeNavigator.returnToHomeRoot()
            garaho.guardHangupTop()
            homeResetPending=false
        } else if(hasWindowFocus()) {
            if(garaho.isGarahoDrawerOpen()) garaho.dismissGarahoDrawerNow()
            board.finishEdit();ensureDesktopVisible()
        }
    }
    /** Called when the global animation master switch is flipped. */
    fun allOffChanged() {
        if(p.getBoolean(Fx.ALL_OFF,false)) {
            Fx.cancelAll(root)
            board.stopMotionAnimations()
            motion.stopAllAnimations()

        }
        board.invalidate();redrawDrawer()
    }

    override fun onSaveInstanceState(outState:Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCK_SHOWING,lockScreen!=null)
        if(pendingWidgetIdMem>0) outState.putInt("pendingWidgetId",pendingWidgetIdMem)
        if(pendingBindWidgetIdMem>0) outState.putInt("pendingBindWidgetId",pendingBindWidgetIdMem)
        if(pendingConfigureWidgetIdMem>0) outState.putInt("pendingConfigureWidgetId",pendingConfigureWidgetIdMem)
        pendingBindProviderMem?.let { outState.putString("pendingBindProvider",it.flattenToString()) }
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        clearSystemWindowFits()
        zes.grh.core.theme.BackdropBlurCache.invalidate()
        bars()
        if (::board.isInitialized) {
            board.cancelReturnToTopAnimation()
            board.requestLayout()
            board.invalidate()
            garaho.syncSoftkeys()
            redrawDrawer()
        }
    }

    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        // Android's trim levels are ordered non-monotonically (UI_HIDDEN=20 > RUNNING_LOW=10).
        // Never wipe the icon RAM cache on UI-hidden/background: that caused every drawer
        // reopen to re-decode icons. Only trim to half on RUNNING_LOW and clear RAM on
        // RUNNING_CRITICAL / COMPLETE; the disk tier is always retained for instant reload.
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                visuals.clearIconMemoryCache()
                visuals.trim()
                zes.grh.core.theme.BackdropBlurCache.invalidate()
            }
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                visuals.trimIconCacheToHalf()
                zes.grh.core.theme.BackdropBlurCache.invalidate()
            }
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                // Keep icons hot; only drop transient shadow/backdrop caches while hidden.
                visuals.trim()
                zes.grh.core.theme.BackdropBlurCache.invalidate()
            }
        }
    }
    override fun onLowMemory() {
        super.onLowMemory()
        visuals.clearIconMemoryCache()
        visuals.trim()
        zes.grh.core.theme.BackdropBlurCache.invalidate()
    }
    override fun onDestroy() {
        p.unregisterOnSharedPreferenceChangeListener(windowPrefs)
        if(::board.isInitialized) garaho.onDestroy()
        if(::board.isInitialized) homeTouchGestures.cancel()
        GlobalHomeNavigator.dismissAllScreens()
        GlobalHomeNavigator.uninstallHomeReset(this)
        GlobalHomeNavigator.uninstallTopAction(this)
        widgetLayer.removeCallbacks(ensureWidgetsRunnable)
        stopWidgetListening()
        runCatching { unregisterReceiver(lockReceiver) }
        lockScreen=null
        launcher.unregisterCallback(callback)
        finishSpacePicker()
        motion.destroy()
        widgets.destroy()
        weather.destroy()
        controls.destroy()
        visuals.destroy()
        scope.cancel()
        super.onDestroy()
    }
}
