package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.ArrayList;
import java.util.List;

/**
 * Where things are in one caldera preview, from its seed: the vents along the ring fracture (the shader draws their
 * columns, the client their bombs from the same places) and the volcanic bombs thrown out, each on its own arc.
 * Blocks, from the main vent at the ground. Pure arithmetic, the same on every client.
 */
public final class CalderaScene {

    /**
     * The vents that open along the ring fracture. As in a caldera-forming eruption, they come after the opening
     * Plinian column, one after another as the roof begins to founder in the main blast: a single column first, the
     * ring of them later.
     */
    public static final int VENTS = 4;
    /** The ring fracture's radius, blocks. */
    public static final double RING = 900;
    /** Seconds after the main blast the first ring vent opens, and between one vent and the next. */
    public static final double FIRST_VENT = 20.0, VENT_GAP = 12.0;
    /** Gravity on a bomb, blocks a second squared: the relief scale's ten metres a block, slowed for the eye. */
    public static final double GRAVITY = 30;
    /** Seconds of smoke trail behind a bomb. */
    public static final double TRAIL = 10;

    private CalderaScene() {}

    /** A vent's place, {x, z} blocks from the main vent: round the ring, a little in and out, the ring squashed north-south. */
    public static double[] vent(long seed, int i) {
        return vent(seed, i, 1, 0);
    }

    /**
     * The same on a ring {@code scale} times the preview's own and turned by {@code turn} radians (Yellowstone's own
     * caldera's: its long side along the caldera's, as {@code ReliefYellowstone}'s frame turns it).
     */
    public static double[] vent(long seed, int i, double scale, double turn) {
        double a = turn(seed) + i * 1.571 + 0.7 * (SeedHash.rand01(SeedHash.hash(seed, i, 1, 0x7E17L)) - 0.5);
        double r = RING * scale * (0.75 + 0.4 * SeedHash.rand01(SeedHash.hash(seed, i, 2, 0x7E17L)));
        double u = Math.cos(a) * r, v = Math.sin(a) * r * 0.7;
        double c = Math.cos(turn), n = Math.sin(turn);
        return new double[]{u * c + v * n, -u * n + v * c};
    }

    private static double turn(long seed) {
        return SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x7A17L)) * Math.PI * 2;
    }

    /** Seconds after the start vent i opens (the shader's ventAge counts the same, from the main blast). */
    public static double ventOpens(int i) {
        return CalderaTimeline.IGNITION_TICK / 20.0 + FIRST_VENT + i * VENT_GAP;
    }

    /**
     * One bomb: thrown at {@code start} seconds after the scene's start from x, z (blocks, at the ground), at vx, vy,
     * vz blocks a second; {@code size} 0 to 1, from a lump the size of a fist to one the size of a house, for its
     * trail and the crater it blows. {@code drop}: the height it comes down at over the one it was thrown from, blocks
     * (0 for all but the bombs marked by hand, {@link #aimed}).
     */
    public record Bomb(double start, double x, double z, double vx, double vy, double vz, double size, double drop) {
        /** One that comes down at the height it was thrown from. */
        public Bomb(double start, double x, double z, double vx, double vy, double vz, double size) {
            this(start, x, z, vx, vy, vz, size, 0);
        }

        /** Seconds in the air: till it is down at its {@code drop} again on its way down. */
        public double flight() {
            if (drop == 0) return 2 * vy / GRAVITY;
            return (vy + Math.sqrt(Math.max(0, vy * vy - 2 * GRAVITY * drop))) / GRAVITY;
        }

        /** Where it is {@code t} seconds after it was thrown, {x, y, z} blocks. */
        public double[] at(double t) {
            return new double[]{x + vx * t, vy * t - GRAVITY * t * t / 2, z + vz * t};
        }
    }

    /**
     * The bombs: a few from each vent at each of its bursts until the main blast and a while after, and a great
     * many from round the main vent in the blast's first half minute, thrown far.
     *
     * @param ignition seconds after the start of the main blast
     */
    public static List<Bomb> bombs(long seed, double ignition) {
        return bombs(seed, ignition, 1, 0);
    }

    /** The same from the vents of a scaled, turned ring ({@link #vent(long, int, double, double)}). */
    public static List<Bomb> bombs(long seed, double ignition, double scale, double turn) {
        return bombs(seed, ignition, scale, turn, 1);
    }

    /**
     * The same, {@code amount} times as many (calderaBombAmount): 1 the eruption's own, 2 twice as many from each vent's
     * bursts, in the main blast and after. The first of them are the same bombs as at 1, more come after them.
     */
    public static List<Bomb> bombs(long seed, double ignition, double scale, double turn, double amount) {
        List<Bomb> out = new ArrayList<>();
        long n = 0;
        for (int i = 0; i < VENTS; i++) {
            double[] v = vent(seed, i, scale, turn);
            // A burst about every three seconds, as the shader's fire bursts in the vent's column.
            for (double t = ventOpens(i) + 1.5; t < ignition + 120; t += 2.86) {
                int count = 1 + (int) (SeedHash.rand01(SeedHash.hash(seed, i, (int) (t * 10), 0xB0B1L)) * 2);
                count = times(count, amount, SeedHash.hash(seed, i, (int) (t * 10), 0xB0B5L));
                for (int k = 0; k < count; k++) out.add(thrown(seed, n++, t, v[0], v[1], 12, 40, 70, 150, 0.15, 0.55));
            }
        }
        int main = times(70, amount, seed), after = times(90, amount, ~seed);
        for (int k = 0; k < main; k++) {
            double t = ignition + 25 * Math.pow(SeedHash.rand01(SeedHash.hash(seed, k, 3, 0xB0B2L)), 1.6);
            double a = SeedHash.rand01(SeedHash.hash(seed, k, 4, 0xB0B2L)) * Math.PI * 2;
            double r = 300 * Math.sqrt(SeedHash.rand01(SeedHash.hash(seed, k, 5, 0xB0B2L)));
            out.add(flung(seed, n++, t, Math.cos(a) * r, Math.sin(a) * r, 1.0, 0.35, 1.0));
        }
        // And on, fewer, while the column stands: about one a second for the next four minutes.
        for (int k = 0; k < after; k++) {
            double t = ignition + 25 + 240 * SeedHash.rand01(SeedHash.hash(seed, k, 6, 0xB0B4L));
            double a = SeedHash.rand01(SeedHash.hash(seed, k, 7, 0xB0B4L)) * Math.PI * 2;
            double r = 300 * Math.sqrt(SeedHash.rand01(SeedHash.hash(seed, k, 8, 0xB0B4L)));
            out.add(flung(seed, n++, t, Math.cos(a) * r, Math.sin(a) * r, 0.85, 0.2, 0.8));
        }
        return out;
    }

    /**
     * The eruption's bombs ({@link #bombs(long, double, double, double, double)}) and after them those marked by hand
     * for it, as the server strikes them and the clients draw them.
     */
    public static List<Bomb> bombs(com.jeladastudios.ftsgeology.network.CalderaPreviewPacket scene) {
        EruptionProfile p = scene.profile();
        double ignition = p.ignitionSeconds();
        List<Bomb> out = p.ringVents()
                ? bombs(scene.seed(), ignition, scene.ringScale(), scene.turn(), scene.bombAmount())
                : plinian(scene.seed(), ignition, scene.bombAmount(), false);
        for (var m : scene.marks()) {
            if (!markInScene(p, m)) continue;
            // Aimed from where the vent stands when it is thrown (down in a blown summit's bowl after the main blast):
            // its height worked out from where it would leave, twice over, so it comes down on its mark.
            double rise = m.y() - scene.origin().getY();
            Bomb b = aimed(m.x() - scene.origin().getX(), rise, m.z() - scene.origin().getZ(),
                    ignition + m.seconds(), m.size(), scene.seed(), scene.ringScale(), scene.turn(), ignition, p.ringVents());
            for (int k = 0; k < 2 && scene.ventDrop() > 0; k++) {
                b = aimed(m.x() - scene.origin().getX(), rise + scene.ventDropAt(b.start() - ignition),
                        m.z() - scene.origin().getZ(), ignition + m.seconds(), m.size(), scene.seed(), scene.ringScale(),
                        scene.turn(), ignition, p.ringVents());
            }
            out.add(b);
        }
        return out;
    }

    /** Whether a mark comes down before the scene ends (one marked for later than a short scene runs is left out). */
    public static boolean markInScene(EruptionProfile p, com.jeladastudios.ftsgeology.network.CalderaPreviewPacket.Mark m) {
        return p.ignitionSeconds() + m.seconds() <= p.duration() / 20.0 - 1;
    }

    /**
     * A bomb marked by hand: to come down at x, y, z (blocks from the main vent, y over its ground) at {@code land}
     * seconds after the scene's start. Thrown from the nearest vent open by the moment it has to leave (the main vent
     * from the main blast on, each of the ring's from its opening), steeply, sixty degrees up or more if it has to
     * clear a rise; if none is open in time, from the main vent at the main blast, coming down as soon after as it can.
     *
     * @param ignition seconds from the scene's start to the main blast
     */
    public static Bomb aimed(double x, double y, double z, double land, double size, long seed, double scale, double turn,
                             double ignition) {
        return aimed(x, y, z, land, size, seed, scale, turn, ignition, true);
    }

    /** The same, from the main vent alone when there is no ring of vents ({@code ring} false: a Plinian eruption's). */
    public static Bomb aimed(double x, double y, double z, double land, double size, long seed, double scale, double turn,
                             double ignition, boolean ring) {
        Bomb best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = -1; i < (ring ? VENTS : 0); i++) {
            double[] v = i < 0 ? new double[]{0, 0} : vent(seed, i, scale, turn);
            double opens = i < 0 ? ignition : ventOpens(i);
            double d = Math.hypot(x - v[0], z - v[1]);
            Bomb b = arc(v[0], v[1], x, y, z, land, size);
            if (b.start() >= opens && d < bestDistance) {
                best = b;
                bestDistance = d;
            }
        }
        if (best != null) return best;
        Bomb late = arc(0, 0, x, y, z, 0, size);
        return arc(0, 0, x, y, z, ignition + late.flight(), size);
    }

    /** The arc from sx, sz (at the ground of the main vent) to x, y, z coming down at {@code land} seconds. */
    static Bomb arc(double sx, double sz, double x, double y, double z, double land, double size) {
        double dx = x - sx, dz = z - sz, d = Math.hypot(dx, dz);
        if (d < 1e-3) {
            double up = Math.sqrt(2 * GRAVITY * Math.max(0, y)) + 60;
            Bomb b = new Bomb(0, sx, sz, 0, up, 0, size, y);
            return new Bomb(land - b.flight(), sx, sz, 0, up, 0, size, y);
        }
        // Steep enough that it comes down on it, not up past it, and is over it half way (where the strikes are first
        // looked for): past three times its rise over the distance.
        double tan = Math.max(Math.tan(Math.toRadians(60)), 3 * y / d + 0.5);
        double side = Math.sqrt(GRAVITY * d * d / (2 * (d * tan - y)));
        double time = d / side;
        return new Bomb(land - time, sx, sz, dx / d * side, side * tan, dz / d * side, size, y);
    }

    /**
     * A shower bomb this big or bigger trails smoke as the real ones do; the rest are sparks and lumps with a short
     * glowing streak. About the largest fifth of the shower ({@link #showerSize}).
     */
    public static final double SMOKY = 0.43;

    /**
     * The look of the eruption's bombs, for the eye only: some three and a half times as many as {@link #bombs}, from
     * the same seed and thrown over the same stretches of the scene (the vents' bursts from their opening till two
     * minutes after the main blast, a dense spray in the blast's first half minute, then fewer for four minutes), but
     * none of them is anything on the server. No crater, no fire, no sound of its own: the client draws its glow and
     * its streak, and where it comes down a little dust. The real bombs, the ones that strike, are all among
     * {@link #bombs} and stay as they are.
     *
     * <p>Their sizes go by a power law ({@link #showerSize}): a great many sparks and fist-sized lumps, fewer as big as
     * a cart, and only the largest fifth or so ({@link #SMOKY}) with the full smoke trail.</p>
     *
     * @param ignition seconds after the start of the main blast
     */
    public static List<Bomb> shower(long seed, double ignition) {
        return shower(seed, ignition, 1, 0);
    }

    /** The same from the vents of a scaled, turned ring. */
    public static List<Bomb> shower(long seed, double ignition, double scale, double turn) {
        return shower(seed, ignition, scale, turn, 1);
    }

    /** The shower of a scene, as {@link #bombs(com.jeladastudios.ftsgeology.network.CalderaPreviewPacket)} its bombs. */
    public static List<Bomb> shower(com.jeladastudios.ftsgeology.network.CalderaPreviewPacket scene) {
        EruptionProfile p = scene.profile();
        if (p.ringVents()) {
            return shower(scene.seed(), p.ignitionSeconds(), scene.ringScale(), scene.turn(), scene.bombAmount());
        }
        return plinian(scene.seed(), p.ignitionSeconds(), scene.bombAmount(), true);
    }

    /**
     * A Plinian eruption's bombs, its own (not the caldera's carried over): a stratovolcano's summit vent throws for as
     * long as its column stands, not in one burst. Three stages, from the main blast at {@code ignition} seconds:
     * <ul>
     *   <li>the opening blast, its first fifteen seconds: the plug of the vent and the dome over it torn apart, some
     *   250 bombs, big ones among them, far and not so steep, 250 to 1200 blocks out;</li>
     *   <li>the column, from then for some six minutes, 300 in all: three fifths of them waning, blocks of the conduit's
     *   wall and clots of the magma thrown out of the jet's foot, two a second at first, a third of one at the end, 120
     *   to 600 blocks out; two fifths in volleys every 20 to 40 seconds to the column's end, each a few seconds of
     *   bombs thrown low and far, 400 to 1200 blocks out (round 258: after the opening blast every bomb used to come
     *   down within 600 blocks, so somebody running from the mountain was out of their reach in a minute);</li>
     *   <li>its collapses, as the column falls back into the currents running down the mountain: five bursts of 20
     *   between half a minute and two and a half minutes in, lower and wider, 200 to 700 blocks out.</li>
     * </ul>
     * {@code shower}: the bombs for the eye only (as {@link #shower}), three and a half times as many, of the shower's
     * sizes. {@code amount} times as many of each (plinianBombAmount). Thrown from the vent (0, 0); a summit's bombs
     * fall on past its height (EruptionProfile.fallMore).
     */
    static List<Bomb> plinian(long seed, double ignition, double amount, boolean shower) {
        List<Bomb> out = new ArrayList<>();
        long s = shower ? SeedHash.hash(seed, 0, 0, 0x91A1A5L) : SeedHash.hash(seed, 0, 0, 0x91A1A7L);
        double many = shower ? 3.5 : 1;
        long n = 0;
        // The opening blast.
        int opening = times((int) Math.round(250 * many), amount, s);
        for (int k = 0; k < opening; k++, n++) {
            double t = ignition + 15 * Math.pow(roll(s, n, 1), 1.8);
            out.add(thrownTo(s, n, t, 250 + 950 * Math.pow(roll(s, n, 2), 1.4), 42, 65,
                    shower ? showerSize(roll(s, n, 3)) : 0.3 + 0.7 * roll(s, n, 3)));
        }
        // The column, waning: its times spread as its rate falls (more of them early).
        int column = times((int) Math.round(300 * many), amount, ~s);
        int far = (int) Math.round(column * FAR_SHARE);
        for (int k = 0; k < column - far; k++, n++) {
            double t = ignition + 15 + 345 * (1 - Math.sqrt(1 - roll(s, n, 1)));
            out.add(thrownTo(s, n, t, 120 + 480 * roll(s, n, 2), 45, 70,
                    shower ? showerSize(roll(s, n, 3)) : 0.15 + 0.45 * roll(s, n, 3)));
        }
        // Its far volleys, to the column's end: the bombs shared out over them evenly, so the last volleys have theirs
        // however few bombs there are (plinianBombAmount turned far down).
        List<Double> volleys = new ArrayList<>();
        for (double at = ignition + 30; at < ignition + 345; at += 20 + 20 * roll(s, volleys.size(), 7)) volleys.add(at);
        for (int k = 0; k < far; k++, n++) {
            double t = volleys.get((int) ((long) k * volleys.size() / far)) + 3 * roll(s, n, 1);
            out.add(thrownTo(s, n, t, 400 + 800 * Math.pow(roll(s, n, 2), 1.2), 36, 52,
                    shower ? showerSize(roll(s, n, 3)) : 0.25 + 0.55 * roll(s, n, 3)));
        }
        // The collapses.
        int each = times((int) Math.round(20 * many), amount, s ^ 0x5EL);
        for (int pulse = 0; pulse < 5; pulse++) {
            double at = ignition + 30 + 30 * pulse + 6 * roll(s, pulse, 4);
            for (int k = 0; k < each; k++, n++) {
                double t = at + 4 * roll(s, n, 1);
                out.add(thrownTo(s, n, t, 200 + 500 * roll(s, n, 2), 38, 55,
                        shower ? showerSize(roll(s, n, 3)) : 0.3 + 0.5 * roll(s, n, 3)));
            }
        }
        return out;
    }

    /** The share of a Plinian column's bombs thrown far, in volleys ({@link #plinian}). */
    static final double FAR_SHARE = 0.4;

    private static double roll(long s, long n, int k) {
        return SeedHash.rand01(SeedHash.hash(s, (int) n, k, 0x91A1A9L));
    }

    /**
     * A bomb thrown at {@code t} from the vent to land {@code range} blocks off (at the vent's height) in a direction of
     * its own, {@code low} to {@code high} degrees up.
     */
    private static Bomb thrownTo(long s, long n, double t, double range, double low, double high, double size) {
        double a = roll(s, n, 5) * Math.PI * 2;
        double tan = Math.tan(Math.toRadians(low + (high - low) * roll(s, n, 6)));
        double side = Math.sqrt(range * GRAVITY / (2 * tan)), up = side * tan;
        return new Bomb(t, 0, 0, Math.cos(a) * side, up, Math.sin(a) * side, size);
    }

    /**
     * The caldera's bombs of its main vent (thrown from within its main blast's spread; the ring vents', from out on
     * the ring, left out) carried over to an eruption of another size (EruptionProfile.carried), the profile's share of
     * them.
     */
    static List<Bomb> carried(List<Bomb> caldera, EruptionProfile p, long seed) {
        List<Bomb> out = new ArrayList<>();
        double ignition = CalderaTimeline.IGNITION_TICK / 20.0;
        for (int i = 0; i < caldera.size(); i++) {
            Bomb b = caldera.get(i);
            if (Math.hypot(b.x(), b.z()) > MAIN_SPREAD) continue;
            if (SeedHash.rand01(SeedHash.hash(seed, i, 9, 0xCA77EDL)) >= p.bombShare()) continue;
            out.add(p.carried(b, ignition));
        }
        return out;
    }

    /** How far from the main vent the main blast's bombs leave, at most, blocks (the ring's vents are farther out). */
    static final double MAIN_SPREAD = 330;

    /** The same, {@code amount} times as many, as {@link #bombs(long, double, double, double, double)}. */
    public static List<Bomb> shower(long seed, double ignition, double scale, double turn, double amount) {
        List<Bomb> out = new ArrayList<>();
        // Its own rolls: a shower bomb is never one of the real ones drawn twice.
        long s = SeedHash.hash(seed, 0, 0, 0x5B0E7A1L);
        long n = 0;
        for (int i = 0; i < VENTS; i++) {
            double[] v = vent(seed, i, scale, turn);
            // The same bursts as the real ones from this vent, three to seven to each.
            for (double t = ventOpens(i) + 1.5; t < ignition + 120; t += 2.86) {
                int count = 3 + (int) (SeedHash.rand01(SeedHash.hash(s, i, (int) (t * 10), 0xC0B1L)) * 5);
                count = times(count, amount, SeedHash.hash(s, i, (int) (t * 10), 0xC0B5L));
                for (int k = 0; k < count; k++) {
                    // Spread a little over the burst's second, not all in the one tick.
                    double at = t + 0.8 * SeedHash.rand01(SeedHash.hash(s, (int) n, 11, 0xC0B3L));
                    out.add(tossed(s, n++, at, v[0], v[1], 8, 55, 50, 160));
                }
            }
        }
        int spray = times(320, amount, s), later = times(300, amount, ~s);
        for (int k = 0; k < spray; k++) {
            double t = ignition + 28 * Math.pow(SeedHash.rand01(SeedHash.hash(s, k, 3, 0xC0B2L)), 1.6);
            double a = SeedHash.rand01(SeedHash.hash(s, k, 4, 0xC0B2L)) * Math.PI * 2;
            double r = 320 * Math.sqrt(SeedHash.rand01(SeedHash.hash(s, k, 5, 0xC0B2L)));
            out.add(sprayed(s, n++, t, Math.cos(a) * r, Math.sin(a) * r, 0.55, 1.05));
        }
        for (int k = 0; k < later; k++) {
            double t = ignition + 25 + 240 * SeedHash.rand01(SeedHash.hash(s, k, 6, 0xC0B4L));
            double a = SeedHash.rand01(SeedHash.hash(s, k, 7, 0xC0B4L)) * Math.PI * 2;
            double r = 300 * Math.sqrt(SeedHash.rand01(SeedHash.hash(s, k, 8, 0xC0B4L)));
            out.add(sprayed(s, n++, t, Math.cos(a) * r, Math.sin(a) * r, 0.45, 0.9));
        }
        return out;
    }

    /**
     * {@code n} times {@code amount}, rounded up or down by a roll from {@code hash} as the fraction says, so that on
     * the whole it comes to that many; exactly {@code n} at an amount of 1.
     */
    static int times(int n, double amount, long hash) {
        if (amount == 1) return n;
        double want = Math.max(0, n * amount);
        int whole = (int) want;
        return whole + (SeedHash.rand01(SeedHash.hash(hash, n, whole, 0xA70BL)) < want - whole ? 1 : 0);
    }

    /**
     * A shower bomb's size, 0 to 1, from a roll {@code u} of 0 to 1: {@code 0.04 + 0.76 u^3}, so that its density
     * falls off as a power of the size (as the two-thirds power): two in five under a tenth, one in five over
     * {@link #SMOKY}, none as big as the biggest real bomb.
     */
    public static double showerSize(double u) {
        return 0.04 + 0.76 * u * u * u;
    }

    /** Whether a shower bomb trails smoke, as against a short streak. */
    public static boolean smoky(Bomb b) {
        return b.size() >= SMOKY;
    }

    /** A shower bomb of the main blast: thrown steeply as {@link #flung}, to land a share of {@link #reach} away. */
    private static Bomb sprayed(long s, long n, double t, double x, double z, double scaleLow, double scaleHigh) {
        double a = SeedHash.rand01(SeedHash.hash(s, (int) n, 7, 0xC0B3L)) * Math.PI * 2;
        double scale = scaleLow + (scaleHigh - scaleLow) * SeedHash.rand01(SeedHash.hash(s, (int) n, 12, 0xC0B3L));
        double range = scale * reach(SeedHash.rand01(SeedHash.hash(s, (int) n, 8, 0xC0B3L)));
        double tan = Math.tan(Math.toRadians(48 + 26 * SeedHash.rand01(SeedHash.hash(s, (int) n, 9, 0xC0B3L))));
        double side = Math.sqrt(range * GRAVITY / (2 * tan)), up = side * tan;
        double size = showerSize(SeedHash.rand01(SeedHash.hash(s, (int) n, 10, 0xC0B3L)));
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, size);
    }

    /** A shower bomb from a vent's burst, as {@link #thrown}. */
    private static Bomb tossed(long s, long n, double t, double x, double z, double sideLow, double sideHigh,
                               double upLow, double upHigh) {
        double a = SeedHash.rand01(SeedHash.hash(s, (int) n, 7, 0xC0B3L)) * Math.PI * 2;
        double side = sideLow + (sideHigh - sideLow) * SeedHash.rand01(SeedHash.hash(s, (int) n, 8, 0xC0B3L));
        double up = upLow + (upHigh - upLow) * SeedHash.rand01(SeedHash.hash(s, (int) n, 9, 0xC0B3L));
        double size = showerSize(SeedHash.rand01(SeedHash.hash(s, (int) n, 10, 0xC0B3L)));
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, size);
    }

    /**
     * How far a bomb of the main blast lands from where it was thrown, blocks, from a roll {@code u} of 0 to 1: most
     * (seven in ten) between seven hundred and thirteen hundred, a quarter on to eighteen hundred, the last one in
     * twenty as far as twenty-three hundred.
     */
    public static double reach(double u) {
        if (u < 0.7) return 700 + 600 * u / 0.7;
        if (u < 0.95) return 1_300 + 500 * (u - 0.7) / 0.25;
        return 1_800 + 500 * (u - 0.95) / 0.05;
    }

    /**
     * A bomb of the main blast, thrown to land {@link #reach} times {@code scale} away, steeply (fifty to seventy-two
     * degrees up), so the far ones climb high before they come down.
     */
    private static Bomb flung(long seed, long n, double t, double x, double z, double scale, double sizeLow, double sizeHigh) {
        double a = SeedHash.rand01(SeedHash.hash(seed, (int) n, 7, 0xB0B3L)) * Math.PI * 2;
        double range = scale * reach(SeedHash.rand01(SeedHash.hash(seed, (int) n, 8, 0xB0B3L)));
        double tan = Math.tan(Math.toRadians(50 + 22 * SeedHash.rand01(SeedHash.hash(seed, (int) n, 9, 0xB0B3L))));
        double side = Math.sqrt(range * GRAVITY / (2 * tan)), up = side * tan;
        double big = Math.pow(SeedHash.rand01(SeedHash.hash(seed, (int) n, 10, 0xB0B3L)), 2.2);
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, sizeLow + (sizeHigh - sizeLow) * big);
    }

    private static Bomb thrown(long seed, long n, double t, double x, double z, double sideLow, double sideHigh,
                               double upLow, double upHigh, double sizeLow, double sizeHigh) {
        double a = SeedHash.rand01(SeedHash.hash(seed, (int) n, 7, 0xB0B3L)) * Math.PI * 2;
        double side = sideLow + (sideHigh - sideLow) * SeedHash.rand01(SeedHash.hash(seed, (int) n, 8, 0xB0B3L));
        double up = upLow + (upHigh - upLow) * SeedHash.rand01(SeedHash.hash(seed, (int) n, 9, 0xB0B3L));
        // Most are small; a few are big.
        double big = Math.pow(SeedHash.rand01(SeedHash.hash(seed, (int) n, 10, 0xB0B3L)), 2.2);
        return new Bomb(t, x, z, Math.cos(a) * side, up, Math.sin(a) * side, sizeLow + (sizeHigh - sizeLow) * big);
    }
}
