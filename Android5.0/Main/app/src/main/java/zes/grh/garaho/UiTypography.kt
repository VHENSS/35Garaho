package zes.grh.garaho

import android.graphics.Typeface
import android.widget.TextView
import zes.grh.core.theme.FontManager

/**
 * Restrained classic tile-interface-inspired type hierarchy for the 320dp KYF42 keypad UI.
 *
 * The steps stay close to the Settings page density so a 480×854 screen still fits plenty of
 * rows — only the hierarchy is made clearer, nothing is inflated for a tablet:
 *
 *  - page title   22sp bold, 16dp keyline
 *  - section      12.5sp bold, 0.04em tracking
 *  - row / body   15sp regular
 *  - value        13sp regular (right-aligned)
 *  - hint / note  13sp regular
 *  - numeric readout 26sp bold (numeric entry pages only)
 *
 * The Settings hub, its full-screen choice pages, keypad context menus and the widget editors
 * share these tokens so they read as one UI instead of a collection of unrelated dialogs.
 */
internal object UiTypography {
    /** Page-level heading. The lead's small-screen guidance is 22–24sp. */
    const val PAGE_TITLE_SP = 22f
    /** Section label above groups of rows (12–13sp). */
    const val SECTION_SP = 12.5f
    /** Classic tile-interface-style airy tracking for the small section labels. */
    const val SECTION_TRACKING = 0.04f
    /** Row labels and ordinary body copy: 15sp keeps a 320dp screen dense. */
    const val ROW_SP = 15f
    /** Right-aligned row values and other auxiliary text: 13sp. */
    const val VALUE_SP = 13f
    /** Supporting hints, notes and status lines: 13sp. */
    const val HINT_SP = 13f
    /** Small badges / counters that sit next to a title. */
    const val CAPTION_SP = 12f
    /** Dialog action labels. */
    const val BUTTON_SP = 13f
    /** One large numeric readout on a numeric input page (not a page title). */
    const val DISPLAY_SP = 26f
    /** OpenType feature for lining tabular figures (dynamic numbers never jitter). */
    const val TABULAR_FEATURES = "tnum"

    /** Applies tabular figures to a dynamic numeric value. */
    fun tabular(view: TextView): TextView = view.apply { fontFeatureSettings = TABULAR_FEATURES }

    /** Bold heading face for page titles, section labels and destructive confirmations. */
    fun headingFace(base: Typeface? = FontManager.current): Typeface =
        Typeface.create(base ?: Typeface.DEFAULT, Typeface.BOLD)

    /** Applies the shared page title to a TextView without touching padding or colour. */
    fun stylePageTitle(view: TextView, color: Int, base: Typeface? = FontManager.current): TextView = view.apply {
        textSize = PAGE_TITLE_SP
        typeface = headingFace(base)
        setTextColor(color)
    }

    /**
     * Applies the shared section label to a TextView (accent or muted colour chosen by caller).
     * Tracking matches the Settings hub's compact section headers.
     */
    fun styleSection(view: TextView, color: Int, base: Typeface? = FontManager.current): TextView = view.apply {
        textSize = SECTION_SP
        typeface = headingFace(base)
        letterSpacing = SECTION_TRACKING
        setTextColor(color)
    }
}
