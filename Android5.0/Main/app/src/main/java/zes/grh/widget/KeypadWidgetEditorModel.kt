package zes.grh.widget

/**
 * Pure keypad navigation arithmetic shared by the keypad-first Calendar and Alarm widget editors.
 *
 * No Android types live here so the row traversal, wrap-around and accelerating D-pad repeat can
 * be pinned down by plain JVM unit tests. The multiplier thresholds intentionally match the
 * Clock Editor family ([zes.grh.widget.clock.clockEditorRepeatMultiplier]) so holding a D-pad
 * direction behaves the same in every widget sub-page.
 */
internal object KeypadWidgetEditorMath {
    /** Accelerating D-pad repeat multiplier: 1 -> 2 -> 5 -> 10 for long holds. */
    fun repeatMultiplier(repeatCount: Int): Int = when {
        repeatCount >= 16 -> 10
        repeatCount >= 8 -> 5
        repeatCount >= 3 -> 2
        else -> 1
    }

    /** Wraps [index] into `0 until count`; an empty row list safely returns 0. */
    fun wrap(index: Int, count: Int): Int = if (count <= 0) 0 else ((index % count) + count) % count
}
