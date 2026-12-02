package com.abandonedmoderncity.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What stands in the blocks of a {@link City}: the ring of structures against the sidewalks of every block (drawn for
 * the whole city at once under the limits per city of {@link Structures#LIMITS}), its mandatory structures
 * ({@link #MANDATORY}), whether it may
 * have the special structure, the park in a corner of some blocks and the nature that takes over the rest. Pure
 * functions of the city's seed; the lots of each block are cached by {@link City#lots}.
 */
public final class CityRings {
    private final City city;

    CityRings(City city) {
        this.city = city;
    }

    /** The lots of block (bi, bj) of the city (cached by {@link City#lots}). */
    List<Lot> computeLots(int bi, int bj) {
        int[] r = freeRect(bi, bj);
        return blockLots(bi, bj, r[0], r[1], r[2], r[3]);
    }

    /**
     * Free rectangle {x0, z0, x1, z1} of block (bi, bj): the ground between its four sidewalks; for the anchor of a
     * fused pair, that of both blocks and the strip of the street cut between them.
     */
    private int[] freeRect(int bi, int bj) {
        double hw = Params.STREET_HW;
        int p = city.shape.partner(bi, bj);
        int x0 = (int) Math.round(city.U(bi) + hw);
        int x1 = (int) Math.round(city.U(p == CityShape.EAST ? bi + 2 : bi + 1) - hw - 1);
        int z0 = (int) Math.round(city.V(bj) + hw);
        int z1 = (int) Math.round(city.V(p == CityShape.SOUTH ? bj + 2 : bj + 1) - hw - 1);
        return new int[]{x0, z0, x1, z1};
    }

    /** Size of the park of a park block, along the block's long and short sides. */
    public static final int PARK_LONG = 110;
    public static final int PARK_SHORT = 64;

    /** The park of a park block, in a corner of its free rectangle f drawn from rs: {x0, z0, x1, z1}. */
    static int[] parkRect(int[] f, long rs) {
        int w = f[2] - f[0] + 1;
        int h = f[3] - f[1] + 1;
        int pw = Math.min(w, w >= h ? PARK_LONG : PARK_SHORT);
        int ph = Math.min(h, w >= h ? PARK_SHORT : PARK_LONG);
        int corner = Hash.range(Hash.next(rs, 4), 0, 3);
        int x0 = (corner & 1) == 0 ? f[0] : f[2] - pw + 1;
        int z0 = (corner & 2) == 0 ? f[1] : f[3] - ph + 1;
        return new int[]{x0, z0, x0 + pw - 1, z0 + ph - 1};
    }

    /**
     * Whether block (bi, bj) has a park (in one of its corners): {@link #PARK_BLOCK_CHANCE} for a block, 1 - (1 -
     * PARK_BLOCK_CHANCE)^2 for a fused pair (as if each of its two blocks had drawn).
     */
    private boolean parkBlock(int bi, int bj) {
        int cells = city.shape.partner(bi, bj) == CityShape.NONE ? 1 : 2;
        return Hash.unit(Hash.of(city.seed, 0x52494E47L, bi, bj)) < 1 - Math.pow(1 - PARK_BLOCK_CHANCE, cells);
    }

    /** The rings of structures of all the blocks of the city, keyed by {@link Cache#key} of the block (lazy). */
    private volatile Map<Long, List<Lot>> rings;

    /**
     * Rings of the whole city at once, block by block in a fixed order (north to south, west to east; a fused pair once,
     * by its anchor, over the rectangle of both), so that the
     * spawn limits per city ({@link Structures#LIMITS}) hold whatever block is asked for first. A city that does not
     * draw {@link #SPECIAL_CHANCE} starts with the {@code special} group full: none of it is ever drawn there. Every
     * city has its mandatory structures ({@link #mandatory}): they count in their group from the start, so the rings
     * draw more of it only up to its limit, and they are placed first in their reserved rows.
     */
    private Map<Long, List<Lot>> rings() {
        Map<Long, List<Lot>> r = rings;
        if (r != null) {
            return r;
        }
        synchronized (this) {
            if (rings == null) {
                City.Layout L = city.layout();
                List<long[]> blocks = new ArrayList<>();
                for (int bj = -L.n; bj <= L.n; bj++) {
                    for (int bi = -L.n; bi <= L.n; bi++) {
                        if (L.shape.isAnchor(bi, bj)) {
                            blocks.add(new long[]{bi, bj});
                        }
                    }
                }
                Ring.Forced[] reserved = mandatory(blocks.size());
                Map<Long, List<Lot>> out = new HashMap<>();
                // a reserved structure still due after the last block (no row of its block had room for it): the city
                // is drawn again with it first in the first row of its block, then of the next block
                for (int attempt = 0; attempt <= 2 * blocks.size(); attempt++) {
                    Map<String, Integer> used = new HashMap<>();
                    if (!allowsSpecial()) {
                        used.put("special", Structures.LIMITS.get("special"));
                    }
                    // the reserved structures count in their group: the rings draw more of it only up to its limit
                    for (String group : MANDATORY) {
                        used.merge(group, 1, Integer::sum);
                    }
                    ArrayDeque<Ring.Forced> due = new ArrayDeque<>();
                    for (Ring.Forced g : reserved) {
                        g.reset();
                    }
                    out = new HashMap<>();
                    for (int b = 0; b < blocks.size(); b++) {
                        int bi = (int) blocks.get(b)[0];
                        int bj = (int) blocks.get(b)[1];
                        for (Ring.Forced g : reserved) {
                            if (g.block == b) {
                                due.add(g);
                            }
                        }
                        int[] f = freeRect(bi, bj);
                        long rs = Hash.of(city.seed, 0x52494E47L, bi, bj);
                        int[] park = parkBlock(bi, bj) ? parkRect(f, rs) : null;
                        boolean large = (long) (f[2] - f[0] + 1) * (f[3] - f[1] + 1) >= LARGE_BLOCK_AREA;
                        out.put(Cache.key(bi, bj),
                                Ring.lots(f[0], f[1], f[2], f[3], Hash.next(rs, 2), used, park, due, large));
                    }
                    if (due.isEmpty()) {
                        break;
                    }
                    for (Ring.Forced g : due) {
                        if (g.planRow == 0 && g.planSlot == 0) {
                            g.block = (g.block + 1) % blocks.size();
                        }
                        g.planRow = 0;
                        g.planSlot = 0;
                    }
                }
                rings = Map.copyOf(out);
            }
            return rings;
        }
    }

    /**
     * Share of the cities that may have a structure of the {@code special} category (the ramp building), for ~1 city
     * in 10 with it. It only fits some rows, so a city that may have it gets it ~27% of the time:
     * over 2,838 distinct cities of 50 world seeds, 39.0% may have it and 10.5% have it (the cities of the tests, 170
     * distinct ones, 11.2%; 22.7% there before this draw). Only the cities that had it change: those that do not draw
     * it get other structures there. More special structures would raise the share: measure again and adjust.
     */
    public static final double SPECIAL_CHANCE = 0.40;

    /**
     * The structures every city has, by group, reserved before its rings (one entry each): 2 gas stations, 2 pharmacies,
     * 2 car workshops and the police station. The rings may draw more of them, up to {@link Structures#LIMITS}.
     */
    static final String[] MANDATORY = {"gas_station", "gas_station", "pharmacy", "pharmacy", "workshop", "workshop",
            "police_station"};

    /**
     * The mandatory structures of this city ({@link #MANDATORY}): for each, a model of its group and a color drawn, and
     * its block, the blocks taken in turn from a drawn one (so the two of a group stand in different blocks: a city has
     * 2 or more), as the first structure of the first row with room in it (a block takes them one a row, in
     * order, and draws no structure of their model while they are due). One that does not fit there goes on to the next row (or block; one still due after the last block is
     * moved to the first place of its block, then of the next, and the city drawn again: {@code rings}):
     * {@code WorldPlanTest} checks that every city gets them all.
     */
    private Ring.Forced[] mandatory(int blocks) {
        if (blocks == 0) {
            return new Ring.Forced[0];
        }
        long h = Hash.of(city.seed, 0x4D414E44L, 0); // "MAND"
        int start = Hash.range(Hash.next(h, 1), 0, blocks - 1);
        Ring.Forced[] out = new Ring.Forced[MANDATORY.length];
        for (int i = 0; i < MANDATORY.length; i++) {
            long g = Hash.next(h, 10 + i);
            String group = MANDATORY[i];
            List<List<Structures.Def>> models = Structures.MODELS.stream()
                    .filter(m -> group.equals(m.get(0).group())).toList();
            List<Structures.Def> colors = models.get(Hash.range(Hash.next(g, 1), 0, models.size() - 1));
            Structures.Def def = colors.get(Hash.range(Hash.next(g, 2), 0, colors.size() - 1));
            out[i] = new Ring.Forced(def, (start + i) % blocks, 0, 0);
        }
        return out;
    }

    /**
     * Smallest free ground of a block that may hold a special structure: 65% of a full block of 180 x 120 (14,040). In
     * the sizes of 70, 85 and 100% the blocks of 126 x 84, 126 x 102 and 153 x 84 are smaller; a fused pair is never.
     */
    public static final int LARGE_BLOCK_AREA = Params.BLOCK_LONG_RUN * Params.BLOCK_SHORT_RUN * 65 / 100;

    /** Whether this city may have a structure of the {@code special} category ({@link #SPECIAL_CHANCE}). */
    public boolean allowsSpecial() {
        return Hash.unit(Hash.of(city.seed, 0x5350434CL, 0)) < SPECIAL_CHANCE;
    }

    /** Share of the city blocks with a park in a corner (grass, trees, paths, the fountain). */
    public static final double PARK_BLOCK_CHANCE = 0.125;
    /**
     * The lots of block (bi, bj), inside its free rectangle x0..x1, z0..z1 (whose outline touches the sidewalks): a ring of structures against the sidewalks ({@link Ring}, drawn at random
     * under the per-city limits of {@link Structures#LIMITS}); some blocks have a park of {@link #PARK_LONG} x
     * {@link #PARK_SHORT} in a corner, the structures then only along the two other streets; the rest is left to
     * nature ({@link Wild}).
     */
    private List<Lot> blockLots(int bi, int bj, int x0, int z0, int x1, int z1) {
        long rs = Hash.of(city.seed, 0x52494E47L, bi, bj);
        List<Lot> ring = rings().getOrDefault(Cache.key(bi, bj), List.of());
        List<Lot> out = new ArrayList<>(ring);
        if (parkBlock(bi, bj)) {
            // the park in a corner of the block, the structures along the two other streets
            int[] p = parkRect(new int[]{x0, z0, x1, z1}, rs);
            out.add(Lot.park(p[0], p[1], p[2], p[3], Hash.next(rs, 1)));
        }
        // the rest of the block is left to nature (listed last: the structures and the park win where they stand)
        List<Lot> obstacles = List.copyOf(out);
        out.add(Lot.wild(x0, z0, x1, z1, Hash.next(rs, 3), obstacles));
        return List.copyOf(out);
    }
}
