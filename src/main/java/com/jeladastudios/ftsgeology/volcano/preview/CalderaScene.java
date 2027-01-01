// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
     * The first ring's vents along the ring fracture: where Yellowstone's conduits rise and its lava shows before the
     * eruption, and the ones that throw the real bombs. As in a caldera-forming eruption, the ring's vents come after
     * the opening Plinian column, as the roof begins to founder in the main blast: a single column first, then the
     * fracture unzipping round the ring from there, more vents opening between these four
     * ({@link #ring(long, double, double)}) till the whole ring stands as a curtain of columns round the caldera.
     */
    public static final int VENTS = 4;
    /** The ring fracture's radius, blocks. */
    public static final double RING = 900;
    /** Seconds after the main blast the first ring vent opens. */
    public static final double FIRST_VENT = 20.0;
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

    /** Seconds after the start the first of the ring's vents opens: {@link #FIRST_VENT} after the main blast. */
    public static double firstVentOpens() {
        return CalderaTimeline.IGNITION_TICK / 20.0 + FIRST_VENT;
    }

    /** Seconds after the start the first ring's vent i (of {@link #VENTS}) opens: when the unzipping ring reaches it. */
    public static double ventOpens(long seed, int i, double scale, double turn) {
        Ring r = ring(seed, scale, turn);
        return r.opens()[r.first()[i]];
    }

    // ---- The whole ring (round 340)

    /**
     * Seconds after the start a ring vent's bursts end: two minutes after the main blast, as they always did, or forty
     * seconds after it opened if it opened late in the unzipping ring.
     */
    static double burstsEnd(double opens, double ignition) {
        return Math.max(ignition + 120, opens + 40);
    }

    /**
     * Blocks along the ring fracture between one vent and the next, about: the ring has as many vents as this goes
     * into its length, {@link #RING_LEAST} to {@link #RING_MOST} (nine on the preview's own ring, eleven on
     * Yellowstone's).
     */
    public static final double VENT_SPACING = 520;
    public static final int RING_LEAST = 8, RING_MOST = 12;
    /**
     * Seconds the ring takes to unzip from the first vent to the far side of the ring, when it unzips from the one
     * place; from two, each half of that way and so about twice as fast.
     */
    public static final double UNZIP = 75;
    /** Seconds after the first vent that the second starting place opens, in a scene that has one. */
    public static final double SECOND_LAG = 12;
    /** Seconds after the last vent opens till the ring's columns stand at their widest, one curtain. */
    public static final double CLIMAX_RISE = 40;
    /** How much wider each column of the ring stands at the climax than on its own. */
    public static final double CLIMAX_WIDEN = 0.2;
    /**
     * The columns of the vents between the first four, against theirs: this much as tall, their feet this much as
     * wide. A curtain of lower fountains between the four great columns; and each such column, near the eye, costs
     * the graphics card about as much as one of the four.
     */
    public static final double FILL_TOP = 0.7, FILL_FOOT = 0.8;

    /**
     * The ring fracture's vents, in order round it. {@code at}: each one's {x, z} blocks from the main vent;
     * {@code opens}: the seconds after the scene's start it opens; {@code first}: where in that order the first ring's
     * four vents stand ({@link #vent(long, int, double, double)}, the ones Yellowstone's conduits rise to and its lava
     * shows at before the eruption), the first of them, {@code first[0]}, the one it unzips from; {@code order}: the
     * vents by when they open, first to last ({@link #openingOrder}).
     */
    public record Ring(double[][] at, double[] opens, int[] first, int[] order) {
        public int count() {
            return at.length;
        }

        /** Seconds after the start the last vent opens. */
        public double closes() {
            double last = 0;
            for (double o : opens) last = Math.max(last, o);
            return last;
        }
    }

    /**
     * The ring's vents by when they open, first to last (the shader takes them so, and stops at the first still
     * closed); two opening together keep their order round the ring.
     */
    static int[] openingOrder(double[] opens) {
        Integer[] order = new Integer[opens.length];
        for (int k = 0; k < order.length; k++) order[k] = k;
        java.util.Arrays.sort(order, (x, y) -> Double.compare(opens[x], opens[y]));
        int[] out = new int[order.length];
        for (int k = 0; k < out.length; k++) out[k] = order[k];
        return out;
    }

    /** How many vents a ring {@code scale} times the preview's own has: one about every {@link #VENT_SPACING} blocks. */
    public static int ringCount(double scale) {
        double a = RING * Math.abs(scale), b = a * 0.7;
        // Ramanujan's length of an ellipse.
        double around = Math.PI * (3 * (a + b) - Math.sqrt((3 * a + b) * (a + 3 * b)));
        return (int) Math.max(RING_LEAST, Math.min(RING_MOST, Math.round(around / VENT_SPACING)));
    }

    private static final Object RING_LOCK = new Object();
    private static long ringSeed;
    private static double ringScale = Double.NaN, ringTurn = Double.NaN;
    private static Ring lastRing;

    /**
     * The ring of vents of a scene: the first ring's four where they always stood, the others between them, as many
     * to each stretch as its length takes, a little in and out along the line from one to the next. They open from
     * the first vent outwards both ways round the ring, as the fracture unzips; in half the scenes from a second place
     * too, the vent across the ring from the first, a little later. Pure arithmetic from the seed; the last asked for
     * is kept.
     */
    public static Ring ring(long seed, double scale, double turn) {
        synchronized (RING_LOCK) {
            if (lastRing != null && seed == ringSeed && Double.compare(scale, ringScale) == 0
                    && Double.compare(turn, ringTurn) == 0) {
                return lastRing;
            }
        }
        Ring made = makeRing(seed, scale, turn);
        synchronized (RING_LOCK) {
            ringSeed = seed;
            ringScale = scale;
            ringTurn = turn;
            lastRing = made;
        }
        return made;
    }

    private static Ring makeRing(long seed, double scale, double turn) {
        int n = ringCount(scale);
        // The first ring's four, by their angle round the ring and their distance out (as vent() lays them).
        double[] angle = new double[VENTS + 1], out = new double[VENTS + 1];
        for (int i = 0; i < VENTS; i++) {
            angle[i] = turn(seed) + i * 1.571 + 0.7 * (SeedHash.rand01(SeedHash.hash(seed, i, 1, 0x7E17L)) - 0.5);
            out[i] = RING * scale * (0.75 + 0.4 * SeedHash.rand01(SeedHash.hash(seed, i, 2, 0x7E17L)));
        }
        angle[VENTS] = angle[0] + Math.PI * 2;
        out[VENTS] = out[0];
        // Each stretch's length, and the vents shared out over them by it (the largest remainders first).
        double[] length = new double[VENTS];
        double whole = 0;
        for (int k = 0; k < VENTS; k++) {
            double[] last = place(angle[k], out[k], turn);
            for (int s = 1; s <= 8; s++) {
                double f = s / 8.0;
                double[] p = place(angle[k] + f * (angle[k + 1] - angle[k]), out[k] + f * (out[k + 1] - out[k]), turn);
                length[k] += Math.hypot(p[0] - last[0], p[1] - last[1]);
                last = p;
            }
            whole += length[k];
        }
        int[] more = new int[VENTS];
        int left = n - VENTS;
        double[] rest = new double[VENTS];
        for (int k = 0; k < VENTS; k++) {
            double want = (n - VENTS) * length[k] / whole;
            more[k] = (int) Math.floor(want);
            rest[k] = want - more[k];
            left -= more[k];
        }
        for (; left > 0; left--) {
            int best = 0;
            for (int k = 1; k < VENTS; k++) if (rest[k] > rest[best]) best = k;
            more[best]++;
            rest[best] = -1;
        }
        double[][] at = new double[n][];
        int[] first = new int[VENTS];
        int m = 0;
        for (int k = 0; k < VENTS; k++) {
            first[k] = m;
            at[m++] = vent(seed, k, scale, turn);
            for (int j = 1; j <= more[k]; j++) {
                long h = SeedHash.hash(seed, k * 16 + j, 3, 0x7E18L);
                double f = (j + 0.3 * (SeedHash.rand01(h) - 0.5)) / (more[k] + 1);
                double r = (out[k] + f * (out[k + 1] - out[k]))
                        * (1 + 0.08 * (SeedHash.rand01(SeedHash.hash(seed, k * 16 + j, 4, 0x7E18L)) - 0.5));
                at[m++] = place(angle[k] + f * (angle[k + 1] - angle[k]), r, turn);
            }
        }
        double[] opens = unzip(seed, at, first);
        return new Ring(at, opens, first, openingOrder(opens));
    }

    /** {x, z} blocks of a place at this angle and distance out on the ring, squashed north-south and turned. */
    private static double[] place(double a, double r, double turn) {
        double u = Math.cos(a) * r, v = Math.sin(a) * r * 0.7;
        double c = Math.cos(turn), n = Math.sin(turn);
        return new double[]{u * c + v * n, -u * n + v * c};
    }

    /**
     * When each vent of the ring opens, seconds after the start: the first at {@link #firstVentOpens}, and from there
     * the fracture running round the ring both ways, the far side reached {@link #UNZIP} seconds later; in half the
     * scenes it starts at the third of the first four as well, {@link #SECOND_LAG} later, and the two meet between.
     */
    static double[] unzip(long seed, double[][] at, int[] first) {
        int n = at.length;
        double[] along = new double[n + 1];
        for (int k = 1; k <= n; k++) {
            double[] a = at[k - 1], b = at[k % n];
            along[k] = along[k - 1] + Math.hypot(b[0] - a[0], b[1] - a[1]);
        }
        double around = along[n], half = around / 2;
        boolean two = unzipsFromTwo(seed);
        double[] opens = new double[n];
        for (int k = 0; k < n; k++) {
            opens[k] = from(along, k, first[0], half, firstVentOpens());
            if (two) opens[k] = Math.min(opens[k], from(along, k, first[2], half, firstVentOpens() + SECOND_LAG));
        }
        return opens;
    }

    private static double from(double[] along, int k, int start, double half, double at) {
        double d = Math.abs(along[k] - along[start]);
        d = Math.min(d, 2 * half - d);
        return at + UNZIP * d / half;
    }

    /** Whether a scene's ring unzips from two places (see {@link #unzip}). */
    public static boolean unzipsFromTwo(long seed) {
        return SeedHash.rand01(SeedHash.hash(seed, 0, 5, 0x7E19L)) < 0.5;
    }

    /**
     * How tall a ring vent's column stands {@code age} seconds after it opened, units of a thousand blocks (the
     * caldera's own, as the shader counts): quick at first, then slower, to some seventeen hundred blocks (round 340:
     * as the old first vent came to by the column's fall, opened twenty seconds after the main blast).
     */
    public static double ventTop(double age) {
        if (age <= 0) return 0;
        return 0.05 + 1.75 * (1 - Math.exp(-age / 18));
    }

    /** The same for a vent of the ring: one of the first four ({@code first}) or one between them ({@link #FILL_TOP}). */
    public static double ventTop(double age, boolean first) {
        return first ? ventTop(age) : FILL_TOP * ventTop(age);
    }

    /** The same for a vent of the ring ({@link #FILL_FOOT}). */
    public static double ventFoot(double age, boolean first) {
        return first ? ventFoot(age) : FILL_FOOT * ventFoot(age);
    }

    /** Whether vent k of the ring (in order round it) is one of the first four. */
    public static boolean isFirst(Ring ring, int k) {
        for (int f : ring.first()) if (f == k) return true;
        return false;
    }

    /**
     * Whether the cloud draws vent k's column at a quality of drawing: {@code share} 2 all of them, 1 the first four
     * and every other one between them, 0 the first four alone. (Their bombs and their lava are there whatever is
     * drawn.)
     */
    public static boolean drawn(Ring ring, int k, int share) {
        if (share >= 2 || isFirst(ring, k)) return true;
        if (share <= 0) return false;
        // Every other one, counted from the first-four vent before it.
        int back = 0;
        for (int j = k; !isFirst(ring, j); j = (j - 1 + ring.count()) % ring.count()) back++;
        return back % 2 == 0;
    }

    /** A ring vent's column's width at its foot, units, {@code age} seconds after it opened: from fifty blocks to 110. */
    public static double ventFoot(double age) {
        if (age <= 0) return 0;
        return 0.05 + 0.06 * (1 - Math.exp(-age / 40));
    }

    /**
     * How far the ring has come to its climax, 0 to 1, at {@code age} seconds after the start: nothing till its last
     * vent opens, all its columns standing as one curtain {@link #CLIMAX_RISE} seconds later.
     */
    public static double climax(Ring ring, double age) {
        double t = Math.max(0, Math.min(1, (age - ring.closes()) / CLIMAX_RISE));
        return t * t * (3 - 2 * t);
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
        Ring ring = ring(seed, scale, turn);
        for (int i = 0; i < VENTS; i++) {
            double[] v = vent(seed, i, scale, turn);
            double opens = ring.opens()[ring.first()[i]];
            // A burst about every three seconds, as the shader's fire bursts in the vent's column.
            for (double t = opens + 1.5; t < burstsEnd(opens, ignition); t += 2.86) {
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
        Ring vents = ring ? ring(seed, scale, turn) : null;
        for (int i = -1; i < (ring ? VENTS : 0); i++) {
            double[] v = i < 0 ? new double[]{0, 0} : vent(seed, i, scale, turn);
            double opens = i < 0 ? ignition : vents.opens()[vents.first()[i]];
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
        Ring ring = ring(seed, scale, turn);
        for (int slot = 0; slot < ring.count(); slot++) {
            double[] v = ring.at()[slot];
            // The first ring's four by their own numbers (their rolls as before), the vents between them after.
            int i = 100 + slot;
            boolean old = false;
            for (int f = 0; f < VENTS; f++) {
                if (ring.first()[f] == slot) {
                    i = f;
                    old = true;
                }
            }
            double opens = ring.opens()[slot];
            // The same bursts as the real ones from the first four, three to seven to each; from the vents between,
            // which throw none of the real ones, one to three.
            for (double t = opens + 1.5; t < burstsEnd(opens, ignition); t += 2.86) {
                double roll = SeedHash.rand01(SeedHash.hash(s, i, (int) (t * 10), 0xC0B1L));
                int count = old ? 3 + (int) (roll * 5) : 1 + (int) (roll * 3);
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
