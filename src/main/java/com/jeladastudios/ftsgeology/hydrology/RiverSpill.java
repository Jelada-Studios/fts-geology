package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Locale;
import java.util.PriorityQueue;

/**
 * A river let out through its bank. The rivers' water stands still (see {@link RiverWaterFluid}): it is laid at its
 * river's level and never runs. When a block beside it is taken away -- a bank dug through, blown open, or dropped
 * by a quake -- the river runs into the gap: its own water, laid a few blocks a tick from the gap down and outward
 * through whatever empty ground the gap opens onto, as far as the river's level, so the hole fills the way a hole
 * beside a river does, and no further than a river's water could reach. A hole under its bed, or in the river itself
 * where a block put into it was broken, closes with its own water at once.
 *
 * <p>Ordinary water used to be given into the gap and kept full from the river. With Flowing Fluids, whose water is
 * counted, that water ran off and was topped up without end: a spring of plain water beside every opened bank,
 * running over the river's own surface and, with a mod that wears the banks away, opening the bank further as it
 * went. Plain water that comes onto a river's surface from anywhere is taken away ({@link #absorb}): the river and it
 * do not mix. Nothing happens where the water is taken out on purpose without a block update (the mod's own reservoirs
 * and floods).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class RiverSpill {

    private RiverSpill() {}

    private static long opened, laid, refilled, absorbed;

    /** How far from a gap the river's water reaches, in blocks, and how far under the river's surface. */
    private static final int REACH = 16, DEPTH = 8;
    /**
     * The most blocks of water one gap gives, and how many are laid a tick. A pit dug beside a river five blocks
     * square and ten deep holds nearly four hundred; stopped short of filling, the water stood in it under the river's
     * level.
     */
    private static final int CAP = 1024, PER_TICK = 8;
    /** How many gaps are filled at once; past that the oldest is left as it is. */
    private static final int FILLS_KEPT = 64;

    /** One gap being filled: the water spreads from it, the lowest reachable block first, as poured water does. */
    private static final class Fill {
        final ServerLevel level;
        final int ox, oz, top, floor;
        final BlockState water;
        /** {y, order, packed position}: the lowest first, and among those the first found. */
        final PriorityQueue<long[]> open = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        final LongOpenHashSet seen = new LongOpenHashSet();
        long order;
        int count;

        Fill(ServerLevel level, BlockPos gap, int top, BlockState water) {
            this.level = level;
            this.ox = gap.getX();
            this.oz = gap.getZ();
            this.top = top;
            this.floor = top - DEPTH;
            this.water = water;
            offer(gap);
        }

        void offer(BlockPos p) {
            if (p.getY() > top || p.getY() < floor || Math.abs(p.getX() - ox) > REACH || Math.abs(p.getZ() - oz) > REACH) return;
            if (!seen.add(p.asLong())) return;
            open.add(new long[] {p.getY(), order++, p.asLong()});
        }

        /** Lays a tick's worth of water; false when the gap is full or the water can go nowhere. */
        boolean step() {
            int done = 0;
            while (done < PER_TICK && count < CAP) {
                long[] next = open.poll();
                if (next == null) return false;
                BlockPos p = BlockPos.of(next[2]);
                if (!com.jeladastudios.ftsgeology.util.Loaded.around(level, p)) return false;
                if (!takes(level.getBlockState(p))) continue;
                // Clients see it; nothing round it is woken, or every block laid would open a gap of its own.
                level.setBlock(p, water, Block.UPDATE_CLIENTS);
                count++;
                laid++;
                done++;
                offer(p.below());
                for (Direction d : Direction.Plane.HORIZONTAL) offer(p.relative(d));
                offer(p.above());
            }
            return count < CAP && !open.isEmpty();
        }
    }

    private static final ArrayDeque<Fill> FILLS = new ArrayDeque<>();

    /** Whether the river's water may be laid in a block: empty, or a plant standing in the way. */
    private static boolean takes(BlockState s) {
        return s.isAir() || TerrainProbe.isVegetation(s) && s.getFluidState().isEmpty();
    }

    /** A block next to a river's water at {@code pos} changed, at {@code from}. */
    public static void consider(ServerLevel level, BlockPos pos, BlockPos from) {
        if (!GeyserConfig.RIVER_SPILLS.get() || HydraulicsHooks.active(level)) return;
        if (from.getY() > pos.getY() || Math.abs(from.getX() - pos.getX()) + Math.abs(from.getY() - pos.getY()) + Math.abs(from.getZ() - pos.getZ()) != 1) return;
        // The blocks round both are read below: at the edge of the loaded ground one of them can lie in a chunk still
        // on its way in, and reading it would make the server thread wait for that chunk to be built.
        if (!com.jeladastudios.ftsgeology.util.Loaded.around(level, pos) || !com.jeladastudios.ftsgeology.util.Loaded.around(level, from)) return;
        FluidState here = level.getFluidState(pos);
        if (!(here.getType() instanceof RiverWaterFluid) || !here.isSource()) return;
        // Only a river lets water out: a block of its water standing alone, pushed up out of the channel on top of
        // something put into it, is no river, and kept a spring of water running off it without end.
        if (!inRiver(level, pos)) return;
        BlockState s = level.getBlockState(from);
        if (!s.isAir()) return;
        if (from.getY() < pos.getY()) {
            // A hole under the bed is filled by the river itself, with its own still water.
            level.setBlock(from, here.createLegacyBlock(), Block.UPDATE_ALL);
            opened++;
            return;
        }
        if (inChannel(level, from)) {
            // Not a gap in the bank but a hole in the river itself, where a block put into it was taken out: the river's
            // own still water closes it.
            level.setBlock(from, here.createLegacyBlock(), Block.UPDATE_ALL);
            refilled++;
            return;
        }
        // A gap just opened in the bank: the river runs into it, up to its own surface.
        int top = pos.getY();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(pos.getX(), top, pos.getZ());
        while (top - pos.getY() < 16 && level.getFluidState(m.setY(top + 1)).getType() instanceof RiverWaterFluid) top++;
        BlockState still = ModBlocks.RIVER_WATER.get().defaultBlockState().setValue(RiverWaterFluid.FLOW, 0);
        FILLS.add(new Fill(level, from, top, still));
        if (FILLS.size() > FILLS_KEPT) FILLS.removeFirst();
        opened++;
    }

    /**
     * Plain water that came onto a river's surface -- poured from a bucket, run there by another mod's counted water,
     * rained into a hollow over it -- is taken away: the river takes no water from outside, and the two, lying one on
     * the other, were drawn as two waters. Only the block straight over a river's water: beside it, at the sea or in a
     * stream running in, plain water is its own and stays.
     */
    public static void absorb(ServerLevel level, BlockPos pos, BlockPos from) {
        if (from.getY() != pos.getY() + 1 || from.getX() != pos.getX() || from.getZ() != pos.getZ()) return;
        BlockState s = level.getBlockState(from);
        if (!(s.getBlock() instanceof LiquidBlock)) return;
        FluidState f = s.getFluidState();
        if (f.getType() != Fluids.WATER && f.getType() != Fluids.FLOWING_WATER) return;
        if (!(level.getFluidState(pos).getType() instanceof RiverWaterFluid)) return;
        level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        absorbed++;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || FILLS.isEmpty()) return;
        for (Iterator<Fill> it = FILLS.iterator(); it.hasNext(); ) {
            Fill f = it.next();
            if (f.level.getServer() != event.getServer() || !f.step()) it.remove();
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        FILLS.clear();
    }

    /** Whether the rivers' water at a block is part of a river: more of it beside it at the same height. */
    static boolean inRiver(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(d)).getType() instanceof RiverWaterFluid) return true;
        }
        return false;
    }

    /**
     * Whether an empty block beside a river's water lies inside the river's channel rather than in its bank: the
     * river's water under it, or on two of its sides at its height.
     */
    static boolean inChannel(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        if (level.getFluidState(pos.below()).getType() instanceof RiverWaterFluid) return true;
        int sides = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(d)).getType() instanceof RiverWaterFluid && ++sides >= 2) return true;
        }
        return false;
    }

    public static String summary() {
        return String.format(Locale.ROOT, "river spills: %d gaps opened, %d blocks of water run into them, %d holes in a river closed, %d blocks of plain water taken off the rivers",
                opened, laid, refilled, absorbed);
    }

    public static boolean any() {
        return opened + laid + refilled + absorbed > 0;
    }

    public static void clear() {
        opened = laid = refilled = absorbed = 0;
    }
}
