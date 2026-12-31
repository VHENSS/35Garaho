package zes.grh.ui.settings

import zes.grh.garaho.KeypadLockScreenEditor
import zes.grh.ui.launcher.Home

/**
 * Entry point for the in-launcher lock-page appearance settings.
 *
 * The old touch-first settings page has been replaced by [KeypadLockScreenEditor]: a
 * full-screen, 100% physical-keypad editor built on the shared
 * [zes.grh.core.keypad.KeypadDialog], [zes.grh.garaho.OptionPickerPopup] /
 * [zes.grh.garaho.ContextMenuDialog] pages, the existing numeric input, the shared keypad
 * text page and the existing [zes.grh.garaho.KeypadColorEditor], with a pinned live
 * [zes.grh.ui.launcher.LockScreen] preview.
 *
 * The signature is unchanged so [zes.grh.garaho.GarahoHomeCoordinator] needs no edit. Every
 * preference key, the `.vhlbackup` coverage, Reset.Group.LOCKSCREEN semantics and the
 * Save / Cancel rollback of the old draft are preserved — see
 * [zes.grh.garaho.LockScreenEditorModel] for the complete key / row / snapshot contract.
 */
object LockScreenSettings {
    const val TAG = "LockScreenSettings"

    /** Shows the keypad-first lock-screen appearance editor. */
    fun show(h: Home) {
        if (h.isFinishing || h.isDestroyed) return
        KeypadLockScreenEditor(h).show()
    }
}
