// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.block.CoolingCrustBlock;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What an island is made of, by where in it a block lies and what the eruption was doing when it was laid (round 409):
 * <ul>
 *   <li><b>the pillow mound</b>, deep down: basalt with a glassy skin, a lobe here and there still glowing in its
 *       cracks;</li>
 *   <li><b>the shoal</b>: pillow lava shattered to glass and grit, tuff with basalt and blackstone in it;</li>
 *   <li><b>the ring</b>: beds of tuff, black sand and blackstone, each laid on the slope of its day, so that a cliff the
 *       waves cut later shows them dipping; its face is black sand, the steep places dark rock, and a block thrown out
 *       whole lies here and there.</li>
 * </ul>
 * The face goes over softly from black sand by the sea to brown and grey ash higher up, grain by grain and in broad
 * drifts: patches with a hard edge read as a camouflage print. Where it is steep the beds stand out of it.
 */
final class IslandRocks implements SeaColumn.Rocks {

    private final IslandShape.Plan p;
    /** The stage's crest, which bed the blocks set now belong to, and whether it is the pillow mound's lava. */
    private double crest;
    private boolean pillows;
    /** How steep the column being raised is, blocks up a block on. */
    private double slope;

    IslandRocks(IslandShape.Plan p) {
        this.p = p;
    }

    IslandRocks at(double crest, boolean pillows) {
        this.crest = crest;
        this.pillows = pillows;
        return this;
    }

    /** Lava broken up in the sea, the rubble of a delta: glassy, dark and coarse. */
    void rubble(boolean on) {
        this.rubble = on;
    }

    private boolean rubble, sand, crust, cinders, bed;

    /** The sea floor the waves have worked over before the coast: dark sand, gravel in broad drifts. */
    void bed(boolean on) {
        this.bed = on;
    }

    /** Fresh cinders of a later eruption: black, coarse, with clots of lava welded in them. */
    void cinders(boolean on) {
        this.cinders = on;
    }

    /** The settled sheet's own rock, where its crust is lifted. */
    void crust(boolean on) {
        this.crust = on;
    }

    /** The cold skin of the lava sheet: smooth basalt, basalt and blackstone in lobes, with ragged edges. */
    BlockState skin(int x, int h, int z) {
        return crustRock(x, z).state();
    }

    /**
     * What a sheet's crust goes cold into at a place, whatever the island: broad lobes of smooth basalt and of
     * blackstone in basalt, their edges broken up block by block.
     */
    static CoolingCrustBlock.Rock crustRock(int x, int z) {
        double n = ValueNoise.noise(x + 7919, z - 104729, 7) + 0.5 * ValueNoise.noise(x - 1299709, z + 15485863, 3)
                + 0.7 * (SeedHash.rand01(SeedHash.hash(0x5EAB1274L, x, z, 0xC2057)) - 0.5);
        return n > 0.28 ? CoolingCrustBlock.Rock.SMOOTH_BASALT : n < -0.22 ? CoolingCrustBlock.Rock.BLACKSTONE : CoolingCrustBlock.Rock.BASALT;
    }

    /** What the waves lay down: black sand through and through. */
    IslandRocks sand(boolean on) {
        this.sand = on;
        return this;
    }

    void slope(double slope) {
        this.slope = slope;
    }

    private double dice(int x, int h, int z, long salt) {
        return SeedHash.rand01(SeedHash.hash(p.seed() ^ h * 0x85157AF5L, x, z, salt));
    }

    @Override
    public BlockState at(int x, int h, int z, boolean skin) {
        double d = dice(x, h, z, 0x151A);
        if (sand) {
            return (d < 0.06 ? Blocks.BLACKSTONE : ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
        }
        // Further down it thins out grain by grain, and the island's own flank shows.
        if (bed && h <= 0 && 0.6 * dice(x, h, z, 0xBED) + 0.2 + 0.3 * ValueNoise.noise(x + p.noise(), z, 6) > (-h - 12) / 7.0) {
            double n = ValueNoise.noise(x - p.noise(), z + p.noise(), 9) + 0.5 * ValueNoise.noise(x, z - p.noise(), 4) + 0.3 * (d - 0.5);
            return (d < 0.03 ? Blocks.BLACKSTONE : h <= -2 && n > 0.4 ? Blocks.GRAVEL : ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
        }
        if (rubble) {
            // Pillows in lobes, black rubble between them, a pillow's skin gone to glass here and there.
            double lobe = ValueNoise.noise3D(x + p.noise(), h * 2, z - p.noise(), 3.4, 3.4) + 0.5 * (d - 0.5);
            return (d > 0.965 ? Blocks.OBSIDIAN : lobe > 0.32 ? Blocks.SMOOTH_BASALT : lobe > -0.02 ? Blocks.BASALT : Blocks.BLACKSTONE).defaultBlockState();
        }
        if (crust) return skin(x, h, z);
        if (cinders) {
            // Black sand in broad drifts, coarser belts of dark rock across them, their edges broken up grain by grain.
            double n = ValueNoise.noise3D(x + p.noise(), h * 2, z + p.noise(), 6, 5) + 0.45 * ValueNoise.noise(x - p.noise(), z, 3) + 0.7 * (d - 0.5);
            return (n > 0.62 ? Blocks.SMOOTH_BASALT : n > 0.30 ? Blocks.BLACKSTONE : ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
        }
        if (pillows) {
            if (skin && d < 0.10) {
                return ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState().setValue(CoolingCrustBlock.AGES, true)
                        .setValue(CoolingCrustBlock.ROCK, d < 0.05 ? CoolingCrustBlock.Rock.BASALT : CoolingCrustBlock.Rock.SMOOTH_BASALT);
            }
            // In lobes a few blocks across, not a scatter of single blocks.
            double lobe = ValueNoise.noise3D(x + p.noise(), h * 2, z - p.noise(), 3.4, 3.4);
            return (d > 0.95 ? Blocks.OBSIDIAN : lobe > 0.25 ? Blocks.SMOOTH_BASALT : lobe < -0.55 ? Blocks.BLACKSTONE
                    : Blocks.BASALT).defaultBlockState();
        }
        if (h < -2) {
            double n = ValueNoise.noise3D(x - p.noise(), h * 2, z + p.noise(), 5.0, 4.0) + 0.5 * (d - 0.5);
            return (n > 0.42 ? Blocks.BLACKSTONE : n < -0.5 ? Blocks.BASALT : Blocks.TUFF).defaultBlockState();
        }
        if (skin) {
            if (h <= 2) return (d < 0.07 ? Blocks.BLACKSTONE : ModBlocks.VOLCANIC_BLACK_SAND.get()).defaultBlockState();
            if (d < 0.006) return Blocks.SMOOTH_BASALT.defaultBlockState();
            double steep = slope + 0.35 * ValueNoise.noise(x + p.noise(), z, 5);
            // It thins out over a wide belt, block among block: with a narrow edge the drifts were a cow's spots from above.
            double ash = 0.40 * ValueNoise.noise(x - p.noise(), z, 25) + 0.22 * ValueNoise.noise(x, z + p.noise(), 8)
                    + 0.7 * Math.min(1, (h - 3) / 14.0) + 0.55 * (d - 0.5);
            if (steep > 1.2) {
                BlockState b = bed((int) Math.floor((h + 2.2 * ValueNoise.noise(x, z - p.noise(), 31)) / 1.8));
                return ash < 0.25 ? Blocks.BLACKSTONE.defaultBlockState() : b.is(Blocks.DRIPSTONE_BLOCK) ? Blocks.TUFF.defaultBlockState() : b;
            }
            return ash > 0.55 ? Blocks.TUFF.defaultBlockState() : ash > 0.16 ? Blocks.MUD.defaultBlockState()
                    : ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState();
        }
        // One bed for every block and a half the crest rose.
        return bed((int) Math.floor(crest / 1.5));
    }

    /** The beds of the ring in their order, grey ash, brown ash and black grit by turns. */
    private static BlockState bed(int n) {
        return switch (Math.floorMod(n, 5)) {
            case 1 -> ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState();
            case 2 -> Blocks.DRIPSTONE_BLOCK.defaultBlockState();
            case 4 -> Blocks.BLACKSTONE.defaultBlockState();
            default -> Blocks.TUFF.defaultBlockState();
        };
    }
}
