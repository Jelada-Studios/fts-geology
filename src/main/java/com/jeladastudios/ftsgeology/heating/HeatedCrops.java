package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A room heated by radiators is a greenhouse (round 277, step 3), as Hveragerdi's geothermal greenhouses grow tomatoes
 * and bananas through the Icelandic winter: a crop near a hot radiator grows out of season under Serene Seasons, with
 * greenhouse glass over it or not. It still needs its light and its field, as any crop does.
 *
 * <h2>The hook first (round 278)</h2>
 * Where Serene Seasons is as expected, {@code SereneHeatedCropsMixin} makes that mod count a crop a hot radiator keeps
 * ({@link #heatedRoom}) as in season: it then lets every random tick through, takes bone meal, and never breaks it, at
 * any of its settings. The crops then grow on the game's own ticks, and the radiators tend none themselves
 * ({@link #hooked}). The tending below is what is left where the hook did not take.
 *
 * <h2>Why the radiators tend the crops themselves</h2>
 * Serene Seasons holds an out-of-season crop back at the head of its random tick (a mixin on
 * {@code BlockStateBase.randomTick}): at its default it lets one tick in six through, set stricter none, set strictest
 * it breaks the crop. No event fires for a tick it held back, so nothing can let the tick through afterwards. Instead
 * each exchanger, at each survey, gives the crops round the radiators it keeps hot the ticks the season took from them:
 * through the block's own {@code randomTick}, not the state's, so the season's hold is passed by while the crop's own
 * rules still decide (light 9 or more, a watered field, the game's crop event and so the rich soils and a volcanic
 * winter's slow-down, which a hot radiator turns off in its turn, {@link WinterGreenhouse#warms}).
 *
 * <h2>How many</h2>
 * As many columns of the ground round the radiators as the game's own random ticks would pick in a survey
 * ({@link HeatOutput#columns}), drawn so that ground several radiators reach is drawn no more often than ground one
 * reaches ({@link HeatOutput#pickColumn}); each crop found in them, at the heights its radiators keep, is given its tick
 * with the share Serene Seasons took ({@link HeatOutput#outOfSeasonScale}: five in six at its default), split among
 * the exchangers whose radiators reach it ({@link HeatOutput#tendChance}). Where an exchanger's radiators are worth
 * more columns than its cap ({@link #MOST_COLUMNS}), fewer are drawn and each crop found is given that many times
 * over ({@link HeatOutput#columnBoost}), sometimes more than one tick. So a crop in a heated room grows about as fast as
 * in summer, however many radiators stand round it. At Serene Seasons' strictest setting it breaks the crops it holds
 * back, which no radiator can help, but those in its {@code unbreakable_infertile_crops} tag it only stops, and those
 * are given all their ticks. Left alone: a crop the season lets grow anyway (Serene
 * Seasons' own {@code isCropFertile}: in season, underground, a biome or dimension it keeps no seasons in), one under
 * greenhouse glass (the season already lets it), and one a hot spring's bed tends itself
 * ({@link WinterGreenhouse#bedTends}).
 *
 * <h2>Cost and care</h2>
 * Nothing at all where Serene Seasons is not installed, the setting is off, or the season stops nothing. Otherwise
 * about a dozen columns a radiator every five seconds at the default tick speed, a few block reads each (at most
 * {@link #MOST_PER_RADIATOR} columns a radiator and {@link #MOST_COLUMNS} an exchanger, however fast the ticks are
 * set); the season's own question is asked only for a crop found, and the glass over it read only for a crop about to
 * be given its tick. Only in ground whose blocks tick (so every chunk next to it is loaded, as for the game's own
 * random ticks: a crop's tick reads round it and a sapling's grows a tree), and only from chunks already in.
 *
 * <p>Serene Seasons is all rights reserved: its crop tags are read as data, its {@code ModFertility.isCropFertile} and
 * its fertility settings by name through reflection (as compat/SereneSeasons reads its season), nothing copied. Where
 * those are not found as expected, a {@link CropBlock} in the cold end of its year counts as out of season, as a hot
 * spring's bed counts it.</p>
 */
public final class HeatedCrops {

    private HeatedCrops() {}

    /** The most columns one radiator draws in a survey, however fast the random ticks are set. */
    static final int MOST_PER_RADIATOR = 32;
    /** The most columns one exchanger reads in a survey. */
    static final int MOST_COLUMNS = 128;
    /** The most ticks one crop is given in a survey, however many columns were left out under {@link #MOST_COLUMNS}. */
    static final int MOST_TICKS = 8;
    /** How far over a crop greenhouse glass still lets Serene Seasons grow it, blocks (its own reach). */
    static final int GLASS_ABOVE = 16;

    /** Ticks given to out-of-season crops since the server started, for {@code /geology heating}. */
    public static final AtomicLong GIVEN = new AtomicLong();
    /** Times the hook told Serene Seasons a crop in a heated room is in season (ticks and bone meal), likewise. */
    public static final AtomicLong PASSED = new AtomicLong();

    /** The name the hook's handler carries in Serene Seasons' class once applied (mixin keeps it in the merged name). */
    private static final String HOOK_NAME = "fts_geology$heatedRoomCrop";
    /** Whether Serene Seasons asks {@link #heatedRoom} itself, so the radiators need not tend crops. */
    private static volatile boolean hooked;

    private static final List<TagKey<Block>> SEASON_CROPS = List.of(tag("spring_crops"), tag("summer_crops"),
            tag("autumn_crops"), tag("winter_crops"));
    private static final TagKey<Block> GREENHOUSE_GLASS = tag("greenhouse_glass");
    /** Crops Serene Seasons does not break at its strictest, but holds back as at its stricter setting. */
    private static final TagKey<Block> UNBREAKABLE = tag("unbreakable_infertile_crops");

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("sereneseasons", name));
    }

    /** Serene Seasons' crop question and fertility settings, found once; null where they are not as expected. */
    private record Ss(Method fertile, Field fertility, Field seasonal, Field behaviour) {}

    private static volatile Ss ss;
    private static volatile boolean bound;

    /** Finds Serene Seasons' crop question (common setup, only where it is installed). */
    public static void bind() {
        if (!ModList.get().isLoaded("sereneseasons")) return;
        try {
            Method fertile = Class.forName("sereneseasons.init.ModFertility")
                    .getMethod("isCropFertile", String.class, Level.class, BlockPos.class);
            Field fertility = Class.forName("sereneseasons.init.ModConfig").getField("fertility");
            Class<?> settings = fertility.getType();
            ss = new Ss(fertile, fertility, settings.getField("seasonalCrops"), settings.getField("outOfSeasonCropBehavior"));
            for (Method m : Class.forName("sereneseasons.season.SeasonalCropGrowthHandler").getDeclaredMethods()) {
                if (m.getName().contains(HOOK_NAME)) hooked = true;
            }
            GeysersMod.LOGGER.info(hooked ? "Serene Seasons: crops by a hot radiator are in season"
                    : "Serene Seasons: crops by a hot radiator are given the ticks the season takes");
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Serene Seasons' crop seasons were not found as expected; crops by a hot radiator are "
                    + "kept through the cold end of the year only: {}", e.toString());
        }
        bound = true;
    }

    /** Whether radiators keep crops at all here: Serene Seasons is installed and the setting is on. */
    public static boolean active() {
        return bound && GeyserConfig.HEATING_GREENHOUSE.get();
    }

    /**
     * Whether Serene Seasons itself counts crops in a heated room as in season: the hook's handler is in its class and
     * has been asked at least once. Mixin copies a handler in even where the call it wraps is gone (a later Serene
     * Seasons), so being there is not enough; being asked is. Until then the radiators tend crops as before.
     */
    public static boolean hooked() {
        return hooked && asked;
    }

    /** Whether the hook has been asked about an out-of-season crop since the game started. */
    private static volatile boolean asked;

    /**
     * Whether a hot radiator keeps a crop at {@code pos} as Serene Seasons' greenhouse would: the setting on and a hot
     * radiator within reach. Map lookups, none in a level without hot radiators. Server thread.
     */
    public static boolean keepsInSeason(ServerLevel level, BlockPos pos) {
        return active() && warmsCrop(level, pos);
    }

    /**
     * Whether a hot radiator keeps a crop warm, with or without Serene Seasons (a volcanic winter's slow-down asks this
     * too): heating on, one within the crop's box ({@link RadiatorIndex#warmsCrop}) and in sight of the crop, so a
     * field outside the heated room's wall is not kept. Index lookups, then a line or two of blocks. Server thread.
     */
    public static boolean warmsCrop(ServerLevel level, BlockPos pos) {
        if (!GeyserConfig.HEATING_ENABLED.get() || !GeyserConfig.HEATING_GREENHOUSE.get() || RadiatorIndex.isEmpty(level)) return false;
        int reach = GeyserConfig.HEATING_REACH.get();
        List<RadiatorIndex.Hot> near = RadiatorIndex.hot(level, pos, reach, RadiatorIndex.CROP_BELOW, RadiatorIndex.CROP_ABOVE, SIGHTED);
        if (near.isEmpty() || !com.jeladastudios.ftsgeology.util.Loaded.near(level, pos.getX(), pos.getZ(), reach)) return false;
        // In sight of it (round 278): a field outside the heated room's wall is not in the room, however near.
        for (RadiatorIndex.Hot h : near) {
            if (RoomCells.keeps(level, pos, BlockPos.of(h.pos()))) return true;
        }
        return false;
    }

    /** Hot radiators near a crop whose line of sight is tried: all a crop's box holds in any room built (its order is
     * heat first, so a cap would try a hotter room behind the wall before a cooler one in sight). */
    static final int SIGHTED = 64;

    /**
     * The hook's question, asked only for a crop Serene Seasons found out of season: whether a hot radiator keeps it,
     * so it counts as in season after all. On the server the radiator index answers (each yes counted in
     * {@link #PASSED}); on a client, where only bone meal asks, a lit radiator in reach among the loaded blocks does,
     * so the hand does not show the crop refused or broken while the server grows it.
     */
    public static boolean heatedRoom(Level level, BlockPos pos) {
        asked = true;
        if (level instanceof ServerLevel sl) {
            if (!keepsInSeason(sl, pos)) return false;
            PASSED.incrementAndGet();
            return true;
        }
        return level.isClientSide() && litRadiatorNear(level, pos);
    }

    /**
     * A client's guess at {@link #keepsInSeason}: a lit radiator within the crop's box ({@link RadiatorIndex#warmsCrop})
     * among the blocks it has. Only on a use of bone meal, a few hundred block reads; false where the server's settings
     * have not reached it.
     */
    private static boolean litRadiatorNear(Level level, BlockPos pos) {
        int reach;
        try {
            if (!bound || !GeyserConfig.HEATING_GREENHOUSE.get() || !GeyserConfig.HEATING_ENABLED.get()) return false;
            reach = GeyserConfig.HEATING_REACH.get();
        } catch (IllegalStateException e) {
            return false;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dy = -RadiatorIndex.CROP_ABOVE; dy <= RadiatorIndex.CROP_BELOW; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    // The radiator stands dy under the crop: from CROP_BELOW under it to CROP_ABOVE over it.
                    BlockState s = level.getBlockState(at.set(pos.getX() + dx, pos.getY() - dy, pos.getZ() + dz));
                    if (s.getBlock() instanceof RadiatorBlock && s.getValue(RadiatorBlock.LIT)
                            && RoomCells.keeps(level, pos, at.immutable())) return true;
                }
            }
        }
        return false;
    }

    /**
     * Serene Seasons' outOfSeasonCropBehavior now (0 slows, 1 stops, 2 breaks), -1 where it does not keep crops by the
     * seasons at all; its default 0 where its settings cannot be read. Read each time, so a changed config counts.
     */
    static int behaviour() {
        Ss s = ss;
        if (s == null) return 0;
        try {
            Object c = s.fertility().get(null);
            if (c == null) return 0;
            if (!s.seasonal().getBoolean(c)) return -1;
            return s.behaviour().getInt(c);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /**
     * Whether Serene Seasons breaks out-of-season crops, which no radiator can help (the exchanger says so). Those in
     * its {@code unbreakable_infertile_crops} tag it only holds back, and those the radiators still tend.
     */
    public static boolean breaksCrops() {
        return active() && !hooked() && behaviour() == 2;
    }

    /** Whether a block is a crop Serene Seasons keeps by the seasons: in one of its four seasons' crop tags. */
    private static boolean isCrop(BlockState s) {
        for (TagKey<Block> t : SEASON_CROPS) {
            if (s.is(t)) return true;
        }
        return ss == null && s.getBlock() instanceof CropBlock;
    }

    /** Whether Serene Seasons holds this crop back here now. */
    private static boolean outOfSeason(ServerLevel level, BlockPos pos, BlockState s) {
        Ss f = ss;
        if (f == null) {
            return s.getBlock() instanceof CropBlock
                    && WinterGreenhouse.cold(com.jeladastudios.ftsgeology.compat.SereneSeasons.phase(level));
        }
        try {
            String name = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
            return !(Boolean) f.fertile().invoke(null, name, level, pos);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Tends the crops round the radiators an exchanger keeps hot ({@code hot}, packed), at its survey; the blocks read.
     * Server thread.
     */
    public static int tend(ServerLevel level, LongOpenHashSet hot, RandomSource rng) {
        if (hot.isEmpty() || !active() || hooked()) return 0;
        int behaviour = behaviour();
        if (Math.max(HeatOutput.outOfSeasonScale(behaviour, false), HeatOutput.outOfSeasonScale(behaviour, true)) <= 0) return 0;
        int reach = GeyserConfig.HEATING_REACH.get();
        int per = Math.min(MOST_PER_RADIATOR, HeatOutput.columns(level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING),
                HeatExchangerBlockEntity.SURVEY_EVERY, reach));
        if (per <= 0) return 0;
        int m = hot.size();
        int[] rx = new int[m], ry = new int[m], rz = new int[m];
        int i = 0;
        for (long l : hot) {
            rx[i] = BlockPos.getX(l);
            ry[i] = BlockPos.getY(l);
            rz[i] = BlockPos.getZ(l);
            i++;
        }
        int reads = 0;
        // Past the cap, fewer columns are drawn and each crop found is given the more for it, so a room of many
        // radiators keeps its crops at the pace of a room of a few.
        int draws = per * m, used = Math.min(draws, MOST_COLUMNS);
        double boost = HeatOutput.columnBoost(draws, used);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int d = 0; d < used; d++) {
            long col = HeatOutput.pickColumn(rx, rz, reach, rng::nextInt);
            if (col == HeatOutput.NO_COLUMN) continue;
            int x = HeatOutput.columnX(col), z = HeatOutput.columnZ(col);
            if (!level.shouldTickBlocksAt(ChunkPos.asLong(x >> 4, z >> 4))) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            // The heights the radiators reaching this column keep: two under each of them to three over it.
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (int k = 0; k < m; k++) {
                if (Math.abs(rx[k] - x) > reach || Math.abs(rz[k] - z) > reach) continue;
                lo = Math.min(lo, ry[k] - RadiatorIndex.CROP_ABOVE);
                hi = Math.max(hi, ry[k] + RadiatorIndex.CROP_BELOW);
            }
            if (lo > hi) continue;
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            hi = Math.min(hi, top);
            for (int y = lo; y <= hi; y++) {
                if (!keeps(rx, ry, rz, x, y, z, reach)) continue;
                BlockState s = chunk.getBlockState(at.set(x, y, z));
                reads++;
                if (s.isAir() || !isCrop(s)) continue;
                if (s.getBlock() instanceof CropBlock c && c.isMaxAge(s)) continue;
                double scale = HeatOutput.outOfSeasonScale(behaviour, s.is(UNBREAKABLE));
                if (scale <= 0) continue;
                reads += give(level, chunk, at.immutable(), s, y == top, scale, boost, reach, rng);
            }
        }
        return reads;
    }

    /** Whether one of the radiators keeps a crop at {@code x, y, z}: the crop's box of {@link RadiatorIndex}. */
    private static boolean keeps(int[] rx, int[] ry, int[] rz, int x, int y, int z, int reach) {
        for (int k = 0; k < rx.length; k++) {
            if (RadiatorIndex.within(rx[k] - x, ry[k] - y, rz[k] - z, reach, RadiatorIndex.CROP_BELOW, RadiatorIndex.CROP_ABOVE)) return true;
        }
        return false;
    }

    /**
     * Gives one crop found its ticks if the season holds it back and nothing else keeps it; the blocks read. {@code
     * scale} is the season's share ({@link HeatOutput#outOfSeasonScale}), {@code boost} the columns left out
     * ({@link HeatOutput#columnBoost}): past 1 together, a crop may be given more than one tick.
     */
    @SuppressWarnings("deprecation")
    private static int give(ServerLevel level, LevelChunk chunk, BlockPos pos, BlockState s, boolean onTop, double scale,
                            double boost, int reach, RandomSource rng) {
        if (!outOfSeason(level, pos, s)) return 0;
        if (WinterGreenhouse.bedTends(level, pos, s, onTop)) return 0;
        if (!warmsCrop(level, pos)) return 0;  // in the box but behind a wall
        int tenders = RadiatorIndex.tenders(level, pos, reach, RadiatorIndex.CROP_BELOW, RadiatorIndex.CROP_ABOVE);
        int ticks = HeatOutput.ticks(HeatOutput.tendChance(scale, tenders) * boost, rng.nextDouble(), MOST_TICKS);
        if (ticks <= 0) return 0;
        // Under greenhouse glass the season lets it grow already. Nothing over the column's top block is glass.
        int reads = 0, top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX() & 15, pos.getZ() & 15);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = 1; dy <= GLASS_ABOVE && pos.getY() + dy <= top; dy++) {
            reads++;
            if (chunk.getBlockState(m.set(pos.getX(), pos.getY() + dy, pos.getZ())).is(GREENHOUSE_GLASS)) return reads;
        }
        // Each tick on the crop as it stands after the last: one grown up a stage, or gone, ends it.
        BlockState now = s;
        for (int i = 0; i < ticks; i++) {
            if (!BlockTick.run(now, level, pos, rng)) break;
            GIVEN.incrementAndGet();
            if (i + 1 >= ticks) break;
            BlockState after = chunk.getBlockState(pos);
            reads++;
            if (after.getBlock() != s.getBlock() || (after.getBlock() instanceof CropBlock c && c.isMaxAge(after))) break;
            now = after;
        }
        return reads;
    }

    /**
     * The block's own random tick, not the state's (which Serene Seasons holds back). In 1.21 the block's is protected,
     * so it is reached once by reflection; the call still goes to the crop's own override. False where it could not be
     * found (then no tick is given); what the tick itself throws is thrown on as the direct call would.
     */
    private static final class BlockTick {
        private BlockTick() {}

        private static final Method TICK = find();

        private static Method find() {
            try {
                Method m = net.minecraft.world.level.block.state.BlockBehaviour.class.getDeclaredMethod("randomTick",
                        BlockState.class, ServerLevel.class, BlockPos.class, RandomSource.class);
                m.setAccessible(true);
                return m;
            } catch (ReflectiveOperationException | RuntimeException e) {
                GeysersMod.LOGGER.warn("The block random tick was not found; crops by a hot radiator are given no ticks: {}", e.toString());
                return null;
            }
        }

        static boolean run(BlockState state, ServerLevel level, BlockPos pos, RandomSource rng) {
            if (TICK == null) return false;
            try {
                TICK.invoke(state.getBlock(), state, level, pos, rng);
                return true;
            } catch (java.lang.reflect.InvocationTargetException e) {
                Throwable c = e.getCause();
                if (c instanceof RuntimeException r) throw r;
                if (c instanceof Error er) throw er;
                throw new RuntimeException(c);
            } catch (IllegalAccessException e) {
                return false;
            }
        }
    }
}
