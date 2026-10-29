package com.jeladastudios.ftsgeology.instrument;

import com.jeladastudios.ftsgeology.advancement.GeologyTrigger;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.LandmarkFaults;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.worldgen.OreOutcrops;
import com.jeladastudios.ftsgeology.worldgen.relief.LargeForm;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Panning a stream's bed: the light sand swirled off, the heavy grains left in the pan. Below one of the large bodies
 * its stream carries its pieces down, and the pan finds the finest of them farther down than the float on the banks: gold
 * below a reef, green malachite below a porphyry, fewer the farther down. A stream off a mountain belt's gold-bearing
 * rock leaves a speck now and then whatever lies up it. What the pan holds besides tells the rock the stream drains.
 *
 * <p>A spot gives less each time it is panned, as a real bar does: the gold in it was there once.</p>
 */
public final class Panning {

    private Panning() {}

    /** How deep the water may stand over the bed. */
    private static final int DEEPEST = 2;
    /** Within how far of a stream's middle line its carried pieces settle. */
    private static final double SETTLED = 3.0;
    /** The chance of gold in a pan right below a reef, falling to nothing at the end of the pieces' way. */
    private static final double REEF_GOLD = 0.75;
    /** The chance of a speck in a pan from a mountain belt's stream. */
    private static final double BELT_GOLD = 0.06;
    /** How much each time a spot has been panned leaves of its chances. */
    private static final double WORKED = 0.6;
    /** A spot is this much of the bed, in blocks a side. */
    private static final int SPOT = 8;

    /** The bed a pan dipped into this water would scoop: loose ground no more than two blocks under it; null if none. */
    public static BlockPos bed(Level level, BlockPos water) {
        if (!level.getFluidState(water).is(FluidTags.WATER)) return null;
        BlockPos.MutableBlockPos m = water.mutable();
        for (int d = 0; d <= DEEPEST; d++) {
            m.move(0, -1, 0);
            BlockState s = level.getBlockState(m);
            if (s.getFluidState().is(FluidTags.WATER) && !s.isSolid()) continue;
            return loose(s) ? m.immutable() : null;
        }
        return null;
    }

    private static boolean loose(BlockState s) {
        return s.is(Blocks.GRAVEL) || s.is(BlockTags.SAND) || s.is(Blocks.CLAY) || s.is(BlockTags.DIRT)
                || s.is(Blocks.MUD) || s.is(ModBlocks.GOLD_GRAVEL.get());
    }

    /** What the stream carries down to a bed, from what lies up it: worked out off the server thread. */
    private record Carried(OreOutcrops.Kind kind, OreOutcrops.Body body, double along, boolean belt, FaultType setting) {}

    /** What came up in a pan: the gold in it, the heavy grains, what they tell (null if nothing), and if the spot is spent. */
    public record Outcome(int gold, Component heavy, Component found, boolean workedOut) {}

    /** Pans the bed: what is in the pan is given and told to the player when it is worked out. */
    public static void pan(ServerLevel level, ServerPlayer player, BlockPos bed) {
        swirl(level, bed).thenAcceptAsync(o -> {
                    if (!player.hasDisconnected()) give(level, player, bed, o);
                }, level.getServer())
                .exceptionally(t -> null);
    }

    /**
     * Pans the bed, the spot counted as panned once more: what comes up, handed back on the server thread. For the pan,
     * and for a test without a player.
     */
    public static CompletableFuture<Outcome> swirl(ServerLevel level, BlockPos bed) {
        boolean placer = level.getBlockState(bed).is(ModBlocks.GOLD_GRAVEL.get());
        // The plates read here, where the level may be asked for its biomes; the bodies up the stream off the thread.
        PlateSample s = LandmarkFaults.sample(level, bed.getX(), bed.getZ());
        boolean belt;
        if (Relief.active()) belt = LargeForm.beltAt(Relief.seed(), Relief.params(), bed.getX(), bed.getZ()) > 0.4
                || LargeForm.wornAt(Relief.seed(), Relief.params(), bed.getX(), bed.getZ()) > 0.4;
        else belt = s.faultType() == FaultType.CONVERGENT_COLLISION && s.faultDistance() < 600;
        FaultType setting = s.faultType();
        return CompletableFuture.supplyAsync(() -> carried(level, bed, belt, setting), Util.backgroundExecutor())
                .thenApplyAsync(c -> {
                    Workings w = Workings.of(level);
                    Outcome o = outcome(level, bed, placer, c, w.worked(bed));
                    w.work(bed);
                    return o;
                }, level.getServer());
    }

    private static Carried carried(ServerLevel level, BlockPos bed, boolean belt, FaultType setting) {
        int x = bed.getX(), z = bed.getZ();
        OreOutcrops.Body best = null;
        double bestAlong = Double.MAX_VALUE;
        if (OreOutcrops.active(level)) {
            for (OreOutcrops.Body b : OreOutcrops.near(level, x, z, OreOutcrops.FLOAT_REACH + 320)) {
                List<OreOutcrops.Seg> path = OreOutcrops.path(b);
                if (path.isEmpty()) continue;
                double[] ap = OreOutcrops.alongPath(path, x + 0.5, z + 0.5);
                if (ap[1] >= OreOutcrops.FLOAT_REACH || ap[1] >= bestAlong) continue;
                if (ap[0] > half(path, x + 0.5, z + 0.5) + SETTLED) continue;
                best = b;
                bestAlong = ap[1];
            }
        }
        return new Carried(best == null ? null : best.kind(), best, bestAlong, belt, setting);
    }

    /** The half width of the stream at its nearest length to a point. */
    private static double half(List<OreOutcrops.Seg> path, double x, double z) {
        double best = Double.MAX_VALUE, half = 0;
        for (OreOutcrops.Seg s : path) {
            double lx = s.ex() - s.x(), lz = s.ez() - s.z(), len2 = lx * lx + lz * lz;
            double px = x - s.x(), pz = z - s.z();
            double t = len2 < 1e-6 ? 0 : Math.max(0, Math.min(1, (px * lx + pz * lz) / len2));
            double d = Math.hypot(px - t * lx, pz - t * lz);
            if (d < best) {
                best = d;
                half = s.half();
            }
        }
        return half;
    }

    private static Outcome outcome(ServerLevel level, BlockPos bed, boolean placer, Carried c, int worked) {
        double left = Math.pow(WORKED, worked);
        int gold = 0;
        Component found = null;
        if (placer) {
            // The bed's own gold-bearing gravel: the reef's gold come to rest.
            gold = Math.max(0, 3 - worked) + (level.random.nextDouble() < left ? 1 : 0);
            if (gold > 0) found = Component.translatable("pan.fts_geology.placer", gold).withStyle(ChatFormatting.GOLD);
        }
        if (c.body != null) {
            double near = 1.0 - c.along / OreOutcrops.FLOAT_REACH;
            int dx = c.body.x() - bed.getX(), dz = c.body.z() - bed.getZ();
            Component dir = Component.translatable("prospect.fts_geology.dir." + Prospecting.bearing(dx, dz));
            int up = Math.max(10, (int) Math.round(c.along / 10.0) * 10), crow = (int) Math.round(Math.hypot(dx, dz));
            if (c.kind == OreOutcrops.Kind.REEF) {
                double p = REEF_GOLD * near * left;
                int more = level.random.nextDouble() < p ? 1 + (level.random.nextDouble() < p / 2 ? 1 : 0) : 0;
                gold += more;
                if (more > 0 || found == null) {
                    found = Component.translatable(more > 0 ? "pan.fts_geology.reef" : "pan.fts_geology.reef_trace",
                            up, crow, dir).withStyle(more > 0 ? ChatFormatting.GOLD : ChatFormatting.YELLOW);
                }
            } else if (found == null && level.random.nextDouble() < 0.5 + 0.5 * near * left) {
                found = Component.translatable("pan.fts_geology.porphyry", up, crow, dir).withStyle(ChatFormatting.YELLOW);
            }
        }
        if (gold == 0 && c.belt && level.random.nextDouble() < BELT_GOLD * left) {
            gold = 1;
            found = Component.translatable("pan.fts_geology.belt").withStyle(ChatFormatting.GOLD);
        }
        return new Outcome(gold, Component.translatable("pan.fts_geology.heavy." + heavy(c)).withStyle(ChatFormatting.GRAY), found,
                worked >= 4);
    }

    private static void give(ServerLevel level, ServerPlayer player, BlockPos bed, Outcome o) {
        player.sendSystemMessage(o.heavy());
        if (o.found() != null) {
            player.sendSystemMessage(o.found());
            FieldNotebook.find(player, o.found(), bed);
        } else {
            player.sendSystemMessage(Component.translatable(o.workedOut() ? "pan.fts_geology.worked" : "pan.fts_geology.nothing")
                    .withStyle(ChatFormatting.GRAY));
        }
        if (o.gold() > 0) {
            ItemStack nuggets = new ItemStack(Items.GOLD_NUGGET, o.gold());
            if (!player.getInventory().add(nuggets)) player.drop(nuggets, false);
            level.playSound(null, bed, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.6f, 1.8f);
            GeologyTrigger.award(player, "pan_gold");
        }
        GeologyTrigger.award(player, "pan");
    }

    /** What else stays in the pan: the heavy minerals of the rock the stream drains. */
    private static String heavy(Carried c) {
        if (c.belt) return "garnet";
        return switch (c.setting) {
            case DIVERGENT, CONVERGENT_SUBDUCTION -> "magnetite";
            default -> "plain";
        };
    }

    /** How many times each spot of the world's stream beds has been panned. */
    static final class Workings extends SavedData {
        private static final String NAME = "fts_geology_pan";
        private static final int MOST = 200_000;
        private final Long2IntOpenHashMap times = new Long2IntOpenHashMap();

        static Workings of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Workings::new, Workings::load, null), NAME);
        }

        private static long spot(BlockPos p) {
            return ((long) Math.floorDiv(p.getX(), SPOT) << 32) ^ (Math.floorDiv(p.getZ(), SPOT) & 0xFFFFFFFFL);
        }

        int worked(BlockPos p) {
            return times.get(spot(p));
        }

        void work(BlockPos p) {
            // A world panned over and over forgets its oldest spots: what is kept is bounded, not exact.
            if (times.size() >= MOST) times.clear();
            times.addTo(spot(p), 1);
            setDirty();
        }

        static Workings load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Workings w = new Workings();
            ListTag list = tag.getList("Spots", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag e = list.getCompound(i);
                w.times.put(e.getLong("K"), e.getInt("N"));
            }
            return w;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (var e : times.long2IntEntrySet()) {
                CompoundTag c = new CompoundTag();
                c.putLong("K", e.getLongKey());
                c.putInt("N", e.getIntValue());
                list.add(c);
            }
            tag.put("Spots", list);
            return tag;
        }
    }
}
