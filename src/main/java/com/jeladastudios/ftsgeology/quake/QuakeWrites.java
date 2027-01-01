// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.DynamicTreesFelling;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * How a quake writes a block: straight into its chunk, and to the clients, and nothing else. Through the level, every
 * write was also seen by other mods' hooks on it -- Flowing Fluids moving the water a block displaced, which asked for
 * the chunk next door and waited for it to load; and a Dynamic Trees branch taken away had its whole tree worked out
 * the same way. A quake's writes are many, and all on the server thread.
 *
 * <p>Nothing of the light is skipped by it: in 1.20 {@code LevelChunk.setBlockState} queues the light check of the
 * block itself, wherever it is called from. What is left out is the level's own round of updates -- the neighbours
 * told, the shapes of the blocks beside it worked out again -- and of that a quake needs only one part, the other half
 * of a bed, a door or a double chest it wrote over (see {@link #partner}).</p>
 *
 * <p>Only a chunk already in memory is written. A Dynamic Trees tree near the edge of what is loaded is left alone:
 * taking its branch out would have its tree read into chunks that are not there.</p>
 */
public final class QuakeWrites {

    private QuakeWrites() {}

    /** How far a Dynamic Trees tree reaches from the branch that is taken. */
    private static final int TREE_REACH = 8;

    /**
     * Before a rupture writes ground over a block a player built with, or digs it away: it is given back as what it
     * drops, as the rest of the building is once it comes down. Not one carried along with its ground, which is laid
     * again elsewhere, nor one with contents, which {@link #set} gives back itself.
     */
    static void giveBack(ServerLevel level, QuakePlanner.Edit e) {
        if (e.carried()) return;
        BlockPos pos = e.pos();
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !PlayerBuilt.contains(level, pos)) return;
        BlockState old = chunk.getBlockState(pos);
        if (old.isAir() || old.hasBlockEntity() || old.is(e.state().getBlock())
                || old.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return;
        Block.dropResources(old, level, pos.immutable());
        PlayerBuilt.unmark(level, pos);
    }

    /** Writes one block; false if its chunk is not in memory or the write was left undone. */
    public static boolean set(ServerLevel level, BlockPos pos, BlockState state) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()) return false;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        BlockState old = chunk.getBlockState(pos);
        if (old == state) return true;
        boolean branch = DynamicTreesFelling.isBranch(old);
        if (branch && !around(level, pos)) return false;
        // A block that holds contents or works, written over: it is given back as what it drops, its contents with it,
        // not lost. One being moved has had its block entity taken out first (see #move), and drops nothing here.
        BlockEntity be = old.hasBlockEntity() && !state.is(old.getBlock())
                && !com.jeladastudios.ftsgeology.eruption.EruptionHandler.isNaturalTerrain(old) ? chunk.getBlockEntity(pos) : null;
        if (be != null) Block.dropResources(old, level, pos.immutable(), be);
        // Over a Dynamic Trees branch, without its tree tearing itself down: the quake moves trees, it does not fell them.
        BlockState was = branch ? DynamicTreesFelling.quietly(() -> chunk.setBlockState(pos, state, false))
                : chunk.setBlockState(pos, state, false);
        if (was == null) return false;
        com.jeladastudios.ftsgeology.util.Falls.shaken(level, pos);
        com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.moved(level, pos.getX(), pos.getZ(), was, state,
                com.jeladastudios.ftsgeology.api.RiverBlocksChangedEvent.Cause.QUAKE);
        BlockPos at = pos.immutable();   // the point of interest update runs later, and a mutable position moves on
        level.sendBlockUpdated(at, was, state, Block.UPDATE_CLIENTS);
        level.onBlockStateChange(at, was, state);
        if (!state.is(was.getBlock())) partner(level, at, was);
        wakeWater(level, at, state);
        return true;
    }

    /**
     * The water round a hole just made, and water just laid, told to run ({@link com.jeladastudios.ftsgeology.util.WaterWake}):
     * a write leaves out the level's updates, and a river the ground opened under stood round the hole in walls. Only in a
     * world whose rivers the mod does not lay again itself: in its own, {@code RiverRepair} puts the water back.
     */
    private static void wakeWater(ServerLevel level, BlockPos at, BlockState state) {
        if (!GeologyWorld.isOwn(level)) com.jeladastudios.ftsgeology.util.WaterWake.after(level, at, state);
    }

    /**
     * The other half of a two-part block a write took one half of -- a bed, a door, a tall flower, a double chest --
     * shaped again as the level's own update would have: a bed or a door half left alone goes, with what it drops (a
     * bed's head and a door's lower half carry the item; a bed's head drops it from the block entity's own write in
     * {@link #set}), and leaves its water if it stood in any; a chest half left alone becomes a single chest and keeps
     * its contents. Only the partner is shaped, and only when every chunk round it is in memory: its shape is worked out
     * from all six of its neighbours.
     *
     * <p>A stack moved together, bottom first (see Weathering's fall), loses its upper half here and lays it again where
     * the stack lands; the upper half of a door or a tall plant drops nothing, so nothing is doubled.</p>
     */
    private static void partner(ServerLevel level, BlockPos pos, BlockState old) {
        Direction side = partnerSide(old);
        if (side == null) return;
        BlockPos p = pos.relative(side);
        if (p.getY() < level.getMinBuildHeight() || p.getY() >= level.getMaxBuildHeight()) return;
        LevelChunk pc = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (pc == null) return;
        BlockState ps = pc.getBlockState(p);
        if (!ps.is(old.getBlock())) return;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = p.getX() + d.getStepX(), nz = p.getZ() + d.getStepZ();
            if (level.getChunkSource().getChunkNow(nx >> 4, nz >> 4) == null) return;
        }
        BlockState shaped = Block.updateFromNeighbourShapes(ps, level, p);
        if (shaped == ps) return;
        if (shaped.isAir()) {
            // A block entity's block is dropped by the write itself; one without, here.
            if (!ps.hasBlockEntity()) Block.dropResources(ps, level, p);
            shaped = ps.getFluidState().createLegacyBlock();
        }
        set(level, p, shaped);
    }

    /** Which way a two-part block's other half lies; null for a block of one part. */
    static Direction partnerSide(BlockState s) {
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return halfPartner(s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF));
        }
        if (!s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return null;
        Direction facing = s.getValue(BlockStateProperties.HORIZONTAL_FACING);
        if (s.hasProperty(BlockStateProperties.BED_PART)) return bedPartner(s.getValue(BlockStateProperties.BED_PART), facing);
        if (s.hasProperty(BlockStateProperties.CHEST_TYPE)) return chestPartner(s.getValue(BlockStateProperties.CHEST_TYPE), facing);
        return null;
    }

    /** A door's or a tall plant's other half: over the lower, under the upper. */
    static Direction halfPartner(DoubleBlockHalf half) {
        return half == DoubleBlockHalf.LOWER ? Direction.UP : Direction.DOWN;
    }

    /** A bed faces from its foot to its head: the head is ahead of the foot, the foot behind the head. */
    static Direction bedPartner(BedPart part, Direction facing) {
        return part == BedPart.FOOT ? facing : facing.getOpposite();
    }

    /** A double chest's other half, as {@code ChestBlock.getConnectedDirection} has it; none for a single chest. */
    static Direction chestPartner(ChestType type, Direction facing) {
        return switch (type) {
            case SINGLE -> null;
            case LEFT -> facing.getClockWise();
            case RIGHT -> facing.getCounterClockWise();
        };
    }

    /**
     * Takes a block's contents and settings out of the world, to be laid again with {@link #lay} where its block is
     * moved; null for a block without them. Its block entity is gone after, so writing over the block drops nothing.
     * The tag keeps the block entity's id, so what it held can be given back as drops wherever it cannot be laid.
     */
    public static CompoundTag lift(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        BlockEntity be = chunk.getBlockEntity(pos);
        if (be == null) return null;
        CompoundTag tag = be.saveWithFullMetadata();
        chunk.removeBlockEntity(pos);
        return tag;
    }

    /**
     * Lays what {@link #lift} took into the block now at {@code pos}, which was {@code original} where it was lifted.
     * Where the block there has no block entity, or one of another kind -- the block did not land, or something else
     * stands there -- what it held is dropped there instead (see {@link #spill}), never left to vanish.
     */
    public static void lay(ServerLevel level, BlockPos pos, BlockState original, CompoundTag tag) {
        if (tag == null) return;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        BlockEntity be = chunk == null ? null : level.getBlockEntity(pos);
        if (be != null && sameKind(BlockEntityType.getKey(be.getType()), tag.getString("id"))) {
            be.load(tag);
            be.setChanged();
            return;
        }
        spill(level, pos, original, tag);
    }

    /** Whether a block entity of the kind {@code have} takes a tag saved with the id {@code saved}; no id takes any. */
    static boolean sameKind(ResourceLocation have, String saved) {
        if (saved == null || saved.isEmpty()) return true;
        ResourceLocation want = ResourceLocation.tryParse(saved);
        return want != null && want.equals(have);
    }

    /**
     * What a lifted block held, given back as drops at {@code pos}: its block entity is made again from the tag, as the
     * block {@code original} it was lifted from, and a container's contents are dropped from it; anything else drops
     * what its block drops with that block entity (a shulker box with its contents, a banner with its pattern). The
     * block itself is dropped too where it does not stand at {@code pos}. One line in the log says so.
     */
    public static void spill(ServerLevel level, BlockPos pos, BlockState original, CompoundTag tag) {
        if (tag == null) return;
        BlockPos at = pos.immutable();
        String id = tag.getString("id");
        LevelChunk chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        if (chunk == null) {
            GeysersMod.LOGGER.warn("Quake: what a {} at {} held could not be laid back, and its chunk is gone; lost", id, at);
            return;
        }
        BlockEntity standIn = BlockEntity.loadStatic(at, original, tag);
        if (standIn == null) {
            GeysersMod.LOGGER.warn("Quake: what a {} at {} held could not be laid back nor made again; lost", id, at);
            return;
        }
        standIn.setLevel(level);
        boolean standing = chunk.getBlockState(at).is(original.getBlock());
        if (standIn instanceof Container container) {
            Containers.dropContents(level, at, container);
            if (!standing) Block.dropResources(original, level, at, standIn);
        } else {
            Block.dropResources(original, level, at, standIn);
        }
        GeysersMod.LOGGER.info("Quake: what a {} at {} held could not be laid back where its block was moved; dropped there", id, at);
    }

    /** Whether every chunk within a tree's reach of a position is in memory. */
    public static boolean around(ServerLevel level, BlockPos pos) {
        for (int cx = (pos.getX() - TREE_REACH) >> 4; cx <= (pos.getX() + TREE_REACH) >> 4; cx++) {
            for (int cz = (pos.getZ() - TREE_REACH) >> 4; cz <= (pos.getZ() + TREE_REACH) >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }
}
