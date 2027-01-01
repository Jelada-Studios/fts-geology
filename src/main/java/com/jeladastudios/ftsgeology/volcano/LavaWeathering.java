// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.volcano.lava.FlowMask;
import com.jeladastudios.ftsgeology.volcano.lava.WeatherRule;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Set lava flows weather back into the land (round 385, LAV_GORUNUS finding 5, option F5c). Each finished flow is kept
 * with the world: the columns it lies on, the box they lie in and the in-game day it set. Once an in-game day, for each loaded chunk of
 * that box, one budgeted pass ages the chunk's tops by the days since the flow set ({@link WeatherRule}): thin basalt
 * layers break up from the edge inward, then thin rock at the edge turns to coarse dirt and grass comes back
 * over it, and thick flows keep their rock with a speckle of moss and tuff. A chunk that was unloaded catches up when it
 * is next loaded, a few rings a pass. Only the top block of a column is read or set; player blocks and blocks with
 * block entities are left; nothing runs where no flow has set. Not worldgen.
 *
 * <p>The clock is the world's day count ({@code dayTime / 24000}): days skipped by sleeping count, and time set back
 * counts as no time, the flows' own days moved back with it ({@link Store#follow}).
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class LavaWeathering {

    private LavaWeathering() {}

    /** How often the passes are looked for, ticks. */
    private static final int EVERY = 20;
    /** Chunk passes a run, at most. */
    private static final int CHUNKS_A_RUN = 2;
    /** Nanoseconds a run may take before it stops for this time. */
    private static final long RUN_NANOS = 1_000_000L;
    /** Rings the front may move in one pass of a chunk that was long unloaded. */
    private static final int MOST_RINGS = 8;
    /** Blocks round the written columns a flow's box takes in: the scorched edge and the soil the front starts from. */
    private static final int MARGIN = 3;

    /** One finished flow: its box, the day it set, and the day each of its chunks was last passed. */
    static final class Flow {
        int x0, z0, x1, z1;
        long setDay;
        int ventX, ventZ;
        /** The columns it lies on and {@link #MARGIN} round them; null for a flow kept before round 406: all its box. */
        FlowMask mask;
        final Long2LongOpenHashMap passed = new Long2LongOpenHashMap();
    }

    static final class Store extends SavedData {
        final List<Flow> flows = new ArrayList<>();
        /** The day count at the last look, or {@link Long#MIN_VALUE} before the first. */
        long lastDay = Long.MIN_VALUE;

        /**
         * Goes on from the world's day count now. Where the count has gone back ({@code /time set day} puts it at 0) every
         * day kept goes back as far: the flows stood still until the count had climbed past its old value, some hundreds of
         * days in an old world. True when a flow's days moved.
         */
        boolean follow(long today) {
            long back = lastDay == Long.MIN_VALUE ? 0 : lastDay - today;
            lastDay = today;
            if (back <= 0 || flows.isEmpty()) return false;
            for (Flow f : flows) {
                f.setDay -= back;
                for (var e : f.passed.long2LongEntrySet()) e.setValue(e.getLongValue() - back);
            }
            setDirty();
            return true;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Flow f : flows) {
                CompoundTag t = new CompoundTag();
                t.putIntArray("Box", new int[] {f.x0, f.z0, f.x1, f.z1});
                t.putIntArray("Vent", new int[] {f.ventX, f.ventZ});
                t.putLong("SetDay", f.setDay);
                if (f.mask != null) t.putLongArray("Mask", f.mask.save());
                long[] passed = new long[f.passed.size() * 2];
                int i = 0;
                for (var e : f.passed.long2LongEntrySet()) {
                    passed[i++] = e.getLongKey();
                    passed[i++] = e.getLongValue();
                }
                t.putLongArray("Passed", passed);
                list.add(t);
            }
            tag.put("Flows", list);
            if (lastDay != Long.MIN_VALUE) tag.putLong("LastDay", lastDay);
            return tag;
        }

        static Store load(CompoundTag tag) {
            Store store = new Store();
            for (Tag e : tag.getList("Flows", Tag.TAG_COMPOUND)) {
                CompoundTag t = (CompoundTag) e;
                int[] box = t.getIntArray("Box");
                if (box.length != 4) continue;
                Flow f = new Flow();
                f.x0 = box[0];
                f.z0 = box[1];
                f.x1 = box[2];
                f.z1 = box[3];
                int[] vent = t.getIntArray("Vent");
                if (vent.length == 2) {
                    f.ventX = vent[0];
                    f.ventZ = vent[1];
                }
                f.setDay = t.getLong("SetDay");
                f.mask = FlowMask.load(t.getLongArray("Mask"));
                long[] passed = t.getLongArray("Passed");
                for (int i = 0; i + 1 < passed.length; i += 2) f.passed.put(passed[i], passed[i + 1]);
                store.flows.add(f);
            }
            if (tag.contains("LastDay")) {
                store.lastDay = tag.getLong("LastDay");
            } else {
                // Kept before round 406: the latest day any flow knows, so one stopped by a time set back goes on.
                for (Flow f : store.flows) {
                    store.lastDay = Math.max(store.lastDay, f.setDay);
                    for (long d : f.passed.values()) store.lastDay = Math.max(store.lastDay, d);
                }
            }
            return store;
        }
    }

    static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_lava_weathering");
    }

    /** The world's day count: whole in-game days. */
    static long day(ServerLevel level) {
        return Math.max(0L, level.getDayTime() / 24000L);
    }

    /** Keeps a flow that has just finished, to weather (LavaFlows, when a flow is done). */
    static void record(LavaFlow flow) {
        if (!GeyserConfig.LAVA_WEATHERING.get()) return;
        int[] box = flow.footprint();
        if (box == null) return;
        Flow f = new Flow();
        f.x0 = box[0] - MARGIN;
        f.z0 = box[1] - MARGIN;
        f.x1 = box[2] + MARGIN;
        f.z1 = box[3] + MARGIN;
        f.ventX = flow.ventX;
        f.ventZ = flow.ventZ;
        f.setDay = day(flow.level);
        f.mask = flow.mask().widened(MARGIN);
        Store store = store(flow.level);
        store.follow(f.setDay);
        store.flows.add(f);
        store.setDirty();
        GeysersMod.LOGGER.info("Lava weathering: flow at {}, {} kept, box {}..{}, {}..{}, set on day {}", f.ventX, f.ventZ,
                f.x0, f.x1, f.z0, f.z1, f.setDay);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (level.getServer().getTickCount() % EVERY != 0 || !GeyserConfig.LAVA_WEATHERING.get()) return;
        Store store = store(level);
        long today = day(level);
        store.follow(today);
        if (store.flows.isEmpty()) return;
        WeatherRule.Stages st = stages();
        long t0 = System.nanoTime();
        int done = 0;
        for (Iterator<Flow> it = store.flows.iterator(); it.hasNext(); ) {
            Flow f = it.next();
            if (WeatherRule.forgotten(today - f.setDay, st)) {
                it.remove();
                store.setDirty();
                continue;
            }
            for (int cx = f.x0 >> 4; cx <= f.x1 >> 4 && done < CHUNKS_A_RUN; cx++) {
                for (int cz = f.z0 >> 4; cz <= f.z1 >> 4 && done < CHUNKS_A_RUN; cz++) {
                    if (f.mask != null && !f.mask.touches(cx, cz)) continue;
                    long ck = ChunkPos.asLong(cx, cz);
                    long last = f.passed.getOrDefault(ck, f.setDay);
                    if (last >= today) continue;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    pass(level, f, over(store.flows, f, cx, cz), cx, cz, today, last, st);
                    f.passed.put(ck, today);
                    store.setDirty();
                    done++;
                    if (System.nanoTime() - t0 > RUN_NANOS) return;
                }
            }
            if (done >= CHUNKS_A_RUN) return;
        }
    }

    static WeatherRule.Stages stages() {
        return new WeatherRule.Stages(GeyserConfig.LAVA_WEATHER_BREAK_DAYS.get(), GeyserConfig.LAVA_WEATHER_SOIL_DAYS.get(),
                GeyserConfig.LAVA_WEATHER_MOSS_DAYS.get());
    }

    /** What a pass did, for the log and the status command. */
    static final class Tally {
        int removed, soiled, loosened, mossed, tuffed, plants, rings;

        int total() {
            return removed + soiled + loosened + mossed + tuffed + plants;
        }
    }

    /**
     * The flows kept after {@code f} that lie over it in a chunk (round 406): a column belongs to the last flow that
     * covered it. Before, two flows' passes both moved the front there and a fresh flow weathered by the old one's age.
     */
    private static List<FlowMask> over(List<Flow> flows, Flow f, int cx, int cz) {
        List<FlowMask> out = List.of();
        for (int i = flows.size() - 1; i >= 0 && flows.get(i) != f; i--) {
            FlowMask m = flows.get(i).mask;
            if (m == null || !m.touches(cx, cz)) continue;
            if (out.isEmpty()) out = new ArrayList<>();
            out.add(m);
        }
        return out;
    }

    /** Whether a column is {@code f}'s to weather: on its own ground, under no later flow, and no running flow's. */
    private static boolean weathers(ServerLevel level, Flow f, List<FlowMask> over, int x, int z) {
        if (f.mask != null && !f.mask.has(x, z)) return false;
        for (FlowMask m : over) if (m.has(x, z)) return false;
        return !LavaFlows.ownsBesides(level, x, z, List.of());
    }

    /** One pass over the part of a chunk in a flow's box. */
    private static void pass(ServerLevel level, Flow f, List<FlowMask> over, int cx, int cz, long today, long last, WeatherRule.Stages st) {
        int age = (int) Math.min(Integer.MAX_VALUE, today - f.setDay);
        int xa = Math.max(f.x0, cx << 4), xb = Math.min(f.x1, (cx << 4) + 15);
        int za = Math.max(f.z0, cz << 4), zb = Math.min(f.z1, (cz << 4) + 15);
        Tally tally = new Tally();
        int rings = WeatherRule.rings(today, last, f.setDay, st.breakDays(), MOST_RINGS);
        // The front: each ring reads the chunk as it stands, then sets what changed, so one ring moves one column in.
        // The first ring does the day's other acts too (loosening, moss); a catch-up ring after it only moves the front.
        ring(level, f, over, xa, xb, za, zb, age, st, tally, rings == 0, false);
        if (rings > 0) tally.rings++;
        for (int r = 1; r < rings; r++) {
            if (ring(level, f, over, xa, xb, za, zb, age, st, tally, false, true) == 0) break;
            tally.rings++;
        }
        if (tally.total() > 0) {
            GeysersMod.LOGGER.info("Lava weathering: flow at {}, {} day {}: chunk {}, {}, {} rings, {} layers gone, {} to soil, "
                            + "{} loosened, {} moss, {} tuff, {} plants", f.ventX, f.ventZ, age, cx, cz, tally.rings,
                    tally.removed, tally.soiled, tally.loosened, tally.mossed, tally.tuffed, tally.plants);
        }
    }

    /**
     * One ring over a chunk's part: reads every column, then sets what the rule asks. With {@code noFront} the acts
     * that move the front are held (the day's ring is not yet due); with {@code frontOnly} only they run (a catch-up
     * ring after the first). Returns the blocks set.
     */
    private static int ring(ServerLevel level, Flow f, List<FlowMask> over, int xa, int xb, int za, int zb, int age, WeatherRule.Stages st,
            Tally tally, boolean noFront, boolean frontOnly) {
        List<BlockPos> at = new ArrayList<>();
        List<WeatherRule.Act> acts = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = xa; x <= xb; x++) {
            for (int z = za; z <= zb; z++) {
                if (!weathers(level, f, over, x, z)) continue;
                int y = topY(level, m, x, z);
                if (y == Integer.MIN_VALUE) continue;
                m.set(x, y, z);
                BlockState s = level.getBlockState(m);
                WeatherRule.Top top = topOf(s);
                if (top == WeatherRule.Top.OTHER) continue;
                BlockState below = level.getBlockState(m.set(x, y - 1, z));
                boolean belowSoil = below.is(BlockTags.DIRT);
                boolean belowGround = ground(below);
                boolean edge = false, grass = false;
                for (int d = 0; d < 4; d++) {
                    int nx = x + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    BlockState n = topState(level, m, nx, nz);
                    if (n == null) continue;
                    if (ground(n)) edge = true;
                    if (n.is(Blocks.GRASS_BLOCK) || com.jeladastudios.ftsgeology.volcano.lava.SlabSoil.grass(LavaDress.id(n))) grass = true;
                }
                WeatherRule.Act a = WeatherRule.step(age, top, belowGround, belowSoil, edge, grass,
                        WeatherRule.hash(x, z, 0x5EA7L), st);
                if (a == WeatherRule.Act.NONE) continue;
                boolean front = WeatherRule.opensSoil(a);
                if ((noFront && front) || (frontOnly && !front)) continue;
                BlockPos p = new BlockPos(x, y, z);
                if (PlayerBuilt.contains(level, p)) continue;
                at.add(p);
                acts.add(a);
            }
        }
        int set = 0;
        for (int i = 0; i < at.size(); i++) set += apply(level, at.get(i), acts.get(i), tally);
        return set;
    }

    /** Sets what an act asks at a column's top. Returns the blocks set. */
    private static int apply(ServerLevel level, BlockPos p, WeatherRule.Act a, Tally tally) {
        BlockState coarse = Blocks.COARSE_DIRT.defaultBlockState();
        switch (a) {
            case REMOVE_LAYER -> {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                tally.removed++;
                return 1 + plant(level, p.below(), tally);
            }
            case LAYER_TO_SOIL -> {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                if (!level.getBlockState(p.below()).is(Blocks.GRASS_BLOCK)) level.setBlock(p.below(), coarse, Block.UPDATE_ALL);
                tally.soiled++;
                return 2 + plant(level, p.below(), tally);
            }
            case ROCK_TO_SOIL -> {
                level.setBlock(p, coarse, Block.UPDATE_ALL);
                tally.soiled++;
                return 1 + plant(level, p, tally);
            }
            case LOOSEN -> {
                // A coarse dirt half step loosens to a dirt slab, of the same half (round 402).
                BlockState was = level.getBlockState(p);
                BlockState slab = LavaDress.slabForm(was, com.jeladastudios.ftsgeology.volcano.lava.SlabSoil.loosened(LavaDress.id(was)));
                level.setBlock(p, slab != null ? slab : Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
                tally.loosened++;
                return 1;
            }
            case MOSS -> {
                level.setBlock(p, Blocks.MOSS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                tally.mossed++;
                return 1;
            }
            case TUFF -> {
                level.setBlock(p, Blocks.TUFF.defaultBlockState(), Block.UPDATE_ALL);
                tally.tuffed++;
                return 1;
            }
            default -> {
                return 0;
            }
        }
    }

    /** Now and then a plant on soil just opened: a fern on grass or dirt, a dead bush on coarse dirt. */
    private static int plant(ServerLevel level, BlockPos soil, Tally tally) {
        if (WeatherRule.hash(soil.getX(), soil.getZ(), 0x91A7L) >= WeatherRule.PLANT_SHARE) return 0;
        BlockPos up = soil.above();
        if (!level.getBlockState(up).isAir()) return 0;
        BlockState plant = level.getBlockState(soil).is(Blocks.COARSE_DIRT) ? Blocks.DEAD_BUSH.defaultBlockState()
                : Blocks.FERN.defaultBlockState();
        if (!plant.canSurvive(level, up)) return 0;
        level.setBlock(up, plant, Block.UPDATE_ALL);
        tally.plants++;
        return 1;
    }

    /** The kind of a column's top for the rule. */
    static WeatherRule.Top topOf(BlockState s) {
        if (s.hasBlockEntity() || !s.getFluidState().isEmpty()) return WeatherRule.Top.OTHER;
        if (s.is(ModBlocks.BASALT_LAYER.get())) return WeatherRule.layerTop(s.getValue(BasaltLayerBlock.LAYERS));
        if (s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BASALT) || s.is(Blocks.BLACKSTONE)) return WeatherRule.Top.ROCK;
        if (s.is(Blocks.COARSE_DIRT)) return WeatherRule.Top.COARSE;
        if (com.jeladastudios.ftsgeology.volcano.lava.SlabSoil.loosened(LavaDress.id(s)) != null) return WeatherRule.Top.COARSE;
        return WeatherRule.Top.OTHER;
    }

    /**
     * Natural ground, not a flow's rock: soil, stone, sand, gravel, snow. A thin layer on it breaks up, and a column
     * with it on top is the open edge a flow's front weathers in from.
     */
    static boolean ground(BlockState s) {
        if (s.hasBlockEntity() || !s.getFluidState().isEmpty()) return false;
        if (s.is(ModBlocks.BASALT_LAYER.get()) || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.MOLTEN_LAVA.get())
                || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.OBSIDIAN)) {
            return false;
        }
        if (com.jeladastudios.ftsgeology.volcano.lava.SlabSoil.soil(LavaDress.id(s))) return true;
        return s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)
                || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.CALCITE) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.PACKED_ICE);
    }

    /** The y of a column's top: the highest block, under plants and thin snow; MIN_VALUE where its chunk is not loaded. */
    private static int topY(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Integer.MIN_VALUE;
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
        for (int i = 0; i < 3 && y > level.getMinBuildHeight(); i++) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.is(ModBlocks.BASALT_LAYER.get())) break;
            if (!(s.canBeReplaced() || s.is(Blocks.SNOW))) break;
            y--;
        }
        return y;
    }

    /** The state on top of a column, or null where its chunk is not loaded. */
    private static BlockState topState(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        int y = topY(level, m, x, z);
        return y == Integer.MIN_VALUE ? null : level.getBlockState(m.set(x, y, z));
    }

    /** {@code /geology lava weather}: the flows kept to weather, with their age and stage. */
    static int status(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        Store store = store(level);
        long today = day(level);
        WeatherRule.Stages st = stages();
        ctx.getSource().sendSuccess(() -> Component.literal("Lava weathering: " + store.flows.size() + " flows, day " + today
                + ", stages " + st.breakDays() + "/" + st.soilDays() + "/" + st.mossDays() + " days"), false);
        for (Flow f : store.flows) {
            long age = today - f.setDay;
            ctx.getSource().sendSuccess(() -> Component.literal(" vent " + f.ventX + ", " + f.ventZ + ": box " + f.x0 + ".." + f.x1
                    + ", " + f.z0 + ".." + f.z1 + ", " + age + " days old, " + f.passed.size() + " chunks passed"), false);
        }
        return store.flows.size();
    }
}
