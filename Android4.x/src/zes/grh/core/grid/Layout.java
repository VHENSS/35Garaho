package zes.grh.core.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import zes.grh.compat.Compat;

/** Logical sizes remain intact when a smaller grid temporarily reduces visible spans. */
public final class Layout {
    public static final int MAX_SPACE_CELL = 1000000;

    public final int cols;
    public final int rows;
    public final boolean paged;
    public final boolean infinite;
    public final ArrayList<Span> spans = new ArrayList<Span>();

    private final HashMap<Integer, Span> cells = new HashMap<Integer, Span>();
    // Only allocate touched 16 x 16 blocks. Each of the 16 rows stores a column bit mask.
    private final HashMap<Long, int[]> blocks = new HashMap<Long, int[]>();

    public Layout(int cols, int rows, boolean paged) {
        this(cols, rows, paged, false);
    }

    public Layout(int cols, int rows, boolean paged, boolean infinite) {
        if (cols < 1 || cols > 16 || rows < 1 || rows > 16) {
            throw new IllegalArgumentException("Grid dimensions out of range: " + cols + "x" + rows);
        }
        this.cols = cols;
        this.rows = rows;
        this.paged = paged && !infinite;
        this.infinite = infinite;
    }

    public int end() {
        int count = spans.size();
        if (count == 0) return 0;
        int max = spans.get(0).x + spans.get(0).w;
        for (int i = 1; i < count; i++) {
            Span s = spans.get(i);
            int e = s.x + s.w;
            if (e > max) max = e;
        }
        return max;
    }

    public boolean validHome(int x, int y) {
        if (!infinite || x < -MAX_SPACE_CELL || x > MAX_SPACE_CELL + 1 - cols
                || y < -MAX_SPACE_CELL || y > MAX_SPACE_CELL + 1 - rows) {
            return false;
        }
        int right = x + cols;
        int bottom = y + rows;
        boolean occupied = false;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s.x >= right || s.y >= bottom || s.x + s.w <= x || s.y + s.h <= y) continue;
            if (s.x < x || s.y < y || s.x + s.w > right || s.y + s.h > bottom) return false;
            occupied = true;
        }
        return occupied;
    }

    private Span shape(Tile t) {
        if (infinite) {
            return new Span(t, t.w, t.h,
                    t.spaceX != null ? t.spaceX.intValue() : t.col,
                    t.spaceY != null ? t.spaceY.intValue() : t.row);
        }
        int maxW = paged ? cols : Math.max(8, cols);
        int limitW = Math.min(t.w, maxW);
        int limitH = Math.min(rows, t.h);
        List<Tile.Size> sizes = t.sizes();
        Tile.Size lastFit = null;
        Tile.Size lastPreferred = null;
        boolean app = t.isApp();
        for (int i = 0; i < sizes.size(); i++) {
            Tile.Size sz = sizes.get(i);
            if (sz.w <= limitW && sz.h <= limitH) {
                lastFit = sz;
                if (app) {
                    if (t.w > t.h) {
                        if (sz.w > sz.h) lastPreferred = sz;
                    } else if (t.w < t.h) {
                        if (sz.w < sz.h) lastPreferred = sz;
                    } else {
                        if (sz.w == sz.h) lastPreferred = sz;
                    }
                }
            }
        }
        // App tiles can now be square or wide. When a smaller grid has to shrink a
        // tile, keep its stored aspect first (2x2 stays square, 4x2 stays wide) and
        // only fall back to any other fitting size when no matching shape fits.
        Tile.Size size = app ? (lastPreferred != null ? lastPreferred : lastFit) : lastFit;
        int w = size != null ? size.w : Math.min(Math.min(maxW, t.w), t.w == t.h ? rows : maxW);
        int h = size != null ? size.h : Math.min(Math.min(rows, t.h), t.w == t.h ? w : rows);
        return new Span(t, w, h, t.col, t.row);
    }

    private boolean valid(Span s, int x, int y) {
        return x >= 0 && y >= 0 && y + s.h <= rows && (!paged || (x % cols) + s.w <= cols);
    }

    private boolean spaceCells(Span s, int x, int y, boolean claim) {
        if (x < -MAX_SPACE_CELL || x > MAX_SPACE_CELL + 1 - s.w
                || y < -MAX_SPACE_CELL || y > MAX_SPACE_CELL + 1 - s.h) {
            return false;
        }
        int bxStart = x >> 4;
        int bxEnd = (x + s.w - 1) >> 4;
        int byStart = y >> 4;
        int byEnd = (y + s.h - 1) >> 4;
        for (int bx = bxStart; bx <= bxEnd; bx++) {
            int left = Math.max(0, x - bx * 16);
            int right = Math.min(16, x + s.w - bx * 16);
            int mask = ((1 << (right - left)) - 1) << left;
            for (int by = byStart; by <= byEnd; by++) {
                // Signed block indices fit in [-62500,62500]. The stride exceeds the full Y range.
                Long key = Long.valueOf(bx * 131072L + by);
                int[] bits = blocks.get(key);
                if (bits == null) {
                    if (!claim) continue;
                    bits = new int[16];
                    blocks.put(key, bits);
                }
                int jStart = Math.max(0, y - by * 16);
                int jEnd = Math.min(16, y + s.h - by * 16);
                for (int j = jStart; j < jEnd; j++) {
                    if (claim) {
                        bits[j] |= mask;
                    } else if ((bits[j] & mask) != 0) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean free(Span s, int x, int y) {
        if (infinite) return spaceCells(s, x, y, false);
        if (!valid(s, x, y)) return false;
        for (int i = x; i < x + s.w; i++) {
            for (int j = y; j < y + s.h; j++) {
                if (cells.containsKey(Integer.valueOf(i * 16 + j))) return false;
            }
        }
        return true;
    }

    private void pin(Span s, int x, int y) {
        s.x = x;
        s.y = y;
        if (infinite) {
            if (!spaceCells(s, x, y, true)) {
                throw new IllegalStateException("Space cells occupied for " + s.tile.id);
            }
        } else {
            for (int i = x; i < x + s.w; i++) {
                for (int j = y; j < y + s.h; j++) {
                    cells.put(Integer.valueOf(i * 16 + j), s);
                }
            }
        }
        spans.add(s);
    }

    public void arrange(List<Tile> tiles) {
        arrange(tiles, null, 0, 0, 0, 0);
    }

    public void arrange(List<Tile> tiles, Tile moved, int col, int row) {
        arrange(tiles, moved, col, row, 0, 0);
    }

    public void arrange(List<Tile> tiles, Tile moved, int col, int row, int freshX, int freshY) {
        cells.clear();
        blocks.clear();
        spans.clear();
        if (infinite) {
            arrangeSpace(tiles, moved, col, row, freshX, freshY);
            return;
        }
        ArrayList<Span> rest = new ArrayList<Span>(tiles.size());
        Span active = null;
        for (int i = 0; i < tiles.size(); i++) {
            Span s = shape(tiles.get(i));
            if (active == null && moved != null && s.tile.equals(moved)) {
                active = s;
            } else {
                rest.add(s);
            }
        }
        ArrayList<Span> displaced = new ArrayList<Span>();
        if (active != null) {
            int clampedCol = Math.max(0, col);
            int x = paged
                    ? (clampedCol / cols) * cols + Math.min(clampedCol % cols, cols - active.w)
                    : clampedCol;
            int y = Compat.clamp(row, 0, rows - active.h);
            int ox = active.x;
            int oy = active.y;
            pin(active, x, y);
            for (int i = 0; i < rest.size(); i++) {
                Span it = rest.get(i);
                if (it.x >= 0 && it.x < x + active.w && it.x + it.w > x
                        && it.y < y + active.h && it.y + it.h > y) {
                    it.x = ox;
                    it.y = oy;
                }
            }
        }
        for (int i = 0; i < rest.size(); i++) {
            Span s = rest.get(i);
            if (free(s, s.x, s.y)) pin(s, s.x, s.y);
            else displaced.add(s);
        }
        HashMap<Integer, Integer> cursor = new HashMap<Integer, Integer>();
        for (int i = 0; i < displaced.size(); i++) {
            Span s = displaced.get(i);
            Integer key = Integer.valueOf(s.w * 32 + s.h);
            Integer prev = cursor.get(key);
            int pos = prev != null ? prev.intValue() : 0;
            while (!free(s, pos / rows, pos % rows)) pos++;
            pin(s, pos / rows, pos % rows);
            cursor.put(key, Integer.valueOf(pos + 1));
        }
    }

    private static boolean located(Span s) {
        return (s.tile.spaceX != null && s.tile.spaceY != null)
                || (s.tile.col >= 0 && s.tile.row >= 0);
    }

    private void arrangeSpace(List<Tile> tiles, Tile moved, int col, int row, int freshX, int freshY) {
        ArrayList<Span> items = new ArrayList<Span>(tiles.size());
        Span active = null;
        for (int i = 0; i < tiles.size(); i++) {
            Span s = shape(tiles.get(i));
            items.add(s);
            if (active == null && moved != null && s.tile.id.equals(moved.id)) {
                active = s;
            }
        }
        int oldX = active != null ? active.x : 0;
        int oldY = active != null ? active.y : 0;
        if (active != null) {
            pin(active,
                    Compat.clamp(col, -MAX_SPACE_CELL, MAX_SPACE_CELL + 1 - active.w),
                    Compat.clamp(row, -MAX_SPACE_CELL, MAX_SPACE_CELL + 1 - active.h));
        }

        // Reserve saved space positions before seeding newly visible tiles from their normal positions.
        ArrayList<Span> displaced = new ArrayList<Span>();
        ArrayList<Span> fresh = new ArrayList<Span>();
        for (int pass = 0; pass < 2; pass++) {
            boolean saved = pass == 0;
            for (int i = 0; i < items.size(); i++) {
                Span s = items.get(i);
                if (s == active || (s.tile.spaceX != null) != saved) continue;
                if (!located(s)) fresh.add(s);
                else if (free(s, s.x, s.y)) pin(s, s.x, s.y);
                else displaced.add(s);
            }
        }
        HashMap<SearchOrigin, Integer> searches = new HashMap<SearchOrigin, Integer>();
        for (int i = 0; i < displaced.size(); i++) {
            Span s = displaced.get(i);
            boolean swap = active != null && located(active)
                    && s.x < active.x + active.w && s.y < active.y + active.h
                    && s.x + s.w > active.x && s.y + s.h > active.y;
            if (swap && free(s, oldX, oldY)) pin(s, oldX, oldY);
            else settleNear(s, searches);
        }
        packSpace(fresh, freshX, freshY);
    }

    private static final class SearchOrigin {
        final int x, y, w, h;

        SearchOrigin(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SearchOrigin)) return false;
            SearchOrigin other = (SearchOrigin) o;
            return x == other.x && y == other.y && w == other.w && h == other.h;
        }

        @Override
        public int hashCode() {
            int result = x;
            result = 31 * result + y;
            result = 31 * result + w;
            result = 31 * result + h;
            return result;
        }
    }

    private boolean tryPinNear(Span s, int originX, int originY, int cx, int cy) {
        if (cx < Math.min(0, originX) || cy < Math.min(0, originY) || !free(s, cx, cy)) return false;
        pin(s, cx, cy);
        return true;
    }

    /** A larger replacement may no longer fit the old slot. Keep it in the same neighbourhood. */
    private void settleNear(Span s, HashMap<SearchOrigin, Integer> searches) {
        int x = Compat.clamp(s.x, -MAX_SPACE_CELL, MAX_SPACE_CELL + 1 - s.w);
        int y = Compat.clamp(s.y, -MAX_SPACE_CELL, MAX_SPACE_CELL + 1 - s.h);
        if (tryPinNear(s, x, y, x, y)) return;
        // A tile of at most 8 cells can block at most 15 consecutive candidate anchors
        // on a ray. Remember earlier probes for imported layouts with repeated positions.
        SearchOrigin origin = new SearchOrigin(x, y, s.w, s.h);
        Integer prev = searches.get(origin);
        int start = prev != null ? prev.intValue() : 1;
        int limit = spans.size() * 15 + 1;
        for (int d = start; d <= limit; d++) {
            if (tryPinNear(s, x, y, x + d, y)
                    || tryPinNear(s, x, y, x, y + d)
                    || tryPinNear(s, x, y, x - d, y)
                    || tryPinNear(s, x, y, x, y - d)) {
                searches.put(origin, Integer.valueOf(d));
                return;
            }
        }
        throw new IllegalStateException("No free space for " + s.tile.id);
    }

    private void packSpace(List<Span> items, int x, int y) {
        if (items.isEmpty()) return;
        int maxH = items.get(0).h;
        for (int i = 1; i < items.size(); i++) {
            int h = items.get(i).h;
            if (h > maxH) maxH = h;
        }
        int band = Math.max(rows, maxH);
        int top = Compat.clamp(y, -MAX_SPACE_CELL, MAX_SPACE_CELL + 1 - band);
        HashMap<Integer, Integer> cursor = new HashMap<Integer, Integer>();
        for (int i = 0; i < items.size(); i++) {
            Span s = items.get(i);
            Integer key = Integer.valueOf(s.w * 32 + s.h);
            Integer prev = cursor.get(key);
            int pos = prev != null ? prev.intValue() : 0;
            int last = MAX_SPACE_CELL + 1 - s.w;
            int left = Compat.clamp(x, -MAX_SPACE_CELL, last);
            while (true) {
                // Prefer rightward growth. At the positive limit, continue left of home.
                int offset = pos / band;
                int col = offset <= last - left ? left + offset : last - offset;
                int rowOff = pos % band;
                if (rowOff + s.h <= band && free(s, col, top + rowOff)) {
                    pin(s, col, top + rowOff);
                    break;
                }
                pos++;
            }
            cursor.put(key, Integer.valueOf(pos + 1));
        }
    }

    private static final class Slot {
        final Span span;
        final int x;
        final int y;

        Slot(Span span, int x, int y) {
            this.span = span;
            this.x = x;
            this.y = y;
        }
    }

    private static final class Packing {
        final ArrayList<Slot> slots;
        final int pages;
        final int holes;
        final int disorder;

        Packing(ArrayList<Slot> slots, int pages, int holes, int disorder) {
            this.slots = slots;
            this.pages = pages;
            this.holes = holes;
            this.disorder = disorder;
        }
    }

    /** First-fit packing of one candidate order; also scores enclosed holes and disorder. */
    private Packing evaluate(int[] order, List<Span> shaped, int blockWidth) {
        int n = order.length;
        ArrayList<Slot> slots = new ArrayList<Slot>(n);
        HashSet<Integer> used = new HashSet<Integer>();
        int lastBlock = 0;
        for (int oi = 0; oi < n; oi++) {
            Span s = shaped.get(order[oi]);
            Slot found = null;
            search:
            for (int block = 0; block <= lastBlock + 1; block++) {
                for (int y = 0; y <= rows - s.h; y++) {
                    for (int lx = 0; lx <= blockWidth - s.w; lx++) {
                        int x = block * blockWidth + lx;
                        boolean fits = true;
                        for (int i = x; i < x + s.w; i++) {
                            for (int j = y; j < y + s.h; j++) {
                                if (used.contains(Integer.valueOf(i * 32 + j))) {
                                    fits = false;
                                    break;
                                }
                            }
                            if (!fits) break;
                        }
                        if (fits) {
                            found = new Slot(s, x, y);
                            break search;
                        }
                    }
                }
            }
            if (found == null) return null;
            slots.add(found);
            for (int i = found.x; i < found.x + s.w; i++) {
                for (int j = found.y; j < found.y + s.h; j++) {
                    used.add(Integer.valueOf(i * 32 + j));
                }
            }
            int b = found.x / blockWidth;
            if (b > lastBlock) lastBlock = b;
        }
        // Enclosed empty cells: empty cells not reachable from a page edge. A trailing
        // unused area is not a hole; an island trapped between tiles is.
        int pw = blockWidth;
        int pageCells = pw * rows;
        boolean[][] pageUsed = new boolean[lastBlock + 1][pageCells];
        for (int si = 0; si < slots.size(); si++) {
            Slot slot = slots.get(si);
            Span s = slot.span;
            int b = slot.x / pw;
            int lx = slot.x - b * pw;
            boolean[] arr = pageUsed[b];
            for (int i = 0; i < s.w; i++) {
                for (int j = 0; j < s.h; j++) {
                    arr[(slot.y + j) * pw + lx + i] = true;
                }
            }
        }
        int holes = 0;
        boolean[] seen = new boolean[pageCells];
        int[] q = new int[pageCells];
        for (int pg = 0; pg <= lastBlock; pg++) {
            boolean[] arr = pageUsed[pg];
            Arrays.fill(seen, false);
            int head = 0;
            int tail = 0;
            for (int x = 0; x < pw; x++) {
                tail = pushEmpty(x, pageCells, arr, seen, q, tail);
                tail = pushEmpty((rows - 1) * pw + x, pageCells, arr, seen, q, tail);
            }
            for (int y = 0; y < rows; y++) {
                tail = pushEmpty(y * pw, pageCells, arr, seen, q, tail);
                tail = pushEmpty(y * pw + pw - 1, pageCells, arr, seen, q, tail);
            }
            while (head < tail) {
                int p = q[head++];
                int x = p % pw;
                int y = p / pw;
                if (x > 0) tail = pushEmpty(p - 1, pageCells, arr, seen, q, tail);
                if (x < pw - 1) tail = pushEmpty(p + 1, pageCells, arr, seen, q, tail);
                if (y > 0) tail = pushEmpty(p - pw, pageCells, arr, seen, q, tail);
                if (y < rows - 1) tail = pushEmpty(p + pw, pageCells, arr, seen, q, tail);
            }
            for (int i = 0; i < pageCells; i++) {
                if (!arr[i] && !seen[i]) holes++;
            }
        }
        int inv = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (order[i] > order[j]) inv++;
            }
        }
        return new Packing(slots, lastBlock + 1, holes, inv);
    }

    private static int pushEmpty(int idx, int limit, boolean[] arr, boolean[] seen, int[] q, int tail) {
        if (idx >= 0 && idx < limit && !arr[idx] && !seen[idx]) {
            seen[idx] = true;
            q[tail++] = idx;
        }
        return tail;
    }

    private static boolean betterPack(Packing a, Packing b) {
        if (a == null) return false;
        if (a.pages != b.pages) return a.pages < b.pages;
        if (a.holes != b.holes) return a.holes < b.holes;
        return a.disorder < b.disorder;
    }

    private static int[] sortedIndices(int n, Comparator<Integer> cmp) {
        Integer[] boxed = new Integer[n];
        for (int i = 0; i < n; i++) boxed[i] = Integer.valueOf(i);
        Arrays.sort(boxed, cmp);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = boxed[i].intValue();
        return out;
    }

    private static int[] copyInts(int[] src) {
        int[] out = new int[src.length];
        System.arraycopy(src, 0, out, 0, src.length);
        return out;
    }

    /**
     * Packs tiles for an explicit remove + auto-compact. Tries the original reading
     * order first, then a few size-aware orders and (for normal widget counts) local
     * swaps. It keeps the packing with the fewest pages and enclosed holes, using the
     * original order as the tie-breaker. This fills holes that a strict original-order
     * pass leaves when mixed tile shapes interlock; ordinary reflow/drag never calls it.
     */
    public void compact(List<Tile> tiles) {
        cells.clear();
        blocks.clear();
        spans.clear();
        if (tiles.isEmpty()) return;
        final ArrayList<Span> shaped = new ArrayList<Span>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) {
            shaped.add(shape(tiles.get(i)));
        }
        if (infinite) {
            boolean hasFixed = false;
            int minX = 0;
            int minY = 0;
            for (int i = 0; i < shaped.size(); i++) {
                Span s = shaped.get(i);
                if (located(s)) {
                    if (!hasFixed) {
                        minX = s.x;
                        minY = s.y;
                        hasFixed = true;
                    } else {
                        if (s.x < minX) minX = s.x;
                        if (s.y < minY) minY = s.y;
                    }
                }
            }
            packSpace(shaped, minX, minY);
            return;
        }
        int n = shaped.size();
        int maxW = shaped.get(0).w;
        for (int i = 1; i < n; i++) {
            int w = shaped.get(i).w;
            if (w > maxW) maxW = w;
        }
        int blockWidth = Math.max(cols, maxW);
        int[] base = new int[n];
        for (int i = 0; i < n; i++) base[i] = i;
        Packing bestPack = evaluate(base, shaped, blockWidth);
        if (bestPack == null) return;
        int[] bestOrder = base;

        Comparator<Integer> byArea = new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                Span sa = shaped.get(a.intValue());
                Span sb = shaped.get(b.intValue());
                int d = (sb.w * sb.h) - (sa.w * sa.h);
                return d != 0 ? d : a.intValue() - b.intValue();
            }
        };
        Comparator<Integer> byHeight = new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                Span sa = shaped.get(a.intValue());
                Span sb = shaped.get(b.intValue());
                int d = sb.h - sa.h;
                if (d != 0) return d;
                d = sb.w - sa.w;
                return d != 0 ? d : a.intValue() - b.intValue();
            }
        };
        Comparator<Integer> byWidth = new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                Span sa = shaped.get(a.intValue());
                Span sb = shaped.get(b.intValue());
                int d = sb.w - sa.w;
                if (d != 0) return d;
                d = sb.h - sa.h;
                return d != 0 ? d : a.intValue() - b.intValue();
            }
        };
        Comparator<Integer> bySide = new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                Span sa = shaped.get(a.intValue());
                Span sb = shaped.get(b.intValue());
                int d = Math.max(sb.w, sb.h) - Math.max(sa.w, sa.h);
                if (d != 0) return d;
                d = (sb.w * sb.h) - (sa.w * sa.h);
                return d != 0 ? d : a.intValue() - b.intValue();
            }
        };

        int[][] candidates = new int[][] {
                sortedIndices(n, byArea),
                sortedIndices(n, byHeight),
                sortedIndices(n, byWidth),
                sortedIndices(n, bySide)
        };
        for (int c = 0; c < candidates.length; c++) {
            int[] o = candidates[c];
            Packing p = evaluate(o, shaped, blockWidth);
            if (p != null && betterPack(p, bestPack)) {
                bestPack = p;
                bestOrder = o;
            }
        }
        if (n <= 10) {
            int[] cur = copyInts(bestOrder);
            Packing curPack = evaluate(cur, shaped, blockWidth);
            if (curPack == null) curPack = bestPack;
            int rounds = 0;
            while (rounds++ < 4) {
                boolean improved = false;
                for (int i = 0; i < n; i++) {
                    for (int j = i + 1; j < n; j++) {
                        int[] trial = copyInts(cur);
                        int t = trial[i];
                        trial[i] = trial[j];
                        trial[j] = t;
                        Packing p = evaluate(trial, shaped, blockWidth);
                        if (p != null && betterPack(p, curPack)) {
                            cur = trial;
                            curPack = p;
                            improved = true;
                        }
                    }
                }
                if (!improved) break;
            }
            if (betterPack(curPack, bestPack)) {
                bestPack = curPack;
                bestOrder = cur;
            }
        }
        for (int i = 0; i < bestPack.slots.size(); i++) {
            Slot slot = bestPack.slots.get(i);
            pin(slot.span, slot.x, slot.y);
        }
    }

    public void commit() {
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (infinite) {
                s.tile.spaceX = Integer.valueOf(s.x);
                s.tile.spaceY = Integer.valueOf(s.y);
            } else {
                s.tile.col = s.x;
                s.tile.row = s.y;
            }
        }
    }
}
