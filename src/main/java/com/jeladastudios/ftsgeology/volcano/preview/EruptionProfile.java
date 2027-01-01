// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * Which great eruption a scene is, and how big and how long: the caldera-forming one (Yellowstone's, the preview's)
 * as {@link CalderaTimeline} lays it out, or a large stratovolcano's Plinian eruption (Vesuvius in 79, St Helens in
 * 1980, Pinatubo in 1991), the same scene made smaller and shorter. One scene, one clock: the Plinian one is drawn
 * and worked by the same code, its distances {@link #space} times the caldera's and its stages {@link #time} times as
 * long, so that nothing of it needs numbers of its own beyond these.
 *
 * <p>A frame of it ({@link #frame}) is the caldera's at the matching moment of its own clock, with the column's
 * height, the umbrella's reach and the ground current's front shrunk by {@link #space}: every place that reads a
 * frame and multiplies by CalderaTimeline's sizes gets the Plinian sizes without knowing it. Its seconds stay real
 * seconds (the bombs fly, the flash and the cloud's billows move in them).</p>
 *
 * <p>Its bombs are the caldera's main blast's, carried over by the scaling that keeps a thrown body's arc the same
 * shape: their places times {@link #space}, their speeds times its square root, their flights as much shorter (the
 * ring vents' own bombs are not thrown, there being no ring). A Plinian eruption has no ring of vents, no caldera
 * floor sinking and no boiling ring, does not reach far villages, and its pressure wave strips leaves, grass and snow
 * near the summit and lays the trees there flat. Like the caldera's it is kept with the world to finish later
 * ({@link #aftermath}): its current runs out far past any player's view, and the land it went over is given its share
 * when it is loaded (CalderaAftermath). Only its scene, after a restart, is taken up again from LiveEruption's own
 * record, not the aftermath's ({@link #resumesFromAftermath}).</p>
 */
public record EruptionProfile(Kind kind, double space, double time, boolean ringVents, boolean collapse, boolean boil,
                              boolean villages, boolean aftermath, double shockFell, double shockStrip, double shockReach,
                              double shockHurt, float veil, double bombShare, double columnBase, double jetTop,
                              double lobeScale, double glowSlack) {

    public enum Kind { CALDERA, PLINIAN, SUMMIT }

    /** Yellowstone's and the preview's: CalderaTimeline's own numbers, unchanged. */
    public static final EruptionProfile CALDERA = new EruptionProfile(Kind.CALDERA, 1, 1, true, true, true, true, true,
            BlastDamage.CALDERA_FELL, BlastDamage.CALDERA_STRIP, BlastDamage.CALDERA_REACH, 1, 1.0f, 1, 0.30, 0, 1, 0.3);

    /**
     * A large stratovolcano's: a third of the caldera's size (a column some 1400 blocks high, an umbrella some 2400
     * across its middle, a current 1900 by 1000), its stages two fifths as long (twelve minutes). Its pressure wave
     * strips the summit's land and fells its trees out to 150 blocks, takes a few leaves out to 350 and hurts a fifth
     * as much; its veil a third as thick; three fifths of the main blast's bombs. Its column rises from the summit's
     * crater as a narrow jet some thirty-five blocks round its foot (the gas-thrust region, a few hundred metres
     * across, as wide as the vent), widening over its first 175 blocks before it climbs as a convecting column; its
     * billows twice as fine in the shader's unit as the caldera's (seen from a few hundred blocks, not kilometres),
     * and the glow of its vent kept to its crater.
     */
    public static final EruptionProfile PLINIAN = new EruptionProfile(Kind.PLINIAN, 0.35, 0.4, false, false, false,
            false, true, 150, 150, 350, 0.2, 0.3f, 0.6, 0.10, 0.5, 2.0, 40.0 / 350);

    /**
     * Whether a scene the server stopped in the middle of is taken up again from the aftermath's record
     * (CalderaAftermath.resume): a caldera's only. That record knows nothing of a Plinian scene's vent drop or its bomb
     * amount and would bring it back as a caldera's, ring, collapse and all; a Plinian one comes back from LiveEruption.
     */
    public boolean resumesFromAftermath() {
        return aftermath && kind == Kind.CALDERA;
    }

    public static EruptionProfile of(Kind kind) {
        return kind == Kind.PLINIAN ? PLINIAN : kind == Kind.SUMMIT ? summit(300) : CALDERA;
    }

    /** A summit column's climb, ticks; when its small umbrella starts to spread and is spread; its radius, a share of UMBRELLA_RADIUS. */
    static final int SUMMIT_CLIMB = 400, SUMMIT_SPREAD_FROM = 240, SUMMIT_SPREAD_BY = 1_400;
    static final double SUMMIT_UMBRELLA = 0.19;
    /** The least column a summit's cloud is sized for, blocks. */
    public static final double SUMMIT_LEAST = 40;

    /**
     * A small volcano's own eruption (EruptionStyle), drawn with the caldera's cloud instead of puffs: only a picture,
     * made on the client for the volcano nearest the viewer and never sent. The same cloud at the size of its column,
     * {@code columnBlocks} high (a unit of the shader a quarter of that): a narrow jet from the crater, a convecting
     * column, a small umbrella the wind draws out; no ring, no current, no pressure wave, no bombs of the scene's own
     * and no veil. It lasts as long as the eruption it is drawn for does ({@link #duration} is no limit).
     */
    public static EruptionProfile summit(double columnBlocks) {
        double high = Math.max(SUMMIT_LEAST, columnBlocks);
        return new EruptionProfile(Kind.SUMMIT, high / CalderaTimeline.COLUMN_HEIGHT, 1, false, false, false, false, false,
                0, 0, 0, 0, 0f, 0, 0.11, 0.35, 2.0, 12.0 / (high / 4));
    }

    private static double ease(double age, double start, double end) {
        double t = Math.max(0, Math.min(1, (age - start) / (end - start)));
        return t * t * (3 - 2 * t);
    }

    /**
     * Seconds more a bomb may fall past its flight back down to its vent's height: a summit's bombs come down on the
     * land below it (some 400 blocks of fall at the most); a caldera's vents are on the land round them.
     */
    public double fallMore() {
        return ringVents ? 0 : Math.sqrt(2 * 400 / CalderaScene.GRAVITY);
    }

    /** The scene's length, game ticks. */
    public int duration() {
        if (kind == Kind.SUMMIT) return Integer.MAX_VALUE / 2;
        return (int) Math.round(CalderaTimeline.DURATION * time);
    }

    /** Ticks from the start to the main blast. */
    public int ignition() {
        return (int) Math.round(CalderaTimeline.IGNITION_TICK * time);
    }

    /** Seconds from the start to the main blast. */
    public double ignitionSeconds() {
        return ignition() / 20.0;
    }

    /**
     * How wide the main column is drawn as the scene starts, as a share of its full width, and at its main blast; and
     * the seconds after the blast it takes to open out to all of it. Only the picture (the cloud, and the bombs' sight
     * of it): the frame the server reads for the current and the burn is not touched.
     */
    public static final double GROW_START = 0.15, GROW_BLAST = 0.45, GROW_OPEN = 4;
    /** Ticks of the caldera's clock the cloud takes to come in at the start, before it is drawn whole. */
    public static final int START_FADE = 60;

    /**
     * How much of its width the main column is drawn with {@code age} ticks into the scene: narrow at the start, a
     * vent clearing (the steam and ash before it, PrecursorPlume, stood some forty-five blocks round at Yellowstone,
     * a sixth of this column), widening as it climbs to the blast, and then opening out to all of it within
     * {@link #GROW_OPEN} seconds. Before, the column had its full width, a wide head on it, from the first frame: a
     * dome some 450 blocks round came up over Yellowstone in a second and a quarter, and the blast added little to it.
     * A small volcano's own (SUMMIT) is drawn as it always was.
     */
    public double columnGrow(double age) {
        if (kind == Kind.SUMMIT) return 1;
        int blast = ignition();
        if (age < blast) return GROW_START + (GROW_BLAST - GROW_START) * ease(age, 0, blast);
        return GROW_BLAST + (1 - GROW_BLAST) * ease(age, blast, blast + GROW_OPEN * 20);
    }

    /**
     * How far the cloud has come in {@code age} ticks into the scene, 0 to 1, on top of the frame's own opacity: over
     * {@link #START_FADE} ticks of the caldera's clock rather than the frame's 25, so its first frame is not a whole
     * column at once. A small volcano's keeps its own.
     */
    public double startFade(double age) {
        if (kind == Kind.SUMMIT) return 1;
        return ease(age / time, 0, START_FADE);
    }

    /**
     * How far off the scene is drawn at all, blocks. A caldera's column stands tens of kilometres high and is seen from
     * anywhere in the world (Tambora's and Pinatubo's from hundreds of kilometres); the lesser ones within their own reach.
     */
    public double sight() {
        if (kind == Kind.CALDERA) return CALDERA_SIGHT;
        // A small volcano's column a few hundred blocks high is still seen a kilometre off, as far as it is told of.
        if (kind == Kind.SUMMIT) return Math.max(SUMMIT_SIGHT, CalderaTimeline.SIGHT * space);
        return CalderaTimeline.SIGHT * space;
    }

    /** How far off a summit's eruption is drawn at least, blocks: a little past the 1024 its news is sent to. */
    public static final double SUMMIT_SIGHT = 1_150;

    /** How far off a caldera's eruption is drawn: farther than anyone plays from it. */
    public static final double CALDERA_SIGHT = 1_000_000;

    /** Blocks in a unit of the cloud's shader (CalderaTimeline's 1000, times {@link #space}). */
    public double unitBlocks() {
        return 1_000 * space;
    }

    /**
     * The scene {@code age} ticks in: the caldera's frame at the same share of its own clock, its column, umbrella and
     * current shrunk to this eruption's size, its seconds real.
     */
    public CalderaTimeline.Frame frame(double age) {
        if (kind == Kind.SUMMIT) {
            // Its own clock: the column climbs in twenty seconds, its cap spreads over the minute after; no flash, no
            // current; the fire in its foot and the glow on the crater steady while it lasts.
            double rise = 0.2 + 0.8 * ease(age, 0, SUMMIT_CLIMB);
            double umbrella = SUMMIT_UMBRELLA * ease(age, SUMMIT_SPREAD_FROM, SUMMIT_SPREAD_BY);
            return new CalderaTimeline.Frame(rise * space, umbrella * space, 0, ease(age, 0, 30), 0, 0.55, 0.35,
                    age / 20, age / 20, 1, 0);
        }
        CalderaTimeline.Frame f = CalderaTimeline.at(age / time);
        if (time == 1 && space == 1) return f;
        return new CalderaTimeline.Frame(f.rise() * space, f.umbrella() * space, f.front() * space, f.opacity(),
                f.flash(), f.fire(), f.terrainGlow(), f.blastSeconds() * time, f.ageSeconds() * time, f.columnLeft(),
                f.currentLeft());
    }

    /**
     * One of the caldera's bombs ({@code b}, its main blast at {@code ignition} seconds) carried over to this eruption:
     * thrown the same share into its own clock, from {@link #space} times as far out, its speeds times the square root of
     * that, so that it flies the same arc scaled down and comes down in as much shorter a time.
     */
    public CalderaScene.Bomb carried(CalderaScene.Bomb b, double ignition) {
        double fast = Math.sqrt(space);
        return new CalderaScene.Bomb(ignitionSeconds() + (b.start() - ignition) * time, b.x() * space, b.z() * space,
                b.vx() * fast, b.vy() * fast, b.vz() * fast, b.size(), b.drop() * space);
    }
}
