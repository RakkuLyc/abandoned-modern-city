package com.abandonedmoderncity.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * One city: the blocks of its {@link #shape} on a grid of straight streets, all at a single walking height
 * {@link #level}.
 *
 * <h2>Streets</h2>
 * Every block side is a street segment, but the street between two blocks fused into one ({@link CityShape#xCut},
 * {@link CityShape#zCut}): its strip is ground of the fused block. A street node has degree 2 (a convex corner, or
 * a crossing whose two cut segments leave a straight street), 3 (a T) or 4: there are no dead ends, and the outer
 * streets (never cut) form a closed ring. Every segment is a street of the same width.
 *
 * <h2>Stages</h2>
 * {@link #create} only samples a handful of terrain points (does the cell have a city, where, at what height); the
 * block layout is computed lazily the first time the geometry is needed.
 * <p>
 * North-south street line {@code i} is {@code x = U(i)}, east-west line {@code j} is {@code z = V(j)}; block (i, j) spans
 * {@code [U(i), U(i+1)] x [V(j), V(j+1)]}. The lines are a street width plus the free ground of the column (row) between
 * them apart ({@link CityShape#colRun}, {@link CityShape#rowRun}), and the box of the lines is centered on the city
 * center.
 */
public final class City {
    /** Whether the long side of the blocks runs east-west (along x). */
    public final boolean longX;
    /** Search radius for street primitives around a column: a street plus its slopes, with some slack. */
    static final double SEARCH = (Params.STREET_HW + Params.CITY_SKIRT) * 1.05 + 2;
    private static final long SALT = 0x43495459L;

    public final int ci;
    public final int cj;
    public final long id;
    public final long seed;
    public final int cx;
    public final int cz;
    /** Farthest distance, along x or z, from the city center to the outer edge of its border streets (rounded up). */
    public final int radius;
    /** Walking height of every street and lot of the city. */
    public final int level;
    /** Farthest distance from the city center at which it changes anything ({@link #influence(double, double)}). */
    public final double influence;
    /** The blocks of the city, the free ground of each column and row, the cut streets. */
    public final CityShape shape;
    /** u of the north-south lines {@code shape.iMin()} to {@code shape.iMax() + 1}, v of the east-west lines. */
    private final double[] uLine;
    private final double[] vLine;
    private volatile Layout layout;
    /** The structures, parks and nature of the blocks, and the draws behind them ({@link CityRings}). */
    public final CityRings rings;

    /** A city of cell (ci, cj) with this shape, centered at (cx, cz) (the tests build shapes the draw rarely gives). */
    City(int ci, int cj, long seed, int cx, int cz, boolean longX, CityShape shape, int level) {
        this.ci = ci;
        this.cj = cj;
        this.id = Cache.key(ci, cj);
        this.seed = seed;
        this.longX = longX;
        this.shape = shape;
        this.cx = cx;
        this.cz = cz;
        this.level = level;
        this.uLine = lines(cx, shape, true);
        this.vLine = lines(cz, shape, false);
        double[] half = halfExtents(shape);
        this.radius = radius(half);
        this.influence = influence(half[0], half[1]);
        this.rings = new CityRings(this);
    }

    /**
     * The positions of the street lines along x ({@code alongX}) or z: on block centers (+ 0.5), so a 33-wide street
     * covers exactly 33 columns, a step of a street and the free ground of a column (row) apart, the first one half the
     * span (rounded down) before the center.
     */
    private static double[] lines(int center, CityShape s, boolean alongX) {
        int lo = alongX ? s.iMin() : s.jMin();
        int hi = alongX ? s.iMax() : s.jMax();
        int[] at = new int[hi - lo + 2];
        for (int k = 1; k < at.length; k++) {
            at[k] = at[k - 1] + (alongX ? s.colRun(lo + k - 1) : s.rowRun(lo + k - 1)) + CityShape.STREET;
        }
        int first = center - at[at.length - 1] / 2;
        double[] line = new double[at.length];
        for (int k = 0; k < at.length; k++) {
            line[k] = first + at[k] + 0.5;
        }
        return line;
    }

    /**
     * Farthest distance from the city center to the outer edge of its border streets, along x and along z (the same for
     * every center: the lines are placed from it).
     */
    static double[] halfExtents(CityShape s) {
        double[] u = lines(0, s, true);
        double[] v = lines(0, s, false);
        double hw = Params.STREET_HW;
        return new double[]{Math.max(hw - u[0], u[u.length - 1] + hw), Math.max(hw - v[0], v[v.length - 1] + hw)};
    }

    private static int radius(double[] half) {
        return (int) Math.ceil(Math.max(half[0], half[1]));
    }

    /**
     * Farthest distance from a city center at which the city changes anything (lots, streets, slopes), for a city that
     * reaches {@code halfX} and {@code halfZ} from its center to the outer edge of its border streets: the corner of its
     * box (half diagonal: 286 for 230 x 170), then a slack and the slopes (~332). It reads only constants of
     * {@link Params}, so it never starts the loading of that class, whose {@link Params#MIN_CELL_SIZE} needs
     * {@link #LARGEST_INFLUENCE}: the value is the same whichever class is loaded first.
     */
    public static double influence(double halfX, double halfZ) {
        return Math.hypot(Math.max(halfX, halfZ), Math.min(halfX, halfZ)) + Params.INFLUENCE_SLACK + Params.CITY_SKIRT
                + 4;
    }

    // ------------------------------------------------------------------ stage 1

    /**
     * Entrances (highways) of a city: at most one per side, among the crossings of the outline that can leave that way
     * with the way out clear of the city ({@link Layout}). A fully random choice of 4 of the 8 crossings of a 2 x 2
     * city left many cities without an entrance toward their neighbour (23% of the highways lost).
     */
    public static final int EXITS = 4;

    /** The shape of the city of this seed ({@link CityShape#draw}); {@code longX}: the long side of its blocks along x. */
    static CityShape shapeOf(long seed, boolean longX) {
        return CityShape.draw(seed, longX);
    }

    /**
     * The largest area of influence of any city ({@link Params#influence()}): that of the widest box any drawn shape
     * can have, c columns and r rows with c + r at most {@link CityShape#MAX_BLOCKS} + 1 (blocks joined by their sides),
     * each side the widest within {@link CityShape#MAX_EXTENT} ({@link CityShape#widestRuns}).
     */
    static final double LARGEST_INFLUENCE = largestInfluence();

    private static double largestInfluence() {
        double best = 0;
        for (boolean longX : new boolean[]{true, false}) {
            int colFull = longX ? Params.BLOCK_LONG_RUN : Params.BLOCK_SHORT_RUN;
            int rowFull = longX ? Params.BLOCK_SHORT_RUN : Params.BLOCK_LONG_RUN;
            for (int c = 1; c <= CityShape.MAX_BLOCKS; c++) {
                for (int r = 1; c + r <= CityShape.MAX_BLOCKS + 1; r++) {
                    int[] cols = CityShape.widestRuns(c, colFull);
                    int[] rows = CityShape.widestRuns(r, rowFull);
                    if (cols != null && rows != null) {
                        best = Math.max(best, influenceOf(CityShape.box(cols, rows)));
                    }
                }
            }
        }
        return best;
    }

    private static double influenceOf(CityShape s) {
        double[] half = halfExtents(s);
        return influence(half[0], half[1]);
    }

    /** The city of a world cell, or null. Pure function of (seed, cell). */
    public static City create(long worldSeed, Params p, Terrain t, int ci, int cj) {
        return site(worldSeed, p, t, ci, cj) instanceof City c ? c : null;
    }

    /** "city", or why the cell has none (for diagnostics). */
    public static String diagnose(long worldSeed, Params p, Terrain t, int ci, int cj) {
        Object r = site(worldSeed, p, t, ci, cj);
        return r instanceof City ? "city" : (String) r;
    }

    /**
     * Rolls whether the cell has a city, which then stands in the middle of the cell if that place is dry enough and not
     * too high (the cities form a regular grid, so the highways between neighbours are ~270 to ~400 blocks long).
     */
    private static Object site(long worldSeed, Params p, Terrain t, int ci, int cj) {
        long h = Hash.of(worldSeed, SALT, ci, cj);
        if (Hash.unit(h) >= p.cityChance()) {
            return "no city rolled";
        }
        // the city stands in the middle of its cell (highways of a regular length between neighbours); a cell whose
        // middle is mostly water or too high has no city
        int cx = ci * p.cellSize() + p.cellSize() / 2;
        int cz = cj * p.cellSize() + p.cellSize() / 2;
        boolean longX = Hash.unit(Hash.next(h, 21)) < 0.5;
        CityShape shape = shapeOf(h, longX);
        Object r = trySite(p, t, cx, cz, shape);
        if (r instanceof String s) {
            return s;
        }
        // straight streets, right angles
        return new City(ci, cj, h, cx, cz, longX, shape, (Integer) r);
    }

    /**
     * The level of a city of this shape centered at (cx, cz), or why it cannot stand there: the terrain is sampled at the
     * middle of each block; more than half of them in water and the city does not stand there, else it takes the median
     * height of the dry ones.
     */
    private static Object trySite(Params p, Terrain t, int cx, int cz, CityShape shape) {
        int sea = t.seaLevel();
        double[] u = lines(cx, shape, true);
        double[] v = lines(cz, shape, false);
        int[] g = new int[shape.count()];
        int n = 0;
        int wet = 0;
        for (int j = shape.jMin(); j <= shape.jMax(); j++) {
            for (int i = shape.iMin(); i <= shape.iMax(); i++) {
                if (!shape.contains(i, j)) {
                    continue;
                }
                int c = i - shape.iMin();
                int r = j - shape.jMin();
                int x = (int) Math.floor((u[c] + u[c + 1]) / 2);
                int z = (int) Math.floor((v[r] + v[r + 1]) / 2);
                if (t.water(x, z)) {
                    wet++;
                } else {
                    g[n++] = t.ground(x, z);
                }
            }
        }
        // lakes and rivers are filled, but a city does not stand in the sea
        if (2 * wet > shape.count() || n == 0) {
            return "mostly water";
        }
        int[] land = Arrays.copyOf(g, n);
        Arrays.sort(land);
        int level = Math.max(land[n / 2], sea + 2);
        if (level > p.maxCityLevel()) {
            return "too high";
        }
        // hills and mountains are cut down to the level, valleys filled up
        return level;
    }

    /** x of north-south line {@code i}, which must be one of the lines of the city ({@code iMin} to {@code iMax + 1}). */
    public double U(int i) {
        return uLine[i - shape.iMin()];
    }

    /** z of east-west line {@code j}, which must be one of the lines of the city ({@code jMin} to {@code jMax + 1}). */
    public double V(int j) {
        return vLine[j - shape.jMin()];
    }

    /**
     * The block column (row) of position {@code u} on the lines {@code line} starting at index {@code lo}: the last line
     * at or before it, one before the first line or the last line itself outside them.
     */
    private static int cell(double[] line, int lo, double u) {
        int k = 0;
        while (k < line.length && line[k] <= u) {
            k++;
        }
        return lo + k - 1;
    }

    /** The first index of the lines within {@link #SEARCH} of {@code u} (past the last one when none is). */
    private static int searchLo(double[] line, int lo, double u) {
        int k = 0;
        while (k < line.length && line[k] < u - SEARCH) {
            k++;
        }
        return lo + k;
    }

    /** The last index of the lines within {@link #SEARCH} of {@code u} (before the first one when none is). */
    private static int searchHi(double[] line, int lo, double u) {
        int k = line.length - 1;
        while (k >= 0 && line[k] > u + SEARCH) {
            k--;
        }
        return lo + k;
    }

    // ------------------------------------------------------------------ stage 2: block layout

    static final class Layout {
        final int n;
        final int w;
        final int blocks;
        /** Convex corner quadrant per node (0 = none), nodes i, j in [-n, n + 1]. */
        final byte[] corner;
        final int nw;
        final List<Exit> exits;
        final AtomicReferenceArray<List<Lot>> lots;

        final CityShape shape;

        /**
         * The highway exits: the possible ones are the corners of the outline (a highway continues either of its two
         * border streets) and its T crossings; one whose way out, from the end of the junction for {@link Params#FLAT_END}
         * blocks, would come within {@link Params#HIGHWAY_HW} + {@link Params#OWN_CITY_CLEARANCE} of a block of the city is
         * left out. Each side keeps one (never the same crossing twice), among the outermost of that side, rolled.
         */
        Layout(CityShape shape, long seed, double[] uLine, double[] vLine) {
            this.shape = shape;
            this.n = Math.max(Math.max(-shape.iMin(), shape.iMax()), Math.max(-shape.jMin(), shape.jMax()));
            this.w = 2 * n + 1;
            this.blocks = shape.count();
            this.nw = 2 * n + 2;
            this.corner = new byte[nw * nw];
            this.lots = new AtomicReferenceArray<>(w * w);
            List<Exit> ex = new ArrayList<>();
            for (int j = -n; j <= n + 1; j++) {
                for (int i = -n; i <= n + 1; i++) {
                    boolean nwB = isCity(i - 1, j - 1);
                    boolean neB = isCity(i, j - 1);
                    boolean swB = isCity(i - 1, j);
                    boolean seB = isCity(i, j);
                    int c = (nwB ? 1 : 0) + (neB ? 1 : 0) + (swB ? 1 : 0) + (seB ? 1 : 0);
                    if (c == 1) {
                        corner[(i + n) + (j + n) * nw] = (byte) (seB ? 1 : swB ? 2 : neB ? 3 : 4);
                        // a corner of the city: a highway may continue either of its two border streets outwards
                        ex.add(new Exit(i, j, seB || neB ? Exit.WEST : Exit.EAST));
                        ex.add(new Exit(i, j, seB || swB ? Exit.NORTH : Exit.SOUTH));
                    } else if (c == 2) {
                        // two edge-adjacent city blocks: a T junction on the outline, a possible highway exit
                        if (neB && seB) {
                            ex.add(new Exit(i, j, Exit.WEST));
                        } else if (nwB && swB) {
                            ex.add(new Exit(i, j, Exit.EAST));
                        } else if (swB && seB) {
                            ex.add(new Exit(i, j, Exit.NORTH));
                        } else if (nwB && neB) {
                            ex.add(new Exit(i, j, Exit.SOUTH));
                        }
                    }
                }
            }
            List<Exit> clear = new ArrayList<>();
            for (Exit e : ex) {
                if (wayOutClear(e, shape, uLine, vLine)) {
                    clear.add(e);
                }
            }
            // one per side among the outermost (never the same crossing twice); WorldPlan picks the entrances among those
            List<Exit> picked = new ArrayList<>();
            List<Integer> dirs = new ArrayList<>(List.of(Exit.WEST, Exit.EAST, Exit.NORTH, Exit.SOUTH));
            dirs.sort(Comparator.comparingLong(d -> Hash.of(seed, 0x45584FL, d)));
            for (int dir : dirs) {
                List<Exit> c = new ArrayList<>();
                int outermost = Integer.MIN_VALUE;
                for (Exit e : clear) {
                    boolean used = false;
                    for (Exit q : picked) {
                        used |= q.i() == e.i() && q.j() == e.j();
                    }
                    if (e.dir() != dir || used) {
                        continue;
                    }
                    int out = switch (dir) {
                        case Exit.EAST -> e.i();
                        case Exit.WEST -> -e.i();
                        case Exit.SOUTH -> e.j();
                        default -> -e.j();
                    };
                    if (out > outermost) {
                        outermost = out;
                        c.clear();
                    }
                    if (out == outermost) {
                        c.add(e);
                    }
                }
                if (!c.isEmpty()) {
                    c.sort(Comparator.comparingLong(e -> Hash.of(seed, 0x455854L, Cache.key(e.i(), e.j()))));
                    picked.add(c.get(0));
                }
            }
            ex = picked;
            this.exits = List.copyOf(ex);
        }

        /**
         * Whether a highway leaving through {@code e} keeps its distance from the blocks of the city (each with its
         * streets) on its first {@link Params#FLAT_END} blocks past the junction, where it still runs straight out.
         */
        private static boolean wayOutClear(Exit e, CityShape shape, double[] uLine, double[] vLine) {
            double x0 = uLine[e.i() - shape.iMin()];
            double z0 = vLine[e.j() - shape.jMin()];
            double dx = e.dir() == Exit.EAST ? 1 : e.dir() == Exit.WEST ? -1 : 0;
            double dz = e.dir() == Exit.SOUTH ? 1 : e.dir() == Exit.NORTH ? -1 : 0;
            double hw = Params.STREET_HW;
            double need = Params.HIGHWAY_HW + Params.OWN_CITY_CLEARANCE;
            for (int k = Params.JUNCTION + 1; k <= Params.JUNCTION + Params.FLAT_END; k++) {
                double x = x0 + dx * k;
                double z = z0 + dz * k;
                for (int j = shape.jMin(); j <= shape.jMax(); j++) {
                    for (int i = shape.iMin(); i <= shape.iMax(); i++) {
                        if (!shape.contains(i, j)) {
                            continue;
                        }
                        int c = i - shape.iMin();
                        int r = j - shape.jMin();
                        double ox = Math.max(Math.max(uLine[c] - hw - x, x - uLine[c + 1] - hw), 0);
                        double oz = Math.max(Math.max(vLine[r] - hw - z, z - vLine[r + 1] - hw), 0);
                        if (Math.hypot(ox, oz) < need) {
                            return false;
                        }
                    }
                }
            }
            return true;
        }

        /** Whether block (i, j) belongs to the city. */
        boolean isCity(int i, int j) {
            return shape.contains(i, j);
        }

        int corner(int i, int j) {
            if (i < -n || i > n + 1 || j < -n || j > n + 1) {
                return 0;
            }
            return corner[(i + n) + (j + n) * nw];
        }

        /** North-south line i, block row j: beside a block of the city and not cut. */
        boolean xDrawn(int i, int j) {
            return (isCity(i - 1, j) || isCity(i, j)) && !shape.xCut(i, j);
        }

        /** East-west line j, block column i: beside a block of the city and not cut. */
        boolean zDrawn(int i, int j) {
            return (isCity(i, j - 1) || isCity(i, j)) && !shape.zCut(i, j);
        }
    }

    /**
     * A possible highway exit, leaving the city in direction {@code dir} from the border node (i, j): the middle T
     * crossing of a side, where an inner street meets the outer street, or a corner of the city (the highway continues
     * the outer street that runs in direction {@code dir}; a corner has one exit per direction, a single highway uses
     * it).
     */
    public record Exit(int i, int j, int dir) {
        public static final int EAST = 0;
        public static final int WEST = 1;
        public static final int SOUTH = 2;
        public static final int NORTH = 3;
    }

    Layout layout() {
        Layout l = layout;
        if (l == null) {
            l = computeLayout();
            layout = l;
        }
        return l;
    }

    /** The streets, crossings and highway exits of the blocks of the shape. */
    private Layout computeLayout() {
        return new Layout(shape, seed, uLine, vLine);
    }

    public int blockCount() {
        return layout().blocks;
    }

    /** Half the side of the square of block indices around (0, 0) that holds every block of the city. */
    public int gridHalf() {
        return layout().n;
    }

    public boolean isCityBlock(int i, int j) {
        return layout().isCity(i, j);
    }

    public boolean xSegment(int i, int j) {
        return layout().xDrawn(i, j);
    }

    public boolean zSegment(int i, int j) {
        return layout().zDrawn(i, j);
    }

    public int cornerAt(int i, int j) {
        return layout().corner(i, j);
    }

    public List<Exit> exits() {
        return layout().exits;
    }

    /** World position of a grid node. */
    public double[] nodeWorld(int i, int j) {
        return new double[]{U(i), V(j)};
    }

    /** World position where a highway leaving through this exit starts (on the outer street's centerline). */
    public double[] exitWorld(Exit e) {
        return nodeWorld(e.i(), e.j());
    }

    /** Unit world direction of a highway leaving through this exit (perpendicular to the outer street). */
    public double[] exitDirection(Exit e) {
        return switch (e.dir()) {
            case Exit.EAST -> new double[]{1, 0};
            case Exit.WEST -> new double[]{-1, 0};
            case Exit.SOUTH -> new double[]{0, 1};
            default -> new double[]{0, -1};
        };
    }

    // ------------------------------------------------------------------ column query

    /** Result of {@link #query}. Reused between calls (not thread safe: one per thread / per chunk job). */
    public static final class Hit {
        /** Inside the band of at least one street. */
        public boolean road;
        /** Inside the lanes of at least one street. */
        public boolean lane;
        /** On a dash of the center marking (only outside intersections). */
        public boolean mark;
        /** On a white stripe of a crosswalk (only outside intersections). */
        public boolean crosswalk;
        /**
         * Street light at the column ({@link StreetLights}): its offset from the post ({@link StreetLights#NO_LAMP} for
         * none, -1 the sidewalk row behind the post, 0 the post, 1 to {@link StreetLights#LAMP_ARM} the lanes under the
         * arm), the variant of that light (0 to {@link StreetLights#LAMP_VARIANTS} - 1), the side its post is on from the row behind it (0 north, 1
         * east, 2 south, 3 west) and a seed for its blocks.
         */
        public int lamp;
        public int lampVariant;
        public int lampFace;
        public long lampSeed;
        /** Number of street bands covering the column (2+ = intersection). */
        public int count;
        /** Buildable ground of a city block (not street). */
        public boolean lot;
        /** Distance beyond the outer edge of the nearest street; negative inside a street, +inf when far. */
        public double edge;
        /** Grid block containing the column (outside the lines of the city: the block just beyond them). */
        public int bi;
        public int bj;

        void reset() {
            road = false;
            lane = false;
            mark = false;
            crosswalk = false;
            lamp = StreetLights.NO_LAMP;
            count = 0;
            lot = false;
            edge = Double.POSITIVE_INFINITY;
        }

        /** Whether the column belongs to the built city (a street or a lot). */
        public boolean inside() {
            return road || lot;
        }
    }

    /**
     * Classifies the column whose center is (x, z). Pure function of the position: every chunk, and the planner,
     * get exactly the same answer for a column.
     */
    public void query(double x, double z, Hit h) {
        Layout L = layout();
        h.reset();
        double u = x;
        double v = z;
        int bi = cell(uLine, shape.iMin(), u);
        int bj = cell(vLine, shape.jMin(), v);
        h.bi = bi;
        h.bj = bj;
        double hw = Params.STREET_HW;
        double lane = Params.STREET_LANE_HW;
        int iLo = searchLo(uLine, shape.iMin(), u);
        int iHi = searchHi(uLine, shape.iMin(), u);
        int jLo = searchLo(vLine, shape.jMin(), v);
        int jHi = searchHi(vLine, shape.jMin(), v);
        // crossings: a 33 x 33 square of lanes, smooth stone 3 x 3 in the corners, and sidewalk along the sides
        // that have no street (the border of the city)
        for (int j = jLo; j <= jHi; j++) {
            for (int i = iLo; i <= iHi; i++) {
                boolean north = L.xDrawn(i, j - 1);
                boolean south = L.xDrawn(i, j);
                boolean west = L.zDrawn(i - 1, j);
                boolean east = L.zDrawn(i, j);
                if ((north ? 1 : 0) + (south ? 1 : 0) + (west ? 1 : 0) + (east ? 1 : 0) < 2
                        || north && south && !west && !east || west && east && !north && !south) {
                    // no crossing, or one whose cut streets left a straight street: the segments draw it
                    continue;
                }
                double a = u - U(i);
                double b = v - V(j);
                double ex = Math.max(Math.abs(a) - hw, 0);
                double ez = Math.max(Math.abs(b) - hw, 0);
                double e = Math.sqrt(ex * ex + ez * ez);
                if (e > 0) {
                    h.edge = Math.min(h.edge, e);
                    continue;
                }
                boolean side = Math.abs(a) > lane && Math.abs(b) > lane
                        || b < -lane && !north || b > lane && !south || a < -lane && !west || a > lane && !east;
                h.road = true;
                h.count = 2;
                h.lane = !side;
                h.mark = false;
                h.edge = -1;
                return;
            }
        }
        boolean markCandidate = false;
        boolean crossCandidate = false;
        double markAlong = 0;
        int markRun = 0;
        // north-south streets (only the segment of block row bj can contain v); a street runs from crossing to
        // crossing, through the crossings its cut side streets left straight (rows a..b)
        for (int i = iLo; i <= iHi; i++) {
            if (L.xDrawn(i, bj) && v >= V(bj) && v <= V(bj + 1)) {
                int a = bj;
                while (straightX(L, i, a)) {
                    a--;
                }
                int b = bj;
                while (straightX(L, i, b + 1)) {
                    b++;
                }
                double along = v - V(a) - hw;
                int run = (int) Math.round(V(b + 1) - V(a)) - CityShape.STREET;
                if (consider(h, Math.abs(u - U(i)))) {
                    markCandidate = true;
                    markAlong = along;
                    markRun = run;
                }
                crossCandidate |= crosswalk(u - U(i), along, run);
                StreetLights.lampCandidate(h, seed, u - U(i), along, run, 0, i, a);
            }
        }
        // east-west streets (columns a..b)
        for (int j = jLo; j <= jHi; j++) {
            if (L.zDrawn(bi, j) && u >= U(bi) && u <= U(bi + 1)) {
                int a = bi;
                while (straightZ(L, a, j)) {
                    a--;
                }
                int b = bi;
                while (straightZ(L, b + 1, j)) {
                    b++;
                }
                double along = u - U(a) - hw;
                int run = (int) Math.round(U(b + 1) - U(a)) - CityShape.STREET;
                if (consider(h, Math.abs(v - V(j)))) {
                    markCandidate = true;
                    markAlong = along;
                    markRun = run;
                }
                crossCandidate |= crosswalk(v - V(j), along, run);
                StreetLights.lampCandidate(h, seed, v - V(j), along, run, 1, a, j);
            }
        }
        h.mark = h.count == 1 && markCandidate && dash((int) Math.floor(markAlong), markRun);
        if (h.count != 1) {
            h.lamp = StreetLights.NO_LAMP;
        }
        h.crosswalk = h.count == 1 && crossCandidate && !h.mark;
        if (!h.road && L.isCity(bi, bj)) {
            h.lot = true;
        }
    }

    /**
     * Whether node (i, j) joins segments (i, j - 1) and (i, j) of north-south line i as one straight street: the east-west
     * streets on both sides of it are cut (or not there), so it is no crossing.
     */
    static boolean straightX(Layout L, int i, int j) {
        return L.xDrawn(i, j - 1) && L.xDrawn(i, j) && !L.zDrawn(i - 1, j) && !L.zDrawn(i, j);
    }

    /** Whether node (i, j) joins segments (i - 1, j) and (i, j) of east-west line j as one straight street. */
    static boolean straightZ(Layout L, int i, int j) {
        return L.zDrawn(i - 1, j) && L.zDrawn(i, j) && !L.xDrawn(i, j - 1) && !L.xDrawn(i, j);
    }

    /**
     * Center marking along a street {@code run} long: as many dashes of 11 with gaps of 6 as fit, centered (68: 3 + 11
     * + 6 + 11 + 6 + 11 + 6 + 11 + 3), so the street looks the same from both crossings.
     */
    static boolean dash(int t, int run) {
        if (t < 0 || t >= run) {
            return false;
        }
        int n = (run + Params.DASH_GAP) / (Params.DASH + Params.DASH_GAP);
        int len = n * Params.DASH + (n - 1) * Params.DASH_GAP;
        int k = t - (run - len) / 2;
        return k >= 0 && k < len && k % (Params.DASH + Params.DASH_GAP) < Params.DASH;
    }

    /** The blocks of the street light at the column (x, z): index dy over the street surface, or null for none. */
    public int[] lampParts(double x, double z) {
        Hit h = new Hit();
        query(x, z, h);
        return StreetLights.lampParts(h);
    }

    /**
     * Margin around a city where the creatures of a village built over by it are removed (the villagers and iron
     * golems of the houses the city replaced would be left standing in its streets or buried in its fill).
     */
    public static final double VILLAGE_MARGIN = 32;

    /** Whether (x, z) is in the city (a street or a lot) or {@code margin} or less beyond its streets. */
    public boolean within(double x, double z, double margin, Hit h) {
        query(x, z, h);
        return h.road || h.lot || h.edge <= margin;
    }

    /**
     * Distance from (x, z) to the outer edge of the city's border streets, 0 inside: the city is its blocks, each with
     * the streets around it (its slopes reach {@link Params#CITY_SKIRT} beyond).
     */
    public double distanceOutside(double x, double z) {
        double hw = Params.STREET_HW;
        double best = Double.POSITIVE_INFINITY;
        for (int j = shape.jMin(); j <= shape.jMax(); j++) {
            for (int i = shape.iMin(); i <= shape.iMax(); i++) {
                if (!shape.contains(i, j)) {
                    continue;
                }
                double dx = Math.max(Math.max(U(i) - hw - x, x - U(i + 1) - hw), 0);
                double dz = Math.max(Math.max(V(j) - hw - z, z - V(j + 1) - hw), 0);
                best = Math.min(best, Math.hypot(dx, dz));
            }
        }
        return best;
    }

    /** Rows of a crosswalk along the street, and lane rows between it and the crossing. */
    public static final int CROSSWALK_DEPTH = 3;
    public static final int CROSSWALK_GAP = 2;

    /**
     * Whether a column at signed distance {@code across} from a street's centerline, {@code along} blocks into a
     * segment {@code run} long (from the edge of the crossing), is a white stripe of the zebra crossing that each end
     * of the segment has: {@link #CROSSWALK_DEPTH} rows starting {@link #CROSSWALK_GAP} rows from the crossing,
     * stripes of 1 block with gaps of 1 across the 27 lanes (both outer lanes white).
     */
    static boolean crosswalk(double across, double along, int run) {
        if (Math.abs(across) > Params.STREET_LANE_HW) {
            return false;
        }
        int t = (int) Math.floor(along);
        boolean row = t >= CROSSWALK_GAP && t < CROSSWALK_GAP + CROSSWALK_DEPTH
                || t >= run - CROSSWALK_GAP - CROSSWALK_DEPTH && t < run - CROSSWALK_GAP;
        return row && Math.floorMod((int) Math.round(across), 2) == 1;
    }

    /** Registers one street primitive at world distance d; returns true if the column is on its center marking. */
    private static boolean consider(Hit h, double d) {
        double hw = Params.STREET_HW;
        double lane = Params.STREET_LANE_HW;
        double e = d - hw;
        if (e < h.edge) {
            h.edge = e;
        }
        if (d <= hw) {
            h.count++;
            h.road = true;
            if (d <= lane) {
                h.lane = true;
            }
            return d <= Params.MARK_HW;
        }
        return false;
    }

    // ------------------------------------------------------------------ lots

    /**
     * Lots of a city block (cached): a block fused with another holds the lots of both in its anchor (the west or north
     * one, {@link CityShape#isAnchor}); the other block has none.
     */
    public List<Lot> lots(int bi, int bj) {
        Layout L = layout();
        if (!shape.isAnchor(bi, bj)) {
            return List.of();
        }
        int k = (bi + L.n) + (bj + L.n) * L.w;
        List<Lot> lots = L.lots.get(k);
        if (lots == null) {
            lots = rings.computeLots(bi, bj);
            L.lots.compareAndSet(k, null, lots);
            lots = L.lots.get(k);
        }
        return lots;
    }

    /** The lot containing column (x, z) of block (bi, bj) (or of the anchor it is fused with), or null. */
    public Lot lotAt(int bi, int bj, int x, int z) {
        int p = shape.partner(bi, bj);
        int ai = p == CityShape.WEST ? bi - 1 : bi;
        int aj = p == CityShape.NORTH ? bj - 1 : bj;
        for (Lot lot : lots(ai, aj)) {
            if (lot.contains(x, z)) {
                return lot;
            }
        }
        return null;
    }

    /** Free ground of the city: gray concrete powder. */
    public int yardCode() {
        return BlockCode.CITY_GROUND;
    }

    @Override
    public String toString() {
        return "City[" + ci + "," + cj + " @ " + cx + "," + cz + " r=" + radius + " level=" + level + "]";
    }
}
