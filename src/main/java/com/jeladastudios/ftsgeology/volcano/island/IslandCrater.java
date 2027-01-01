// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import com.jeladastudios.ftsgeology.volcano.IslandLava;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.List;

/**
 * What goes on in the crater once the ring has shut the sea out (round 409): the last pool boils away as tephra slides in
 * over it from its edge inwards, until its floor stands a block over the sea; then lava comes up, fills the crater to
 * the gap in the ring and runs down through it to the sea, and builds a shelf of its own rubble out into it.
 *
 * <p>No hole is ever made in the sea: the pool is filled, not drained, each block taking the water's place.</p>
 */
final class IslandCrater {

    /**
     * What the lava of rounds 409 to 419 was reckoned by: its share of the dry tephra's volume, the pour's rate, m3/s, one
     * pour's length, game minutes, and how many. The owner found it far too much for an eruption: {@link #LESS} of its
     * volume and of its rate comes now, in {@link Pulse}s.
     */
    static final double SHARE = 0.27, RATE = 1100, MINUTES = 10, LESS = 1 / 3.0;
    static final int POURS_LEAST = 2, POURS_MOST = 6;
    /** The most pulses, and the lava counts as spent so long after the last one ended, ticks. */
    static final int PULSES_MOST = 16;
    private static final int AFTER = 2400;
    /** The crater is let run dry into the sea for so long at the most, ticks at the island's own pace. */
    private static final int SPENT = 24000;

    /** How long past its time a pulse that lags is waited for at the most, ticks. */
    private static final int LATE = 18000;
    /** The highest the lake may stand over the sea for another pulse: the gap's floor and some blocks more. */
    private static final int BRIM = 15;
    /** Ticks between two blasts in a pause, from and to, at the island's own pace; and the least a client is told ahead. */
    private static final int BLAST_FROM = 110, BLAST_TO = 300, TOLD = 45;
    /** Columns of the pool filled in a tick: as it comes by itself, and after a command had the island run ahead. */
    private static final int PLUG = 2, PLUG_HURRIED = 12;

    private final SeaIsland island;
    private int[] pool;
    private int at;
    private long lookAgain;
    /** Whether this session has poured: a flow is not kept over a restart, and its pulse is taken up again once. */
    private boolean poured;

    IslandCrater(SeaIsland island) {
        this.island = island;
    }

    /** One pulse of the lava: its rate, m3/s, its length, and the pause after it, both game minutes at the island's own pace. */
    record Pulse(double rate, double minutes, double pause) {}

    /** What the island's lava brings, m3 in the model: a third of what it brought until round 419. */
    static double volume(double dry, double cube, double scale) {
        double all = RATE * MINUTES * 60 * scale, pours = Math.max(POURS_LEAST, Math.min(POURS_MOST, Math.round(SHARE * dry / Math.max(1, all / cube))));
        return LESS * pours * IslandLava.volume(RATE, MINUTES, scale);
    }

    /**
     * The pulses {@code volume} comes in, worked out from the seed alone, so that a world opened again goes on with the
     * same ones. The first is long and strong, as it has the crater to fill; the others are of every size, and the vent
     * rests a little after each. {@code scale}: model seconds a game second.
     */
    static Pulse[] pulses(long seed, double volume, double scale) {
        java.util.List<Pulse> out = new java.util.ArrayList<>();
        double left = volume;
        for (int k = 0; left > 0 && k < PULSES_MOST; k++) {
            double a = dice(seed, k, 1), b = dice(seed, k, 2), c = dice(seed, k, 3);
            double rate = RATE * LESS * (k == 0 ? 1.5 : 0.5 + 1.1 * a * a), minutes = k == 0 ? 3 : 0.8 + 2.4 * b;
            double brings = IslandLava.volume(rate, minutes, scale);
            // A last trickle is no pulse of its own: it goes with the one before it.
            if (k == PULSES_MOST - 1 || left - brings < 0.4 * brings) {
                // Less left than it would bring: a shorter one, not a trickle as long.
                minutes = Math.max(0.7, minutes * Math.min(1, left / brings));
                rate *= left / IslandLava.volume(rate, minutes, scale);
                brings = left;
            }
            left -= brings;
            out.add(new Pulse(rate, minutes, 0.3 + 0.8 * c * c + 0.1 * a));
        }
        return out.toArray(new Pulse[0]);
    }

    private static double dice(long seed, int k, int what) {
        return com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.hash(seed, k, what, 0x9017));
    }

    private Pulse[] pulses;

    /**
     * Fills the pool, a few columns a tick, its edge first. Returns whether no water is left in it. Looked for again now
     * and then: a player may have dug into it, and after a restart nothing of this is known.
     */
    boolean plug(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        int sea = level.getSeaLevel(), x0 = island.plan.x(), z0 = island.plan.z();
        if (pool == null) {
            if (level.getGameTime() < lookAgain) return false;
            pool = find(level, sea);
            at = 0;
            if (pool == null) {
                lookAgain = level.getGameTime() + 100;
                return false;
            }
            if (pool.length == 0) {
                pool = null;
                return true;
            }
        }
        int half = half(), n = 2 * half + 1;
        for (int k = 0, most = island.hurried ? PLUG_HURRIED : PLUG; k < most && at < pool.length; k++, at++) {
            int x = x0 - half + pool[at] / n, z = z0 - half + pool[at] % n;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            rocks.slope(0);
            int put = SeaColumn.raise(level, chunk, m, x, z, sea, bottom(x - x0, z - z0), true, rocks);
            if (put > 0) island.laid += put;
            if (level.random.nextInt(3) == 0) {
                level.sendParticles(ModParticles.LAVA_STEAM.get(), x + 0.5, sea + 1.2, z + 0.5, 0, 0, 0.25, 0, 0.2);
            }
        }
        if (at >= pool.length) {
            pool = null;
            // Looked at once more before it is called dry.
            lookAgain = level.getGameTime() + 20;
        }
        return false;
    }

    /**
     * How high the crater's floor is filled before lava comes, eighths over the sea: near the sill of the gap in its middle
     * (round 420), as tephra goes on sliding in, and just over the sea towards its edge. With a floor at the sea's level
     * most of a smaller pour went into filling the crater and never came to the shore.
     */
    private int bottom(int dx, int dz) {
        return Math.hypot(dx, dz) <= IslandShape.crater(island.plan, island.plan.end()) - 3 ? FLOOR * SeaColumn.WHOLE : SeaColumn.WHOLE;
    }

    /** That floor, blocks over the sea. */
    private static final int FLOOR = (int) IslandShape.SILL - 1;

    private int half() {
        return (int) Math.ceil(IslandShape.crater(island.plan, island.plan.end())) + 6;
    }

    /** The pool's columns, those at its edge first; empty where there is none, null where it cannot be told. */
    private int[] find(ServerLevel level, int sea) {
        int half = half(), n = 2 * half + 1, x0 = island.plan.x() - half, z0 = island.plan.z() - half;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int[] far = new int[n * n];
        java.util.Arrays.fill(far, -1);
        ArrayDeque<Integer> open = new ArrayDeque<>();
        boolean[] wet = new boolean[n * n];
        for (int i = 0; i < n * n; i++) {
            int x = x0 + i / n, z = z0 + i % n;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) return null;
            int h = SeaColumn.height(level, chunk, m, x, z, sea);
            wet[i] = h != SeaColumn.NONE && h < bottom(i / n - half, i % n - half) && Math.hypot(i / n - half, i % n - half) <= half;
            if (!wet[i]) {
                far[i] = 0;
                open.add(i);
            }
        }
        List<Integer> out = new java.util.ArrayList<>();
        while (!open.isEmpty()) {
            int c = open.poll(), i = c / n, j = c % n;
            for (int d = 0; d < 4; d++) {
                int a = i + (d == 0 ? 1 : d == 1 ? -1 : 0), b = j + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (a < 0 || b < 0 || a >= n || b >= n || far[a * n + b] >= 0) continue;
                far[a * n + b] = far[c] + 1;
                open.add(a * n + b);
                out.add(a * n + b);
            }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** One tick of the lava. Returns whether it is spent. */
    boolean lava(ServerLevel level, IslandRocks rocks, BlockPos.MutableBlockPos m) {
        int x = island.plan.x(), z = island.plan.z(), pace = island.lavaPace();
        long now = level.getGameTime();
        if (pulses == null) {
            pulses = pulses(island.plan.seed(), volume(island.budget.last().dry(), IslandLava.metresACube(), GeyserConfig.LAVA_TIME_SCALE.get()),
                    GeyserConfig.LAVA_TIME_SCALE.get());
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} lava: {} pulses, {} m3 in all, {} m3 a block", island.id, pulses.length,
                    Math.round(java.util.Arrays.stream(pulses).mapToDouble(q -> IslandLava.volume(q.rate, q.minutes, GeyserConfig.LAVA_TIME_SCALE.get())).sum()),
                    Math.round(IslandLava.metresACube()));
        }
        boolean runs = IslandLava.runs(level, x, z);
        // What a pulse and the pause after it take, ticks: shorter by the island's pace, which the lava runs at too.
        Pulse on = island.pours > 0 ? pulses[Math.min(island.pours, pulses.length) - 1] : null;
        long pause = on == null ? 0 : (long) (on.pause * 1200 / pace), left = island.pourAt - pause - now;
        if (runs) IslandLava.pace(level, x, z, pace);
        if (!poured && !runs && on != null && left > 200 / pace) {
            if (now % 20 != 0) return false;
            String no = IslandLava.pour(level, x, z, on.rate, left * pace / 1200.0);
            // Asked again every second until the ground is in memory; one the ground will not take is let go.
            if (no == null || no.equals("no_ground") && ++island.refused > 5) poured = true;
            if (no == null) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} lava: pulse {} goes on", island.id, island.pours);
            return false;
        }
        // A pulse that lags behind the game's clock is let come to its end first: a new one would take its place.
        boolean pours = runs && IslandLava.pouring(level, x, z), late = pours && now >= island.pourAt && now < island.pourAt + LATE;
        blasts(level, now, pace, runs && !pours && left <= 0 && island.pours < pulses.length);
        if (late) {
            // The pulse runs on.
        } else if (island.pours < pulses.length) {
            if (now >= island.pourAt && now % 20 == 0) {
                // A lake that stands well over the gap in the ring does not drain through it any more: more lava would only
                // pile up into a dome and bury the crater.
                if (island.pours > 0 && IslandLava.lakeTop(level, x, z) > level.getSeaLevel() + BRIM) {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} lava: the crater is full after {} pulses", island.id, island.pours);
                    island.pours = pulses.length;
                    return false;
                }
                Pulse next = pulses[island.pours];
                String no = IslandLava.pour(level, x, z, next.rate, next.minutes);
                if (no == null) {
                    IslandLava.pace(level, x, z, pace);
                    island.pours++;
                    poured = true;
                    island.pourAt = now + (long) ((next.minutes + next.pause) * 1200 / pace);
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} lava: pulse {} of {}, {} m3/s for {} minutes, pace {}", island.id,
                            island.pours, pulses.length, Math.round(next.rate), String.format(java.util.Locale.ROOT, "%.1f", next.minutes), pace);
                    if (island.pours == 1) {
                        level.playSound(null, x, level.getSeaLevel() + 4, z, ModSounds.CALDERA_BOMB_FAR.get(), SoundSource.WEATHER, 1.5f, 0.6f);
                    }
                } else {
                    // No free slot, or ground not in memory: asked again. Ground that will take none ends it.
                    island.pourAt = now + 200;
                    if (no.equals("no_ground") && ++island.refused > 5) return true;
                }
            }
        } else if (!runs || now > island.pourAt + AFTER / pace && (island.delta.dried(now) || now > island.pourAt + SPENT / pace)) {
            // The crater runs dry into the sea first: its lava lies there as land at the end.
            return true;
        }
        if (runs) island.delta.tick(level, rocks, m, pace);
        return false;
    }

    /**
     * The blasts of the vent while the lava rests: gas breaks through the skin of the lake every now and then, now that no
     * more melt comes up to carry it. Told to the clients a little ahead, who draw them.
     */
    private void blasts(ServerLevel level, long now, int pace, boolean rests) {
        if (island.blast > 0 && now == island.blast) {
            int y = level.getSeaLevel() + (int) island.ventTop;
            level.playSound(null, island.plan.x(), y, island.plan.z(), ModSounds.CALDERA_BOMB_FAR.get(), SoundSource.WEATHER, 1.2f,
                    0.75f + 0.2f * level.random.nextFloat());
            island.throwOff(level, y);
        }
        if (!rests || now < island.blast + 20) return;
        int top = IslandLava.lakeTop(level, island.plan.x(), island.plan.z());
        if (top != Integer.MIN_VALUE) island.ventTop = Math.max(1, Math.min(40, top - level.getSeaLevel() + 1));
        island.blast = now + Math.max(TOLD, (BLAST_FROM + level.random.nextInt(BLAST_TO - BLAST_FROM)) / Math.min(3, pace));
    }
}
