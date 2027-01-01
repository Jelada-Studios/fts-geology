// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.lava.LakeLook;
import com.jeladastudios.ftsgeology.volcano.lava.LakeRule;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The crater lava lakes that stay molten (round 375, the owner's fourth point): about one crater in five
 * ({@link LakeLook#permanent}) keeps the lake a lava flow filled in it after the vent has stopped, as Erta Ale and
 * Nyiragongo have kept theirs for decades.
 *
 * <p>A lake is nothing but the top molten block of each of its columns, as the flow last wrote it, and the look of
 * its face ({@link LakeLook}): plates of crust that drift across it from its vent towards its outlet, open cracks
 * between them, a ragged rim of hot crust at its shore. Every {@link #EVERY} ticks the columns in loaded chunks whose
 * look has moved on are written again (a few at a time: the plates drift a few centimetres a second); nothing is
 * modelled under them, so a lake costs the server next to nothing. Its blocks count as owned
 * ({@link MoltenLavaBlock}'s orphan rule leaves them be). Kept in the level's saved data, so a lake outlives a
 * restart. A column whose top block is no longer molten lava (a player dug it, or something else was built there) is
 * let go. A new flow started in the crater takes the lake over ({@link #release}).</p>
 *
 * <p>Round 395: a lake is one pool object with its fate ({@link LakeRule}): a volcano's that is active keeps it
 * molten; a dormant one's crusts over slowly into a lid of hot crust from its shore inwards, on the lake's own clock
 * (which the lava timelapse speeds as it does the crust's cooling), the melt kept under it, until a new flow blows the
 * lid apart. Only the top block of each column is ever written.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class LavaLakes extends SavedData {

    private static final String NAME = GeysersMod.MODID + "_lava_lakes";
    /** Ticks between two looks at a lake's column. */
    static final int EVERY = 100;
    /**
     * Slices the columns are looked at in, one slice every {@code EVERY / SLICES} ticks (round 395): a caldera's lake of
     * three thousand columns took 2 to 3 ms in one look.
     */
    static final int SLICES = 10;

    /**
     * One lake: its vent, the way its plates drift, its seed, its columns' top blocks and distance to the shore, its
     * fate ({@link LakeRule#MOLTEN} or {@link LakeRule#LID}) and its own age, game ticks (times the timelapse).
     */
    static final class Lake {
        final int vx, vz;
        final double dirX, dirZ;
        final long seed;
        final long[] tops;
        final byte[] edge;
        /**
         * The ground under each column's melt, eighths of a block (round 407), so that the next eruption takes the lake
         * in as the melt it is and not as ground to pour on; {@link #NO_BED} where it is not known (a lake kept by an
         * older version), read from the blocks then ({@link #bed}).
         */
        final int[] beds;
        final byte fate;
        long age;
        /**
         * How many blocks its face is to stand under where its flow left it (round 418): a flank eruption drains it from
         * below, and it rises back when that is over; and how many each column stands under it now.
         */
        int low;
        byte[] down;

        Lake(int vx, int vz, double dirX, double dirZ, long seed, long[] tops, byte[] edge, int[] beds, byte fate, long age) {
            this.vx = vx;
            this.vz = vz;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.seed = seed;
            this.tops = tops;
            this.edge = edge;
            this.beds = beds;
            this.fate = fate;
            this.age = age;
            this.down = new byte[tops.length];
        }
    }

    /** A bed not known. */
    static final int NO_BED = Integer.MIN_VALUE;
    /** How far down a lake with no bed kept is looked through for its floor, blocks. */
    private static final int BED_LOOK = 24;

    private final List<Lake> lakes = new ArrayList<>();
    /** The longest and the summed time of the looks at the lakes since the last report, ns, and the looks made. */
    private long worstNanos, sumNanos, looks;
    /** Every lake column, {@link #col}, for the owner's question. */
    private final LongOpenHashSet owned = new LongOpenHashSet();

    static long col(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static LavaLakes of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(LavaLakes::load, LavaLakes::new, NAME);
    }

    /** Whether a lake holds column {@code (x, z)} of a level. */
    public static boolean owns(ServerLevel level, int x, int z) {
        LavaLakes l = of(level);
        return !l.owned.isEmpty() && l.owned.contains(col(x, z));
    }

    /**
     * A new lake: its vent, drift, seed, its columns' top blocks ({@link BlockPos#asLong}), their edge distances and
     * the ground under them ({@link Lake#beds}), its fate ({@link LakeRule}), and {@code age} game ticks on its own
     * clock (round 399: a dome's, its lid mostly closed).
     */
    static void add(ServerLevel level, int vx, int vz, double dirX, double dirZ, long seed, long[] tops, byte[] edge, int[] beds,
                    byte fate, long age) {
        if (tops.length == 0) return;
        LavaLakes l = of(level);
        l.lakes.add(new Lake(vx, vz, dirX, dirZ, seed, tops, edge, beds, fate, Math.max(0L, age)));
        for (long p : tops) l.owned.add(col(BlockPos.getX(p), BlockPos.getZ(p)));
        l.setDirty();
    }

    /**
     * Has the open lakes whose vent lies within {@code r} blocks of {@code (x, z)} stand {@code by} blocks under where
     * their flow left them (round 418): each column moves a block at its next look, so a lake sinks or rises over some
     * seconds. A lake under a closed lid stays.
     */
    static void lower(ServerLevel level, int x, int z, int r, int by) {
        LavaLakes l = of(level);
        for (Lake k : l.lakes) {
            if (k.fate == LakeRule.LID || k.low == by || Math.hypot(k.vx - x, k.vz - z) > r) continue;
            k.low = by;
            l.setDirty();
        }
    }

    /**
     * Moves one column of a lake a block towards where it is to stand ({@link #lower}); its top block now, or null where
     * it did not move: its bed is reached, or something lies on it. {@code s} is what stands at its top.
     */
    private static BlockPos move(ServerLevel level, BlockPos.MutableBlockPos m, Lake k, int i, BlockState s) {
        BlockPos top = BlockPos.of(k.tops[i]);
        if (k.down[i] < k.low) {
            BlockPos to = top.below();
            BlockState under = level.getBlockState(to);
            if (to.getY() * 8 < bed(level, m, k, i) || !(under.is(ModBlocks.MOLTEN_LAVA.get()) || LavaFlow.lidRock(under))
                    || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, to)) return null;
            level.setBlock(to, s, Block.UPDATE_CLIENTS);
            level.setBlock(top, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            k.down[i]++;
            return to;
        }
        BlockPos to = top.above();
        k.down[i]--;
        BlockState on = level.getBlockState(to);
        if (!on.isAir() && !on.is(ModBlocks.VOLCANIC_ASH.get()) && !on.is(Blocks.SNOW)
                || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, to)) return null;
        level.setBlock(to, s, Block.UPDATE_CLIENTS);
        level.setBlock(top, s.setValue(MoltenLavaBlock.LAYERS, 8), Block.UPDATE_CLIENTS);
        return to;
    }

    /** The distance from {@code (x, z)} to a lake's nearest column still held, squared; infinite for a lake with none. */
    private static double near2(Lake k, int x, int z) {
        double best = Double.POSITIVE_INFINITY;
        for (long p : k.tops) {
            if (p == Long.MIN_VALUE) continue;
            double dx = BlockPos.getX(p) - x, dz = BlockPos.getZ(p) - z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    /**
     * Lets go of every lake a new flow with its vent at {@code (x, z)} takes over ({@link
     * com.jeladastudios.ftsgeology.volcano.lava.LidRule#takesLake}; {@code pitColumns} of the pit its vent went to the
     * floor of, with {@code pit}): it pours into the lake and answers for it now. Returns the lakes let go, which the
     * flow keeps in mind ({@code LavaFlow.takeLakes}).
     */
    static List<Lake> release(ServerLevel level, int x, int z, boolean pit, int pitColumns) {
        LavaLakes l = of(level);
        List<Lake> gone = new ArrayList<>();
        for (Iterator<Lake> it = l.lakes.iterator(); it.hasNext(); ) {
            Lake k = it.next();
            if (!com.jeladastudios.ftsgeology.volcano.lava.LidRule.takesLake(near2(k, x, z), pit, pitColumns)) continue;
            for (long p : k.tops) if (p != Long.MIN_VALUE) l.owned.remove(col(BlockPos.getX(p), BlockPos.getZ(p)));
            it.remove();
            gone.add(k);
        }
        if (!gone.isEmpty()) l.setDirty();
        return gone;
    }

    /**
     * The columns, as {@link #col} packs them, of the lakes a flow asked at {@code (x, z)} would take over ({@link
     * com.jeladastudios.ftsgeology.volcano.lava.LidRule#takesLake}, with the pit found so far), and the ground under
     * their melt, eighths of a block (round 406; round 407, the ground and not the lake's face): the search for its
     * crater looks through the melt to the floor, as it does through a crater's vanilla lava, so that a lake level with
     * its brim still lies in its crater. Null for none.
     */
    static it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap bedsUnder(ServerLevel level, int x, int z, boolean pit, int pitColumns) {
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap out = null;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Lake k : of(level).lakes) {
            if (!com.jeladastudios.ftsgeology.volcano.lava.LidRule.takesLake(near2(k, x, z), pit, pitColumns)) continue;
            if (out == null) out = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
            for (int i = 0; i < k.tops.length; i++) {
                long p = k.tops[i];
                if (p != Long.MIN_VALUE) out.put(col(BlockPos.getX(p), BlockPos.getZ(p)), bed(level, m, k, i));
            }
        }
        return out;
    }

    /**
     * The ground under column {@code i} of a lake, eighths of a block: as it was kept, or, for a lake kept by an older
     * version, down through the lava and the rock a flow writes under a lake's face, to the first other block, no
     * further than the floor of the crater the flow poured into where that is known, and one block down at least.
     */
    static int bed(ServerLevel level, BlockPos.MutableBlockPos m, Lake k, int i) {
        if (k.beds[i] != NO_BED) return k.beds[i];
        long p = k.tops[i];
        int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
        com.jeladastudios.ftsgeology.volcano.lava.CraterBook.Entry crater = LavaCraters.entryAt(level, k.vx, k.vz, y);
        int least = crater != null ? crater.floorY() : y - 4;
        int b = y;
        if (Loaded.chunk(level, x >> 4, z >> 4)) {
            while (b > least && y - b < BED_LOOK) {
                BlockState s = level.getBlockState(m.set(x, b - 1, z));
                if (!(s.is(ModBlocks.MOLTEN_LAVA.get()) || LavaFlow.lidRock(s)) || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, m)) break;
                b--;
            }
        }
        k.beds[i] = b * 8;
        return k.beds[i];
    }

    /** Lakes and columns held, for the status line. */
    static String summary(ServerLevel level) {
        LavaLakes l = of(level);
        int lids = 0;
        for (Lake k : l.lakes) if (k.fate == LakeRule.LID) lids++;
        return (l.lakes.size() - lids) + " molten lakes, " + lids + " under lids, " + l.owned.size() + " columns";
    }

    /**
     * One line per lake for the log (round 395): its vent, fate, age in game days, columns held, and how many of them
     * show open lava, crust with glowing cracks and hot crust now. Reads the top blocks of loaded columns only.
     */
    static java.util.List<String> report(ServerLevel level) {
        LavaLakes l = of(level);
        java.util.List<String> out = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Lake k : l.lakes) {
            int held = 0, open = 0, crusted = 0, hot = 0;
            for (long p : k.tops) {
                if (p == Long.MIN_VALUE) continue;
                held++;
                if (!Loaded.near(level, BlockPos.getX(p), BlockPos.getZ(p), 0)) continue;
                BlockState s = level.getBlockState(m.set(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p)));
                if (!s.is(ModBlocks.MOLTEN_LAVA.get())) continue;
                int st = s.getValue(MoltenLavaBlock.STAGE);
                if (st == MoltenLavaBlock.OPEN) open++;
                else if (st == MoltenLavaBlock.CRUSTED) crusted++;
                else hot++;
            }
            out.add(String.format(java.util.Locale.ROOT, "LAVA_LAKE vent %d,%d fate=%s age=%.2f days lid=%.2f cols=%d open=%d crusted=%d hot=%d",
                    k.vx, k.vz, k.fate == LakeRule.LID ? "lid" : "molten", k.age / 24000.0,
                    k.fate == LakeRule.LID ? LakeRule.lidShare(k.age) : 0.0, held, open, crusted, hot));
        }
        out.add(String.format(java.util.Locale.ROOT, "LAVA_LAKES_COST looks=%d every %d ticks, mean=%.3f worst=%.3f ms a look",
                l.looks, EVERY / SLICES, l.looks == 0 ? 0.0 : l.sumNanos / 1e6 / l.looks, l.worstNanos / 1e6));
        l.worstNanos = l.sumNanos = l.looks = 0L;
        return out;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        int step = EVERY / SLICES;
        if (level.getGameTime() % step != 0) return;
        int slice = (int) ((level.getGameTime() / step) % SLICES);
        LavaLakes l = of(level);
        if (l.lakes.isEmpty()) return;
        long t0 = System.nanoTime();
        double seconds = level.getGameTime() / 20.0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean dropped = false;
        // The lakes' own clock runs on with the lava timelapse, as the set crust's cooling does (round 395).
        int lapse = Math.max(1, com.jeladastudios.ftsgeology.block.CoolingCrustBlock.lapse);
        boolean closing = false;
        for (Lake k : l.lakes) {
            // A lid still closing is a change worth saving; a molten lake's age, or a closed lid's, changes no look.
            if (k.fate == LakeRule.LID && LakeRule.lidShare(k.age) < 1.0) closing = true;
            k.age += (long) step * lapse;
            for (int i = slice; i < k.tops.length; i += SLICES) {
                long p = k.tops[i];
                if (p == Long.MIN_VALUE) continue;
                int x = BlockPos.getX(p), z = BlockPos.getZ(p);
                if (!Loaded.near(level, x, z, 1)) continue;
                m.set(x, BlockPos.getY(p), z);
                BlockState s = level.getBlockState(m);
                if (!s.is(ModBlocks.MOLTEN_LAVA.get())) {
                    // Dug or built over: no longer the lake's.
                    l.owned.remove(col(x, z));
                    k.tops[i] = Long.MIN_VALUE;
                    dropped = true;
                    continue;
                }
                if (k.down[i] != k.low) {
                    BlockPos now = move(level, m, k, i, s);
                    if (now != null) {
                        k.tops[i] = now.asLong();
                        dropped = true;
                        continue;
                    }
                    m.set(x, BlockPos.getY(p), z);
                }
                int look = LakeRule.look(k.fate, LakeLook.look(x, z, k.vx, k.vz, seconds, k.dirX, k.dirZ, k.edge[i], k.seed,
                                LakeLook.rimFor(k.tops.length)),
                        x, z, k.edge[i], k.age, k.seed);
                // Ash or snow lying on it, from before it melted there (round 416): gone into the lake.
                BlockState on = level.getBlockState(m.move(0, 1, 0));
                if ((on.is(ModBlocks.VOLCANIC_ASH.get()) || on.is(Blocks.SNOW))
                        && !com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, m)) {
                    level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                m.move(0, -1, 0);
                if (s.getValue(MoltenLavaBlock.STAGE) != look) {
                    level.setBlock(m, s.setValue(MoltenLavaBlock.STAGE, look), Block.UPDATE_CLIENTS);
                }
            }
        }
        // The lids' clocks are saved with the lakes, while a lid still closes or a lake lost columns (round 395, E2):
        // marked every look before, so the level's saved data was written at every autosave for nothing.
        if (closing || dropped) l.setDirty();
        long took = System.nanoTime() - t0;
        l.worstNanos = Math.max(l.worstNanos, took);
        l.sumNanos += took;
        l.looks++;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Lake k : lakes) {
            CompoundTag t = new CompoundTag();
            t.putInt("vx", k.vx);
            t.putInt("vz", k.vz);
            t.putDouble("dx", k.dirX);
            t.putDouble("dz", k.dirZ);
            t.putLong("seed", k.seed);
            t.putLongArray("tops", k.tops);
            t.putByteArray("edge", k.edge);
            t.putIntArray("beds", k.beds);
            t.putByte("fate", k.fate);
            t.putLong("age", k.age);
            if (k.low > 0) t.putInt("low", k.low);
            for (byte d : k.down) {
                if (d == 0) continue;
                t.putByteArray("down", k.down);
                break;
            }
            list.add(t);
        }
        tag.put("lakes", list);
        return tag;
    }

    private static LavaLakes load(CompoundTag tag) {
        LavaLakes l = new LavaLakes();
        ListTag list = tag.getList("lakes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            long[] tops = t.getLongArray("tops");
            byte[] edge = t.getByteArray("edge");
            if (edge.length != tops.length) continue;
            int[] beds = t.getIntArray("beds");
            if (beds.length != tops.length) {
                beds = new int[tops.length];
                java.util.Arrays.fill(beds, NO_BED);
            }
            // A lake saved before round 395 has no fate: it was a lasting molten one.
            Lake k = new Lake(t.getInt("vx"), t.getInt("vz"), t.getDouble("dx"), t.getDouble("dz"), t.getLong("seed"), tops, edge, beds,
                    t.contains("fate") ? t.getByte("fate") : LakeRule.MOLTEN, t.getLong("age"));
            k.low = t.getInt("low");
            byte[] down = t.getByteArray("down");
            if (down.length == tops.length) k.down = down;
            l.lakes.add(k);
            for (long p : tops) if (p != Long.MIN_VALUE) l.owned.add(col(BlockPos.getX(p), BlockPos.getZ(p)));
        }
        return l;
    }
}
