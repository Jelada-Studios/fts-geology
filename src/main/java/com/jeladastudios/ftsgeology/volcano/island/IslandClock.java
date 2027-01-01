// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

/**
 * The stages of an island's birth and what moves it from one to the next (round 409), pure. The clock counts blocks,
 * not minutes: each tick adds the eruption's rate to what ought to be laid ({@code due}), the crest is what so much rock
 * makes ({@link IslandBudget#crest}), and a stage ends when the crest has reached its height. While the writing lies
 * behind, the clock waits for it, so a slow server grows the same island later and never a different one.
 *
 * <p>The heights are the science's: at a hundred metres of water (ten blocks) the weight of the sea no longer holds the
 * steam down and quiet pillow lava turns to blasts; at the surface the black jets stand free and lay a ring of tephra;
 * once the ring shuts the sea out of the vent, lava can come up dry and armour it.</p>
 */
public final class IslandClock {

    private IslandClock() {}

    /** The stages, in the order they come. */
    public enum Stage {
        /** Small quakes; nothing is laid. */
        TREMOR,
        /** Pillow lava heaps up on the floor, unseen from above. */
        MOUND,
        /** Blasts under the face: bubbles, domes of water, stained sea, the first short jets. */
        SHOAL,
        /** The horseshoe ring grows under black jets and white steam. */
        RING,
        /** The breach fills and the jets fail. */
        CLOSING,
        /** Lava in the crater, down through the gap and out over its own rubble into the sea. */
        LAVA,
        /** Steam, cooling. */
        QUIET,
        /** Done: the sea eats at it. */
        OLD;

        public boolean building() {
            return this == MOUND || this == SHOAL || this == RING || this == CLOSING;
        }
    }

    /** A breach still open after so many times the closing's length is not going to shut. */
    static final double WORN_OUT = 5;

    /** What becomes of a birth. */
    public enum Fate {
        /** It never reaches the sea's face: stained water over a shoal, as most such eruptions end. */
        SHOAL(-3),
        /** A low ring with no lava on it: the waves take it back within a year or two, as Surtsey's two sisters went. */
        ISLET(6),
        /** An island that lasts. */
        ISLE(1000);

        /** The crest at which the eruption gives out, blocks over the sea. */
        public final double ends;

        Fate(double ends) {
            this.ends = ends;
        }

        /** The fate a dice of 0 to 1 draws. */
        public static Fate drawn(double dice) {
            return dice < 0.25 ? SHOAL : dice < 0.60 ? ISLET : ISLE;
        }
    }

    /** The crest at which pillow lava turns to blasts, and the one at which the island breaks the sea's face. */
    public static final double BLASTS = -10, FACE = 0;
    /** Lengths at speed 1 when the whole birth takes two hours, ticks: the tremor, the building, the closing, the quiet. */
    public static final int TREMOR = 4 * 1200, BUILD = 70 * 1200, CLOSE = 4 * 1200, QUIET = 3 * 24000;
    /** The whole birth's hours the lengths above are for. */
    public static final double HOURS = 2.0;
    /** The ring must stand shut this long before the lava comes, ticks. */
    public static final int SHUT_FOR = 1200;
    /** The share of the rate laid while the pillow mound grows. */
    public static final double MOUND_SHARE = 0.5;

    /** Where an island stands. */
    public static final class State {
        public Stage stage = Stage.TREMOR;
        /** Ticks in the stage, at the birth's own pace. */
        public double ticks;
        /** Blocks that ought to be laid by now. */
        public double due;
        public double crest, open = 1;
        /** Ticks of the shoal and the ring gone by at the birth's own pace, where it comes in bursts ({@link IslandPulse}). */
        public double beat;

        /** Goes to a stage, its ticks at nothing. */
        public void go(Stage next) {
            stage = next;
            ticks = 0;
        }
    }

    /** What the world says: whether everything is loaded and seen, whether the writing keeps up, the ring's lowest edge, its lava done, its fate. */
    public record Facts(boolean ready, boolean behind, double rim, boolean lavaSpent, Fate fate, boolean bursts) {
        public Facts(boolean ready, boolean behind, double rim, boolean lavaSpent, Fate fate) {
            this(ready, behind, rim, lavaSpent, fate, false);
        }
    }

    /** How strong the eruption is just now by an even growth's 1 (round 423): only the shoal and the ring come in bursts. */
    public static double strength(State s, long seed, boolean bursts) {
        return bursts && (s.stage == Stage.SHOAL || s.stage == Stage.RING) ? IslandPulse.strength(seed, s.beat) : 1;
    }

    /** Blocks a tick at speed 1. */
    public static double rate(IslandBudget b, double hours) {
        return b.all() / (Math.max(0.01, hours) / HOURS * BUILD);
    }

    /**
     * One tick of the birth at {@code speed}. Returns whether the stage changed. The lava's own length is the lava's
     * ({@link Facts#lavaSpent}); an island is never sent back a stage here.
     */
    public static boolean tick(State s, IslandShape.Plan p, IslandBudget b, double hours, double speed, Facts f) {
        double pace = speed / (Math.max(0.01, hours) / HOURS);
        switch (s.stage) {
            case TREMOR -> {
                s.ticks += pace;
                s.crest = b.crest(0);
                if (s.ticks >= TREMOR && f.ready) {
                    s.go(Stage.MOUND);
                    return true;
                }
            }
            case MOUND, SHOAL, RING -> {
                if (f.behind) return false;
                s.ticks += pace;
                s.due = Math.min(b.all(), s.due + rate(b, hours) * speed * (s.stage == Stage.MOUND ? MOUND_SHARE : strength(s, p.seed(), f.bursts)));
                if (s.stage != Stage.MOUND) s.beat += pace;
                s.crest = b.crest(s.due);
                if (s.crest >= f.fate.ends) {
                    s.go(Stage.QUIET);
                    return true;
                }
                Stage next = s.stage == Stage.MOUND ? Stage.SHOAL : s.stage == Stage.SHOAL ? Stage.RING : Stage.CLOSING;
                double ends = s.stage == Stage.MOUND ? BLASTS : s.stage == Stage.SHOAL ? FACE : p.end() - 1e-6;
                if (s.crest >= ends) {
                    s.go(next);
                    return true;
                }
            }
            case CLOSING -> {
                if (f.behind) return false;
                s.ticks += pace;
                double t = Math.min(1, s.ticks / CLOSE);
                s.open = 1 - t;
                if (t >= 1 && f.rim >= 2 && s.ticks >= CLOSE + SHUT_FOR) {
                    s.go(Stage.LAVA);
                    return true;
                }
                // Something stands in the breach that is not built over, a hut or a moored boat: the sea keeps coming in, the
                // blasts wear themselves out and the island ends without lava, as many do.
                if (s.ticks >= WORN_OUT * CLOSE) {
                    s.go(Stage.QUIET);
                    return true;
                }
            }
            case LAVA -> {
                s.ticks += pace;
                if (f.lavaSpent) {
                    s.go(Stage.QUIET);
                    return true;
                }
            }
            case QUIET -> {
                s.ticks += Math.max(1, pace);
                if (s.ticks >= QUIET) {
                    s.go(Stage.OLD);
                    return true;
                }
            }
            case OLD -> {
            }
        }
        return false;
    }
}
