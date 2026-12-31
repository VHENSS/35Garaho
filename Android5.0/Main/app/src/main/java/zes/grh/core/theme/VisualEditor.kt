package zes.grh.core.theme

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import android.widget.LinearLayout
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.icon.IconStore
import zes.grh.core.icon.sampled
import zes.grh.core.icon.writeBitmap
import zes.grh.core.keypad.KeyConfig
import zes.grh.garaho.KeypadColorEditor
import zes.grh.ui.launcher.Home

/** SAF request codes consumed by [Home.onActivityResult] → [VisualEditor.result]. */
private const val WALL = 611
private const val ICON = 612
private const val DYNAMIC_WALL = 613

/** Preferences whose change rebuilds the two-tier icon cache (old `update()` contract). */
private val ICON_RESET_KEYS = setOf("pack", "shape", "uniform", "zoom", "corner", "tint")

/** Preferences that only need a frame repaint (no backdrop / relief rebuild). */
private val LIGHT_KEYS = setOf(
    "accent", "labels", "labelSp", "iconScale", "iconShadow", "iconShadowIntensity",
    "iconShadowOffset", "iconShadowSoft", "iconShadowAngle", "wallDim"
)

/**
 * Coordinator of the theme / icon settings entry points.
 *
 * Historically this class hosted a touch `Sheet` full of `SeekBar` / `SwitchCompat` rows,
 * a `GridView` icon picker and the touch `AppTileEditor`.  Those flows are gone: every
 * public entry point below now opens an original, full-screen physical-keypad screen:
 *
 *  - [themeSettings] → [KeypadThemeEditor] (materials, polarity, accent, wallpaper,
 *    corner radius, Neumorphism lighting, Glass blur, resets);
 *  - [iconSettings] → [KeypadIconEditor] (labels, sizes, shadow, icon pack, shape,
 *    tile layouts, icon cache, resets);
 *  - [editIcon] / [editGlyph] → the same editor's keypad app-icon menu (pick from pack,
 *    import via SAF, restore default).
 *
 * Entry signatures are unchanged, so `GarahoHomeCoordinator` needs no edit.  This class
 * keeps the shared persistence/SAF plumbing: every prefs key, the `visual-picker` transfer
 * marker and the wallpaper / icon import result handling are byte-for-byte compatible
 * with the previous implementation and with the backup catalog.
 */
internal class VisualEditor(
    private val a: Activity, private val prefs: SharedPreferences, private val visuals: Visuals,
    private val icons: IconStore, private val scope: CoroutineScope
) {
    private val transfer = a.getSharedPreferences("visual-picker", Context.MODE_PRIVATE)
    /** Kept for [Visuals]'s theme-change callback; keypad screens re-read prefs on focus. */
    internal fun colorsChanged() = Unit

    private fun toast(id: Int) = Toast.makeText(a, id, Toast.LENGTH_SHORT).show()

    // ---- app UI palette for the keypad screens (same as Settings / Font editor) ---------

    private fun systemNight(): Boolean =
        (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun uiTokens(): InternalBackdropPolicy.Tokens =
        InternalBackdropPolicy.resolveTokens(prefs, systemNight())

    internal fun uiSurface(): Int = uiTokens().surface

    internal fun uiInk(): Int = uiTokens().ink

    internal fun uiAccent(surface: Int): Int {
        val tokens = uiTokens()
        return runCatching {
            DialogFocus.ensureContrast(tokens.accent, surface, 4.5)
        }.getOrDefault(tokens.accent)
    }

    // ---- entry points (signatures kept for GarahoHomeCoordinator) ----------------------

    /** Advanced theme editor; `host` is retained only for the legacy SettingsPanel caller. */
    fun themeSettings(host: LinearLayout? = null) {
        val surface = uiSurface()
        KeypadThemeEditor(a, prefs, visuals, this, surface, uiInk(), uiAccent(surface)).show()
    }

    /** Icons & labels editor; `host` is retained only for the legacy SettingsPanel caller. */
    fun iconSettings(host: LinearLayout? = null) {
        val surface = uiSurface()
        KeypadIconEditor(a, prefs, visuals, icons, this, scope, surface, uiInk(), uiAccent(surface)).show()
    }

    /** App context-menu "Edit icon" → keypad replace-icon flow for one app. */
    fun editIcon(component: ComponentName) {
        val surface = uiSurface()
        KeypadIconEditor(a, prefs, visuals, icons, this, scope, surface, uiInk(), uiAccent(surface))
            .editIcon(component)
    }

    /** Settings/drawer glyph "Edit" → keypad replace-icon flow for a built-in glyph. */
    fun editGlyph(id: String) {
        val surface = uiSurface()
        KeypadIconEditor(a, prefs, visuals, icons, this, scope, surface, uiInk(), uiAccent(surface))
            .editGlyph(id)
    }

    // ---- persistence --------------------------------------------------------------------

    /**
     * Writes `visual.<key>` and applies the historical [Visuals.update] classification:
     * icon-shape keys rebuild the icon cache only, accent/label/shadow keys just repaint,
     * everything else rebuilds the backdrop and relief stamps.
     */
    internal fun applyVisual(key: String, value: Any) {
        val edit = prefs.edit()
        when (value) {
            is Int -> edit.putInt("visual.$key", value)
            is Boolean -> edit.putBoolean("visual.$key", value)
            is String -> edit.putString("visual.$key", value)
        }
        edit.apply()
        val resetIcons = key in ICON_RESET_KEYS
        visuals.update(resetIcons, !resetIcons && key !in LIGHT_KEYS)
    }

    // ---- colour picker ------------------------------------------------------------------

    /** Opens the shared keypad [KeypadColorEditor] against the app UI surface. */
    internal fun pickColor(title: String, current: Int, commit: (Int) -> Unit) {
        val surface = uiSurface()
        KeypadColorEditor(
            activity = a,
            prefs = prefs,
            keyConfig = KeyConfig(prefs),
            title = title,
            initialColor = current or 0xFF000000.toInt(),
            defaultColor = current or 0xFF000000.toInt(),
            allowAlpha = false,
            allowFollowTheme = false,
            surfaceColor = surface,
            inkColor = uiInk(),
            accentColor = uiAccent(surface),
            onCommit = { chosen -> if (chosen != 0) commit(chosen or 0xFF000000.toInt()) }
        ).show()
    }

    // ---- SAF imports / results ----------------------------------------------------------

    internal fun openWallpaperPicker() = open(WALL)

    internal fun beginIconImport(component: ComponentName) {
        transfer.edit().putString("component", component.flattenToString()).apply()
        open(ICON)
    }

    internal fun beginGlyphImport(id: String) {
        transfer.edit().putString("glyph", id).apply()
        open(ICON)
    }

    @Suppress("DEPRECATION")
    private fun open(code: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (code == ICON) "*/*" else "image/*"
            if (code == WALL || code == DYNAMIC_WALL) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
        }
        runCatching { a.startActivityForResult(intent, code) }.onFailure { toast(R.string.v_failed) }
    }

    /**
     * Applies an icon/reset/import mutation on the IO dispatcher and then invalidates the
     * icon cache; fully compatible with the previous `writeAsset` post-conditions.
     */
    internal fun writeAsset(wallKey: String? = null, action: () -> Unit) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { action() }.isSuccess }
            if (!ok) {
                toast(R.string.v_failed)
            } else if (wallKey != null) {
                applyVisual(wallKey, 2)
            } else {
                visuals.update(reloadIcons = true, repaint = false)
            }
        }
    }

    /** Result callback for the SAF pickers retained by [Home.onActivityResult] (600..699). */
    fun result(code: Int, uri: Uri?) {
        if (code == ICON) {
            val glyph = transfer.getString("glyph", "").orEmpty()
            if (glyph.isNotEmpty()) {
                transfer.edit().remove("glyph").apply()
                if (uri != null) writeAsset { icons.importGlyph(glyph, uri) }
                return
            }
            val key = transfer.getString("component", "").orEmpty()
            transfer.edit().remove("component").apply()
            val component = ComponentName.unflattenFromString(key) ?: return
            if (uri != null) writeAsset { icons.importFile(component, uri) }
        } else if ((code == WALL || code == DYNAMIC_WALL) && uri != null) {
            val dynamic = code == DYNAMIC_WALL
            // Remember the source SAF URI for provenance/backup; the bitmap is still copied
            // into app-private files so the wallpaper survives lost grants and restores.
            runCatching {
                a.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.edit().putString(
                if (dynamic) "visual.dynamicWallUri" else "visual.wallUri", uri.toString()
            ).apply()
            writeAsset(if (dynamic) "dynamicWall" else "wall") {
                val bitmap = sampled(2160) { a.contentResolver.openInputStream(uri) }
                try {
                    writeBitmap(Backdrop.image(a, dynamic), requireNotNull(bitmap))
                } finally {
                    bitmap?.recycle()
                }
            }
        }
    }
}
