// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * What the caldera preview's ash and its pyroclastic current do to the ground round the players, a little each tick.
 *
 * <p><b>Ash fall.</b> Under the umbrella, ash settles out: the mod's own volcanic ash, layer by layer, deeper the nearer
 * the vent (a block and more within a couple of kilometres over the half hour, a layer or two at the umbrella's
 * edge), on the ground and on roofs, which may give way under it as under any eruption's ash (AshLoad).</p>
 *
 * <p><b>The current.</b> Column by column as its front reaches them: where its wall touches, what grows catches fire
 * (leaves and crowns burn, plants go up, grass is scorched); some way behind the wall the fires are out, the trees
 * mostly gone, and a bed of hot ash a few layers deep is laid over it. Anything alive inside the current is set alight
 * and badly hurt: nothing survives one. What was built in its way burns and is knocked down to rubble, players' builds
 * too unless calderaCurrentRazes says otherwise (see {@link #sweep}).</p>
 */
public final class CalderaFallout {

    /** Columns an ash sample looks at round each player each tick, and how far from the player. */
    private static final int ASH_SAMPLES = 30, ASH_RANGE = 160;
    /**
     * Chunks the current is swept over in a tick, at most, and the time it may take of a tick, nanoseconds: at a view of
     * twenty-four chunks some two thousand lie under it, and two a tick took a minute to go round them.
     */
    private static final int CHUNKS_PER_TICK = 12;
    private static final long SWEEP_BUDGET = 3_000_000L;
    /** A chunk looked at waits this many ticks before its next turn, and is put back this many times at most for its creatures. */
    private static final int REVISIT = 40, MOST_WAITS = 200;
    /** Ticks after the wall touched the edge that its fires are out and what they left standing comes down. */
    private static final long SETTLE = 1200;
    /**
     * Ash samples a chunk takes while it runs before it counts as ashed, at least ({@link #ashedEnough}). Fewer, and
     * the aftermath lays what is missing later.
     */
    static final int ASHED_SAMPLES = 24;
    /** The current's height over the ground, blocks: inside it nothing lives. */
    private static final double CURRENT_HEIGHT = 220;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    private static final class State {
        /**
         * Columns already burnt (the first 256 bits of a chunk) and already bedded in ash (the next 256), per chunk.
         */
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> swept =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        /** Chunks the current is over and not yet all swept: the one nearest a player goes first (see {@link #next}). */
        final LongSet queued = new LongOpenHashSet();
        /** The game tick each queued chunk was last looked at, so one waiting on the front does not hold up the rest. */
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap seen = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        /** Chunks the current is done with for this scene (swept whole, or all it will get): not queued again. */
        final LongSet finished = new LongOpenHashSet();
        /** Chunks at the burnt edge with something built in them, and the tick their fires are out and they settle. */
        final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap settle = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
        /** Chunks whose creatures it has killed: once a scene, so what wanders onto the burnt ground later lives. */
        final LongSet slain = new LongOpenHashSet();
        /** Times a chunk has been put back to wait for its creatures to be read in. */
        final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap waits = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        /** Chunks of far villages held loaded for the current (CalderaVillages): swept before the players' own. */
        final LongSet adopted = new LongOpenHashSet();

    }

    /**
     * How far inside the current's ellipse the ground burns, and how far it is bedded in ash. It burns out to the
     * ellipse, where the wall the clients see thins away (its rim slopes off from about 0.82 of the way out to a
     * little past it); nine tenths of the way out what was built is down and the ground bedded in ash, once the wall
     * has gone by: the cloud first, the fire with it, the ash after.
     */
    public static final double BURN = 1.0, BEHIND = 0.9;
    /**
     * From this far out in the current's full reach to where it only burns (BEHIND), it lays the trees flat instead of
     * taking them: the blowdown round a great eruption, every trunk pointing away from the vent, with the scorched
     * trees left standing in the ring outside it; and the share of the trunks there that go down.
     */
    public static final double FELL_FROM = 0.72;
    /**
     * The current's rim is no drawn line. Its two lines on the ground, where its ash bed ends ({@link #BEHIND}) and
     * where its scorching ends ({@link #BURN}), were the ellipse itself, as sharp as a ruler's edge from a hill. Out
     * from {@link #RIM_FROM} a column's place in the current is moved by the place: drawn in by up to
     * {@link #RIM_LOBES} blocks in lobes some tens of blocks across, and by {@link #RIM_SPECK} more column by column, so
     * both lines run in tongues and break up into patches; the bed thins to a single layer over {@link #RIM_THIN} of the
     * reach before it ends, and a dusting lies on past it in patches. Only ever inward: nothing is burnt outside the
     * ellipse the client draws.
     */
    static final double RIM_FROM = 0.8, RIM_LOBES = 34, RIM_FINE = 8, RIM_SPECK = 10, RIM_THIN = 0.12;
    private static final float FELLED = 0.75f;
    /**
     * Where the ground was bedded before round 237 moved the edge out to the wall: still the line for eruptions saved
     * by older jars, and the one the collapse waits on (CalderaCollapse.firstJolt), whose timing it keeps.
     */
    public static final double BEHIND_236 = 0.75;
    /** Bits of a chunk's swept set: its 256 columns burnt, then its 256 columns bedded in ash. */
    private static final int ALL = 512, ASHED = 256;

    private CalderaFallout() {}

    static void forget(CalderaPreviewPacket scene) {
        STATES.remove(scene);
    }

    static void forgetAll() {
        STATES.clear();
        CurrentShape.forgetAll();
    }

    /**
     * Ash per sample at a distance from the umbrella's middle, 0 to 1: one near the vent, falling off to a tenth at the
     * umbrella's edge, none past it.
     */
    public static double ashRate(double distance, double umbrella) {
        if (umbrella <= 0 || distance >= umbrella) return 0;
        return 0.1 + 0.9 * Math.exp(-distance / 1_800);
    }

    /**
     * Whether a chunk that has taken {@code samples} of ash while the eruption ran (a layer on a column each) has had
     * its whole fall ({@link #wholeFall}) on all its columns: it is left as it lies. At a count the same everywhere (one
     * column in ten) the land round a player there for a minute or two counted as ashed, and stood a green square of
     * chunks in the ash laid on all the rest (round 405); at half the fall it stood half as deep as the next chunk, which
     * had just missed the count. A chunk partly under water never reaches it, and is owed next to nothing
     * (CalderaAftermath.missingAsh).
     */
    static boolean ashedEnough(int samples, double rate, double time) {
        return samples >= Math.max(ASHED_SAMPLES, 256 * wholeFall(rate, time));
    }

    /**
     * The layers of ash that count as the whole fall on a column at the {@code rate} of its place, over an eruption
     * {@code time} as long as the caldera's: about four fifths of what a player there all through it sees fall.
     */
    static double wholeFall(double rate, double time) {
        return CalderaAftermath.ASH_MOST * rate * time;
    }

    /**
     * A column's place in the current's full reach as its rim really ran (see {@link #RIM_FROM}): {@code eFull} itself
     * well inside, and never less than it.
     *
     * @param eFull the column's place in the ellipse at the current's full reach
     * @param full  that reach (the eruption's space)
     */
    static double rim(int x, int z, double eFull, double full) {
        if (eFull < RIM_FROM) return eFull;
        double lobes = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 5303, z - 911, 56.0);
        double fine = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x - 1213, z + 3371, 11.0);
        double in = RIM_LOBES * lobes + RIM_FINE * fine + RIM_SPECK * speck(x, z, 0x51L);
        // Coming in over the first of the band, so the bed's inside does not jump where the rule starts.
        double weight = Math.min(1.0, (eFull - RIM_FROM) / 0.05);
        return eFull + weight * in / (CalderaTimeline.FRONT_Z * Math.max(0.05, full));
    }

    /** A column's own roll, 0 to 1, the same every time it is asked. */
    static double speck(int x, int z, long salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) / (double) (1L << 53);
    }

    /** How much of its bed the current laid at a place, 1 inside to 0 where the bed ends: it thins toward its rim. */
    static double thin(double rim) {
        return Math.max(0.0, Math.min(1.0, (BEHIND - rim) / RIM_THIN));
    }

    /** Whether a column past the bed's end has a dusting: most right at its end, fewer on out, none at the scorch's end. */
    static boolean dusted(int x, int z, double rim) {
        double p = (BURN - rim) / (BURN - BEHIND);
        return rim > BEHIND && p > 0 && speck(x, z, 0x77L) < p * p;
    }

    /** Where a point stands in the current's ellipse: under 1 inside it. */
    public static double inCurrent(double dx, double dz, double front) {
        return inCurrent(dx, dz, front, 0);
    }

    /**
     * Whether any column of a chunk may lie where the current's wall touches ({@link #BURN}): the value at the chunk's
     * middle less the most it changes over half a chunk's diagonal (as CalderaCollapse.reaches), right for a turned
     * ellipse, where a chunk's nearest corner to the vent need not be its nearest point to the wall.
     */
    public static boolean reaches(int cx, int cz, double ox, double oz, double front, double turn) {
        if (front <= 0) return false;
        double mid = inCurrent(cx * 16 + 8 - ox, cz * 16 + 8 - oz, front, turn);
        return mid - 11.4 / (CalderaTimeline.FRONT_Z * front) <= BURN;
    }

    /**
     * The current as saved eruptions of the jars before round 229 had it: 4000 by 2000 blocks, not turned, its
     * aftermath out to where its ash settled ({@link #BEHIND_236}). Their land is left as their own rules marked it.
     */
    public static boolean legacyReaches(double nx, double nz, double front) {
        if (front <= 0) return false;
        double ax = 4_000 * front, az = 2_000 * front;
        return Math.sqrt(nx * nx / (ax * ax) + nz * nz / (az * az)) <= BEHIND_236;
    }

    /**
     * The same for a current turned by {@code turn} radians with its caldera (the scene's turn): its long way along the
     * caldera's long way, as the ring's (CalderaCollapse.inRing), the shader's current turned alike.
     */
    public static double inCurrent(double dx, double dz, double front, double turn) {
        if (front <= 0) return Double.MAX_VALUE;
        double c = Math.cos(turn), n = Math.sin(turn);
        double u = dx * c - dz * n, v = dx * n + dz * c;
        double ax = CalderaTimeline.FRONT_X * front, az = CalderaTimeline.FRONT_Z * front;
        return Math.sqrt(u * u / (ax * ax) + v * v / (az * az));
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        double age = level.getGameTime() - scene.startTick();
        CalderaTimeline.Frame frame = scene.profile().frame(age);
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        RandomSource rng = level.getRandom();
        State state = STATES.computeIfAbsent(scene, s -> new State());

        // Ash under the umbrella, its middle carried downwind as the clients draw it.
        double umbrella = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        if (umbrella > 0 && GeyserConfig.VOLCANIC_ASHFALL.get()) {
            double[] middle = AshSky.umbrellaMiddle(ox, oz, scene.windX(), scene.windZ(), age);
            double ux = middle[0], uz = middle[1];
            double driftX = scene.windX() * AshSky.drift(age), driftZ = scene.windZ() * AshSky.drift(age);
            // Its record, for what each chunk has had; none for an eruption that leaves no aftermath.
            CalderaAftermath.Kept kept = CalderaAftermath.kept(level, scene);
            for (ServerPlayer player : level.players()) {
                for (int k = 0; k < ASH_SAMPLES; k++) {
                    int x = player.blockPosition().getX() + rng.nextInt(ASH_RANGE * 2 + 1) - ASH_RANGE;
                    int z = player.blockPosition().getZ() + rng.nextInt(ASH_RANGE * 2 + 1) - ASH_RANGE;
                    double rate = ashRate(AshSky.umbrellaDistance(x - ux, z - uz, driftX, driftZ, umbrella), umbrella);
                    if (rate <= 0 || rng.nextDouble() > rate) continue;
                    // The blocks beside it too: the layer laid updates them.
                    if (!com.jeladastudios.ftsgeology.util.Loaded.near(level, x, z, 1) || TerrainProbe.hasFluidAbove(level, x, z)) continue;
                    int g = TerrainProbe.groundY(level, x, z);
                    if (g == Integer.MIN_VALUE) continue;
                    VolcanoEruption.layAsh(level, x, g, z, 1);
                    if (kept != null) CalderaAftermath.ashFell(level, kept, x >> 4, z >> 4, rate);
                }
            }
        }

        // The current: chunks round the players its front has reached. Once it has settled, the chunks a player comes
        // to behind it are still swept as it left them (with nobody in it to burn).
        if (frame.front() <= 0) return;
        // The ground it runs over (CurrentShape): until its run over the land is worked out, the current waits.
        CurrentShape shape = CurrentShape.of(level, scene);
        if (shape == null) return;
        // The whole view round each player, so what is seen burning burns; its living things only nearer.
        int view = Math.min(32, level.getServer().getPlayerList().getViewDistance());
        for (ServerPlayer player : level.players()) {
            int pcx = player.blockPosition().getX() >> 4, pcz = player.blockPosition().getZ() >> 4;
            for (int cx = pcx - view; cx <= pcx + view; cx++) {
                for (int cz = pcz - view; cz <= pcz + view; cz++) {
                    if (!shape.reaches(cx, cz, frame.front())) continue;
                    long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
                    java.util.BitSet done = state.swept.get(key);
                    if (done != null && done.cardinality() == ALL || state.finished.contains(key)) continue;
                    state.queued.add(key);
                }
            }
            // Whoever is inside it now.
            if (frame.currentLeft() <= 0) continue;
            net.minecraft.world.damagesource.DamageSource current = new net.minecraft.world.damagesource.DamageSource(
                    level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                            .getHolderOrThrow(com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.DAMAGE));
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(Math.min(12, view) * 16))) {
                if (shape.touch(level, e.getX(), e.getZ(), frame.front()) > BURN) continue;
                int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
                if (e.getY() > g + CURRENT_HEIGHT * frame.currentLeft()) continue;
                // It runs over the ground: what is in a cave under it is out of its way; indoors is not.
                if (e.getY() < g - 4 && com.jeladastudios.ftsgeology.volcano.AshCasts.underGround(level, e, g)) continue;
                // Six hundred degrees of ash and gas: nothing caught in it lives.
                e.setSecondsOnFire(15);
                com.jeladastudios.ftsgeology.volcano.AshCasts.caught(e);
                if (level.getGameTime() % 5 == 0) e.hurt(current, 10f);
            }
        }
        // Chunks in turn, the nearest a player first, to a time budget: each its columns now behind the wall. One not
        // finished goes round again while the front still grows over it; once it is at its full reach and a turn has
        // added nothing, what is left of it (the edge the wall touched) is the aftermath's.
        long began = System.nanoTime(), now = level.getGameTime();
        double full = scene.profile().space();
        boolean growing = frame.front() < full;
        for (int n = 0; n < CHUNKS_PER_TICK && !state.queued.isEmpty(); n++) {
            if (n > 0 && System.nanoTime() - began > SWEEP_BUDGET) break;
            long key = next(state, level, now);
            if (key == Long.MIN_VALUE) break;
            state.seen.put(key, now);
            int cx = (int) (key >> 32), cz = (int) key;
            // Not loaded, or (kept with the world) swept whole before a restart.
            if (CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.CURRENT)) {
                state.finished.add(key);
                drop(state, key);
                continue;
            }
            // Not loaded now: put by until a player brings it back (its look-in time kept, so it waits its turn).
            if (!level.hasChunk(cx, cz)) {
                state.queued.remove(key);
                state.adopted.remove(key);
                state.waits.remove(key);
                continue;
            }
            // What was living there when the wall came is dead, out past the players' near round too, or come to after
            // the current had settled: its creatures are waited for, as they are read in a little after the ground.
            if (!level.areEntitiesLoaded(key(cx, cz)) && state.waits.addTo(key, 1) < MOST_WAITS) {
                state.seen.put(key, now - REVISIT + 5);
                continue;
            }
            java.util.BitSet done = state.swept.computeIfAbsent(key, k -> new java.util.BitSet(ALL));
            int had = done.cardinality();
            // A chunk held loaded but not ticking (a far village's) has no fire burning: its edge settles at once.
            boolean ticking = level.shouldTickBlocksAt(key(cx, cz));
            if (sweep(level, cx, cz, shape, frame.front(), done, rng, !ticking)) {
                state.settle.putIfAbsent(key, now + SETTLE);
            }
            if (state.slain.add(key)) slay(level, cx, cz, shape, frame.front());
            if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
            // A far village's chunk is held loaded ahead of the front for this: it waits for it however far off it is.
            boolean more = done.cardinality() < ALL && (growing || done.cardinality() > had)
                    && (state.adopted.contains(key) || shape.at(cx * 16 + 8, cz * 16 + 8, frame.front()) < 1.6);
            if (!more) {
                // At its full reach, all it will get: the edge it only touched is the aftermath's.
                if (!growing || done.cardinality() == ALL) state.finished.add(key);
                drop(state, key);
            }
        }
        // The burnt edge, once its fires are out: what they left standing of what was built comes down.
        if (!state.settle.isEmpty() && System.nanoTime() - began < SWEEP_BUDGET) {
            for (var it = state.settle.long2LongEntrySet().iterator(); it.hasNext(); ) {
                var en = it.next();
                if (en.getLongValue() > now) continue;
                long key = en.getLongKey();
                it.remove();
                int cx = (int) (key >> 32), cz = (int) key;
                // Not loaded now: the aftermath settles it when it is (its burnt columns are not yet bedded). Loaded with
                // its ring, as the sweep asks: a chunk still coming in from disk has no player's blocks known yet, and its
                // builds were taken for the ground and razed.
                if (!CalderaAftermath.ringLoaded(level, cx, cz)) continue;
                java.util.BitSet done = state.swept.get(key);
                if (done != null) {
                    sweep(level, cx, cz, shape, frame.front(), done, rng, true);
                    if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
                }
                if (System.nanoTime() - began > SWEEP_BUDGET) break;
            }
        }
    }

    /**
     * {@code /geology yellowstone here}: where a place lies in the current of the eruption running now (or the last
     * one kept), how far it has burnt and been bedded there, and how much is still waiting.
     */
    static net.minecraft.network.chat.Component here(ServerLevel level, CalderaPreviewPacket scene, double x, double z) {
        double ox, oz, turn, front;
        int burnt, bedded, waiting;
        double reach = 1;
        boolean follows = false;
        if (scene != null) {
            reach = scene.profile().space();
            follows = CalderaAftermath.follows(level, scene);
            ox = scene.origin().getX() + 0.5;
            oz = scene.origin().getZ() + 0.5;
            turn = scene.turn();
            front = scene.profile().frame(level.getGameTime() - scene.startTick()).front();
            State state = STATES.get(scene);
            java.util.BitSet done = state == null ? null
                    : state.swept.get(queueKey(key((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4)));
            burnt = done == null ? 0 : done.get(0, ASHED).cardinality();
            bedded = done == null ? 0 : done.get(ASHED, ALL).cardinality();
            waiting = state == null ? 0 : state.queued.size();
            if (CalderaAftermath.has(level, scene, (int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4, CalderaAftermath.CURRENT)) {
                burnt = bedded = 256;
            }
        } else {
            double[] last = CalderaAftermath.last(level, (int) Math.floor(x), (int) Math.floor(z));
            if (last == null) return net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.here.none");
            ox = last[0];
            oz = last[1];
            turn = last[2];
            front = CalderaTimeline.at(CalderaTimeline.DURATION).front() * last[5];
            reach = last[5];
            follows = last[6] != 0;
            boolean swept = ((int) last[4] & CalderaAftermath.CURRENT) != 0;
            burnt = bedded = swept ? 256 : 0;
            waiting = CalderaAftermath.waiting();
        }
        // Over the ground where the eruption's current followed it (its field worked out: the ellipse until then).
        CurrentShape shape = CurrentShape.of(level, ox, oz, turn, reach, follows);
        if (shape == null) shape = CurrentShape.ellipse(ox, oz, turn, reach);
        double now = shape.at(x, z, front), full = shape.bed(x, z, shape.cut(level, x, z));
        String band = full <= BEHIND ? "razed" : full <= BURN ? "burnt" : "out";
        return net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.here",
                String.format(java.util.Locale.ROOT, "%.2f", Math.min(now, 99)), String.format(java.util.Locale.ROOT, "%.2f", full),
                net.minecraft.network.chat.Component.translatable("command.fts_geology.yellowstone.here." + band),
                burnt, bedded, waiting);
    }

    /** What the current did over a scene, for the log as it ends: built blocks taken, chunks swept whole and partly. */
    static String summary(CalderaPreviewPacket scene) {
        State state = STATES.get(scene);
        int whole = 0, partly = 0;
        if (state != null) {
            for (java.util.BitSet b : state.swept.values()) {
                if (b.cardinality() == ALL) whole++;
                else partly++;
            }
        }
        return String.format(java.util.Locale.ROOT, "%d built blocks razed, %d chunks swept whole, %d partly",
                RAZED.sumThenReset(), whole, partly);
    }

    /** A far village's chunk, now loaded, handed to the current to sweep as it comes (CalderaVillages). */
    static void adopt(CalderaPreviewPacket scene, long chunk) {
        long key = queueKey(chunk);
        State state = STATES.computeIfAbsent(scene, s -> new State());
        java.util.BitSet done = state.swept.get(key);
        if (done != null && done.cardinality() == ALL || state.finished.contains(key)) return;
        state.adopted.add(key);
        state.queued.add(key);
    }

    /** Whether the current still has a chunk to sweep. */
    static boolean pending(CalderaPreviewPacket scene, long chunk) {
        State state = STATES.get(scene);
        return state != null && state.queued.contains(queueKey(chunk));
    }

    /** How many of a chunk's columns are bedded in ash (0 to 256), for a far village's release. */
    static int bedded(CalderaPreviewPacket scene, long chunk) {
        State state = STATES.get(scene);
        java.util.BitSet done = state == null ? null : state.swept.get(queueKey(chunk));
        return done == null ? 0 : done.get(ASHED, ALL).cardinality();
    }

    private static void drop(State state, long key) {
        state.adopted.remove(key);
        state.queued.remove(key);
        state.seen.remove(key);
        state.waits.remove(key);
    }

    /**
     * The queued chunk to sweep next: of those not looked at in the last {@link #REVISIT} ticks, the one nearest any
     * player (the first found, with none on); {@code Long.MIN_VALUE} if every one was looked at lately.
     */
    private static long next(State state, ServerLevel level, long now) {
        java.util.List<ServerPlayer> players = level.players();
        long best = Long.MIN_VALUE;
        double bestD = Double.MAX_VALUE;
        for (it.unimi.dsi.fastutil.longs.LongIterator it = state.queued.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            if (now - state.seen.getOrDefault(key, Long.MIN_VALUE / 2) < REVISIT) continue;
            int cx = (int) (key >> 32), cz = (int) key;
            // A far village's chunk is held loaded only for this: it goes first.
            double d = players.isEmpty() || state.adopted.contains(key) ? 0 : Double.MAX_VALUE;
            for (ServerPlayer p : players) {
                if (d == 0) break;
                double dx = cx * 16 + 8 - p.getX(), dz = cz * 16 + 8 - p.getZ();
                d = Math.min(d, dx * dx + dz * dz);
            }
            // At the edge of what is loaded: not yet (a chunk no longer loaded is let go when its turn comes). Asked
            // last, of those nearer than the best yet only.
            if (d < bestD && !(level.hasChunk(cx, cz) && !CalderaAftermath.ringLoaded(level, cx, cz))) {
                best = key;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * A loaded chunk the current has gone past while it was not loaded (a player came to it later, after the wall, or
     * after the current had settled): what the wall would have done to it, now, before anything else is done to it.
     * The collapse calls it before letting a chunk down, so the floor does not sink under unburnt meadow. Uses the
     * live record of swept columns, so nothing is done twice.
     */
    static void catchUp(ServerLevel level, CalderaPreviewPacket scene, int cx, int cz, double ox, double oz, double front) {
        if (front <= 0 || CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.CURRENT)) return;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        long key = (long) cx << 32 | (cz & 0xFFFFFFFFL);
        java.util.BitSet done = state.swept.computeIfAbsent(key, k -> new java.util.BitSet(ALL));
        CurrentShape shape = CurrentShape.of(level, scene);
        if (shape == null) return;
        if (sweep(level, cx, cz, shape, front, done, level.getRandom(),
                !level.shouldTickBlocksAt(key(cx, cz)))) {
            state.settle.putIfAbsent(key, level.getGameTime() + SETTLE);
        }
        if (done.cardinality() == ALL) CalderaAftermath.mark(level, scene, cx, cz, CalderaAftermath.CURRENT);
    }

    private static long key(int cx, int cz) {
        return net.minecraft.world.level.ChunkPos.asLong(cx, cz);
    }

    /**
     * The current's own key for a chunk given as the game's ({@link net.minecraft.world.level.ChunkPos#asLong}): its
     * queue and swept columns are kept by x in the high half, the game's by z.
     */
    static long queueKey(long chunk) {
        int cx = net.minecraft.world.level.ChunkPos.getX(chunk), cz = net.minecraft.world.level.ChunkPos.getZ(chunk);
        return (long) cx << 32 | (cz & 0xFFFFFFFFL);
    }

    /**
     * The creatures of a chunk the current went over while it was not loaded: they were there when it came, and nothing
     * caught in it lives. Those on the ground under it die of it now, as they would have then, and leave their casts
     * (AshCasts); what is down a cave under it, and players, who were not there, are left. Returns how many died.
     */
    static int slay(ServerLevel level, int cx, int cz, CurrentShape shape, double front) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(cx * 16, level.getMinBuildHeight(), cz * 16,
                cx * 16 + 16, level.getMaxBuildHeight(), cz * 16 + 16);
        java.util.List<LivingEntity> caught = new java.util.ArrayList<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!e.isAlive() || e instanceof net.minecraft.world.entity.player.Player
                    || e instanceof net.minecraft.world.entity.decoration.ArmorStand) continue;
            if (shape.touch(level, e.getX(), e.getZ(), front) > BURN) continue;
            int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, e.getBlockX(), e.getBlockZ());
            if (e.getY() > g + CURRENT_HEIGHT) continue;
            if (e.getY() < g - 4 && com.jeladastudios.ftsgeology.volcano.AshCasts.underGround(level, e, g)) continue;
            caught.add(e);
        }
        if (caught.isEmpty()) return 0;
        net.minecraft.world.damagesource.DamageSource current = new net.minecraft.world.damagesource.DamageSource(
                level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                        .getHolderOrThrow(com.jeladastudios.ftsgeology.volcano.PyroclasticFlow.DAMAGE));
        int died = 0;
        for (LivingEntity e : caught) {
            com.jeladastudios.ftsgeology.volcano.AshCasts.caught(e);
            e.invulnerableTime = 0;
            e.hurt(current, Math.max(1000f, e.getMaxHealth() * 4));
            if (!e.isAlive()) {
                died++;
                // In a chunk held loaded but not ticking its creatures (a far village's) a body never finishes dying.
                if (!level.isPositionEntityTicking(e.blockPosition())
                        || !level.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.asLong(e.blockPosition()))) {
                    e.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                }
            }
        }
        return died;
    }

    /** A whole chunk as the current left it at its fullest reach: for land loaded after the eruption (CalderaAftermath). */
    static void sweepAll(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn, RandomSource rng) {
        sweepRest(level, cx, cz, ox, oz, front, turn, null, rng);
    }

    /** The same, past the columns already swept while the eruption ran ({@code swept}, or none). */
    static void sweepRest(ServerLevel level, int cx, int cz, double ox, double oz, double front, double turn,
                          java.util.BitSet swept, RandomSource rng) {
        sweepRest(level, cx, cz, ox, oz, front, 1, turn, swept, rng);
    }

    /**
     * The same for an eruption whose current's full reach is {@code full} (its space: a Plinian one's a third of the
     * caldera's), so its rim, its bed's thinning and its felling band lie where the live sweep put them.
     */
    static void sweepRest(ServerLevel level, int cx, int cz, double ox, double oz, double front, double full, double turn,
                          java.util.BitSet swept, RandomSource rng) {
        sweepRest(level, cx, cz, CurrentShape.ellipse(ox, oz, turn, full), front, swept, rng);
    }

    /** The same over the ground its current ran over ({@code shape}, the ellipse or its run over the land). */
    static void sweepRest(ServerLevel level, int cx, int cz, CurrentShape shape, double front, java.util.BitSet swept,
                          RandomSource rng) {
        // Long after: the edge's fires long out, it is settled now.
        sweep(level, cx, cz, shape, front, swept != null ? swept : new java.util.BitSet(ALL), rng, true);
        slay(level, cx, cz, shape, front);
    }

    /** As the eruption ends: the chunks the current had swept only some columns of, with those columns. */
    static it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet> partly(CalderaPreviewPacket scene) {
        State state = STATES.get(scene);
        var out = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<java.util.BitSet>();
        if (state == null) return out;
        for (var e : state.swept.long2ObjectEntrySet()) {
            if (e.getValue().cardinality() < ALL) out.put(e.getLongKey(), e.getValue());
        }
        return out;
    }

    /**
     * The columns of a chunk the current has reached. Where its wall touches ({@link #BURN}) everything that burns
     * catches fire, down the whole column to the ground: leaves and the crowns of trees, plants, and the timber, roofs
     * and furnishings of what was built there (by calderaCurrentRazes). Once the wall has gone by ({@link #BEHIND}) the
     * fires are out under it: what burnt is gone, what was built and would not burn is down to rubble, the trees mostly
     * gone, and the ground is bedded in hot ash.
     */
    /** @param shape the ground the current covers, its full reach the eruption's space (1 for a caldera's) */
    private static boolean sweep(ServerLevel level, int cx, int cz, CurrentShape shape, double front,
                                 java.util.BitSet done, RandomSource rng, boolean settleNow) {
        boolean later = false;
        double ox = shape.ox, oz = shape.oz, full = shape.full;
        Razes razes = razes();
        LongSet placed = PlayerBuilt.inChunk(level, cx, cz);
        java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces = razes == Razes.NONE
                ? java.util.List.of()
                : com.jeladastudios.ftsgeology.quake.ShakingDamage.structureBoxes(level, level.getChunk(cx, cz),
                        level.getMinBuildHeight());
        // Fire only where the land round it is loaded and ticking: a fire placed is looked round by the game and by other
        // mods (one in a large pack reads blocks some way off as each is lit), and a block read in land not loaded makes
        // the server load it there and then, a tick held up for seconds on a heavy pack. Elsewhere it burns without flames.
        boolean fires = GeyserConfig.ERUPTIONS_START_FIRES.get() && fireSafe(level, cx, cz);
        boolean fells = GeyserConfig.ERUPTIONS_FELL_TREES.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        // Where someone is near enough to see it, what was built goes down as the wall strikes it (its pieces thrown on
        // ahead of it, CalderaDebris), not out of sight some way inside the cloud.
        double razeAt = seen(level, cx, cz) ? STRIKE : BEHIND;
        // Over the ground: the ground round each column, as the land loaded round the chunk has it.
        double[] around = shape.around(level, cx, cz);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int bit = dx * 16 + dz;
                if (done.get(bit) && done.get(ASHED + bit)) continue;
                int x = cx * 16 + dx, z = cz * 16 + dz;
                // Over the ground, a valley floor sunk under the land round it is reached further, a ridge's back less, by
                // the shape of the land and not the column's own block (CurrentShape.cut); its bed the deeper the lower
                // the column itself lies.
                double ground = shape.field == null ? Double.NaN
                        : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                double round = around == null ? Double.NaN : around[bit];
                // While the current runs, by the clients' own measure of where its cloud has come (CurrentShape.touch);
                // at its full reach all it covers by the column's own ground, as the land loaded later is given it.
                double cut = shape.cut(level, x + 0.5, z + 0.5);
                double e = front <= 0 ? Double.MAX_VALUE : shape.arrive(x + 0.5, z + 0.5, cut) * full / front;
                if (shape.field != null && front > 0) {
                    double touch = shape.touch(level, x + 0.5, z + 0.5, front);
                    e = front < full ? touch : Math.min(e, touch);
                }
                if (e > BURN) continue;
                // The edge of its full reach: there it only ever burns, and what was built settles later. Inside it,
                // bedded once the wall has gone by. Both by the rim as it really ran, not the ellipse's own line.
                double eFull = shape.bed(x + 0.5, z + 0.5, cut), rim = shape.rim(x, z, eFull);
                if (rim > BURN) continue;
                boolean edge = rim > BEHIND;
                if (!done.get(bit)) {
                    done.set(bit);
                    boolean built = burn(level, x, z, placed, pieces, razes, fires && !(edge && settleNow),
                            shape.hill(x + 0.5, z + 0.5), rng, m);
                    // At the edge it only burns; what was built there settles once the fires are out (or now).
                    if (edge && !built) {
                        done.set(ASHED + bit);
                        if (dusted(x, z, rim)) dust(level, x, z, m);
                    } else if (edge && !settleNow) later = true;
                }
                if (edge && settleNow && !done.get(ASHED + bit)) {
                    done.set(ASHED + bit);
                    bury(level, x, z, ox, oz, placed, pieces, razes, rng, m, true, false, 1.0, 0.0);
                }
                if (!edge && e <= razeAt && !done.get(ASHED + bit)) {
                    done.set(ASHED + bit);
                    // Out toward its edge the current lays the forest flat rather than taking it (FELL_FROM).
                    boolean felling = fells && eFull > FELL_FROM;
                    bury(level, x, z, ox, oz, placed, pieces, razes, rng, m, false, felling, thin(rim),
                            shape.hollow(ground, round));
                }
            }
        }
        return later;
    }

    /** Where the wall knocks down what was built in sight of someone (CalderaDebris.SEEN): just inside its face. */
    static final double STRIKE = 0.98;

    private static boolean seen(ServerLevel level, int cx, int cz) {
        double x = cx * 16 + 8, z = cz * 16 + 8;
        for (var p : level.players()) {
            if (Math.hypot(p.getX() - x, p.getZ() - z) <= CalderaDebris.SEEN) return true;
        }
        return false;
    }

    /** Whether a chunk ticks and the eight round it are loaded: fire may be set in it. */
    static boolean fireSafe(ServerLevel level, int cx, int cz) {
        if (!level.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx + dx, cz + dz)) return false;
            }
        }
        return true;
    }

    /** What the current takes of what was built (calderaCurrentRazes). */
    public enum Razes {
        /** Nothing built: it burns and buries the land round it only. */
        NONE,
        /** What the world built (villages and other structures, worked stone and timber), not what players placed. */
        STRUCTURES,
        /** Everything built, players' too. */
        ALL
    }

    static Razes razes() {
        return GeyserConfig.CALDERA_CURRENT_RAZES.get();
    }

    /** The deepest under a column's top the current reads for what it burns and razes, blocks. */
    private static final int COLUMN_DEPTH = 48;

    private static final LongSet EMPTY = new LongOpenHashSet();

    /**
     * Whether the current takes this block as something built: a structure's or worked stone and timber with
     * STRUCTURES and ALL, a player's only with ALL; inside a box an addon asked the quakes to leave alone
     * (QuakeShelters) too, which binds the quakes only. Never machinery.
     */
    static boolean takes(ServerLevel level, BlockState s, BlockPos p, LongSet placed,
                                 java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes) {
        if (razes == Razes.NONE) return false;
        boolean own = placed.contains(p.asLong());
        if (own && razes != Razes.ALL) return false;
        // Fire the wall set, and plants and the like (what a block can be put in place of): the land's, not a building,
        // unless a player placed it.
        if (s.is(Blocks.FIRE) || (!own && (plant(s) || landStep(level, s, p)))) return false;
        return com.jeladastudios.ftsgeology.quake.Collapse.built(level, s, p, own ? placed : EMPTY, pieces, false);
    }

    /**
     * Whether a half block is one of the slope's own steps (SurfaceSlabs) by the ground it lies on. By its block alone a
     * slab is worked stone or timber: the current razed every step of a burnt flank as a building, and the slope came
     * out from under the ash in whole blocks. One a player laid is asked for before this.
     */
    static boolean landStep(ServerLevel level, BlockState s, BlockPos p) {
        return s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                && com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.isStep(s, level.getBlockState(p.below()));
    }

    /**
     * What grows on the ground and goes with the current: grass and all the game lets a block be put in place of, and the
     * plants it does not (flowers, the tall ones' halves, saplings, mushrooms, berry bushes, crops), other mods' among
     * them (TerrainProbe.isVegetation). Asked for the first alone, a flower was taken for the ground: it stood in the
     * ash, and the turf under it was neither scorched nor buried.
     */
    static boolean plant(BlockState s) {
        return s.canBeReplaced() || TerrainProbe.isVegetation(s);
    }

    /**
     * Ash that fell before the current came, swept off the half step under it: the step itself, laid bare, or the block as
     * it is where none lies under it. Cleared like a plant, it took the step with it.
     */
    private static BlockState bared(ServerLevel level, BlockState s, BlockPos p) {
        if (!s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get())) return s;
        BlockState step = com.jeladastudios.ftsgeology.block.VolcanicAshBlock.less(s, 8, level.getBlockState(p.below()));
        if (step.isAir()) return s;
        level.setBlock(p, step, Block.UPDATE_CLIENTS);
        return step;
    }

    /** Ground that is green, or was a wood's floor: scorched to coarse earth. Moss with it, or its patches stay green. */
    private static boolean turf(BlockState s) {
        return s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.MOSS_BLOCK);
    }

    /** A player's block the current does not take: it shelters what is under it, as before. */
    private static boolean shields(BlockPos p, LongSet placed, Razes razes) {
        return razes != Razes.ALL && placed.contains(p.asLong());
    }

    static boolean burn(ServerLevel level, int x, int z, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             boolean fires, RandomSource rng, BlockPos.MutableBlockPos m) {
        return burn(level, x, z, placed, pieces, razes, fires, false, rng, m);
    }

    /**
     * The wall's touch on a column, top to ground: what grows on it set alight (or gone, with eruptionsStartFires off),
     * and what was built of anything that burns set alight where it lies open to the air. On a {@code hill} only the surge came over, the trees are
     * stripped and left standing dead, some charred, with a flame here and there.
     */
    static boolean burn(ServerLevel level, int x, int z, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             boolean fires, boolean hill, RandomSource rng, BlockPos.MutableBlockPos m) {
        BlockState fire = Blocks.FIRE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        boolean built = false;
        for (int y = top; y > top - COLUMN_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (shields(m, placed, razes)) return built;
            if (takes(level, s, m, placed, pieces, razes)) {
                built = true;
                if (fires && s.isFlammable(level, m, net.minecraft.core.Direction.UP) && rng.nextFloat() < 0.5f
                        && level.getBlockState(m.above()).isAir()) {
                    level.setBlock(m.above(), fire, Block.UPDATE_ALL);
                }
                continue;
            }
            if (s.is(BlockTags.LEAVES)) {
                level.setBlock(m, fires && rng.nextFloat() < (hill ? HILL_FIRE : 0.55f) ? fire : air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (TerrainProbe.isTreePart(s)) {
                // The trunk stands and burns: flames on it where the crown was. One already down is out of the fire.
                if (com.jeladastudios.ftsgeology.volcano.FelledTrees.lain(s)) continue;
                if (hill && blackened(x, z) && com.jeladastudios.ftsgeology.volcano.FelledTrees.standing(s)) {
                    level.setBlock(m, Blocks.DARK_OAK_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                if (fires && rng.nextFloat() < (hill ? HILL_FIRE : 0.3f) && level.getBlockState(m.above()).isAir()) {
                    level.setBlock(m.above(), fire, Block.UPDATE_CLIENTS);
                }
                continue;
            }
            if (!s.getFluidState().isEmpty()) return built;
            s = bared(level, s, m);
            if (plant(s)) {
                level.setBlock(m, fires && rng.nextFloat() < 0.3f && s.isFlammable(level, m, net.minecraft.core.Direction.UP)
                        ? fire : air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (turf(s)) {
                level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            } else {
                BlockState slab = com.jeladastudios.ftsgeology.volcano.LavaDress.scorchedSlab(s);
                if (slab != null) level.setBlock(m, slab, Block.UPDATE_CLIENTS);
            }
            return built;
        }
        return built;
    }

    /**
     * How much of a wood on high ground only the surge came over is set alight: little, for the thin hot cloud strips and
     * kills the trees in a moment and is gone. Set alight as the land round it is, the whole wood would burn down in the
     * minutes after, and nothing be left standing.
     */
    private static final float HILL_FIRE = 0.02f;

    /** Whether the trunk at a place there is charred black: about one in four. Dark oak's bark is the nearest to char. */
    static boolean blackened(int x, int z) {
        return speck(x, z, 0x93L) < 0.25;
    }

    /**
     * The ground once the wall has gone by, top to ground: the fires on it out and what burnt gone; what was built and
     * would not burn knocked down by the current's weight (a density current of ash and gas running at hundreds of
     * kilometres an hour levels a town), a little rubble left at its foot; what is left of the trees down but for a
     * stump here and there; and a bed of ash, thicker nearer the vent.
     */
    private static void bury(ServerLevel level, int x, int z, double ox, double oz, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             RandomSource rng, BlockPos.MutableBlockPos m, boolean edge) {
        bury(level, x, z, ox, oz, placed, pieces, razes, rng, m, edge, false, 1.0, 0.0);
    }

    /**
     * A dusting of ash on a scorched column past the bed's end, where its ground lies open: not on a tree left
     * standing, on water or over a flame.
     */
    private static void dust(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockState s = level.getBlockState(m.set(x, g, z));
        if (!s.getFluidState().isEmpty() || TerrainProbe.isTreePart(s)
                || !com.jeladastudios.ftsgeology.quake.ShakingDamage.ground(s)) return;
        if (!level.getBlockState(m.set(x, g + 1, z)).isAir()) return;
        VolcanoEruption.layAsh(level, x, g, z, 1);
    }

    /** As above; {@code felling} where the current lays the trees flat rather than taking them. */
    private static void bury(ServerLevel level, int x, int z, double ox, double oz, LongSet placed,
                             java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                             RandomSource rng, BlockPos.MutableBlockPos m, boolean edge, boolean felling, double thin,
                             double hollow) {
        BlockState air = Blocks.AIR.defaultBlockState();
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int ground = Integer.MIN_VALUE, rubble = 0, timber = 0;
        // One roll a trunk, at its top: whether the current lays it down.
        int trunk = 0;
        // The foot of a stone wall stands: the ruin's top, under which what was built is left (ruins()).
        int keep = ruinTop(level, x, z, top, placed, pieces, razes, m);
        for (int y = top; y > top - COLUMN_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) continue;
            if (shields(m, placed, razes)) return;
            if (s.is(Blocks.FIRE)) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (y <= keep && takes(level, s, m, placed, pieces, razes)) continue;
            if (takes(level, s, m, placed, pieces, razes)) {
                // Only what stood as a block of wall or floor leaves rubble: not a torch, a pane or a carpet.
                if (s.isCollisionShapeFullBlock(level, m)) {
                    if (s.isFlammable(level, m, net.minecraft.core.Direction.UP)) timber++;
                    else rubble++;
                }
                // A container breaks with what is in it (a chest's spill, a shulker box drops whole, as a quake's do);
                // the rest is gone, burnt or broken.
                if (s.hasBlockEntity()) level.destroyBlock(m, true);
                else {
                    level.setBlock(m, air, Block.UPDATE_CLIENTS);
                    // Pushed over rather than burnt: now and then a block of it goes on with the current.
                    if (!edge && s.isCollisionShapeFullBlock(level, m)) CalderaDebris.toss(level, m.immutable(), s, ox, oz, rng);
                }
                // No longer a player's block: the collapse must let the column down, the quakes not take its rubble
                // and ash for a building.
                if (placed.contains(m.asLong())) PlayerBuilt.unmark(level, m);
                RAZED.increment();
                continue;
            }
            if (s.is(BlockTags.LEAVES) || s.is(Blocks.FIRE)) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            // A trunk the current laid down from a column further in lies where it fell, out here where it lays them.
            if ((felling || edge) && com.jeladastudios.ftsgeology.volcano.FelledTrees.lain(s)) return;
            if (felling && com.jeladastudios.ftsgeology.volcano.FelledTrees.standing(s)) {
                if (trunk == 0) trunk = rng.nextFloat() < FELLED ? 1 : -1;
                if (trunk > 0 && com.jeladastudios.ftsgeology.volcano.FelledTrees.fell(level, m.immutable(), ox, oz, rng) > 0) return;
            }
            // At the edge the trees stand, burnt, the ground under them read on down; a log that stands on what was
            // razed (a house's post or beam) goes with it.
            if (edge && TerrainProbe.isTreePart(s)) {
                BlockPos.MutableBlockPos u = new BlockPos.MutableBlockPos(x, y - 1, z);
                BlockState under = level.getBlockState(u);
                while (TerrainProbe.isTreePart(under) && u.getY() > level.getMinBuildHeight()) under = level.getBlockState(u.move(0, -1, 0));
                boolean stands = under.getFluidState().isEmpty() && com.jeladastudios.ftsgeology.quake.ShakingDamage.ground(under)
                        || keep != Integer.MIN_VALUE && u.getY() <= keep;
                if (!stands) level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (TerrainProbe.isTreePart(s)) {
                BlockState below = level.getBlockState(m.below());
                // A stump stands on the ground itself: a log on planks or a wall's stone is a building's post.
                boolean base = !TerrainProbe.isTreePart(below) && below.getFluidState().isEmpty()
                        && com.jeladastudios.ftsgeology.quake.ShakingDamage.ground(below);
                if (base && rng.nextFloat() < 0.12f) {
                    ground = y;
                    break;
                }
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            if (!s.getFluidState().isEmpty()) return;
            s = bared(level, s, m);
            if (plant(s)) {
                level.setBlock(m, air, Block.UPDATE_CLIENTS);
                continue;
            }
            // Not the ground if it hangs. The first block the rules above do not take was the ground, whatever it was:
            // a device of another mod's on a tower's top floor, a full block nothing names as built, ended the column
            // there, and the floor and posts under it were left standing in the air with the ash laid on top.
            // (At the edge a column is only settled where the wall found something built in it: its fire may have
            // burnt all of that away since, the floor from under a table with it.)
            if (razes != Razes.NONE && hung(level, x, y, z, s, placed, pieces, razes, edge || rubble + timber > 0)) {
                if (s.hasBlockEntity()) level.destroyBlock(m, true);
                else level.setBlock(m, air, Block.UPDATE_CLIENTS);
                RAZED.increment();
                continue;
            }
            if (turf(s)) {
                level.setBlock(m, Blocks.COARSE_DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            } else {
                BlockState slab = com.jeladastudios.ftsgeology.volcano.LavaDress.scorchedSlab(s);
                if (slab != null) level.setBlock(m, slab, Block.UPDATE_CLIENTS);
            }
            ground = y;
            break;
        }
        if (ground == Integer.MIN_VALUE) return;
        // A ruin's wall foot stands on the ground: the ash lies round it, not on it.
        if (keep != Integer.MIN_VALUE && keep >= ground) return;
        // At the edge only a dusting: the current there was its thin rim.
        if (edge) {
            VolcanoEruption.layAsh(level, x, ground, z, 1);
            return;
        }
        // What would not burn lies where it came down: a block of rubble for every few of a wall's, two at most.
        if (rubble > 0) {
            int heap = Math.min(2, (rubble + 2) / 4 + (rng.nextInt(3) == 0 ? 1 : 0));
            BlockPos.MutableBlockPos r = new BlockPos.MutableBlockPos();
            for (int k = 1; k <= heap; k++) {
                if (!level.getBlockState(r.set(x, ground + 1, z)).isAir()) break;
                level.setBlock(r, rng.nextInt(3) == 0 ? Blocks.GRAVEL.defaultBlockState()
                        : Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                ground++;
            }
        }
        double d = Math.hypot(x - ox, z - oz);
        // Thinning to a single layer where the bed ends ({@link #thin}); what burnt there lies on it all the same.
        int layers = 1 + (int) Math.round(thin * (4 * Math.exp(-d / 1_500) + (rng.nextInt(3) == 0 ? 1 : 0))) + charred(timber);
        // Where it ran over the ground, it ponds in the hollows: a valley floor's bed the deeper (CurrentRunout.hollow).
        layers += (int) Math.round(thin * hollow * CurrentRunout.HOLLOW_LAYERS);
        VolcanoEruption.layAsh(level, x, ground, z, layers);
    }

    /** How far under a made block the look for what holds it up goes. */
    private static final int HUNG_DEPTH = 4;

    /**
     * Whether a block the current does not take as built hangs all the same, and so is no ground to lay its ash on: a
     * made thing (nothing of the land's: EruptionHandler.isNaturalTerrain) with something built under it, or with air
     * under it and something built over it, looked for down to {@link #HUNG_DEPTH} blocks and no further than the first
     * solid block that is not built (which holds it up). Never the land's own rock and earth, whatever lies under it (a
     * cave's roof, the roof of a room dug under a house), and never the mod's own working parts. Read only.
     *
     * @param builtOver whether the column held anything built over this block
     */
    static boolean hung(ServerLevel level, int x, int y, int z, BlockState s, LongSet placed,
                        java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                        boolean builtOver) {
        if (com.jeladastudios.ftsgeology.quake.QuakePlanner.machinery(s) || s.is(Blocks.BEDROCK)) return false;
        if (com.jeladastudios.ftsgeology.eruption.EruptionHandler.isNaturalTerrain(s)) return false;
        BlockPos.MutableBlockPos u = new BlockPos.MutableBlockPos();
        for (int k = 1; k <= HUNG_DEPTH && y - k > level.getMinBuildHeight(); k++) {
            BlockState b = level.getBlockState(u.set(x, y - k, z));
            if (takes(level, b, u, placed, pieces, razes)) return true;
            // Over air with nothing built over or under it: a ledge of some rock of another mod's that this one has no
            // name for is left; the game's own blocks are all known, and one of them that is not the land's is made.
            if (b.isAir()) return builtOver || "minecraft".equals(
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getNamespace());
            // Held up: water under it, or solid ground that is no building.
            if (!b.getFluidState().isEmpty() || b.isCollisionShapeFullBlock(level, u)) return false;
        }
        return false;
    }

    /**
     * Layers of charred timber and ash a razed column keeps over its ash bed: one for every four full blocks of wood
     * that burnt there, three at most. A timber house or a lookout tower leaves a low black heap, not bare ground.
     */
    static int charred(int timber) {
        return Math.min(3, Math.max(0, timber) / 4);
    }

    /**
     * The top of what stands of a wall's foot in a column (calderaRuins), or {@code Integer.MIN_VALUE} if nothing does:
     * the stone, brick and cobble of a wall going up unbroken from the natural ground, kept to a height of nought to
     * three blocks set by the place (so a wall stands broken, here a stub, there a gap), as Pompeii's walls stand with
     * their roofs and upper floors gone. Timber and anything that burns is never kept. Read only.
     */
    private static int ruinTop(ServerLevel level, int x, int z, int top, LongSet placed,
                               java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces, Razes razes,
                               BlockPos.MutableBlockPos m) {
        if (!GeyserConfig.CALDERA_RUINS.get() || razes == Razes.NONE) return Integer.MIN_VALUE;
        // Down to the ground under what was built (what neither burns nor was built, nor grows).
        int ground = Integer.MIN_VALUE;
        for (int y = top; y > top - COLUMN_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || s.is(Blocks.FIRE) || s.is(BlockTags.LEAVES) || plant(s) || TerrainProbe.isTreePart(s)) continue;
            if (!s.getFluidState().isEmpty()) return Integer.MIN_VALUE;
            if (takes(level, s, m, placed, pieces, razes)) continue;
            ground = y;
            break;
        }
        if (ground == Integer.MIN_VALUE) return Integer.MIN_VALUE;
        int height = ruinHeight(x, z), keep = ground;
        for (int y = ground + 1; y <= ground + height; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!s.isCollisionShapeFullBlock(level, m) || s.isFlammable(level, m, net.minecraft.core.Direction.UP)
                    || !takes(level, s, m, placed, pieces, razes)) break;
            keep = y;
        }
        return keep > ground ? keep : Integer.MIN_VALUE;
    }

    /** How high a wall stands at a place, 0 to 3 blocks: a quarter of it gone to the ground, a few at full height. */
    static int ruinHeight(int x, int z) {
        double u = com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.hash(0x5A1BL, x, z, 0x3A1L));
        return u < 0.25 ? 0 : u < 0.55 ? 1 : u < 0.85 ? 2 : 3;
    }

    /** Blocks of what was built the current has taken, for the log. */
    static final java.util.concurrent.atomic.LongAdder RAZED = new java.util.concurrent.atomic.LongAdder();
}
