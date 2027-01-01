// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceRules;

/**
 * The basalt a rift's fissure is cut through, {@code fts_geology:rift_fissure} in the relief world's noise settings:
 * the crack's floor and both its walls, from the ground's top down to a few blocks under its bottom, are the young
 * basalt of the rift's axis, dark and bare, as the walls of Thingvellir's Almannagja are. See
 * {@link ReliefGround#fissureAt}. Where a channel comes across the crack (CRACK_PLUGS) the crack is choked under it:
 * the top of that fill, from the ground down to a block under where the crack's own floor would be, is fallen rubble:
 * blocks of basalt, broken deepslate and blackstone, none of them rock the ore and dirt blobs laid after it replace. Nothing anywhere else: the rule answers from a cheap
 * per-column reading.
 */
public record RiftFissureRule() implements SurfaceRules.RuleSource {

    public static final KeyDispatchDataCodec<RiftFissureRule> CODEC = KeyDispatchDataCodec.of(MapCodec.unit(new RiftFissureRule()));

    /** How far under the crack's bottom the basalt goes on, blocks. */
    private static final int UNDER = 3;

    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState SMOOTH = Blocks.SMOOTH_BASALT.defaultBlockState();
    private static final BlockState BLACK = Blocks.BLACKSTONE.defaultBlockState();
    private static final BlockState COBBLED = Blocks.COBBLED_DEEPSLATE.defaultBlockState();

    @Override
    public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
        return CODEC;
    }

    @Override
    public SurfaceRules.SurfaceRule apply(SurfaceRules.Context context) {
        return new Pass();
    }

    /**
     * What the crack shows at a column whose ground's top block is at {@code top}, as the chunks lay it: its basalt, or the
     * rubble it is choked with; null where there is none. For the far view.
     */
    public static BlockState shown(int x, int top, int z) {
        ReliefGround.Fissure f = ReliefGround.tileAt(x, z).rift() ? ReliefGround.fissureAt(x, z) : null;
        return f == null ? null : f.plug() > 0.5 ? rubble(x, top, z) : wall(x, top, z);
    }

    /** A block of the crack's basalt, in soft streaks. */
    private static BlockState wall(int x, int y, int z) {
        double n = ValueNoise.noise(x + 311 + y * 17, z - 1201 - y * 5, 5.0);
        return n > 0.5 ? SMOOTH : n < -0.55 ? BLACK : BASALT;
    }

    /**
     * A block of the rubble: basalt, broken deepslate, smooth basalt and blackstone, mixed block by block as fallen
     * rock lies, not in the basalt's soft streaks. Not tuff: the dirt, gravel and stone blobs laid after the surface
     * take tuff for plain rock and wrote over a third of it.
     */
    private static BlockState rubble(int x, int y, int z) {
        long h = com.jeladastudios.ftsgeology.util.SeedHash.mix(((long) x * 0x9E3779B1L) ^ ((long) y << 40) ^ ((long) z * 0x85EBCA77L));
        double r = com.jeladastudios.ftsgeology.util.SeedHash.rand01(h);
        return r < 0.4 ? BASALT : r < 0.7 ? COBBLED : r < 0.85 ? SMOOTH : BLACK;
    }

    /** One chunk: each column decided the first time one of its blocks is asked about. */
    private static final class Pass implements SurfaceRules.SurfaceRule {
        /** 0 not yet looked at, 1 no fissure, 2 in or beside one. */
        private final byte[] kind = new byte[256];
        /** The lowest block the basalt reaches in a column beside or in the crack. */
        private final int[] base = new int[256];
        /** The lowest block of rubble in a column where the crack is choked (CRACK_PLUGS); over the top where none is. */
        private final int[] rubble = new int[256];

        @Override
        public BlockState tryApply(int x, int y, int z) {
            int i = ((x & 15) << 4) | (z & 15);
            if (kind[i] == 0) decide(i, x, z);
            if (kind[i] != 2 || y < base[i]) return null;
            if (y >= rubble[i]) return rubble(x, y, z);
            return wall(x, y, z);
        }

        private void decide(int i, int x, int z) {
            ReliefGround.Fissure f = ReliefGround.tileAt(x, z).rift() ? ReliefGround.fissureAt(x, z) : null;
            if (f == null) {
                kind[i] = 1;
                return;
            }
            int top = ReliefChunkGenerator.top(x, z);
            // The top is the ground less the crack's drop here: on the floor the drop is the whole depth, on the rim
            // none, on the sloping edge between them part of it. The basalt runs from the top down to the crack's
            // floor and a little under it in every case, so the edge's blocks seen from the floor are the wall.
            base[i] = top + (int) Math.round(f.drop()) - (int) Math.ceil(f.depth()) - UNDER;
            // The rubble fills what the crack would have been here, and a block under it, so no basalt shows between.
            rubble[i] = f.plug() > 0.5 ? top - (int) Math.round(f.plug()) : Integer.MAX_VALUE;
            kind[i] = 2;
        }
    }
}
