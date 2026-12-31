package zes.grh.garaho

/**
 * Selectable drawer open/close styles. Open order: SLIDE_UP(default), SLIDE_DOWN,
 * CENTER_SCALE, FADE. Close order: SLIDE_DOWN(default), SLIDE_UP, CENTER_SCALE, FADE.
 * Unknown persisted ids safely fall back to the documented default.
 */
enum class DrawerAnimStyle(val id: Int) {
    SLIDE_UP(0),
    SLIDE_DOWN(1),
    CENTER_SCALE(2),
    FADE(3);

    companion object {
        fun fromId(id: Int): DrawerAnimStyle = values().firstOrNull { it.id == id } ?: SLIDE_UP
        fun fromIdClose(id: Int): DrawerAnimStyle = values().firstOrNull { it.id == id } ?: SLIDE_DOWN
        val openOptions: List<DrawerAnimStyle> = listOf(SLIDE_UP, SLIDE_DOWN, CENTER_SCALE, FADE)
        val closeOptions: List<DrawerAnimStyle> = listOf(SLIDE_DOWN, SLIDE_UP, CENTER_SCALE, FADE)
    }
}
