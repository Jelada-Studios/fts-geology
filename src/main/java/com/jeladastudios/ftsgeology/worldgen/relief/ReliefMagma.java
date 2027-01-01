// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The magma that rises from the lens under Yellowstone's caldera (ReliefYellowstone.magmaTop) towards the surface in a
 * few places: winding conduits, not straight pipes, each under a place the heat shows at the surface. Under the four
 * geyser basins, Old Faithful and Grand Prismatic, where the hot water's heat comes from; and under the four vents the
 * caldera's eruption will open on its ring (the preview's own, from the world's seed and the site, CalderaScene.vent),
 * which the eruption then fills with lava (CalderaAftermath's magma part).
 *
 * <p>Each conduit climbs from inside the lens, drawn in towards the caldera's middle, to under its place, wandering on
 * two slow waves either way as it goes and narrowing upwards, ragged at its edge. It stops some 26 to 40 blocks under
 * the ground (deeper than the generator's surface band, and a miner's find, not a hole into the basin). Its core is
 * still molten (lava), its body magma blocks with basalt and blackstone where it has crusted. A sill or two runs out of
 * it sideways: a sheet of magma a few blocks thick pushed in between the beds.</p>
 *
 * <p>All of it a function of the seed and the position, read only for a chunk a conduit's box reaches: no neighbour
 * reads, the same blocks on any thread. Yellowstone's worlds only (revision YELLOWSTONE).</p>
 */
public final class ReliefMagma {

    /** One conduit: its foot in the lens, its head under its place, how it wanders, how wide, and its sills. */
    record Conduit(double bx, double bz, double tx, double tz, double ax, double az, double lx, double lz, double px,
                   double pz, double radius, int stop, double head, double[] sills, long seed, int minX, int maxX,
                   int minZ, int maxZ) {}

    /**
     * The height the conduits' way starts from (inside the lens) and the lowest they reach down to (the lens's floor:
     * where the lens is thin the conduit still meets it). Each reaches under its place at its own head, the height it
     * stops at under the caldera's floor.
     */
    private static final double FOOT = -54, FOOT_LOW = -59;
    /** How deep under a column's ground a conduit stops: at least, and the most more. */
    private static final int STOP_LEAST = 26, STOP_MORE = 14;
    /** How far a sill reaches out from its conduit, blocks, at the most, and how thick it is. */
    private static final double SILL_REACH = 18, SILL_THICK = 1.6;

    private static volatile long forSeed = Long.MIN_VALUE;
    private static volatile ReliefYellowstone.Site forSite;
    private static volatile Conduit[] conduits = new Conduit[0];

    private ReliefMagma() {}

    /** The conduits of this world's Yellowstone; none without one. */
    static Conduit[] all() {
        ReliefYellowstone.Site s = ReliefYellowstone.site();
        if (s == null) return new Conduit[0];
        long seed = Relief.seed();
        if (forSeed == seed && forSite == s) return conduits;
        synchronized (ReliefMagma.class) {
            if (forSeed == seed && forSite == s) return conduits;
            conduits = build(seed, s);
            forSite = s;
            forSeed = seed;
            return conduits;
        }
    }

    /** The conduits whose box reaches a chunk; an empty array for nearly every chunk. */
    static Conduit[] near(int minX, int minZ) {
        Conduit[] all = all();
        int n = 0;
        Conduit[] out = new Conduit[all.length];
        for (Conduit c : all) {
            if (minX + 15 < c.minX() || minX > c.maxX() || minZ + 15 < c.minZ() || minZ > c.maxZ()) continue;
            out[n++] = c;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    static Conduit[] build(long seed, ReliefYellowstone.Site s) {
        java.util.List<double[]> heads = new java.util.ArrayList<>();
        // Old Faithful and Grand Prismatic, a little narrower; the basins' middles; the ring's vents, wider.
        for (int which = ReliefYellowstone.OLD_FAITHFUL; which <= ReliefYellowstone.GRAND_PRISMATIC; which++) {
            int[] p = ReliefYellowstone.spot(which);
            if (p != null) heads.add(new double[]{p[0], p[1], 2.8});
        }
        for (int b = 0; b < 4; b++) {
            int[] p = ReliefYellowstone.basinMiddle(b);
            if (p != null) heads.add(new double[]{p[0], p[1], 3.2});
        }
        float[] ring = com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.yellowstoneRing(s);
        long sceneSeed = SeedHash.hash(seed, s.x(), s.z(), 0xCA1DE7AL);
        for (int i = 0; i < 4; i++) {
            double[] v = CalderaScene.vent(sceneSeed, i, ring[0], ring[1]);
            heads.add(new double[]{s.x() + v[0], s.z() + v[1], 4.2});
        }
        Conduit[] out = new Conduit[heads.size()];
        for (int i = 0; i < out.length; i++) {
            double[] h = heads.get(i);
            long cs = SeedHash.hash(seed ^ 0x3A63DL, i, (int) h[0], (int) h[1]);
            // Its foot drawn in towards the caldera's middle, inside the lens.
            double bx = s.x() + (h[0] - s.x()) * 0.55, bz = s.z() + (h[1] - s.z()) * 0.55;
            double ax = 6 + 8 * r01(cs, 1), az = 6 + 8 * r01(cs, 2);
            double lx = 22 + 22 * r01(cs, 3), lz = 22 + 22 * r01(cs, 4);
            double px = Math.PI * 2 * r01(cs, 5), pz = Math.PI * 2 * r01(cs, 6);
            int stop = STOP_LEAST + (int) Math.floor(STOP_MORE * r01(cs, 7));
            // Under its place by the height it stops at under the caldera's floor (the floor near it, lower in its
            // valleys: the head is reached a little under where the conduit is cut off at the latest).
            double head = Math.max(FOOT + 60, ReliefYellowstone.floorY(s) - stop - 20);
            int count = 1 + (r01(cs, 8) < 0.5 ? 1 : 0);
            double[] sills = new double[count * 3];
            for (int k = 0; k < count; k++) {
                sills[k * 3] = -20 + 60 * r01(cs, 10 + k);              // its height
                sills[k * 3 + 1] = 8 + (SILL_REACH - 8) * r01(cs, 20 + k); // its reach
                sills[k * 3 + 2] = Math.PI * 2 * r01(cs, 30 + k);         // the way it leans out most
            }
            double wander = ax + az + 2 + SILL_REACH + h[2] + 2;
            int minX = (int) Math.floor(Math.min(bx, h[0]) - wander), maxX = (int) Math.ceil(Math.max(bx, h[0]) + wander);
            int minZ = (int) Math.floor(Math.min(bz, h[1]) - wander), maxZ = (int) Math.ceil(Math.max(bz, h[1]) + wander);
            out[i] = new Conduit(bx, bz, h[0], h[1], ax, az, lx, lz, px, pz, h[2], stop, head, sills, cs, minX, maxX,
                    minZ, maxZ);
        }
        return out;
    }

    /** How far up its way a height is, 0 at the foot to 1 at its head (straight up under its place over that). */
    static double along(Conduit c, double y) {
        double t = Math.max(0, Math.min(1, (y - FOOT) / (c.head() - FOOT)));
        return t * t * (3 - 2 * t);
    }

    /** The conduit's middle at a height, {x, z}: from its foot to under its place, wandering on two slow waves. */
    static double[] middle(Conduit c, double y) {
        double t = along(c, y);
        // The waves die out at the foot (in the lens) and stay on to its head.
        double sway = Math.max(0, Math.min(1, (y - FOOT) / 40.0));
        double x = c.bx() + (c.tx() - c.bx()) * t
                + sway * (c.ax() * Math.sin(y / c.lx() + c.px()) + 0.4 * c.ax() * Math.sin(y / (c.lx() * 0.37) + 2 * c.pz()));
        double z = c.bz() + (c.tz() - c.bz()) * t
                + sway * (c.az() * Math.sin(y / c.lz() + c.pz()) + 0.4 * c.az() * Math.sin(y / (c.lz() * 0.41) + 2 * c.px()));
        return new double[]{x, z};
    }

    /** The conduit's half-width at a height: narrower as it climbs, its edge ragged. */
    static double width(Conduit c, double y) {
        return c.radius() * (1 - 0.4 * along(c, y)) * (0.9 + 0.15 * Math.sin(y * 0.31 + c.px()));
    }

    /**
     * What a block is if a conduit or one of its sills takes it, or null: {@code top} the column's ground. A column's
     * blocks over its ground less the conduit's stop are never taken.
     */
    static BlockState at(Conduit[] near, int x, int y, int z, int top) {
        for (Conduit c : near) {
            if (y > top - c.stop() || y < FOOT_LOW) continue;
            double[] m = middle(c, y);
            double dx = x + 0.5 - m[0], dz = z + 0.5 - m[1];
            double d2 = dx * dx + dz * dz;
            double w = width(c, y);
            // Ragged: each two-block cell a little in or out.
            double rag = 0.8 + 0.4 * r01(SeedHash.hash(c.seed(), x >> 1, y >> 1, z >> 1), 0);
            double reach = w * rag;
            if (d2 <= reach * reach) {
                return d2 <= (w * 0.42) * (w * 0.42) ? Blocks.LAVA.defaultBlockState() : rock(c, x, y, z);
            }
            BlockState sill = sill(c, x, y, z, dx, dz, d2);
            if (sill != null) return sill;
        }
        return null;
    }

    /** A sill's block here, or null: a sheet out from the conduit at its height, ragged at its rim and leaning a little. */
    private static BlockState sill(Conduit c, int x, int y, int z, double dx, double dz, double d2) {
        double[] s = c.sills();
        for (int k = 0; k < s.length; k += 3) {
            double reach = s[k + 1];
            if (d2 > reach * reach) continue;
            double d = Math.sqrt(d2);
            // Its middle height sags a block or two as it runs out on its way; it thins to its rim.
            double a = Math.atan2(dz, dx) - s[k + 2];
            double rim = reach * (0.6 + 0.4 * Math.cos(a)) * (0.85 + 0.3 * r01(SeedHash.hash(c.seed(), x >> 2, k, z >> 2), 1));
            if (d > rim) continue;
            double mid = s[k] - 1.5 * d / reach;
            double thick = SILL_THICK * (1 - 0.5 * d / Math.max(1, rim));
            if (Math.abs(y + 0.5 - mid) > thick) continue;
            return rock(c, x, y, z);
        }
        return null;
    }

    private static BlockState rock(Conduit c, int x, int y, int z) {
        double r = r01(SeedHash.hash(c.seed() ^ 0x5EEDL, x, y, z), 0);
        if (r < 0.7) return Blocks.MAGMA_BLOCK.defaultBlockState();
        if (r < 0.9) return Blocks.BASALT.defaultBlockState();
        return Blocks.BLACKSTONE.defaultBlockState();
    }

    private static double r01(long seed, int k) {
        return SeedHash.rand01(SeedHash.hash(seed, k, 0, 0x3A63EL));
    }
}
