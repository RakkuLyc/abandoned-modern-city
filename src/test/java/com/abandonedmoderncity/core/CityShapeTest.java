package com.abandonedmoderncity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The shape of the cities ({@link CityShape}): 4 to 12 blocks, each number as likely, connected by their sides, no holes, at
 * most {@link CityShape#MAX_EXTENT} on a side, column and row sizes from the 3 levels, and the cut streets (pairs only,
 * never on the outline, every street node with 2 or more streets, the streets connected). Writes a sheet of shapes to
 * {@code build/test-renders/shapes/}.
 */
class CityShapeTest {
    /** Cities drawn per orientation. */
    static final int CITIES = 20_000;
    /** A block with less free ground than this is small (65% of 180 x 120). */
    static final int LARGE_AREA = Params.BLOCK_LONG_RUN * Params.BLOCK_SHORT_RUN * 65 / 100;

    private static long citySeed(int k) {
        return Hash.mix(0x5348415045L + k);
    }

    @Test
    void everyDrawnShapeKeepsTheRules() {
        double worst = worstHalfDiagonal();
        int[] counts = new int[CityShape.MAX_BLOCKS + 1];
        int cutsShort = 0;
        int noCut = 0;
        int diagonalOnly = 0;
        int noLarge = 0;
        int fewerAnchors = Integer.MAX_VALUE;
        int total = 0;
        for (boolean longX : new boolean[]{true, false}) {
            for (int k = 0; k < CITIES; k++) {
                long seed = citySeed(k);
                CityShape s = CityShape.draw(seed, longX);
                String where = "seed " + seed + " longX " + longX + "\n" + s;
                total++;
                int n = s.count();
                assertEquals(CityShape.count(seed), n, "blocks drawn: " + where);
                counts[n]++;
                checkBlocks(s, longX, where);
                assertTrue(Math.hypot(s.width(), s.depth()) / 2 <= worst + 1e-9, "half diagonal: " + where);
                double[] half = City.halfExtents(s);
                assertTrue(City.influence(half[0], half[1]) <= Params.influence(), "influence: " + where);
                int most = maxPairs(s);
                int drawn = CityShape.cutsDrawn(seed, n);
                assertTrue(drawn >= 0 && drawn <= n / 2, "cuts drawn: " + where);
                assertEquals(Math.min(drawn, most), s.cuts(), "cuts: " + where);
                cutsShort += s.cuts() < drawn ? 1 : 0;
                noCut += s.cuts() == 0 ? 1 : 0;
                checkCuts(s, where);
                int anchors = 0;
                boolean large = false;
                boolean diagonal = false;
                for (int j = s.jMin(); j <= s.jMax(); j++) {
                    for (int i = s.iMin(); i <= s.iMax(); i++) {
                        if (s.isAnchor(i, j)) {
                            anchors++;
                            large |= groundArea(s, i, j) >= LARGE_AREA;
                        }
                    }
                }
                for (int j = s.jMin(); j <= s.jMax() + 1; j++) {
                    for (int i = s.iMin(); i <= s.iMax() + 1; i++) {
                        boolean nw = s.contains(i - 1, j - 1);
                        boolean ne = s.contains(i, j - 1);
                        boolean sw = s.contains(i - 1, j);
                        boolean se = s.contains(i, j);
                        diagonal |= nw && se && !ne && !sw || ne && sw && !nw && !se;
                    }
                }
                assertEquals(n - s.cuts(), anchors, "anchors: " + where);
                fewerAnchors = Math.min(fewerAnchors, anchors);
                noLarge += large ? 0 : 1;
                diagonalOnly += diagonal ? 1 : 0;
                assertEquals(s, CityShape.draw(seed, longX), "the same seed, the same shape: " + where);
            }
        }
        assertTrue(fewerAnchors >= 2, "a city with fewer than 2 blocks after the cuts: " + fewerAnchors);
        // every number of blocks as likely (40,000 cities: one point of percent is ~7 standard deviations)
        StringBuilder hist = new StringBuilder();
        for (int n = CityShape.MIN_BLOCKS; n <= CityShape.MAX_BLOCKS; n++) {
            double share = 100.0 * counts[n] / total;
            double want = 100.0 / (CityShape.MAX_BLOCKS - CityShape.MIN_BLOCKS + 1);
            assertEquals(want, share, 1.0, n + " blocks: " + share + "% for " + want);
            hist.append(String.format(" %d:%.1f%%", n, share));
        }
        double mean = 0;
        for (int n = 0; n < counts.length; n++) {
            mean += (double) n * counts[n] / total;
        }
        System.out.printf("CityShape over %d cities: blocks%s, mean %.2f; no cut %.1f%%; cuts fewer than drawn %.1f%%; a node with 2 "
                        + "blocks touching only by the corner in %d cities; no large block "
                        + "(%d+ of free ground) %.2f%%; fewest blocks after the cuts %d; worst half diagonal %.1f%n",
                total, hist, mean, 100.0 * noCut / total, 100.0 * cutsShort / total, diagonalOnly,
                LARGE_AREA, 100.0 * noLarge / total, fewerAnchors, worst);
    }

    /** Blocks: connected by their sides, no hole, box within the limit, columns + rows at most blocks + 1, sizes. */
    private static void checkBlocks(CityShape s, boolean longX, String where) {
        int colFull = longX ? Params.BLOCK_LONG_RUN : Params.BLOCK_SHORT_RUN;
        int rowFull = longX ? Params.BLOCK_SHORT_RUN : Params.BLOCK_LONG_RUN;
        assertTrue(s.width() <= CityShape.MAX_EXTENT && s.depth() <= CityShape.MAX_EXTENT, "box: " + where);
        int cols = s.iMax() - s.iMin() + 1;
        int rows = s.jMax() - s.jMin() + 1;
        assertTrue(cols + rows <= s.count() + 1, "columns + rows: " + where);
        assertTrue(s.contains(0, 0), "the first block: " + where);
        for (int i = s.iMin(); i <= s.iMax(); i++) {
            assertTrue(level(s.colRun(i), colFull), "column size " + s.colRun(i) + ": " + where);
        }
        for (int j = s.jMin(); j <= s.jMax(); j++) {
            assertTrue(level(s.rowRun(j), rowFull), "row size " + s.rowRun(j) + ": " + where);
        }
        int width = CityShape.STREET;
        for (int i = s.iMin(); i <= s.iMax(); i++) {
            width += s.colRun(i) + CityShape.STREET;
        }
        assertEquals(width, s.width(), "width: " + where);
        // connected by the sides (a flood from (0, 0)), and no free cell closed in on its 4 sides
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> todo = new ArrayDeque<>();
        todo.add(new int[]{0, 0});
        seen.add(key(0, 0));
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!todo.isEmpty()) {
            int[] p = todo.poll();
            for (int[] e : d) {
                int i = p[0] + e[0];
                int j = p[1] + e[1];
                if (s.contains(i, j) && seen.add(key(i, j))) {
                    todo.add(new int[]{i, j});
                }
            }
        }
        assertEquals(s.count(), seen.size(), "connected: " + where);
        for (int j = s.jMin(); j <= s.jMax(); j++) {
            for (int i = s.iMin(); i <= s.iMax(); i++) {
                assertFalse(!s.contains(i, j) && s.contains(i - 1, j) && s.contains(i + 1, j) && s.contains(i, j - 1)
                        && s.contains(i, j + 1), "hole at " + i + "," + j + ": " + where);
            }
        }
    }

    private static boolean level(int run, int full) {
        for (int pct : CityShape.SIZE_LEVELS) {
            if (run * 100 == full * pct) {
                return true;
            }
        }
        return false;
    }

    /**
     * Cuts: only between two blocks of the city, each block in at most one pair, a fused block large; the streets
     * (segments of the outline and between blocks not fused) leave every node with 2 or more and stay connected.
     */
    private static void checkCuts(CityShape s, String where) {
        int cuts = 0;
        for (int j = s.jMin() - 1; j <= s.jMax() + 2; j++) {
            for (int i = s.iMin() - 1; i <= s.iMax() + 2; i++) {
                if (s.xCut(i, j)) {
                    cuts++;
                    assertTrue(s.contains(i - 1, j) && s.contains(i, j), "x cut on the outline: " + where);
                    assertEquals(CityShape.EAST, s.partner(i - 1, j), where);
                }
                if (s.zCut(i, j)) {
                    cuts++;
                    assertTrue(s.contains(i, j - 1) && s.contains(i, j), "z cut on the outline: " + where);
                    assertEquals(CityShape.SOUTH, s.partner(i, j - 1), where);
                }
                if (s.isAnchor(i, j) && s.partner(i, j) != CityShape.NONE) {
                    assertTrue(groundArea(s, i, j) >= LARGE_AREA, "a small fused block: " + where);
                }
            }
        }
        assertEquals(s.cuts(), cuts, "cut segments: " + where);
        // the street graph: node (i, j) is where line i meets line j
        Map<Long, List<Long>> adj = new HashMap<>();
        for (int j = s.jMin(); j <= s.jMax() + 1; j++) {
            for (int i = s.iMin(); i <= s.iMax() + 1; i++) {
                if ((s.contains(i - 1, j) || s.contains(i, j)) && !s.xCut(i, j)) {
                    link(adj, key(i, j), key(i, j + 1));
                }
                if ((s.contains(i, j - 1) || s.contains(i, j)) && !s.zCut(i, j)) {
                    link(adj, key(i, j), key(i + 1, j));
                }
            }
        }
        for (Map.Entry<Long, List<Long>> e : adj.entrySet()) {
            assertTrue(e.getValue().size() >= 2, "a dead end at node " + (e.getKey() >> 32) + "," + (int) (long) e.getKey()
                    + ": " + where);
        }
        Long start = adj.keySet().iterator().next();
        Set<Long> seen = new HashSet<>(List.of(start));
        ArrayDeque<Long> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            for (Long m : adj.get(todo.poll())) {
                if (seen.add(m)) {
                    todo.add(m);
                }
            }
        }
        assertEquals(adj.size(), seen.size(), "the streets are connected: " + where);
    }

    private static void link(Map<Long, List<Long>> adj, long a, long b) {
        adj.computeIfAbsent(a, x -> new ArrayList<>()).add(b);
        adj.computeIfAbsent(b, x -> new ArrayList<>()).add(a);
    }

    /** Free ground of the block (or fused pair) anchored at (i, j). */
    private static int groundArea(CityShape s, int i, int j) {
        int w = s.colRun(i);
        int d = s.rowRun(j);
        if (s.partner(i, j) == CityShape.EAST) {
            w += CityShape.STREET + s.colRun(i + 1);
        } else if (s.partner(i, j) == CityShape.SOUTH) {
            d += CityShape.STREET + s.rowRun(j + 1);
        }
        return w * d;
    }

    /** Most pairs of side by side blocks with no block in two (augmenting paths; the blocks are a bipartite graph). */
    private static int maxPairs(CityShape s) {
        List<long[]> black = new ArrayList<>();
        for (int j = s.jMin(); j <= s.jMax(); j++) {
            for (int i = s.iMin(); i <= s.iMax(); i++) {
                if (s.contains(i, j) && Math.floorMod(i + j, 2) == 0) {
                    black.add(new long[]{i, j});
                }
            }
        }
        Map<Long, long[]> owner = new HashMap<>();
        int pairs = 0;
        for (long[] b : black) {
            if (augment(s, b, owner, new HashSet<>())) {
                pairs++;
            }
        }
        return pairs;
    }

    private static boolean augment(CityShape s, long[] b, Map<Long, long[]> owner, Set<Long> visited) {
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] e : d) {
            int i = (int) b[0] + e[0];
            int j = (int) b[1] + e[1];
            if (!s.contains(i, j) || !visited.add(key(i, j))) {
                continue;
            }
            long[] o = owner.get(key(i, j));
            if (o == null || augment(s, o, owner, visited)) {
                owner.put(key(i, j), b);
                return true;
            }
        }
        return false;
    }

    /**
     * The largest half diagonal any shape can have: c columns and r rows with c + r at most MAX_BLOCKS + 1 (blocks
     * joined by their sides), each column and row at one of the size levels, both sides within the limit.
     */
    static double worstHalfDiagonal() {
        double worst = 0;
        for (boolean longX : new boolean[]{true, false}) {
            int colFull = longX ? Params.BLOCK_LONG_RUN : Params.BLOCK_SHORT_RUN;
            int rowFull = longX ? Params.BLOCK_SHORT_RUN : Params.BLOCK_LONG_RUN;
            for (int c = 1; c <= CityShape.MAX_BLOCKS; c++) {
                for (int r = 1; c + r <= CityShape.MAX_BLOCKS + 1; r++) {
                    int w = largestSide(c, colFull);
                    int d = largestSide(r, rowFull);
                    if (w > 0 && d > 0) {
                        worst = Math.max(worst, Math.hypot(w, d) / 2);
                    }
                }
            }
        }
        return worst;
    }

    /** The largest side of k columns (or rows) within the limit, 0 when even the smallest do not fit. */
    private static int largestSide(int k, int full) {
        int best = 0;
        int levels = CityShape.SIZE_LEVELS.length;
        int[] pick = new int[k];
        while (true) {
            int side = CityShape.STREET;
            for (int p : pick) {
                side += full * CityShape.SIZE_LEVELS[p] / 100 + CityShape.STREET;
            }
            if (side <= CityShape.MAX_EXTENT) {
                best = Math.max(best, side);
            }
            int a = 0;
            while (a < k && ++pick[a] == levels) {
                pick[a++] = 0;
            }
            if (a == k) {
                return best;
            }
        }
    }

    @Test
    void theWorstHalfDiagonalIsThatOfSixBySevenFullBlocks() {
        // 6 columns of 213 and 7 rows of 153: 1311 x 1104 (smaller blocks never give a longer diagonal)
        assertEquals(Math.hypot(6 * 213 + 33, 7 * 153 + 33) / 2, worstHalfDiagonal(), 1e-9);
    }

    @Test
    void aShapeGivenBlockByBlock() {
        // the 2 x 2 city of full blocks, blocks -1..0
        boolean[][] all = {{true, true}, {true, true}};
        int[][] none = {{CityShape.NONE, CityShape.NONE}, {CityShape.NONE, CityShape.NONE}};
        CityShape s = CityShape.of(-1, -1, new int[]{180, 180}, new int[]{120, 120}, all, none);
        assertEquals(4, s.count());
        assertEquals(0, s.cuts());
        assertEquals(459, s.width());
        assertEquals(339, s.depth());
        assertTrue(s.contains(-1, -1) && s.contains(0, 0) && !s.contains(1, 0) && !s.contains(-2, 0));
        // fused: (-1, -1) with (0, -1); the segment of line 0 in row -1 is cut
        int[][] fused = {{CityShape.EAST, CityShape.NONE}, {CityShape.NONE, CityShape.NONE}};
        CityShape f = CityShape.of(-1, -1, new int[]{180, 180}, new int[]{120, 120}, all, fused);
        assertEquals(1, f.cuts());
        assertTrue(f.xCut(0, -1) && !f.xCut(0, 0) && !f.zCut(0, 0));
        assertTrue(f.isAnchor(-1, -1) && !f.isAnchor(0, -1) && f.isAnchor(0, 0));
        assertEquals(CityShape.WEST, f.partner(0, -1));
        // refused: a pair with a block outside the city, a block in two pairs, an empty column
        int[][] out = {{CityShape.NONE, CityShape.NONE}, {CityShape.EAST, CityShape.NONE}};
        assertThrows(IllegalArgumentException.class,
                () -> CityShape.of(-1, -1, new int[]{180, 180}, new int[]{120, 120}, all, out));
        int[][] twice = {{CityShape.EAST, CityShape.NONE}, {CityShape.SOUTH, CityShape.NONE}};
        assertThrows(IllegalArgumentException.class,
                () -> CityShape.of(-1, -1, new int[]{180, 180}, new int[]{120, 120}, all, twice));
        boolean[][] gap = {{true, true}, {false, false}};
        assertThrows(IllegalArgumentException.class,
                () -> CityShape.of(-1, -1, new int[]{180, 180}, new int[]{120, 120}, gap, none));
    }

    /**
     * Two blocks touching only by a corner (rare in the draw, 0 in 40,000, but possible from 9 blocks: a ring around 2
     * free cells): the node between them is a crossing of 4 streets, every node has 2 or more streets and the streets
     * are connected; the 2 free cells inside stay out of the city.
     */
    @Test
    void twoBlocksTouchingOnlyByACornerMeetAtACrossingOfFourStreets() {
        int[][] at = {{0, 0}, {0, -1}, {1, -1}, {2, -1}, {3, -1}, {3, 0}, {3, 1}, {2, 1}, {1, 1}};
        boolean[][] blocks = new boolean[4][3];
        int[][] none = new int[4][3];
        for (int[] row : none) {
            java.util.Arrays.fill(row, CityShape.NONE);
        }
        for (int[] b : at) {
            blocks[b[0]][b[1] + 1] = true;
        }
        CityShape s = CityShape.of(0, -1, new int[]{180, 180, 180, 180}, new int[]{120, 120, 120}, blocks, none);
        City c = new City(0, 0, 1234L, 1000, 1000, true, s, 70);
        // the node (1, 1): block (0, 0) to its north-west and (1, 1) to its south-east, nothing else
        assertTrue(s.contains(0, 0) && s.contains(1, 1) && !s.contains(1, 0) && !s.contains(0, 1));
        assertTrue(c.xSegment(1, 0) && c.xSegment(1, 1) && c.zSegment(0, 1) && c.zSegment(1, 1), "4 streets");
        City.Hit hit = new City.Hit();
        c.query(c.U(1), c.V(1), hit);
        assertTrue(hit.road && hit.lane && hit.count == 2, "a crossing at the node");
        // the free cells (1, 0) and (2, 0) are not city
        c.query((c.U(1) + c.U(2)) / 2, (c.V(0) + c.V(1)) / 2, hit);
        assertFalse(hit.inside(), "the free cell (1, 0)");
        c.query((c.U(2) + c.U(3)) / 2, (c.V(0) + c.V(1)) / 2, hit);
        assertFalse(hit.inside(), "the free cell (2, 0)");
        // every node 2 or more streets, the streets connected
        Map<Long, List<Long>> adj = new HashMap<>();
        for (int j = s.jMin(); j <= s.jMax() + 1; j++) {
            for (int i = s.iMin(); i <= s.iMax() + 1; i++) {
                if (j <= s.jMax() && c.xSegment(i, j)) {
                    link(adj, key(i, j), key(i, j + 1));
                }
                if (i <= s.iMax() && c.zSegment(i, j)) {
                    link(adj, key(i, j), key(i + 1, j));
                }
            }
        }
        for (List<Long> e : adj.values()) {
            assertTrue(e.size() >= 2, "a dead end");
        }
        assertEquals(4, adj.get(key(1, 1)).size());
        Long start = adj.keySet().iterator().next();
        Set<Long> seen = new HashSet<>(List.of(start));
        ArrayDeque<Long> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            for (Long m : adj.get(todo.poll())) {
                if (seen.add(m)) {
                    todo.add(m);
                }
            }
        }
        assertEquals(adj.size(), seen.size(), "connected");
        // no highway exit at the node (it is not on the outline)
        for (City.Exit e : c.exits()) {
            assertFalse(e.i() == 1 && e.j() == 1, "an exit at the corner contact");
        }
    }

    // ------------------------------------------------------------------ the sheet of shapes

    @Test
    void writesASheetOfShapes() throws IOException {
        // one city of each count (4 to 12, both orientations in turn), then three more of 12, two of 8 and one of 6
        List<long[]> picks = new ArrayList<>();
        int[] wanted = {4, 5, 6, 7, 8, 9, 10, 11, 12, 12, 12, 12, 8, 8, 6};
        boolean[] used = new boolean[4 * CITIES];
        for (int w = 0; w < wanted.length; w++) {
            boolean longX = w % 2 == 0;
            for (int k = 0; k < used.length; k++) {
                long seed = citySeed(k);
                if (!used[k] && CityShape.count(seed) == wanted[w]) {
                    used[k] = true;
                    picks.add(new long[]{seed, longX ? 1 : 0});
                    break;
                }
            }
        }
        int panel = 500;
        double scale = panel / 1950.0;
        int perRow = 5;
        int rowsOfPanels = (picks.size() + perRow - 1) / perRow;
        BufferedImage img = new BufferedImage(perRow * panel, rowsOfPanels * panel + 40, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xF4F1EA));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("CityShape: gray = street 33 · green = large block, yellow = small block (< "
                + LARGE_AREA + ") · dark green, dashed = fused pair (the cut street is ground) · red dashes = 1400 · "
                + "gray dashes = cell 1876", 10, 24);
        for (int p = 0; p < picks.size(); p++) {
            long seed = picks.get(p)[0];
            boolean longX = picks.get(p)[1] == 1;
            CityShape s = CityShape.draw(seed, longX);
            int ox = (p % perRow) * panel;
            int oy = (p / perRow) * panel + 40;
            drawShape(g, s, ox, oy, panel, scale);
            g.setColor(Color.BLACK);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
            g.drawString(s.count() + " blocks · " + s.cuts() + (s.cuts() == 1 ? " cut" : " cuts") + " of at most " + s.count() / 2 + " (drawn "
                    + CityShape.cutsDrawn(seed, s.count()) + ") · " + s.width() + " x " + s.depth(), ox + 8, oy + 18);
        }
        g.dispose();
        File dir = new File("build/test-renders/shapes");
        dir.mkdirs();
        ImageIO.write(img, "png", new File(dir, "shapes.png"));
    }

    private static void drawShape(Graphics2D g, CityShape s, int ox, int oy, int panel, double scale) {
        double cxp = ox + panel / 2.0;
        double cyp = oy + panel / 2.0 + 10;
        // world positions with the box centered on the panel: line i at u(i), line j at v(j)
        int cols = s.iMax() - s.iMin() + 2;
        int rows = s.jMax() - s.jMin() + 2;
        double[] u = new double[cols];
        double[] v = new double[rows];
        u[0] = -s.width() / 2.0 + CityShape.STREET / 2.0;
        for (int c = 1; c < cols; c++) {
            u[c] = u[c - 1] + s.colRun(s.iMin() + c - 1) + CityShape.STREET;
        }
        v[0] = -s.depth() / 2.0 + CityShape.STREET / 2.0;
        for (int r = 1; r < rows; r++) {
            v[r] = v[r - 1] + s.rowRun(s.jMin() + r - 1) + CityShape.STREET;
        }
        double half = CityShape.STREET / 2.0;
        // streets: every block drawn with its 4 streets, then the ground over the cut strips
        g.setColor(new Color(0x4A4A4A));
        for (int j = s.jMin(); j <= s.jMax(); j++) {
            for (int i = s.iMin(); i <= s.iMax(); i++) {
                if (s.contains(i, j)) {
                    int c = i - s.iMin();
                    int r = j - s.jMin();
                    rect(g, cxp, cyp, scale, u[c] - half, v[r] - half, u[c + 1] + half, v[r + 1] + half);
                }
            }
        }
        for (int j = s.jMin(); j <= s.jMax(); j++) {
            for (int i = s.iMin(); i <= s.iMax(); i++) {
                if (!s.isAnchor(i, j)) {
                    continue;
                }
                int c = i - s.iMin();
                int r = j - s.jMin();
                int c1 = s.partner(i, j) == CityShape.EAST ? c + 2 : c + 1;
                int r1 = s.partner(i, j) == CityShape.SOUTH ? r + 2 : r + 1;
                g.setColor(groundArea(s, i, j) < LARGE_AREA ? new Color(0xD8C55A)
                        : s.partner(i, j) != CityShape.NONE ? new Color(0x4F7A38) : new Color(0x7FA35E));
                rect(g, cxp, cyp, scale, u[c] + half, v[r] + half, u[c1] - half, v[r1] - half);
                if (s.partner(i, j) != CityShape.NONE) {
                    g.setColor(new Color(0x1F3D1F));
                    g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{5, 3},
                            0));
                    outline(g, cxp, cyp, scale, u[c] + half, v[r] + half, u[c1] - half, v[r1] - half);
                    g.setStroke(new BasicStroke(1f));
                }
            }
        }
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{6, 4}, 0));
        g.setColor(new Color(0xC03030));
        outline(g, cxp, cyp, scale, -700, -700, 700, 700);
        g.setColor(new Color(0x909090));
        outline(g, cxp, cyp, scale, -938, -938, 938, 938);
        g.setStroke(new BasicStroke(1f));
    }

    private static void rect(Graphics2D g, double cx, double cy, double s, double x0, double z0, double x1, double z1) {
        int a = (int) Math.round(cx + x0 * s);
        int b = (int) Math.round(cy + z0 * s);
        g.fillRect(a, b, (int) Math.round(cx + x1 * s) - a, (int) Math.round(cy + z1 * s) - b);
    }

    private static void outline(Graphics2D g, double cx, double cy, double s, double x0, double z0, double x1,
                                double z1) {
        int a = (int) Math.round(cx + x0 * s);
        int b = (int) Math.round(cy + z0 * s);
        g.drawRect(a, b, (int) Math.round(cx + x1 * s) - a, (int) Math.round(cy + z1 * s) - b);
    }

    private static long key(int i, int j) {
        return (long) i << 32 | (j & 0xFFFFFFFFL);
    }
}
