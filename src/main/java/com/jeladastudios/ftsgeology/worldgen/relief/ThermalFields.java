// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

/**
 * The relief world's geothermal fields (THERMAL_FIELDS): where the hot ground over an arc, a plume or a ridge reaches
 * the surface. Before, all of an arc's kernel over a third of its heat was one basin floor, white from side to side
 * for kilometres; in the Taupo zone, some three hundred kilometres of the same kind of ground, there are a little over
 * twenty fields, each a few kilometres across and ten to fifteen apart, with farms and forest between them.
 *
 * <p>One field to a cell of {@link #CELL} blocks at the most, every other row of cells shifted by half of one: of a few
 * hashed places near the cell's middle the flattest dry one with heat enough under it. A field reaches two hundred to
 * five hundred blocks across, longer one way than the other, its edge drawn in and out by noise and ground left alone
 * inside it here and there. None reaches further than {@link #SPILL} blocks out of its own cell, so most columns ask one
 * cell only, and all of it follows from the seed: no block, no chunk and no order of asking comes into it.</p>
 *
 * <p>The heat under the ground is what it was ({@link com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability#boundaryHeat});
 * this says where it comes up. Along a continental rift the fields lie on the crack ({@link ReliefGround#axisHeat}), and
 * Yellowstone keeps its own basins: on its swell the old rule holds.</p>
 */
public final class ThermalFields {

    private ThermalFields() {}

    /** One field to a square this many blocks across, at the most. */
    public static final double CELL = 1600.0;
    /** How far off its cell's middle a field may lie, as a share of the cell. */
    static final double JITTER = 0.26;
    /** A field's nominal radius, blocks; its floor shows out to some nine tenths of it. */
    static final double R_MIN = 125.0, R_MAX = 245.0;
    /** The most a field is longer than it is wide. */
    static final double STRETCH = 1.8;
    /** How far out of its own cell a field may reach, blocks. */
    static final double SPILL = R_MAX * Math.sqrt(STRETCH) * 1.5 + JITTER * CELL - CELL / 2;
    /** Places of a cell tried. */
    private static final int TRIES = 8;
    /** The heat a boundary's field needs under its middle, and a plume's strength there. */
    static final double HEAT = 0.30, PLUME = 0.12;
    /** The least height of a field's middle over the sea, metres. */
    private static final double DRY = 25.0;
    /** The depth from which a column is in a field: the basin's floor starts to show there. */
    public static final double EDGE = 0.30;
    /** The depth from which a field is the geothermal basin's biome. */
    public static final double BIOME = 0.45;

    private static final long SALT = 0x6E0F1E1D5A17L, EDGE_SALT = 0x7F13L, FINE_SALT = 0x7F14L, ISLE_SALT = 0x7F15L;

    /** A field: its middle, its nominal radius, how long it is one way and which way that lies. */
    public record Field(double x, double z, double r, double stretch, double cos, double sin) {}

    private record Held(long seed, Field field) {}

    private static final ColumnCache<Held> CELLS = new ColumnCache<>(12);

    public static void clear() {
        CELLS.clear();
    }

    /** Whether the world has them (THERMAL_FIELDS, the relief world only). */
    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.THERMAL_FIELDS) && Relief.active();
    }

    /** Whether they rule at a column: not on Yellowstone's swell, which keeps the basins it had. */
    public static boolean on(int x, int z) {
        return on() && ReliefYellowstone.climateWeight(x, z) <= 0.0;
    }

    /** How deep in a field a column lies, 0 outside one, 1 in its middle. Only where {@link #on(int, int)}. */
    public static double depth(int x, int z) {
        // The column's own cell, and those whose fields could spill over to it; no two fields come near each other.
        double best = 0.0;
        for (int cz = (int) Math.floor((z - SPILL) / CELL); cz <= (int) Math.floor((z + SPILL) / CELL); cz++) {
            double s = x - shift(cz);
            for (int cx = (int) Math.floor((s - SPILL) / CELL); cx <= (int) Math.floor((s + SPILL) / CELL); cx++) {
                Field f = field(cx, cz);
                if (f != null) best = Math.max(best, shape(Relief.seed(), f, x, z));
            }
        }
        return best;
    }

    /** Whether any field may reach a box, for a far view's tile or a chunk: no column of it is in one otherwise. */
    public static boolean near(int x0, int z0, int x1, int z1) {
        for (int cz = (int) Math.floor((z0 - SPILL) / CELL); cz <= (int) Math.floor((z1 + SPILL) / CELL); cz++) {
            double s = shift(cz);
            for (int cx = (int) Math.floor((x0 - s - SPILL) / CELL); cx <= (int) Math.floor((x1 - s + SPILL) / CELL); cx++) {
                Field f = field(cx, cz);
                if (f == null) continue;
                double dx = Math.max(0.0, Math.max(x0 - f.x, f.x - x1)), dz = Math.max(0.0, Math.max(z0 - f.z, f.z - z1));
                if (Math.hypot(dx, dz) <= reach(f)) return true;
            }
        }
        return false;
    }

    private static double shift(int cz) {
        return (cz & 1) == 0 ? 0.0 : CELL * 0.5;
    }

    /** How far from its middle a field can reach at the furthest, blocks. */
    static double reach(Field f) {
        return f.r * Math.sqrt(f.stretch) * 1.5;
    }

    /** A cell's field, or null where it has none. */
    public static Field field(int cx, int cz) {
        long seed = Relief.seed(), key = ColumnCache.key(cx, cz);
        Held h = CELLS.get(key);
        if (h != null && h.seed == seed) return h.field;
        Field best = null;
        double most = -1.0;
        for (int i = 0; i < TRIES; i++) {
            Field f = candidate(seed, cx, cz, i);
            double fit = fit(seed, (int) f.x, (int) f.z);
            if (fit > most) {
                most = fit;
                best = f;
            }
        }
        if (most < 0.0) best = null;
        CELLS.put(key, new Held(seed, best));
        return best;
    }

    /** The {@code i}th place tried for a cell's field: its own place, the cell's one size and lie. */
    static Field candidate(long seed, int cx, int cz, int i) {
        long h = SeedHash.hash(seed, cx, cz, SALT);
        double r = R_MIN + (R_MAX - R_MIN) * SeedHash.rand01(SeedHash.mix(h ^ 1));
        double stretch = 1.0 + (STRETCH - 1.0) * SeedHash.rand01(SeedHash.mix(h ^ 2));
        double turn = Math.PI * SeedHash.rand01(SeedHash.mix(h ^ 3));
        double jx = SeedHash.rand01(SeedHash.mix(h ^ (16 + 2 * i))) * 2.0 - 1.0;
        double jz = SeedHash.rand01(SeedHash.mix(h ^ (17 + 2 * i))) * 2.0 - 1.0;
        return new Field((cx + 0.5 + JITTER * jx) * CELL + shift(cz), (cz + 0.5 + JITTER * jz) * CELL, r, stretch,
                Math.cos(turn), Math.sin(turn));
    }

    /**
     * How well a place takes a field: -1 with no heat under it, in the sea, in a continental rift (whose fields lie on
     * its crack) or by Yellowstone; else more the flatter its country, springs coming up in the valleys and on the
     * plains at a mountain's foot. Read off the broad land with nothing built on it, the same on every thread.
     */
    private static double fit(long seed, int x, int z) {
        GeologyParams p = Relief.params();
        PlateSample rift = LargeForm.riftAt(seed, p, x, z);
        if (rift != null && LargeForm.riftEnd(rift) > 0.0) return -1.0;
        if (heat(seed, p, x, z) < HEAT && HotspotMap.plumeStrength(seed, x, z, GeologyParams.current()) <= PLUME) return -1.0;
        if (ReliefYellowstone.climateNear(x, z, 400.0)) return -1.0;
        double[][] s = SCRATCH.get();
        double m = ReliefGround.siteMetres(seed, p, x, z, s[0], s[1]);
        if (m < DRY) return -1.0;
        return s[1][ReliefGround.FLAT] + 0.7 * s[1][ReliefGround.ROLLING] + 0.3 * s[1][ReliefGround.HILLS];
    }

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]});

    /** The boundary's heat at a place, as GeothermalSuitability.boundaryHeat has it off a continental rift. */
    private static double heat(long seed, GeologyParams p, int x, int z) {
        double arc = LargeForm.arcAt(seed, p, x, z);
        if (arc >= HEAT) return arc;
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.TectonicMap.sampleSeededEdges(seed, x, z, p).first();
        return s.faultType() == FaultType.DIVERGENT && s.plateKind().isOceanic() && s.neighbourKind().isOceanic() ? s.stress() : 0.0;
    }

    /** A field's depth at a column: how far out it lies, the edge ragged at two scales, less the ground left alone in it. */
    static double shape(long seed, Field f, int x, int z) {
        double dx = x - f.x, dz = z - f.z;
        double u = (dx * f.cos + dz * f.sin) / Math.sqrt(f.stretch), v = (dz * f.cos - dx * f.sin) * Math.sqrt(f.stretch);
        double d = Math.hypot(u, v) / f.r;
        if (d >= 1.5) return 0.0;
        d += 0.42 * clip(Simplex.fbm(seed ^ EDGE_SALT, x, z, 150, 2, 0.5)) + 0.10 * clip(Simplex.fbm(seed ^ FINE_SALT, x, z, 26, 2, 0.5));
        double depth = 1.0 - ReliefGround.smooth((d - 0.38) / 0.72);
        if (depth <= 0.0) return 0.0;
        double isle = Simplex.fbm(seed ^ ISLE_SALT, x, z, 58, 2, 0.5);
        return depth * (1.0 - 0.8 * ReliefGround.smooth((isle - 0.22) / 0.22));
    }

    private static double clip(double n) {
        return Math.max(-0.76, Math.min(0.76, n));
    }
}
