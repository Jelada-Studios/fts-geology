// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.island.IslandClock.Stage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * One island on its way out of the sea, on the server (round 409): what is kept of it, and the hand that lays it.
 *
 * <h2>How it grows</h2>
 * {@link IslandClock} says how high the crest stands by now, {@link IslandShape} how high each column then stands. A few
 * chunks a tick are asked how many blocks they lack; what the eruption has thrown out since is laid where a jet's fall
 * comes down ({@link IslandJets}), three to six seconds after it was thrown, on the side it leaned to. Nothing is laid
 * between jets while the writing keeps up, so the eye ties the ground's growth to the blasts. A chunk is written only
 * once it lacks a handful of blocks, all of them at once, so a client draws it anew a few times a minute and not every
 * tick.
 *
 * <h2>What is kept</h2>
 * The seed, the place, the sea's floor as it was before the first block (it lies buried afterwards), the stage and the
 * blocks due. The world holds the rest: after a restart each column is asked how high it stands and raised from there.
 */
final class SeaIsland {

    /** Chunks asked for what they lack so often, ticks. */
    private static final int SWEEP = 60;
    /** The least blocks a chunk must lack to be written, and the least ticks between two writings of one. */
    private static final int HANDFUL = 20, REST = 30;
    /** How long after a blast its fall comes down, ticks, from and to; how much more a chunk in its way counts. */
    private static final int FALL_FROM = 50, FALL_TO = 125;
    /** The writing lies behind past so many seconds' worth of blocks, or this many. */
    private static final int BEHIND_SECONDS = 40, BEHIND_LEAST = 5000, BEHIND_MOST = 22000;
    /** The most blocks one tick lays while a command has it run ahead to a stage, the time it may take, and how much at a go. */
    private static final int AHEAD_WRITES = 6000, AHEAD_LIFT = 5;
    private static final long AHEAD_NANOS = 10_000_000L;
    /** A round of all its chunks that added fewer blocks than this found nothing left to lay; and the most rounds it takes. */
    private static final int DONE_UNDER = 8, ROUNDS_MOST = 80;
    /** Blocks a tick a run ahead is reckoned to lay until it has laid for a while itself. */
    private static final double AHEAD_GUESS = 4000;

    final int id;
    final IslandShape.Plan plan;
    final IslandClock.State state = new IslandClock.State();
    double speed = 1;
    /** Held as it stands by the command. */
    boolean stopped;
    /** The stage a command asked it to run ahead to, or null. */
    Stage ahead;
    /** Blocks laid. */
    long laid;
    IslandBudget.Bed bed;
    /** The lava: pulses begun, the game time the next may begin, the times no ground was found for one, columns of new land. */
    int pours, refused, shelf;
    long pourAt;
    /** Whether the crater's pool was found filled since the world was opened. */
    boolean plugged;
    final IslandCrater crater = new IslandCrater(this);
    IslandClock.Fate fate = IslandClock.Fate.ISLE;
    final IslandAge age = new IslandAge(this);
    final IslandDelta delta = new IslandDelta(this);
    /** Its later eruptions (round 423). */
    final IslandAgain again = new IslandAgain(this);
    /** The game time of the last blast from the lava's vent, or of the one about to come; 0 for none. */
    long blast;
    /** How high the lava stands over the sea at its vent, blocks, for whoever draws those blasts. */
    float ventTop = 6;
    /** Days since it fell quiet: what the world's clock counted, and what a command added. */
    double days;

    IslandRocks rocks() {
        return rocks;
    }

    // What is worked out anew after a load.
    volatile IslandBudget budget;
    boolean working;
    private IslandField field;
    private IslandRocks rocks;
    private int[] need;
    private long[] wrote;
    private int next, lacking;
    private double credit;
    /** A crater blown out by a great burst, and the blocks it took that are still to be made up (round 423). */
    private final IslandBlowout blowout = new IslandBlowout();
    private double owed;
    double rim = -99;
    private long rimAt = -1000;
    private final double[] want = new double[256];
    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
    /** Milliseconds: this tick's, the mean of the last ones, the worst since asked; and columns that stood still. */
    double meanMs, worstMs;
    int held;
    long paused;
    /** Whether it began by itself, and ticks in a row with nobody near enough for it to grow (round 424). */
    boolean own;
    long unseen;
    /** Set by a run ahead once a whole round of its chunks lacked nothing. */
    boolean settled;
    /** The run ahead: the blocks it was found to need, those laid of them, its ticks; and that the crater is to be filled fast after it. */
    double aheadAll, aheadDone;
    private int aheadTicks;
    boolean hurried;
    /** This round of a run ahead: chunks still to look at, blocks gained, whether one was not in memory; and the rounds so far. */
    private int roundLeft, roundGain, rounds;
    private boolean roundGap;
    /** Chunks that were not in memory when they were last asked, and how many. */
    private boolean[] away;
    private int aways;

    SeaIsland(int id, IslandShape.Plan plan) {
        this.id = id;
        this.plan = plan;
    }

    /** Whether it is being born or erupts again. */
    boolean erupts() {
        return state.stage.ordinal() < Stage.QUIET.ordinal() || again.active();
    }

    /** Whether it began by itself and nothing of it is laid yet: it may go again, and nobody would know. */
    boolean waits() {
        return own && state.stage == Stage.TREMOR && laid == 0 && ahead == null;
    }

    CompoundTag save() {
        CompoundTag c = new CompoundTag();
        c.putInt("v", 1);
        c.putInt("id", id);
        c.putLong("seed", plan.seed());
        c.putInt("x", plan.x());
        c.putInt("z", plan.z());
        c.putInt("depth", plan.depth());
        c.putDouble("r", plan.r());
        c.putString("stage", state.stage.name());
        c.putDouble("ticks", state.ticks);
        c.putDouble("due", state.due);
        c.putDouble("open", state.open);
        c.putDouble("beat", state.beat);
        c.putDouble("speed", speed);
        c.putBoolean("stopped", stopped);
        if (ahead != null) {
            c.putString("ahead", ahead.name());
            c.putDouble("aheadAll", aheadAll);
            c.putDouble("aheadDone", aheadDone);
        }
        c.putBoolean("hurried", hurried);
        c.putLong("laid", laid);
        c.putInt("pours", pours);
        c.putLong("pourAt", pourAt);
        c.putInt("shelf", shelf);
        c.putDouble("days", days);
        c.putString("fate", fate.name());
        c.putBoolean("own", own);
        c.putLong("unseen", unseen);
        age.save(c);
        delta.save(c);
        c.put("again", again.save());
        if (bed != null) {
            c.putInt("bx", bed.cornerX());
            c.putInt("bz", bed.cornerZ());
            c.putInt("bn", bed.size());
            byte[] b = new byte[bed.raw().length];
            for (int i = 0; i < b.length; i++) b[i] = (byte) Math.max(-128, Math.min(127, bed.raw()[i]));
            c.putByteArray("bed", b);
        }
        return c;
    }

    static SeaIsland load(CompoundTag c) {
        SeaIsland s = new SeaIsland(c.getInt("id"),
                IslandShape.plan(c.getLong("seed"), c.getInt("x"), c.getInt("z"), c.getInt("depth"), c.getDouble("r")));
        s.state.stage = stage(c.getString("stage"), Stage.OLD);
        s.state.ticks = c.getDouble("ticks");
        s.state.due = c.getDouble("due");
        s.state.open = c.getDouble("open");
        s.state.beat = c.getDouble("beat");
        s.speed = Math.max(0.1, c.getDouble("speed"));
        s.stopped = c.getBoolean("stopped");
        s.own = c.getBoolean("own");
        s.unseen = c.getLong("unseen");
        s.ahead = c.contains("ahead") ? stage(c.getString("ahead"), null) : null;
        s.aheadAll = c.getDouble("aheadAll");
        s.aheadDone = c.getDouble("aheadDone");
        s.hurried = c.getBoolean("hurried");
        s.laid = c.getLong("laid");
        s.pours = c.getInt("pours");
        s.pourAt = c.getLong("pourAt");
        s.shelf = c.getInt("shelf");
        s.days = c.getDouble("days");
        for (IslandClock.Fate f : IslandClock.Fate.values()) if (f.name().equals(c.getString("fate"))) s.fate = f;
        s.age.load(c);
        s.delta.load(c, s.state.stage.ordinal() < Stage.QUIET.ordinal());
        s.again.load(c.getCompound("again"));
        byte[] b = c.getByteArray("bed");
        int n = c.getInt("bn");
        if (n > 0 && b.length == n * n) {
            short[] h = new short[b.length];
            for (int i = 0; i < h.length; i++) h[i] = b[i];
            s.bed = new IslandBudget.Bed(c.getInt("bx"), c.getInt("bz"), n, h);
        }
        return s;
    }

    static Stage stage(String name, Stage otherwise) {
        for (Stage s : Stage.values()) if (s.name().equalsIgnoreCase(name)) return s;
        return otherwise;
    }

    /** How far from the vent its chunks are held loaded, blocks. */
    double foot() {
        IslandBudget b = budget;
        return b == null ? plan.reach() : b.foot();
    }

    /** Whether the sums it lives by are there; starts them off the server thread where they are not. */
    boolean ready(ServerLevel level) {
        if (bed == null) return false;
        if (budget != null) {
            if (field == null) {
                field = new IslandField(plan, bed, budget.foot());
                rocks = new IslandRocks(plan);
                need = new int[field.chunks()];
                java.util.Arrays.fill(need, -1);
                wrote = new long[field.chunks()];
                away = new boolean[field.chunks()];
                state.crest = budget.crest(state.due);
            }
            return true;
        }
        if (!working) {
            working = true;
            IslandBudget.Bed floor = bed;
            java.util.concurrent.CompletableFuture.supplyAsync(() -> new IslandBudget(plan, floor), net.minecraft.Util.backgroundExecutor())
                    .whenComplete((b, e) -> {
                        if (b != null) budget = b;
                        else com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Island {}: its volume could not be summed", id, e);
                    });
        }
        return false;
    }

    /**
     * Whether more is missing than the writing makes up in a while, or a chunk is not in memory: the clock waits then. Ground
     * that is not there lacks nothing that could be counted, so an island come back to grew on past it.
     */
    boolean behind(double rate) {
        return aways > 0 || lacking > Math.max(BEHIND_LEAST, Math.min(BEHIND_MOST, rate * speed * 20 * BEHIND_SECONDS));
    }

    int lacking() {
        return lacking;
    }

    /**
     * One tick's laying: a few chunks asked, the blocks due laid. Returns whether anything was. {@code nanos} is the time
     * it may take, {@code writes} the most blocks.
     */
    boolean lay(ServerLevel level, double rate, int writes, long nanos) {
        long now = level.getGameTime(), end = System.nanoTime() + (ahead != null ? AHEAD_NANOS : nanos);
        rocks.at(state.crest, ahead == null ? state.stage == Stage.MOUND || state.stage == Stage.TREMOR : state.crest <= IslandClock.BLASTS);
        if (ahead != null) return layAhead(level, now, end);
        int n = need.length, ask = Math.max(1, n / SWEEP);
        for (int i = 0; i < ask; i++) {
            next = (next + 1) % n;
            look(level, next);
            if (System.nanoTime() > end) break;
        }
        // More is asked for than the clock hands out while the ground lies behind: one block missing here and three
        // there, and the chunks stand out as steps.
        double makesUp = Math.min(owed, 0.8 * rate * speed);
        owed -= makesUp;
        credit = Math.min(credit + makesUp + rate * speed * (lacking > BEHIND_LEAST ? 1.6 : 1), Math.max(4 * HANDFUL, rate * speed * 400));
        // The rock laid is the last blast's fall; with more owed than its fall can hold, it comes down all the time.
        IslandJets.Rush rush = IslandJets.rush(plan.seed(), now);
        boolean on = rush != null && rush.on(now - FALL_FROM) || state.stage == Stage.MOUND || state.stage == Stage.CLOSING;
        double way = Double.NaN;
        for (long s = IslandJets.slot(now) - 1; s <= IslandJets.slot(now) && !on; s++) {
            IslandJets.Jet j = IslandJets.jet(plan.seed(), s, state.crest);
            if (now >= j.at() + FALL_FROM && now < j.at() + FALL_TO) {
                way = j.bearing();
                on = true;
            }
        }
        if (!on && credit < rate * speed * 260) return false;
        int left = (int) Math.min(credit, writes);
        boolean any = false;
        while (left >= 1 && System.nanoTime() < end) {
            int best = -1;
            double most = 0;
            for (int i = 0; i < n; i++) {
                if (need[i] < 1 || now - wrote[i] < REST) continue;
                double w = need[i];
                if (need[i] < HANDFUL) w *= 0.05;
                if (!Double.isNaN(way)) {
                    double a = Math.atan2((field.chunkZ(i) << 4) + 8 - plan.z(), (field.chunkX(i) << 4) + 8 - plan.x());
                    w *= 1 + 3 * Math.max(0, Math.cos(a - way));
                }
                if (w > most) {
                    most = w;
                    best = i;
                }
            }
            if (best < 0) break;
            int k = write(level, best, Math.max(left, HANDFUL), LIFT, end);
            wrote[best] = now;
            int up = Math.min(need[best], gained);
            lacking -= up;
            need[best] -= up;
            left -= Math.max(1, k);
            credit -= Math.max(1, gained);
            laid += k;
            any |= k > 0;
        }
        return any;
    }

    /** How strong the eruption is just now by an even growth's 1: it comes in bursts where the config has it so. */
    double strength() {
        return IslandClock.strength(state, plan.seed(), com.jeladastudios.ftsgeology.config.GeyserConfig.SEA_ISLAND_BURSTS.get());
    }

    /** The crater's part of a great burst; {@code pace}: the ticks that went by in the birth's own time. */
    void blowOut(ServerLevel level, double pace) {
        if (state.stage == Stage.RING && state.crest > 4 && !blowout.runs() && ahead == null
                && com.jeladastudios.ftsgeology.config.GeyserConfig.SEA_ISLAND_BURSTS.get() && IslandPulse.blows(plan.seed(), state.beat, pace) >= 0) {
            blowout.begin(this);
            level.playSound(null, plan.x(), level.getSeaLevel() + 6, plan.z(), com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_FAR.get(),
                    net.minecraft.sounds.SoundSource.WEATHER, 2f, 0.55f);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} a great burst blows out the crater at crest {}", id,
                    String.format(java.util.Locale.ROOT, "%.1f", state.crest));
        }
        if (!blowout.runs()) return;
        rocks.at(state.crest, false);
        owed += blowout.tick(level, this, rocks, m);
    }

    /** Asks a chunk what it lacks and keeps the answer. Returns it, below nothing where the chunk is not in memory. */
    private int look(ServerLevel level, int i) {
        int k = ask(level, i);
        if (k < 0 != away[i]) {
            away[i] = k < 0;
            aways += k < 0 ? 1 : -1;
        }
        lacking += Math.max(0, k) - Math.max(0, need[i]);
        need[i] = Math.max(0, k);
        return k;
    }

    /** The blocks a run ahead to a crest still has to lay, as reckoned when it begins. */
    void aheadBegins(double crest) {
        aheadAll = Math.max(1, budget.blocks(crest) - state.due + lacking);
        aheadDone = 0;
        aheadTicks = rounds = roundLeft = 0;
        settled = false;
    }

    /** The crest at the beginning of a stage. */
    double crestAt(Stage to) {
        return switch (to) {
            case TREMOR, MOUND -> budget.crest(0);
            case SHOAL -> IslandClock.BLASTS;
            case RING -> IslandClock.FACE;
            default -> plan.end();
        };
    }

    /** Seconds a run ahead to a stage would take from here; a guess where its volume is not summed yet. */
    int secondsTo(Stage to) {
        if (budget == null || bed == null) return 45;
        return (int) Math.ceil((Math.max(0, budget.blocks(crestAt(to)) - state.due) + lacking) / AHEAD_GUESS / 20) + 2;
    }

    /** Seconds a run ahead takes from now to lay the rest, at the pace it has kept so far. */
    int aheadSeconds() {
        double pace = aheadTicks > 40 ? Math.max(100, aheadDone / aheadTicks) : AHEAD_GUESS;
        return (int) Math.ceil(Math.max(0, aheadAll - aheadDone) / pace / 20) + 2;
    }

    /**
     * One tick of a run ahead: the chunks are gone round one after the other, each asked and at once raised by a few blocks,
     * so the whole island comes up together. It is done once a whole round, every chunk of it in memory, added next to
     * nothing. What it still lacks then is held by something in the way, a player, a boat, a hut, and is not waited for.
     */
    private boolean layAhead(ServerLevel level, long now, long end) {
        int left = AHEAD_WRITES;
        boolean any = false;
        aheadTicks++;
        for (int i = 0; i < need.length && left > 0 && System.nanoTime() < end; i++) {
            if (roundLeft <= 0) {
                if (rounds > 0 && !roundGap && roundGain < DONE_UNDER || rounds >= ROUNDS_MOST) {
                    settled = true;
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} ran ahead: {} blocks gained of {} reckoned, {} rounds, "
                            + "{} ticks, {} lacking", id, (long) aheadDone, (long) aheadAll, rounds, aheadTicks, lacking);
                    return any;
                }
                roundLeft = need.length;
                roundGain = 0;
                roundGap = false;
                rounds++;
            }
            roundLeft--;
            next = (next + 1) % need.length;
            int k = look(level, next);
            if (k < 0 || k > 0 && !Loaded.near(level, (field.chunkX(next) << 4) + 8, (field.chunkZ(next) << 4) + 8, 9)) {
                // Waited for: the rounds are not counted while a chunk is still on its way.
                roundGap = true;
                rounds = 1;
                continue;
            }
            if (k < 1) continue;
            int put = write(level, next, left, AHEAD_LIFT, end), up = Math.min(need[next], gained);
            wrote[next] = now;
            lacking -= up;
            need[next] -= up;
            roundGain += gained;
            aheadDone += gained;
            left -= put;
            laid += put;
            any |= put > 0;
        }
        return any;
    }

    /** What a chunk lacks, blocks; -1 where it is not loaded. */
    private int ask(ServerLevel level, int i) {
        if (field.heights(i, state.crest, state.open, want) < 0.5) return 0;
        int cx = field.chunkX(i), cz = field.chunkZ(i);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return -1;
        int sea = level.getSeaLevel(), sum = 0, sheets = 0;
        for (int k = 0; k < 256; k++) {
            int has = SeaColumn.height(level, chunk, m, (cx << 4) + (k >> 4), (cz << 4) + (k & 15), sea);
            if (has == SeaColumn.NONE) continue;
            int d = eighths(want[k]) - has;
            if (d >= SeaColumn.WHOLE) sum += d / SeaColumn.WHOLE;
            else if (d >= SHEET) sheets++;
        }
        return sum + sheets / 2;
    }

    /** A sheet on top is laid anew only when it lacks this many eighths: each costs a block's writing. */
    private static final int SHEET = 3;

    /** A height in the eighths a column is kept in: whole blocks under the sea and on the shore, sheets of basalt over it. */
    static int eighths(double h) {
        return h < 1 ? (int) Math.round(h) * SeaColumn.WHOLE : (int) Math.round(h * SeaColumn.WHOLE);
    }

    /**
     * How many blocks a column rises at a go. A chunk that lacks more is come back to: raised to their full height one by
     * one, some of its columns stood up like pegs in the water between those still waiting.
     */
    private static final int LIFT = 1;
    /** What the last writing added to the ground, blocks: a block of its old skin set anew is work, but no growth. */
    private int gained;
    /** Where in each chunk the next writing begins. */
    private byte[] cursor;

    /** Lays what a chunk lacks, at most {@code most} blocks, {@code lift} to a column; returns the blocks set. */
    private int write(ServerLevel level, int i, int most, int lift, long end) {
        gained = 0;
        int cx = field.chunkX(i), cz = field.chunkZ(i), x0 = cx << 4, z0 = cz << 4;
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        // The four beside it too: other mods' blocks look round when one is set.
        if (chunk == null || !Loaded.near(level, x0 + 8, z0 + 8, 9)) return 0;
        field.heights(i, state.crest, state.open, want);
        int sea = level.getSeaLevel(), n = 0;
        boolean built = builtNear(level, cx, cz);
        List<Entity> in = level.getEntities((Entity) null, new AABB(x0, sea - plan.depth() - 12, z0, x0 + 16, sea + 45, z0 + 16),
                e -> !e.isSpectator());
        // On from where the last writing was cut short: begun anywhere, some columns got their block twice and others none,
        // and the ground stood up like a comb.
        if (cursor == null) cursor = new byte[need.length];
        int from = cursor[i] & 255, done = 0;
        com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markChunk(level, cx, cz);
        for (int a = 0; a < 256 && n < most; a++) {
            // Scattered over the chunk, not row by row.
            int k = (from + a) * 101 & 255;
            done = a + 1;
            int x = x0 + (k >> 4), z = z0 + (k & 15);
            int has = SeaColumn.height(level, chunk, m, x, z, sea);
            if (has == SeaColumn.NONE) continue;
            int to = eighths(want[k]);
            if (to - has < SHEET) continue;
            to = Math.min(to, (Math.floorDiv(has, SeaColumn.WHOLE) + lift) * SeaColumn.WHOLE);
            if (built && builtBeside(level, x, z, sea + has / SeaColumn.WHOLE - 2, sea + to / SeaColumn.WHOLE + 2)
                    || !in.isEmpty() && keptClear(in, x, z, sea - 1 + has / 8.0, sea - 1 + to / 8.0 + 1)) {
                held++;
                continue;
            }
            rocks.slope(slope(k));
            int put = SeaColumn.raise(level, chunk, m, x, z, sea, to, built, rocks);
            if (put < 0) held++;
            else {
                n += put;
                gained += Math.max(1, (to - has) / SeaColumn.WHOLE);
            }
            if ((a & 15) == 15 && System.nanoTime() > end) break;
        }
        cursor[i] = (byte) (from + done);
        return n;
    }

    /** How steep the wanted ground is at a column of the chunk last asked, blocks up a block on. */
    private double slope(int k) {
        int a = k >> 4, b = k & 15;
        double dx = want[Math.min(15, a + 1) * 16 + b] - want[Math.max(0, a - 1) * 16 + b];
        double dz = want[a * 16 + Math.min(15, b + 1)] - want[a * 16 + Math.max(0, b - 1)];
        dx /= a == 0 || a == 15 ? 1 : 2;
        dz /= b == 0 || b == 15 ? 1 : 2;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean builtNear(ServerLevel level, int cx, int cz) {
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) if (PlayerBuilt.anyIn(level, cx + a, cz + b)) return true;
        return false;
    }

    /** Whether a player built within two columns of one, from a little under the sea's face to a little over it. */
    static boolean playersBy(ServerLevel level, int x, int z, int sea) {
        return builtNear(level, x >> 4, z >> 4) && builtBeside(level, x, z, sea - 6, sea + 2);
    }

    /** Whether a player's block stands in the way of a column or within two of it: the island rises round it. */
    private static boolean builtBeside(ServerLevel level, int x, int z, int y0, int y1) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                for (int y = y0; y <= y1; y++) if (PlayerBuilt.contains(level, p.set(x + a, y, z + b))) return true;
            }
        }
        return false;
    }

    /** The hurt a blast does right over the vent, half hearts. */
    private static final float SCALD = 4;

    /**
     * A jet breaking out throws aside whatever floats over the vent, a boat or a swimmer, and scalds who is right in it. A
     * boat driven at the vent is turned away before it is over it.
     */
    void blast(ServerLevel level) {
        if (state.stage != Stage.SHOAL && state.stage != Stage.RING && state.stage != Stage.CLOSING || state.crest < -4.5) return;
        long now = level.getGameTime();
        IslandJets.Rush rush = state.stage == Stage.RING ? IslandJets.rush(plan.seed(), now) : null;
        IslandJets.Jet jet = IslandJets.jet(plan.seed(), IslandJets.slot(now), state.crest);
        double strength = strength();
        boolean rushes = rush != null && rush.on(now) && now % 10 == 0 && strength >= 0.8;
        if ((now != jet.at() || !IslandPulse.fires(plan.seed(), IslandJets.slot(now), strength)) && !rushes) return;
        int sea = level.getSeaLevel();
        double in = Math.max(4, 0.35 * IslandShape.crater(plan, state.crest)), r = in + 9;
        for (Entity e : level.getEntities((Entity) null, new AABB(plan.x() - r, sea - 8, plan.z() - r, plan.x() + r, sea + 30, plan.z() + r),
                x -> !x.isSpectator() && !x.isPassenger())) {
            double dx = e.getX() - plan.x(), dz = e.getZ() - plan.z(), d = Math.max(0.3, Math.hypot(dx, dz));
            if (d > r) continue;
            double push = 0.75 * (1 - d / r) + 0.15;
            e.setDeltaMovement(e.getDeltaMovement().add(dx / d * push, 0.12 + 0.25 * (1 - d / r), dz / d * push));
            e.hurtMarked = true;
            if (d < in && e instanceof net.minecraft.world.entity.LivingEntity) e.hurt(level.damageSources().hotFloor(), SCALD);
        }
    }

    /** Throws aside and scalds whoever stands at the lava's vent when it blasts. */
    void throwOff(ServerLevel level, int y) {
        throwOff(level, plan.x(), y, plan.z());
    }

    /** The same at a vent somewhere else on the island. */
    void throwOff(ServerLevel level, int vx, int y, int vz) {
        double r = 9;
        for (Entity e : level.getEntities((Entity) null, new AABB(vx - r, y - 4, vz - r, vx + r, y + 12, vz + r),
                x -> !x.isSpectator() && !x.isPassenger())) {
            double dx = e.getX() - vx, dz = e.getZ() - vz, d = Math.max(0.3, Math.hypot(dx, dz));
            if (d > r) continue;
            double push = 0.75 * (1 - d / r) + 0.15;
            e.setDeltaMovement(e.getDeltaMovement().add(dx / d * push, 0.12 + 0.25 * (1 - d / r), dz / d * push));
            e.hurtMarked = true;
            if (d < 5 && e instanceof net.minecraft.world.entity.LivingEntity) e.hurt(level.damageSources().hotFloor(), SCALD);
        }
    }

    /**
     * Whether a column standing {@code has} whole blocks over the sea may be raised to {@code to}: nothing a player built
     * within two blocks, and no player, boat or ship in the water over it, however high it floats. Fish and the like in
     * the way of the new blocks are lifted over them.
     */
    boolean freeUnder(ServerLevel level, int x, int z, int has, int to) {
        int sea = level.getSeaLevel(), y0 = sea + has, y1 = Math.max(sea + 1, sea + to);
        if (builtNear(level, x >> 4, z >> 4) && builtBeside(level, x, z, y0 - 1, y1)) return false;
        List<Entity> in = level.getEntities((Entity) null, new AABB(x, y0, z, x + 1, y1, z + 1), e -> !e.isSpectator());
        for (Entity e : in) if (!lifted(e)) return false;
        if (!in.isEmpty()) keptClear(in, x, z, y0, sea + to);
        return true;
    }

    /** Whether the ground coming up lifts it out of its way; everything else is left room. */
    private static boolean lifted(Entity e) {
        return e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.ExperienceOrb
                || e instanceof net.minecraft.world.entity.LivingEntity && !(e instanceof net.minecraft.world.entity.player.Player)
                && !(e instanceof net.minecraft.world.entity.npc.AbstractVillager) && !e.hasCustomName() && !e.isVehicle();
    }

    /** Whether a column standing at {@code has} eighths may be raised up to the sea's face: nothing of a player's near, nobody in it. */
    boolean free(ServerLevel level, int x, int z, int has) {
        int sea = level.getSeaLevel(), y0 = sea - 1 + Math.floorDiv(has, SeaColumn.WHOLE);
        if (builtNear(level, x >> 4, z >> 4) && builtBeside(level, x, z, y0, sea + 1)) return false;
        List<Entity> in = level.getEntities((Entity) null, new AABB(x, y0, z, x + 1, sea + 1, z + 1), e -> !e.isSpectator());
        return in.isEmpty() || !keptClear(in, x, z, y0, sea + 0.5);
    }

    /** How many times faster than at the island's own pace its lava runs: its speed, as far as the lava's sums keep up. */
    int lavaPace() {
        return (int) Math.max(1, Math.min(LAVA_PACE, Math.round(speed / Math.max(0.01, SeaIslands.hours()) * IslandClock.HOURS)));
    }

    /** The most of that: it is also how many times its share of a tick the lava may take. */
    static final int LAVA_PACE = 6;

    /** The new land's part of a tick once the lava has stopped. Returns whether nothing is left to be done to it. */
    boolean settle(ServerLevel level, boolean hurry) {
        if (delta.settled) return true;
        com.jeladastudios.ftsgeology.volcano.IslandLava.pace(level, plan.x(), plan.z(), lavaPace());
        rocks.at(state.crest, false);
        return delta.settle(level, rocks, m, lavaPace(), hurry);
    }

    /** One tick of a later eruption. */
    void again(ServerLevel level) {
        again.tick(level, rocks, m);
    }

    /** The crater's part of a tick, once the ring stands shut: its pool filled, then its lava. Returns whether that is spent. */
    boolean crater(ServerLevel level) {
        rocks.at(state.crest, false);
        // One that gave out before its ring shut keeps its pool: the sea stands in it.
        if (fate != IslandClock.Fate.ISLE) return true;
        if (!plugged) {
            plugged = crater.plug(level, rocks, m);
            return false;
        }
        return state.stage == Stage.LAVA && crater.lava(level, rocks, m);
    }

    /**
     * Whether something that must not be buried is in a column's new blocks: a player, a boat or a mod's ship, a
     * villager, anything with a name or someone aboard. Any other animal there is lifted out on top.
     */
    private static boolean keptClear(List<Entity> in, int x, int z, double y0, double y1) {
        boolean keep = false;
        AABB box = new AABB(x, y0, z, x + 1, y1, z + 1);
        for (Entity e : in) {
            if (!e.getBoundingBox().intersects(box)) continue;
            if (lifted(e)) {
                e.setPos(e.getX(), y1 + 0.1, e.getZ());
            } else {
                keep = true;
            }
        }
        return keep;
    }

    /**
     * The lowest edge of the ring as it stands in the world, blocks over the sea: the lowest ground every way from the
     * vent to the sea must cross. Looked at every few seconds while the ring closes; some thousands of heights.
     */
    double rim(ServerLevel level) {
        long now = level.getGameTime();
        if (now - rimAt < 100) return rim;
        rimAt = now;
        int half = (int) Math.min(foot(), 1.6 * plan.r()), n = 2 * half + 1, sea = level.getSeaLevel();
        int[] best = new int[n * n];
        java.util.Arrays.fill(best, Integer.MAX_VALUE);
        // Heights are small whole numbers: a bucket for each, lowest first, is a queue without sorting.
        int low = -60, high = 60;
        it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue[] q = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue[high - low + 1];
        for (int i = 0; i < q.length; i++) q[i] = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue();
        q[0].enqueue(half * n + half);
        best[half * n + half] = low;
        for (int b = 0; b < q.length; b++) {
            while (!q[b].isEmpty()) {
                int c = q[b].dequeueInt(), i = c / n, j = c % n;
                if (best[c] != b + low) continue;
                if (i == 0 || j == 0 || i == n - 1 || j == n - 1) return rim = b + low;
                for (int d = 0; d < 4; d++) {
                    int o = c + (d == 0 ? n : d == 1 ? -n : d == 2 ? 1 : -1);
                    int x = plan.x() - half + o / n, z = plan.z() - half + o % n;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    if (chunk == null) return rim;
                    int h = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15) - sea + 1;
                    int v = Math.max(b + low, Math.min(high, h));
                    if (v < best[o]) {
                        best[o] = v;
                        q[v - low].enqueue(o);
                    }
                }
            }
        }
        return rim;
    }

    /** The faults of the whole island as it stands, for the check: dry, running, water over the face, gaps, columns. */
    int[] faults(ServerLevel level) {
        int[] out = new int[5];
        int foot = (int) foot(), sea = level.getSeaLevel();
        for (int x = plan.x() - foot; x <= plan.x() + foot; x++) {
            for (int z = plan.z() - foot; z <= plan.z() + foot; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk != null) SeaColumn.faults(chunk, m, x, z, sea, (int) Math.floor(bed.at(x, z)) + 1, out);
            }
        }
        return out;
    }

    /** Its size as it stands in the world: dry columns, the highest one, blocks over the old floor. */
    long[] size(ServerLevel level) {
        long dry = 0, peak = -99, blocks = 0;
        int foot = (int) foot(), sea = level.getSeaLevel();
        for (int x = plan.x() - foot; x <= plan.x() + foot; x++) {
            for (int z = plan.z() - foot; z <= plan.z() + foot; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) continue;
                int h = Math.floorDiv(SeaColumn.height(level, chunk, m, x, z, sea), 8);
                if (h < -200) continue;
                if (h >= 1) dry++;
                peak = Math.max(peak, h);
                blocks += Math.max(0, h - Math.round(bed.at(x, z)));
            }
        }
        return new long[]{dry, peak, blocks};
    }
}
