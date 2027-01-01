// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.VolcanicAshBlock;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.volcano.lava.GreenRule;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * The land a great eruption's current burnt turns green again over the world's days (burntLandGreenDays), in patches
 * that grow and join ({@link GreenRule}): the scorched earth and the bare dirt under it, whole blocks and half steps
 * alike. Trees do not come back by themselves, and what stands burnt or lies felled stays.
 *
 * <p>Burnt ground is told from ground bare by nature by the eruption's own record ({@link CalderaAftermath}): only
 * ground its current ran over is looked at, so an eruption of an older version, kept in the world, heals as well, from
 * the first day this version sees it. Of the ground in there, coarse earth that lay bare before the eruption is taken
 * for burnt too. A column greens once: turned over, dug or cut by a player after that or before, it is theirs
 * ({@link #onBreak}). While ash or a tree's wreck lies on a column nothing grows on it, and it stays brown a while after;
 * only the last thin dust in the midst of the green goes under the grass.</p>
 *
 * <p>The ash itself goes from this land by the same clock ({@link #wash}): random ticks come only within some chunks of a
 * player, and the bare land ended at the last of them in a dead straight line. Each chunk keeps up to when its ash is
 * washed, so land that was away, or lay too far from anyone to tick, loses just what the rest did. The ash that only fell,
 * from a great eruption's umbrella beyond its current or from any smaller eruption (AshFall), goes by such a clock too, or
 * the land grown green would end at ash that never leaves: only nothing grows there, the ground under it was not burnt.
 * A great eruption's own record says how deep it fell at a place; of a smaller one's only the time is known, and it goes a
 * layer at a time. An island in the sea ages by its own rules and is left out.</p>
 *
 * <p>The ground an ordinary eruption scorched greens by this clock too, from a record of its own ({@link ScorchedLand}).</p>
 *
 * <p>Only land loaded whole is touched, a few chunks looked at a tick. What fell due while a chunk was away is made up
 * as it comes back, at once far from every player and a few columns at a time near one.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class BurntLand {

    private BurntLand() {}

    private static final int DAY = 24000;
    /** Chunks looked at in a tick; columns changed in a tick; columns of a chunk near a player changed in a look at it. */
    private static final int LOOKS = 12, CHANGES = 64, NEAR_CHANGES = 3;
    /** How near a player a chunk is healed slowly, blocks; the ticks between two looks at a chunk with work left. */
    private static final int NEAR = 72, AGAIN = 60;
    /** Ticks between two washings of a chunk's ash; columns thinned that count as one change. */
    private static final int WASH_EVERY = DAY / 4, WASHES = 8;
    /** Chunks whose land is read in a tick, and how long a tick may go on looking at one more, nanoseconds. */
    private static final int READS = 3;
    private static final long LONGEST = 1_000_000L;
    /** Longs a chunk's columns are kept in: green once, and its later plants come. */
    static final int WORDS = 8;
    /** How long a column stays brown after its ash is gone, at most (shares of the days to half). */
    private static final double AFTER_ASH = 0.25;
    /** The share of the days to half after which nothing is looked at any more but what lay covered. */
    private static final double OVER = (GreenRule.LAST + GreenRule.GROWN) * 2.1;
    /** Up to when a chunk is washed where an eruption's ash only fell and none is left: past every time of its own. */
    static final long CLEAN = 1L << 50;

    /** A loaded chunk with burnt land or fallen ash. */
    private static final class Land {
        /** By column the eruption that burnt it last (null none) and when it greens; null where none of it is burnt. */
        CalderaAftermath.Kept[] by;
        float[] due;
        /** By column the great eruption whose ash lies on it (null none), and at most how many layers of it. */
        final CalderaAftermath.Kept[] ash = new CalderaAftermath.Kept[256];
        final byte[] most = new byte[256];
        /** How fast any other ash goes from it ({@link GreenRule#pace}). */
        final float[] pace = new float[256];
        /** Ash may lie here that no great eruption's record tells of (AshFall). */
        boolean fell;
        /** A kept eruption's current may have come here: such land is kept in mind, whatever is on it. */
        boolean reached;
        /** When its ash is gone and how it runs before or behind ({@link GreenRule#gone}, {@link GreenRule#phase}). */
        final float[] gone = new float[256], phase = new float[256];
        /** Every eruption in {@link #ash}. */
        final List<CalderaAftermath.Kept> all = new java.util.ArrayList<>(1);
        long next;
        boolean ready;
        /**
         * Not yet up to date since it was loaded: what it missed comes at once, near a player or not, or whoever came back
         * after a long time stood in a round patch of old ash in the middle of green land.
         */
        boolean late = true;
    }

    private static final Long2ObjectLinkedOpenHashMap<Land> LANDS = new Long2ObjectLinkedOpenHashMap<>();
    /** Until when nobody's nearness slows it (after {@code /geology burntland age}); what the level's work took. */
    private static long hurry, nanos, ticks, changed, washed;
    /** The records the lands above were worked out from: another list of them, and they are worked out anew. */
    private static int known;

    /** A chunk in memory that a kept eruption's current may have reached: looked at from now on ({@link CalderaAftermath}). */
    static void consider(int cx, int cz) {
        long key = CalderaAftermath.key(cx, cz);
        if (!LANDS.containsKey(key)) LANDS.putAndMoveToFirst(key, new Land());
    }

    /** Ash fell in a chunk just now ({@link com.jeladastudios.ftsgeology.volcano.AshFall}): it goes by the clock from now on. */
    public static void fell(ServerLevel level, int cx, int cz) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        Land l = LANDS.get(CalderaAftermath.key(cx, cz));
        if (l == null) consider(cx, cz);
        else if (l.ready && !l.fell && !isle(level, cx, cz)) l.ready = false;
    }

    private static boolean isle(ServerLevel level, int cx, int cz) {
        return com.jeladastudios.ftsgeology.volcano.island.SeaIslands.covers(level, new net.minecraft.world.level.ChunkPos(cx, cz));
    }

    /** Whether none of a great eruption's ash is left in a chunk where it only fell. */
    static boolean clean(CalderaAftermath.Kept k, long key) {
        long[] w = k.wash.get(key);
        return w != null && w[0] >= CLEAN;
    }

    /** Forgets what is worked out, for a server that goes. */
    static void clear() {
        LANDS.clear();
        ScorchedLand.clear();
        hurry = nanos = ticks = changed = washed = known = 0;
    }

    static void tick(ServerLevel level, List<CalderaAftermath.Kept> kept, Runnable dirty) {
        // None: told to stay burnt, and only the ash goes.
        int days = GeyserConfig.BURNT_LAND_GREEN_DAYS.get();
        ScorchedLand.tick(level, level.getGameTime() < hurry);
        if (LANDS.isEmpty()) return;
        long t0 = System.nanoTime(), now = level.getGameTime();
        int sum = 1;
        for (CalderaAftermath.Kept k : kept) {
            if (!k.over(now)) continue;
            sum = sum * 31 + (int) k.start;
            if (k.greenFrom == 0) {
                k.greenFrom = now;
                dirty.run();
            }
        }
        if (sum != known) {
            known = sum;
            for (Land l : LANDS.values()) {
                l.ready = false;
                l.next = 0;
            }
        }
        int left = CHANGES, reads = 0;
        for (int i = 0, looks = Math.min(LOOKS, LANDS.size()); i < looks && left > 0 && System.nanoTime() - t0 < LONGEST; i++) {
            long key = LANDS.firstLongKey();
            Land land = LANDS.getAndMoveToLast(key);
            int cx = (int) (key >> 32), cz = (int) key;
            if (!level.hasChunk(cx, cz)) {
                LANDS.remove(key);
                continue;
            }
            if (now < land.next || !CalderaAftermath.ringLoaded(level, cx, cz)) continue;
            land.next = now + AGAIN + (key & 31);
            if (!land.ready) {
                // A few chunks' ground read a tick; not before the eruption has done there what it owes.
                if (!work(level, kept, now, cx, cz, land, days, dirty)) continue;
                reads++;
                if (idle(land, key)) {
                    LANDS.remove(key);
                    if (reads >= READS) break;
                    continue;
                }
                land.ready = true;
                land.next = 0;
                // What it is owed next, before the land waiting behind it.
                LANDS.getAndMoveToFirst(key);
                if (reads >= READS) break;
                continue;
            }
            boolean slow = now >= hurry && !land.late && near(level, cx, cz);
            int most = Math.min(left, slow ? NEAR_CHANGES : CHANGES);
            int thinned = 0;
            boolean behind = false;
            for (CalderaAftermath.Kept k : land.all) {
                int may = most * WASHES - thinned;
                if (may <= 0) behind = true;
                else {
                    int w = wash(level, cx, cz, land, k, now, may, slow, dirty);
                    if (w < 0) behind = true;
                    thinned += w < 0 ? ~w : w;
                }
            }
            if (land.fell && !behind) {
                // A chunk's at once or not at all: where it stopped half way is not kept.
                int w = most * WASHES - thinned < 256 && !slow ? -1 : washFall(level, cx, cz, land, now, slow);
                if (w < 0) behind = true;
                thinned += w < 0 ? ~w : w;
            }
            // Its ash first, as far as it is to go by now: then what can grow is seen as it lies.
            int did = (thinned + WASHES - 1) / WASHES;
            washed += thinned;
            if (behind) did = most;
            else if (did < most && land.by != null && days > 0) {
                int grew = green(level, cx, cz, land, now, days, most - did, dirty);
                did += grew;
                changed += grew;
            }
            if (did < most) {
                land.late = false;
                if (idle(land, key)) LANDS.remove(key);
                else if (land.by == null) land.next = now + 20 * AGAIN + (key & 255);
            }
            left -= did;
            // More of it due: at the head of the line again, unless someone looks on.
            if (did == most && most == CHANGES) {
                land.next = 0;
                LANDS.getAndMoveToFirst(key);
            }
        }
        nanos += System.nanoTime() - t0;
        ticks++;
    }

    /** Whether there is nothing left to do in a chunk: nothing in it to turn green, and no ash. */
    private static boolean idle(Land land, long key) {
        if (land.reached || land.fell) return false;
        for (CalderaAftermath.Kept k : land.all) if (!clean(k, key)) return false;
        return true;
    }

    // === The ash washed off ============================================================================================

    /** Whether the ash at a place goes by the land's clock, not by random ticks (VolcanicAshBlock): never by both. */
    public static boolean washes(ServerLevel level, BlockPos p) {
        if (LANDS.isEmpty() || !Level.OVERWORLD.equals(level.dimension())) return false;
        Land l = LANDS.get(CalderaAftermath.key(p.getX() >> 4, p.getZ() >> 4));
        if (l == null || !l.ready) return l != null;
        int c = (p.getX() & 15) << 4 | p.getZ() & 15;
        return l.fell || !over(l.ash[c], CalderaAftermath.key(p.getX() >> 4, p.getZ() >> 4), l.gone[c], GeyserConfig.ASH_WEATHERING.get());
    }

    /** Whether a great eruption's ash on a column has had its time, or none fell: what lies there after that fell later. */
    private static boolean over(CalderaAftermath.Kept k, long key, float gone, double rate) {
        if (k == null) return true;
        long[] w = k.wash.get(key);
        return w != null && w[0] * rate / DAY >= gone;
    }

    /**
     * Takes off the ash an eruption's land in a chunk has lost since it was last washed, on {@code most} columns at most:
     * how many were thinned, or that number's complement where some of it is still to do. Where someone looks on, some
     * days at a stretch and not all that is owed at once.
     */
    private static int wash(ServerLevel level, int cx, int cz, Land land, CalderaAftermath.Kept k, long now, int most, boolean slow,
                            Runnable dirty) {
        double rate = GeyserConfig.ASH_WEATHERING.get() / DAY;
        // Told to keep it: its time does not run on either.
        if (rate <= 0) return 0;
        long key = CalderaAftermath.key(cx, cz), age = now - k.greenFrom;
        long[] w = k.wash.get(key);
        long done = w == null ? 0 : w[0], stretch = w == null ? 0 : w[1], end = stretch >> 8;
        int next = (int) (stretch & 255), thinned = 0;
        if (stretch == 0) {
            if (age - done < WASH_EVERY) return 0;
            end = slow ? Math.min(age, done + Math.max(WASH_EVERY, (long) (0.6 / rate))) : age;
        }
        LevelChunk chunk = level.getChunk(cx, cz);
        for (; next < 256 && thinned < most; next++) {
            int c = next * 109 & 255;
            if (land.ash[c] != k || done * rate >= land.gone[c]) continue;
            if ((thin(level, chunk, cx * 16 + (c >> 4), cz * 16 + (c & 15), land.gone[c], land.phase[c], end * rate, land.most[c],
                    land.by == null || land.by[c] == null) & 1) != 0) thinned++;
        }
        if (w == null) k.wash.put(key, w = new long[2]);
        boolean through = next >= 256;
        w[0] = through ? end : done;
        w[1] = through ? 0 : end << 8 | next;
        dirty.run();
        if (through && !CalderaAftermath.burns(k, cx, cz)) {
            boolean any = false;
            for (int c = 0; c < 256 && !any; c++) any = land.ash[c] == k && end * rate < land.gone[c];
            // The last of it is gone: the chunk is not looked at again for it.
            if (!any) {
                w[0] = CLEAN;
                return thinned;
            }
        }
        return through && age - end < WASH_EVERY ? thinned : ~thinned;
    }

    /**
     * Takes off what a chunk has lost of ash whose depth is not known, a smaller eruption's, since it was last washed; the
     * columns a great eruption's own ash still lies on are left to {@link #wash}. How many were thinned, or that number's
     * complement where some time is still to be made up. A chunk where none is left is not looked at again until ash falls.
     */
    private static int washFall(ServerLevel level, int cx, int cz, Land land, long now, boolean slow) {
        double weathers = GeyserConfig.ASH_WEATHERING.get(), rate = weathers / DAY;
        long[] w = com.jeladastudios.ftsgeology.volcano.AshFall.washed(level, cx, cz);
        if (w == null) land.fell = false;
        if (rate <= 0 || w == null || now - w[1] < WASH_EVERY) return 0;
        long key = CalderaAftermath.key(cx, cz), end = slow ? w[1] + WASH_EVERY : now;
        double from = (w[1] - w[0]) * rate, to = (end - w[0]) * rate;
        LevelChunk chunk = level.getChunk(cx, cz);
        int thinned = 0;
        boolean any = false;
        for (int c = 0; c < 256; c++) {
            if (!over(land.ash[c], key, land.gone[c], weathers)) {
                any = true;
                continue;
            }
            int n = GreenRule.lost(land.pace[c], land.phase[c], to) - GreenRule.lost(land.pace[c], land.phase[c], from);
            int did = thin(level, chunk, cx * 16 + (c >> 4), cz * 16 + (c & 15), 0, 0, 0, -n, land.by == null || land.by[c] == null);
            if ((did & 1) != 0) thinned++;
            any |= (did & 2) != 0;
        }
        com.jeladastudios.ftsgeology.volcano.AshFall.wash(level, cx, cz, w[0], end, !any);
        if (!any) land.fell = false;
        return any && now - end >= WASH_EVERY ? ~thinned : thinned;
    }

    /**
     * Thins the ash on a column with nothing over it but leaves to what is left of it by now ({@link GreenRule#left}, of
     * {@code most} layers), or by {@code -most} layers where that is not more than 0: 1 if any went, and 2 if any is left. The
     * half step under it comes back ({@link VolcanicAshBlock#less}), snow on it comes down with it, and ash a player laid
     * stays. Rain drips through a wood's crowns, and left there the ash stood in a grey ring under every tree for good.
     * On ground that is {@code alive}, not burnt, a step of earth has the grass beside it over it at once: left to random ticks
     * a slope came out in brown stripes that turned green only round a player.
     */
    private static int thin(ServerLevel level, LevelChunk chunk, int x, int z, double gone, double phase, double at, int most,
                            boolean alive) {
        BlockPos p = new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15), z);
        if (chunk.getBlockState(p).is(Blocks.SNOW)) p = p.below();
        BlockState ash = chunk.getBlockState(p.above());
        if (ash.is(ModBlocks.VOLCANIC_ASH.get())) p = p.above();
        else ash = chunk.getBlockState(p);
        if (!ash.is(ModBlocks.VOLCANIC_ASH.get())) return 0;
        // How much lies on it in all: a deep bed over a half step stands in two blocks.
        int lies = 0;
        BlockPos.MutableBlockPos m = p.mutable();
        for (BlockState s = ash; s.is(ModBlocks.VOLCANIC_ASH.get()) && !PlayerBuilt.contains(level, m); s = chunk.getBlockState(m.move(0, -1, 0))) {
            lies += VolcanicAshBlock.fallen(s);
        }
        if (lies == 0) return 0;
        int left = most > 0 ? GreenRule.left(gone, phase, at, most) : Math.max(0, lies + most), off = lies - left;
        if (off <= 0) return 2;
        BlockState snow = chunk.getBlockState(p.above());
        boolean snowed = snow.is(Blocks.SNOW);
        while (off > 0 && ash.is(ModBlocks.VOLCANIC_ASH.get())) {
            int here = VolcanicAshBlock.fallen(ash);
            BlockState to = VolcanicAshBlock.less(ash, Math.max(1, Math.min(here, off)), chunk.getBlockState(p.below()));
            if (off >= here && snowed) {
                level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                // Down to what it lies on, unless more ash goes from under it.
                if (to.isAir() && off == here) to = snow;
            }
            if (alive && to.is(ModBlocks.DIRT_SLAB.get()) && grassBeside(level, p)) to = ModBlocks.GRASS_SLAB.get().defaultBlockState();
            level.setBlock(p, to, Block.UPDATE_CLIENTS);
            off -= here;
            p = p.below();
            ash = chunk.getBlockState(p);
        }
        return left > 0 ? 3 : 1;
    }

    /** Whether living grass is next to a half step, a block up or down or level with it, under ash or not. */
    private static boolean grassBeside(ServerLevel level, BlockPos p) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            for (int dy = -1; dy <= 1; dy++) {
                BlockState s = level.getBlockState(m.set(p.getX() + d.getStepX(), p.getY() + dy, p.getZ() + d.getStepZ()));
                if (s.is(Blocks.GRASS_BLOCK) || s.is(ModBlocks.GRASS_SLAB.get())) return true;
            }
        }
        return false;
    }

    static boolean near(ServerLevel level, int cx, int cz) {
        for (ServerPlayer p : level.players()) {
            if (Math.hypot(cx * 16 + 8 - p.getX(), cz * 16 + 8 - p.getZ()) < NEAR) return true;
        }
        return false;
    }

    // === The land read once ============================================================================================

    /** Reads a chunk's land and works out when each of its columns greens; false while an eruption still owes it any. */
    private static boolean work(ServerLevel level, List<CalderaAftermath.Kept> kept, long now, int cx, int cz, Land land, int days,
                                Runnable dirty) {
        double weathers = GeyserConfig.ASH_WEATHERING.get();
        long key = CalderaAftermath.key(cx, cz);
        java.util.Arrays.fill(land.ash, null);
        land.by = null;
        land.reached = false;
        land.all.clear();
        boolean isle = isle(level, cx, cz);
        land.fell = !isle && com.jeladastudios.ftsgeology.volcano.AshFall.lies(level, cx, cz);
        Ground ground = null;
        // The latest first: ground burnt twice heals from the second time.
        for (int i = kept.size() - 1; i >= 0; i--) {
            CalderaAftermath.Kept k = kept.get(i);
            if (!k.over(now) || !k.active()) continue;
            boolean burns = CalderaAftermath.burns(k, cx, cz), falls = !clean(k, key) && CalderaAftermath.ashes(k, cx, cz);
            if (!burns && !falls) continue;
            land.reached |= burns;
            if (!CalderaAftermath.burnt(k, cx, cz)) return false;
            CurrentShape shape = burns ? CalderaAftermath.shape(level, k) : null;
            if (burns && shape == null) return false;
            if (ground == null) ground = new Ground(level, cx, cz);
            boolean any = false;
            for (int c = 0; c < 256; c++) {
                if (land.by != null && land.by[c] != null) continue;
                int x = cx * 16 + (c >> 4), z = cz * 16 + (c & 15);
                double place = burns ? shape.bed(x + 0.5, z + 0.5, shape.cut(level, x + 0.5, z + 0.5)) : Double.MAX_VALUE;
                // As the burning takes it (CurrentShape.rim): all of a hill the surge came over, its very edge too.
                if (burns && shape.hill(x + 0.5, z + 0.5)) place = Math.min(place, CalderaFallout.BURN - 0.01);
                if (place > CalderaFallout.BURN) {
                    double layers = falls && !isle && land.ash[c] == null ? CalderaAftermath.fellOn(k, x, z) : 0;
                    if (layers <= 0) continue;
                    any = true;
                    land.ash[c] = k;
                    land.most[c] = (byte) Math.max(1, Math.min(8, Math.round(1.25 * layers)));
                    land.gone[c] = (float) GreenRule.fallGone(layers, GreenRule.pace(k.seed, x, z, ground.steep(c), ground.wet(c)));
                    land.phase[c] = (float) GreenRule.phase(k.seed, x, z);
                    continue;
                }
                any = true;
                if (land.by == null) {
                    land.by = new CalderaAftermath.Kept[256];
                    land.due = new float[256];
                }
                Biome biome = ground.biome(level, x, z);
                double in = (CalderaFallout.BURN - place) * CalderaTimeline.FRONT_Z * Math.max(0.05, shape.full);
                GreenRule.Land at = new GreenRule.Land(in, 1 - place, ground.wet(c), ground.steep(c),
                        GreenRule.climate(biome.getBaseTemperature(), biome.getModifiedClimateSettings().downfall(),
                                biome.hasPrecipitation()));
                land.by[c] = k;
                double gone = GreenRule.gone(k.seed, x, z, at);
                // Unless a later one's ash lies over it.
                if (land.ash[c] == null) {
                    land.ash[c] = k;
                    land.most[c] = 8;
                    land.gone[c] = (float) gone;
                    land.phase[c] = (float) GreenRule.phase(k.seed, x, z);
                }
                // Brown for a while from the day its ash is gone.
                double bare = weathers <= 0 || days <= 0 ? 0 : gone / weathers / days + AFTER_ASH * GreenRule.rest(k.seed, x, z);
                land.due[c] = (float) Math.max(bare, GreenRule.due(k.seed, x, z, at));
            }
            if (any) land.all.add(k);
            else if (!burns) {
                // None of its ash is this chunk's: not asked again.
                k.wash.put(key, new long[]{CLEAN, 0});
                dirty.run();
            }
        }
        if (land.fell) {
            if (ground == null) ground = new Ground(level, cx, cz);
            long seed = level.getSeed();
            for (int c = 0; c < 256; c++) {
                int x = cx * 16 + (c >> 4), z = cz * 16 + (c & 15);
                land.pace[c] = (float) GreenRule.pace(seed, x, z, ground.steep(c), ground.wet(c));
                if (land.ash[c] == null) land.phase[c] = (float) GreenRule.phase(seed, x, z);
            }
        }
        return true;
    }

    /** The heights and the water of a chunk and the ring round it, every other block. */
    static final class Ground {
        private static final int N = 24;
        private final double[] sum = new double[(N + 1) * (N + 1)];
        private final int[] top = new int[N * N];
        private final boolean[] water = new boolean[N * N];

        Ground(ServerLevel level, int cx, int cz) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (int i = 0; i < N; i++) {
                for (int j = 0; j < N; j++) {
                    int x = (cx - 1) * 16 + 2 * i, z = (cz - 1) * 16 + 2 * j;
                    LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    int y = c == null ? level.getSeaLevel() : c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
                    top[i * N + j] = y;
                    water[i * N + j] = c != null && c.getFluidState(m.set(x, y, z)).is(net.minecraft.tags.FluidTags.WATER);
                    sum[(i + 1) * (N + 1) + j + 1] = y + sum[i * (N + 1) + j + 1] + sum[(i + 1) * (N + 1) + j] - sum[i * (N + 1) + j];
                }
            }
        }

        private double mean(int i, int j, int r) {
            int a = Math.max(0, i - r), b = Math.min(N, i + r + 1), c = Math.max(0, j - r), d = Math.min(N, j + r + 1);
            return (sum[b * (N + 1) + d] - sum[a * (N + 1) + d] - sum[b * (N + 1) + c] + sum[a * (N + 1) + c]) / ((b - a) * (d - c));
        }

        /** How steep the land is round a column, by its means and not by single blocks: no stripes along the steps. */
        double steep(int c) {
            int i = 8 + (c >> 5), j = 8 + (c & 15) / 2;
            double a = (mean(i + 2, j, 1) - mean(i - 2, j, 1)) / 8, b = (mean(i, j + 2, 1) - mean(i, j - 2, 1)) / 8;
            return Math.max(0, Math.min(1, (Math.hypot(a, b) - 0.35) / 0.65));
        }

        /** How wet: in a hollow of the land round it, or within some blocks of water. */
        double wet(int c) {
            int i = 8 + (c >> 5), j = 8 + (c & 15) / 2;
            double hollow = Math.max(0, Math.min(1, (mean(i, j, 7) - mean(i, j, 1) - 0.4) / 2.5)), best = 9;
            for (int a = -4; a <= 4; a++) for (int b = -4; b <= 4; b++) if (water[(i + a) * N + j + b] && Math.abs(top[(i + a) * N + j + b] - top[i * N + j]) < 5) best = Math.min(best, 2 * Math.hypot(a, b));
            return Math.max(hollow, 1 - best / 9);
        }

        Biome biome(ServerLevel level, int x, int z) {
            return level.getBiome(new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)).value();
        }
    }

    // === The ground made green =========================================================================================

    /** The columns of a chunk that are due made green, {@code most} of them; how many blocks' worth was changed. */
    private static int green(ServerLevel level, int cx, int cz, Land land, long now, int days, int most, Runnable dirty) {
        LevelChunk chunk = level.getChunk(cx, cz);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        long key = CalderaAftermath.key(cx, cz);
        int did = 0;
        boolean noted = false;
        double soonest = Double.MAX_VALUE;
        // Begun at another column each time, so that what is made up slowly does not come in rows.
        int from = (int) (now * 7 & 255);
        for (int i = 0; i < 256; i++) {
            int c = (from + i * 109) & 255;
            CalderaAftermath.Kept k = land.by[c];
            if (k == null) continue;
            double age = (now - k.greenFrom) / ((double) DAY * days);
            long[] had = k.green.get(key);
            boolean stood = had != null && bit(had, c), grown = had != null && bit(had, 256 + c);
            if (grown) continue;
            double due = land.due[c] + (stood ? GreenRule.GROWN : 0);
            if (age < due) {
                soonest = Math.min(soonest, (due - age) * DAY * days);
                continue;
            }
            soonest = 0;
            if (did >= most) break;
            int x = cx * 16 + (c >> 4), z = cz * 16 + (c & 15);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            BlockPos ground = new BlockPos(x, y, z), above = ground.above();
            BlockState s = chunk.getBlockState(ground), over = chunk.getBlockState(above);
            BlockPos dust = s.is(ModBlocks.VOLCANIC_ASH.get()) ? ground : over.is(ModBlocks.VOLCANIC_ASH.get()) ? above : null;
            if (dust != null && !stood && GeyserConfig.ASH_WEATHERING.get() > 0.0D && closes(level, dust)) {
                // The last dust of ash in the midst of the green: worked into the soil, and the grass closes over it. Not where
                // ash is set never to weather: there all of it stays.
                BlockState ash = level.getBlockState(dust);
                level.setBlock(dust, VolcanicAshBlock.less(ash, 1, level.getBlockState(dust.below())), Block.UPDATE_CLIENTS);
                boolean step = !level.getBlockState(dust).isAir();
                ground = step ? dust : dust.below();
                above = ground.above();
                s = level.getBlockState(ground);
                over = level.getBlockState(above);
                dust = null;
            }
            if (covered(s) || dust != null) {
                // Under ash or a tree's wreck: not yet, and brown for a while once it is gone, longer in one patch than
                // in the next.
                if (age < OVER) land.due[c] = (float) (age + AFTER_ASH * GreenRule.rest(k.seed, x, z));
                continue;
            }
            if (had == null) k.green.put(key, had = new long[WORDS]);
            noted = true;
            boolean own = PlayerBuilt.contains(level, ground) || PlayerBuilt.contains(level, above);
            if (stood || own) {
                set(had, 256 + c);
                set(had, c);
                if (!own && later(level, k.seed, ground, s, over)) did++;
                continue;
            }
            set(had, c);
            if (sprout(level, k.seed, ground, s, over, m)) did++;
        }
        if (noted) dirty.run();
        if (soonest > AGAIN) land.next = now + (long) Math.min(soonest, 1200) + (key & 31);
        return did;
    }

    /** Whether ash at a place is its last thin layer and green ground stands on three of its sides at least. */
    private static boolean closes(ServerLevel level, BlockPos p) {
        BlockState ash = level.getBlockState(p);
        if (ash.getValue(VolcanicAshBlock.STEP).fallen(ash.getValue(VolcanicAshBlock.LAYERS)) > 1
                || !earth(level.getBlockState(p.below())) || PlayerBuilt.contains(level, p)) return false;
        int green = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            for (int dy = 1; dy >= -2; dy--) {
                BlockState s = level.getBlockState(q.above(dy));
                if (!s.is(Blocks.GRASS_BLOCK) && !s.is(ModBlocks.GRASS_SLAB.get()) && !s.is(Blocks.PODZOL)) continue;
                green++;
                break;
            }
        }
        return green >= 3;
    }

    static boolean covered(BlockState s) {
        return s.is(ModBlocks.VOLCANIC_ASH.get()) || s.is(BlockTags.LOGS);
    }

    /** The bare burnt ground at a place made its country's own again, with its first plant; whether anything was. */
    static boolean sprout(ServerLevel level, long seed, BlockPos p, BlockState s, BlockState over, BlockPos.MutableBlockPos m) {
        boolean block = s.is(Blocks.COARSE_DIRT) || s.is(Blocks.DIRT);
        boolean slab = s.is(ModBlocks.COARSE_DIRT_SLAB.get()) || s.is(ModBlocks.DIRT_SLAB.get());
        boolean snow = over.is(Blocks.SNOW);
        if (!block && !slab || !over.isAir() && !snow && !over.is(Blocks.DEAD_BUSH) && !over.is(Blocks.GRASS) && !over.is(Blocks.FERN)) return false;
        if (level.getBrightness(net.minecraft.world.level.LightLayer.SKY, p.above()) < 8) return false;
        net.minecraft.core.Holder<Biome> biome = level.getBiome(p.above());
        GreenRule.Own own = own(biome);
        if (own == GreenRule.Own.BARE) return false;
        if (slab) {
            level.setBlock(p, ModBlocks.GRASS_SLAB.get().withPropertiesOf(s), Block.UPDATE_CLIENTS);
        } else {
            Block to = own != GreenRule.Own.GRASS && GreenRule.floor(seed, p.getX(), p.getZ()) && !stepped(level, p)
                    ? own == GreenRule.Own.PODZOL ? Blocks.PODZOL : Blocks.MYCELIUM : Blocks.GRASS_BLOCK;
            BlockState b = TfcCompat.translate(level, m.set(p), to.defaultBlockState());
            if (snow && b.hasProperty(SnowyDirtBlock.SNOWY)) b = b.setValue(SnowyDirtBlock.SNOWY, true);
            level.setBlock(p, b, Block.UPDATE_CLIENTS);
        }
        if (over.isAir()) plant(level, p.above(), biome, GreenRule.first(seed, p.getX(), p.getZ()));
        return true;
    }

    /** Whether a half step lies beside a block or on one beside it: those are grass, and dark earth between them made stripes. */
    private static boolean stepped(ServerLevel level, BlockPos p) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            if (level.getBlockState(q).getBlock() instanceof SlabBlock || level.getBlockState(q.above()).getBlock() instanceof SlabBlock) return true;
        }
        return false;
    }

    /** Flowers, tall grass and bushes on ground that has been green a while; whether anything was set. */
    static boolean later(ServerLevel level, long seed, BlockPos p, BlockState s, BlockState over) {
        if (!s.is(Blocks.GRASS_BLOCK) && !s.is(ModBlocks.GRASS_SLAB.get()) && !s.is(Blocks.PODZOL)) return false;
        if (!over.isAir() && !over.is(Blocks.GRASS) && !over.is(Blocks.FERN)) return false;
        GreenRule.Plant kind = GreenRule.later(seed, p.getX(), p.getZ());
        if (kind == GreenRule.Plant.NONE || kind == GreenRule.Plant.SHORT && !over.isAir()) return false;
        plant(level, p.above(), level.getBiome(p.above()), kind);
        return true;
    }

    private static void plant(ServerLevel level, BlockPos p, net.minecraft.core.Holder<Biome> biome, GreenRule.Plant kind) {
        boolean taiga = biome.is(BiomeTags.IS_TAIGA);
        BlockState low = (taiga && (p.getX() * 31 + p.getZ() * 17 & 3) != 0 ? Blocks.FERN : Blocks.GRASS).defaultBlockState();
        BlockState b = switch (kind) {
            case NONE -> null;
            case SHORT -> low;
            case TALL -> (taiga ? Blocks.LARGE_FERN : Blocks.TALL_GRASS).defaultBlockState();
            case WHITE -> Blocks.OXEYE_DAISY.defaultBlockState();
            case YELLOW -> Blocks.DANDELION.defaultBlockState();
            case BLUE -> Blocks.CORNFLOWER.defaultBlockState();
            case BUSH -> taiga ? Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 1) : Blocks.TALL_GRASS.defaultBlockState();
        };
        if (b == null || !b.canSurvive(level, p)) return;
        if (b.getBlock() instanceof DoublePlantBlock) {
            if (level.getBlockState(p.above()).isAir()) DoublePlantBlock.placeAt(level, b, p, Block.UPDATE_CLIENTS);
            return;
        }
        level.setBlock(p, b, Block.UPDATE_CLIENTS);
    }

    /** A country's own ground: a desert's and a badland's bare one stays as it is, the old pine woods and the mushroom land have their own. */
    private static GreenRule.Own own(net.minecraft.core.Holder<Biome> biome) {
        if (biome.is(Tags.Biomes.IS_DESERT) || biome.is(BiomeTags.IS_BADLANDS)) return GreenRule.Own.BARE;
        if (!biome.value().hasPrecipitation() && !biome.is(BiomeTags.IS_SAVANNA)) return GreenRule.Own.BARE;
        if (biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA)) return GreenRule.Own.PODZOL;
        return biome.is(Tags.Biomes.IS_MUSHROOM) ? GreenRule.Own.MYCELIUM : GreenRule.Own.GRASS;
    }

    static boolean bit(long[] a, int i) {
        return (a[i >> 6] >>> (i & 63) & 1) != 0;
    }

    static void set(long[] a, int i) {
        a[i >> 6] |= 1L << (i & 63);
    }

    // === What a player turns over stays as they left it =================================================================

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && earth(event.getState())) theirs(level, event.getPos());
    }

    @SubscribeEvent
    public static void onTool(BlockEvent.BlockToolModificationEvent event) {
        // Told of each try, a half step's too, which no tool works: only whole earth is tilled or trodden to a path.
        if (!event.isSimulated() && event.getLevel() instanceof ServerLevel level && event.getState().is(BlockTags.DIRT)) theirs(level, event.getPos());
    }

    private static boolean earth(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(ModBlocks.COARSE_DIRT_SLAB.get()) || s.is(ModBlocks.DIRT_SLAB.get()) || s.is(ModBlocks.GRASS_SLAB.get());
    }

    private static void theirs(ServerLevel level, BlockPos p) {
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        ScorchedLand.theirs(level, p.getX(), p.getZ());
        int cx = p.getX() >> 4, cz = p.getZ() >> 4, c = (p.getX() & 15) << 4 | p.getZ() & 15;
        CalderaAftermath.eachBurnt(level, cx, cz, k -> {
            long[] a = k.green.computeIfAbsent(CalderaAftermath.key(cx, cz), q -> new long[WORDS]);
            set(a, c);
            set(a, 256 + c);
        });
    }

    // === By hand =======================================================================================================

    /**
     * {@code /geology burntland}: how much land is being looked at and what it costs; {@code age <days>} makes every
     * kept eruption's burnt land that many days older, and all ash that ever fell, to see it turn green without waiting for it.
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        var days = net.minecraft.commands.Commands.argument("days", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 3650));
        return net.minecraft.commands.Commands.literal("burntland")
                .executes(ctx -> say(ctx.getSource(), String.format(java.util.Locale.ROOT,
                        "burnt land: %d chunks in memory, %d columns turned green, ash thinned %d times, %.4f ms a tick over %d ticks; %d chunks scorched by ordinary eruptions; %s",
                        LANDS.size(), changed, washed, ticks == 0 ? 0 : nanos / 1e6 / ticks, ticks, ScorchedLand.chunks(ctx.getSource().getLevel()), CalderaAftermath.greenAges(ctx.getSource().getLevel()))))
                .then(net.minecraft.commands.Commands.literal("age").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        .then(days.executes(ctx -> {
                            int d = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "days");
                            hurry = ctx.getSource().getLevel().getGameTime() + 6000;
                            for (Land l : LANDS.values()) l.next = 0;
                            nanos = ticks = 0;
                            com.jeladastudios.ftsgeology.volcano.AshFall.age(ctx.getSource().getLevel(), (long) d * DAY);
                            ScorchedLand.age(ctx.getSource().getLevel(), (long) d * DAY);
                            return say(ctx.getSource(), CalderaAftermath.ageGreen(ctx.getSource().getLevel(), (long) d * DAY)
                                    + " eruptions' burnt land made " + d + " days older");
                        })));
    }

    private static int say(net.minecraft.commands.CommandSourceStack to, String what) {
        to.sendSuccess(() -> net.minecraft.network.chat.Component.literal(what), false);
        return 1;
    }
}
