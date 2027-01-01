// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceRules;

/**
 * The young lava down the middle of a continental rift, {@code fts_geology:rift_axis} in the mod's noise settings.
 *
 * <p>A rift pulls a continent apart along a line, and the line is where the magma comes up: the floor of the Afar or of
 * Iceland's rift zone is dark with fresh basalt down its axis, the older floor either side of it weathered and
 * covered. So along every rift between two continents a strip of basalt runs the valley's length, four to eight
 * blocks across, winding with the valley itself and with ragged edges, smooth and glassy in places and black
 * where it has barely cooled. It is the ground's top block only, laid with the ground, so nothing grows on it.</p>
 */
public record RiftAxisRule() implements SurfaceRules.RuleSource {

    public static final KeyDispatchDataCodec<RiftAxisRule> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(new RiftAxisRule()));

    /** The strip's half width, in blocks, at its narrowest and at its widest. */
    private static final double HALF_MIN = 2.0, HALF_MAX = 4.0;
    /** How much the edge frays, in blocks, on a short scale. */
    private static final double FRAY = 1.0, FRAY_SCALE = 3.0;
    /** How far past the channel a river still owns its banks, in blocks of the normal world. */
    private static final double RIVER_BANK = 3.0;

    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState SMOOTH = Blocks.SMOOTH_BASALT.defaultBlockState();
    private static final BlockState BLACK = Blocks.BLACKSTONE.defaultBlockState();

    @Override
    public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
        return CODEC;
    }

    @Override
    public SurfaceRules.SurfaceRule apply(SurfaceRules.Context context) {
        return new Pass(TerrainContext.seed());
    }

    /** The strip's rock at a column, as the chunks lay it on the ground there; null off the strip. For the far view. */
    public static BlockState at(long seed, int x, int z) {
        return rock(decide(seed, x, z));
    }

    private static BlockState rock(byte kind) {
        return switch (kind) {
            case 2 -> BASALT;
            case 3 -> SMOOTH;
            case 4 -> BLACK;
            default -> null;
        };
    }

    /** One chunk: each column decided the first time one of its blocks is asked about. */
    private static final class Pass implements SurfaceRules.SurfaceRule {
        private final long seed;
        /** 0 not yet looked at, 1 off the strip, 2 basalt, 3 smooth basalt, 4 blackstone. */
        private final byte[] strip = new byte[256];

        Pass(long seed) {
            this.seed = seed;
        }

        @Override
        public BlockState tryApply(int x, int y, int z) {
            int i = ((x & 15) << 4) | (z & 15);
            if (strip[i] == 0) strip[i] = decide(seed, x, z);
            return rock(strip[i]);
        }
    }

    private static byte decide(long seed, int x, int z) {
        var p = TerrainContext.params();
        // In the relief world the strip follows the rift's fissure where there is one (RIFT_FISSURES).
        double d = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FISSURES)
                ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, HALF_MAX + FRAY)
                : TerrainFields.riftAxisDistance(seed, p, x, z, HALF_MAX + FRAY);
        if (d < 0) return 1;
        double half = HALF_MIN + (HALF_MAX - HALF_MIN) * (0.5 + 0.5 * ValueNoise.noise(x - 409, z + 2267, 36.0))
                + FRAY * ValueNoise.noise(x + 57, z + 91, FRAY_SCALE);
        // The strip narrows away with the crack where a fissure stretch gives way to a trough (RIFT_ECHELON): the
        // young lava is the fissures'. Laid full down the axis, the road ran on past where the crack had ended.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON)) {
            double share = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.fissureShare(x, z);
            if (share >= 0) half *= share;
            if (half < 0.5) return 1;
        }
        if (d > half) return 1;
        // A river keeps its own bed and banks: the flow does not run across a channel cut into it since.
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.within(RIVER_BANK * p.horizontal())) return 1;
        double kind = ValueNoise.noise(x - 5003, z + 877, 7.0);
        return (byte) (kind > 0.45 ? 3 : kind < -0.55 ? 4 : 2);
    }
}
