// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.block.SteamVentBlock;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The room a steam vent has to itself. A chimney is two or three blocks of its own mineral with an open mouth, and the
 * ground round it is painted by many hands: the fumarole field it stands in, whose wandering trace crosses its own column
 * more than once, the basin's floor, a spring's rings and streak, a geyser's flat. Each of them writes on the top block of
 * a column, and the top block of a vent's column is its mouth: a chimney wore a block of crust or mat for a lid, or a
 * second chimney grew out of the first one's neck.
 *
 * <p>In worlds made since FITTED_SPRINGS nothing is painted or built on a vent's column ({@link #keeps}), what is dug or
 * laid whole takes the vents in its way down first ({@link #clear}), and a vent goes only where it has room
 * ({@link #room}). In every world a vent that is lidded or too tall is put right by its own random tick ({@link #mend}).</p>
 */
public final class SteamVents {

    private SteamVents() {}

    /** The tallest a chimney is built, blocks. */
    public static final int TALLEST = 3;

    /** How many columns stay free between two vents, each way. */
    static final int APART = 2;

    /** How far over and under a vent's ground another is looked for: the slope between two and a chimney's height. */
    private static final int LEVELS = 5;

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Whether this world's vents keep their columns to themselves. */
    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.FITTED_SPRINGS);
    }

    public static boolean isVent(BlockState s) {
        return s.is(ModBlocks.STEAM_VENT.get());
    }

    /** Whether a column's top block is a vent's that is to be left alone by whoever paints the ground. */
    public static boolean keeps(BlockState top) {
        return isVent(top) && on();
    }

    /**
     * Whether a vent has room on this block of ground: free air over its mouth, no other vent under it or within
     * {@link #APART} columns, and its place off the outermost row of its chunk. That row is left out so that two vents in
     * neighbouring chunks never stand close, whichever chunk is made first and without either reading the other's blocks:
     * the nearest they can come across the line is the second row of each.
     *
     * @param height the chimney's blocks, its base in the ground among them
     */
    static boolean room(LevelReader level, BlockPos ground, int height) {
        int lx = ground.getX() & 15, lz = ground.getZ() & 15;
        if (!offTheEdge(lx, lz)) return false;
        for (int i = 1; i <= height; i++) if (!level.getBlockState(ground.above(i)).isAir()) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -APART; dx <= APART; dx++) {
            for (int dz = -APART; dz <= APART; dz++) {
                if (lx + dx < 0 || lx + dx > 15 || lz + dz < 0 || lz + dz > 15) continue;
                for (int dy = -LEVELS; dy <= LEVELS; dy++) if (isVent(level.getBlockState(m.setWithOffset(ground, dx, dy, dz)))) return false;
            }
        }
        return true;
    }

    /** Whether a column of a chunk, by its place in it, is off the chunk's outermost row. */
    static boolean offTheEdge(int lx, int lz) {
        return lx > 0 && lx < 15 && lz > 0 && lz < 15;
    }

    /**
     * Takes down the vents within {@code r} blocks of something about to be dug or laid whole: a pool with its rim and
     * apron, a geyser's flat and cone. The chimney goes, and the ground it stood in is the spring's crust. One a player
     * built stays.
     */
    static void clear(ServerLevel level, int x, int z, int r) {
        if (!on()) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r || !Loaded.at(level, x + dx, z + dz)) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE || !isVent(level.getBlockState(m.set(x + dx, g, z + dz)))) continue;
                int foot = foot(level, m);
                if (built(level, x + dx, foot, g, z + dz)) continue;
                for (int y = g; y > foot; y--) level.setBlock(new BlockPos(x + dx, y, z + dz), Blocks.AIR.defaultBlockState(), FLAGS);
                level.setBlock(new BlockPos(x + dx, foot, z + dz), ModBlocks.SINTER.get().defaultBlockState(), FLAGS);
            }
        }
    }

    // === A vent put right ====================================================

    /**
     * Puts right a vent with a lid on it or grown too tall: base, neck and cap again, open to the air. Only the ground's
     * own paint counts as a lid, with nothing but air over it; a vent a player built or built over is left as it is.
     *
     * @return whether anything was changed
     */
    public static boolean mend(ServerLevel level, BlockPos at) {
        int x = at.getX(), z = at.getZ(), foot = foot(level, at), top = at.getY();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        while (isVent(level.getBlockState(m.set(x, top + 1, z)))) top++;
        boolean capped = level.getBlockState(m.set(x, top, z)).getValue(SteamVentBlock.PART) == SteamVentBlock.Part.CAP;
        BlockState over = level.getBlockState(m.set(x, top + 1, z));
        boolean lid = !over.isAir();
        if (capped && !lid && top - foot < TALLEST) return false;
        if (lid && !isPaint(over)) return false;
        int last = lid ? top + 1 : top;
        // A half step of the paint may lie on the lid.
        if (lid && isPaint(level.getBlockState(m.set(x, last + 1, z)))) last++;
        if (!level.getBlockState(m.set(x, last + 1, z)).isAir() || built(level, x, foot, last, z)) return false;
        int tall = tallAfter(top - foot + 1, lid && !capped);
        if (tall < 2) return false;
        BlockState base = ModBlocks.STEAM_VENT.get().defaultBlockState();
        for (int i = 0; i <= last - foot; i++) {
            level.setBlock(new BlockPos(x, foot + i, z), i >= tall ? Blocks.AIR.defaultBlockState()
                    : base.setValue(SteamVentBlock.PART, part(i, tall)), FLAGS);
        }
        return true;
    }

    /** How tall a vent of so many blocks is once it is put right: a lid lies where its cap was. */
    static int tallAfter(int blocks, boolean lid) {
        return Math.min(TALLEST, lid ? blocks + 1 : blocks);
    }

    private static SteamVentBlock.Part part(int i, int tall) {
        return i == 0 ? SteamVentBlock.Part.BASE : i == tall - 1 ? SteamVentBlock.Part.CAP : SteamVentBlock.Part.NECK;
    }

    /** The lowest block of the vent at a place. */
    private static int foot(LevelReader level, BlockPos at) {
        BlockPos.MutableBlockPos m = at.mutable();
        while (isVent(level.getBlockState(m.move(net.minecraft.core.Direction.DOWN)))) ;
        return m.getY() + 1;
    }

    private static boolean built(ServerLevel level, int x, int from, int to, int z) {
        for (int y = from; y <= to; y++) if (PlayerBuilt.contains(level, new BlockPos(x, y, z))) return true;
        return false;
    }

    /** What the painters of hot ground lay, whole or in half steps. */
    private static boolean isPaint(BlockState s) {
        return SpringMats.isGroundOfMine(s) || com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s)
                || s.is(Blocks.YELLOW_TERRACOTTA) || s.is(Blocks.ORANGE_TERRACOTTA)
                || s.is(Blocks.BROWN_TERRACOTTA) || s.is(Blocks.GREEN_TERRACOTTA)
                || s.is(ModBlocks.SINTER_CRUST.get()) || s.is(ModBlocks.NATIVE_SULFUR.get()) || s.is(ModBlocks.MUD_POT.get())
                || s.is(Blocks.MUD) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.GRAVEL);
    }
}
