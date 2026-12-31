package zes.grh.core.grid

import android.graphics.RectF
import android.view.animation.Interpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Project in double precision *before* converting to Canvas coordinates. Clamp
// distant, culled boxes so their local dimensions (used by size caches) stay valid.
private fun localPosition(index: Int, pitch: Float, origin: Long) =
    (index * pitch.toDouble() - origin).coerceIn(-1_000_000.0, 1_000_000.0).toFloat()

internal fun localX(geo: Geometry, col: Int, origin: Long) =
    geo.startX + localPosition(col, geo.dx, origin)

internal fun localY(geo: Geometry, row: Int, origin: Long) =
    geo.startY + localPosition(row, geo.dy, origin)

/**
 * Logical space is sparse. Only the viewport, never the whole surface, is rasterised.
 * The world coordinates are Long pixels; the painter and edit poses share a nearby
 * floating origin so a one-pixel drag still works a million cells away from home.
 */
internal class BoardViewport {
    var x = 0L
        private set
    var y = 0L
        private set
    var baseX = 0L
        private set
    var baseY = 0L
        private set
    val shiftX get() = (baseX - x).toFloat()
    val shiftY get() = (baseY - y).toFloat()
    var minX = 0L
        private set
    var minY = 0L
        private set
    var maxX = 0L
        private set
    var maxY = 0L
        private set
    var homeX = 0L
        private set
    var homeY = 0L
        private set
    private var minCol = 0
    private var minRow = 0
    private var infinite = false
    private var horizontal = false
    private var cellX = 1f
    private var cellY = 1f

    fun configure(
        geo: Geometry, custom: Boolean, homeCol: Int, homeRow: Int, reset: Boolean,
        extraRows: Int = 0, extraCols: Int = 0
    ) {
        infinite = geo.layout.infinite
        horizontal = geo.layout.vertical && geo.layout.horizontal
        cellX = geo.dx
        cellY = geo.dy
        if (horizontal) {
            // Fixed rows, unlimited columns to the right: the continuous engine uses the
            // X axis as its flow axis. The board's painter works in base-relative local
            // coordinates, so rebase as the offset travels far right.
            minCol = 0
            minRow = 0
            minX = 0L
            minY = 0L
            maxX = geo.horizontalLimit(extraCols).toLong()
            maxY = 0L
            homeX = 0L
            homeY = 0L
            if (reset) move(0L, 0L) else move(x, 0L)
            rebase()
            return
        }
        if (geo.layout.vertical) {
            minCol = 0
            minRow = 0
            minX = 0L
            minY = 0L
            maxX = 0L
            maxY = geo.verticalLimit(extraRows).toLong()
            homeX = 0L
            homeY = 0L
            if (reset) move(0L, 0L) else move(0L, y)
            rebase()
            return
        }
        val limit = Layout.MAX_SPACE_CELL
        // Clearing the custom home must not strand existing tiles above or left of zero.
        minCol = if (!infinite) 0 else if (custom) -limit else min(0, geo.layout.spans.minOfOrNull { it.x } ?: 0)
        minRow = if (!infinite) 0 else if (custom) -limit else min(0, geo.layout.spans.minOfOrNull { it.y } ?: 0)
        minX = pixel(minCol, cellX)
        minY = pixel(minRow, cellY)
        maxX = if (infinite) pixel(limit, cellX) else geo.limit.toLong()
        maxY = if (infinite) pixel(limit, cellY) else 0L
        homeX = if (infinite && custom) pixel(homeCol.coerceIn(-limit, limit), cellX) else 0L
        homeY = if (infinite && custom) pixel(homeRow.coerceIn(-limit, limit), cellY) else 0L
        if (reset) move(homeX, homeY) else move(x, y)
        if(reset || !infinite) rebase()
    }

    /**
     * Select the nearest page relative to home, or at least the adjacent page on a
     * deliberate fling. Round once, after multiplication, to avoid accumulated drift.
     */
    fun page(value: Long, start: Long, home: Long, pitch: Double, velocity: Float, threshold: Float): Long {
        if (pitch <= 0.0) return home
        val current = ((value - home) / pitch).roundToLong()
        val from = ((start - home) / pitch).roundToLong()
        val index = when {
            velocity > threshold -> min(current, from - 1)
            velocity < -threshold -> max(current, from + 1)
            else -> current
        }
        return home + (index * pitch).roundToLong()
    }

    fun move(nextX: Long, nextY: Long, extraX: Long = 0L) {
        x = nextX.coerceIn(minX, maxX + extraX)
        y = nextY.coerceIn(minY, maxY)
    }

    fun needsRebase() = (infinite || horizontal) && (abs(x - baseX) > 16384 || abs(y - baseY) > 16384)
    fun rebase() {
        baseX = if (infinite || horizontal) x else 0L
        baseY = if (infinite || horizontal) y else 0L
    }

    fun column(screen: Float = 0f, span: Int = 1) = cell(x, screen, cellX, minCol, span)
    fun row(screen: Float = 0f, span: Int = 1) = cell(y, screen, cellY, minRow, span)
    private fun cell(offset: Long, screen: Float, pitch: Float, low: Int, span: Int) =
        ((offset.toDouble() + screen) / pitch).roundToInt().coerceIn(low, Layout.MAX_SPACE_CELL + 1 - span)
    fun pixel(index: Int, pitch: Float) = (index * pitch.toDouble()).roundToLong()
}

/**
 * Mutable float rectangle used by pure edit-motion layout maths.
 *
 * Board draws from android.graphics.RectF; this small value type keeps the "what if"
 * preview planner and its duration policy on a plain JVM so they can be unit tested
 * without Robolectric.
 */
internal class EditBox {
    var left = 0f
    var top = 0f
    var right = 0f
    var bottom = 0f

    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun set(left: Float, top: Float, right: Float, bottom: Float): EditBox {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
        return this
    }

    fun set(other: EditBox): EditBox = set(other.left, other.top, other.right, other.bottom)

    fun inset(dx: Float, dy: Float) {
        left += dx
        top += dy
        right -= dx
        bottom -= dy
    }

    /**
     * Fills this box with the board rectangle for [span], using exactly the formulas the
     * board has always used: optional square-lock inset for square spans, then the app
     * icon inset. Keeping this in one pure place guarantees drag/resize previews line up
     * with the rectangles rebuild() draws after a commit.
     */
    fun setSpan(span: Span, geo: Geometry, stretch: Boolean, appInset: Float,
                baseX: Long = 0, baseY: Long = 0): EditBox {
        val w = span.w * geo.dx - geo.gx
        val h = span.h * geo.dy - geo.gy
        val flow = geo.layout.infinite || geo.layout.vertical && geo.layout.horizontal
        val x = if (flow) localX(geo, span.x, baseX) else geo.x(span.x)
        val y = if (flow) localY(geo, span.y, baseY) else geo.startY + span.y * geo.dy
        set(x, y, x + w, y + h)
        if (!stretch && span.w == span.h) inset(max(0f, w - h) / 2f, max(0f, h - w) / 2f)
        if (span.tile.app) {
            val pad = min(appInset, min(width, height) * .36f)
            inset(pad, pad)
        }
        return this
    }

    /** Linear blend of [from] and [to] at [t], written into this box. */
    fun blend(from: EditBox, to: EditBox, t: Float): EditBox = set(
        from.left + (to.left - from.left) * t,
        from.top + (to.top - from.top) * t,
        from.right + (to.right - from.right) * t,
        from.bottom + (to.bottom - from.bottom) * t
    )

    fun sameAs(other: EditBox, eps: Float = .01f): Boolean =
        abs(left - other.left) <= eps && abs(top - other.top) <= eps &&
            abs(right - other.right) <= eps && abs(bottom - other.bottom) <= eps
}

/**
 * Duration policy for edit transitions. The user's motion duration (MotionSpec) sets the
 * pace; live drag / resize previews get a shorter cap so tiles do not trail the finger,
 * while the post-drop settle may use the full duration (bounded for sanity).
 */
internal object EditTiming {
    const val FALLBACK = 350
    const val PREVIEW_MIN = 80
    const val PREVIEW_MAX = 190
    const val TARGET_MIN = 80
    const val TARGET_MAX = 150
    const val SETTLE_MIN = 160
    const val SETTLE_MAX = 480

    fun base(value: Int): Int = value.coerceIn(120, 800)

    fun preview(value: Int): Int = (base(value) * .55f).roundToInt().coerceIn(PREVIEW_MIN, PREVIEW_MAX)

    fun target(value: Int): Int = (base(value) * .40f).roundToInt().coerceIn(TARGET_MIN, TARGET_MAX)

    fun settle(value: Int): Int = base(value).coerceIn(SETTLE_MIN, SETTLE_MAX)
}

/**
 * Reusable "what if" planner for drag and resize previews.
 *
 * [plan] runs [Layout.arrange] on a throw-away Layout over a copied moved tile, so the live
 * Desktop layout, every Tile's col/row/w/h and persisted state stay untouched until the
 * gesture is actually committed. It is only called from touch handling (never onDraw).
 */
internal class EditPreviewPlanner {
    private var cols = -1
    private var rows = -1
    private var paged = false
    private var infinite = false
    private var vertical = false
    private var horizontal = false
    private var layout: Layout? = null
    private val scratch = ArrayList<Tile>()

    fun plan(
        geo: Geometry, tiles: List<Tile>, movedId: String, col: Int, row: Int,
        w: Int = 0, h: Int = 0
    ): Boolean {
        val cols = geo.layout.cols
        val rows = geo.layout.rows
        val paged = geo.layout.paged
        if (this.cols != cols || this.rows != rows || this.paged != paged || infinite != geo.layout.infinite ||
            this.vertical != geo.layout.vertical || this.horizontal != geo.layout.horizontal) {
            this.cols = cols
            this.rows = rows
            this.paged = paged
            infinite = geo.layout.infinite
            vertical = geo.layout.vertical
            horizontal = geo.layout.horizontal
            layout = Layout(cols, rows, paged, infinite, vertical, horizontal)
        }
        val target = layout ?: return false
        scratch.clear()
        var moved: Tile? = null
        for (tile in tiles) {
            if (tile.id == movedId) {
                val copy = if (w > 0 && h > 0 && (tile.w != w || tile.h != h)) tile.copy(w = w, h = h) else tile
                moved = copy
                scratch.add(copy)
            } else {
                scratch.add(tile)
            }
        }
        val active = moved ?: return false
        target.arrange(scratch, active, col, row)
        return true
    }

    val spans: List<Span> get() = layout?.spans ?: emptyList()

    fun span(id: String): Span? = layout?.spans?.firstOrNull { it.tile.id == id }

    /** Writes the rectangle the board would draw for [id] after committing this plan. */
    fun box(id: String, geo: Geometry, stretch: Boolean, appInset: Float, out: EditBox,
            baseX: Long = 0, baseY: Long = 0): Boolean {
        val span = span(id) ?: return false
        out.setSpan(span, geo, stretch, appInset, baseX, baseY)
        return true
    }
}

/**
 * Preallocated per-tile from/to rectangles for one edit animation. Coordinates are board
 * content coordinates; Board applies its scroll offset while drawing. Sampling performs no
 * allocations, so it is safe to call from onDraw().
 */
internal class EditPoses {
    private class Pose {
        val from = RectF()
        val to = RectF()
    }

    private val poses = HashMap<String, Pose>()
    private var start = 0L
    private var duration = 1
    private var curve: Interpolator? = null

    var active = false
        private set

    /** Starts (or restarts) the timing; previously written from/to poses are kept. */
    fun start(now: Long, durationMs: Int, interpolator: Interpolator?) {
        start = now
        duration = durationMs.coerceAtLeast(1)
        curve = interpolator
        active = true
    }

    fun clear() {
        poses.clear()
        active = false
        curve = null
    }

    fun put(id: String, from: RectF, to: RectF) {
        val p = poses[id] ?: Pose().also { poses[id] = it }
        p.from.set(from)
        p.to.set(to)
    }

    fun put(id: String, from: RectF, to: EditBox) {
        val p = poses[id] ?: Pose().also { poses[id] = it }
        p.from.set(from)
        p.to.set(to.left, to.top, to.right, to.bottom)
    }

    fun put(
        id: String,
        fl: Float, ft: Float, fr: Float, fb: Float,
        tl: Float, tt: Float, tr: Float, tb: Float
    ) {
        val p = poses[id] ?: Pose().also { poses[id] = it }
        p.from.set(fl, ft, fr, fb)
        p.to.set(tl, tt, tr, tb)
    }

    /** Eased progress for [now]; returns 1 when idle or finished. Overshoot curves are kept. */
    fun fraction(now: Long): Float {
        if (!active) return 1f
        val linear = ((now - start).toFloat() / duration).coerceIn(0f, 1f)
        if (linear >= 1f) return 1f
        return curve?.getInterpolation(linear) ?: linear
    }

    fun done(now: Long): Boolean = !active || now - start >= duration

    /** Writes the displayed content rectangle for [id] into [out]. Allocation-free. */
    fun sample(id: String, fraction: Float, out: RectF): Boolean {
        val p = poses[id] ?: return false
        val f = p.from
        val to = p.to
        out.set(
            f.left + (to.left - f.left) * fraction,
            f.top + (to.top - f.top) * fraction,
            f.right + (to.right - f.right) * fraction,
            f.bottom + (to.bottom - f.bottom) * fraction
        )
        return true
    }
}

/**
 * Eased rectangle follower used by the drag target highlight / landing preview so the
 * accent target rectangle glides to the new grid slot instead of teleporting. Sampling is
 * allocation-free.
 */
internal class EditRectAnimation {
    val value = RectF()
    private val from = RectF()
    private val to = RectF()
    private var start = 0L
    private var duration = 1
    private var curve: Interpolator? = null

    var active = false
        private set

    fun snap(r: RectF) {
        value.set(r)
        from.set(r)
        to.set(r)
        active = false
    }

    fun moveTo(now: Long, durationMs: Int, interpolator: Interpolator?, target: RectF) {
        from.set(value)
        to.set(target)
        start = now
        duration = durationMs.coerceAtLeast(1)
        curve = interpolator
        active = true
    }

    fun cancel() {
        active = false
    }

    /**
     * Moves the current value and both animation endpoints by the same delta. Used while
     * edge auto-scroll shifts the content under a target highlight.
     */
    fun shift(dx: Float, dy: Float) {
        value.offset(dx, dy)
        from.offset(dx, dy)
        to.offset(dx, dy)
    }

    /** Advances [value]; returns whether the animation is still running. */
    fun update(now: Long): Boolean {
        if (!active) return false
        val linear = ((now - start).toFloat() / duration).coerceIn(0f, 1f)
        if (linear >= 1f) {
            value.set(to)
            active = false
            return false
        }
        val t = curve?.getInterpolation(linear) ?: linear
        value.set(
            from.left + (to.left - from.left) * t,
            from.top + (to.top - from.top) * t,
            from.right + (to.right - from.right) * t,
            from.bottom + (to.bottom - from.bottom) * t
        )
        return true
    }
}
