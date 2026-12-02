package com.abandonedmoderncity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Cities, the highway network and the per-column plan on synthetic terrains (flat, hills, mountains, islands,
 * mixed, canyons), with fixed seeds.
 */
class WorldPlanTest {
    static final long[] SEEDS = {20261104L, -3297019724594858492L, 42L};
    static final int CELLS = 4; // cells -CELLS..CELLS

    static File renderDir() {
        return new File(System.getProperty("amcs.renderDir", "build/test-renders"));
    }

    static WorldPlan plan(long seed, TestTerrain.Kind kind) {
        return new WorldPlan(seed, Params.DEFAULT, new TestTerrain(seed, kind));
    }

    /** The middle of block (0, 0), which every city has (its shape grows from it). */
    static double[] firstBlockCenter(City c) {
        return new double[]{Math.floor((c.U(0) + c.U(1)) / 2) + 0.5, Math.floor((c.V(0) + c.V(1)) / 2) + 0.5};
    }

    static List<City> allCities(WorldPlan p) {
        List<City> out = new ArrayList<>();
        for (int cj = -CELLS; cj <= CELLS; cj++) {
            for (int ci = -CELLS; ci <= CELLS; ci++) {
                City c = p.city(ci, cj);
                if (c != null) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    @Test
    void everyCityHasItsMandatoryStructures() {
        // at least 2 gas stations (small or large, any of them), 2 pharmacies, 2 workshops and 1 police station in every
        // city, at most their limits (3, 4, 4, 2); the two of a group in different blocks when they are the reserved ones
        java.util.Set<String> seen = new java.util.HashSet<>();
        Map<String, Integer> totals = new java.util.TreeMap<>();
        int large = 0;
        int cities = 0;
        for (long seed : SEEDS) {
            for (TestTerrain.Kind kind : TestTerrain.Kind.values()) {
                for (City c : allCities(plan(seed, kind))) {
                    if (!seen.add(c.seed + " " + c)) {
                        continue;
                    }
                    cities++;
                    Map<String, Integer> groups = new HashMap<>();
                    int n = c.gridHalf();
                    for (int bj = -n; bj <= n; bj++) {
                        for (int bi = -n; bi <= n; bi++) {
                            for (Lot l : c.lots(bi, bj)) {
                                if (l.building == null || l.building.group() == null) {
                                    continue;
                                }
                                groups.merge(l.building.group(), 1, Integer::sum);
                                large += l.building.type().equals("gas_station") ? 1 : 0;
                            }
                        }
                    }
                    for (String group : List.of("gas_station", "pharmacy", "workshop", "police_station")) {
                        long want = java.util.Arrays.stream(CityRings.MANDATORY).filter(group::equals).count();
                        int got = groups.getOrDefault(group, 0);
                        assertTrue(got >= want && got <= Structures.LIMITS.get(group), c + " " + group + ": " + got);
                        totals.merge(group, got, Integer::sum);
                    }
                }
            }
        }
        final int count = cities;
        System.out.printf("[WorldPlanTest] mandatory structures: %d distinct cities, all with them; per city %s; large gas"
                + " stations %d of %d%n", count, totals.entrySet().stream()
                .map(e -> e.getKey() + " " + String.format("%.2f", (double) e.getValue() / count)).toList(), large,
                totals.get("gas_station"));
        assertTrue(cities > 100, "cities: " + cities);
    }

    @Test
    void specialStructuresStandOnlyInLargeBlocks() {
        // stage 6 of the free-grid cities: the blocks of each city by their free ground (the WILD lot under the whole
        // block, a fused pair once), large from 65% of 180 x 120 (14,040) up (CityRings.LARGE_BLOCK_AREA), the cities
        // with no large block, and where the special structures stand: never in a small block (before the rule, 12 of
        // 444 in these cities did)
        int large = CityRings.LARGE_BLOCK_AREA;
        int cities = 0;
        int blocks = 0;
        int largeBlocks = 0;
        int noLarge = 0;
        int allowed = 0;
        int withSpecial = 0;
        Map<String, int[]> specials = new java.util.TreeMap<>(); // model -> {in a large block, in a small block}
        int citiesSmallOnly = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int n = 0; n < 30; n++) {
            WorldPlan p = plan(Hash.of(0x53544736L, n, 0), TestTerrain.Kind.FLAT); // "STG6"
            for (City c : allCities(p)) {
                if (!seen.add(c.seed + " " + c)) {
                    continue;
                }
                cities++;
                allowed += c.rings.allowsSpecial() ? 1 : 0;
                boolean anyLarge = false;
                boolean inLarge = false;
                boolean inSmall = false;
                int g = c.gridHalf();
                for (int bj = -g; bj <= g; bj++) {
                    for (int bi = -g; bi <= g; bi++) {
                        List<Lot> ls = c.lots(bi, bj);
                        if (ls.isEmpty()) {
                            continue;
                        }
                        Lot w = ls.get(ls.size() - 1);
                        assertEquals(Lot.Type.WILD, w.type);
                        long area = (long) (w.x1 - w.x0 + 1) * (w.z1 - w.z0 + 1);
                        boolean big = area >= large;
                        blocks++;
                        largeBlocks += big ? 1 : 0;
                        anyLarge |= big;
                        for (Lot l : ls) {
                            if (l.building != null && "special".equals(l.building.group())) {
                                specials.computeIfAbsent(l.building.model(), k -> new int[2])[big ? 0 : 1]++;
                                inLarge |= big;
                                inSmall |= !big;
                            }
                        }
                    }
                }
                noLarge += anyLarge ? 0 : 1;
                withSpecial += inLarge || inSmall ? 1 : 0;
                citiesSmallOnly += inSmall && !inLarge ? 1 : 0;
            }
        }
        StringBuilder bySpecial = new StringBuilder();
        int inSmallTotal = 0;
        int total = 0;
        for (var e : specials.entrySet()) {
            bySpecial.append(e.getKey()).append(' ').append(e.getValue()[0]).append(" large / ").append(e.getValue()[1])
                    .append(" small; ");
            inSmallTotal += e.getValue()[1];
            total += e.getValue()[0] + e.getValue()[1];
        }
        System.out.printf("[WorldPlanTest] specials by block size (FLAT, 30 seeds): %d cities, %d blocks (a fused pair"
                        + " once), %d large (%.1f%%), cities with no large block %d (%.2f%%); %d may have a special, %d"
                        + " have one (%.1f%%); specials %d, in a small block %d (%.1f%%): %scities whose specials all"
                        + " stand in small blocks %d%n", cities, blocks, largeBlocks, 100.0 * largeBlocks / blocks, noLarge,
                100.0 * noLarge / cities, allowed, withSpecial, 100.0 * withSpecial / cities, total, inSmallTotal,
                total == 0 ? 0.0 : 100.0 * inSmallTotal / total, bySpecial, citiesSmallOnly);
        assertTrue(cities > 1000, "cities " + cities);
        assertEquals(0, inSmallTotal, "special structures in a small block: " + bySpecial);
        assertEquals(0, citiesSmallOnly);
        assertTrue(noLarge > 0, "no city without a large block to check");
    }

    @Test
    void specialStructuresAreOnlyInTheCitiesThatDrawThem() {
        // the special category (the ramp building and the crash building) only in the cities that draw
        // CityRings.SPECIAL_CHANCE, each at most once, at most 2 (Structures.LIMITS); ~1 city in 5 has one
        int cities = 0;
        int allowed = 0;
        int with = 0;
        int both = 0;
        Map<String, Integer> byName = new java.util.TreeMap<>();
        for (long seed : SEEDS) {
            for (TestTerrain.Kind kind : TestTerrain.Kind.values()) {
                for (City c : allCities(plan(seed, kind))) {
                    cities++;
                    allowed += c.rings.allowsSpecial() ? 1 : 0;
                    int n = c.gridHalf();
                    List<String> specials = new ArrayList<>();
                    for (int bj = -n; bj <= n; bj++) {
                        for (int bi = -n; bi <= n; bi++) {
                            for (Lot l : c.lots(bi, bj)) {
                                if (l.building != null && "special".equals(l.building.group())) {
                                    specials.add(l.building.name());
                                }
                            }
                        }
                    }
                    assertFalse(!specials.isEmpty() && !c.rings.allowsSpecial(), c + " has a special structure without"
                            + " the draw");
                    assertTrue(specials.size() <= Structures.LIMITS.get("special"), c + ": " + specials);
                    assertEquals(specials.size(), new java.util.HashSet<>(specials).size(), c + ": " + specials);
                    for (String name : specials) {
                        byName.merge(name, 1, Integer::sum);
                    }
                    with += specials.isEmpty() ? 0 : 1;
                    both += specials.size() == 2 ? 1 : 0;
                }
            }
        }
        double share = (double) with / cities;
        System.out.printf("[WorldPlanTest] special: %d of %d cities (%.1f%%), %d may have it, %d with both; %s%n", with,
                cities, 100 * share, allowed, both, byName);
        assertEquals(2, byName.size(), "both special structures come up: " + byName);
        // the user's choice (27 Nov 2026): a city may have both
        assertTrue(both > 0, "no city with both special structures");
        assertTrue(share >= 0.17 && share <= 0.27, "special in " + with + " of " + cities + " cities");
    }

    @Test
    void villageCreaturesAreRemovedInTheCityAndItsMargin() {
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        City.Hit hit = new City.Hit();
        int cities = 0;
        for (City c : allCities(p)) {
            if (++cities > 30) {
                break;
            }
            // the middle of block (0, 0) is a lot
            double[] o = firstBlockCenter(c);
            assertTrue(c.within(o[0], o[1], City.VILLAGE_MARGIN, hit) && hit.lot, c + " block (0, 0)");
            // walking out from it in x: inside, then within the margin, then out; the limit is the margin
            double inside = Double.NaN;
            double out = Double.NaN;
            for (int dx = 0; dx < 1500; dx++) {
                boolean in = c.within(o[0] + dx, o[1], City.VILLAGE_MARGIN, hit);
                boolean city = hit.road || hit.lot;
                if (city) {
                    inside = dx;
                }
                if (!in) {
                    out = dx;
                    break;
                }
            }
            assertFalse(Double.isNaN(out), c + " never out");
            assertEquals(City.VILLAGE_MARGIN, out - inside - 1, 1.0, c + " margin beyond the last street column");
            assertFalse(c.within(c.cx + c.influence + 0.5, c.cz + 0.5, City.VILLAGE_MARGIN, hit), c + " far away");
        }
    }

    /**
     * The reach of the cities: the largest area of influence is that of the widest box a city can have (by enumeration:
     * c columns and r rows with c + r at most 13, each column and row at 70, 85 or 100%, each side within 1400; a side
     * of steps adding up to S reaches ceil(S / 2) + 17 from the center), the smallest cell 1876, the default; every city
     * within it, its radius the farthest edge of its border streets.
     */
    @Test
    void theReachOfTheCitiesAndTheSmallestCell() {
        double largest = 0;
        for (int[] full : new int[][]{{180, 120}, {120, 180}}) {
            for (int c = 1; c <= 12; c++) {
                for (int r = 1; c + r <= 13; r++) {
                    int sx = widestSteps(c, full[0]);
                    int sz = widestSteps(r, full[1]);
                    if (sx > 0 && sz > 0) {
                        double hx = Math.ceil(sx / 2.0) + 17;
                        double hz = Math.ceil(sz / 2.0) + 17;
                        largest = Math.max(largest, Math.hypot(Math.max(hx, hz), Math.min(hx, hz))
                                + Params.INFLUENCE_SLACK + Params.CITY_SKIRT + 4);
                    }
                }
            }
        }
        // 6 columns of 213 and 7 rows of 153 (S = 1278 and 1071): 656 and 553 from the center
        assertEquals(Math.hypot(656, 553) + Params.INFLUENCE_SLACK + Params.CITY_SKIRT + 4, largest);
        assertEquals(largest, Params.influence());
        assertEquals(906, Params.margin());
        assertEquals(1876, Params.MIN_CELL_SIZE);
        assertEquals(1876, Params.DEFAULT.cellSize());
        int cities = 0;
        double hw = Params.STREET_HW;
        for (TestTerrain.Kind kind : TestTerrain.Kind.values()) {
            for (City c : allCities(plan(SEEDS[0], kind))) {
                cities++;
                assertTrue(c.influence <= Params.influence(), c.toString());
                double west = c.cx - (c.U(c.shape.iMin()) - hw);
                double east = c.U(c.shape.iMax() + 1) + hw - c.cx;
                double north = c.cz - (c.V(c.shape.jMin()) - hw);
                double south = c.V(c.shape.jMax() + 1) + hw - c.cz;
                assertEquals((int) Math.ceil(Math.max(Math.max(west, east), Math.max(north, south))), c.radius, c.toString());
                // the box of the lines centered on the city center: the west (north) edge at floor(S / 2) + 16, the east
                // (south) one at ceil(S / 2) + 17, 1 or 2 farther
                assertTrue(east - west >= 1 && east - west <= 2 && south - north >= 1 && south - north <= 2, c.toString());
            }
        }
        assertTrue(cities > 20, "cities: " + cities);
    }

    /** The longest sum of k steps (a street and 70, 85 or 100% of full) with the side within 1400; 0 when none fits. */
    private static int widestSteps(int k, int full) {
        int best = 0;
        for (int a = 0; a <= k; a++) {
            for (int b = 0; a + b <= k; b++) {
                int s = a * (full * 70 / 100 + 33) + b * (full * 85 / 100 + 33) + (k - a - b) * (full + 33);
                if (s + 33 <= 1400) {
                    best = Math.max(best, s);
                }
            }
        }
        return best;
    }

    /**
     * The streets cut between two fused blocks: their strip is lot ground of the fused block (never street, never a yard
     * without a lot), the outline is never cut, and the street nodes keep 2 or more streets. Writes `cut_streets.png`,
     * the plan around a crossing whose two cut segments leave a straight street (to decide how it is drawn).
     */
    @Test
    void cutStreetsAreGroundOfTheFusedBlock() throws java.io.IOException {
        City.Hit hit = new City.Hit();
        int cuts = 0;
        int columns = 0;
        int straight = 0;
        int[] render = null;
        WorldPlan rendered = null;
        double hw = Params.STREET_HW;
        for (TestTerrain.Kind kind : new TestTerrain.Kind[]{TestTerrain.Kind.FLAT, TestTerrain.Kind.HILLS}) {
            WorldPlan p = plan(SEEDS[0], kind);
            for (City c : allCities(p)) {
                CityShape s = c.shape;
                for (int j = s.jMin(); j <= s.jMax(); j++) {
                    for (int i = s.iMin(); i <= s.iMax() + 1; i++) {
                        boolean x = s.xCut(i, j);
                        boolean z = i <= s.iMax() && s.zCut(i, j);
                        if (!x && !z) {
                            continue;
                        }
                        cuts += (x ? 1 : 0) + (z ? 1 : 0);
                        // the strip of an x cut: line i, between the crossings of row j (and the same for a z cut)
                        int a0 = (int) Math.ceil((x ? c.U(i) : c.V(j)) - hw);
                        int a1 = (int) Math.floor((x ? c.U(i) : c.V(j)) + hw);
                        int b0 = (int) Math.ceil((x ? c.V(j) : c.U(i)) + hw);
                        int b1 = (int) Math.floor((x ? c.V(j + 1) : c.U(i + 1)) - hw) - 1;
                        for (int along = b0; along <= b1; along += 3) {
                            for (int across = a0; across <= a1; across += 2) {
                                int cx = x ? across : along;
                                int cz = x ? along : across;
                                c.query(cx + 0.5, cz + 0.5, hit);
                                assertTrue(hit.lot && !hit.road, c + " cut strip at " + cx + "," + cz + " (line " + i + ", row/column "
                                        + j + ", " + (x ? "x" : "z") + " cut; road " + hit.road + " lot " + hit.lot + " count "
                                        + hit.count + " block " + hit.bi + "," + hit.bj + ")");
                                assertTrue(c.lotAt(hit.bi, hit.bj, cx, cz) != null, c + " yard in the cut strip at " + cx + "," + cz);
                                columns++;
                            }
                        }
                    }
                }
                // the outline is never cut; the nodes whose two cut segments leave a straight street
                for (int j = s.jMin(); j <= s.jMax() + 1; j++) {
                    for (int i = s.iMin(); i <= s.iMax() + 1; i++) {
                        boolean n = c.xSegment(i, j - 1);
                        boolean so = c.xSegment(i, j);
                        boolean w = c.zSegment(i - 1, j);
                        boolean e = c.zSegment(i, j);
                        int deg = (n ? 1 : 0) + (so ? 1 : 0) + (w ? 1 : 0) + (e ? 1 : 0);
                        assertTrue(deg == 0 || deg >= 2, c + " dead end at " + i + "," + j);
                        if (deg == 2 && (n && so || w && e)) {
                            straight++;
                            if (render == null) {
                                int ncx = (int) Math.floor(c.U(i)) >> 4;
                                int ncz = (int) Math.floor(c.V(j)) >> 4;
                                render = new int[]{ncx - 8, ncz - 8, ncx + 8, ncz + 8};
                                rendered = p;
                            }
                        }
                    }
                }
            }
        }
        System.out.printf("[WorldPlanTest] cut streets: %d cut segments, %d strip columns checked, %d crossings left a"
                + " straight street%n", cuts, columns, straight);
        assertTrue(cuts > 20, "cut segments: " + cuts);
        if (render != null) {
            PlanRender.write(PlanRender.detail(rendered, render[0], render[1], render[2], render[3]),
                    new File(renderDir(), "cut_streets.png"));
        }
    }

    @Test
    void theEdgeOfACityIsItsBorderStreets() {
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        City.Hit hit = new City.Hit();
        int cities = 0;
        for (City c : allCities(p)) {
            if (++cities > 30) {
                break;
            }
            double[] o = firstBlockCenter(c);
            assertEquals(0, c.distanceOutside(o[0], o[1]), c + " block (0, 0)");
            // in the 4 directions from block (0, 0): 0 up to where the city first ends, then the distance to the nearest
            // column of the city (streets and lots, found by asking every column around)
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : dirs) {
                int last = -1;
                for (int k = 0; k < 1500; k++) {
                    c.query(o[0] + d[0] * k, o[1] + d[1] * k, hit);
                    if (!hit.inside()) {
                        break;
                    }
                    last = k;
                }
                assertTrue(last > 40, c + " no city toward " + Arrays.toString(d));
                for (int k = last - 5; k <= last + 60; k++) {
                    double x = o[0] + d[0] * k;
                    double z = o[1] + d[1] * k;
                    double want = 0;
                    if (k > last) {
                        // the column at last is inside, k - last away: the nearest one is no farther
                        int rad = k - last + 1;
                        want = Double.POSITIVE_INFINITY;
                        for (int dz = -rad; dz <= rad; dz++) {
                            for (int dx = -rad; dx <= rad; dx++) {
                                c.query(x + dx, z + dz, hit);
                                if (hit.inside()) {
                                    want = Math.min(want, Math.hypot(dx, dz));
                                }
                            }
                        }
                    }
                    assertEquals(want, c.distanceOutside(x, z), 1.0,
                            c + " " + Arrays.toString(d) + " at " + k + " (the city ends at " + last + ")");
                }
            }
        }
    }

    @Test
    void nearCityOrHighwayMatchesTheDistanceToEveryCityAndHighway() {
        double reach = 48;
        for (TestTerrain.Kind kind : new TestTerrain.Kind[]{TestTerrain.Kind.FLAT, TestTerrain.Kind.HILLS}) {
            WorldPlan p = plan(SEEDS[1], kind);
            List<City> cities = allCities(p);
            Map<Highway, Boolean> highways = new java.util.IdentityHashMap<>();
            for (City c : cities) {
                for (Highway h : p.highways(c)) {
                    highways.put(h, Boolean.TRUE);
                }
            }
            double pad = Params.HIGHWAY_HW + Params.HIGHWAY_SKIRT + reach;
            // the box of each highway's points: a point farther than pad from it is farther than pad from the highway
            Map<Highway, double[]> boxes = new java.util.IdentityHashMap<>();
            for (Highway h : highways.keySet()) {
                double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
                for (int k = 0; k <= h.length; k++) {
                    b[0] = Math.min(b[0], h.x(k));
                    b[1] = Math.min(b[1], h.z(k));
                    b[2] = Math.max(b[2], h.x(k));
                    b[3] = Math.max(b[3], h.z(k));
                }
                boxes.put(h, new double[]{b[0] - pad - 2, b[1] - pad - 2, b[2] + pad + 2, b[3] + pad + 2});
            }
            int cell = Params.DEFAULT.cellSize();
            int near = 0;
            int far = 0;
            Highway.Proj pr = new Highway.Proj();
            // every 13 blocks over the cells -2..1 (the cities of cells -4..4 and their highways are all known)
            for (int z = -2 * cell; z < 2 * cell; z += 13) {
                for (int x = -2 * cell; x < 2 * cell; x += 13) {
                    boolean wantCity = false;
                    for (City c : cities) {
                        wantCity |= c.distanceOutside(x, z) <= Params.CITY_SKIRT + reach;
                    }
                    boolean wantHighway = false;
                    for (Highway h : highways.keySet()) {
                        double[] b = boxes.get(h);
                        if (!wantHighway && x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3]) {
                            wantHighway = highwayDistance(h, x, z, pr) <= pad;
                        }
                    }
                    boolean want = wantCity || wantHighway;
                    assertEquals(wantCity, p.nearCity(x, z, reach), kind + " city at " + x + ", " + z);
                    assertEquals(wantHighway, p.nearHighway(x, z, reach), kind + " highway at " + x + ", " + z);
                    assertEquals(want, p.nearCityOrHighway(x, z, reach), kind + " at " + x + ", " + z);
                    if (want) {
                        near++;
                    } else {
                        far++;
                    }
                }
            }
            System.out.printf("[WorldPlanTest] %s: within %.0f of a city or highway %d points, away %d%n", kind, reach,
                    near, far);
            assertTrue(near > 1000 && far > 1000, kind + ": near " + near + ", far " + far);
        }
    }

    /** Distance from (x, z) to the centerline of h, over all its segments (infinite when it projects on none). */
    static double highwayDistance(Highway h, double x, double z, Highway.Proj pr) {
        int[] all = new int[h.length];
        for (int k = 0; k < all.length; k++) {
            all[k] = k;
        }
        return h.project(x, z, all, pr) ? pr.dist : Double.POSITIVE_INFINITY;
    }

    @Test
    void theSpawnStandsOutsideTheNearestCityAwayFromHighwaysAndOtherCities() {
        int cell = Params.DEFAULT.cellSize();
        TestTerrain.Kind[] kinds = {TestTerrain.Kind.FLAT, TestTerrain.Kind.HILLS, TestTerrain.Kind.MIXED,
                TestTerrain.Kind.ISLANDS};
        for (TestTerrain.Kind kind : kinds) {
            int[] tiers = new int[SpawnSpot.HIGHWAY_CLEAR.length];
            int none = 0;
            int nearest = 0;
            int found = 0;
            double maxFromGame = 0;
            for (long seed : new long[]{SEEDS[0], SEEDS[1]}) {
                WorldPlan p = plan(seed, kind);
                // every city of cells -5..5 with its highways: the spots of starting points in cells -1..0 are among them
                List<City> cities = new ArrayList<>();
                Map<Highway, Boolean> highways = new java.util.IdentityHashMap<>();
                for (int cj = -5; cj <= 5; cj++) {
                    for (int ci = -5; ci <= 5; ci++) {
                        City c = p.city(ci, cj);
                        if (c != null) {
                            cities.add(c);
                            for (Highway h : p.highways(c)) {
                                highways.put(h, Boolean.TRUE);
                            }
                        }
                    }
                }
                Highway.Proj pr = new Highway.Proj();
                for (int z = -cell; z < cell; z += 97) {
                    for (int x = -cell; x < cell; x += 97) {
                        SpawnSpot.Spot s = SpawnSpot.find(p, x, z, sp -> true, 1);
                        if (s == null) {
                            none++;
                            continue;
                        }
                        found++;
                        tiers[s.tier()]++;
                        assertEquals(s, SpawnSpot.find(p, x, z, sp -> true, 1), "the same spot twice");
                        String at = kind + " seed " + seed + " from " + x + ", " + z + ": " + s;
                        assertEquals(SpawnSpot.DISTANCE, s.city().distanceOutside(s.x(), s.z()), 1.5, at);
                        double fromCity = Double.MAX_VALUE;
                        City closest = null;
                        for (City c : cities) {
                            assertTrue(c.distanceOutside(s.x(), s.z()) >= SpawnSpot.DISTANCE - 1.5, at + " too near " + c);
                            double d = c.distanceOutside(x, z);
                            if (d < fromCity) {
                                fromCity = d;
                                closest = c;
                            }
                        }
                        if (closest == s.city()) {
                            nearest++;
                        }
                        double pad = Params.HIGHWAY_HW + Params.HIGHWAY_SKIRT + SpawnSpot.HIGHWAY_CLEAR[s.tier()];
                        for (Highway h : highways.keySet()) {
                            assertTrue(highwayDistance(h, s.x(), s.z(), pr) > pad, at + " near " + h);
                        }
                        assertTrue(SpawnSpot.dry(p.terrain, s.x(), s.z()), at + " wet");
                        maxFromGame = Math.max(maxFromGame, Math.hypot(s.x() - x, s.z() - z));
                    }
                }
            }
            System.out.printf("[WorldPlanTest] spawn %s: %d starting points, %d spots (highway clearance %s: %s), "
                    + "%d none, %d outside the nearest city, farthest %.0f blocks from the start%n", kind,
                    found + none, found, Arrays.toString(SpawnSpot.HIGHWAY_CLEAR), Arrays.toString(tiers), none,
                    nearest, maxFromGame);
            if (kind == TestTerrain.Kind.FLAT || kind == TestTerrain.Kind.HILLS) {
                assertEquals(0, none, kind + ": every starting point gets a spot");
            }
        }
    }

    @Test
    void parkBenchesSitOnTheEdgeOfThePathsFacingThem() {
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        int parks = 0;
        int benches = 0;
        int seats = 0;
        long pathLength = 0;
        int[][] dirs = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
        for (City c : allCities(p)) {
            int n = c.gridHalf();
            for (int bj = -n; bj <= n; bj++) {
                for (int bi = -n; bi <= n; bi++) {
                    for (Lot l : c.lots(bi, bj)) {
                        if (l.park == null) {
                            continue;
                        }
                        Park park = l.park;
                        parks++;
                        int count = park.benchCount();
                        int pathCells = 0;
                        for (int z = l.z0; z <= l.z1; z++) {
                            for (int x = l.x0; x <= l.x1; x++) {
                                pathCells += park.path(x, z) ? 1 : 0;
                            }
                        }
                        pathLength += pathCells / 3;
                        List<int[]> seatCells = new ArrayList<>();
                        for (var e : park.benches.entrySet()) {
                            int x = (int) (e.getKey() >> 32);
                            int z = (int) (long) e.getKey();
                            int code = e.getValue();
                            assertFalse(park.path(x, z), "bench on a path at " + x + "," + z);
                            assertEquals(code, park.code(x, 1, z, 0), "bench block");
                            // nothing grows through a bench (a crown high above may pass)
                            assertEquals(park.trees.code(x, 2, z, 0), park.code(x, 2, z, 0), "a plant through a bench");
                            if (code >= BlockCode.BENCH_SEAT && code < BlockCode.BENCH_SEAT + 4) {
                                seats++;
                                int back = code - BlockCode.BENCH_SEAT;
                                int front = (back + 2) & 3;
                                // who sits looks at the path; the back is away from it
                                assertTrue(park.path(x + dirs[front][0], z + dirs[front][1]), "seat without a path in front at " + x + "," + z);
                                assertFalse(park.path(x + dirs[back][0], z + dirs[back][1]), "path behind a seat at " + x + "," + z);
                                seatCells.add(new int[]{x, z});
                            } else {
                                // an armrest: its panel against a seat (the side opposite to its facing)
                                int f = code - BlockCode.BENCH_ARM;
                                int sx = x - dirs[f][0];
                                int sz = z - dirs[f][1];
                                Integer next = park.benches.get(((long) sx << 32) | (sz & 0xffffffffL));
                                assertTrue(next != null && next >= BlockCode.BENCH_SEAT && next < BlockCode.BENCH_SEAT + 4,
                                        "armrest not against a seat at " + x + "," + z);
                            }
                        }
                        benches += count;
                        assertTrue(count >= 1, "park without a bench");
                        // benches apart: seats of different benches 12+ away (seats of one bench are side by side)
                        for (int[] a : seatCells) {
                            for (int[] b : seatCells) {
                                int d = Math.max(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1]));
                                assertTrue(d <= 1 || d >= Park.BENCH_APART - 2, "benches too close " + d);
                            }
                        }
                    }
                }
            }
        }
        double perBench = pathLength / (double) benches;
        System.out.printf("[WorldPlanTest] park benches: %d in %d parks, %d seats, one per %.1f blocks of path%n",
                benches, parks, seats, perBench);
        assertTrue(perBench >= 12 && perBench <= 30, "one bench per " + perBench + " blocks of path");
    }

    @Test
    void streetLightsStandOnTheSidewalksWithTheirArmsOverTheLanes() {
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        int[] variants = new int[StreetLights.LAMP_VARIANTS];
        int poles = 0;
        int slots = 0;
        int cities = 0;
        int[][] dirs = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
        City.Hit hit = new City.Hit();
        for (City c : allCities(p)) {
            if (++cities > 20) {
                break;
            }
            // the places of the lights: on both sides of every street from crossing to crossing (through the crossings
            // its cut side streets left straight), (run - 20) / 24 + 1 a side (7 on 180, 5 on 120)
            City.Layout lay = c.layout();
            for (int j = c.shape.jMin(); j <= c.shape.jMax() + 1; j++) {
                for (int i = c.shape.iMin(); i <= c.shape.iMax() + 1; i++) {
                    if (j <= c.shape.jMax() && c.xSegment(i, j) && !City.straightX(lay, i, j)) {
                        int e = j;
                        while (City.straightX(lay, i, e + 1)) {
                            e++;
                        }
                        int run = (int) Math.round(c.V(e + 1) - c.V(j)) - CityShape.STREET;
                        slots += 2 * ((run - 20) / StreetLights.LAMP_EVERY + 1);
                    }
                    if (i <= c.shape.iMax() && c.zSegment(i, j) && !City.straightZ(lay, i, j)) {
                        int e = i;
                        while (City.straightZ(lay, e + 1, j)) {
                            e++;
                        }
                        int run = (int) Math.round(c.U(e + 1) - c.U(i)) - CityShape.STREET;
                        slots += 2 * ((run - 20) / StreetLights.LAMP_EVERY + 1);
                    }
                }
            }
            int r = c.radius + 40;
            Map<Long, int[]> parts = new HashMap<>();
            Map<Long, int[]> info = new HashMap<>();
            for (int z = c.cz - r; z <= c.cz + r; z++) {
                for (int x = c.cx - r; x <= c.cx + r; x++) {
                    c.query(x + 0.5, z + 0.5, hit);
                    int[] lp = StreetLights.lampParts(hit);
                    if (lp == null) {
                        continue;
                    }
                    assertTrue(hit.road && hit.count == 1 && !hit.crosswalk, c + " light off a street segment at " + x + "," + z);
                    long k = ((long) x << 32) | (z & 0xffffffffL);
                    parts.put(k, lp);
                    info.put(k, new int[]{hit.lamp, hit.lampVariant, hit.lampFace});
                }
            }
            for (var e : parts.entrySet()) {
                int x = (int) (e.getKey() >> 32);
                int z = (int) (long) e.getKey();
                int[] lp = e.getValue();
                int[] in = info.get(e.getKey());
                int offset = in[0];
                int v = in[1];
                String where = c + " " + x + "," + z + " offset " + offset + " variant " + v;
                if (offset == 0) {
                    poles++;
                    variants[v]++;
                    for (int dy = 1; dy <= StreetLights.LAMP_POST; dy++) {
                        assertTrue(lp[dy] != BlockCode.KEEP && !StreetLights.lampVine(lp[dy]), where + " post hole at " + dy);
                    }
                    assertEquals(v == StreetLights.V_OVERGROWN, lp[StreetLights.LAMP_TOP] == BlockCode.LAMP + StreetLights.L_LEAVES, where + " tuft");
                } else if (offset == -1) {
                    // a vine up the back of the post: the post right beside it at the same height
                    int px = x + dirs[in[2]][0];
                    int pz = z + dirs[in[2]][1];
                    int[] post = parts.get(((long) px << 32) | (pz & 0xffffffffL));
                    assertNotNull(post, where + " vine without its post");
                    for (int dy = 1; dy < lp.length; dy++) {
                        if (lp[dy] == BlockCode.KEEP) {
                            continue;
                        }
                        assertEquals(BlockCode.LAMP + StreetLights.L_VINE + 1 + in[2], lp[dy], where + " not a vine facing the post");
                        assertTrue(dy >= 3, where + " vine in the sidewalk's tall grass");
                        assertTrue(post[dy] != BlockCode.KEEP && !StreetLights.lampVine(post[dy]), where + " vine on nothing at " + dy);
                    }
                } else {
                    // over the lanes: nothing under the arm's height but the fallen lamp
                    for (int dy = 1; dy < StreetLights.LAMP_ARM_Y - 1; dy++) {
                        boolean fallen = v == StreetLights.V_FALLEN && offset == StreetLights.LAMP_ARM && dy == 1;
                        assertEquals(fallen ? BlockCode.LAMP + StreetLights.L_GRAY_GLASS : BlockCode.KEEP, lp[dy], where + " at " + dy);
                    }
                    if (lp[StreetLights.LAMP_ARM_Y - 1] == BlockCode.LAMP + StreetLights.L_VINE) {
                        assertTrue(lp[StreetLights.LAMP_ARM_Y] != BlockCode.KEEP, where + " hanging vine without the arm");
                    }
                    if (v == StreetLights.V_BROKEN) {
                        assertEquals(offset <= 2, lp[StreetLights.LAMP_ARM_Y] != BlockCode.KEEP, where + " broken arm");
                    }
                }
            }
        }
        double perCity = poles / 20.0;
        double share = (double) poles / slots;
        System.out.printf("[WorldPlanTest] street lights: %.1f posts per city, %.1f%% of their places, variants %s%n",
                perCity, 100 * share, Arrays.toString(variants));
        // 144 places per city, 10% gone; the 5 variants share the rest
        // 10% gone (LAMP_GONE)
        assertTrue(share > 0.8 && share < 0.95, poles + " posts of " + slots + " places");
        for (int n : variants) {
            assertTrue(Math.abs(n - poles / 5.0) < poles * 0.06, "variants " + Arrays.toString(variants));
        }
        // in the chunk plans: posts and fallen lamps stand on the street (not drivable), the rest of a light does not
        City c0 = allCities(p).get(0);
        int posts = 0;
        int fallen = 0;
        int lit = 0;
        for (int cz = (c0.cz - 240) >> 4; cz <= (c0.cz + 240) >> 4; cz++) {
            for (int cx = (c0.cx - 240) >> 4; cx <= (c0.cx + 240) >> 4; cx++) {
                ChunkPlan cp = p.chunk(cx, cz);
                for (int i = 0; i < 256; i++) {
                    if ((cp.flags[i] & ChunkPlan.F_LAMP) != 0) {
                        lit++;
                    }
                    if ((cp.flags[i] & ChunkPlan.F_POLE) != 0) {
                        assertTrue((cp.flags[i] & ChunkPlan.F_LAMP) != 0);
                        assertFalse(cp.drivable(i));
                        if (cp.zone[i] == ChunkPlan.SIDEWALK) {
                            posts++;
                        } else {
                            fallen++;
                        }
                    }
                }
            }
        }
        assertTrue(posts > 100 && fallen > 5 && lit > posts * 4, "posts " + posts + ", fallen lamps " + fallen + ", light columns " + lit);
    }

    @Test
    void cutCrownsHangOverSidewalksAndCores() {
        Map<String, Integer> why = new TreeMap<>();
        int placed = 0;
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        Set<Long> chunks = new HashSet<>();
        for (City c : allCities(p)) {
            int n = c.gridHalf();
            for (int bj = -n; bj <= n; bj++) {
                for (int bi = -n; bi <= n; bi++) {
                    for (Lot l : c.lots(bi, bj)) {
                        for (int[] o : l.overhangs()) {
                            chunks.add(((long) (o[0] >> 4) << 32) | ((o[2] >> 4) & 0xffffffffL));
                        }
                    }
                }
            }
        }
        for (long k : chunks) {
            int cx = (int) (k >> 32);
            int cz = (int) k;
            Map<Long, Integer> m = Crowns.forChunk(p, cx, cz, why);
            placed += m.size();
            for (long pos : m.keySet()) {
                // inside the chunk asked for
                int x = (int) (pos >> 38);
                int z = (int) (pos << 26 >> 38);
                assertEquals(cx, x >> 4);
                assertEquals(cz, z >> 4);
            }
        }
        System.out.println("[WorldPlanTest] crown leaves near " + chunks.size() + " chunks: " + why + ", placed " + placed);
        // the crowns hang over the core of the blocks and, high up, over the sidewalks
        assertTrue(why.getOrDefault("core", 0) > 0, "no crown over a core " + why);
        assertTrue(why.getOrDefault("street", 0) > 0, "no crown over a sidewalk " + why);
        assertEquals(0, why.getOrDefault("another structure", 0), "crown into another structure " + why);
    }

    @Test
    void cityStreetsHaveNoDeadEndsAndLotsAreBuildable() throws IOException {
        int cities = 0;
        int lots = 0;
        int parks = 0;
        int parkStructures = 0;
        int buildingsPerCity = 0;
        int blocks = 0;
        int structures = 0;
        int houses = 0;
        for (TestTerrain.Kind kind : TestTerrain.Kind.values()) {
            WorldPlan p = plan(SEEDS[0], kind);
            City.Hit hit = new City.Hit();
            for (City c : allCities(p)) {
                cities++;
                int n = c.gridHalf();
                assertTrue(c.isCityBlock(0, 0), "center block");
                // spawn limits per city (gas stations 3, pharmacies 4, workshops 4, police stations 2)
                Map<String, Integer> groups = new HashMap<>();
                Map<String, Integer> buildings = new HashMap<>();
                for (int bj = -n; bj <= n; bj++) {
                    for (int bi = -n; bi <= n; bi++) {
                        if (!c.lots(bi, bj).isEmpty()) {
                            blocks++;
                        }
                        // and never two of the same structure in one block
                        Set<String> inBlock = new HashSet<>();
                        for (Lot l : c.lots(bi, bj)) {
                            if (l.building != null) {
                                assertTrue(inBlock.add(l.building.name()), c + " block " + bi + "," + bj + " has two "
                                        + l.building.name());
                                structures++;
                                if (l.building.type().startsWith("houses")) {
                                    houses++;
                                }
                            }
                            if (l.building != null && l.building.group() != null) {
                                groups.merge(l.building.group(), 1, Integer::sum);
                            }
                            if (l.building != null && l.building.onePerCity()) {
                                buildings.merge(l.building.model(), 1, Integer::sum);
                            }
                        }
                    }
                }
                for (var e : groups.entrySet()) {
                    assertTrue(e.getValue() <= Structures.LIMITS.get(e.getKey()), c + " " + e);
                }
                // the mandatory structures: at least 2 gas stations, 2 pharmacies, 2 workshops and 1 police station
                for (String group : CityRings.MANDATORY) {
                    long want = java.util.Arrays.stream(CityRings.MANDATORY).filter(group::equals).count();
                    assertTrue(groups.getOrDefault(group, 0) >= want, c + " " + group + " " + groups);
                }
                // never the same building twice in a city
                for (var e : buildings.entrySet()) {
                    assertEquals(1, e.getValue(), c + " has " + e.getValue() + " " + e.getKey());
                }
                buildingsPerCity += buildings.size();
                // park blocks: a park of 110 x 64 in a corner, structures 4+ blocks away from it
                for (int bj = -n; bj <= n; bj++) {
                    for (int bi = -n; bi <= n; bi++) {
                        List<Lot> ls = c.lots(bi, bj);
                        Lot park = ls.stream().filter(l -> l.type == Lot.Type.PARK).findFirst().orElse(null);
                        if (park == null) {
                            continue;
                        }
                        parks++;
                        if (parks == 1) {
                            // a picture of a park block (detail of its chunks)
                            PlanRender.write(PlanRender.detail(p, (wildX0(ls) >> 4) - 1, (wildZ0(ls) >> 4) - 1,
                                    (ls.get(ls.size() - 1).x1 >> 4) + 1, (ls.get(ls.size() - 1).z1 >> 4) + 1),
                                    new File(renderDir(), "park_block.png"));
                        }
                        int pw = park.x1 - park.x0 + 1;
                        int ph = park.z1 - park.z0 + 1;
                        assertTrue(pw == CityRings.PARK_LONG && ph == CityRings.PARK_SHORT || pw == CityRings.PARK_SHORT && ph == CityRings.PARK_LONG,
                                c + " park " + pw + " x " + ph);
                        Lot wild = ls.get(ls.size() - 1);
                        assertEquals(Lot.Type.WILD, wild.type);
                        boolean corner = (park.x0 == wild.x0 || park.x1 == wild.x1) && (park.z0 == wild.z0 || park.z1 == wild.z1);
                        assertTrue(corner, c + " park not in a corner");
                        for (Lot l : ls) {
                            if (l.building == null) {
                                continue;
                            }
                            parkStructures++;
                            int gx = Math.max(l.x0, park.x0) - Math.min(l.x1, park.x1) - 1;
                            int gz = Math.max(l.z0, park.z0) - Math.min(l.z1, park.z1) - 1;
                            assertTrue(Math.max(gx, gz) >= Ring.GAP_MIN, c + " structure " + l.building.name() + " touches the park");
                        }
                    }
                }
                for (int j = -n - 1; j <= n + 2; j++) {
                    for (int i = -n - 1; i <= n + 2; i++) {
                        int deg = (c.xSegment(i, j) ? 1 : 0) + (c.xSegment(i, j - 1) ? 1 : 0)
                                + (c.zSegment(i, j) ? 1 : 0) + (c.zSegment(i - 1, j) ? 1 : 0);
                        assertTrue(deg != 1, c + " dead end at node " + i + "," + j);
                        if (deg == 2) {
                            boolean straight = c.xSegment(i, j) && c.xSegment(i, j - 1)
                                    || c.zSegment(i, j) && c.zSegment(i - 1, j);
                            // a corner of the outline, or a crossing whose cut segments leave a straight street
                            boolean cut = c.shape.xCut(i, j) || c.shape.xCut(i, j - 1) || c.shape.zCut(i, j)
                                    || c.shape.zCut(i - 1, j);
                            assertTrue(!straight || cut, c + " a straight degree-2 node with no cut at " + i + "," + j);
                            if (straight) {
                                continue;
                            }
                            assertTrue(c.cornerAt(i, j) != 0, "corner arc at " + i + "," + j);
                        }
                    }
                }
                for (int j = -n; j <= n; j++) {
                    for (int i = -n; i <= n; i++) {
                        for (Lot lot : c.lots(i, j)) {
                            lots++;
                            for (int z = lot.z0; z <= lot.z1; z++) {
                                for (int x = lot.x0; x <= lot.x1; x++) {
                                    c.query(x + 0.5, z + 0.5, hit);
                                    assertTrue(hit.lot && !hit.road, c + " lot column " + x + "," + z + " is not buildable: road=" + hit.road + " lot=" + hit.lot + " lotrect " + lot.x0 + "," + lot.z0 + ".." + lot.x1 + "," + lot.z1 + " " + lot.type + " block " + i + "," + j + " U=" + c.U(i) + " V=" + c.V(j));
                                    // the column is in the block, or in the block fused with it (lots of a fused pair are its anchor's)
                                    int part = c.shape.partner(hit.bi, hit.bj);
                                    assertEquals(i, part == CityShape.WEST ? hit.bi - 1 : hit.bi, c + " lot column " + x + "," + z);
                                    assertEquals(j, part == CityShape.NORTH ? hit.bj - 1 : hit.bj, c + " lot column " + x + "," + z);
                                }
                            }
                        }
                    }
                }
            }
        }
        System.out.println("[WorldPlanTest] parks " + parks + " with " + parkStructures + " structures");
        System.out.printf("[WorldPlanTest] buildings per city %.2f (each model at most once)%n", buildingsPerCity / (double) cities);
        System.out.println("[WorldPlanTest] cities " + cities + ", lots " + lots);
        System.out.printf("[WorldPlanTest] %d structures in %d blocks: %.2f per block, %.2f in the blocks without a park, "
                        + "%.2f in those with one; %.1f%% houses%n", structures, blocks, structures / (double) blocks,
                (structures - parkStructures) / (double) (blocks - parks), parkStructures / (double) parks,
                100.0 * houses / structures);
        assertTrue(cities > 40, "too few cities: " + cities);
    }

    @Test
    void streetWidthIsConstantOnStraightStreets() {
        // the street bands are exactly 33 columns wide
        WorldPlan p = plan(SEEDS[0], TestTerrain.Kind.FLAT);
        City.Hit hit = new City.Hit();
        int checked = 0;
        int straightNodes = 0;
        for (City c : allCities(p)) {
            int n = c.gridHalf();
            for (int i = -n; i <= n + 1; i++) {
                for (int j = -n; j <= n; j++) {
                    if (!c.xSegment(i, j) || c.cornerAt(i, j) != 0 || c.cornerAt(i, j + 1) != 0) {
                        continue;
                    }
                    int z = (int) Math.floor((c.V(j) + c.V(j + 1)) / 2);
                    int xc = (int) Math.floor(c.U(i));
                    int width = 0;
                    for (int x = xc - 24; x <= xc + 24; x++) {
                        c.query(x + 0.5, z + 0.5, hit);
                        if (hit.road) {
                            width++;
                        }
                    }
                    assertEquals(33, width, c + " line " + i + " row " + j);
                    // zebra crossing: 3 rows starting 2 rows from the crossing, 14 white stripes across the 27 lanes; none
                    // where the crossing was left straight by cut side streets
                    boolean crossing = !City.straightX(c.layout(), i, j);
                    straightNodes += crossing ? 0 : 1;
                    for (int t = 0; t <= 6; t++) {
                        int zt = (int) Math.round(c.V(j) - 0.5) + (int) Params.STREET_HW + 1 + t;
                        int stripes = 0;
                        for (int x = xc - 24; x <= xc + 24; x++) {
                            c.query(x + 0.5, zt + 0.5, hit);
                            if (hit.crosswalk) {
                                stripes++;
                            }
                        }
                        boolean row = t >= City.CROSSWALK_GAP && t < City.CROSSWALK_GAP + City.CROSSWALK_DEPTH;
                        assertEquals(row && crossing ? 14 : 0, stripes, c + " crosswalk row " + t + " line " + i + " row " + j);
                    }
                    checked++;
                }
            }
        }
        assertTrue(checked > 20, "checked " + checked);
        assertTrue(straightNodes > 0, "no segment starting at a crossing left straight");
    }

    /** Which side of city a faces the direction (dx, dz) best (the {@link City.Exit} direction codes). */
    private static int bestSide(City a, double dx, double dz) {
        int best = City.Exit.EAST;
        double top = -2;
        for (int dir = 0; dir < 4; dir++) {
            double[] d = a.exitDirection(new City.Exit(0, 0, dir));
            double dot = d[0] * dx + d[1] * dz;
            if (dot > top) {
                top = dot;
                best = dir;
            }
        }
        return best;
    }

    @Test
    void highwayLinksLostToTightCurvesAreMeasured() {
        // stage 5 of the free-grid cities: on land every highway lost is lost to a curve tighter than MIN_CURVE_RADIUS
        // (the terrains of a seed give the same cities and links, so one land terrain over many seeds). Each end of
        // such a link is classed: on the side of its city that faces the other city best, or not because that side has
        // no entrance (Layout gave it none), or not because another highway of the city took the entrances of that side.
        // Then the link is drawn again from entrances of the best sides (every pair tried): the links that would pass
        // the curve check (an upper bound: the other checks, cities and terrain, are not run), and whether the link lost
        // splits the network (its two cities in groups no kept highway joins).
        int seeds = 30;
        int links = 0;
        int kept = 0;
        int curve = 0;
        int other = 0;
        int[] ends = new int[3]; // 0 on its best side, 1 that side without entrance, 2 that side's entrances taken
        int bothBest = 0;
        int recoverable = 0;
        int freeRecoverable = 0;
        int swapRecoverable = 0;
        int splits = 0;
        List<Double> chords = new ArrayList<>();
        List<Double> offsets = new ArrayList<>();
        int[] entrances = new int[City.EXITS + 1];
        for (int n = 0; n < seeds; n++) {
            long seed = Hash.of(0x53544735L, n, 0); // "STG5"
            WorldPlan p = plan(seed, TestTerrain.Kind.FLAT);
            List<City> cities = allCities(p);
            for (City c : cities) {
                entrances[c.exits().size()]++;
            }
            Map<Long, Long> group = new HashMap<>();
            List<City[]> lost = new ArrayList<>();
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (City a : cities) {
                for (City b : p.links(a)) {
                    long key = a.id < b.id ? a.id * 31 + b.id : b.id * 31 + a.id;
                    if (!seen.add(key)) {
                        continue;
                    }
                    links++;
                    group.putIfAbsent(a.id, a.id);
                    group.putIfAbsent(b.id, b.id);
                    Highway h = p.candidate(a, b);
                    if (h != null && p.isFinal(h)) {
                        kept++;
                        union(group, a.id, b.id);
                    } else if (p.rejection(a, b).startsWith("curve too tight")) {
                        curve++;
                        lost.add(new City[]{a, b});
                    } else {
                        other++;
                    }
                }
            }
            for (City[] pair : lost) {
                City a = pair[0];
                City b = pair[1];
                if (find(group, a.id) != find(group, b.id)) {
                    splits++;
                }
                List<List<City.Exit>> tries = new ArrayList<>();
                int best = 0;
                for (City[] end : new City[][]{{a, b}, {b, a}}) {
                    City c = end[0];
                    City o = end[1];
                    City.Exit used = p.exit(c, o);
                    int side = bestSide(c, o.cx - c.cx, o.cz - c.cz);
                    List<City.Exit> onSide = c.exits().stream().filter(e -> e.dir() == side).toList();
                    int kind = used.dir() == side ? 0 : onSide.isEmpty() ? 1 : 2;
                    ends[kind]++;
                    best += kind == 0 ? 1 : 0;
                    tries.add(onSide.isEmpty() ? List.of(used) : onSide);
                }
                if (best == 2) {
                    bothBest++;
                    City.Exit ea = p.exit(a, b);
                    double[] pa = a.exitWorld(ea);
                    double[] pb = b.exitWorld(p.exit(b, a));
                    double[] d = a.exitDirection(ea);
                    double dx = pb[0] - pa[0];
                    double dz = pb[1] - pa[1];
                    chords.add(Math.hypot(dx, dz));
                    offsets.add(Math.abs(d[0] * dz - d[1] * dx));
                }
                boolean passes = false;
                for (City.Exit ea : tries.get(0)) {
                    for (City.Exit eb : tries.get(1)) {
                        passes |= Highway.create(a, ea, b, eb, 0).minCurveRadius() >= Params.MIN_CURVE_RADIUS;
                    }
                }
                recoverable += passes ? 1 : 0;
                // the entrances of each city that no other highway of it uses (its own included): a pair that passes
                List<List<City.Exit>> free = new ArrayList<>();
                for (City[] end : new City[][]{{a, b}, {b, a}}) {
                    City c = end[0];
                    List<City.Exit> mine = new ArrayList<>(c.exits());
                    for (City o : p.links(c)) {
                        City.Exit e = p.exit(c, o);
                        if (o != end[1] && e != null) {
                            mine.remove(e);
                        }
                    }
                    free.add(mine);
                }
                boolean freePasses = false;
                for (City.Exit ea : free.get(0)) {
                    for (City.Exit eb : free.get(1)) {
                        freePasses |= Highway.create(a, ea, b, eb, 0).minCurveRadius() >= Params.MIN_CURVE_RADIUS;
                    }
                }
                freeRecoverable += freePasses ? 1 : 0;
                // swapped: at each end whose best side another highway of the city took, the two highways trade their
                // entrances there; the lost link and every highway that gave its entrance must pass the curve
                City.Exit[] mineEx = {p.exit(a, b), p.exit(b, a)};
                boolean swapPasses = true;
                City[][] endsOf = {{a, b}, {b, a}};
                for (int k = 0; k < 2; k++) {
                    City c = endsOf[k][0];
                    City o = endsOf[k][1];
                    int side = bestSide(c, o.cx - c.cx, o.cz - c.cz);
                    if (p.exit(c, o).dir() == side) {
                        continue;
                    }
                    City owner = null;
                    for (City q : p.links(c)) {
                        City.Exit e = p.exit(c, q);
                        if (q != o && e != null && e.dir() == side) {
                            owner = q;
                        }
                    }
                    if (owner == null) {
                        swapPasses = false;
                        break;
                    }
                    City.Exit given = p.exit(c, owner);
                    City.Exit back = p.exit(owner, c);
                    swapPasses &= back != null && Highway.create(c, p.exit(c, o), owner, back, 0).minCurveRadius()
                            >= Params.MIN_CURVE_RADIUS;
                    mineEx[k] = given;
                }
                swapPasses &= Highway.create(a, mineEx[0], b, mineEx[1], 0).minCurveRadius() >= Params.MIN_CURVE_RADIUS;
                swapRecoverable += swapPasses ? 1 : 0;
            }
        }
        java.util.Collections.sort(chords);
        java.util.Collections.sort(offsets);
        System.out.printf("[WorldPlanTest] highway links lost (FLAT, %d seeds): %d links, %d kept (%.1f%%), %d lost to a"
                        + " tight curve (%.1f%%), %d to other checks; ends of the curve losses: %d on their best side, %d"
                        + " that side without entrance, %d that side's entrances taken; both ends on their best side %d"
                        + " (chord median %s, offset median %s); passing the curve from the best sides %d (sharing an"
                        + " entrance; upper bound), from the entrances no other highway uses %d (upper bound), trading"
                        + " entrances with the highway that took the side %d (upper bound); losses"
                        + " splitting the network %d%n", seeds, links, kept, 100.0 * kept / links, curve,
                100.0 * curve / links, other, ends[0], ends[1], ends[2], bothBest,
                chords.isEmpty() ? "-" : Math.round(chords.get(chords.size() / 2)),
                offsets.isEmpty() ? "-" : Math.round(offsets.get(offsets.size() / 2)), recoverable, freeRecoverable, swapRecoverable, splits);
        int all = java.util.Arrays.stream(entrances).sum();
        System.out.printf("[WorldPlanTest] cities by highway entrances 0-4 (FLAT, %d seeds): %s, with 4: %.1f%%%n", seeds,
                java.util.Arrays.toString(entrances), 100.0 * entrances[City.EXITS] / all);
        assertEquals(0, entrances[0], "a city without any entrance");
        assertEquals(2 * curve, ends[0] + ends[1] + ends[2]);
        assertTrue(links > 1000, "links " + links);
    }

    @Test
    void highwayNetworkIsConsistentAndWellConnected() {
        StringBuilder report = new StringBuilder();
        for (TestTerrain.Kind kind : TestTerrain.Kind.values()) {
            for (long seed : SEEDS) {
                WorldPlan p = plan(seed, kind);
                for (City a : allCities(p)) {
                    for (City b : p.neighbors(a)) {
                        assertTrue(p.neighbors(b).contains(a), "Gabriel graph is symmetric");
                    }
                }
                NetworkStats st = NetworkStats.of(p, -CELLS, -CELLS, CELLS, CELLS);
                List<Highway> finals = st.highways;
                // geometric guarantees of every kept highway
                Map<Long, Set<String>> exitsUsed = new HashMap<>();
                for (Highway h : finals) {
                    double[] pa = h.a.exitWorld(h.exitA);
                    double[] pb = h.b.exitWorld(h.exitB);
                    assertEquals(pa[0], h.x(0), 1e-9);
                    assertEquals(pa[1], h.z(0), 1e-9);
                    assertEquals(pb[0], h.x(h.length), 1e-9);
                    assertEquals(pb[1], h.z(h.length), 1e-9);
                    assertTrue(h.minCurveRadius() >= Params.MIN_CURVE_RADIUS, h + " curve radius " + h.minCurveRadius());
                    assertTrue(h.step > 0.9 && h.step < 1.1, "point spacing " + h.step);
                    assertTrue(h.length <= Params.DEFAULT.highwayMaxLength(), "too long " + h);
                    // one highway per crossing (a corner has two exits, one per direction)
                    assertTrue(exitsUsed.computeIfAbsent(h.a.id, k -> new HashSet<>()).add(h.exitA.i() + "," + h.exitA.j()),
                            "exit used twice");
                    assertTrue(exitsUsed.computeIfAbsent(h.b.id, k -> new HashSet<>()).add(h.exitB.i() + "," + h.exitB.j()),
                            "exit used twice");
                    for (Highway f : finals) {
                        if (f != h) {
                            assertFalse(WorldPlan.tooClose(h, f), h + " too close to " + f);
                        }
                    }
                }
                String line = String.format("%-9s seed %-20d %s", kind, seed, st);
                report.append(line).append('\n');
                if (seed == SEEDS[0]) {
                    try {
                        int r = (CELLS + 1) * Params.DEFAULT.cellSize();
                        PlanRender.write(PlanRender.network(p, -r, -r, r, r, 8), new File(renderDir(), "network_" + kind + ".png"));
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
                for (City c : allCities(p)) {
                    assertTrue(p.highways(c).size() <= City.EXITS, c + " has more than " + City.EXITS + " highways");
                }
                switch (kind) {
                    case FLAT, HILLS -> {
                        assertTrue(st.keptRatio() >= 0.85, kind + " keeps too few links: " + line);
                        assertTrue(st.isolatedRatio() <= 0.05, kind + " leaves too many cities alone: " + line);
                    }
                    case MOUNTAINS, RIVERS, CANYONS -> assertTrue(st.isolatedRatio() <= 0.15,
                            kind + " leaves too many cities alone: " + line);
                    default -> {
                        // islands and mixed terrain: cities across the sea stay apart, which is expected
                    }
                }
                if (kind != TestTerrain.Kind.ISLANDS) {
                    assertTrue(st.cities >= st.cells / 2, kind + " has too few cities: " + line);
                }
            }
        }
        System.out.println("[WorldPlanTest] network\n" + report);
    }

    private static long find(Map<Long, Long> p, long x) {
        while (p.get(x) != x) {
            p.put(x, p.get(p.get(x)));
            x = p.get(x);
        }
        return x;
    }

    private static void union(Map<Long, Long> p, long a, long b) {
        p.put(find(p, a), find(p, b));
    }

    private static int wildX0(List<Lot> ls) {
        return ls.get(ls.size() - 1).x0;
    }

    private static int wildZ0(List<Lot> ls) {
        return ls.get(ls.size() - 1).z0;
    }
}
