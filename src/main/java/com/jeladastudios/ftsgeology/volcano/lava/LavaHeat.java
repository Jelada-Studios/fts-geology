// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

/**
 * The pure rules of what a lava flow does to what it touches (round 341, plan step 6, interactions design sections 4.2,
 * 7.2 and 11): how hot a molten column's side is, how long the wood beside it takes to light, how many fires a flow may
 * light a second, and how often one stretch of shore may steam. No world, no Minecraft: the server's {@code LavaTouch}
 * asks these and does the reading and the writing.
 *
 * <h2>Heat and ignition</h2>
 * The radiant flux off lava is {@code e sigma T^4}: about 190 kW/m2 off open, incandescent lava (1150 C), 40 off a
 * moving crust still glowing in its cracks (600 to 800 C), 7.5 off dark crust minutes old (300 to 400 C). A thick solid
 * like a log or a plank wall lights after {@code t = (pi / 4) k rho c ((T_ig - T0) / q)^2}, with wood's {@code k rho c}
 * about 0.2 (kW/m2 K)^2 s and {@code T_ig - T0} about 330 K: {@code 17000 / q^2} seconds. Thin fuel (leaves, straw)
 * lights in a quarter of that. The time is the model's: at the 72 clock a log touching a crusted front (11 s) lights
 * within a game tick or two, one beside dark crust (5 minutes) in about four game seconds.
 */
public final class LavaHeat {

    private LavaHeat() {
    }

    /** Stages of a molten column as written: open, crusted, hot (thick) crust. */
    public static final int OPEN = 0, CRUSTED = 1, HOT = 2;

    /** Radiant flux off a molten column's side at its stage, kW/m2. */
    public static double flux(int stage) {
        return stage == OPEN ? 190.0 : stage == CRUSTED ? 40.0 : 7.5;
    }

    /** Model seconds until wood at a flux lights; thin fuel in a quarter of the time. */
    public static double ignitionSeconds(double q, boolean thin) {
        double t = 17000.0 / (q * q);
        return thin ? t / 4.0 : t;
    }

    /**
     * Game ticks until a burnable block beside a molten column of this stage lights, with {@code jitter} in [0, 1)
     * adding up to 30 % (design 4.2); at least one tick.
     *
     * @param modelPerGameSecond the flow's clock: model seconds a game second
     */
    public static long ignitionTicks(int stage, boolean thin, double modelPerGameSecond, double jitter) {
        double s = ignitionSeconds(flux(stage), thin) * (1.0 + 0.3 * jitter);
        return Math.max(1L, (long) Math.ceil(s / Math.max(1e-9, modelPerGameSecond) * 20.0));
    }

    /** Game ticks between two layers of one snow block melting beside lava (design 7.2: one every half second). */
    public static final int SNOW_LAYER_TICKS = 10;

    /**
     * Whether a snow block or powder snow beside a molten column melts (round 385): snow lying on a ground the model
     * has read, as before ({@code overGround}, at the lava's levels); and now also snow that is the ground itself, the
     * relief world's snowy mountains, where its top is open to the air (or to snow layers), at the lava's own levels:
     * a snowy riser beside the flow. Snow with more snow or rock over it stays, and so does the snowfield level with
     * the lava's ground beside it (no moat is melted round a flow): the lava's heat melts a riser from its open top
     * down, never hollows it out.
     */
    public static boolean snowMelts(int level, boolean overGround, boolean exposed) {
        if (level < 0) return false;
        return overGround || exposed;
    }

    /** The most blocks a snow ground melts down beside the lava under the lava's own foot: none. */
    public static final int SNOW_DEPTH = 0;

    /**
     * Whether, a snow block beside the lava having melted away at height {@code y}, the snow block under it melts on
     * (round 385): the ground's snow goes down layer by layer while it stands no lower than {@link #SNOW_DEPTH} under
     * the first lava block of the column beside it ({@code lavaFoot}), so that a snowy riser by a flow is melted down to
     * the lava's own foot and no hole is dug further.
     */
    public static boolean snowMeltsOn(int y, int lavaFoot) {
        return y - 1 >= lavaFoot - SNOW_DEPTH;
    }

    /** Layers left of a snow block after one melts: 8 for a full block, 0 for gone. */
    public static int snowAfter(int layers) {
        return Math.max(0, Math.min(8, layers) - 1);
    }

    /**
     * A plant beside a molten column goes after 1 to 3 seconds (design 4.3), {@code jitter} in [0, 1); one touching
     * open lava at the short end.
     */
    public static long plantTicks(int stage, double jitter) {
        double s = stage == OPEN ? 1.0 + jitter : 1.0 + 2.0 * jitter;
        return Math.max(1L, Math.round(s * 20.0));
    }

    /**
     * Ignitions a flow may make: a bucket of {@code perSecond} that fills again by one every {@code 20 / perSecond}
     * ticks, so a forest edge lights a few trees a second, never a wall of fire at once.
     */
    public static final class Tokens {
        private final int perSecond;
        private double have;
        private long last = Long.MIN_VALUE;

        public Tokens(int perSecond) {
            this.perSecond = Math.max(1, perSecond);
            this.have = this.perSecond;
        }

        private void fill(long tick) {
            if (last != Long.MIN_VALUE && tick > last) have = Math.min(perSecond, have + (tick - last) * perSecond / 20.0);
            last = tick;
        }

        /** Whether one may be spent at this game tick, spending it if so. */
        public boolean take(long tick) {
            fill(tick);
            if (have < 1.0) return false;
            have -= 1.0;
            return true;
        }

        /** Whether one could be spent now, without spending it. */
        public boolean any(long tick) {
            fill(tick);
            return have >= 1.0;
        }
    }

    /** Columns on a side of one contact zone (design 3.4, item 2). */
    public static final int ZONE = 8;

    /** The contact zone a column is in. */
    public static long zone(int x, int z) {
        return ((long) Math.floorDiv(x, ZONE) << 32) | (Math.floorDiv(z, ZONE) & 0xFFFFFFFFL);
    }

    /**
     * Steam puffs by zone: one zone may puff at most once every {@code gap} game ticks, however many of its columns
     * touch water, so a long shore steams along its length without one packet per column.
     */
    public static final class Puffs {
        private final int gap;
        private final Long2LongOpenHashMap last = new Long2LongOpenHashMap();

        public Puffs(int gap) {
            this.gap = gap;
            last.defaultReturnValue(Long.MIN_VALUE / 2);
        }

        /** Whether the zone may puff at this tick, noting it if so. */
        public boolean due(long zone, long tick) {
            if (tick - last.get(zone) < gap) return false;
            last.put(zone, tick);
            return true;
        }

        public int zones() {
            return last.size();
        }
    }

    /**
     * Whether feet at {@code feetY} stand on the top of a crust layer of {@code layers} eighths whose cell starts at
     * {@code cellY} (round 399, Y3): on it or a hair above, not lower in the cell (beside it on lower ground). The game
     * hands its hot floor to the block under a layer less than a fifth of a block high, so the molten block's crust
     * burns whoever stands on its top from inside its cell as well.
     */
    public static boolean standsOnTop(double feetY, int cellY, int layers) {
        double top = cellY + layers / 8.0;
        return feetY >= top - 0.01 && feetY <= top + 0.05;
    }
}
