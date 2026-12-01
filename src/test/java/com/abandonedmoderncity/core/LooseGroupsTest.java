package com.abandonedmoderncity.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The search for floating vegetation ({@link LooseGroups}, behind {@code gen/Floating}) on small synthetic worlds: a
 * crown left in the air when the hill under it was cut to a city street (seed 3478477863671517581, stage 3 of the
 * free-grid cities: 315 blocks of dark oak 49 above a street) leans past the bounds a chunk may read; past them the
 * old rule took every cell for a support, so the crown stood and was never looked at again.
 */
class LooseGroupsTest {
    /** Bounds the search may read (as the 3 x 3 chunks of a chunk being built): x and z 0..47, y 0..127. */
    static final int X0 = 0;
    static final int Z0 = 0;
    static final int X1 = 47;
    static final int Z1 = 47;
    static final int Y0 = 0;
    static final int Y1 = 127;

    /** A world of loose and holding cells, air elsewhere. */
    static final class World implements LooseGroups.Cells {
        final Set<Long> loose = new HashSet<>();
        final Set<Long> holds = new HashSet<>();

        @Override
        public int at(int x, int y, int z) {
            long p = LooseGroups.pack(x, y, z);
            return holds.contains(p) ? LooseGroups.HOLDS : loose.contains(p) ? LooseGroups.LOOSE : LooseGroups.AIR;
        }

        /** A crown of leaves: a box x0..x1, y0..y1, z0..z1, all loose. */
        void crown(int x0, int x1, int y0, int y1, int z0, int z1) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) {
                        loose.add(LooseGroups.pack(x, y, z));
                    }
                }
            }
        }
    }

    private static List<LongArrayList> floating(World w, LooseGroups.Outside outside, long seed) {
        LongArrayList seeds = new LongArrayList();
        seeds.add(seed);
        List<LongArrayList> out = new ArrayList<>();
        LooseGroups.find(seeds, w, outside, X0, Z0, X1, Z1, Y0, Y1, new Long2ByteOpenHashMap(), out::add);
        return out;
    }

    @Test
    void positionsPackAndUnpack() {
        for (int[] p : new int[][]{{0, 0, 0}, {-1, -64, -1}, {30_000_000, 319, -30_000_000}, {-2864, 95, 362}}) {
            long k = LooseGroups.pack(p[0], p[1], p[2]);
            assertEquals(p[0], LooseGroups.x(k));
            assertEquals(p[1], LooseGroups.y(k));
            assertEquals(p[2], LooseGroups.z(k));
        }
    }

    @Test
    void aCrownInTheAirFloatsAndOneOnItsTrunkStands() {
        World w = new World();
        w.crown(10, 20, 80, 84, 10, 20);
        List<LongArrayList> out = floating(w, (x, y, z) -> true, LooseGroups.pack(15, 80, 15));
        assertEquals(1, out.size());
        assertEquals(11 * 11 * 5, out.get(0).size());
        // a trunk down to the ground holds it
        for (int y = 64; y < 80; y++) {
            w.loose.add(LooseGroups.pack(15, y, 15));
        }
        w.holds.add(LooseGroups.pack(15, 63, 15));
        assertTrue(floating(w, (x, y, z) -> true, LooseGroups.pack(15, 80, 15)).isEmpty());
    }

    @Test
    void aCrownLeaningPastTheBoundsOverClearedColumnsFloats() {
        // the crown crosses the east side of the bounds (x 40..55); its trunk and the hill under it were cut
        World w = new World();
        w.crown(40, 55, 120 - 4, 120, 20, 30);
        long seed = LooseGroups.pack(42, 116, 25);
        // the old rule: past the bounds anything may hold, so the crown stands and stays in the air
        assertTrue(floating(w, (x, y, z) -> true, seed).isEmpty());
        // past the bounds the plan clears the columns (a street on the ground, a lot): the crown floats, and only what
        // lies inside the bounds is given (the chunk built there takes the rest)
        List<LongArrayList> out = floating(w, (x, y, z) -> false, seed);
        assertEquals(1, out.size());
        assertEquals(8 * 11 * 5, out.get(0).size());
        for (int k = 0; k < out.get(0).size(); k++) {
            assertTrue(LooseGroups.x(out.get(0).getLong(k)) <= X1);
        }
    }

    @Test
    void aCrownLeaningPastTheBoundsOverItsStandingTrunkStands() {
        // past the bounds, a column the plan does not clear (natural ground, a slope kept): the trunk there may hold it
        World w = new World();
        w.crown(40, 55, 116, 120, 20, 30);
        LooseGroups.Outside trunkBeyond = (x, y, z) -> x == X1 + 1 && z == 25;
        assertTrue(floating(w, trunkBeyond, LooseGroups.pack(42, 116, 25)).isEmpty());
        // over cleared columns but touching the top of the bounds (the build height): it stands
        World t = new World();
        t.crown(40, 55, 125, Y1, 20, 30);
        assertTrue(floating(t, (x, y, z) -> false, LooseGroups.pack(42, 125, 25)).isEmpty());
    }

    @Test
    void aGroupIsWalkedOnceAndSeedsOutsideOrNotLooseAreSkipped() {
        World w = new World();
        w.crown(10, 12, 80, 81, 10, 12);
        w.holds.add(LooseGroups.pack(30, 80, 30));
        LongArrayList seeds = new LongArrayList();
        seeds.add(LooseGroups.pack(10, 80, 10));
        seeds.add(LooseGroups.pack(12, 81, 12));
        seeds.add(LooseGroups.pack(30, 80, 30));
        seeds.add(LooseGroups.pack(60, 80, 10));
        seeds.add(LooseGroups.pack(5, 5, 5));
        List<LongArrayList> out = new ArrayList<>();
        LooseGroups.find(seeds, w, (x, y, z) -> true, X0, Z0, X1, Z1, Y0, Y1, new Long2ByteOpenHashMap(), out::add);
        assertEquals(1, out.size());
        assertEquals(3 * 3 * 2, out.get(0).size());
    }
}
