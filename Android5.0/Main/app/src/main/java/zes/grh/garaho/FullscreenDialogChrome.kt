package zes.grh.garaho

import android.app.Activity
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeySlotPolicy
import zes.grh.core.theme.DialogFocus

/**
 * Shared chrome for the last full-screen keypad pages (Settings numeric editor, Home tile
 * background / album-cover radius editors and the auto-brightness confirmation).
 *
 * The pages reuse the Settings composition instead of a floating rounded window: one flat
 * surface, a 22sp neutral page title on the 16dp keyline, full-width MD2 tonal focus rows,
 * a bound bottom [SoftkeyBarView] and the shared instant page transition.
 */
internal object FullscreenDialogChrome {
    /** 22sp neutral page title, 16dp left/right keyline, 12dp block top padding. */
    fun title(activity: Activity, text: String, ink: Int, dp: (Int) -> Int): TextView =
        TextView(activity).apply {
            this.text = text
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(ink)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }

    /** Contrast-safe accent text on the flat page surface (WCAG text contrast). */
    fun accentText(accent: Int, surface: Int): Int =
        runCatching { DialogFocus.ensureContrast(accent, surface, DialogFocus.MIN_TEXT_CONTRAST) }
            .getOrDefault(accent)

    /**
     * Quiet MD2 focus for editor rows: a full-width tonal accent wash with no outline, matching
     * the Settings list so these pages read as the same surface rather than a legacy dialog.
     */
    fun applyFlatRowFocus(row: View, focused: Boolean, surface: Int, accent: Int) {
        val dark = DialogFocus.isDarkSurface(surface)
        row.setBackgroundColor(
            if (focused) ColorUtils.setAlphaComponent(accent, if (dark) 42 else 28)
            else Color.TRANSPARENT
        )
    }

    /**
     * Makes touch taps on the bottom bar run the exact same listener path as the physical
     * softkeys. Dialog-owned bars were previously display-only (no `onSlotClick`), leaving
     * touch users unable to activate the OK / Back labels.
     */
    fun bindSoftkeyTaps(dialog: KeypadDialog, bar: SoftkeyBarView) {
        bar.onSlotClick = { slot ->
            val listener = dialog.keyController.listener
            if (listener != null && listener.onShortPress(SoftkeySlotPolicy.logicalKey(slot))) {
                bar.pulse(slot.barIndex)
            }
        }
    }
}
