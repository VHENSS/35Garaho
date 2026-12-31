package zes.grh.ui.launcher

import android.content.*
import org.json.JSONArray
import zes.grh.core.AutoCompact
import zes.grh.core.grid.*

data class App(val component:ComponentName, val name:String,val key:String=name,val group:String="#") {
    val id = component.flattenToString()
}

class Desktop(val p:SharedPreferences) {
    var installed = emptyMap<String,App>()
    val all get() = p.getBoolean("all",false)
    val key get() = if(all) "tilesAll" else "tiles"
    var removed=mutableSetOf<String>()
    var hidden=mutableSetOf<String>()
    var tiles=mutableListOf<Tile>()
    var layout=Layout(GarahoGrid.DEFAULT_COLS,GarahoGrid.DEFAULT_ROWS,paged=false,infinite=false,vertical=true,
        horizontal=ScrollAxisPolicy.homeHorizontal(p))
    private var undoSnapshot: String? = null
    private fun newLayout(): Layout {
        val cols = number("cols", GarahoGrid.DEFAULT_COLS).coerceIn(GarahoGrid.MIN_GRID, GarahoGrid.MAX_GRID)
        val rows = number("rows", GarahoGrid.DEFAULT_ROWS).coerceIn(GarahoGrid.MIN_GRID, GarahoGrid.MAX_GRID)
        return Layout(cols, rows, paged = false, infinite = false, vertical = true,
            horizontal = ScrollAxisPolicy.homeHorizontal(p))
    }
    fun number(key:String,default:Int) = p.getInt(key,default)
    fun snapshotTilesJson(): String {
        val arr = JSONArray()
        tiles.forEach { arr.put(it.json()) }
        return arr.toString()
    }
    fun restoreTilesJson(snap: String): Boolean {
        val restored = runCatching { Tile.parse(JSONArray(snap)) }.getOrNull() ?: return false
        tiles = restored
        reflow()
        return true
    }
    fun recordUndoSnapshot() {
        undoSnapshot = snapshotTilesJson()
    }
    fun canUndoLayout(): Boolean = undoSnapshot != null
    fun undoLastLayoutChange(): Boolean {
        val snap = undoSnapshot ?: return false
        undoSnapshot = null
        return restoreTilesJson(snap)
    }
    fun load(apps:List<App>) {
        GarahoGrid.ensureDefaults(p)
        installed=apps.associateBy { it.id }
        removed=p.getStringSet("removedAll",emptySet())!!.toMutableSet()
        hidden=HiddenAppsStore.read(p)
        val saved=p.getString(key,null)?.let { runCatching { Tile.parse(JSONArray(it)) }.getOrNull() }
        // First-launch default 3x4 Garaho layout.
        tiles=saved ?: GarahoGrid.buildDefaultLayout(apps, HomeLayoutPreset.CLOCK_FIRST)
        if(all) {
            val current=tiles.mapTo(hashSetOf()) { it.id }
            apps.forEach { if(it.id !in current && it.id !in removed) tiles.add(Tile(it.id, 1, 1)) }
        }
        reflow()
    }
    fun applyHomePreset(preset: HomeLayoutPreset) {
        recordUndoSnapshot()
        p.edit().putInt("cols", 3).putInt("rows", 4).apply()
        tiles = GarahoGrid.buildDefaultLayout(installed.values.toList(), preset)
        if (preset == HomeLayoutPreset.MINIMAL_TRANSPARENT) {
            FocusAndLayerConfig(p).applyLayerPreset(TileLayerPreset.TRANSPARENT_BACKGROUND)
        }
        reflow()
    }
    /** Adapts oversized tiles cleanly when switching grid columns while preserving relative order. */
    fun adaptSizesForColumns(newCols: Int) {
        // Horizontal flow keeps `rows` fixed and grows columns to the right: widths may
        // legitimately exceed the visible column count, so only reflow (height clamping
        // happens inside HorizontalLayout) instead of clamping cols/tiles.
        if (ScrollAxisPolicy.homeHorizontal(p)) { reflow(); return }
        val c = newCols.coerceIn(GarahoGrid.MIN_GRID, GarahoGrid.MAX_GRID)
        for (t in tiles) {
            if (t.w > c) {
                val (mw, mh) = GarahoGrid.mapSizeForColumns(t, c)
                t.w = mw
                t.h = mh
            }
            if (t.col >= 0 && t.col + t.w > c) {
                t.col = (c - t.w).coerceAtLeast(0)
            }
        }
        reflow()
    }
    /**
     * Re-adapts tile spans cleanly from a pre-session [baseSnapshot] when live-previewing column
     * count so stepping e.g. `3 -> 2 -> 3` restores full-width tiles instead of permanently shrinking them.
     */
    fun adaptSizesFromSnapshot(baseSnapshot: String, newCols: Int) {
        val base = runCatching { Tile.parse(JSONArray(baseSnapshot)) }.getOrNull()
        if (base != null) tiles = base
        adaptSizesForColumns(newCols)
    }
    fun visible() = tiles.filter {
        if(it.id.startsWith("widget/")) true // hosted app widgets: always visible
        else if(it.id=="settings") !p.getBoolean("hideSettings",false)
        else !it.app || it.id in installed && it.id !in hidden
    }
    fun reflow() {
        layout=newLayout()
        layout.arrange(visible())
        if (layout.horizontalFlow) {
            // Persist the horizontal flow coordinates (columns may exceed `cols`); the
            // vertical-axis switch will clamp/displace them again losslessly.
            layout.commit()
        } else {
            layout.spans.forEach { if(it.tile.col<0 || it.tile.row<0) { it.tile.col=it.x; it.tile.row=it.y } }
        }
        save()
    }
    /** Resize a tile from a settings page without moving it to its other layout's coordinates. */
    fun replaceAtCurrentPosition(tile:Tile) {
        val span=layout.spans.firstOrNull { it.tile.id==tile.id }
        if(span==null) reflow() else place(tile,span.x,span.y)
    }
    fun place(tile:Tile,x:Int,y:Int, mode: MovePlacementMode = MovePlacementMode.DISPLACE): Boolean {
        recordUndoSnapshot()
        layout.arrange(visible(), tile, x, y, placementMode = mode)
        if (!layout.lastPlacementSucceeded) return false
        layout.commit()
        save()
        return true
    }
    fun removeTile(tile:Tile) {
        val index=tiles.indexOfFirst { it.id==tile.id }
        if(index<0) return
        recordUndoSnapshot()
        tiles.removeAt(index)
        // Auto-reflow / auto-fill stays permanently disabled: remaining tiles hold their exact positions.
        reflow()
    }
    fun compactIfEnabled() {
        // Auto-compact stays disabled; reflow preserves explicit tile positions.
        reflow()
    }
    fun compact() {
        reflow()
    }
    /** Single source of truth for bulk hidden-app updates (Hidden Apps Manager Save / Restore All). */
    fun setHiddenApps(nextHidden: Set<String>) {
        hidden.clear()
        hidden.addAll(nextHidden)
        HiddenAppsStore.write(p, hidden, synchronous = true)
        reflow()
    }
    fun hideApp(appId: String) {
        if (hidden.add(appId)) {
            HiddenAppsStore.write(p, hidden, synchronous = true)
            reflow()
        }
    }
    fun unhideApp(appId: String) {
        if (hidden.remove(appId)) {
            HiddenAppsStore.write(p, hidden, synchronous = true)
            reflow()
        }
    }
    fun save() {
        val arr=JSONArray()
        tiles.forEach { arr.put(it.json()) }
        p.edit().putString(key,arr.toString()).putStringSet("hidden",HashSet(hidden)).putStringSet("removedAll",HashSet(removed)).apply()
    }
}
