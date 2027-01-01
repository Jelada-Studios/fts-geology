// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * The water round the caldera boiled off. Under the collapse and the hot current the rivers and lakes near the ring do
 * not survive: what water stood within half as far again as the ring (the lake, the river out through the canyon, the
 * pools and their streams) is driven off as steam once the floor has gone down, and the ground left under it is
 * dusted with ash. Before, the current and the ash stopped at water and the collapse carried the lake down whole, so
 * the lake stood on thirty blocks lower and the river ran on beside the ring as if nothing had happened.
 *
 * <p>Live, the chunks round the players are boiled once the floor has gone down ({@link #AFTER} seconds after the main
 * blast), a chunk every other tick; land loaded later gets it from {@link CalderaAftermath} (its {@code BOIL} part), and
 * the runtime's river repair leaves boiled ground dry ({@link #boiled}). Each column is read from its top down at most
 * {@link #DEPTH} blocks, in the chunk itself; nothing is set off to flow: the blocks are changed without telling their
 * neighbours.</p>
 */
public final class CalderaBoil {

    /** How far out the water is boiled, as a share of the ring (1 its wall). */
    public static final double RING = 1.5;
    /** Seconds after the main blast the water goes: once the collapse's last jolt has come. */
    static final double AFTER = 160;
    /** How far down a column is read for its water, blocks. */
    private static final int DEPTH = 40;
    /** A chunk is boiled every this many ticks while the eruption runs. */
    private static final int EVERY = 2;
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        final LongSet seen = new LongOpenHashSet();
        final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    }

    private CalderaBoil() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    static void forgetAll() {
        STATES.clear();
    }

    /** Whether any column of a chunk may lie within the boiled ring, as {@link CalderaCollapse#reaches} for its own. */
    static boolean reaches(int cx, int cz, double ox, double oz, double scale, double turn) {
        double mid = CalderaCollapse.inRing(cx * 16 + 8 - ox, cz * 16 + 8 - oz, scale, turn);
        double slack = 11.4 / (Math.min(CalderaCollapse.RADIUS_X, CalderaCollapse.RADIUS_Z) * scale);
        return mid - slack < RING;
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        double blast = (level.getGameTime() - scene.startTick() - CalderaTimeline.IGNITION_TICK) / 20.0;
        if (blast < AFTER) return;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double scale = scene.ringScale(), turn = scene.turn();
        int view = Math.min(12, level.getServer().getPlayerList().getViewDistance());
        if (level.getGameTime() % 20 == 0) {
            for (ServerPlayer player : level.players()) {
                int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
                for (int cx = pcx - view; cx <= pcx + view; cx++) {
                    for (int cz = pcz - view; cz <= pcz + view; cz++) {
                        if (!reaches(cx, cz, ox, oz, scale, turn)) continue;
                        long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                        if (state.seen.add(key)) state.queue.enqueue(key);
                    }
                }
            }
        }
        if (level.getGameTime() % EVERY != 0 || state.queue.isEmpty()) return;
        long key = state.queue.dequeueLong();
        int cx = (int) (key >> 32), cz = (int) key;
        // Gone before its turn: forgotten, so it is taken again if it comes back into a player's view.
        if (!level.hasChunk(cx, cz)) {
            state.seen.remove(key);
            return;
        }
        // At the edge of what is loaded: later, when the land round it is.
        if (!CalderaAftermath.ringLoaded(level, cx, cz)) {
            state.queue.enqueue(key);
            return;
        }
        // A chunk the collapse still owes its sinking is boiled after it, or its water would go down with it unboiled.
        if (CalderaCollapse.reaches(cx, cz, ox, oz, scale, turn)
                && !CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.COLLAPSE)) {
            state.queue.enqueue(key);
            return;
        }
        if (CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.BOIL)) return;
        boil(level, cx, cz, ox, oz, scale, turn, true);
        CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.BOIL);
    }

    /**
     * Boils off the water of one chunk's columns within the ring: water and ice, the plants that grow in water, a
     * block's waterlogging; the bed it stood on dusted with a layer of ash. What players built is left as it is.
     *
     * @param steam whether to send the steam and the hiss to players near (live, not for land loaded later)
     * @return how many blocks of water went
     */
    static int boil(ServerLevel level, int cx, int cz, double ox, double oz, double scale, double turn, boolean steam) {
        LongSet built = PlayerBuilt.inChunk(level, cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int gone = 0;
        int[] at = new int[6 * 3];
        int seen = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cx * 16 + dx, z = cz * 16 + dz;
                if (CalderaCollapse.inRing(x + 0.5 - ox, z + 0.5 - oz, scale, turn) >= RING) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                int wet = 0, bed = Integer.MIN_VALUE;
                for (int y = top; y > top - DEPTH && y > level.getMinBuildHeight(); y--) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir()) continue;
                    if (built.contains(m.asLong())) break;
                    if (deposit(s) && !built.contains(m.asLong()) && level.getBlockState(m.below()).isAir()
                            && level.getBlockState(m.below(2)).isAir()) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
                        continue;
                    }
                    BlockState dry = dried(s);
                    if (dry == null) {
                        // Solid ground: the bed. Under it no water is reached from here.
                        bed = y;
                        break;
                    }
                    if (dry != s) {
                        level.setBlock(m, dry, FLAGS);
                        wet++;
                    }
                }
                if (wet == 0) continue;
                gone += wet;
                if (bed != Integer.MIN_VALUE && com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANIC_ASHFALL.get()) {
                    VolcanoEruption.layAsh(level, x, bed, z, 1);
                }
                if (steam && seen < 6 && level.getRandom().nextInt(12) == 0) {
                    at[seen * 3] = x;
                    at[seen * 3 + 1] = bed == Integer.MIN_VALUE ? top : bed + 1;
                    at[seen * 3 + 2] = z;
                    seen++;
                }
            }
        }
        if (steam && seen > 0) {
            for (int k = 0; k < seen; k++) {
                level.sendParticles(ParticleTypes.CLOUD, at[k * 3] + 0.5, at[k * 3 + 1] + 0.5, at[k * 3 + 2] + 0.5,
                        6, 1.5, 0.6, 1.5, 0.04);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, at[k * 3] + 0.5, at[k * 3 + 1] + 0.3, at[k * 3 + 2] + 0.5,
                        2, 1.0, 0.2, 1.0, 0.02);
            }
            level.playSound(null, at[0] + 0.5, at[1], at[2] + 0.5, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.5f, 0.6f);
        }
        return gone;
    }

    /**
     * What a block becomes once boiled: air for water, ice and the plants that grow under water, the block itself with no
     * water in it if it held some; the block unchanged where it is dry and not ground (a leaf, a plant on land); null for
     * solid ground, where the column's reading stops.
     */
    private static BlockState dried(BlockState s) {
        if (!s.getFluidState().isEmpty()) {
            if (s.hasProperty(BlockStateProperties.WATERLOGGED)) return s.setValue(BlockStateProperties.WATERLOGGED, false);
            // Any water: the game's, and the mod's own river and sea water (liquid blocks of their own).
            if ((s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock
                    && s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT) || s.is(Blocks.SEAGRASS)
                    || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.BUBBLE_COLUMN)) return Blocks.AIR.defaultBlockState();
            // Lava and other fluids are left: the lava pools of the ring are the collapse's own.
            return null;
        }
        if (s.is(BlockTags.ICE) || s.is(Blocks.SNOW) || s.is(Blocks.LILY_PAD)) return Blocks.AIR.defaultBlockState();
        if (s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.canBeReplaced()) return s;
        return null;
    }

    /**
     * Whether a column lies in the boiled ring of an eruption this world has kept, its eruption over: the river's repair
     * at runtime does not lay its water there again.
     */
    public static boolean boiled(ServerLevel level, int x, int z) {
        return CalderaAftermath.boiledAt(level, x, z);
    }

    /** Hot spring and geyser deposits, which a geyser builds over its mouth and a spring round its pool. */
    public static boolean deposit(BlockState s) {
        return s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.SINTER.get())
                || com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s)
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.SINTER_CRUST.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.GEYSER_NOZZLE.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.TRAVERTINE.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.TRAVERTINE_RIM.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MICROBIAL_MAT_ORANGE.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MICROBIAL_MAT_YELLOW.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MICROBIAL_MAT_BROWN.get())
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MICROBIAL_MAT_GREEN.get());
    }
}
