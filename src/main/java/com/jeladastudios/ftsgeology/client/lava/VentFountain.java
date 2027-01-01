// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.client.particle.VolcanicParticles;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A lava fountain as this client draws it (round 407), one for every vent: an eruption's crater ({@code
 * ClientEruptions}) and a lava flow's own vent ({@link LavaSpray}).
 *
 * <p>The vent's open lava is looked for from what the client holds of the land, every two seconds: the lake in the
 * crater, or the crater's floor where there is none. {@link FountainJets} are set over it, each breathing on its own,
 * and small drops ({@link LavaDroplets}) go up from them and come down again. A standing fountain now and then throws
 * one jet over to a side, whose spatter lands on the crater's rim and dulls there; a burst throws a fan of short jets
 * at once. The drops alive are capped over all fountains together.</p>
 */
public final class VentFountain {

    private VentFountain() {}

    /** How a vent plays. */
    public enum Play {
        /** A fountain that stands over the vent for as long as it pours. */
        STANDING,
        /** Low spatter off and on, between bursts. */
        SPITTING
    }

    /** How far from the vent's middle its lake is looked for, and how far its rim, blocks. */
    private static final int LAKE = 24, RIM = 48;
    /** Ticks between two looks at the vent; ticks after its last play a vent is forgotten. */
    private static final int LOOK_EVERY = 40, FORGET = 200;
    /** How wide a vent of a crack is, blocks from its middle. */
    private static final double NARROW = 1.3;
    /** The ways the rim is looked for in. */
    private static final int WAYS = 12;
    /** Ticks between two throws to a side of a standing fountain, least and most; ticks one lasts. */
    private static final int THROW_LEAST = 30, THROW_MOST = 90, THROW_TICKS = 9;
    /** Ticks a burst's jets blow. */
    private static final int BURST_TICKS = 9;

    /** A jet blowing for a few ticks: a throw to the rim, or one arm of a burst. */
    private static final class Salvo {
        double x, z, up, sideX, sideZ, perTick, scatter;
        int left, life;
        boolean lands;
    }

    private static final class Vent {
        List<FountainJets.Jet> jets = List.of();
        double x, y, z, radius;
        final double[] rimOut = new double[WAYS], rimOver = new double[WAYS];
        final List<Salvo> salvos = new ArrayList<>();
        long looked = Long.MIN_VALUE, played, nextThrow;
        boolean spits;
        /** A vent of a crack on a flank (round 418): its jets keep to it, whatever lava stands round it. */
        boolean narrow;
    }

    private static final Map<BlockPos, Vent> VENTS = new HashMap<>();
    private static ClientLevel heardIn;

    private static Vent vent(ClientLevel level, BlockPos key, double x, double y, double z) {
        return vent(level, key, x, y, z, false);
    }

    private static Vent vent(ClientLevel level, BlockPos key, double x, double y, double z, boolean narrow) {
        if (level != heardIn) {
            VENTS.clear();
            heardIn = level;
        }
        long now = level.getGameTime();
        Vent v = VENTS.get(key);
        if (v == null) {
            VENTS.values().removeIf(o -> Math.abs(now - o.played) > FORGET);
            v = new Vent();
            v.narrow = narrow;
            VENTS.put(key.immutable(), v);
        }
        v.played = now;
        if (v.looked == Long.MIN_VALUE || now - v.looked >= LOOK_EVERY || now < v.looked) {
            v.looked = now;
            look(level, v, key, x, y, z);
        }
        return v;
    }

    /** How far the vent's jets stand from its middle, blocks; for the smoke, which rises beside them and not through them. */
    public static double reach(ClientLevel level, BlockPos key, double x, double y, double z) {
        return FountainJets.reach(vent(level, key, x, y, z).radius);
    }

    /**
     * How far downwind of a vent its smoke may rise to stand {@code wish} blocks off its jets: that far, but no more than
     * half the way to where the lava ends that way, or the floor of a dry crater (round 416): where the ground stands
     * more than two blocks off the vent's.
     */
    public static double beside(ClientLevel level, double x, double z, double windX, double windZ, double wish) {
        double wind = Math.hypot(windX, windZ);
        if (wind < 0.01) return wish;
        boolean lava = lavaAt(level, (int) Math.floor(x), (int) Math.floor(z));
        double floor = top(level, (int) Math.floor(x), (int) Math.floor(z));
        if (!lava && Double.isNaN(floor)) return wish;
        for (int d = 1; d < 2 * wish; d++) {
            int cx = (int) Math.floor(x + windX / wind * d), cz = (int) Math.floor(z + windZ / wind * d);
            if (lava ? !lavaAt(level, cx, cz) : Math.abs(top(level, cx, cz) - floor) > 2) return d / 2.0;
        }
        return wish;
    }

    /**
     * A tick of a vent's fountain, {@code height} blocks high, from {@code (x, y, z)} where the client holds nothing of
     * the vent itself. {@code setting}: the player's particle setting; {@code distance}: how far off it is watched.
     */
    public static void play(ClientLevel level, BlockPos key, double x, double y, double z, double height, Play play,
                            double setting, double distance, double windX, double windZ, RandomSource rng) {
        play(level, vent(level, key, x, y, z), height, play, setting, distance, windX, windZ, rng);
    }

    /**
     * A tick of one vent of a flank eruption's row (round 418): a standing fountain a couple of blocks wide, its jets
     * kept to the vent itself and not spread over the lava round it, which is the whole row's.
     */
    public static void playRow(ClientLevel level, BlockPos key, double height, double setting, double distance,
                               double windX, double windZ, RandomSource rng) {
        play(level, vent(level, key, key.getX() + 0.5, key.getY(), key.getZ() + 0.5, true), height, Play.STANDING, setting, distance,
                windX, windZ, rng);
    }

    private static void play(ClientLevel level, Vent v, double height, Play play, double setting, double distance,
                             double windX, double windZ, RandomSource rng) {
        long now = level.getGameTime();
        double detail = setting * FountainJets.detail(distance);
        double all = 0;
        for (FountainJets.Jet j : v.jets) all += j.share();
        double perTick = play == Play.STANDING ? LavaDroplets.perTick(height) : 3.5;
        if (play == Play.SPITTING) {
            // Off and on: a second or so of spatter, and as long of none.
            if (rng.nextInt(v.spits ? 24 : 30) == 0) v.spits = !v.spits;
            if (!v.spits) perTick = 0;
        }
        for (FountainJets.Jet j : v.jets) {
            double high = height * j.share() * j.pulse(now);
            double n = perTick * detail * j.share() / all;
            for (int i = whole(n, rng); i > 0; i--) {
                // Most near the jet's full height, some falling short of it: a jet's top is ragged and its foot thick.
                double lift = rng.nextInt(5) < 2 ? 0.12 + 0.6 * rng.nextDouble() : 0.72 + 0.28 * Math.sqrt(rng.nextDouble());
                double up = FountainJets.speed(high * lift), side = LavaDroplets.sideSpread(up);
                drop(level, v, j.x(), j.z(), up, j.leanX() * up + windX * 0.12, j.leanZ() * up + windZ * 0.12, side, 0,
                        false, rng);
            }
        }
        if (play == Play.STANDING && now >= v.nextThrow) {
            if (v.nextThrow != 0) aside(v, height, perTick * detail, rng);
            v.nextThrow = now + THROW_LEAST + rng.nextInt(THROW_MOST - THROW_LEAST);
        }
        blow(level, v, rng);
    }

    /** One jet thrown over to a side, to come down on the crater's rim. */
    private static void aside(Vent v, double height, double perTick, RandomSource rng) {
        if (v.jets.isEmpty()) return;
        FountainJets.Jet j = v.jets.get(rng.nextInt(v.jets.size()));
        int way = rng.nextInt(WAYS);
        double a = (way + rng.nextDouble() - 0.5) * 2 * Math.PI / WAYS;
        double over = v.rimOver[way], out = v.rimOut[way];
        // High enough to clear the rim, and no higher than the fountain itself where it need not be.
        double up = FountainJets.speed(Math.max(over + 3, height * (0.35 + 0.3 * rng.nextDouble())));
        int ticks = FountainJets.flight(up, over);
        Salvo s = new Salvo();
        s.x = j.x();
        s.z = j.z();
        s.up = up;
        s.sideX = FountainJets.sideways(Math.cos(a) * out - j.x(), ticks);
        s.sideZ = FountainJets.sideways(Math.sin(a) * out - j.z(), ticks);
        s.scatter = 0.05;
        s.perTick = Math.max(2, perTick * 0.35);
        s.left = THROW_TICKS;
        s.life = ticks;
        s.lands = true;
        v.salvos.add(s);
    }

    /**
     * A burst: a few jets blown at once from over the vent, each its own way, {@code height} blocks high at most, with
     * {@code drops} drops between them. They go on for half a second, thinning.
     */
    public static void burst(ClientLevel level, BlockPos key, double x, double y, double z, double height, double drops,
                             RandomSource rng) {
        Vent v = vent(level, key, x, y, z);
        int arms = 3 + rng.nextInt(3);
        for (int k = 0; k < arms; k++) {
            FountainJets.Jet j = v.jets.get(k % v.jets.size());
            Salvo s = new Salvo();
            double a = rng.nextDouble() * 2 * Math.PI, tilt = k == 0 ? 0.08 : 0.12 + 0.28 * rng.nextDouble();
            s.x = j.x();
            s.z = j.z();
            s.up = FountainJets.speed(height * (k == 0 ? 1.0 : 0.55 + 0.4 * rng.nextDouble()));
            s.sideX = Math.cos(a) * tilt * s.up;
            s.sideZ = Math.sin(a) * tilt * s.up;
            s.scatter = 0.09;
            s.perTick = drops / arms / (BURST_TICKS * 0.6);
            s.left = BURST_TICKS;
            s.lands = k > 0;
            v.salvos.add(s);
        }
    }

    /** A tick of the jets blowing for a while. */
    private static void blow(ClientLevel level, Vent v, RandomSource rng) {
        for (java.util.Iterator<Salvo> it = v.salvos.iterator(); it.hasNext(); ) {
            Salvo s = it.next();
            double n = s.perTick * (0.2 + 0.8 * s.left / BURST_TICKS);
            for (int i = whole(n, rng); i > 0; i--) {
                double lift = 0.78 + 0.22 * rng.nextDouble();
                drop(level, v, s.x, s.z, s.up * (s.life > 0 ? 0.94 + 0.06 * rng.nextDouble() : lift), s.sideX * lift, s.sideZ * lift,
                        s.scatter * Math.max(0.3, s.up), s.life, s.lands, rng);
            }
            if (--s.left <= 0) it.remove();
        }
    }

    /** One drop, from a place over the vent; {@code life} 0 for its flight back down to where it left. */
    private static void drop(ClientLevel level, Vent v, double x, double z, double up, double vx, double vz, double side,
                             int life, boolean lands, RandomSource rng) {
        VolcanicParticles.drop(level, v.x + x + rng.nextGaussian() * 0.35, v.y + rng.nextDouble() * 0.5,
                v.z + z + rng.nextGaussian() * 0.35, vx + rng.nextGaussian() * side, up, vz + rng.nextGaussian() * side,
                life > 0 ? life : LavaDroplets.lifetime(up), lands);
    }

    /** {@code expected} on average: what is left over the whole number carries as a chance of one more. */
    private static int whole(double expected, RandomSource rng) {
        int n = (int) expected;
        return rng.nextDouble() < expected - n ? n + 1 : n;
    }

    /**
     * Looks at the vent: the columns of open lava joined to its middle at one height, else its floor; then the rim, the
     * highest ground each way before it falls off outside.
     */
    private static void look(ClientLevel level, Vent v, BlockPos key, double x, double y, double z) {
        int mx = (int) Math.floor(x), mz = (int) Math.floor(z);
        v.x = x;
        v.z = z;
        v.y = y;
        List<int[]> cells = v.narrow ? List.of() : lake(level, mx, mz, y);
        if (v.narrow) {
            // From the top of what stands there: its crack's lava, risen or sunk since.
            double top = top(level, mx, mz);
            if (!Double.isNaN(top) && Math.abs(top - y) < 8) v.y = top + 0.1;
        }
        if (!cells.isEmpty()) v.y = top(level, mx + cells.get(0)[0], mz + cells.get(0)[1]) + 0.1;
        double far = 0;
        for (int[] c : cells) far += Math.hypot(c[0], c[1]);
        // The mean distance of a disk's cells is two thirds of its radius.
        double radius = v.narrow ? NARROW : cells.isEmpty() ? 2.2 : Math.max(2.2, 1.5 * far / cells.size());
        // The same jets as long as the vent is much the same: set anew they would jump about.
        if (v.jets.isEmpty() || Math.abs(radius - v.radius) > 0.25 * Math.max(2, v.radius)) {
            v.radius = radius;
            v.jets = FountainJets.over(cells, radius, key.asLong() * 31 + 7);
        }
        for (int k = 0; k < WAYS; k++) {
            double a = k * 2 * Math.PI / WAYS, high = -1e9, out = 0;
            if (v.narrow) {
                // No crater round it but the open slope: thrown a few blocks aside, on the ground there. The slope above it
                // taken for a rim, its spatter flew tens of blocks up the mountain.
                v.rimOut[k] = v.radius + 4;
                double t = top(level, mx + (int) Math.round(Math.cos(a) * v.rimOut[k]), mz + (int) Math.round(Math.sin(a) * v.rimOut[k]));
                v.rimOver[k] = Double.isNaN(t) ? 0 : Math.max(-4, Math.min(5, t - v.y));
                continue;
            }
            for (int d = 2; d <= RIM; d++) {
                double t = top(level, mx + (int) Math.round(Math.cos(a) * d), mz + (int) Math.round(Math.sin(a) * d));
                if (Double.isNaN(t)) break;
                if (t > high) {
                    high = t;
                    out = d;
                } else if (high > v.y + 1 && t < high - 3) {
                    break;
                }
            }
            boolean rim = high > v.y + 1 && high < v.y + 24;
            // On open ground, or with walls too high to clear, some way round the vent.
            v.rimOut[k] = rim ? out : v.radius + 4;
            v.rimOver[k] = rim ? high - v.y : 0;
        }
    }

    /** The lava joined to the vent's middle, or its floor where there is none: x and z from the middle; the middle's first. */
    private static List<int[]> lake(ClientLevel level, int mx, int mz, double y) {
        int[] first = null;
        boolean lava = true;
        for (int r = 0; r <= 6 && first == null; r++) {
            for (int dx = -r; dx <= r && first == null; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == r && lavaAt(level, mx + dx, mz + dz)) {
                        first = new int[]{dx, dz};
                        break;
                    }
                }
            }
        }
        if (first == null) {
            lava = false;
            first = new int[]{0, 0};
        }
        double level0 = top(level, mx + first[0], mz + first[1]);
        List<int[]> out = new ArrayList<>();
        // Nothing held of it, or the highest thing there is no floor of the vent's (a roof, a cloud of blocks over it).
        if (Double.isNaN(level0) || Math.abs(level0 - y) > 24) return out;
        int most = lava ? LAKE : 4;
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(first);
        seen.add(BlockPos.asLong(first[0], 0, first[1]));
        while (!next.isEmpty()) {
            int[] c = next.poll();
            out.add(c);
            for (int w = 0; w < 4; w++) {
                int nx = c[0] + (w == 0 ? 1 : w == 1 ? -1 : 0), nz = c[1] + (w == 2 ? 1 : w == 3 ? -1 : 0);
                if (nx * nx + nz * nz > most * most || !seen.add(BlockPos.asLong(nx, 0, nz))) continue;
                double t = top(level, mx + nx, mz + nz);
                if (Double.isNaN(t) || Math.abs(t - level0) > 1.6 || lava && !lavaAt(level, mx + nx, mz + nz)) continue;
                next.add(new int[]{nx, nz});
            }
        }
        return out;
    }

    /** The top of the highest block of a column, or not a number where the client does not hold it. */
    private static double top(ClientLevel level, int x, int z) {
        int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        return h <= level.getMinBuildHeight() ? Double.NaN : h;
    }

    private static boolean lavaAt(ClientLevel level, int x, int z) {
        int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (h <= level.getMinBuildHeight()) return false;
        BlockState s = level.getBlockState(new BlockPos(x, h - 1, z));
        return s.getFluidState().is(FluidTags.LAVA) || s.is(ModBlocks.MOLTEN_LAVA.get());
    }
}
