// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What a lake leaves above its water when it goes down a block, in a long drought (RiverRepair, lakesFallInDroughts) or
 * in the rivers' dry season (SeasonalRivers), and what it takes back when it fills again. The lake's own water goes as a
 * column is visited; what held water of its own in the top layer kept it: a fence or a slab standing in the lake stayed
 * waterlogged over the fallen lake, and the seagrass and kelp of the top layer stood on in the air, each still a block of
 * water. Now, in each column the lake goes down in, what stands in the layer that went gives its water up: a waterlogged
 * block is left dry, and a plant that lives only under water (seagrass, tall seagrass, kelp) is gone, tall seagrass both
 * its halves, a kelp cut short at the new surface ending there in a top of its own; a lily pad left on nothing goes too.
 *
 * <p>When the rains or the season come back and the lake stands at its old level again, a block left dry in that layer
 * is waterlogged again, as soon as the lake's water stands beside it at that level and under it: a dock's posts and slabs
 * stand in the water as they did before the drought, not in a dry gap in it for good. Only a block the lake itself left
 * dry ({@link LeftDry}, kept with the world): any other dry block at the water's edge -- a boat house's floor laid by a
 * command, a structure's stairs -- was built dry, and wetted, one after the other, they let the lake in. The plants
 * grow back later, over some days ({@link PlantsBack}).
 * Leaves and mangrove roots are left as they are both ways: a tree laid its leaves dry over the lake's water, and they
 * are not the lake's to wet.</p>
 *
 * <p>A lily pad floats: where there is water under the layer that goes, it comes down onto that, and up again when the water
 * is back (RiverRepair). A whole lake's lilies, taken with the layer they lay on, went in half a minute before a player's
 * eyes. Only where its column falls dry does a lily go, and a block of plain water it lay on with it, or that stood on
 * alone and ran down over the bare bed. A river down a block gives up its plants and
 * its lilies the same way, but its waterlogged blocks are left as they are: only a lake wets them again.</p>
 *
 * <p>Only the lake's top layer is looked at (and a lily pad on it): a block over the lake's water held water of its own
 * that the lake never gave it, and keeps it. Runtime only, in the lake columns the upkeep visits, a block or two a
 * column: nothing the generator lays changes.</p>
 */
public final class LakeDrying {

    private LakeDrying() {}

    /**
     * The blocks the lakes left dry (waterlogged before), kept with the world: the ones a lake come back wets again, and
     * no others. By chunk, so a chunk with none costs a lake's upkeep one look.
     */
    static final class LeftDry extends SavedData {
        private final Long2ObjectOpenHashMap<LongOpenHashSet> dry = new Long2ObjectOpenHashMap<>();
        /** The plants that went with the water, which grow back; a world saved before it has none. */
        final PlantsBack.Gone plants = new PlantsBack.Gone();

        static LeftDry load(CompoundTag tag) {
            LeftDry r = new LeftDry();
            for (long p : tag.getLongArray("Dry")) r.add(p);
            r.plants.load(tag);
            r.setDirty(false);
            return r;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            LongArrayList all = new LongArrayList();
            for (LongOpenHashSet s : dry.values()) all.addAll(s);
            tag.putLongArray("Dry", all.toLongArray());
            plants.save(tag);
            return tag;
        }

        private static long chunkOf(long pos) {
            return ChunkPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
        }

        void add(long pos) {
            if (dry.computeIfAbsent(chunkOf(pos), k -> new LongOpenHashSet()).add(pos)) setDirty();
        }

        void remove(long pos) {
            LongOpenHashSet s = dry.get(chunkOf(pos));
            if (s == null || !s.remove(pos)) return;
            if (s.isEmpty()) dry.remove(chunkOf(pos));
            setDirty();
        }

        boolean has(long pos) {
            LongOpenHashSet s = dry.get(chunkOf(pos));
            return s != null && s.contains(pos);
        }

        /** Whether any block in a chunk was left dry. */
        boolean any(int cx, int cz) {
            return dry.containsKey(ChunkPos.asLong(cx, cz));
        }
    }

    static LeftDry leftDry(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LeftDry::load, LeftDry::new, "fts_geology_lake_dried");
    }

    /** Water (the lake's own block, its flow set) is laid with no neighbour updates, as the lake is. */
    private static final int WATER_FLAGS = Block.UPDATE_CLIENTS;

    /**
     * What a block in a fallen lake's old top layer becomes: the block itself with no water in it where it was
     * waterlogged, air for a plant that lives only under water and for a lily pad, which floated on the water that went,
     * null for anything else, which is left as it is (leaves and mangrove roots too, see {@link #treesOwn}).
     */
    static BlockState dried(BlockState s) {
        if (underwaterPlant(s) || s.is(Blocks.LILY_PAD)) return Blocks.AIR.defaultBlockState();
        if (s.hasProperty(BlockStateProperties.WATERLOGGED) && s.getValue(BlockStateProperties.WATERLOGGED) && !treesOwn(s)) {
            return s.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return null;
    }

    /**
     * What a block in a refilled lake's top layer becomes: the block itself waterlogged where it could hold water and
     * held none, null for anything else (leaves and mangrove roots too, see {@link #treesOwn}). A double slab has the
     * property but is a full block, and the game lets no water into it.
     */
    static BlockState wetAgain(BlockState s) {
        if (s.hasProperty(SlabBlock.TYPE) && s.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) return null;
        if (s.hasProperty(BlockStateProperties.WATERLOGGED) && !s.getValue(BlockStateProperties.WATERLOGGED) && !treesOwn(s)) {
            BlockState wet = s.setValue(BlockStateProperties.WATERLOGGED, true);
            // A campfire or a candle the water comes over is put out, as when water is poured on it.
            return wet.hasProperty(BlockStateProperties.LIT) ? wet.setValue(BlockStateProperties.LIT, false) : wet;
        }
        return null;
    }

    /**
     * A tree's part that can hold water: leaves, mangrove roots, a mangrove's propagule. A tree lays its leaves dry over
     * the lake's water (the generator waterlogs them only in still vanilla water), so whether they hold water is the
     * tree's, not the lake's: neither dried nor wetted here. Leaves go by their class as well as by the tag, so a mod's
     * untagged leaves count too.
     */
    static boolean treesOwn(BlockState s) {
        return s.getBlock() instanceof LeavesBlock || s.is(BlockTags.LEAVES)
                || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MANGROVE_PROPAGULE);
    }

    /** The plants that live only under water and are a block of water themselves: seagrass, tall seagrass, kelp. */
    static boolean underwaterPlant(BlockState s) {
        return s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT);
    }

    /** A lily pad, the game's or a mod's built on it. */
    static boolean lily(BlockState s) {
        return s.getBlock() instanceof WaterlilyBlock;
    }

    /**
     * What a block in the top layer of water down a block becomes, as {@link #dried}, and besides: the plain water under a
     * lily that went ({@code lilyGone}) goes with it, any other plain water is left (a player may have poured it), and in a
     * river (not {@code lake}) a waterlogged block keeps its water. A lily there has come down with the water, and stays.
     */
    static BlockState lowered(BlockState s, boolean lake, boolean lilyGone) {
        if (lily(s)) return null;
        if (lilyGone && s.is(Blocks.WATER)) return Blocks.AIR.defaultBlockState();
        BlockState d = dried(s);
        return d == null || lake || d.isAir() ? d : null;
    }

    /** Whether a lily can lie on a block: still water, the game's or the river's own, or a plant that lives under water. */
    static boolean bearsLily(BlockState s) {
        if (underwaterPlant(s)) return true;
        return s.getBlock() instanceof LiquidBlock && s.getValue(LiquidBlock.LEVEL) == 0
                && (s.is(Blocks.WATER) || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.RIVER_WATER.get()));
    }

    /** Moves a lily from one block to the one over or under it, with no word to the blocks round it; a player's stays the player's. */
    static void moveLily(ServerLevel level, BlockPos from, BlockPos to, BlockState left, it.unimi.dsi.fastutil.longs.LongSet placed) {
        BlockState lily = level.getBlockState(from);
        level.setBlock(to, lily, com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
        level.setBlock(from, left, com.jeladastudios.ftsgeology.compat.TakeUpFlags.QUIET);
        if (placed.contains(from.asLong())) com.jeladastudios.ftsgeology.quake.PlayerBuilt.move(level, from.asLong(), to);
    }

    /** Takes the lily at {@code y} off the water; whether one went. One a player put there ({@code placed}) stays. */
    static boolean takeLily(ServerLevel level, LevelChunk chunk, int x, int y, int z, it.unimi.dsi.fastutil.longs.LongSet placed,
                            BlockPos.MutableBlockPos m) {
        if (!lily(chunk.getBlockState(m.set(x, y, z))) || placed.contains(m.asLong())) return false;
        level.setBlock(m, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.TakeUpFlags.QUIET);
        return true;
    }

    /**
     * Dries one column of a lake or a river that is down a block: {@code top} is its surface before (its top layer of water,
     * which goes), so the new surface is a block under it. A lily pad on the old surface comes down onto the new one, a
     * player's too; where the column falls dry it goes, with a block of plain water it lay on, and is kept to grow back. {@code water} is
     * the lake's own water, laid in place of the lower half of a tall seagrass whose top half stood in the layer that
     * went. In a river (not {@code lake}) only the plants and the lilies go. A block a player put there ({@code placed}) is
     * left as it is, and so is what a player's lily lies on. A block left dry goes into {@code record}. Returns
     * how many blocks were changed.
     */
    static int column(ServerLevel level, LevelChunk chunk, int x, int z, int top, BlockState water, boolean lake,
                      it.unimi.dsi.fastutil.longs.LongSet placed, LeftDry record, BlockPos.MutableBlockPos m) {
        int changed = 0;
        BlockState s = chunk.getBlockState(m.set(x, top, z));
        if (lily(chunk.getBlockState(m.set(x, top + 1, z))) && bearsLily(s) && !placed.contains(BlockPos.asLong(x, top, z))
                && bearsLily(chunk.getBlockState(m.set(x, top - 1, z)))) {
            if (PlantsBack.on(level)) PlantsBack.remember(record, BlockPos.asLong(x, top, z), PlantsBack.kindOf(s, false));
            moveLily(level, new BlockPos(x, top + 1, z), new BlockPos(x, top, z), Blocks.AIR.defaultBlockState(), placed);
            changed = 2;
        } else {
            boolean lilyGone = takeLily(level, chunk, x, top + 1, z, placed, m);
            if (lilyGone) changed++;
            else if (lily(chunk.getBlockState(m.set(x, top + 1, z)))) return changed;
            BlockState d = lowered(s, lake, lilyGone);
            m.set(x, top, z);
            if (PlantsBack.on(level)) {
                PlantsBack.remember(record, m.asLong(), PlantsBack.kindOf(d == null || placed.contains(m.asLong()) ? null : s, lilyGone));
            }
            if (d == null || placed.contains(m.asLong())) return changed;
            // Water taken up, never pushed aside onto the ground round it (Flowing Fluids).
            level.setBlock(m, d, com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
            changed++;
            if (!d.isAir()) record.add(m.asLong());
        }
        // A tall seagrass's top half at the old surface: the lower half, under the new one, goes too. A kelp cut there
        // ends in a top of its own a block under.
        if (s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT)
                || s.is(Blocks.TALL_SEAGRASS) && s.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) {
            BlockState under = chunk.getBlockState(m.set(x, top - 1, z));
            if (under.is(Blocks.TALL_SEAGRASS) && under.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER) {
                level.setBlock(m, water, WATER_FLAGS);
                changed++;
            } else if (under.is(Blocks.KELP_PLANT)) {
                level.setBlock(m, Blocks.KELP.defaultBlockState(), WATER_FLAGS);
                changed++;
            }
        }
        return changed;
    }

    /**
     * Waterlogs again a block a drought left dry in a lake's top layer {@code top} (only one in {@code record}), once the
     * lake stands there again: water beside it at that level (the lake back up round it, or a block beside it already
     * wetted). Whatever is under it, as the lake's own water is laid again over a shore one block deep (round 383: a fence
     * on such a shore stayed dry). A dry block with no water beside it waits for a later visit, as the lake's own water
     * fills a column a visit. A block a player put there since ({@code placed}), or one that is no longer a dry block that
     * can hold water, is let go from the record and left. Returns whether the block was wetted.
     */
    static boolean refill(ServerLevel level, LevelChunk chunk, int x, int z, int top, it.unimi.dsi.fastutil.longs.LongSet placed,
                          LeftDry record, BlockPos.MutableBlockPos m) {
        long pos = m.set(x, top, z).asLong();
        if (!record.has(pos)) return false;
        BlockState wet = wetAgain(chunk.getBlockState(m));
        if (wet == null || placed.contains(pos)) {
            record.remove(pos);
            return false;
        }
        if (!waterBeside(level, chunk, x, z, top, m)) return false;
        level.setBlock(m.set(x, top, z), wet, WATER_FLAGS);
        record.remove(pos);
        return true;
    }

    /** Whether a block beside the column at height {@code y} holds water; a neighbour chunk not loaded counts as none. */
    private static boolean waterBeside(ServerLevel level, LevelChunk chunk, int x, int z, int y, BlockPos.MutableBlockPos m) {
        for (int i = 0; i < 4; i++) {
            int bx = x + (i == 0 ? 1 : i == 1 ? -1 : 0), bz = z + (i == 2 ? 1 : i == 3 ? -1 : 0);
            LevelChunk nc = (bx >> 4) == (x >> 4) && (bz >> 4) == (z >> 4) ? chunk
                    : level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
            if (nc != null && nc.getBlockState(m.set(bx, y, bz)).getFluidState().is(FluidTags.WATER)) return true;
        }
        return false;
    }
}
