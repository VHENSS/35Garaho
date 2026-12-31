package zes.grh.core.grid

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

data class Tile(
    val id: String, var w: Int = 2, var h: Int = 2, var col: Int = -1, var row: Int = -1,
    // A real space position can be (-1, -1). Only absence means "use the regular layout".
    var spaceX: Int? = null, var spaceY: Int? = null
) {
    val app get() = '/' in id
    fun sizes() = when (id) {
        "clock", "calendar", "alarm", "weather" -> listOf(
            1 to 1, 2 to 1, 1 to 2, 3 to 1, 1 to 3, 2 to 2, 4 to 1, 1 to 4, 3 to 2, 2 to 3, 4 to 2, 2 to 4, 3 to 3, 4 to 4
        )
        "music" -> listOf(
            1 to 1, 2 to 1, 1 to 2, 3 to 1, 2 to 2, 4 to 1, 3 to 2, 4 to 2, 3 to 3, 4 to 4
        )
        "controls" -> listOf(
            1 to 1, 2 to 1, 1 to 2, 3 to 1, 2 to 2, 4 to 1, 3 to 2, 4 to 2
        )
        "drawer", "settings", "control_center" -> listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2)
        else -> listOf(
            1 to 1, 2 to 1, 1 to 2, 3 to 1, 1 to 3, 2 to 2, 4 to 1, 1 to 4, 3 to 2, 2 to 3, 4 to 2, 2 to 4, 3 to 3, 4 to 4, 8 to 8
        )
    }
    fun json() = JSONObject().put("id",id).put("w",w).put("h",h).put("x",col).put("y",row).also {
        if (spaceX != null && spaceY != null) it.put("spaceX",spaceX).put("spaceY",spaceY)
    }
    companion object {
        private val component = Regex("""[a-zA-Z0-9_.]+/[a-zA-Z0-9_$.]+""")
        private val builtIns = setOf("clock","calendar","alarm","weather","music","controls","control_center","drawer","settings")
        private fun supportedId(id:String):Boolean {
            if (!id.startsWith("widget/")) return id in builtIns || component.matches(id)
            val hostId = id.substringAfter('/').toIntOrNull() ?: return false
            return hostId > 0 && id == "widget/$hostId"
        }
        private fun coordinate(j:JSONObject,key:String):Int? {
            if(!j.has(key)) return null
            val value=j.get(key)
            require(value is Int && value in -Layout.MAX_SPACE_CELL..Layout.MAX_SPACE_CELL)
            return value
        }
        fun parse(a: JSONArray): MutableList<Tile> {
            require(a.length() <= 4096)
            val seen = hashSetOf<String>()
            return MutableList(a.length()) { i ->
                val j = a.getJSONObject(i)
                Tile(j.getString("id"),j.getInt("w"),j.getInt("h"),j.getInt("x"),j.getInt("y"),
                    coordinate(j,"spaceX"),coordinate(j,"spaceY")).also {
                    require(it.id.length in 1..512 && seen.add(it.id))
                    require(supportedId(it.id) && (it.spaceX == null) == (it.spaceY == null))
                    require((it.w to it.h) in it.sizes() && it.col in -1..20000 && it.row in -1..20000)
                }
            }
        }
    }
}

data class Span(val tile: Tile, val w: Int, val h: Int, var x: Int, var y: Int)

/**
 * Logical sizes remain intact when a smaller grid temporarily reduces visible spans.
 *
 * [vertical] selects the single-page continuous engine (fixed [cols], unlimited rows).
 * [horizontal] keeps that same continuous engine but swaps its axes: [rows] stay fixed
 * (the visible row count, "homeRows") and columns grow to the right forever. The two
 * flags are independent so legacy `infinite`, `paged` and plain grids keep working.
 */
class Layout(
    val cols: Int, val rows: Int, paged: Boolean,
    val infinite: Boolean = false, val vertical: Boolean = false,
    val horizontal: Boolean = false
) {
    companion object { const val MAX_SPACE_CELL = 1_000_000 }
    val paged = paged && !infinite && !vertical
    /** True for the continuous horizontal flow (fixed rows, unlimited columns to the right). */
    val horizontalFlow: Boolean get() = vertical && horizontal
    init { require(cols in 1..16 && rows in 1..16) }
    private val cells = HashMap<Int,Span>()
    private val verticalCells = HashMap<Long,Span>()
    // Only allocate touched 16 × 16 blocks. Each of the 16 rows stores a column bit mask.
    private val blocks = HashMap<Long,IntArray>()
    val spans = ArrayList<Span>()
    val end get() = spans.maxOfOrNull { it.x + it.w } ?: 0
    val bottomRow get() = spans.maxOfOrNull { it.y + it.h } ?: 0
    var lastPlacementSucceeded: Boolean = true
        private set
    fun validHome(x:Int,y:Int):Boolean {
        if(!infinite || x !in -MAX_SPACE_CELL..MAX_SPACE_CELL+1-cols ||
            y !in -MAX_SPACE_CELL..MAX_SPACE_CELL+1-rows) return false
        val right=x+cols
        val bottom=y+rows
        var occupied=false
        for(i in spans.indices) {
            val s=spans[i]
            if(s.x>=right || s.y>=bottom || s.x+s.w<=x || s.y+s.h<=y) continue
            if(s.x<x || s.y<y || s.x+s.w>right || s.y+s.h>bottom) return false
            occupied=true
        }
        return occupied
    }
    private fun shape(t: Tile):Span {
        if(infinite) return Span(t,t.w,t.h,t.spaceX ?: t.col,t.spaceY ?: t.row)
        val maxW = if (paged) cols else max(8, cols)
        val limitW = min(t.w,maxW)
        val limitH = min(rows,t.h)
        val fits = t.sizes().filter { it.first <= limitW && it.second <= limitH }
        // App tiles can now be square or wide. When a smaller grid has to shrink a
        // tile, keep its stored aspect first (2×2 stays square, 4×2 stays wide) and
        // only fall back to any other fitting size when no matching shape fits.
        val size = if (t.app) {
            val preferred = when {
                t.w > t.h -> fits.filter { it.first > it.second }
                t.w < t.h -> fits.filter { it.first < it.second }
                else -> fits.filter { it.first == it.second }
            }
            preferred.lastOrNull() ?: fits.lastOrNull()
        } else fits.lastOrNull()
        val w = size?.first ?: min(maxW,t.w).coerceAtMost(if(t.w==t.h) rows else maxW)
        val h = size?.second ?: min(rows,t.h).coerceAtMost(if(t.w==t.h) w else rows)
        return Span(t,w,h,t.col,t.row)
    }
    private fun valid(s:Span,x:Int,y:Int) = x>=0 && y>=0 && y+s.h<=rows && (!paged || x%cols+s.w<=cols)
    private fun spaceCells(s:Span,x:Int,y:Int,claim:Boolean):Boolean {
        if(x !in -MAX_SPACE_CELL..MAX_SPACE_CELL+1-s.w || y !in -MAX_SPACE_CELL..MAX_SPACE_CELL+1-s.h) return false
        for(bx in (x shr 4)..((x+s.w-1) shr 4)) {
            val left=max(0,x-bx*16)
            val right=min(16,x+s.w-bx*16)
            val mask=((1 shl (right-left))-1) shl left
            for(by in (y shr 4)..((y+s.h-1) shr 4)) {
                // Signed block indices fit in [-62500,62500]. The stride exceeds the full Y range.
                val key=bx*131072L+by
                val bits=if(claim) blocks.getOrPut(key) { IntArray(16) } else blocks[key] ?: continue
                for(j in max(0,y-by*16) until min(16,y+s.h-by*16)) {
                    if(claim) bits[j]=bits[j] or mask else if((bits[j] and mask)!=0) return false
                }
            }
        }
        return true
    }
    private fun free(s:Span,x:Int,y:Int):Boolean {
        if(infinite) return spaceCells(s,x,y,false)
        if(!valid(s,x,y)) return false
        for (i in x until x+s.w) for(j in y until y+s.h) if(cells.containsKey(i*16+j)) return false
        return true
    }
    private fun pin(s:Span,x:Int,y:Int) {
        s.x=x; s.y=y
        if(infinite) check(spaceCells(s,x,y,true))
        else for(i in x until x+s.w) for(j in y until y+s.h) cells[i*16+j]=s
        spans.add(s)
    }
    fun arrange(tiles:List<Tile>, moved:Tile?=null, col:Int=0, row:Int=0,
                freshX:Int=0, freshY:Int=0, placementMode: MovePlacementMode = MovePlacementMode.DISPLACE) {
        cells.clear(); verticalCells.clear(); blocks.clear(); spans.clear()
        lastPlacementSucceeded = true
        if (vertical) {
            if (horizontal) {
                val hl = HorizontalLayout(rows.coerceIn(1, 8), cols.coerceIn(1, 8))
                lastPlacementSucceeded = hl.arrange(tiles, moved, col, row, placementMode)
                spans.addAll(hl.spans)
                return
            }
            val vl = VerticalLayout(cols.coerceIn(1, 8), rows.coerceIn(1, 8))
            lastPlacementSucceeded = vl.arrange(tiles, moved, col, row, placementMode)
            spans.addAll(vl.spans)
            for (s in spans) {
                for (cx in s.x until s.x + s.w) for (cy in s.y until s.y + s.h) {
                    verticalCells[(cy.toLong() shl 5) + cx.toLong()] = s
                }
            }
            return
        }
        if(infinite) { arrangeSpace(tiles,moved,col,row,freshX,freshY); return }
        val rest = tiles.map { shape(it) }.toMutableList()
        val active = rest.firstOrNull { it.tile == moved }
        val displaced = ArrayList<Span>()
        if(active!=null) {
            rest.remove(active)
            val x = if(paged) col.coerceAtLeast(0)/cols*cols+col.coerceAtLeast(0).rem(cols).coerceAtMost(cols-active.w) else max(0,col)
            val y = row.coerceIn(0,rows-active.h)
            val ox = active.x; val oy = active.y
            pin(active,x,y)
            rest.forEach {
                if(it.x >=0 && it.x<x+active.w && it.x+it.w>x && it.y<y+active.h && it.y+it.h>y) {
                    it.x=ox; it.y=oy
                }
            }
        }
        for(s in rest) if(free(s,s.x,s.y)) pin(s,s.x,s.y) else displaced.add(s)
        val cursor = HashMap<Int,Int>()
        for(s in displaced) {
            val key = s.w * 32 + s.h
            var pos = cursor[key] ?: 0
            while(!free(s,pos/rows,pos%rows)) pos++
            pin(s,pos/rows,pos%rows)
            cursor[key] = pos+1
        }
    }
    private fun Span.located() = tile.spaceX!=null && tile.spaceY!=null || tile.col>=0 && tile.row>=0

    private fun arrangeSpace(tiles:List<Tile>,moved:Tile?,col:Int,row:Int,freshX:Int,freshY:Int) {
        val items=tiles.map { shape(it) }
        val active=items.firstOrNull { it.tile.id==moved?.id }
        val oldX=active?.x ?: 0
        val oldY=active?.y ?: 0
        if(active!=null) pin(active,
            col.coerceIn(-MAX_SPACE_CELL,MAX_SPACE_CELL+1-active.w),
            row.coerceIn(-MAX_SPACE_CELL,MAX_SPACE_CELL+1-active.h))

        // Reserve saved space positions before seeding newly visible tiles from their normal positions.
        val displaced=ArrayList<Span>()
        val fresh=ArrayList<Span>()
        for(saved in listOf(true,false)) for(s in items) {
            if(s===active || (s.tile.spaceX!=null)!=saved) continue
            if(!s.located()) fresh.add(s)
            else if(free(s,s.x,s.y)) pin(s,s.x,s.y)
            else displaced.add(s)
        }
        val searches=HashMap<SearchOrigin,Int>()
        for(s in displaced) {
            val swap=active!=null && active.located() &&
                s.x<active.x+active.w && s.y<active.y+active.h && s.x+s.w>active.x && s.y+s.h>active.y
            if(swap && free(s,oldX,oldY)) pin(s,oldX,oldY)
            else settleNear(s,searches)
        }
        packSpace(fresh,freshX,freshY)
    }

    private data class SearchOrigin(val x:Int,val y:Int,val w:Int,val h:Int)

    /** A larger replacement may no longer fit the old slot. Keep it in the same neighbourhood. */
    private fun settleNear(s:Span,searches:MutableMap<SearchOrigin,Int>) {
        val x=s.x.coerceIn(-MAX_SPACE_CELL,MAX_SPACE_CELL+1-s.w)
        val y=s.y.coerceIn(-MAX_SPACE_CELL,MAX_SPACE_CELL+1-s.h)
        fun tryPin(cx:Int,cy:Int):Boolean {
            if(cx<min(0,x) || cy<min(0,y) || !free(s,cx,cy)) return false
            pin(s,cx,cy)
            return true
        }
        if(tryPin(x,y)) return
        // A tile of at most 8 cells can block at most 15 consecutive candidate anchors
        // on a ray. Remember earlier probes for imported layouts with repeated positions.
        val origin=SearchOrigin(x,y,s.w,s.h)
        for(d in (searches[origin] ?: 1)..(spans.size*15+1)) {
            if(tryPin(x+d,y) || tryPin(x,y+d) || tryPin(x-d,y) || tryPin(x,y-d)) {
                searches[origin]=d
                return
            }
        }
        error("No free space for ${s.tile.id}")
    }

    private fun packSpace(items:List<Span>,x:Int,y:Int) {
        if(items.isEmpty()) return
        val band=max(rows,items.maxOf { it.h })
        val top=y.coerceIn(-MAX_SPACE_CELL,MAX_SPACE_CELL+1-band)
        val cursor=HashMap<Int,Int>()
        for(s in items) {
            val key=s.w*32+s.h
            var pos=cursor[key] ?: 0
            val last=MAX_SPACE_CELL+1-s.w
            val left=x.coerceIn(-MAX_SPACE_CELL,last)
            while(true) {
                // Prefer rightward growth. At the positive limit, continue left of home.
                val offset=pos/band
                val col=if(offset<=last-left) left+offset else last-offset
                if(pos%band+s.h<=band && free(s,col,top+pos%band)) {
                    pin(s,col,top+pos%band)
                    break
                }
                pos++
            }
            cursor[key]=pos+1
        }
    }
    private data class Slot(val span:Span,val x:Int,val y:Int)
    private data class Packing(val slots:List<Slot>,val pages:Int,val holes:Int,val disorder:Int)

    /** First-fit packing of one candidate order; also scores enclosed holes and disorder. */
    private fun evaluate(order:IntArray, shaped:List<Span>, blockWidth:Int): Packing? {
        val n=order.size
        val slots=ArrayList<Slot>(n)
        val used=HashSet<Int>()
        var lastBlock=0
        for(idx in order) {
            val s=shaped[idx]
            var found:Slot?=null
            loop@ for(block in 0..lastBlock+1) {
                for(y in 0..(rows-s.h)) {
                    for(lx in 0..(blockWidth-s.w)) {
                        val x=block*blockWidth+lx
                        var fits=true
                        for(i in x until x+s.w) {
                            for(j in y until y+s.h) if(used.contains(i*32+j)) { fits=false;break }
                            if(!fits) break
                        }
                        if(fits) { found=Slot(s,x,y);break@loop }
                    }
                }
            }
            if(found==null) return null
            slots.add(found)
            for(i in found.x until found.x+s.w) for(j in found.y until found.y+s.h) used.add(i*32+j)
            val b=found.x/blockWidth
            if(b>lastBlock) lastBlock=b
        }
        // Enclosed empty cells: empty cells not reachable from a page edge. A trailing
        // unused area is not a hole; an island trapped between tiles is.
        val pw=blockWidth
        val pageUsed=Array(lastBlock+1){BooleanArray(pw*rows)}
        for(slot in slots) {
            val s=slot.span
            val b=slot.x/pw
            val lx=slot.x-b*pw
            for(i in 0 until s.w) for(j in 0 until s.h) pageUsed[b][(slot.y+j)*pw+lx+i]=true
        }
        var holes=0
        for(pg in 0..lastBlock) {
            val arr=pageUsed[pg]
            val seen=BooleanArray(pw*rows)
            val q=IntArray(pw*rows)
            var head=0;var tail=0
            fun push(i:Int) { if(i in 0 until pw*rows && !arr[i] && !seen[i]) { seen[i]=true;q[tail++]=i } }
            for(x in 0 until pw) { push(x);push((rows-1)*pw+x) }
            for(y in 0 until rows) { push(y*pw);push(y*pw+pw-1) }
            while(head<tail) {
                val p=q[head++];val x=p%pw;val y=p/pw
                if(x>0) push(p-1)
                if(x<pw-1) push(p+1)
                if(y>0) push(p-pw)
                if(y<rows-1) push(p+pw)
            }
            for(i in 0 until pw*rows) if(!arr[i] && !seen[i]) holes++
        }
        var inv=0
        for(i in 0 until n) for(j in i+1 until n) if(order[i]>order[j]) inv++
        return Packing(slots,lastBlock+1,holes,inv)
    }

    private fun betterPack(a:Packing?,b:Packing):Boolean {
        if(a==null) return false
        if(a.pages!=b.pages) return a.pages<b.pages
        if(a.holes!=b.holes) return a.holes<b.holes
        return a.disorder<b.disorder
    }

    /**
     * Packs [tiles] for an explicit remove + auto-compact. Tries the original reading
     * order first, then a few size-aware orders and (for normal widget counts) local
     * swaps. It keeps the packing with the fewest pages and enclosed holes, using the
     * original order as the tie-breaker. This fills holes that a strict original-order
     * pass leaves when mixed tile shapes interlock; ordinary reflow/drag never calls it.
     */
    fun compact(tiles:List<Tile>) {
        cells.clear(); blocks.clear(); spans.clear()
        if(tiles.isEmpty()) return
        val shaped=tiles.map { shape(it) }
        if(horizontal) {
            val hl=HorizontalLayout(rows.coerceIn(1,8), cols.coerceIn(1,8))
            hl.arrange(tiles)
            spans.addAll(hl.spans)
            return
        }
        if(infinite) {
            val fixed=shaped.filter { it.located() }
            packSpace(shaped,fixed.minOfOrNull { it.x } ?: 0,fixed.minOfOrNull { it.y } ?: 0)
            return
        }
        val n=shaped.size
        val blockWidth=max(cols, shaped.maxOf { it.w })
        val base=IntArray(n){it}
        var bestPack=evaluate(base,shaped,blockWidth) ?: return
        var bestOrder=base
        fun consider(order:IntArray) {
            val p=evaluate(order,shaped,blockWidth)
            if(p!=null && betterPack(p,bestPack)) { bestPack=p;bestOrder=order }
        }
        val byArea=compareByDescending<Int> { shaped[it].w*shaped[it].h }.thenBy { it }
        val byHeight=compareByDescending<Int> { shaped[it].h }.thenByDescending { shaped[it].w }.thenBy { it }
        val byWidth=compareByDescending<Int> { shaped[it].w }.thenByDescending { shaped[it].h }.thenBy { it }
        val bySide=compareByDescending<Int> { max(shaped[it].w,shaped[it].h) }
            .thenByDescending { shaped[it].w*shaped[it].h }.thenBy { it }
        for(o in listOf(base.sortedWith(byArea).toIntArray(),base.sortedWith(byHeight).toIntArray(),
            base.sortedWith(byWidth).toIntArray(),base.sortedWith(bySide).toIntArray())) consider(o)
        if(n<=10) {
            var cur=bestOrder.copyOf()
            var curPack=evaluate(cur,shaped,blockWidth) ?: bestPack
            var rounds=0
            while(rounds++<4) {
                var improved=false
                for(i in 0 until n) for(j in i+1 until n) {
                    val trial=cur.copyOf()
                    val t=trial[i];trial[i]=trial[j];trial[j]=t
                    val p=evaluate(trial,shaped,blockWidth)
                    if(p!=null && betterPack(p,curPack)) { cur=trial;curPack=p;improved=true }
                }
                if(!improved) break
            }
            if(betterPack(curPack,bestPack)) { bestPack=curPack;bestOrder=cur }
        }
        for(slot in bestPack.slots) pin(slot.span,slot.x,slot.y)
    }
    fun commit() = spans.forEach {
        if(infinite) { it.tile.spaceX=it.x; it.tile.spaceY=it.y }
        else { it.tile.col=it.x; it.tile.row=it.y }
    }
}

class Geometry(val width:Int, val height:Int, val layout:Layout, val stretch:Boolean,
               val left:Float, val top:Float, val right:Float, val bottom:Float, gapX:Float, gapY:Float,
               /** True 1:1 square-flow mode: vertical-only grids use cellWidth for cellHeight too. */
               val squareCell:Boolean = false) {
    /** True when the continuous engine is flowing right (fixed rows, unlimited columns). */
    val horizontal: Boolean = layout.vertical && layout.horizontal
    private val aw = max(1f,width-left-right)
    private val ah = max(1f,height-top-bottom)
    val gx = min(gapX,aw/layout.cols*.85f)
    val gy = min(gapY,ah/layout.rows*.85f)
    private val cw = (aw-(layout.cols-1)*gx)/layout.cols
    private val ch = (ah-(layout.rows-1)*gy)/layout.rows
    val ux = if(horizontal) ch else if(layout.vertical) cw else if(stretch) cw else if(layout.paged || layout.infinite) min(cw,ch) else ch
    val uy = if(horizontal) ch else if(layout.vertical) {
        if (squareCell) ux else if(stretch) ch else min(cw,ch)
    } else if(stretch) ch else ux
    val dx = ux+gx
    val dy = uy+gy
    val startX = left+if(horizontal) 0f else if(layout.vertical || layout.paged || layout.infinite) (aw-layout.cols*dx+gx)*.5f else 0f
    val startY = if(layout.vertical && !horizontal) top else top+(ah-layout.rows*dy+gy)*.5f
    val pages = max(1,(layout.end+layout.cols-1)/layout.cols)
    val limit = if(horizontal) horizontalLimit(0)
        else if(layout.vertical) verticalLimit(0)
        else if(layout.paged) (pages-1)*width
        else max(0,ceil(startX+layout.end*dx-gx+right-width).toInt())
    /** Vertical continuous scroll maximum Y (in px). Browse mode uses extraRows=0; Edit/Move allows extending downward. */
    fun verticalLimit(extraRows: Int = 0): Int {
        val totalRows = max(layout.rows, layout.bottomRow + extraRows)
        return max(0, ceil(startY + totalRows * dy - gy + bottom - height).toInt())
    }
    /** Horizontal continuous scroll maximum X (in px). Edit/Move allows extending right. */
    fun horizontalLimit(extraCols: Int = 0): Int {
        val totalCols = max(layout.cols, layout.end + extraCols)
        return max(0, ceil(startX + totalCols * dx - gx + right - width).toInt())
    }
    /** Whole columns that fit between the left margin and the right edge, at least one. */
    val visibleCols: Int get() = if (!horizontal) layout.cols
        else max(1, ((width - startX - right + gx) / dx).toInt())
    fun x(col:Int) = if(layout.paged) col/layout.cols*width+startX+col%layout.cols*dx else startX+col*dx
    fun y(row:Int) = startY + row * dy
    fun col(x:Float):Int = if(layout.vertical) ((x-startX)/dx).roundToInt().coerceIn(0,layout.cols-1)
        else if(layout.paged) floor(x/width).toInt()*layout.cols+((x%width-startX)/dx).roundToInt().coerceIn(0,layout.cols-1)
        else ((x-startX)/dx).roundToInt()
    fun row(y:Float):Int = ((y - startY) / dy).roundToInt().coerceAtLeast(0)
}
