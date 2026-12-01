package com.abandonedmoderncity.core;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.function.Consumer;

/**
 * The groups of loose blocks (natural decoration: leaves, logs, vines, plants...) that touch nothing holding them, the
 * search behind {@code gen/Floating}, on cells given as {@link #AIR}, {@link #LOOSE} or {@link #HOLDS} (no game classes,
 * so it is unit tested).
 *
 * <p>Loose blocks join by a face, an edge or a corner. A group <b>stands</b> when one of its blocks touches a cell that
 * holds (any other block, a block the plan places), when it reaches the top or bottom of the bounds, or when it reaches
 * past their sides into a cell that {@link Outside} says may hold: what lies beyond the bounds is not read, but the plan
 * knows the columns it clears (a street on the ground, a lot), where above the surface only air or what the plan places
 * can be, so a crown that leans past the bounds over such columns does not stand on them. A group that does not stand
 * floats.
 */
public final class LooseGroups {
    private LooseGroups() {
    }

    public static final int AIR = 0;
    public static final int LOOSE = 1;
    public static final int HOLDS = 2;

    /** A group larger than this is taken as standing (a whole forest canopy is never floating). */
    public static final int MAX_GROUP = 20_000;

    /** What a cell inside the bounds is: {@link #AIR}, {@link #LOOSE} or {@link #HOLDS}. */
    public interface Cells {
        int at(int x, int y, int z);
    }

    /** Whether a cell past the sides of the bounds may hold a group (it is not read). */
    public interface Outside {
        boolean mayHold(int x, int y, int z);
    }

    private static final byte STANDS = 1;
    private static final byte FLOATS = 2;

    /** A position packed in a long (x and z 26 bits, y 12 bits). */
    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    /**
     * The floating groups reached from the loose cells in {@code seeds} ({@link #pack}ed), inside x0..x1, z0..z1,
     * y0..y1. Each floating group is given to {@code out} once, as its positions. {@code state} remembers what was
     * decided, so the same group is not walked twice when it is seeded again (pass the same map to later calls with the
     * same bounds, or a new one).
     */
    public static void find(LongArrayList seeds, Cells cells, Outside outside, int x0, int z0, int x1, int z1, int y0,
                            int y1, Long2ByteOpenHashMap state, Consumer<LongArrayList> out) {
        LongArrayList group = new LongArrayList();
        LongArrayList queue = new LongArrayList();
        for (int s = 0; s < seeds.size(); s++) {
            long seed = seeds.getLong(s);
            if (state.containsKey(seed)) {
                continue;
            }
            int sx = x(seed);
            int sy = y(seed);
            int sz = z(seed);
            if (sx < x0 || sx > x1 || sz < z0 || sz > z1 || sy < y0 || sy > y1 || cells.at(sx, sy, sz) != LOOSE) {
                continue;
            }
            group.clear();
            queue.clear();
            queue.add(seed);
            state.put(seed, FLOATS);
            boolean stands = false;
            for (int q = 0; q < queue.size() && !stands; q++) {
                long p = queue.getLong(q);
                group.add(p);
                int px = x(p);
                int py = y(p);
                int pz = z(p);
                for (int dy = -1; dy <= 1 && !stands; dy++) {
                    for (int dz = -1; dz <= 1 && !stands; dz++) {
                        for (int dx = -1; dx <= 1 && !stands; dx++) {
                            if (dx == 0 && dy == 0 && dz == 0) {
                                continue;
                            }
                            int nx = px + dx;
                            int ny = py + dy;
                            int nz = pz + dz;
                            if (ny < y0 || ny > y1) {
                                stands = true;
                                break;
                            }
                            if (nx < x0 || nx > x1 || nz < z0 || nz > z1) {
                                // beyond what can be read: it may stand there, unless the plan clears that cell
                                if (outside.mayHold(nx, ny, nz)) {
                                    stands = true;
                                    break;
                                }
                                continue;
                            }
                            long n = pack(nx, ny, nz);
                            byte known = state.get(n);
                            if (known == STANDS) {
                                stands = true;
                                break;
                            }
                            if (known == FLOATS) {
                                continue;
                            }
                            int c = cells.at(nx, ny, nz);
                            if (c == AIR) {
                                continue;
                            }
                            if (c == HOLDS) {
                                stands = true;
                                break;
                            }
                            state.put(n, FLOATS);
                            queue.add(n);
                        }
                    }
                }
                if (queue.size() > MAX_GROUP) {
                    stands = true;
                }
            }
            if (stands) {
                // the whole walked part (and what was queued) stands with it
                for (int q = 0; q < queue.size(); q++) {
                    state.put(queue.getLong(q), STANDS);
                }
            } else {
                out.accept(new LongArrayList(group));
            }
        }
    }
}
