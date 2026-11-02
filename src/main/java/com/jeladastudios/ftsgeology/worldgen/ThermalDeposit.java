package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Which deposit hot water lays down at a place (worlds since {@code WorldgenRevision.SPRING_FORM} and
 * {@code BASIN_DEPOSIT}): travertine where it has come up through limestone or marble, which it dissolves on the way
 * (Pamukkale, Mammoth); silica sinter everywhere else, out of the volcanic rock (Yellowstone's basins). One answer for a
 * whole patch of country, read at the middle of a {@link #LATTICE}-block square, so a basin or a spring and the flat
 * round it never mix the two. Under TerraFirmaCraft, and where the mod lays no rock sequences, always silica.
 */
public final class ThermalDeposit {

    private ThermalDeposit() {}

    /** The squares one answer holds for, blocks. */
    static final int LATTICE = 64;

    /** How deep under the ground limestone or marble still turns the water to travertine, blocks. */
    static final int REACH = 30;

    private static final ColumnCache<Boolean> CACHE = new ColumnCache<>(12);

    /** Whether the water here comes up through limestone or marble. */
    public static boolean travertine(ServerLevel level, int x, int z) {
        if (com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()) return false;
        if (!GeyserConfig.LITHOLOGY.get() || !com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return false;
        int lx = Math.floorDiv(x, LATTICE), lz = Math.floorDiv(z, LATTICE);
        long key = ColumnCache.key(lx, lz);
        Boolean hit = CACHE.get(key);
        if (hit != null) return hit;
        int px = lx * LATTICE + LATTICE / 2, pz = lz * LATTICE + LATTICE / 2;
        // The regional ground, not the column's own: the same answer whoever asks first and on whatever thread.
        double ground = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.coarseAt(px, pz);
        boolean t = false;
        if (!Double.isNaN(ground)) {
            long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
            Lithology.Column c = Lithology.column(seed, com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), px, pz);
            int top = (int) Math.floor(ground);
            for (int d = 1; d <= REACH && !t; d += 2) {
                Lithology.Rock r = Lithology.rockAt(seed, c, px, top - d, pz, top);
                t = r == Lithology.Rock.MARBLE || r == Lithology.Rock.CALCITE;
            }
        }
        CACHE.put(key, t);
        return t;
    }

    public static void clear() {
        CACHE.clear();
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
