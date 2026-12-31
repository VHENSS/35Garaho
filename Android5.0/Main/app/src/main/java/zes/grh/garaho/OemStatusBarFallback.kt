package zes.grh.garaho

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import zes.grh.core.keypad.OemSoftkeyBridge
import kotlin.math.roundToInt

/**
 * Status-bar readability options for OEM SystemUIs that ignore Android's light-status-bar request
 * (KYF42's white-only icons). Both are opt-in and neither removes the real system bar in the
 * default path:
 *
 *  - "status bar shadow": keeps the transparent native status bar and draws a soft top gradient
 *    behind its light glyphs, exactly like OEM readability scrims.
 *  - "pseudo-immersive bar": a manual compatibility option that keeps the REAL native status
 *    bar and sets its background colour to the active page colour (opaque colour block).
 *    Glyph polarity still uses the standard Android window flags; on KYF42 these remain white.
 */
internal object OemStatusBarPolicy {
    fun style(p: SharedPreferences): Int = SettingsModel.statusBarStyle(p)
    fun pseudoEnabled(p: SharedPreferences): Boolean = SettingsModel.statusBarStyle(p) == SettingsModel.STATUS_BAR_PSEUDO
    fun shadowEnabled(p: SharedPreferences): Boolean = SettingsModel.statusBarStyle(p) != SettingsModel.STATUS_BAR_IMMERSIVE
    fun customMode(p: SharedPreferences): Boolean =
        SettingsModel.statusBarStyle(p) == SettingsModel.STATUS_BAR_CUSTOM &&
            !SettingsModel.statusBarFollowDesktop(p)
    fun followDesktopMode(p: SharedPreferences): Boolean =
        SettingsModel.statusBarStyle(p) == SettingsModel.STATUS_BAR_CUSTOM &&
            SettingsModel.statusBarFollowDesktop(p)
    fun customColor(p: SharedPreferences): Int = SettingsModel.statusBarCustomColor(p)

    fun luminance(color: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin((color shr 16) and 0xFF) +
            0.7152 * lin((color shr 8) and 0xFF) + 0.0722 * lin(color and 0xFF)
    }

    fun autoDarkIcons(barColor: Int): Boolean = luminance(barColor) > 0.5

    fun homeBarColor(wallpaper: Boolean, solidBackground: Int): Int =
        if (wallpaper) Color.BLACK else solidBackground

    /**
     * Whether the native transparent bar needs a soft shadow for readability: its actual glyphs
     * will be light (OEM white-only, or the app requested light glyphs) and the backdrop is light.
     */
    fun nativeShadowNeeded(oemWhiteOnly: Boolean, requestedDarkIcons: Boolean, surface: Int): Boolean {
        val actualLight = oemWhiteOnly || !requestedDarkIcons
        return actualLight && luminance(surface) > 0.35
    }

    fun homeShadowNeeded(oemWhiteOnly: Boolean, requestedDarkIcons: Boolean, wallpaper: Boolean, solid: Int): Boolean =
        nativeShadowNeeded(oemWhiteOnly, requestedDarkIcons, solid) || (wallpaper && (oemWhiteOnly || !requestedDarkIcons))

    /**
     * Pure-JVM decision for whether Home (or an attached in-root App Drawer) should activate
     * [StatusBarShadowView].
     *
     * True Immersive ([SettingsModel.STATUS_BAR_IMMERSIVE]) never renders an app-drawn shadow or
     * gradient band on any surface. Shadow mode ([SettingsModel.STATUS_BAR_SHADOW]) renders the
     * top readability gradient only when actual glyphs are light over a light or wallpaper surface.
     * Pseudo / Follow-Desktop skips the shadow over wallpapers (where the bar is opaque black)
     * and Custom non-follow enables it only for bright custom colours with light glyphs.
     */
    fun homeShadowActive(
        style: Int,
        followDesktop: Boolean,
        customColor: Int,
        statusHidden: Boolean,
        lockShowing: Boolean,
        oemWhiteOnly: Boolean,
        requestedDarkIcons: Boolean,
        drawerLightSurface: Boolean?,
        homeSurfaceIsLight: Boolean,
        hasWallpaperBackdrop: Boolean,
        flatBackground: Int
    ): Boolean {
        if (statusHidden || lockShowing) return false
        if (style == SettingsModel.STATUS_BAR_IMMERSIVE) return false
        val actualLight = oemWhiteOnly || !requestedDarkIcons
        if (!actualLight) return false
        val customNonFollow = style == SettingsModel.STATUS_BAR_CUSTOM && !followDesktop
        if (customNonFollow) {
            return luminance(customColor) > 0.5
        }
        val pseudoBlock = style == SettingsModel.STATUS_BAR_PSEUDO ||
            (style == SettingsModel.STATUS_BAR_CUSTOM && followDesktop)
        if (drawerLightSurface != null) {
            return drawerLightSurface
        }
        if (pseudoBlock) {
            if (hasWallpaperBackdrop) return false
            return homeSurfaceIsLight || nativeShadowNeeded(oemWhiteOnly, requestedDarkIcons, flatBackground)
        }
        if (homeSurfaceIsLight) return true
        return homeShadowNeeded(oemWhiteOnly, requestedDarkIcons, hasWallpaperBackdrop, flatBackground)
    }

    /**
     * Pure-JVM decision for whether the in-launcher LockScreen should activate [StatusBarShadowView].
     * True Immersive never draws a top shadow; other styles keep readability shadow for light glyphs
     * over a light lock surface when the lock status bar is shown.
     */
    fun lockShadowActive(
        style: Int,
        showStatus: Boolean,
        oemWhiteOnly: Boolean,
        requestedDarkIcons: Boolean,
        lockLightSurface: Boolean
    ): Boolean {
        if (!showStatus || style == SettingsModel.STATUS_BAR_IMMERSIVE) return false
        val actualLight = oemWhiteOnly || !requestedDarkIcons
        return actualLight && lockLightSurface
    }

    /**
     * Resolves the effective backdrop colour behind a full-screen dialog's status bar,
     * accounting for explicit non-follow custom colours and Follow-Home frosted backdrops.
     */
    fun dialogEffectiveSurface(
        prefs: SharedPreferences,
        followBackdrop: Boolean,
        followTextIsBlack: Boolean,
        windowBgColor: Int
    ): Int = when {
        customMode(prefs) -> customColor(prefs)
        followBackdrop -> if (followTextIsBlack) Color.WHITE else 0xFF121212.toInt()
        else -> windowBgColor
    }

    /**
     * Pure-JVM decision for whether a full-screen dialog needs the top status-bar shadow.
     * True Immersive never draws a shadow; other styles match [StatusBarIconPolicy.statusBarColor]
     * so dark Follow-Home backdrops and dark custom colours never receive a redundant shadow band.
     */
    fun dialogShadowNeeded(
        prefs: SharedPreferences,
        fullscreenWindow: Boolean,
        statusHidden: Boolean,
        oemWhiteOnly: Boolean,
        requestedDarkIcons: Boolean,
        followBackdrop: Boolean,
        followTextIsBlack: Boolean,
        windowBgColor: Int
    ): Boolean {
        if (!fullscreenWindow || statusHidden) return false
        if (style(prefs) == SettingsModel.STATUS_BAR_IMMERSIVE) return false
        if (!shadowEnabled(prefs) && !pseudoEnabled(prefs)) return false
        val surface = dialogEffectiveSurface(prefs, followBackdrop, followTextIsBlack, windowBgColor)
        return luminance(surface) > 0.5 && nativeShadowNeeded(oemWhiteOnly, requestedDarkIcons, surface)
    }
}

/**
 * Soft OEM-style top gradient behind the native status bar's light glyphs. It has no background
 * outside the fade, so the native transparent status bar keeps rendering the real system icons.
 */
internal class StatusBarShadowView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint()
    private var active = false
    private var shader: Shader? = null

    fun setActive(active: Boolean) {
        if (this.active == active) return
        this.active = active
        visibility = if (active) VISIBLE else GONE
        if (active) bringToFront()
        invalidate()
    }

    init {
        visibility = GONE
        isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
    }

    override fun onMeasure(w: Int, h: Int) {
        val sb = OemSoftkeyBridge.systemStatusBarHeightPx(context).takeIf { it > 0 } ?: (24 * density).roundToInt()
        setMeasuredDimension(MeasureSpec.getSize(w), sb + (18 * density).roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shader = if (h > 0) LinearGradient(0f, 0f, 0f, h.toFloat(),
            0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP) else null
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        val h = height.toFloat(); if (h <= 0f) return
        paint.shader = shader ?: LinearGradient(0f, 0f, 0f, h, 0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP).also { shader = it }
        canvas.drawRect(0f, 0f, width.toFloat(), h, paint)
    }
}
