package zes.grh.ui.settings

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BulletSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import zes.grh.BuildConfig
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import zes.grh.ui.launcher.Home
import java.util.Locale
import kotlin.math.max

/**
 * Full-screen, physical-keypad-first reader for the localized User Guide and Software
 * Overview (the 8 guide chapters and the 6 overview chapters, both all-or-nothing content
 * arrays from `guide.xml`).
 *
 * Keypad model
 * ------------
 * Every on-screen piece of text is a focus stop in one ordered [ScrollView]; D-pad Up/Down
 * steps through the lead, chapter headers, the opened chapter's headings/bullets, the
 * cross-link to the other document and the footer. The focused stop is always scrolled into
 * view (top-aligned, like an e-reader) so nothing depends on a touch screen or a stalk.
 *
 *  - OK on a chapter header opens/closes the accordion chapter (one chapter open at a time).
 *  - OK on prose (lead / body / footer) turns to the next stop; a block taller than the
 *    viewport pages down inside itself first.
 *  - D-pad Left/Right (and the left softkey / top-right softkey) jump between chapter headers.
 *  - OK on the final "other document" row switches Guide <-> Overview in the same reader.
 *  - Back, the right softkey and the hardware hang-up key close the reader.
 *
 * The exact same [GuideStop] order drives focus, scroll targets and OK actions, so the
 * cursor cannot drift away from the highlighted row. Chapter state/expand labels and the
 * screen-reader description reuse the existing `guide_state_*`, `guide_expand_action`,
 * `guide_collapse_action`, `guide_a11y` and `guide_footer` strings; the compact key legend
 * reuses the existing localized `garaho_font_editor_hint`.
 */
internal class KeypadGuideReader(
    private val home: Home,
    private val overview: Boolean
) {
    private val style = KeypadReaderStyle(home)
    private val dialog = KeypadDialog(home, KeyConfig(home.p), home.p)

    private val docTitleRes: Int = if (overview) R.string.z_overview else R.string.z_guide
    private val leadRes: Int = if (overview) R.string.overview_lead else R.string.guide_lead
    private val titlesRes: Int = if (overview) R.array.overview_titles else R.array.guide_titles
    private val bodiesRes: Int = if (overview) R.array.overview_bodies else R.array.guide_bodies

    private val titles: Array<String> = home.resources.getStringArray(titlesRes)
    private val bodies: Array<String> = home.resources.getStringArray(bodiesRes)
    private val chapterCount: Int = minOf(titles.size, bodies.size)
    private val chunks: List<List<GuideBodyChunk>> =
        (0 until chapterCount).map { GuideSections.chunks(bodies[it]) }
    private val state = GuideReaderState(
        chapterCount = chapterCount,
        chunkCounts = chunks.map { it.size }
    )

    private class StopBinding(val root: View, val texts: List<Pair<TextView, Int>>)

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var softBar: SoftkeyBarView
    private lateinit var headerView: LinearLayout

    private val stopViews = ArrayList<View>()
    private val bindings = ArrayList<StopBinding>()

    init {
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = handleRepeat(key)
            override fun onShortPress(key: GarahoKey): Boolean = handleShort(key)
        }
        dialog.setOnDismissListener { dialog.keyController.barrier() }
    }

    // ----------------------------------------------------------------------------------------
    //  Show / layout
    // ----------------------------------------------------------------------------------------

    fun show() {
        if (dialog.isShowing) return
        dialog.setCanceledOnTouchOutside(false)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.pageBackground)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }

        headerView = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(14), style.dp(16), style.dp(8))
            setBackgroundColor(style.pageBackground)
        }
        titleView = TextView(home).apply {
            text = home.getString(docTitleRes)
            UiTypography.stylePageTitle(this, style.ink)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        headerView.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        root.addView(headerView, LinearLayout.LayoutParams(-1, -2))

        content = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, style.dp(4), 0, style.dp(24))
            DialogFocus.blockDescendantFocus(this)
        }
        scroll = ScrollView(home).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(style.pageBackground)
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(home, home.p).apply {
            translucentBackdrop = style.followHome
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(softBar)
        syncSoftkeys()

        buildContent(initial = true)
        PanelMotion.applyInstant(dialog)
        home.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scroll.post { scrollToSelected(alignTop = false) }
    }

    private fun syncSoftkeys() {
        if (!::softBar.isInitialized) return
        dialog.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(
                leftBottom = home.getString(R.string.garaho_font_editor_key_prev),
                center = home.getString(R.string.gui_s_023),
                rightTop = home.getString(R.string.garaho_font_editor_key_next),
                rightBottom = home.getString(R.string.garaho_font_editor_key_back)
            )
        )
    }

    // ----------------------------------------------------------------------------------------
    //  Keypad handling
    // ----------------------------------------------------------------------------------------

    private fun handleRepeat(key: GarahoKey): Boolean = when (key) {
        GarahoKey.DPAD_UP -> { moveSelection(-1); true }
        GarahoKey.DPAD_DOWN -> { moveSelection(1); true }
        GarahoKey.DPAD_LEFT -> { changeChapter(-1); true }
        GarahoKey.DPAD_RIGHT -> { changeChapter(1); true }
        else -> false
    }

    private fun handleShort(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK -> { activateSelected(); true }
        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { dialog.dismiss(); true }
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_LEFT_TOP -> { changeChapter(-1); true }
        GarahoKey.SOFT_RIGHT_TOP -> { changeChapter(1); true }
        else -> false
    }

    private fun moveSelection(delta: Int) {
        state.move(delta)
        applySelection()
    }

    private fun changeChapter(delta: Int) {
        if (!state.moveChapter(delta)) return
        applySelection()
    }

    private fun activateSelected() {
        when (state.selectedStop) {
            is GuideStop.Header -> {
                state.toggleChapter()
                rebuildStops()
            }
            GuideStop.OtherDocument -> switchDocument()
            else -> advanceReading()
        }
    }

    /**
     * OK on a prose/lead/footer stop: first page through an over-tall block (large system
     * fonts, long unbroken text), otherwise move focus to the next stop. Reaching the footer
     * wraps to the lead of the same document.
     */
    private fun advanceReading() {
        val view = stopViews.getOrNull(state.selected) ?: return
        if (view.parent == null) return
        val viewport = scroll.height
        if (viewport > 0 && view.bottom > scroll.scrollY + viewport + style.dp(2)) {
            scroll.smoothScrollBy(0, max(style.dp(40), (viewport * 0.8f).toInt()))
            return
        }
        state.move(1)
        applySelection()
    }

    private fun switchDocument() {
        val next = !overview
        dialog.dismiss()
        KeypadGuideReader(home, next).show()
    }

    /** Mirrors a touch tap on a stop (KYF42 has no touch screen; keypad is the primary path). */
    private fun onStopClicked(index: Int) {
        if (!state.select(index)) return
        when (state.selectedStop) {
            is GuideStop.Header -> activateSelected()
            GuideStop.OtherDocument -> switchDocument()
            else -> applySelection()
        }
    }

    // ----------------------------------------------------------------------------------------
    //  Stop views
    // ----------------------------------------------------------------------------------------

    private fun buildContent(initial: Boolean) {
        content.removeAllViews()
        stopViews.clear()
        bindings.clear()
        for (index in state.stops.indices) {
            val binding = createStopView(index)
            bindings += binding
            stopViews += binding.root
            content.addView(binding.root)
        }
        paintFocus()
        if (initial) {
            scroll.scrollTo(0, 0)
            scroll.post { scrollToSelected(alignTop = false) }
        } else {
            scrollToSelected(alignTop = true)
        }
    }

    private fun rebuildStops() {
        content.removeAllViews()
        stopViews.clear()
        bindings.clear()
        for (index in state.stops.indices) {
            val binding = createStopView(index)
            bindings += binding
            stopViews += binding.root
            content.addView(binding.root)
        }
        paintFocus()
        scrollToSelected(alignTop = true)
    }

    private fun createStopView(index: Int): StopBinding {
        val stop = state.stops[index]
        val container = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(8), style.dp(16), style.dp(8))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = style.dp(4)
            }
        }
        val texts = ArrayList<Pair<TextView, Int>>()
        fun add(containerView: LinearLayout, tv: TextView, color: Int, lp: LinearLayout.LayoutParams) {
            tv.setTextColor(color)
            texts += tv to color
            containerView.addView(tv, lp)
        }

        when (stop) {
            GuideStop.Lead -> {
                val text = TextView(home).apply {
                    this.text = home.getString(leadRes)
                    textSize = 15.5f
                    typeface = style.typeface()
                    setLineSpacing(style.dp(3).toFloat(), 1f)
                }
                add(container, text, style.ink, wrapParams())
            }

            is GuideStop.Header -> {
                val expanded = state.expandedChapter == stop.chapter
                val chapterTitle = titles[stop.chapter]
                val stateText = home.getString(
                    if (expanded) R.string.guide_state_open else R.string.guide_state_closed
                )
                val actionText = home.getString(
                    if (expanded) R.string.guide_collapse_action else R.string.guide_expand_action
                )
                val row = LinearLayout(home).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = style.dp(56)
                }
                val number = TextView(home).apply {
                    text = String.format(Locale.US, "%02d", stop.chapter + 1)
                    textSize = 13f
                    typeface = style.typeface(bold = true)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, style.dp(6), 0)
                }
                val title = TextView(home).apply {
                    text = chapterTitle
                    textSize = 16.5f
                    typeface = style.typeface(bold = true)
                    setLineSpacing(style.dp(2).toFloat(), 1f)
                    setPadding(0, style.dp(8), style.dp(8), style.dp(8))
                    maxLines = 3
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
                val trailing = LinearLayout(home).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val stateView = TextView(home).apply {
                    text = stateText
                    textSize = 11.5f
                    typeface = style.typeface()
                    setPadding(0, 0, style.dp(6), 0)
                }
                trailing.addView(stateView, LinearLayout.LayoutParams(-2, -2))

                add(row, number, style.accentText, LinearLayout.LayoutParams(style.dp(32), -2))
                add(row, title, style.ink, LinearLayout.LayoutParams(0, -2, 1f))
                // The state label is added to `trailing` with its own unfocused colour.
                stateView.setTextColor(style.accentText)
                texts += stateView to style.accentText
                row.addView(trailing, LinearLayout.LayoutParams(-2, -2))
                container.addView(row, wrapParams())

                container.contentDescription =
                    home.getString(R.string.guide_a11y, chapterTitle, stateText, actionText)
                ViewCompat.setAccessibilityHeading(container, true)
            }

            is GuideStop.Body -> {
                val chunk = chunks.getOrNull(stop.chapter)?.getOrNull(stop.chunk)
                if (chunk == null) {
                    container.visibility = View.GONE
                } else {
                    val tv = TextView(home).apply {
                        textSize = when (chunk.kind) {
                            GuideBlockKind.HEADING -> 17.5f
                            GuideBlockKind.NOTE -> 14.5f
                            else -> 16f
                        }
                        typeface = style.typeface(
                            bold = chunk.kind == GuideBlockKind.HEADING,
                            italic = chunk.kind == GuideBlockKind.NOTE
                        )
                        setLineSpacing(style.dp(3).toFloat(), 1f)
                    }
                    when (chunk.kind) {
                        GuideBlockKind.HEADING -> {
                            tv.text = chunk.text
                            tv.setPadding(style.dp(2), style.dp(10), style.dp(2), style.dp(2))
                            add(container, tv, style.accentText, wrapParams())
                        }
                        GuideBlockKind.BULLET -> {
                            val spans = SpannableStringBuilder(chunk.text)
                            spans.setSpan(
                                BulletSpan(style.dp(8)),
                                0, spans.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                            tv.text = spans
                            tv.setPadding(style.dp(4), style.dp(2), 0, style.dp(2))
                            add(container, tv, style.ink, wrapParams())
                        }
                        GuideBlockKind.NOTE -> {
                            tv.text = chunk.text
                            tv.setPadding(style.dp(2), style.dp(2), style.dp(2), style.dp(2))
                            add(container, tv, style.secondary, wrapParams())
                        }
                        GuideBlockKind.PARAGRAPH -> {
                            tv.text = chunk.text
                            tv.setPadding(style.dp(2), style.dp(2), style.dp(2), style.dp(2))
                            add(container, tv, style.ink, wrapParams())
                        }
                    }
                }
            }

            GuideStop.OtherDocument -> {
                val row = LinearLayout(home).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = style.dp(52)
                }
                val tv = TextView(home).apply {
                    text = home.getString(if (overview) R.string.z_guide else R.string.z_overview)
                    textSize = 16f
                    typeface = style.typeface(bold = true)
                    setPadding(0, style.dp(6), style.dp(8), style.dp(6))
                }
                val chevron = TextView(home).apply {
                    text = "›"
                    textSize = 20f
                    typeface = style.typeface(bold = true)
                }
                add(row, tv, style.ink, LinearLayout.LayoutParams(0, -2, 1f))
                chevron.setTextColor(style.accentText)
                texts += chevron to style.accentText
                row.addView(chevron, LinearLayout.LayoutParams(-2, -2))
                container.addView(row, wrapParams())
            }

            GuideStop.Footer -> {
                val tv = TextView(home).apply {
                    text = home.getString(R.string.guide_footer, BuildConfig.VERSION_NAME)
                    textSize = 12f
                    typeface = style.typeface()
                    setLineSpacing(style.dp(2).toFloat(), 1f)
                }
                add(container, tv, style.secondary, wrapParams())
            }
        }

        container.setOnClickListener { onStopClicked(index) }
        DialogFocus.stripNativeFocus(container)
        return StopBinding(container, texts)
    }

    private fun wrapParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    // ----------------------------------------------------------------------------------------
    //  Focus, header and scrolling
    // ----------------------------------------------------------------------------------------

    private fun paintFocus() {
        for (index in bindings.indices) {
            val binding = bindings[index]
            val focused = index == state.selected
            style.applyRowFocus(binding.root, focused)
            for ((tv, original) in binding.texts) {
                tv.setTextColor(if (focused) style.palette.content else original)
            }
        }
    }

    private fun applySelection() {
        paintFocus()
        scrollToSelected(alignTop = true)
    }

    private fun scrollToSelected(alignTop: Boolean) {
        if (!::scroll.isInitialized) return
        val view = stopViews.getOrNull(state.selected) ?: return
        scroll.post { applyScroll(view, alignTop, 0) }
    }

    private fun applyScroll(view: View, alignTop: Boolean, attempt: Int) {
        if (!::scroll.isInitialized || view.parent == null) return
        val viewport = scroll.height
        val contentView = scroll.getChildAt(0)
        if (viewport <= 0 || view.height <= 0 || contentView == null) {
            if (attempt < 3) scroll.post { applyScroll(view, alignTop, attempt + 1) }
            return
        }
        val maxScroll = max(0, contentView.height - viewport)
        val target = if (alignTop) {
            view.top - style.dp(4)
        } else {
            when {
                view.top < scroll.scrollY -> view.top - style.dp(6)
                view.bottom > scroll.scrollY + viewport -> view.bottom - viewport + style.dp(6)
                else -> scroll.scrollY
            }
        }
        scroll.scrollTo(0, target.coerceIn(0, maxScroll))
    }
}
