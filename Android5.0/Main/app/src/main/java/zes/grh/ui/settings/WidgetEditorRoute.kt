package zes.grh.ui.settings

import zes.grh.widget.WidgetParts

/**
 * Single routing policy for every built-in widget editor.
 *
 * Clock keeps its dedicated per-block [zes.grh.widget.clock.ClockEditor] (`widgets.editClock`);
 * every other built-in widget (calendar, weather, alarm, music, controls) opens the keypad-first
 * full-screen [zes.grh.garaho.KeypadSubGridEditorDialog]. The old touch popup
 * ([WidgetLayoutEditor]) never opens for a built-in widget: its [WidgetLayoutEditor.show] entry
 * point forwards to this same policy for legacy callers (Settings panels, WidgetStudio, etc.).
 */
internal enum class WidgetEditorKind {
    /** The clock block editor (`Home.widgets.editClock`). */
    CLOCK,
    /** The keypad-first full-screen sub-grid editor (`garaho.openKeypadSubGridEditor(span)`). */
    KEYPAD_SUBGRID,
    /** Not a built-in component: the caller keeps its own non-widget path. */
    NONE
}

internal object WidgetEditorRoute {
    const val CLOCK_ID = "clock"

    fun kindFor(tileId: String): WidgetEditorKind = when (tileId) {
        CLOCK_ID -> WidgetEditorKind.CLOCK
        in WidgetParts.parts.keys -> WidgetEditorKind.KEYPAD_SUBGRID
        else -> WidgetEditorKind.NONE
    }

    /** True for the six built-in components (clock plus the five [WidgetParts.parts] widgets). */
    fun isBuiltIn(tileId: String): Boolean = kindFor(tileId) != WidgetEditorKind.NONE
}
