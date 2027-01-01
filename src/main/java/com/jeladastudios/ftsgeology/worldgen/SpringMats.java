// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.List;

/**
 * What becomes of a spring's colours when its water stops, and when it comes back. The mats die without their warm water:
 * they dry, bleach and blow away, the furthest from the pool first, where they were driest, and what is left is the crust
 * the water laid under them, pale travertine or sinter by the pool's kind. When the water runs again they grow back, from
 * the pool outwards, the very rings that were there.
 *
 * <p>Nothing is watched while a spring flows. When it dries, the mats round it are looked for once, and at each of
 * {@link #STEPS} steps after that; each is kept as one number, so a dry spring knows what to give back. A mat a player laid
 * is not the spring's and is left alone, as is anything built over one since.</p>
 */
public final class SpringMats {

    private SpringMats() {}

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** In how many steps the colours go, and come back. */
    public static final int STEPS = 12;

    /** How far over and under the water line a spring's mats are looked for, blocks: its runoff may go far down a slope. */
    private static final int OVER = 4, UNDER = 60;

    /** How much of a mat's turn is its distance from the pool, against a die of its own. */
    private static final double BY_DISTANCE = 0.6;

    // === One mat, one number ================================================

    /** A mat kept as a number: its place from the vent and the water line, its colour, whether it is a half step. */
    static int pack(int dx, int dy, int dz, int colour, boolean half) {
        return dx + 128 | dz + 128 << 8 | dy + 64 << 16 | colour << 23 | (half ? 1 << 25 : 0);
    }

    /** What a world kept of a pool's bare lip while the runoff was a sheet of water of its own: no colour, so no mat. */
    private static final int LIP = 1 << 27;

    /** The mats among the numbers a world has kept. */
    public static int[] kept(int[] saved) {
        return java.util.Arrays.stream(saved).filter(m -> (m & LIP) == 0).toArray();
    }

    static int dx(int m) {
        return (m & 255) - 128;
    }

    static int dz(int m) {
        return (m >> 8 & 255) - 128;
    }

    static int dy(int m) {
        return (m >> 16 & 127) - 64;
    }

    static int colour(int m) {
        return m >> 23 & 3;
    }

    static boolean half(int m) {
        return (m >> 25 & 1) != 0;
    }

    /** The place alone, without what lies there. */
    private static int place(int m) {
        return m & 0x7FFFFF;
    }

    // === When each goes =====================================================

    /**
     * A mat's turn, 0 the first to go and 1 the last: the furthest out first, with a die of its own, so a ring goes in
     * patches and not as a line drawn in. {@code reach} is how far out the furthest lies.
     */
    static double turn(int m, double reach) {
        double out = Math.min(1.0, Math.sqrt((double) dx(m) * dx(m) + (double) dz(m) * dz(m)) / Math.max(1.0, reach));
        double die = SeedHash.rand01(SeedHash.hash(0x446AA75L, dx(m), dz(m), 0x446L));
        return BY_DISTANCE * (1.0 - out) + (1.0 - BY_DISTANCE) * die;
    }

    /** Whether a mat is bare crust after {@code faded} of the {@link #STEPS} steps: none at 0, every one at the last. */
    static boolean bare(double turn, int faded) {
        return faded >= STEPS || turn < (double) faded / STEPS;
    }

    /** How many whole steps have gone by, and never more than there are. */
    public static int steps(long ticks, long stepTicks) {
        return (int) Mth.clamp(ticks / Math.max(1L, stepTicks), 0L, STEPS);
    }

    // === In the world =======================================================

    /** Another spring near by: its vent, and how far its pool reaches. Its own mats are its own. */
    public record Neighbour(int x, int z, int radius) {}

    /**
     * The mats of the spring with its vent at {@code x, z}, added to those already known: every one in the loaded ground
     * out to {@code reach} that no other spring stands nearer to.
     */
    public static int[] find(ServerLevel level, int x, int z, int waterY, int radius, int reach, List<Neighbour> others, int[] known) {
        reach = Math.min(reach, 127);
        Int2IntOpenHashMap seen = new Int2IntOpenHashMap(Math.max(64, known.length * 2));
        IntArrayList out = new IntArrayList(known);
        for (int m : known) seen.put(place(m), 1);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz > reach * reach || !Loaded.at(level, x + dx, z + dz)) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || g > waterY + OVER || g < waterY - UNDER) continue;
                // Under an eruption's ash too: they came out coloured round a dead spring once it had worn away.
                for (int i = 0; i < 4 && level.getBlockState(p.set(x + dx, g, z + dz)).is(ModBlocks.VOLCANIC_ASH.get()); i++) g--;
                int colour = colourOf(level.getBlockState(p.set(x + dx, g, z + dz)));
                if (colour < 0 || PlayerBuilt.contains(level, p)) continue;
                if (nearerToAnother(x + dx, z + dz, Math.sqrt(dx * dx + dz * dz) - radius, others)) continue;
                BlockPos ground = p.immutable();
                int m = pack(dx, g - waterY, dz, colour, stepOver(level.getBlockState(ground.above())));
                if (seen.put(place(m), 1) == 0) out.add(m);
            }
        }
        return out.toIntArray();
    }

    /** Whether a mat's own half step lies on it, bare or gone under an eruption's ash, which keeps it. */
    private static boolean stepOver(BlockState above) {
        return LiftedSteps.isMat(above) || above.is(ModBlocks.VOLCANIC_ASH.get())
                && above.getValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.STEP) == com.jeladastudios.ftsgeology.block.AshStep.ROCK;
    }

    private static boolean nearerToAnother(int x, int z, double own, List<Neighbour> others) {
        for (Neighbour n : others) {
            if (Math.hypot(x - n.x(), z - n.z()) - n.radius() < own) return true;
        }
        return false;
    }

    /**
     * Brings every mat to where it stands after {@code faded} steps: the ones whose turn has come to bare crust, the rest
     * to their colour. A block that is neither, one a player has put there, is left.
     *
     * @return how many blocks changed
     */
    public static int apply(ServerLevel level, int x, int z, int waterY, int[] mats, int faded, BlockState crust) {
        double reach = 1.0;
        for (int m : mats) reach = Math.max(reach, Math.sqrt((double) dx(m) * dx(m) + (double) dz(m) * dz(m)));
        BlockState crustHalf = LiftedSteps.half(crust);
        int changed = 0;
        for (int m : mats) {
            BlockPos ground = at(x, z, waterY, m);
            if (!Loaded.at(level, ground.getX(), ground.getZ())) continue;
            boolean bare = bare(turn(m, reach), faded);
            BlockState mat = mat(colour(m)).defaultBlockState();
            changed += turnTo(level, ground, bare ? crust : mat);
            if (half(m)) changed += turnTo(level, ground.above(), bare ? crustHalf : LiftedSteps.half(mat));
        }
        return changed;
    }

    private static int turnTo(ServerLevel level, BlockPos p, BlockState to) {
        BlockState s = level.getBlockState(p);
        if (s == to || !isGroundOfMine(s) || PlayerBuilt.contains(level, p)) return 0;
        // A whole block for a whole one, a half step for a half step.
        if (halfStep(s) != halfStep(to)) return 0;
        level.setBlock(p, to, FLAGS);
        return 1;
    }

    private static boolean halfStep(BlockState s) {
        return s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
    }

    /** A spring's mats and its two crusts, whole or in half steps: what the colours are laid in and what they leave. */
    static boolean isGroundOfMine(BlockState s) {
        return HotSpringShape.isMatBlock(s) || LiftedSteps.isMat(s) || s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.TRAVERTINE.get())
                || s.is(ModBlocks.SINTER_SLAB.get()) || s.is(ModBlocks.TRAVERTINE_SLAB.get());
    }

    private static BlockPos at(int x, int z, int waterY, int m) {
        return new BlockPos(x + dx(m), waterY + dy(m), z + dz(m));
    }

    /** Yellow, orange, brown, green: 0 to 3; -1 for what is no mat. */
    private static int colourOf(BlockState s) {
        for (int i = 0; i < 4; i++) if (s.is(mat(i))) return i;
        return -1;
    }

    private static Block mat(int colour) {
        return switch (colour) {
            case 0 -> ModBlocks.MICROBIAL_MAT_YELLOW.get();
            case 1 -> ModBlocks.MICROBIAL_MAT_ORANGE.get();
            case 2 -> ModBlocks.MICROBIAL_MAT_BROWN.get();
            default -> ModBlocks.MICROBIAL_MAT_GREEN.get();
        };
    }
}
