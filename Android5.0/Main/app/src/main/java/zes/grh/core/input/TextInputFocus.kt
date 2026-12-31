package zes.grh.core.input

import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.EditText

/**
 * Detects whether the currently focused view is a text editor.
 *
 * All new non-GARAHO input mappings (TAB cycling, Backspace→Back, Alt/Sym or single-key D-pad
 * letters, custom remaps) are suspended while a text field has focus so typing, selection and
 * Backspace deletion keep their platform behaviour. Existing GARAHO dispatch is untouched.
 */
object TextInputFocus {
    fun isEditing(focused: View?): Boolean {
        var v: View? = focused
        var guard = 0
        while (v != null && guard++ < 64) {
            if (v is EditText || v is AutoCompleteTextView) return true
            v = v.parent as? View
        }
        return false
    }
}
