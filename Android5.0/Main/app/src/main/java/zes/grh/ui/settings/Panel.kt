package zes.grh.ui.settings

import android.app.*
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.theme.FontManager
import zes.grh.core.anim.Fx
import zes.grh.garaho.GlobalHomeNavigator
import zes.grh.ui.launcher.Home

/**
 * Shared settings sheet. It follows the Android Settings grammar: a large page
 * title, small section labels, then full-width rounded cards with generous
 * padding, quiet row separators and title/subtitle rows.
 *
 * `column` points at the current body container (the active card after a
 * `section()` call) so older call sites which add views directly to it keep
 * working; before any section it is the root column.
 */
class Panel(val home:Home, title:String, private val anchor:RectF?=null, private val wide:Boolean=false,
            private val horizontalMenu:Boolean=false):Dialog(home) {
    companion object {
        private val openPanels = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Panel,Boolean>())
        /** Back from any settings level closes the whole settings stack, not one step back. */
        fun closeAll() {
            openPanels.toList().forEach { runCatching { it.dismiss() } }
            openPanels.clear()
        }
    }
    val d=home.resources.displayMetrics.density
    fun dp(n:Int)=(n*d+.5f).toInt()
    private val appPolarity = zes.grh.core.theme.ThemePolarity.resolveAppUi(
        home.p,
        (home.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    )
    val surface = zes.grh.core.theme.ThemePolarity.appUiSurface(appPolarity)
    val ink = zes.grh.core.theme.ThemePolarity.appUiInk(appPolarity)
    val light = ColorUtils.calculateLuminance(surface) > 0.5
    val accent = runCatching {
        zes.grh.core.theme.DialogFocus.ensureContrast(home.accent, surface, 4.5)
    }.getOrDefault(if (ColorUtils.calculateContrast(home.accent, surface) > 2.1) home.accent else ink)
    private val sliderSeek=HashMap<String,SeekBar>()
    private val sliderShow=HashMap<String,(Int)->Unit>()
    private val sliderLow=HashMap<String,Int>()
    private val sliderLinks=HashMap<String,Pair<String,String>>()
    private val edge=if(anchor!=null) 16 else 22
    private val root=LinearLayout(home).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(edge),dp(10),dp(edge),dp(36))
        setClipToPadding(false)
    }
    private val landscape = !wide && anchor==null &&
        home.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE &&
        home.resources.configuration.screenWidthDp>=700
    private val leftCol=LinearLayout(home).apply { orientation=LinearLayout.VERTICAL }
    private val rightCol=LinearLayout(home).apply { orientation=LinearLayout.VERTICAL }
    private var activeColumn:LinearLayout=root
    private var content:LinearLayout=activeColumn
    private val columnSections=HashMap<LinearLayout,Int>()
    private val sectionRanges=HashMap<LinearLayout,MutableList<IntRange>>()
    private var splitMode=false
    private var pinnedColumn=false
    private var columnsReady=false
    private var leftWeight=1f
    private var rightWeight=1f
    private var independentScroll=false
    private var columnsRow:LinearLayout?=null
    private var headerView:LinearLayout?=null
    /** Optional back handling; return true to consume instead of closing. */
    var onBack: (() -> Boolean)? = null
    private var menuStrip:LinearLayout?=null
    private val draftEnabled = anchor==null && !wide
    private var draftOn = draftEnabled
    private var draftSaved = false
    private val openedPrefs=HashMap<String,Any?>()
    private var sectionCount=0
    private var maxWidth=520
    /** Current body container; before the first `section` it is the root column. */
    val column:LinearLayout get()=content
    val scroll=ScrollView(home).apply { isVerticalScrollBarEnabled=false }

    init {
        openPanels.add(this)
        val protectedKeys = setOf(
            SettingsHistory.KEY, "tiles", "tilesAll", "hidden", "removedAll",
            "pendingWidgetId", "pendingBindWidgetId", "pendingBindProvider", "pendingConfigureWidgetId"
        )
        if(draftOn) for((k,v) in home.p.all) if (k !in protectedKeys) openedPrefs[k]=if(v is Set<*>) v.filterIsInstanceTo(HashSet<String>()) else v
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setWindowAnimations(0)
        scroll.addView(root)
        setContentView(scroll)
        window?.setDimAmount(0f)
        window?.setBackgroundDrawable(GradientDrawable().apply { setColor(surface);cornerRadius=DialogCorners.radiusPx(home.p,d) })
        header(title)
        if(horizontalMenu) {
            // Icon-only horizontal action strip for long-press menus. Rows with icons
            // are added here and their labels are hidden (kept as content descriptions).
            val scroll=HorizontalScrollView(home).apply { isHorizontalScrollBarEnabled=false;setPadding(0,0,0,dp(4)) }
            val strip=LinearLayout(home).apply {
                orientation=LinearLayout.HORIZONTAL
                gravity=Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(4),dp(2),dp(4),dp(2))
            }
            scroll.addView(strip,LinearLayout.LayoutParams(-2,dp(56)))
            root.addView(scroll,-1,-2)
            menuStrip=strip
        }
    }

    /** Info/utility pages opt out of the draft Save/Cancel flow. */
    fun noDraft() {
        if (draftOn) {
            // header() runs during construction, before the caller chooses live editing.
            headerView?.let { if (it.childCount > 2) it.removeViewAt(2) }
            draftOn = false
            openedPrefs.clear()
        }
    }

    /** Called only by pages that actually use card sections, so info pages stay single-column. */
    private fun ensureColumns() {
        if(!landscape || columnsReady) return
        columnsReady=true
        // Landscape settings use the whole width as two balanced columns of cards.
        val cols=LinearLayout(home).apply { orientation=LinearLayout.HORIZONTAL }
        columnsRow=cols
        if(independentScroll) {
            val lsv=ScrollView(home).apply { isVerticalScrollBarEnabled=true; isFillViewport=true; overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS }
            val rsv=ScrollView(home).apply { isVerticalScrollBarEnabled=true; isFillViewport=true; overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS }
            lsv.addView(leftCol,LinearLayout.LayoutParams(-1,-2))
            rsv.addView(rightCol,LinearLayout.LayoutParams(-1,-2))
            cols.addView(lsv,LinearLayout.LayoutParams(0,-1,leftWeight).apply { setMargins(0,0,dp(10),0) })
            cols.addView(rsv,LinearLayout.LayoutParams(0,-1,rightWeight).apply { setMargins(dp(10),0,0,0) })
        } else {
            cols.addView(leftCol,LinearLayout.LayoutParams(0,-2,leftWeight).apply { setMargins(0,0,dp(10),0) })
            cols.addView(rightCol,LinearLayout.LayoutParams(0,-2,rightWeight).apply { setMargins(dp(10),0,0,0) })
        }
        root.addView(cols,LinearLayout.LayoutParams(-1,-2))
        activeColumn=leftCol
        content=leftCol
        maxWidth=1120
    }

    /** Master-detail pages can set their left/right column ratio (e.g. 1 : 3). */
    fun setColumnWeights(left:Float,right:Float) {
        if(left<=0f || right<=0f) return
        leftWeight=left;rightWeight=right
    }

    /** Master-detail pages scroll each column independently at a fixed pane height. */
    fun useIndependentColumns() {
        if (!landscape || independentScroll) return
        check(!columnsReady)
        independentScroll=true
        // A wrapping ScrollView intercepted every vertical gesture in both panes.
        scroll.removeView(root)
        setContentView(root)
    }

    private fun header(title:String) {
        if(anchor!=null) {
            root.addView(TextView(home).apply {
                text=title;textSize=23f;setTextColor(ink);typeface=FontManager.current
                setTypeface(FontManager.current,Typeface.BOLD)
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8),dp(10),dp(8),dp(12))
            },-1,-2)
        } else {
            val head=LinearLayout(home).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
            head.addView(ImageButton(home).apply {
                setImageResource(R.drawable.ic_back);setColorFilter(ink)
                background=null;contentDescription=home.getString(R.string.z_back)
                scaleType=ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(10),dp(10),dp(10),dp(10))
                setOnClickListener { onBackPressed() }
                Fx.press(this,home.p,.9f)
            },dp(44),dp(44))
            head.addView(TextView(home).apply {
                text=title;textSize=25f;setTextColor(ink);typeface=FontManager.current
                setTypeface(FontManager.current,Typeface.BOLD)
                letterSpacing=-.01f
                setLineSpacing(0f,1.08f)
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(4),dp(10),dp(4),dp(12))
            },LinearLayout.LayoutParams(0,-2,1f))
            if(draftOn) {
                head.addView(TextView(home).apply {
                    text=home.getString(R.string.z_save);textSize=16f
                    setTextColor(accent);typeface=FontManager.current
                    setTypeface(FontManager.current,Typeface.BOLD)
                    gravity=Gravity.CENTER
                    setPadding(dp(12),dp(10),dp(12),dp(10))
                    setOnClickListener { commitAndDismiss() }
                    Fx.press(this,home.p,.95f)
                },-2,-2)
            }
            root.addView(head,-1,-2)
            headerView=head
        }
    }

    private fun commitAndDismiss() {
        if(draftOn && !draftSaved) {
            draftSaved=true
            SettingsHistory.record(home,openedPrefs)
        }
        dismiss()
    }

    /** Apply the current draft values and close (used by in-page reset flows). */
    fun saveAndDismiss() { commitAndDismiss() }

    private fun restoreDraft() {
        if(!draftOn || draftSaved) return
        draftSaved=true
        if(home.isFinishing || home.isDestroyed) return
        val protectedKeys = setOf(
            SettingsHistory.KEY, "tiles", "tilesAll", "hidden", "removedAll",
            "pendingWidgetId", "pendingBindWidgetId", "pendingBindProvider", "pendingConfigureWidgetId"
        )
        val e=home.p.edit()
        for(key in home.p.all.keys) if(key !in protectedKeys && key !in openedPrefs) e.remove(key)
        for((k,v) in openedPrefs) if(k !in protectedKeys) when(v) {
            is String -> e.putString(k,v)
            is Int -> e.putInt(k,v)
            is Boolean -> e.putBoolean(k,v)
            is Long -> e.putLong(k,v)
            is Float -> e.putFloat(k,v)
            is Set<*> -> e.putStringSet(k,v.filterIsInstance<String>().toSet())
        }
        e.apply()
        home.refresh();home.changed()
    }

    private fun cardColor(): Int = when (appPolarity) {
        zes.grh.core.theme.ThemePolarity.LIGHT -> Color.WHITE
        zes.grh.core.theme.ThemePolarity.LIGHT_GREY -> zes.grh.core.theme.ThemePolarity.LIGHT_GREY_TILE_SURFACE
        else -> 0xFF1E1E1E.toInt()
    }
    private fun cardBackground(radius:Float)=GradientDrawable().apply {
        setColor(cardColor())
        cornerRadius=radius
    }
    /**
     * Inner white board. Its corners follow the current dialog-corner setting and
     * are capped at half the measured height so short cards never become pills.
     */
    private inner class Card:LinearLayout(home) {
        private var lastRadius=-1f
        init {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(8),dp(3),dp(8),dp(3))
            setClipToPadding(false)
        }
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
            super.onSizeChanged(w,h,oldw,oldh)
            val r=minOf(DialogCorners.radiusPx(home.p,d),h/2f)
            if(r!=lastRadius) { lastRadius=r;background=cardBackground(r) }
        }
    }
    private fun newCard():LinearLayout {
        val card=Card()
        activeColumn.addView(card,LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,0,0,dp(12)) })
        return card
    }
    private fun sectionLabel(label:String,firstInColumn:Boolean):TextView = TextView(home).apply {
        text=label;textSize=13.5f
        setTextColor(accent)
        typeface=FontManager.current
        setTypeface(FontManager.current,Typeface.BOLD)
        letterSpacing=.025f
        gravity=Gravity.CENTER_VERTICAL
        setPadding(dp(14),if(firstInColumn) dp(8) else dp(16),dp(14),dp(6))
    }

    /**
     * Main settings still calls this helper for its two halves. The sheet uses a
     * single tidy column of grouped cards (or two balanced columns in landscape),
     * so both callbacks simply append their sections in order.
     */
    fun sections(first:Panel.()->Unit,second:Panel.()->Unit) {
        if(landscape) {
            ensureColumns()
            maxWidth=1120
            splitMode=true
            activeColumn=leftCol;content=leftCol
            first()
            activeColumn=rightCol;content=rightCol
            second()
            splitMode=false
            content=rightCol
        } else {
            maxWidth=760
            first()
            second()
        }
    }

    /** Starts a new section label + large rounded card; following rows go inside it. */
    fun section(label:String) {
        if(landscape) ensureColumns()
        if(landscape && !splitMode && !pinnedColumn) {
            val left=columnSections[leftCol] ?: 0
            val right=columnSections[rightCol] ?: 0
            activeColumn=if(left<=right) leftCol else rightCol
        }
        val index=columnSections[activeColumn] ?: 0
        val start=activeColumn.childCount
        activeColumn.addView(sectionLabel(label,index==0),-1,-2)
        columnSections[activeColumn]=index+1
        sectionCount++
        content=newCard()
        sectionRanges.getOrPut(activeColumn){ArrayList()}.add(start until activeColumn.childCount)
    }

    /** Returns to the root column, e.g. for a footer note below the final card. */
    fun endGroup() { content=if(landscape && columnsReady) root else if(landscape) activeColumn else root }

    /** Landscape pages can pin their blocks to the left (0) or right (1) column. */
    fun useColumn(index:Int) {
        if(!landscape) return
        ensureColumns()
        pinnedColumn=true
        activeColumn=if(index==0) leftCol else rightCol
        content=activeColumn
    }

    /** Clear one pinned column (master-detail navigation rebuild). */
    fun clearColumn(index:Int) {
        val col=if(index==0) leftCol else rightCol
        val pane=col.parent as? ScrollView
        pane?.scrollTo(0,0)
        col.removeAllViews()
        sliderSeek.clear()
        sliderShow.clear()
        sliderLow.clear()
        sliderLinks.clear()
        columnSections[col]=0
        sectionRanges.remove(col)
    }

    fun text(label:String,size:Float=16f) = TextView(home).apply {
        text=label;textSize=size;setTextColor(ink);typeface=FontManager.current
        gravity=Gravity.CENTER_VERTICAL
        setLineSpacing(0f,1.15f)
        setPadding(dp(12),dp(8),dp(12),dp(8));content.addView(this,-1,-2)
    }
    fun note(s:String) = text(s,13f).apply {
        alpha=.72f
        setLineSpacing(0f,1.20f)
        setPadding(dp(12),dp(2),dp(12),dp(10))
    }
    fun row(label:String, icon:Int=0, close:Boolean=true, click:()->Unit):TextView {
        if(horizontalMenu && icon!=0) {
            val strip=menuStrip ?: return TextView(home)
            val chip=ImageView(home).apply {
                setImageResource(icon)
                setColorFilter(accent)
                scaleType=ImageView.ScaleType.CENTER_INSIDE
                contentDescription=label
                setPadding(dp(12),dp(12),dp(12),dp(12))
                background=RippleDrawable(ColorStateList.valueOf((accent and 0xffffff) or 0x20000000),null,
                    GradientDrawable().apply { setColor(cardColor());cornerRadius=dp(14).toFloat() })
                setOnClickListener { if(close) dismiss();click() }
                Fx.press(this,home.p,.9f)
            }
            strip.addView(chip,LinearLayout.LayoutParams(dp(48),dp(48)).apply { setMargins(0,0,dp(6),0) })
            return TextView(home)
        }
        val view=text(label)
        view.minHeight=dp(54)
        view.textSize=16f
        view.setPadding(dp(12),dp(9),dp(12),dp(9))
        if(icon!=0) {
            val image=home.getDrawable(icon)?.mutate()
            image?.setTint(accent);image?.setBounds(0,0,dp(22),dp(22))
            view.setCompoundDrawablesRelative(image,null,null,null);view.compoundDrawablePadding=dp(16)
        }
        view.background=RippleDrawable(ColorStateList.valueOf((accent and 0xffffff) or 0x20000000),null,
            GradientDrawable().apply { setColor(cardColor());cornerRadius=dp(14).toFloat() })
        view.setOnClickListener { if(close) dismiss();click() }
        Fx.press(view,home.p,.975f)
        return view
    }
    /**
     * Grouped settings row: optional icon, a title and a quieter secondary
     * line, all inside one tappable grid. Used by the main Settings page.
     */
    fun setting(label:String, subtitle:String?=null, icon:Int=0, close:Boolean=true, click:()->Unit):TextView {
        val holder=LinearLayout(home).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(if(subtitle==null) 9 else 10),dp(12),dp(if(subtitle==null) 9 else 10))
            minimumHeight=dp(if(subtitle==null) 54 else 68)
            background=RippleDrawable(ColorStateList.valueOf((accent and 0xffffff) or 0x20000000),null,
                GradientDrawable().apply { setColor(cardColor());cornerRadius=dp(14).toFloat() })
            setOnClickListener { if(close) dismiss();click() }
        }
        if(icon!=0) {
            val image=ImageView(home).apply {
                setImageResource(icon);setColorFilter(accent);scaleType=ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(2),dp(2),dp(2),dp(2))
            }
            holder.addView(image,LinearLayout.LayoutParams(dp(26),dp(26)).apply { rightMargin=dp(15) })
        }
        val texts=LinearLayout(home).apply { orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL }
        val titleView=TextView(home).apply {
            text=label;textSize=16f;setTextColor(ink);typeface=FontManager.current
            gravity=Gravity.CENTER_VERTICAL;setLineSpacing(0f,1.12f)
        }
        texts.addView(titleView,LinearLayout.LayoutParams(-1,-2))
        if(subtitle!=null) {
            texts.addView(TextView(home).apply {
                text=subtitle;textSize=12.5f;setTextColor(ColorUtils.setAlphaComponent(ink,175))
                typeface=FontManager.current;gravity=Gravity.CENTER_VERTICAL
                setLineSpacing(0f,1.15f);setPadding(0,dp(2),0,0)
            },LinearLayout.LayoutParams(-1,-2))
        }
        holder.addView(texts,LinearLayout.LayoutParams(0,-2,1f))
        Fx.press(holder,home.p,.985f)
        content.addView(holder,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(2),dp(1),dp(2),dp(1)) })
        return titleView
    }
    fun toggle(id:Int,key:String,def:Boolean=false,change:()->Unit={}) = androidx.appcompat.widget.SwitchCompat(home).apply {
        text=home.getString(id);typeface=FontManager.current;setTextColor(ink);textSize=16f
        minHeight=dp(54);setPadding(dp(12),0,dp(12),0);isChecked=home.p.getBoolean(key,def)
        setLineSpacing(0f,1.15f)
        val states=arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf())
        thumbTintList=ColorStateList(states,intArrayOf(accent,0xffbcc1c8.toInt()))
        trackTintList=ColorStateList(states,intArrayOf(ColorUtils.setAlphaComponent(accent,90),0x51888888))
        setOnCheckedChangeListener { _,b -> home.p.edit().putBoolean(key,b).apply();change() }
        content.addView(this,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(2),dp(1),dp(2),dp(1)) })
    }
    fun slider(label:String,key:String,default:Int,low:Int,high:Int,unit:String="",change:()->Unit={}) {
        val start=home.p.getInt(key,default).coerceIn(low,high)
        var current=start
        val caption=text("$label    $start$unit",15f).apply {
            setPadding(dp(12),dp(11),dp(12),dp(2))
            alpha=.92f
        }
        fun show(v:Int) { current=v;caption.text="$label    $v$unit" }
        val seek=SeekBar(home).apply {
            max=high-low;progress=start-low;progressTintList=ColorStateList.valueOf(accent);thumbTintList=progressTintList
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(bar:SeekBar,v:Int,user:Boolean) {
                    show(v+low)
                    if(user) {
                        home.p.edit().putInt(key,v+low).apply()
                        syncLinked(key,v+low)
                        change()
                    }
                }
                override fun onStartTrackingTouch(bar:SeekBar) {}
                override fun onStopTrackingTouch(bar:SeekBar) {}
            })
        }
        NumberEdit.attach(caption,home,label,unit,low,high,current={current},ink=ink,accent=accent) { v ->
            seek.progress=v-low
            show(v)
            home.p.edit().putInt(key,v).apply()
            syncLinked(key,v)
            change()
        }
        sliderSeek[key]=seek
        sliderShow[key]={ v -> show(v) }
        sliderLow[key]=low
        content.addView(seek,LinearLayout.LayoutParams(-1,dp(44)).apply { setMargins(dp(8),0,dp(8),dp(4)) }.also {
            seek.setPadding(dp(4),0,dp(4),0)
        })
    }
    /** Two sliders move together while [pref] is true; both directions stay in sync. */
    fun linkSliders(a:String,b:String,pref:String) {
        sliderLinks[a]=b to pref
        sliderLinks[b]=a to pref
    }
    /** Update a slider's UI/programmatic value without writing preferences. */
    fun setSlider(key:String,value:Int) {
        val seek=sliderSeek[key]?:return
        val low=sliderLow[key]?:0
        val p=(value-low).coerceIn(0,seek.max)
        if(seek.progress==p) sliderShow[key]?.invoke(value) else seek.progress=p
    }
    private fun syncLinked(key:String,value:Int) {
        val (mirror,pref)=sliderLinks[key]?:return
        if(!home.p.getBoolean(pref,true)) return
        home.p.edit().putInt(mirror,value).apply()
        setSlider(mirror,value)
    }
    // The hang-up key closes every Panel (settings, subpages, lock screen, fonts, legacy
    // menus, pickers...) through the shared global-home path. Uncommitted drafts are rolled
    // back by the existing restoreDraft() in dismiss(); no positive/save action is pressed.
    override fun onStart() {
        super.onStart()
        GlobalHomeNavigator.registerDismisser(this) { dismiss() }
    }
    override fun onStop() {
        GlobalHomeNavigator.unregisterDismisser(this)
        super.onStop()
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(GlobalHomeNavigator.handleHangupKey(event)) return true
        return super.dispatchKeyEvent(event)
    }
    override fun dismiss() {
        restoreDraft()
        openPanels.remove(this)
        super.dismiss()
        if (!home.isFinishing && !home.isDestroyed && !home.isLockShowing()) home.bars()
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if(onBack?.invoke()==true) return
        dismiss()
    }
    override fun show() {
        if(home.isDestroyed || home.isFinishing) return
        val width=minOf(dp(if(wide) 980 else maxWidth),(home.resources.displayMetrics.widthPixels*.93f).toInt())
        val maxH=(home.resources.displayMetrics.heightPixels*(if(wide) .94f else .90f)).toInt()
        if(independentScroll && columnsReady) {
            headerView?.measure(
                View.MeasureSpec.makeMeasureSpec((width-root.paddingLeft-root.paddingRight).coerceAtLeast(1),View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED)
            )
            val headerH=headerView?.measuredHeight ?: 0
            val paneH=(maxH-headerH-root.paddingTop-root.paddingBottom-dp(2)).coerceAtLeast(1)
            columnsRow?.layoutParams=LinearLayout.LayoutParams(-1,paneH)
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        if(landscape && columnsReady && !pinnedColumn && !splitMode) {
            balanceColumns(width)
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        }
        if(anchor==null) {
            val animate = Fx.enabled(home.p)
            if (animate) { root.alpha=0f;root.scaleX=.985f;root.scaleY=.985f;root.translationY=0f }
            home.showDialogKeepingBars(this) { super.show() }
            window?.setLayout(width,minOf(root.measuredHeight+dp(2),maxH))
            if (animate) Fx.enter(root,home.p,.985f,180L)
            return
        }
        val dm=home.resources.displayMetrics
        val margin=dp(10)
        val gap=dp(8)
        val panelWidth=minOf(dp(300),(dm.widthPixels*.86f).toInt())
        root.measure(View.MeasureSpec.makeMeasureSpec(panelWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        val content=root.measuredHeight+dp(2)
        val above=anchor.top.toInt()-margin-gap
        val below=dm.heightPixels-anchor.bottom.toInt()-margin-gap
        val useAbove=content<=above || (content>below && above>=below)
        val available=if(useAbove) above else below
        val panelHeight=maxOf(dp(120),minOf(content,available.coerceAtLeast(dp(120)),(dm.heightPixels*.9f).toInt()))
        val x=(anchor.centerX().toInt()-panelWidth/2).coerceIn(margin,maxOf(margin,dm.widthPixels-panelWidth-margin))
        val rawY=if(useAbove) anchor.top.toInt()-gap-panelHeight else anchor.bottom.toInt()+gap
        val y=rawY.coerceIn(margin,maxOf(margin,dm.heightPixels-panelHeight-margin))
        fun windowPosition() {
            window?.setLayout(panelWidth,panelHeight)
            val lp=window?.attributes
            if(lp!=null) {
                lp.gravity=Gravity.TOP or Gravity.START
                lp.x=x;lp.y=y
                window?.attributes=lp
            }
        }
        windowPosition()
        val animate = Fx.enabled(home.p)
        if (animate) scroll.alpha=0f else {
            scroll.alpha=1f;scroll.scaleX=1f;scroll.scaleY=1f;scroll.translationY=0f
        }
        home.showDialogKeepingBars(this) { super.show() }
        windowPosition()
        if (animate) scroll.post {
            if(!isShowing) return@post
            // Anchored popups stay put: only a quick fade, no scale/overshoot, so the
            // panel (and the drawer behind it) never appears to resize or jump.
            scroll.scaleX=1f;scroll.scaleY=1f;scroll.translationY=0f
            scroll.animate().alpha(1f).setDuration(120L).start()
        }
    }

    /** Move whole sections from the taller column to the shorter one for even heights. */
    private fun balanceColumns(width:Int) {
        var moves=0
        while(moves<3) {
            val leftH=leftCol.measuredHeight
            val rightH=rightCol.measuredHeight
            val taller=when {
                leftH-rightH>dp(80) -> leftCol
                rightH-leftH>dp(80) -> rightCol
                else -> break
            }
            val shorter=if(taller===leftCol) rightCol else leftCol
            val ranges=sectionRanges[taller]
            if(ranges==null || ranges.size<=1) break
            val r=ranges.removeAt(ranges.size-1)
            val s=r.first
            val e=r.last+1
            val views=(s until e).map { taller.getChildAt(it) }
            for(i in e-1 downTo s) taller.removeViewAt(i)
            views.forEach { shorter.addView(it,(it.layoutParams as LinearLayout.LayoutParams)) }
            columnSections[taller]=(columnSections[taller] ?: 1)-1
            columnSections[shorter]=(columnSections[shorter] ?: 0)+1
            sectionRanges.getOrPut(shorter){ArrayList()}.add(shorter.childCount-views.size until shorter.childCount)
            moves++
        }
    }
    /** Re-measure after async rows (for example Android shortcuts) are appended. */
    fun relayout() {
        if(!isShowing || anchor==null) return
        val dm=home.resources.displayMetrics
        val margin=dp(10);val gap=dp(8)
        val panelWidth=minOf(dp(300),(dm.widthPixels*.86f).toInt())
        root.measure(View.MeasureSpec.makeMeasureSpec(panelWidth,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        val content=root.measuredHeight+dp(2)
        val above=anchor.top.toInt()-margin-gap
        val below=dm.heightPixels-anchor.bottom.toInt()-margin-gap
        val useAbove=content<=above || (content>below && above>=below)
        val available=if(useAbove) above else below
        val panelHeight=maxOf(dp(120),minOf(content,available.coerceAtLeast(dp(120)),(dm.heightPixels*.9f).toInt()))
        val x=(anchor.centerX().toInt()-panelWidth/2).coerceIn(margin,maxOf(margin,dm.widthPixels-panelWidth-margin))
        val rawY=if(useAbove) anchor.top.toInt()-gap-panelHeight else anchor.bottom.toInt()+gap
        val y=rawY.coerceIn(margin,maxOf(margin,dm.heightPixels-panelHeight-margin))
        window?.setLayout(panelWidth,panelHeight)
        val lp=window?.attributes
        if(lp!=null) { lp.gravity=Gravity.TOP or Gravity.START;lp.x=x;lp.y=y;window?.attributes=lp }
    }
}
