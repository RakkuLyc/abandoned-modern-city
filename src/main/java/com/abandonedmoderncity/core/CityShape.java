package com.abandonedmoderncity.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The shape of a city: which blocks of its grid it has, the free ground of each block column (along x) and block row
 * (along z), and which inner streets are cut so that two neighbouring blocks become one.
 *
 * <h2>Grid</h2>
 * Block (i, j) lies in block column {@code i} and block row {@code j}; the streets run between them, straight and 33
 * wide. Every column has its own width of free ground ({@link #colRun}) and every row its own depth
 * ({@link #rowRun}), so the streets stay straight while the blocks differ in size. The indices are those of the draw
 * (the first block is (0, 0)) and may be negative; {@link #iMin()}..{@link #iMax()} and {@link #jMin()}..{@link #jMax()}
 * are the box of the blocks.
 *
 * <h2>Cut streets</h2>
 * Two blocks side by side may be fused: the street segment between them is cut and its strip belongs to the fused
 * block. Only segments between two blocks of the city are cut, never one on its outline, and a block is fused with at
 * most one other, so a fused block is always a rectangle of two blocks. The cut segments use the indices of
 * {@code City.Layout}: north-south line {@code i}, block row {@code j} is the segment between blocks (i - 1, j) and
 * (i, j) ({@link #xCut}); east-west line {@code j}, block column {@code i} the one between (i, j - 1) and (i, j)
 * ({@link #zCut}). The anchor of a fused pair is its west or north block ({@link #isAnchor}).
 *
 * <h2>The draw</h2>
 * {@link #draw} is a pure function of the city seed and its orientation: the number of blocks (4 to 12,
 * {@link #COUNT_WEIGHTS}), the size of each column and row ({@link #SIZE_LEVELS} of the full size), the blocks grown
 * one by one from (0, 0) inside {@link #MAX_EXTENT}, every closed hole filled, and 0 to n / 2 cuts.
 */
public final class CityShape {
    public static final int MIN_BLOCKS = 4;
    public static final int MAX_BLOCKS = 12;
    /** Weight (percent) of each number of blocks, from {@link #MIN_BLOCKS} to {@link #MAX_BLOCKS}. */
    static final int[] COUNT_WEIGHTS = {22, 19, 16, 13, 10, 8, 5, 4, 3};
    /** Free ground of a column or row, in percent of the full block side; each one is drawn evenly. */
    public static final int[] SIZE_LEVELS = {70, 85, 100};
    /** Longest side of a city, border streets included. */
    public static final int MAX_EXTENT = 1400;
    /** Width of a street. */
    public static final int STREET = (int) (2 * Params.STREET_HW);

    /** Direction of the block a block is fused with ({@link #partner}). */
    public static final int NONE = -1;
    public static final int EAST = 0;
    public static final int WEST = 1;
    public static final int SOUTH = 2;
    public static final int NORTH = 3;

    private static final long COUNT_SALT = 0x5348434EL;
    private static final long GROW_SALT = 0x53484752L;
    private static final long COL_SALT = 0x5348434FL;
    private static final long ROW_SALT = 0x53485257L;
    private static final long CUTS_SALT = 0x53484354L;
    private static final long PAIRS_SALT = 0x53485052L;

    private final int i0;
    private final int j0;
    private final int cols;
    private final int rows;
    private final boolean[] blocks;
    private final int[] colRun;
    private final int[] rowRun;
    /** Per block: {@link #EAST} or {@link #SOUTH} when it is the anchor of a fused pair, else {@link #NONE}. */
    private final byte[] fused;
    private final int count;
    private final int cuts;

    private CityShape(int i0, int j0, int cols, int rows, boolean[] blocks, int[] colRun, int[] rowRun, byte[] fused) {
        this.i0 = i0;
        this.j0 = j0;
        this.cols = cols;
        this.rows = rows;
        this.blocks = blocks;
        this.colRun = colRun;
        this.rowRun = rowRun;
        this.fused = fused;
        int n = 0;
        int c = 0;
        for (int k = 0; k < blocks.length; k++) {
            n += blocks[k] ? 1 : 0;
            c += fused[k] != NONE ? 1 : 0;
        }
        this.count = n;
        this.cuts = c;
    }

    /**
     * A shape given block by block. {@code blocks[c][r]} is block (i0 + c, j0 + r); {@code fused[c][r]} is
     * {@link #EAST} or {@link #SOUTH} for the anchor of a fused pair, {@link #NONE} otherwise. Every column and row of
     * the box must hold a block, every run must be positive, and a fused pair must be two blocks of the city with no
     * block in two pairs.
     */
    public static CityShape of(int i0, int j0, int[] colRun, int[] rowRun, boolean[][] blocks, int[][] fused) {
        int cols = colRun.length;
        int rows = rowRun.length;
        if (cols == 0 || rows == 0 || blocks.length != cols || fused.length != cols) {
            throw new IllegalArgumentException("the blocks do not match the runs");
        }
        boolean[] b = new boolean[cols * rows];
        byte[] f = new byte[cols * rows];
        for (int c = 0; c < cols; c++) {
            if (blocks[c].length != rows || fused[c].length != rows) {
                throw new IllegalArgumentException("the blocks do not match the runs");
            }
            for (int r = 0; r < rows; r++) {
                b[c + r * cols] = blocks[c][r];
                f[c + r * cols] = (byte) fused[c][r];
            }
        }
        CityShape s = new CityShape(i0, j0, cols, rows, b, colRun.clone(), rowRun.clone(), f);
        s.validate();
        return s;
    }

    private void validate() {
        for (int run : colRun) {
            if (run <= 0) {
                throw new IllegalArgumentException("column run " + run);
            }
        }
        for (int run : rowRun) {
            if (run <= 0) {
                throw new IllegalArgumentException("row run " + run);
            }
        }
        boolean[] colUsed = new boolean[cols];
        boolean[] rowUsed = new boolean[rows];
        boolean[] paired = new boolean[cols * rows];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int k = c + r * cols;
                colUsed[c] |= blocks[k];
                rowUsed[r] |= blocks[k];
                int f = fused[k];
                if (f == NONE) {
                    continue;
                }
                int c2 = f == EAST ? c + 1 : c;
                int r2 = f == SOUTH ? r + 1 : r;
                if (f != EAST && f != SOUTH || !blocks[k] || c2 >= cols || r2 >= rows || !blocks[c2 + r2 * cols]) {
                    throw new IllegalArgumentException("block " + (i0 + c) + "," + (j0 + r) + " fused with no block");
                }
                int k2 = c2 + r2 * cols;
                if (paired[k] || paired[k2]) {
                    throw new IllegalArgumentException("block in two fused pairs near " + (i0 + c) + "," + (j0 + r));
                }
                paired[k] = true;
                paired[k2] = true;
            }
        }
        for (boolean u : colUsed) {
            if (!u) {
                throw new IllegalArgumentException("a column of the box has no block");
            }
        }
        for (boolean u : rowUsed) {
            if (!u) {
                throw new IllegalArgumentException("a row of the box has no block");
            }
        }
    }

    // ------------------------------------------------------------------ the draw

    /** The shape of the city of this seed; {@code longX}: the long side of the blocks runs east-west. */
    public static CityShape draw(long seed, boolean longX) {
        int colFull = longX ? Params.BLOCK_LONG_RUN : Params.BLOCK_SHORT_RUN;
        int rowFull = longX ? Params.BLOCK_SHORT_RUN : Params.BLOCK_LONG_RUN;
        int n = count(seed);
        // the blocks grow on a square around (0, 0) with a free ring, which any connected shape of MAX_BLOCKS fits
        int half = MAX_BLOCKS;
        int side = 2 * half + 1;
        int[] colRunAt = new int[side];
        int[] rowRunAt = new int[side];
        for (int k = 0; k < side; k++) {
            colRunAt[k] = run(colFull, Hash.of(seed, COL_SALT, k - half));
            rowRunAt[k] = run(rowFull, Hash.of(seed, ROW_SALT, k - half));
        }
        boolean[] in = new boolean[side * side];
        in[half + half * side] = true;
        int filled = 1;
        int xMin = half;
        int xMax = half;
        int zMin = half;
        int zMax = half;
        List<Integer> candidates = new ArrayList<>();
        for (int step = 0; filled < n; step++) {
            // the free cells beside a block, north to south and west to east, whose shape (holes filled) still fits
            candidates.clear();
            for (int z = zMin - 1; z <= zMax + 1; z++) {
                for (int x = xMin - 1; x <= xMax + 1; x++) {
                    int k = x + z * side;
                    if (in[k] || !(in[k - 1] || in[k + 1] || in[k - side] || in[k + side])) {
                        continue;
                    }
                    int x0 = Math.min(xMin, x);
                    int x1 = Math.max(xMax, x);
                    int z0 = Math.min(zMin, z);
                    int z1 = Math.max(zMax, z);
                    if (extent(colRunAt, x0, x1) > MAX_EXTENT || extent(rowRunAt, z0, z1) > MAX_EXTENT) {
                        continue;
                    }
                    in[k] = true;
                    boolean[] grown = in.clone();
                    in[k] = false;
                    if (filled + 1 + fillHoles(grown, side, x0, x1, z0, z1) <= n) {
                        candidates.add(k);
                    }
                }
            }
            if (candidates.isEmpty()) {
                break;
            }
            int k = candidates.get(Hash.range(Hash.of(seed, GROW_SALT, step), 0, candidates.size() - 1));
            in[k] = true;
            xMin = Math.min(xMin, k % side);
            xMax = Math.max(xMax, k % side);
            zMin = Math.min(zMin, k / side);
            zMax = Math.max(zMax, k / side);
            filled += 1 + fillHoles(in, side, xMin, xMax, zMin, zMax);
        }
        int cols = xMax - xMin + 1;
        int rows = zMax - zMin + 1;
        boolean[] b = new boolean[cols * rows];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                b[c + r * cols] = in[xMin + c + (zMin + r) * side];
            }
        }
        byte[] f = new byte[cols * rows];
        Arrays.fill(f, (byte) NONE);
        cut(seed, b, cols, rows, f);
        return new CityShape(xMin - half, zMin - half, cols, rows, b, Arrays.copyOfRange(colRunAt, xMin, xMax + 1),
                Arrays.copyOfRange(rowRunAt, zMin, zMax + 1), f);
    }

    /** A full rectangle of blocks with these runs (blocks 0..cols - 1, 0..rows - 1), no street cut. */
    static CityShape box(int[] colRun, int[] rowRun) {
        boolean[][] all = new boolean[colRun.length][rowRun.length];
        int[][] none = new int[colRun.length][rowRun.length];
        for (int c = 0; c < colRun.length; c++) {
            Arrays.fill(all[c], true);
            Arrays.fill(none[c], NONE);
        }
        return of(0, 0, colRun, rowRun, all, none);
    }

    /**
     * The runs of {@code k} columns (or rows) of full side {@code full}, each at one of the {@link #SIZE_LEVELS}, whose
     * side (streets included) is the longest within {@link #MAX_EXTENT}; null when even the smallest do not fit.
     */
    static int[] widestRuns(int k, int full) {
        if (STREET + k * (full * SIZE_LEVELS[0] / 100 + STREET) > MAX_EXTENT) {
            return null;
        }
        int[] best = null;
        int bestSide = -1;
        int[] pick = new int[k];
        while (true) {
            int side = STREET;
            for (int p : pick) {
                side += full * SIZE_LEVELS[p] / 100 + STREET;
            }
            if (side <= MAX_EXTENT && side > bestSide) {
                bestSide = side;
                best = new int[k];
                for (int i = 0; i < k; i++) {
                    best[i] = full * SIZE_LEVELS[pick[i]] / 100;
                }
            }
            int a = 0;
            while (a < k && ++pick[a] == SIZE_LEVELS.length) {
                pick[a++] = 0;
            }
            if (a == k) {
                return best;
            }
        }
    }

    /** The number of blocks drawn for the seed (the shape has it unless its blocks stop fitting). */
    static int count(long seed) {
        int u = Hash.range(Hash.of(seed, COUNT_SALT, 0), 0, 99);
        for (int k = 0; k < COUNT_WEIGHTS.length; k++) {
            u -= COUNT_WEIGHTS[k];
            if (u < 0) {
                return MIN_BLOCKS + k;
            }
        }
        throw new IllegalStateException("the weights of the counts do not add up to 100");
    }

    /** The number of cuts drawn for a city of {@code blocks} blocks: 0 to blocks / 2 (the shape may allow fewer). */
    static int cutsDrawn(long seed, int blocks) {
        return Hash.range(Hash.of(seed, CUTS_SALT, 0), 0, blocks / 2);
    }

    private static int run(int full, long h) {
        return full * SIZE_LEVELS[Hash.range(h, 0, SIZE_LEVELS.length - 1)] / 100;
    }

    private static int cardinality(boolean[] in) {
        int n = 0;
        for (boolean b : in) {
            n += b ? 1 : 0;
        }
        return n;
    }

    /**
     * Fills every free cell closed in by blocks on its 4 sides, until none is left, inside the box x0..x1, z0..z1 of the
     * blocks (a hole is always inside it); returns how many cells it filled.
     */
    private static int fillHoles(boolean[] in, int side, int x0, int x1, int z0, int z1) {
        int added = 0;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int z = z0 + 1; z < z1; z++) {
                for (int x = x0 + 1; x < x1; x++) {
                    int k = x + z * side;
                    if (!in[k] && in[k - 1] && in[k + 1] && in[k - side] && in[k + side]) {
                        in[k] = true;
                        added++;
                        changed = true;
                    }
                }
            }
        }
        return added;
    }

    /** The side of the columns (or rows) lo..hi, border streets included. */
    private static int extent(int[] runAt, int lo, int hi) {
        int e = STREET;
        for (int a = lo; a <= hi; a++) {
            e += runAt[a] + STREET;
        }
        return e;
    }

    /**
     * Fuses pairs of blocks side by side: as many as drawn ({@link #cutsDrawn}), or as many as the shape allows when
     * that is fewer, the pairs drawn evenly among every set of that many pairs with no block in two.
     */
    private static void cut(long seed, boolean[] b, int cols, int rows, byte[] f) {
        // the segments between two blocks, north to south and west to east: {west or north block, direction}
        List<int[]> pairs = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int k = c + r * cols;
                if (!b[k]) {
                    continue;
                }
                if (c + 1 < cols && b[k + 1]) {
                    pairs.add(new int[]{k, EAST, k + 1});
                }
                if (r + 1 < rows && b[k + cols]) {
                    pairs.add(new int[]{k, SOUTH, k + cols});
                }
            }
        }
        List<long[]> sets = new ArrayList<>();
        matchings(pairs, 0, new boolean[b.length], 0L, 0, sets);
        int most = 0;
        for (long[] s : sets) {
            most = Math.max(most, (int) s[1]);
        }
        int want = Math.min(cutsDrawn(seed, cardinality(b)), most);
        if (want == 0) {
            return;
        }
        List<Long> exact = new ArrayList<>();
        for (long[] s : sets) {
            if (s[1] == want) {
                exact.add(s[0]);
            }
        }
        long chosen = exact.get(Hash.range(Hash.of(seed, PAIRS_SALT, 0), 0, exact.size() - 1));
        for (int p = 0; p < pairs.size(); p++) {
            if ((chosen >>> p & 1L) != 0) {
                f[pairs.get(p)[0]] = (byte) pairs.get(p)[1];
            }
        }
    }

    /** Every set of pairs with no block in two (each as {mask of the pairs, size}), in a fixed order. */
    private static void matchings(List<int[]> pairs, int from, boolean[] used, long mask, int size, List<long[]> out) {
        out.add(new long[]{mask, size});
        for (int p = from; p < pairs.size(); p++) {
            int a = pairs.get(p)[0];
            int c = pairs.get(p)[2];
            if (used[a] || used[c]) {
                continue;
            }
            used[a] = true;
            used[c] = true;
            matchings(pairs, p + 1, used, mask | 1L << p, size + 1, out);
            used[a] = false;
            used[c] = false;
        }
    }

    // ------------------------------------------------------------------ the shape

    /** Number of blocks (cells of the grid; a fused pair counts 2). */
    public int count() {
        return count;
    }

    /** Number of cut streets (fused pairs). */
    public int cuts() {
        return cuts;
    }

    public int iMin() {
        return i0;
    }

    public int iMax() {
        return i0 + cols - 1;
    }

    public int jMin() {
        return j0;
    }

    public int jMax() {
        return j0 + rows - 1;
    }

    /** Whether block (i, j) belongs to the city. */
    public boolean contains(int i, int j) {
        int c = i - i0;
        int r = j - j0;
        return c >= 0 && c < cols && r >= 0 && r < rows && blocks[c + r * cols];
    }

    /** Free ground (along x) of block column {@code i}, which must be in the box. */
    public int colRun(int i) {
        return colRun[i - i0];
    }

    /** Free ground (along z) of block row {@code j}, which must be in the box. */
    public int rowRun(int j) {
        return rowRun[j - j0];
    }

    /** Side of the city along x, border streets included. */
    public int width() {
        int e = STREET;
        for (int run : colRun) {
            e += run + STREET;
        }
        return e;
    }

    /** Side of the city along z, border streets included. */
    public int depth() {
        int e = STREET;
        for (int run : rowRun) {
            e += run + STREET;
        }
        return e;
    }

    /** Direction of the block that block (i, j) is fused with, {@link #NONE} when it is alone or not in the city. */
    public int partner(int i, int j) {
        if (!contains(i, j)) {
            return NONE;
        }
        int k = (i - i0) + (j - j0) * cols;
        if (fused[k] != NONE) {
            return fused[k];
        }
        if (contains(i - 1, j) && fused[k - 1] == EAST) {
            return WEST;
        }
        if (contains(i, j - 1) && fused[k - cols] == SOUTH) {
            return NORTH;
        }
        return NONE;
    }

    /** Whether block (i, j) is in the city and holds the ground of its fused pair (or stands alone). */
    public boolean isAnchor(int i, int j) {
        int p = partner(i, j);
        return contains(i, j) && p != WEST && p != NORTH;
    }

    /** Whether the segment of north-south line {@code i} in block row {@code j} is cut (blocks i - 1 and i fused). */
    public boolean xCut(int i, int j) {
        return partner(i, j) == WEST;
    }

    /** Whether the segment of east-west line {@code j} in block column {@code i} is cut (blocks j - 1 and j fused). */
    public boolean zCut(int i, int j) {
        return partner(i, j) == NORTH;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CityShape s && i0 == s.i0 && j0 == s.j0 && cols == s.cols && rows == s.rows
                && Arrays.equals(blocks, s.blocks) && Arrays.equals(colRun, s.colRun)
                && Arrays.equals(rowRun, s.rowRun) && Arrays.equals(fused, s.fused);
    }

    @Override
    public int hashCode() {
        return ((Arrays.hashCode(blocks) * 31 + Arrays.hashCode(colRun)) * 31 + Arrays.hashCode(rowRun)) * 31
                + Arrays.hashCode(fused) + i0 * 7 + j0;
    }

    @Override
    public String toString() {
        StringBuilder s = new StringBuilder("CityShape[" + count + " blocks, " + cuts + " cuts, " + width() + " x "
                + depth() + ", from " + i0 + "," + j0 + "]");
        for (int r = 0; r < rows; r++) {
            s.append("\n  ");
            for (int c = 0; c < cols; c++) {
                int k = c + r * cols;
                s.append(!blocks[k] ? '.' : fused[k] == EAST ? '>' : fused[k] == SOUTH ? 'v' : '#');
            }
        }
        return s.toString();
    }
}
