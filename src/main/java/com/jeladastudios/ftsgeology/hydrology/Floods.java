// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Water that stands for a while where it does not belong and then goes: the wave out of a broken dam, a river over its
 * banks in a long rain.
 *
 * <p>It is laid as the rivers' own still water, so it does not run off or spread (and another mod's water is not set
 * moving by it), a layer at a time up from the water it rose from, over open ground only: into the air of a valley and
 * over its grass, never through a wall. It is taken back from the top a layer at a time, and where it stood on soil it
 * leaves some of it mud, which dries as the mud of a hollow does (with {@code soilWaterChangesGround}; see
 * {@link SoilWater#floodMud}). The ground is not moved: a flood leaves a little mud and nothing else.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Floods {

    private Floods() {}

    /** Share of the ground a flood stood on that it leaves as mud. */
    private static final double MUD_SHARE = 0.35;

    static final class Surge {
        /** The water laid, a layer each, from the bottom. */
        final List<LongArrayList> layers = new ArrayList<>();
        /** When its top layer goes, and the ticks between one layer going and the next. */
        long recedeAt;
        int every;
        String why = "";
        /** What laid it, for a flood that goes on while its cause lasts (see {@link #extend}); empty for one that does not. */
        String key = "";
        /** Laid along its channel (see {@link #besideChannel}); a river's rise from before that is let go (see {@link #extend}). */
        boolean banded = true;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            ListTag l = new ListTag();
            for (LongArrayList layer : layers) l.add(new LongArrayTag(layer.toLongArray()));
            t.put("Layers", l);
            t.putLong("RecedeAt", recedeAt);
            t.putInt("Every", every);
            t.putString("Why", why);
            t.putString("Key", key);
            t.putBoolean("Banded", banded);
            return t;
        }

        static Surge load(CompoundTag t) {
            Surge s = new Surge();
            for (Tag layer : t.getList("Layers", Tag.TAG_LONG_ARRAY)) s.layers.add(new LongArrayList(((LongArrayTag) layer).getAsLongArray()));
            s.recedeAt = t.getLong("RecedeAt");
            s.every = t.getInt("Every");
            s.why = t.getString("Why");
            s.key = t.getString("Key");
            s.banded = t.getBoolean("Banded");
            return s;
        }
    }

    static final class Store extends SavedData {
        final List<Surge> all = new ArrayList<>();
        /** Every block of water the surges hold, for the question asked of each river column; made again after a change. */
        private LongOpenHashSet index;

        LongOpenHashSet index() {
            if (index == null) {
                LongOpenHashSet made = new LongOpenHashSet();
                for (Surge s : all) for (LongArrayList layer : s.layers) made.addAll(layer);
                index = made;
            }
            return index;
        }

        /** The surges' water changed: saved, and the index made again when next asked. */
        void changed() {
            index = null;
            setDirty();
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (Tag t : tag.getList("Surges", Tag.TAG_COMPOUND)) s.all.add(Surge.load((CompoundTag) t));
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Surge s : all) list.add(s.save());
            tag.put("Surges", list);
            return tag;
        }
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_floods");
    }

    private static long laid, gone, mud, surges;

    /**
     * Whether a block is water a flood, a river's seasonal high water or a rain pond laid and will take back. Server
     * thread.
     */
    public static boolean isFloodWater(ServerLevel level, BlockPos pos) {
        if (!floodWater(level.getBlockState(pos))) return false;
        if (HydraulicsHooks.owns(level, pos.getX() >> 4, pos.getZ() >> 4)) return false;
        Store st = level.getDataStorage().get(Store::load, "fts_geology_floods");
        return st != null && !st.all.isEmpty() && st.index().contains(pos.asLong());
    }

    public static void clear() {
        laid = gone = mud = surges = 0;
    }

    /** Open to a flood: air, or a plant in the way. */
    static boolean open(BlockState s) {
        return s.isAir() || s.canBeReplaced() && s.getFluidState().isEmpty() && !s.hasBlockEntity();
    }

    private static boolean floor(BlockState s) {
        return !s.getFluidState().isEmpty() || !s.isAir() && !s.canBeReplaced();
    }

    /**
     * Water at the sea's level or under it: the sea, or a river's water where it meets the sea. The sea takes whatever
     * a river brings down, so a flood never stands on it: a river's high water in spring, risen from its tops at the sea's
     * level, stood a block over the sea round every mouth, a sheet with an edge like a pane of glass.
     */
    private static boolean atSea(BlockState s, BlockPos b, int sea) {
        return b.getY() < sea && !s.getFluidState().isEmpty();
    }

    /**
     * The layers of water a flood of {@code height} blocks would stand in, over the water at {@code tops} (each the top
     * water block of a column of the river it rises from): up to {@code reach} blocks from {@code centre}, at most
     * {@code most} blocks of water, only where {@code allowed} says. Each layer spreads over open ground that its own
     * floor holds up -- ground, water, or the layer under it -- so it fills a valley's floor and stops at its sides, and
     * never runs down off a drop. Nothing stands on the sea ({@link #atSea}).
     */
    public static List<LongOpenHashSet> spread(ServerLevel level, List<BlockPos> tops, int height, BlockPos centre, int reach, int most,
                                               java.util.function.LongPredicate allowed) {
        List<LongOpenHashSet> layers = new ArrayList<>();
        LongOpenHashSet under = new LongOpenHashSet();
        int total = 0, sea = level.getSeaLevel();
        for (int k = 1; k <= height && total < most; k++) {
            LongOpenHashSet layer = new LongOpenHashSet();
            LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
            for (BlockPos t : tops) {
                BlockPos p = t.above(k);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p) || !open(level.getBlockState(p)) || !allowed.test(p.asLong())) continue;
                BlockPos b = p.below();
                BlockState bs = level.getBlockState(b);
                if (!under.contains(b.asLong()) && (!floor(bs) || atSea(bs, b, sea))) continue;
                if (layer.add(p.asLong())) todo.enqueue(p.asLong());
            }
            while (!todo.isEmpty() && total + layer.size() < most) {
                BlockPos p = BlockPos.of(todo.dequeueLong());
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = p.relative(d);
                    long nk = n.asLong();
                    if (layer.contains(nk) || Math.max(Math.abs(n.getX() - centre.getX()), Math.abs(n.getZ() - centre.getZ())) > reach) continue;
                    if (!allowed.test(nk) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
                    if (!open(level.getBlockState(n))) continue;
                    BlockPos b = n.below();
                    BlockState bs = level.getBlockState(b);
                    if (!under.contains(b.asLong()) && (!floor(bs) || atSea(bs, b, sea))) continue;
                    layer.add(nk);
                    todo.enqueue(nk);
                }
            }
            if (layer.isEmpty()) break;
            total += layer.size();
            layers.add(layer);
            under = layer;
        }
        return layers;
    }

    /**
     * Only the columns a river over its banks may cover: within {@code widen} times its channel's half width of the
     * channel's middle line, and {@code beyond} blocks more. Not a lake, which rises as a whole or not at all, and nothing
     * where the network is not worked out yet. Without it a rise spread over every flat column in reach, out to the edges
     * of the square looked at.
     */
    public static java.util.function.LongPredicate besideChannel(double widen, double beyond) {
        it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap seen = new it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap();
        return k -> {
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            long column = ((long) x << 32) | (z & 0xFFFFFFFFL);
            if (seen.containsKey(column)) return seen.get(column);
            RiverNetwork.At a = RiverNetwork.at(x, z);
            boolean ok = !a.lake() && a.distance() <= a.halfWidth() * widen + beyond;
            seen.put(column, ok);
            return ok;
        };
    }

    /**
     * Lays a flood's layers, from the bottom, and keeps them: after {@code holdTicks} its top layer goes, then the next
     * every {@code everyTicks}. Returns the blocks of water laid.
     */
    public static int surge(ServerLevel level, List<LongOpenHashSet> layers, int holdTicks, int everyTicks, String why) {
        return surge(level, layers, holdTicks, everyTicks, why, "");
    }

    /**
     * A flood that lasts while what laid it does, by {@code key}: if one is standing, it is held on {@code holdTicks}
     * more (and nothing is laid); true if there was one.
     */
    public static boolean extend(ServerLevel level, String key, int holdTicks) {
        Store st = level.getDataStorage().get(Store::load, "fts_geology_floods");
        if (st == null) return false;
        for (Surge s : st.all) {
            if (!s.key.equals(key)) continue;
            // A river's rise laid before it kept to its channel: over all the flat ground in reach, a square of water
            // round the head of a river on a plain. It goes down now, and is laid again along the channel after.
            if (!s.banded && (key.startsWith("season ") || key.startsWith("rain "))) {
                s.recedeAt = Math.min(s.recedeAt, level.getGameTime());
                st.setDirty();
                return true;
            }
            s.recedeAt = Math.max(s.recedeAt, level.getGameTime() + holdTicks);
            st.setDirty();
            return true;
        }
        return false;
    }

    public static int surge(ServerLevel level, List<LongOpenHashSet> layers, int holdTicks, int everyTicks, String why, String key) {
        if (layers.isEmpty()) return 0;
        long t0 = System.nanoTime();
        Surge s = new Surge();
        s.key = key;
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        int n = 0;
        for (LongOpenHashSet layer : layers) {
            LongArrayList put = new LongArrayList();
            for (long k : layer) {
                BlockPos p = BlockPos.of(k);
                if (!open(level.getBlockState(p))) continue;
                level.setBlock(p, water, Block.UPDATE_CLIENTS);
                put.add(k);
            }
            if (!put.isEmpty()) s.layers.add(put);
            n += put.size();
        }
        if (s.layers.isEmpty()) return 0;
        s.recedeAt = level.getGameTime() + holdTicks;
        s.every = Math.max(20, everyTicks);
        s.why = why;
        Store st = store(level);
        st.all.add(s);
        st.changed();
        laid += n;
        surges++;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("flood ({}): {} blocks of water in {} layers, going in {} s ({} ms)", why, n, s.layers.size(), holdTicks / 20,
                (System.nanoTime() - t0) / 1_000_000);
        return n;
    }

    /** Whether a block is a flood's water still standing. */
    private static boolean floodWater(BlockState s) {
        return s.getFluidState().getType() instanceof RiverWaterFluid && s.getFluidState().isSource()
                && s.getFluidState().getValue(RiverWaterFluid.FLOW) == 0;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.getGameTime() % 20 != 0) return;
        Store st = level.getDataStorage().get(Store::load, "fts_geology_floods");
        if (st == null || st.all.isEmpty()) return;
        long now = level.getGameTime();
        if (HydraulicsHooks.active(level) && handOver(level, st)) st.changed();
        st.all.removeIf(s -> {
            if (s.layers.stream().allMatch(LongArrayList::isEmpty)) return true;
            if (now < s.recedeAt) return false;
            if (!recede(level, s)) {
                s.recedeAt = now + UNREACHED_WAIT;      // none of it loaded: no need to go over it every second
                return false;
            }
            st.changed();
            if (s.layers.isEmpty()) {
                com.jeladastudios.ftsgeology.util.Diagnostics.info("flood ({}) gone", s.why);
                return true;
            }
            return false;
        });
    }

    /**
     * Gives the water left standing in the chunks a registered hydraulics runs over to it: forgotten, not taken back. The
     * blocks stay as they are, theirs to drain; no mud, no news of it. A layer emptied stays in its place, so the one under
     * it is still the bottom. True if any was given over.
     */
    private static boolean handOver(ServerLevel level, Store st) {
        it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap owned = new it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap();
        int given = 0;
        for (Surge s : st.all) {
            for (LongArrayList layer : s.layers) {
                int before = layer.size();
                layer.removeIf((long k) -> {
                    int x = BlockPos.getX(k) >> 4, z = BlockPos.getZ(k) >> 4;
                    long c = net.minecraft.world.level.ChunkPos.asLong(x, z);
                    if (!owned.containsKey(c)) owned.put(c, HydraulicsHooks.owns(level, x, z));
                    return owned.get(c);
                });
                given += before - layer.size();
            }
        }
        if (given > 0) com.jeladastudios.ftsgeology.util.Diagnostics.info("floods: {} blocks of standing water given over to the hydraulics", given);
        return given > 0;
    }

    /** Ticks until a surge none of whose top layer is loaded is looked at again. */
    private static final int UNREACHED_WAIT = 600;

    /** Takes back the top layer of a surge, where its ground is loaded; the rest of it waits. False where none of it was. */
    private static boolean recede(ServerLevel level, Surge s) {
        int i = s.layers.size() - 1;
        LongArrayList top = s.layers.get(i);
        boolean bottom = i == 0;
        LongArrayList left = new LongArrayList();
        for (int j = 0; j < top.size(); j++) {
            long k = top.getLong(j);
            BlockPos p = BlockPos.of(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.around(level, p)) {
                left.add(k);
                continue;
            }
            if (floodWater(level.getBlockState(p))) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                gone++;
                HydraulicsHooks.moved(level, p.getX() >> 4, p.getZ() >> 4,
                        com.jeladastudios.ftsgeology.api.RiverBlocksChangedEvent.Cause.RECEDE);
            }
            if (bottom && level.random.nextDouble() < MUD_SHARE && SoilWater.floodMud(level, p.below())) mud++;
        }
        if (left.isEmpty()) {
            s.layers.remove(i);
            s.recedeAt = level.getGameTime() + s.every;
            return true;
        }
        boolean any = left.size() < top.size();
        s.layers.set(i, left);
        return any;
    }

    public static String summary() {
        return String.format(Locale.ROOT, "floods: %d surges, %d blocks of water laid, %d taken back, %d blocks of mud left", surges, laid, gone, mud);
    }

    public static boolean any() {
        return surges > 0;
    }

    /** Whether any flood stands in the world now. */
    public static boolean standing(Level level) {
        if (!(level instanceof ServerLevel sl)) return false;
        Store st = sl.getDataStorage().get(Store::load, "fts_geology_floods");
        return st != null && !st.all.isEmpty();
    }
}
