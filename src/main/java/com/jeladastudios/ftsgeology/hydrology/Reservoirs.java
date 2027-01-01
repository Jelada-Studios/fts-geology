// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dams: a river walled across fills up behind the wall, and a wall too weak for the water it holds gives way.
 *
 * <p>The rivers' water stands still (see {@link RiverWaterFluid}), laid at the level the river network gives each
 * column, so a wall across a channel holds nothing back by itself. A block a player sets in a river's water is looked
 * at a few seconds later: if the blocks there now cut the river in two at its surface -- the water on one side no
 * longer reaching the other -- the side upstream (against the way the water runs) becomes a reservoir. It fills a
 * layer at a time, as fast as the river brings water (a brook a few blocks a second, a broad river tens), up to the
 * top of the wall, or to where the valley's side is low enough to let it out. The water is the river's, fresh: fields
 * beside it are watered, and it is drinkable.</p>
 *
 * <p>A wall holds back a push that grows with the water's height behind it. A gravity dam must be about as thick as it
 * is high where built of stone, more than half of that of concrete, three times of earth; an earth bank overtopped
 * washes out. A dam too thin for its water starts to leak and creak, and before long breaks: a gap is torn through
 * it, the reservoir runs out a layer at a time, and the river finds its way through the gap again (the rivers' upkeep
 * lays it back). While it fills, and once full, the dam is looked at again every few seconds.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class Reservoirs {

    private Reservoirs() {}

    /** Ticks after a block is set in a river before the wall there is read: time to finish building it. */
    private static final int READ_AFTER = 100;
    /** Most water surface one side of a dam may have within reach, and how far from the dam, to count as a river. */
    private static final int SIDE_MOST = 4096, REACH = 160;
    /** Blocks of a new layer laid a tick: a wide layer goes down over a few ticks, not in one. */
    private static final int LAY_PER_TICK = 1024;

    /** Most columns a reservoir's layer may spread over before it stops rising ({@code damMaxArea}). */
    static int areaMost() {
        return GeyserConfig.DAM_MAX_AREA.get();
    }

    /** How far from its dam, along x or z, a reservoir may spread before it stops rising ({@code damMaxReach}). */
    static int reachMost() {
        return GeyserConfig.DAM_MAX_REACH.get();
    }
    /** Ticks between looks at each reservoir. */
    private static final int EVERY = 40;
    /** How far below the dam the river is felt to weaken while the reservoir fills, and a breach's flood reaches. */
    private static final int DOWN_REACH = 48, FLOOD_REACH = 96;

    enum State { FILLING, FULL, DRAINING }

    static final class Reservoir {
        BlockPos dam;
        /** The river's own surface, the reservoir's top water block now, and the most it may reach. */
        int base, level, crest;
        /** The water's surface below the dam. */
        int below;
        /** Which way the river runs at the dam, unit steps along x and z. */
        int fx, fz;
        /** A block of the reservoir's water at its base, to find the rest from. */
        BlockPos seed;
        /** Blocks of water the river has brought and not yet laid. */
        double owed;
        /** Blocks of water a second the river brings. */
        double inflow;
        State state = State.FILLING;
        long lastWarn;
        /** Looks in a row that met ground not loaded; not kept with the world. */
        int waits;
        /** The wall's blocks at the river's surface when it was read, and that height: its crest is read again from them. */
        long[] wall = new long[0];
        int wallY;
        /** The top water of the river below the dam, near it: taken while the reservoir fills, as the river brings none past it. */
        long[] downstream = new long[0];
        /** Of those, the ones taken now, to be laid again. */
        LongArrayList lowered = new LongArrayList();
        /** Where the spillway's water pours over the crest, or {@link Long#MIN_VALUE}. */
        long spill = Long.MIN_VALUE;
        /**
         * A dam of a lahar's or a slide's own debris (round 409, {@link NaturalDam}): days it stands once its lake is
         * full, the game time it begins to go (0 while the lake still fills), and how far the water has cut into it.
         */
        boolean natural;
        double life;
        long until, cutAt;
        int cut, height;
        /**
         * Of a dam of debris, whose {@code wall} is the topmost block of each of its columns: the lowest block of the
         * debris in each, what lies under it being the ground, and the river's top water there before, or
         * {@link NaturalDam#NONE}; and the columns the lake stands against and those at its foot.
         */
        int[] bed = new int[0], water = new int[0];
        long[] up = new long[0], down = new long[0];
        /** The water each layer laid, from the bottom: what runs out again when it drains. */
        final List<LongArrayList> laid = new ArrayList<>();
        /** Blocks the next layer wants, as last found (0: not yet looked for): it is not looked for again till the river has brought them. */
        int need;
        /** How far the top layer is laid, a little each tick; -1 once it is all down. */
        int layIdx = -1;
        /**
         * Where it stopped rising at a limit: the area limit then (over 0) or the reach limit then (under 0), else 0. A
         * limit raised since lets it rise again.
         */
        int capped;
        /** While a layer goes down: ticks it has taken and the longest of them, for the log. */
        int layTicks;
        long layMost;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putLong("Dam", dam.asLong());
            t.putLong("Seed", seed.asLong());
            t.putInt("Base", base);
            t.putInt("Level", level);
            t.putInt("Crest", crest);
            t.putInt("Below", below);
            t.putInt("Fx", fx);
            t.putInt("Fz", fz);
            t.putDouble("Owed", owed);
            t.putDouble("Inflow", inflow);
            t.putString("State", state.name());
            t.putLongArray("Wall", wall);
            t.putInt("WallY", wallY);
            t.putLongArray("Downstream", downstream);
            t.putLongArray("Lowered", lowered.toLongArray());
            t.putLong("Spill", spill);
            if (natural) {
                t.putBoolean("Natural", true);
                t.putDouble("Life", life);
                t.putLong("Until", until);
                t.putLong("CutAt", cutAt);
                t.putIntArray("Cut", new int[] {cut, height});
                t.putIntArray("Bed", bed);
                t.putIntArray("Water", water);
                t.putLongArray("Up", up);
                t.putLongArray("Down", down);
            }
            ListTag layers = new ListTag();
            for (LongArrayList l : laid) layers.add(new net.minecraft.nbt.LongArrayTag(l.toLongArray()));
            t.put("Laid", layers);
            t.putInt("Need", need);
            t.putInt("LayIdx", layIdx);
            t.putInt("Capped", capped);
            return t;
        }

        static Reservoir load(CompoundTag t) {
            Reservoir r = new Reservoir();
            r.dam = BlockPos.of(t.getLong("Dam"));
            r.seed = BlockPos.of(t.getLong("Seed"));
            r.base = t.getInt("Base");
            r.level = t.getInt("Level");
            r.crest = t.getInt("Crest");
            r.below = t.getInt("Below");
            r.fx = t.getInt("Fx");
            r.fz = t.getInt("Fz");
            r.owed = t.getDouble("Owed");
            r.inflow = t.getDouble("Inflow");
            r.wall = t.getLongArray("Wall");
            r.wallY = t.getInt("WallY");
            r.downstream = t.getLongArray("Downstream");
            r.lowered = new LongArrayList(t.getLongArray("Lowered"));
            r.spill = t.contains("Spill") ? t.getLong("Spill") : Long.MIN_VALUE;
            r.natural = t.getBoolean("Natural");
            r.life = t.getDouble("Life");
            r.until = t.getLong("Until");
            r.cutAt = t.getLong("CutAt");
            r.bed = t.getIntArray("Bed");
            r.water = t.getIntArray("Water");
            r.up = t.getLongArray("Up");
            r.down = t.getLongArray("Down");
            int[] c = t.getIntArray("Cut");
            if (c.length == 2) {
                r.cut = c[0];
                r.height = c[1];
            }
            for (Tag l : t.getList("Laid", Tag.TAG_LONG_ARRAY)) r.laid.add(new LongArrayList(((net.minecraft.nbt.LongArrayTag) l).getAsLongArray()));
            r.need = t.getInt("Need");
            r.layIdx = t.contains("LayIdx") ? t.getInt("LayIdx") : -1;
            r.capped = t.getInt("Capped");
            try {
                r.state = State.valueOf(t.getString("State"));
            } catch (IllegalArgumentException e) {
                r.state = State.FULL;
            }
            return r;
        }
    }

    static final class Store extends SavedData {
        final List<Reservoir> all = new ArrayList<>();
        /** Water of layers taken away while its ground was not loaded: goes once it is ({@link #clearLeft}). */
        final LongOpenHashSet left = new LongOpenHashSet();

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (long k : tag.getLongArray("Left")) s.left.add(k);
            for (Tag t : tag.getList("Reservoirs", Tag.TAG_COMPOUND)) s.all.add(Reservoir.load((CompoundTag) t));
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Reservoir r : all) list.add(r.save());
            tag.put("Reservoirs", list);
            if (!left.isEmpty()) tag.putLongArray("Left", left.toLongArray());
            return tag;
        }
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_reservoirs");
    }

    /** Blocks set in rivers, to the tick the wall there is read. */
    private static final Long2LongOpenHashMap PENDING = new Long2LongOpenHashMap();
    private static long formed, filled, broke;

    public static void clear() {
        PENDING.clear();
        held = new LongOpenHashSet();
        heldRead = false;
        laying = true;
        formed = filled = broke = 0;
    }

    private static boolean on(Level level) {
        return GeyserConfig.DAMS.get() && Level.OVERWORLD.equals(level.dimension())
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active();
    }

    private static boolean riverWater(FluidState f) {
        return f.getType() instanceof RiverWaterFluid;
    }

    // === A block set in a river ===============================================

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !on(level) || !(event.getEntity() instanceof Player)) return;
        BlockState was = event.getBlockSnapshot().getReplacedBlock();
        BlockPos pos = event.getPos();
        boolean inRiver = riverWater(was.getFluidState());
        if (!inRiver) {
            for (Direction d : Direction.Plane.HORIZONTAL) inRiver |= riverWater(level.getFluidState(pos.relative(d)));
        }
        if (inRiver) PENDING.put(pos.asLong(), level.getGameTime() + READ_AFTER);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        if (level == null || !on(level)) return;
        long now = level.getGameTime();
        if (!PENDING.isEmpty() && now % 20 == 0) {
            LongArrayList due = new LongArrayList();
            for (var e : PENDING.long2LongEntrySet()) if (now >= e.getLongValue()) due.add(e.getLongKey());
            for (long k : due) {
                PENDING.remove(k);
                BlockPos p = BlockPos.of(k);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) continue;
                if (drainingNear(level, p)) PENDING.put(k, now + READ_AFTER);   // read once the broken one has run out
                else read(level, p);
            }
        }
        if (laying) layAll(level);
        if (now % EVERY != 0) return;
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        if (!heldRead) {
            heldRead = true;
            rebuildHeld(level);
        }
        if (s == null) return;
        if (!s.left.isEmpty()) clearLeft(level, s);
        if (s.all.isEmpty()) return;
        s.all.removeIf(r -> {
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, r.dam) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, r.seed)) return false;
            boolean gone = step(level, r);
            s.setDirty();
            return gone;
        });
    }

    /**
     * Whether a broken dam's reservoir near this block still runs out: a wall built again there is read when it has.
     */
    private static boolean drainingNear(ServerLevel level, BlockPos p) {
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        if (s == null) return false;
        for (Reservoir r : s.all) if (r.state == State.DRAINING && r.dam.distManhattan(p) <= 24) return true;
        return false;
    }

    /**
     * Whether a wall is, or stands against, a dam already known: a wall is read once, not again for every block of it.
     * Told by its columns, not by how near it is: a second dam just down the river, or on the stream beside, was never read.
     */
    private static boolean known(ServerLevel level, LongOpenHashSet wall) {
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        if (s == null || s.all.isEmpty()) return false;
        LongOpenHashSet columns = new LongOpenHashSet();
        for (long k : wall) columns.add(net.minecraft.world.level.ChunkPos.asLong(BlockPos.getX(k), BlockPos.getZ(k)));
        for (Reservoir r : s.all) {
            if (touches(columns, r.dam.getX(), r.dam.getZ())) return true;
            for (long k : r.wall) if (touches(columns, BlockPos.getX(k), BlockPos.getZ(k))) return true;
        }
        return false;
    }

    /** Whether a column is one of these, or beside one. */
    static boolean touches(LongOpenHashSet columns, int x, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (columns.contains(net.minecraft.world.level.ChunkPos.asLong(x + dx, z + dz))) return true;
            }
        }
        return false;
    }

    /** Takes away what is left of the layers that went while their ground was not loaded, where it is now. */
    private static void clearLeft(ServerLevel level, Store s) {
        long chunk = Long.MIN_VALUE;
        boolean loaded = false, any = false;
        for (it.unimi.dsi.fastutil.longs.LongIterator it = s.left.iterator(); it.hasNext(); ) {
            BlockPos p = BlockPos.of(it.nextLong());
            long ck = net.minecraft.world.level.ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4);
            if (ck != chunk) {
                chunk = ck;
                loaded = com.jeladastudios.ftsgeology.util.Loaded.at(level, p);
            }
            if (!loaded) continue;
            if (riverWater(level.getFluidState(p))) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            it.remove();
            any = true;
        }
        if (any) s.setDirty();
    }

    /** River water of the river itself: not a flood's, which goes again (a broken dam's wave, a river's high water). */
    private static boolean ownWater(ServerLevel level, BlockPos p) {
        return riverWater(level.getFluidState(p)) && !Floods.isFloodWater(level, p);
    }

    /**
     * The top of a column of water from {@code y} up, at most {@code most} blocks over it, counting only what {@code water}
     * says is the river's own: a flood standing on the river is not its surface.
     */
    static int topOf(int y, int most, java.util.function.IntPredicate water) {
        int top = y;
        while (top < y + most && water.test(top + 1)) top++;
        return top;
    }

    // === Reading a wall ======================================================

    /**
     * Whether what a player built round {@code at} cuts the river in two; if it does, the side upstream becomes a
     * reservoir. Only built blocks make the wall -- the banks it is set against are ground, and as low as they may be,
     * that is for the filling to find -- and the river's surface is looked for on each side at its own height, since a
     * river running downhill stands higher above a dam than below it.
     */
    private static void read(ServerLevel level, BlockPos at) {
        // A dam of earth or rock is of natural blocks: what a player set there is known by the chunk's record of it.
        LongOpenHashSet built = new LongOpenHashSet();
        for (int cx = (at.getX() - 24) >> 4; cx <= (at.getX() + 24) >> 4; cx++) {
            for (int cz = (at.getZ() - 24) >> 4; cz <= (at.getZ() + 24) >> 4; cz++) {
                built.addAll(com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, cx, cz));
            }
        }
        form(level, at, built);
    }

    /**
     * Whether debris a lahar or a slide left across a river cuts it in two (round 409, {@link NaturalDam#find}); if it
     * does the side upstream fills behind it as behind a wall, and after some days the lake cuts its way through.
     *
     * @param tops  each column of the debris ({@code x << 32 | z}) to its topmost block
     * @param bed   the same columns to the lowest block of the debris
     * @param water those that lie in the river to its top water there before
     * @return the columns of the dam; empty where the river goes round or on
     */
    public static LongOpenHashSet natural(ServerLevel level, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap tops,
                                          it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap bed, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap water) {
        LongOpenHashSet none = new LongOpenHashSet();
        if (!on(level)) return none;
        NaturalDam.Cut cut = NaturalDam.find(tops, new LongOpenHashSet(water.keySet()), (x, z, near) -> riverTop(level, x, z, near), 2);
        if (cut == null) return none;
        long over = cut.way().path()[0];
        for (long k : cut.way().path()) if (tops.get(k) > tops.get(over)) over = k;
        BlockPos dam = new BlockPos(NaturalDam.kx(over), cut.base(), NaturalDam.kz(over));
        LongOpenHashSet columns = new LongOpenHashSet();
        for (long k : cut.lobe()) columns.add(BlockPos.asLong(NaturalDam.kx(k), cut.base(), NaturalDam.kz(k)));
        if (known(level, columns) || !solid(level.getBlockState(dam))) return none;
        Reservoir r = new Reservoir();
        r.natural = true;
        r.dam = dam;
        r.seed = new BlockPos(NaturalDam.kx(cut.seed()), cut.base(), NaturalDam.kz(cut.seed()));
        r.base = r.level = r.wallY = cut.base();
        r.below = Math.min(cut.below(), cut.base());
        r.crest = cut.way().crest();
        r.height = r.crest - r.base;
        r.life = NaturalDam.days(level.random.nextDouble(), level.random.nextGaussian());
        r.up = cut.up();
        r.down = cut.down();
        // Down the river: from where the lake stands to the foot of the dam.
        long foot = cut.way().path()[cut.way().path().length - 1];
        Vec3 way = new Vec3(NaturalDam.kx(foot) - r.seed.getX(), 0, NaturalDam.kz(foot) - r.seed.getZ()).normalize();
        r.fx = (int) Math.signum(Math.round(way.x));
        r.fz = (int) Math.signum(Math.round(way.z));
        if (r.fx == 0 && r.fz == 0) r.fx = 1;
        r.inflow = 2.0 + 1.5 * Math.max(1, Math.min(12, r.up.length));
        long[] lobe = cut.lobe().toLongArray();
        r.wall = new long[lobe.length];
        r.bed = new int[lobe.length];
        r.water = new int[lobe.length];
        for (int i = 0; i < lobe.length; i++) {
            r.wall[i] = BlockPos.asLong(NaturalDam.kx(lobe[i]), tops.get(lobe[i]), NaturalDam.kz(lobe[i]));
            r.bed[i] = bed.get(lobe[i]);
            r.water[i] = water.containsKey(lobe[i]) ? water.get(lobe[i]) : NaturalDam.NONE;
        }
        LongArrayList river = new LongArrayList();
        for (var e : cut.river().long2IntEntrySet()) {
            int x = NaturalDam.kx(e.getLongKey()), z = NaturalDam.kz(e.getLongKey());
            if (Math.max(Math.abs(x - dam.getX()), Math.abs(z - dam.getZ())) > DOWN_REACH || river.size() >= 2048) continue;
            river.add(BlockPos.asLong(x, e.getIntValue(), z));
        }
        r.downstream = river.toLongArray();
        store(level).all.add(r);
        store(level).setDirty();
        formed++;
        tell(level, dam, Component.translatable("message.fts_geology.dam.natural", r.height).withStyle(ChatFormatting.AQUA));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: debris cuts the river, surface {} ({} below), crest {}, {} columns, "
                + "{} blocks of water a second, {} days to stand", dam.toShortString(), r.base, r.below, r.crest, lobe.length,
                String.format(Locale.ROOT, "%.1f", r.inflow), String.format(Locale.ROOT, "%.1f", r.life));
        return cut.lobe();
    }

    /** The river's topmost water in a column, from a few blocks over a height down to the first ground; {@link NaturalDam#NONE} if none. */
    private static int riverTop(ServerLevel level, int x, int z, int near) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return NaturalDam.NONE;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = near + 3; y > near - 24; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (riverWater(s.getFluidState())) {
                if (Floods.isFloodWater(level, m)) continue;
                return y;
            }
            if (solid(s)) return NaturalDam.NONE;
        }
        return NaturalDam.NONE;
    }

    /** The lowest way over a dam of debris as it stands now; null past ground not loaded, or where none is left. */
    private static NaturalDam.Way wayOver(ServerLevel level, Reservoir r) {
        var tops = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(r.wall.length);
        for (long k : r.wall) {
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return null;
            tops.put(NaturalDam.key(x, z), wallTop(level, x, z, BlockPos.getY(k)));
        }
        return NaturalDam.way(tops, new LongOpenHashSet(tops.keySet()), r.up, r.down);
    }

    /** The crest of a dam as it stands now, or {@link Integer#MIN_VALUE} past ground not loaded. */
    private static int crestNow(ServerLevel level, Reservoir r) {
        if (!r.natural) return crestOf(level, r.wall, r.wallY, r.fx, r.fz);
        NaturalDam.Way w = wayOver(level, r);
        return w == null ? Integer.MIN_VALUE : w.crest();
    }

    /** {@link #read}, with the wall's own blocks given; the reservoir formed, or null. */
    private static Reservoir form(ServerLevel level, BlockPos at, LongOpenHashSet built) {
        // The river's surface here: the highest river water beside the wall, and the way it runs.
        int surface = Integer.MIN_VALUE;
        Vec3 run = Vec3.ZERO;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos p = at.offset(dx, dy, dz);
                    FluidState f = level.getFluidState(p);
                    if (!riverWater(f) || !f.isSource() || Floods.isFloodWater(level, p)) continue;
                    if (p.getY() > surface) surface = p.getY();
                    if (f.hasProperty(RiverWaterFluid.FLOW)) run = run.add(RiverWaterFluid.way(f.getValue(RiverWaterFluid.FLOW)));
                }
            }
        }
        if (surface == Integer.MIN_VALUE || run.lengthSqr() < 1e-6) return null;
        // The wall at the surface: the built blocks there joined to the one set.
        LongOpenHashSet wall = new LongOpenHashSet();
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        BlockPos start = new BlockPos(at.getX(), surface, at.getZ());
        if (!wallBlock(level, start, built)) return null;
        todo.enqueue(start.asLong());
        wall.add(start.asLong());
        List<BlockPos> touching = new ArrayList<>();
        LongOpenHashSet looked = new LongOpenHashSet();
        while (!todo.isEmpty() && wall.size() < 512) {
            BlockPos p = BlockPos.of(todo.dequeueLong());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) return null;
                if (wall.contains(n.asLong())) continue;
                if (wallBlock(level, n, built)) {
                    if (n.distManhattan(start) <= 32) {
                        wall.add(n.asLong());
                        todo.enqueue(n.asLong());
                    }
                    continue;
                }
                // River water beside the wall, at the surface or, where the river stands lower on this side, under it.
                if (!looked.add(n.asLong())) continue;
                for (int y = n.getY(); y >= n.getY() - 3; y--) {
                    BlockPos q = new BlockPos(n.getX(), y, n.getZ());
                    BlockState s = level.getBlockState(q);
                    if (riverWater(s.getFluidState()) && !Floods.isFloodWater(level, q)) {
                        touching.add(q);
                        break;
                    }
                    if (solid(s)) break;
                }
            }
        }
        if (touching.isEmpty() || known(level, wall)) return null;
        // The water on each side, followed at the lower side's level, where the wall has to cut the river too.
        int low = Integer.MAX_VALUE;
        for (BlockPos t : touching) low = Math.min(low, t.getY());
        List<LongOpenHashSet> sides = new ArrayList<>();
        for (BlockPos t : touching) {
            BlockPos l = new BlockPos(t.getX(), low, t.getZ());
            if (!riverWater(level.getFluidState(l))) continue;
            boolean known = false;
            for (LongOpenHashSet side : sides) known |= side.contains(l.asLong());
            if (!known) sides.add(surfaceFrom(level, l, start));
        }
        if (sides.size() < 2) return null;              // the water goes round: no dam
        // Upstream is the side the water comes from: against the way it runs.
        Vec3 way = run.normalize();
        LongOpenHashSet up = null, down = null;
        double upDot = Double.MAX_VALUE, downDot = -Double.MAX_VALUE;
        for (LongOpenHashSet side : sides) {
            double sx = 0, sz = 0;
            for (long k : side) {
                sx += BlockPos.getX(k) - start.getX();
                sz += BlockPos.getZ(k) - start.getZ();
            }
            double dot = (sx * way.x + sz * way.z) / side.size();
            if (dot < upDot) {
                upDot = dot;
                up = side;
            }
            if (dot > downDot) {
                downDot = dot;
                down = side;
            }
        }
        if (up == null || down == null || up == down) return null;
        // Each side's surface: the top of its water along the wall.
        int upTop = Integer.MIN_VALUE, downTop = Integer.MIN_VALUE, width = 0;
        BlockPos seed = null;
        for (BlockPos t : touching) {
            long l = BlockPos.asLong(t.getX(), low, t.getZ());
            BlockPos top = t.atY(topOf(t.getY(), 32, y -> ownWater(level, t.atY(y))));
            if (up.contains(l)) {
                width++;
                if (top.getY() > upTop) {
                    upTop = top.getY();
                    seed = top;
                }
            } else if (down.contains(l)) {
                downTop = Math.max(downTop, top.getY());
            }
        }
        if (seed == null || downTop == Integer.MIN_VALUE) return null;
        Reservoir r = new Reservoir();
        r.dam = start;
        r.seed = seed;
        r.base = r.level = upTop;
        r.below = Math.min(downTop, upTop);
        r.fx = (int) Math.signum(Math.round(way.x));
        r.fz = (int) Math.signum(Math.round(way.z));
        if (r.fx == 0 && r.fz == 0) r.fx = 1;
        r.crest = crestOf(level, wall.toLongArray(), surface, r.fx, r.fz);
        if (r.crest <= r.base) return null;             // no higher than the water: nothing to hold
        r.inflow = 2.0 + 1.5 * Math.max(1, width);
        r.wall = wall.toLongArray();
        r.wallY = surface;
        // The river's top water below the dam, as far as the reservoir's filling is felt.
        LongArrayList tops = new LongArrayList();
        for (long k : down) {
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            if (Math.max(Math.abs(x - start.getX()), Math.abs(z - start.getZ())) > DOWN_REACH || tops.size() >= 2048) continue;
            BlockPos col = BlockPos.of(k);
            tops.add(col.atY(topOf(col.getY(), low + 32 - col.getY(), y -> ownWater(level, col.atY(y)))).asLong());
        }
        r.downstream = tops.toLongArray();
        store(level).all.add(r);
        store(level).setDirty();
        formed++;
        tell(level, r.dam, Component.translatable("message.fts_geology.dam.formed", r.crest - r.base).withStyle(ChatFormatting.AQUA));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: a reservoir forms upstream, surface {} ({} below), crest {}, "
                + "{} blocks of wall, {} blocks of water a second", r.dam.toShortString(), r.base, r.below, r.crest, wall.size(),
                String.format(Locale.ROOT, "%.1f", r.inflow));
        return r;
    }

    // === A dam of debris ======================================================

    /**
     * A look at a dam of a lahar's or a slide's debris: its days run from when its lake is full, and then the water over
     * it cuts a gap down through it, slowly and then fast, the lake falling with it ({@link #recrest}). As the breach
     * runs away the flood goes down the valley, and in the end the river has its bed back through the gap. Only the
     * debris itself is cut, never what a player set on it.
     */
    private static void wearThrough(ServerLevel level, Reservoir r) {
        long now = level.getGameTime();
        if (r.until == 0L) {
            if (r.state != State.FULL) return;
            r.until = Double.isInfinite(r.life) ? Long.MAX_VALUE : now + Math.max(1L, Math.round(r.life * 24_000.0));
            r.cutAt = r.until;
        }
        if (r.until == Long.MAX_VALUE || now < r.cutAt) return;
        NaturalDam.Way way = wayOver(level, r);
        if (way == null) return;
        if (r.cut == 0) {
            tell(level, r.dam, Component.translatable("message.fts_geology.dam.overtopped").withStyle(ChatFormatting.GOLD));
            com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: the lake cuts into the debris, {} high", r.dam.toShortString(), r.height);
        }
        boolean was = r.cut > 0 && NaturalDam.fast(r.cut - 1, r.height);
        r.cut++;
        int to = way.crest() - 1;
        boolean last = to <= r.base;
        if (!was && (NaturalDam.fast(r.cut, r.height) || last) && !HydraulicsHooks.active(level)) {
            tell(level, r.dam, Component.translatable("message.fts_geology.dam.broke").withStyle(ChatFormatting.RED));
            level.playSound(null, r.dam, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 2.0F, 0.5F);
            broke++;
            floodBelow(level, r);
        }
        cutTo(level, r, way, to, last);
        r.cutAt = now + NaturalDam.ticksToNext(r.cut, r.height);
        if (last) letGo(level, r);
        else if (r.cut > 2 * r.height + 8) r.until = Long.MAX_VALUE;   // something built on it holds the gap open no lower
    }

    /**
     * Takes the debris over {@code to} out of the gap, along the lowest way over it and to both sides of that; at the
     * last also what fills the river's bed there, and lays its water again.
     */
    private static void cutTo(ServerLevel level, Reservoir r, NaturalDam.Way way, int to, boolean last) {
        int half = NaturalDam.halfWidth(r.height);
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        for (long k : r.downstream) {
            BlockState s = com.jeladastudios.ftsgeology.util.Loaded.at(level, BlockPos.of(k)) ? level.getBlockState(BlockPos.of(k)) : water;
            if (riverWater(s.getFluidState()) && s.getFluidState().isSource()) {
                water = s;
                break;
            }
        }
        LongOpenHashSet gap = new LongOpenHashSet();
        for (long k : way.path()) {
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) gap.add(NaturalDam.key(NaturalDam.kx(k) + dx, NaturalDam.kz(k) + dz));
            }
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < r.wall.length && i < r.bed.length && i < r.water.length; i++) {
            int x = BlockPos.getX(r.wall[i]), z = BlockPos.getZ(r.wall[i]);
            if (!gap.contains(NaturalDam.key(x, z)) || !com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
            // At the last only the river's own bed is cleared to the bottom: the mud on its banks stays as banks.
            boolean clear = last && r.water[i] != NaturalDam.NONE;
            int top = wallTop(level, x, z, BlockPos.getY(r.wall[i])), down = clear ? r.bed[i] : Math.max(r.bed[i], to + 1);
            for (int y = top; y >= down; y--) {
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (!debris(s) || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, m)) break;
                boolean wet = clear && y <= r.water[i];
                level.setBlock(m, wet ? water : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                if (!wet) com.jeladastudios.ftsgeology.worldgen.TerrainProbe.dropUnheldAbove(level, m, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** What a lahar's deposit is made of, wet and dry. */
    private static boolean debris(BlockState s) {
        return s.is(Blocks.MUD) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.ANDESITE);
    }

    /** A block of a player's wall: solid, and set by a player (or a block no world makes). */
    private static boolean wallBlock(ServerLevel level, BlockPos p, LongOpenHashSet built) {
        BlockState s = level.getBlockState(p);
        return solid(s) && (built.contains(p.asLong()) || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s));
    }

    /** The river's surface from a block of it, followed at its level, or null past the reach it is taken to be a river. */
    private static LongOpenHashSet surfaceFrom(ServerLevel level, BlockPos from, BlockPos dam) {
        LongOpenHashSet out = new LongOpenHashSet();
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        out.add(from.asLong());
        todo.enqueue(from.asLong());
        while (!todo.isEmpty() && out.size() < SIDE_MOST) {
            BlockPos p = BlockPos.of(todo.dequeueLong());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                if (Math.abs(n.getX() - dam.getX()) > REACH || Math.abs(n.getZ() - dam.getZ()) > REACH) continue;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
                if (ownWater(level, n) && out.add(n.asLong())) todo.enqueue(n.asLong());
            }
        }
        return out;
    }

    /** Where a wall column stands across the river, and how far down it, for walls running either way. */
    private static int across(long k, int fx, int fz) {
        return fx != 0 ? BlockPos.getZ(k) : BlockPos.getX(k);
    }

    private static int downstream(long k, int fx, int fz) {
        return fx != 0 ? BlockPos.getX(k) * fx : BlockPos.getZ(k) * fz;
    }

    /**
     * The crest the water can stand to: along each line through the wall the way the river runs it has to get over the
     * highest part, so a cut into the middle of a thick wall lets nothing out; the crest is the lowest of those. Past
     * ground not loaded, {@link Integer#MIN_VALUE}.
     */
    private static int crestOf(ServerLevel level, long[] wall, int surface, int fx, int fz) {
        it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap highest = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
        highest.defaultReturnValue(Integer.MIN_VALUE);
        for (long k : wall) {
            int x = BlockPos.getX(k), z = BlockPos.getZ(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(x, surface, z))) return Integer.MIN_VALUE;
            int line = across(k, fx, fz);
            highest.put(line, Math.max(highest.get(line), wallTop(level, x, z, surface)));
        }
        int crest = Integer.MAX_VALUE;
        for (int top : highest.values()) crest = Math.min(crest, top);
        return crest == Integer.MAX_VALUE ? surface : crest;
    }

    private static boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced();
    }

    // === Filling, holding, breaking ===========================================

    /** One look at a reservoir; true once it is gone. */
    private static boolean step(ServerLevel level, Reservoir r) {
        if (HydraulicsHooks.active(level) && r.laid.isEmpty() && r.lowered.isEmpty()) return strain(level, r);
        if (r.state == State.DRAINING) return drain(level, r);
        if (!solid(level.getBlockState(r.dam))) {
            // The wall is gone from under it: it runs out.
            letGo(level, r);
            return false;
        }
        if (r.natural) {
            wearThrough(level, r);
            if (r.state == State.DRAINING) return false;
        } else if (!holds(level, r)) {
            breach(level, r);
            return false;
        }
        recrest(level, r);
        if (r.state == State.DRAINING) return false;
        if (r.level > r.crest) {
            // The water over a notch cut in the wall runs out through it, a layer a look: all of it at once stopped the
            // server where the reservoir was a large one.
            dropLayer(level, r);
            return false;
        }
        if (r.state == State.FILLING) {
            // Waiting long for ground nobody loads, it lets the river below run on meanwhile.
            if (r.waits < WAIT_LOOKS) holdBack(level, r);
            else runOn(level, r);
            fill(level, r);
        } else if (limitRaised(r)) {
            r.state = State.FILLING;
            r.capped = 0;
        } else {
            // Full: the river runs on below again, over the spillway where the water stands at the crest.
            runOn(level, r);
            if (r.level >= r.crest) spillway(level, r);
            else stopSpill(level, r);
        }
        return false;
    }

    /**
     * A dam whose water another mod runs (see HydraulicsHooks): the water is that mod's, only the wall is the mod's. Its
     * level is read off the river water standing against the wall's face, and a wall too weak for it still strains and
     * breaks; the wave out of the gap is the other mod's to run. True once the reservoir is gone.
     */
    private static boolean strain(ServerLevel level, Reservoir r) {
        if (!solid(level.getBlockState(r.dam))) return true;
        int ax = r.fz != 0 ? 1 : 0, az = r.fx != 0 ? 1 : 0;
        int top = r.below;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // Up the river from the wall, over its width: the highest river water within a few blocks of the face.
        for (int a = -2; a <= 2; a++) {
            for (int t = 1; t <= 10; t++) {
                int x = r.dam.getX() + a * ax - t * r.fx, z = r.dam.getZ() + a * az - t * r.fz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                for (int y = Math.max(top, r.below); y <= r.crest + 1; y++) {
                    if (riverWater(level.getFluidState(m.set(x, y, z)))) top = Math.max(top, y);
                }
            }
        }
        r.level = top;
        if (r.natural) {
            // The other mod's lake is full where it stands at the crest: from then its days run.
            if (r.state == State.FILLING && top >= r.crest) r.state = State.FULL;
            wearThrough(level, r);
            int crest = r.state == State.DRAINING ? Integer.MIN_VALUE : crestNow(level, r);
            if (crest != Integer.MIN_VALUE) r.crest = crest;
            return r.state == State.DRAINING;
        }
        if (holds(level, r)) return false;
        tearWall(level, r);
        broke++;
        tell(level, r.dam, Component.translatable("message.fts_geology.dam.broke").withStyle(ChatFormatting.RED));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: broke with {} blocks of water behind it", r.dam.toShortString(), r.level - r.below);
        return true;
    }

    /** A layer at a time, as fast as the river brings water, to the top of the wall or the lowest gap in the valley. */
    private static void fill(ServerLevel level, Reservoir r) {
        if (r.layIdx >= 0) return;                     // the last layer is still going down
        r.owed = Math.min(areaMost(), r.owed + r.inflow * EVERY / 20.0
                * (1.0 + com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, r.dam.getX(), r.dam.getZ())));
        int y = r.level + 1;
        if (y > r.crest) {
            full(level, r, "crest");
            return;
        }
        // The layer is looked for once the river has brought what it wanted when last looked for, not every look.
        if (r.need > 0 && r.owed < r.need) return;
        if (!looks(r.waits)) {
            r.waits++;
            return;
        }
        long t0 = System.nanoTime();
        LongOpenHashSet layer = layer(level, r, y);
        if (layer == UNLOADED) {                       // part of the valley not loaded: wait for it
            r.waits++;
            return;
        }
        r.waits = 0;
        if (layer == TOO_WIDE || layer == TOO_FAR) {
            atLimit(level, r, layer == TOO_WIDE);
            return;
        }
        if (layer == null) {
            full(level, r, "spill");
            return;
        }
        if (r.need != layer.size()) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: layer at {} would be {} blocks ({} ms to find)", r.dam.toShortString(), y,
                    layer.size(), String.format(Locale.ROOT, "%.2f", (System.nanoTime() - t0) / 1e6));
        }
        if (r.owed < layer.size()) {
            r.need = layer.size();
            return;
        }
        r.laid.add(new LongArrayList(layer));
        r.owed -= layer.size();
        r.level = y;
        r.need = 0;
        r.layIdx = 0;
        laying = true;
        lay(level, r);
    }

    /** Reservoirs with a layer still going down: whether any may be, so the ticks between looks ask only then. */
    private static boolean laying = true;

    /** Lays the next part of each reservoir's newest layer. */
    private static void layAll(ServerLevel level) {
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        boolean any = false;
        if (s != null) {
            for (Reservoir r : s.all) {
                if (r.layIdx < 0) continue;
                lay(level, r);
                s.setDirty();
                any |= r.layIdx >= 0;
            }
        }
        laying = any;
    }

    /** Up to {@link #LAY_PER_TICK} blocks of the top layer, where they are still open; waits where the ground is not loaded. */
    private static void lay(ServerLevel level, Reservoir r) {
        if (r.layIdx < 0 || r.laid.isEmpty()) {
            r.layIdx = -1;
            return;
        }
        long t0 = System.nanoTime();
        LongArrayList top = r.laid.get(r.laid.size() - 1);
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        int end = Math.min(top.size(), r.layIdx + LAY_PER_TICK);
        boolean waiting = false;
        LongOpenHashSet left = store(level).left;
        for (; r.layIdx < end; r.layIdx++) {
            BlockPos p = BlockPos.of(top.getLong(r.layIdx));
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) {
                waiting = true;
                break;
            }
            left.remove(top.getLong(r.layIdx));        // wanted again
            if (open(level.getBlockState(p))) level.setBlock(p, water, Block.UPDATE_CLIENTS);
        }
        r.layTicks++;
        r.layMost = Math.max(r.layMost, System.nanoTime() - t0);
        if (!waiting && r.layIdx >= top.size()) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: layer at {} laid, {} blocks over {} ticks, at most {} ms a tick",
                    r.dam.toShortString(), r.level, top.size(), r.layTicks, String.format(Locale.ROOT, "%.2f", r.layMost / 1e6));
            r.layIdx = -1;
            r.layTicks = 0;
            r.layMost = 0;
        }
    }

    /**
     * The next layer would cover more than {@code damMaxArea} blocks, or reach further than {@code damMaxReach} from the
     * dam: the reservoir stops rising here and the players near are told which limit and its name, for whoever runs
     * the server. Raised later, the reservoir rises again.
     */
    private static void atLimit(ServerLevel level, Reservoir r, boolean area) {
        r.state = State.FULL;
        r.owed = 0;
        r.need = 0;
        r.capped = area ? areaMost() : -reachMost();
        filled++;
        runOn(level, r);
        tell(level, r.dam, Component.translatable(area ? "message.fts_geology.dam.limit_area" : "message.fts_geology.dam.limit_reach",
                r.level - r.base, area ? areaMost() : reachMost()).withStyle(ChatFormatting.GOLD));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: reservoir stops at {} ({} over the river) at the {} limit {}", r.dam.toShortString(),
                r.level, r.level - r.base, area ? "damMaxArea" : "damMaxReach", area ? areaMost() : reachMost());
    }

    /** A limit it stopped at is higher now: it rises again. */
    private static boolean limitRaised(Reservoir r) {
        return raised(r.capped, areaMost(), reachMost());
    }

    /** Whether the limit a reservoir stopped at ({@link Reservoir#capped}) is under the area or reach limit now. */
    static boolean raised(int capped, int area, int reach) {
        return capped > 0 && area > capped || capped < 0 && reach > -capped;
    }

    private static void full(ServerLevel level, Reservoir r, String why) {
        r.state = State.FULL;
        r.owed = 0;
        filled++;
        runOn(level, r);
        tell(level, r.dam, Component.translatable("message.fts_geology.dam.full", r.level - r.base).withStyle(ChatFormatting.AQUA));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: reservoir full at {} ({} over the river, {})", r.dam.toShortString(),
                r.level, r.level - r.base, why);
    }

    /** The top of a column of the wall: from the river's surface up while it is solid, or down to the floor of a notch cut into it. */
    private static int wallTop(ServerLevel level, int x, int z, int from) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, from, z);
        int y = from;
        if (solid(level.getBlockState(m))) {
            while (y < from + 32 && solid(level.getBlockState(m.setY(y + 1)))) y++;
            return y;
        }
        while (y > from - 16 && !solid(level.getBlockState(m.setY(y)))) y--;
        return y;
    }

    /**
     * Reads the crest again from the wall's columns: a notch cut into the wall is the lowest point the water runs out
     * over, and the water above it goes, a layer a look; a wall built up higher fills again.
     */
    private static void recrest(ServerLevel level, Reservoir r) {
        if (r.wall.length == 0) return;
        int crest = crestNow(level, r);
        if (crest == Integer.MIN_VALUE || crest == r.crest) return;
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: crest {} now {}", r.dam.toShortString(), r.crest, crest);
        stopSpill(level, r);
        if (crest <= r.base) {
            // Cut down to the river: it runs out as through a breach.
            r.crest = crest;
            letGo(level, r);
            return;
        }
        if (crest > r.crest && r.state == State.FULL && r.level >= r.crest) r.state = State.FILLING;
        r.crest = crest;
    }

    /** While the reservoir fills the river below it gets nothing from above: its top water there goes, where it is two deep. */
    private static void holdBack(ServerLevel level, Reservoir r) {
        if (!r.lowered.isEmpty() || r.downstream.length == 0) return;
        boolean flooded = false;
        for (long k : r.downstream) {
            BlockPos p = BlockPos.of(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) continue;
            if (Floods.isFloodWater(level, p.above())) {
                flooded = true;                        // a broken dam's flood still stands on it: looked at again later
                continue;
            }
            if (!ownWater(level, p) || !riverWater(level.getFluidState(p.below())) || !level.getBlockState(p.above()).isAir()) continue;
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            r.lowered.add(k);
        }
        if (r.lowered.isEmpty()) {
            if (!flooded) r.downstream = new long[0];   // a shallow river: nothing to take
            return;
        }
        rebuildHeld(level);
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: the river below it falls a block over {} columns while it fills",
                r.dam.toShortString(), r.lowered.size());
    }

    /** The river below runs as before: the water taken while the reservoir filled comes back. */
    private static void runOn(ServerLevel level, Reservoir r) {
        if (r.lowered.isEmpty()) return;
        LongArrayList left = new LongArrayList();
        for (int i = 0; i < r.lowered.size(); i++) {
            long k = r.lowered.getLong(i);
            BlockPos p = BlockPos.of(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) {
                left.add(k);
                continue;
            }
            if (!level.getBlockState(p).isAir()) continue;
            // Back on the water it was taken from; where that has gone too, nothing to lay it on: never a sheet over air.
            BlockState under = level.getBlockState(p.below());
            if (riverWater(under.getFluidState())) level.setBlock(p, under, Block.UPDATE_CLIENTS);
        }
        r.lowered = left;
        rebuildHeld(level);
    }

    /**
     * Where the reservoir stands at its crest the river pours over the lowest point of the wall, down its face: running
     * water, kept running as the river brings it, that a water wheel or a turbine set in it turns on.
     */
    private static void spillway(ServerLevel level, Reservoir r) {
        if (r.spill == Long.MIN_VALUE) {
            BlockPos at = findSpill(level, r);
            if (at == null) return;
            r.spill = at.asLong();
            com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: spilling over the crest at {}", r.dam.toShortString(), at.toShortString());
        }
        BlockPos at = BlockPos.of(r.spill);
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at)) return;
        BlockState s = level.getBlockState(at);
        if (s.getFluidState().is(net.minecraft.world.level.material.Fluids.WATER) && s.getFluidState().isSource()) return;
        if (!Floods.open(s) && !s.getFluidState().is(net.minecraft.tags.FluidTags.WATER) || !solid(level.getBlockState(at.below()))) {
            r.spill = Long.MIN_VALUE;                 // something built over it, or the crest cut: found again next look
            return;
        }
        level.setBlock(at, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** The top of the wall's lowest column at its downstream edge, where water over the crest drops down its face; null if none. */
    private static BlockPos findSpill(ServerLevel level, Reservoir r) {
        if (r.natural) {
            NaturalDam.Way w = wayOver(level, r);
            if (w == null) return null;
            // The last of its highest columns: from there the water runs down the dam's face.
            for (int i = w.path().length - 1; i >= 0; i--) {
                BlockPos at = new BlockPos(NaturalDam.kx(w.path()[i]), w.crest() + 1, NaturalDam.kz(w.path()[i]));
                if (!solid(level.getBlockState(at.below()))) continue;
                BlockState s = level.getBlockState(at);
                return Floods.open(s) || s.getFluidState().is(net.minecraft.tags.FluidTags.WATER) ? at : null;
            }
            return null;
        }
        // The lines through the wall whose highest part is the crest, and on each the column furthest down the river
        // that still reaches it: the water comes over there and down whatever stands lower below it.
        it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap highest = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap tops = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        highest.defaultReturnValue(Integer.MIN_VALUE);
        for (long k : r.wall) {
            int top = wallTop(level, BlockPos.getX(k), BlockPos.getZ(k), r.wallY);
            tops.put(k, top);
            int line = across(k, r.fx, r.fz);
            highest.put(line, Math.max(highest.get(line), top));
        }
        it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap last = new it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap();
        for (long k : r.wall) {
            int line = across(k, r.fx, r.fz);
            if (highest.get(line) != r.crest || tops.get(k) != r.crest) continue;
            if (!last.containsKey(line) || downstream(k, r.fx, r.fz) > downstream(last.get(line), r.fx, r.fz)) last.put(line, k);
        }
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (long k : last.values()) {
            BlockPos at = new BlockPos(BlockPos.getX(k), r.crest + 1, BlockPos.getZ(k)), over = at.offset(r.fx, 0, r.fz);
            if (!Floods.open(level.getBlockState(at)) && !level.getBlockState(at).getFluidState().is(net.minecraft.tags.FluidTags.WATER)) continue;
            if (!Floods.open(level.getBlockState(over))) continue;
            double d = at.distSqr(r.dam);
            if (d < bestD) {
                bestD = d;
                best = at;
            }
        }
        return best;
    }

    private static void stopSpill(ServerLevel level, Reservoir r) {
        if (r.spill == Long.MIN_VALUE) return;
        BlockPos at = BlockPos.of(r.spill);
        if (com.jeladastudios.ftsgeology.util.Loaded.at(level, at) && level.getBlockState(at).getFluidState().is(net.minecraft.world.level.material.Fluids.WATER)) {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        r.spill = Long.MIN_VALUE;
    }

    /** The wall gone or cut down to the river: the river runs on below, and the reservoir runs out. */
    private static void letGo(ServerLevel level, Reservoir r) {
        stopSpill(level, r);
        runOn(level, r);
        r.state = State.DRAINING;
    }

    // === Columns of rivers held back ============================================

    /** Columns whose river water a filling reservoir has taken, for the rivers' upkeep to leave alone. */
    private static LongOpenHashSet held = new LongOpenHashSet();
    private static boolean heldRead;

    private static void rebuildHeld(ServerLevel level) {
        LongOpenHashSet h = new LongOpenHashSet();
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        if (s != null) {
            for (Reservoir r : s.all) {
                for (int i = 0; i < r.lowered.size(); i++) {
                    long k = r.lowered.getLong(i);
                    h.add(net.minecraft.world.level.ChunkPos.asLong(BlockPos.getX(k), BlockPos.getZ(k)));
                }
            }
        }
        held = h;
    }

    /** Whether a reservoir filling upstream holds this column's river water back: the rivers' upkeep lays none there. */
    public static boolean heldBack(int x, int z) {
        return !held.isEmpty() && held.contains(net.minecraft.world.level.ChunkPos.asLong(x, z));
    }

    /**
     * The next layer of the reservoir, at {@code y}: open cells over the water or over ground, joined to the cells over
     * the reservoir's water, as far as the valley holds them. Null where the water would get out over a drop;
     * {@link #TOO_WIDE} past {@code damMaxArea} blocks, {@link #TOO_FAR} past {@code damMaxReach} from the dam;
     * {@link #UNLOADED} where it reaches ground not loaded, or a flood's water, which is gone again before long: taken for
     * the reservoir's own, or for the valley's side, it left a hole in the layer when it went.
     */
    private static LongOpenHashSet layer(ServerLevel level, Reservoir r, int y) {
        int most = areaMost(), reach = reachMost();
        LongOpenHashSet out = new LongOpenHashSet();
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        // From the water under the new layer: the reservoir's top, found from its seed at its level.
        BlockPos seedTop = new BlockPos(r.seed.getX(), y - 1, r.seed.getZ());
        LongOpenHashSet top = new LongOpenHashSet();
        LongArrayFIFOQueue find = new LongArrayFIFOQueue();
        if (!riverWater(level.getFluidState(seedTop))) {
            // The seed column's water is not at the top: look for any reservoir water at the level round the seed.
            boolean found = false;
            for (int dx = -8; dx <= 8 && !found; dx++) {
                for (int dz = -8; dz <= 8 && !found; dz++) {
                    BlockPos p = seedTop.offset(dx, 0, dz);
                    if (riverWater(level.getFluidState(p))) {
                        seedTop = p;
                        found = true;
                    }
                }
            }
            if (!found) return null;
        }
        top.add(seedTop.asLong());
        find.enqueue(seedTop.asLong());
        while (!find.isEmpty() && top.size() < most) {
            BlockPos p = BlockPos.of(find.dequeueLong());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                boolean loaded = com.jeladastudios.ftsgeology.util.Loaded.at(level, n);
                // Water standing at this level further than a reservoir reaches: it would never hold a layer over it. Asked
                // before the chunk is, or a long level river, never loaded to its end, was waited for without end.
                if (beyond(n.getX() - r.dam.getX(), n.getZ() - r.dam.getZ(), reach)) {
                    if (!loaded || riverWater(level.getFluidState(n))) return TOO_FAR;
                    continue;
                }
                if (!loaded) return UNLOADED;
                if (riverWater(level.getFluidState(n)) && top.add(n.asLong())) {
                    if (Floods.isFloodWater(level, n)) return UNLOADED;
                    find.enqueue(n.asLong());
                }
            }
        }
        for (long k : top) {
            BlockPos over = BlockPos.of(k).above();
            if (Floods.isFloodWater(level, over)) return UNLOADED;
            if (open(level.getBlockState(over)) && out.add(over.asLong())) todo.enqueue(over.asLong());
        }
        while (!todo.isEmpty()) {
            if (out.size() > most) return TOO_WIDE;
            BlockPos p = BlockPos.of(todo.dequeueLong());
            if (beyond(p.getX() - r.dam.getX(), p.getZ() - r.dam.getZ(), reach)) return TOO_FAR;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                if (out.contains(n.asLong())) continue;
                if (beyond(n.getX() - r.dam.getX(), n.getZ() - r.dam.getZ(), reach)
                        && !com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) return TOO_FAR;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) return UNLOADED;
                BlockState s = level.getBlockState(n);
                if (Floods.isFloodWater(level, n)) return UNLOADED;
                if (!open(s)) continue;
                // Water over a drop runs away: the valley does not hold it here.
                BlockState under = level.getBlockState(n.below());
                if (!solid(under) && !riverWater(under.getFluidState())) return null;
                out.add(n.asLong());
                todo.enqueue(n.asLong());
            }
        }
        return out;
    }

    /** Whether a cell this far from the dam lies past the furthest a reservoir reaches ({@code damMaxReach}). */
    static boolean beyond(int dx, int dz, int reach) {
        return Math.abs(dx) > reach || Math.abs(dz) > reach;
    }

    /** Looks in a row at ground not loaded after which a reservoir stops holding the river below it back (a minute). */
    private static final int WAIT_LOOKS = 30;

    /**
     * Whether a reservoir that has waited {@code waits} looks in a row for ground to load looks at its layer now: each look
     * at first, then one in fifteen, since each goes over all its water.
     */
    static boolean looks(int waits) {
        return waits < WAIT_LOOKS || waits % 15 == 0;
    }

    /** A layer that reaches ground not loaded: looked at again once it is. */
    private static final LongOpenHashSet UNLOADED = new LongOpenHashSet();
    /** A layer wider than {@code damMaxArea}, or reaching further than {@code damMaxReach}: it stops rising there. */
    private static final LongOpenHashSet TOO_WIDE = new LongOpenHashSet(), TOO_FAR = new LongOpenHashSet();

    private static boolean open(BlockState s) {
        return (s.isAir() || s.canBeReplaced()) && s.getFluidState().isEmpty();
    }

    /**
     * Whether the dam holds the water behind it: thick enough, for what it is made of, for the height of the water, and
     * an earth bank not overtopped. A dam that does not hold is not broken at once: each look it may go, the likelier
     * the further short it falls; meanwhile it seeps and creaks.
     */
    private static boolean holds(ServerLevel level, Reservoir r) {
        int head = r.level - r.below;
        if (head <= 0) return true;
        int mid = r.below + Math.max(1, head / 2);
        BlockPos at = new BlockPos(r.dam.getX(), mid, r.dam.getZ());
        // Through the dam along the way the river runs, from the face the reservoir's water stands against (up the river
        // from here, past any gap cut in the wall) to the first opening below it.
        BlockPos face = at;
        for (int i = 0; i < 64; i++) {
            BlockPos next = face.offset(-r.fx, 0, -r.fz);
            if (riverWater(level.getFluidState(next))) break;
            face = next;
        }
        if (!riverWater(level.getFluidState(face.offset(-r.fx, 0, -r.fz)))) {
            face = at;
            for (int i = 0; i < 64 && solid(level.getBlockState(face.offset(-r.fx, 0, -r.fz))); i++) face = face.offset(-r.fx, 0, -r.fz);
        }
        while (!solid(level.getBlockState(face)) && face.distManhattan(at) > 0) face = face.offset(r.fx, 0, r.fz);
        int thick = 0;
        for (BlockPos q = face; thick < 64 && solid(level.getBlockState(q)); q = q.offset(r.fx, 0, r.fz)) thick++;
        double need = strength(level.getBlockState(at)) * head;
        boolean earth = strength(level.getBlockState(at)) >= EARTH;
        boolean overtopped = earth && r.level >= r.crest;
        if (thick >= need && !overtopped) return true;
        double shortfall = Math.max(overtopped ? 0.5 : 0.0, (need - thick) / need);
        long now = level.getGameTime();
        if (now - r.lastWarn > 400) {
            r.lastWarn = now;
            tell(level, r.dam, Component.translatable("message.fts_geology.dam.strain", r.level - r.below, thick,
                    (int) Math.ceil(need)).withStyle(ChatFormatting.GOLD));
            com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: straining, {} blocks of water on {} of wall where {} would hold",
                    r.dam.toShortString(), r.level - r.below, thick, (int) Math.ceil(need));
        }
        level.sendParticles(ParticleTypes.FALLING_WATER, r.dam.getX() + 0.5 + r.fx * (thick / 2.0 + 0.6), mid + 0.5,
                r.dam.getZ() + 0.5 + r.fz * (thick / 2.0 + 0.6), 6, 0.6, 0.6, 0.6, 0.0);
        if (level.random.nextInt(3) == 0) level.playSound(null, at, SoundEvents.GRAVEL_HIT, SoundSource.BLOCKS, 1.5F, 0.5F);
        return level.random.nextDouble() >= 0.08 * shortfall;
    }

    /** How thick a dam of this must be, times the water's height. */
    private static final double EARTH = 3.0;

    private static double strength(BlockState s) {
        // The mod's dry Roman concrete mix holds as loose earth, whatever its name says: it is not concrete until it
        // has set. Other falling blocks (vanilla concrete powder, anvils) keep the rules they had before round 276.
        if (s.is(ModBlocks.ROMAN_CONCRETE_MIX.get())) return EARTH;
        String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        if (name.contains("concrete") && !name.contains("powder") || s.is(Blocks.OBSIDIAN) || s.is(Blocks.CRYING_OBSIDIAN)
                || name.contains("reinforced") || s.is(Blocks.IRON_BLOCK)) {
            return 0.6;
        }
        if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Tags.Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(Blocks.PACKED_MUD) || s.is(Blocks.SNOW_BLOCK)) {
            return EARTH;
        }
        if (s.is(BlockTags.LOGS) || s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOOL)) return 1.8;
        return 1.0;                                   // stone, brick, cobble and the rest: masonry
    }

    /** A gap torn through the dam, three blocks wide, from its top to the river below; then it runs out. */
    private static void breach(ServerLevel level, Reservoir r) {
        tearWall(level, r);
        tell(level, r.dam, Component.translatable("message.fts_geology.dam.broke").withStyle(ChatFormatting.RED));
        com.jeladastudios.ftsgeology.util.Diagnostics.info("dam at {}: broke with {} blocks of water behind it", r.dam.toShortString(), r.level - r.below);
        broke++;
        letGo(level, r);
        floodBelow(level, r);
    }

    /** The gap itself: three blocks wide, from the dam's top to the river below, through the whole thickness. */
    private static void tearWall(ServerLevel level, Reservoir r) {
        int ax = r.fz != 0 ? 1 : 0, az = r.fx != 0 ? 1 : 0;       // across the river
        // What a player built there, whatever it is made of: a dam of earth or rock is of natural blocks.
        LongOpenHashSet built = new LongOpenHashSet(com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, r.dam.getX() >> 4, r.dam.getZ() >> 4));
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = r.dam.relative(d, 16);
            built.addAll(com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, n.getX() >> 4, n.getZ() >> 4));
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int a = -1; a <= 1; a++) {
            for (int y = r.below; y <= r.crest; y++) {
                // Through the whole thickness along the river.
                for (int t = -8; t <= 8; t++) {
                    m.set(r.dam.getX() + a * ax + t * r.fx, y, r.dam.getZ() + a * az + t * r.fz);
                    BlockState s = level.getBlockState(m);
                    if (!solid(s) || s.is(Blocks.BEDROCK) || !com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s)
                            && !built.contains(m.asLong())) {
                        continue;
                    }
                    level.destroyBlock(m, level.random.nextInt(3) == 0);
                }
            }
        }
        level.sendParticles(ParticleTypes.CLOUD, r.dam.getX() + 0.5, r.level, r.dam.getZ() + 0.5, 40, 1.5, 1.0, 1.5, 0.05);
        level.playSound(null, r.dam, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 2.0F, 0.6F);
    }

    /**
     * The wave out of a broken dam: the valley floor below it goes under, as deep as half the water that stood behind
     * the wall (one to three blocks), for a minute, and the water goes back down a layer every twenty seconds (see
     * {@link Floods}). Only below the dam.
     */
    private static void floodBelow(ServerLevel level, Reservoir r) {
        int height = Mth.clamp((r.level - r.below) / 2, 1, 3);
        List<BlockPos> tops = new ArrayList<>();
        for (long k : r.downstream) {
            BlockPos p = BlockPos.of(k);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) continue;
            while (p.getY() > r.below - 32 && !riverWater(level.getFluidState(p))) p = p.below();
            if (riverWater(level.getFluidState(p))) tops.add(p);
        }
        if (tops.isEmpty()) return;
        List<LongOpenHashSet> layers = Floods.spread(level, tops, height, r.dam, FLOOD_REACH, 6000,
                k -> (BlockPos.getX(k) - r.dam.getX()) * r.fx + (BlockPos.getZ(k) - r.dam.getZ()) * r.fz >= 2);
        Floods.surge(level, layers, 1200, 400, "dam broke at " + r.dam.toShortString());
    }

    /** Takes the reservoir's top layer away: the water it laid there, where it still stands. False when there is none. */
    private static boolean dropLayer(ServerLevel level, Reservoir r) {
        if (r.level <= r.base) return false;
        r.layIdx = -1;
        r.need = 0;
        if (!r.laid.isEmpty()) {
            LongArrayList top = r.laid.remove(r.laid.size() - 1);
            LongOpenHashSet left = store(level).left;
            for (int i = 0; i < top.size(); i++) {
                BlockPos p = BlockPos.of(top.getLong(i));
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, p)) {
                    left.add(top.getLong(i));
                } else if (riverWater(level.getFluidState(p))) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            r.level--;
            return true;
        }
        // A reservoir saved before its layers were kept: its top water joined to it near the seed or the dam.
        LongOpenHashSet layer = new LongOpenHashSet();
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        for (BlockPos from : new BlockPos[]{r.seed, r.dam.offset(-r.fx * 2, 0, -r.fz * 2)}) {
            for (int dx = -8; dx <= 8 && layer.isEmpty(); dx++) {
                for (int dz = -8; dz <= 8 && layer.isEmpty(); dz++) {
                    BlockPos p = new BlockPos(from.getX() + dx, r.level, from.getZ() + dz);
                    if (com.jeladastudios.ftsgeology.util.Loaded.at(level, p) && riverWater(level.getFluidState(p))) {
                        layer.add(p.asLong());
                        todo.enqueue(p.asLong());
                    }
                }
            }
        }
        while (!todo.isEmpty() && layer.size() < areaMost()) {
            BlockPos p = BlockPos.of(todo.dequeueLong());
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = p.relative(d);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
                if (riverWater(level.getFluidState(n)) && layer.add(n.asLong())) todo.enqueue(n.asLong());
            }
        }
        for (long k : layer) level.setBlock(BlockPos.of(k), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        r.level--;
        return true;
    }

    /** The reservoir runs out through the gap, its top layer at a time, down to the river it was. */
    private static boolean drain(ServerLevel level, Reservoir r) {
        runOn(level, r);
        // Not gone before the river below it runs again to its end: what of it was not loaded stayed a block down for good.
        if (!dropLayer(level, r)) return r.lowered.isEmpty();
        level.sendParticles(ParticleTypes.SPLASH, r.dam.getX() + 0.5 + r.fx * 3, r.below + 1, r.dam.getZ() + 0.5 + r.fz * 3,
                60, 2.0, 0.5, 2.0, 0.2);
        return r.level <= r.base && r.lowered.isEmpty();
    }

    private static void tell(ServerLevel level, BlockPos at, Component msg) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(at) <= 96 * 96) p.sendSystemMessage(msg);
        }
    }

    // === Test commands ==========================================================

    /**
     * {@code /geology dam ...}, for testing dams without a player at hand: {@code list} tells each reservoir as it is
     * kept; {@code read <pos>} reads the wall there at the next look, as a block a player set there five seconds ago
     * would be; {@code levels <x1> <z1> <x2> <z2>} tells the top river water of each column along a line (an
     * {@code f} after a height where it is a flood's water); {@code find <half>} tells some river water that runs, in
     * ground loaded round where it is asked.
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        return net.minecraft.commands.Commands.literal("dam")
                .then(net.minecraft.commands.Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(net.minecraft.commands.Commands.literal("read")
                        .then(net.minecraft.commands.Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                .executes(ctx -> {
                                    BlockPos p = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos");
                                    PENDING.put(p.asLong(), ctx.getSource().getLevel().getGameTime());
                                    ctx.getSource().sendSuccess(() -> Component.literal("dam: wall at " + p.toShortString() + " read at the next look"), false);
                                    return 1;
                                })))
                .then(net.minecraft.commands.Commands.literal("levels")
                        .then(net.minecraft.commands.Commands.argument("x1", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                .then(net.minecraft.commands.Commands.argument("z1", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                        .then(net.minecraft.commands.Commands.argument("x2", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                .then(net.minecraft.commands.Commands.argument("z2", com.mojang.brigadier.arguments.IntegerArgumentType.integer())
                                                        .executes(ctx -> levels(ctx.getSource(),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x1"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z1"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "x2"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "z2"))))))))
                .then(net.minecraft.commands.Commands.literal("owe")
                        .then(net.minecraft.commands.Commands.argument("blocks", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 200000))
                                .executes(ctx -> owe(ctx.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "blocks")))))
                .then(net.minecraft.commands.Commands.literal("find")
                        .then(net.minecraft.commands.Commands.argument("half", com.mojang.brigadier.arguments.IntegerArgumentType.integer(8, 256))
                                .executes(ctx -> find(ctx.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "half")))));
    }

    /** Gives every filling reservoir that much water as if the river had brought it: a large one fills without the wait. */
    private static int owe(net.minecraft.commands.CommandSourceStack src, int blocks) {
        ServerLevel level = src.getServer().overworld();
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        int n = 0;
        if (s != null) {
            for (Reservoir r : s.all) {
                if (r.state != State.FILLING) continue;
                r.owed += blocks;
                n++;
            }
            s.setDirty();
        }
        int m = n;
        src.sendSuccess(() -> Component.literal("dam: " + blocks + " blocks of water owed to " + m + " filling reservoirs"), false);
        return n;
    }

    private static int list(net.minecraft.commands.CommandSourceStack src) {
        ServerLevel level = src.getServer().overworld();
        Store s = level.getDataStorage().get(Store::load, "fts_geology_reservoirs");
        if (s == null || s.all.isEmpty()) {
            src.sendSuccess(() -> Component.literal("dam: no reservoirs; " + summary()), false);
            return 0;
        }
        for (Reservoir r : s.all) {
            int top = r.laid.isEmpty() ? 0 : r.laid.get(r.laid.size() - 1).size();
            String line = String.format(Locale.ROOT, "dam at %s %s: base %d level %d crest %d below %d way %d,%d seed %s; %d layers (top %d), "
                            + "%d lowered of %d downstream, owed %.0f, need %d, laying %d, capped %d, inflow %.1f",
                    r.dam.toShortString(), r.state, r.base, r.level, r.crest, r.below, r.fx, r.fz, r.seed.toShortString(),
                    r.laid.size(), top, r.lowered.size(), r.downstream.length, r.owed, r.need, r.layIdx, r.capped, r.inflow);
            src.sendSuccess(() -> Component.literal(line), false);
            GeysersMod.LOGGER.info(line);
        }
        return s.all.size();
    }

    /** The top river water of a column near its surface, or {@link Integer#MIN_VALUE}. */
    private static int topWater(ServerLevel level, int x, int z) {
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 24; i++, y--) {
            if (riverWater(level.getFluidState(m.set(x, y, z)))) return y;
        }
        return Integer.MIN_VALUE;
    }

    private static int levels(net.minecraft.commands.CommandSourceStack src, int x1, int z1, int x2, int z2) {
        ServerLevel level = src.getServer().overworld();
        int n = Math.min(96, Math.max(Math.abs(x2 - x1), Math.abs(z2 - z1)));
        StringBuilder b = new StringBuilder("dam levels ").append(x1).append(',').append(z1).append(" -> ").append(x2).append(',').append(z2).append(':');
        for (int i = 0; i <= n; i++) {
            int x = n == 0 ? x1 : x1 + Math.round((x2 - x1) * (float) i / n), z = n == 0 ? z1 : z1 + Math.round((z2 - z1) * (float) i / n);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) {
                b.append(" ?");
                continue;
            }
            int y = topWater(level, x, z);
            if (y == Integer.MIN_VALUE) {
                b.append(" -");
                continue;
            }
            b.append(' ').append(y);
            if (Floods.isFloodWater(level, new BlockPos(x, y, z))) b.append('f');
        }
        String line = b.toString();
        src.sendSuccess(() -> Component.literal(line), false);
        GeysersMod.LOGGER.info(line);
        return n + 1;
    }

    private static int find(net.minecraft.commands.CommandSourceStack src, int half) {
        ServerLevel level = src.getServer().overworld();
        BlockPos at = BlockPos.containing(src.getPosition());
        List<String> out = new ArrayList<>();
        for (int dx = -half; dx <= half && out.size() < 12; dx += 4) {
            for (int dz = -half; dz <= half && out.size() < 12; dz += 4) {
                int x = at.getX() + dx, z = at.getZ() + dz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                int y = topWater(level, x, z);
                if (y == Integer.MIN_VALUE) continue;
                FluidState f = level.getFluidState(new BlockPos(x, y, z));
                if (!f.isSource() || !f.hasProperty(RiverWaterFluid.FLOW) || f.getValue(RiverWaterFluid.FLOW) == 0) continue;
                // How wide the river is across its way, here.
                Vec3 w = RiverWaterFluid.way(f.getValue(RiverWaterFluid.FLOW));
                int ax = Math.abs(w.x) >= Math.abs(w.z) ? 0 : 1, az = 1 - ax, width = 1;
                for (int s = -1; s <= 1; s += 2) {
                    for (int t = 1; t < 40 && topWater(level, x + s * t * ax, z + s * t * az) == y; t++) width++;
                }
                out.add(x + " " + y + " " + z + " flow " + f.getValue(RiverWaterFluid.FLOW) + " width " + width);
            }
        }
        String line = "dam find: " + (out.isEmpty() ? "no running river water loaded" : String.join("; ", out));
        src.sendSuccess(() -> Component.literal(line), false);
        GeysersMod.LOGGER.info(line);
        return out.size();
    }

    public static String summary() {
        return String.format(Locale.ROOT, "reservoirs: %d formed, %d filled, %d dams broke", formed, filled, broke);
    }

    public static boolean any() {
        return formed + filled + broke > 0;
    }
}
