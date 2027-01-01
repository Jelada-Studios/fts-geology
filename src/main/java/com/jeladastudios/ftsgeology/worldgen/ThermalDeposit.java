// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Which deposit hot water lays down at a place (worlds since {@code WorldgenRevision.SPRING_FORM} and
 * {@code BASIN_DEPOSIT}): travertine where it has come up through limestone or marble, which it dissolves on the way
 * (Pamukkale, Mammoth); silica sinter everywhere else, out of the volcanic rock (Yellowstone's basins). Read as the
 * country's rock, not a column's: the share of readings round each node of a {@link #LATTICE}-block lattice that find
 * limestone or marble under the ground, run smoothly between the nodes, so a basin and the springs in it have one deposit
 * over a whole stretch of country and where two meet the line wanders. Under TerraFirmaCraft, and where the mod lays no
 * rock sequences, always silica.
 */
public final class ThermalDeposit {

    private ThermalDeposit() {}

    /** How far apart the lattice's nodes are, blocks. */
    static final int LATTICE = 64;

    /** How far apart the nine readings round a node are, blocks. */
    static final int SPREAD = 24;

    /** How deep under the ground limestone or marble still turns the water to travertine, blocks. */
    static final int REACH = 30;

    /**
     * The share of readings with limestone or marble under them from which the country's water lays travertine. A marble
     * lens or two in a schist belt does not: read at single points, those came out as lone squares of travertine in a
     * sinter flat, their edges straight on the lattice.
     */
    static final double SHARE = 1.0 / 3.0;

    /** How much the line between the two deposits wanders off the lattice's own, as a share. */
    static final double WANDER = 0.08;

    private static final ColumnCache<Double> NODES = new ColumnCache<>(12);

    /** Whether the water here comes up through limestone or marble. */
    public static boolean travertine(ServerLevel level, int x, int z) {
        if (com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()) return false;
        if (!GeyserConfig.LITHOLOGY.get() || !com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return false;
        int lx = Math.floorDiv(x, LATTICE), lz = Math.floorDiv(z, LATTICE);
        double u = (x - lx * LATTICE) / (double) LATTICE, v = (z - lz * LATTICE) / (double) LATTICE;
        return fromShares(node(lx, lz), node(lx + 1, lz), node(lx, lz + 1), node(lx + 1, lz + 1), u, v,
                ValueNoise.noise(x + 5003, z - 7019, 29.0));
    }

    /**
     * The answer between four nodes' shares (u, v from the first across the square, 0 to 1), the line moved by a noise
     * of -1 to 1: travertine at {@link #SHARE} or more.
     */
    static boolean fromShares(double s00, double s10, double s01, double s11, double u, double v, double noise) {
        double s = Mth.lerp(v, Mth.lerp(u, s00, s10), Mth.lerp(u, s01, s11));
        return s + WANDER * noise >= SHARE;
    }

    /** The share of nine readings round a node with limestone or marble within {@link #REACH} under the ground. */
    private static double node(int lx, int lz) {
        long key = ColumnCache.key(lx, lz);
        Double hit = NODES.get(key);
        if (hit != null) return hit;
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        int n = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (carbonateUnder(seed, lx * LATTICE + SPREAD * i, lz * LATTICE + SPREAD * j)) n++;
            }
        }
        double share = n / 9.0;
        NODES.put(key, share);
        return share;
    }

    /** One reading: limestone or marble under the regional ground here, not the column's own, so it is the same whoever asks first and on whatever thread. */
    private static boolean carbonateUnder(long seed, int px, int pz) {
        double ground = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.coarseAt(px, pz);
        if (Double.isNaN(ground)) return false;
        Lithology.Column c = Lithology.column(seed, com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), px, pz);
        int top = (int) Math.floor(ground);
        for (int d = 1; d <= REACH; d += 2) {
            Lithology.Rock r = Lithology.rockAt(seed, c, px, top - d, pz, top);
            if (r == Lithology.Rock.MARBLE || r == Lithology.Rock.CALCITE) return true;
        }
        return false;
    }

    public static void clear() {
        NODES.clear();
    }

    /** How wide a patch of one kind of ground on a basin's flat is, about: 16 to 32 blocks with its wandering edges. */
    static final int PATCH = 24;

    /**
     * One column of a basin's white flat (BASIN_DEPOSIT), in patches: silica as sinter, sinter crust and gravel, 45, 40
     * and 15 in a hundred; travertine as travertine, pale calcite and gravel, the same.
     */
    public static Block flat(ServerLevel level, int x, int z) {
        boolean trav = travertine(level, x, z);
        int jx = x + (int) Math.round(7 * ValueNoise.noise(x + 3101, z - 811, 13.0));
        int jz = z + (int) Math.round(7 * ValueNoise.noise(x - 2207, z + 4409, 13.0));
        int cx = Math.floorDiv(jx, PATCH), cz = Math.floorDiv(jz, PATCH);
        double u = SeedHash.rand01(SeedHash.hash(level.getSeed(), cx, cz, 0xF1A7L));
        if (u < 0.45) return trav ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get();
        if (u < 0.85) return trav ? Blocks.CALCITE : ModBlocks.SINTER_CRUST.get();
        return Blocks.GRAVEL;
    }
}
