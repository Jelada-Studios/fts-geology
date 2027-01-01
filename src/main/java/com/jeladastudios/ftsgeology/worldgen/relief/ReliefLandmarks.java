// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The three named mountains in the relief world: Everest, K2 and the Matterhorn, their real ground laid where
 * {@link LandmarkSites} puts them.
 *
 * <p>The crop of each is measured from its own lowest valley, so it is stood at the level of the valleys round it and
 * stretched up or down only as far as it takes for its summit to stand at its own height over the sea: Everest's is
 * held a little under the world's roof. Inside the crop the ground is the mountain's own, valleys and all; towards its
 * edges it comes down into the country round it over almost half its reach, so the range it stands in runs on into it
 * rather than meeting a wall.</p>
 *
 * <p>A mountain is only put where that works: deep in a range, on ground low enough that its crop is not squeezed and
 * high enough that it is not stretched, and with no rift's floor under it.</p>
 */
public final class ReliefLandmarks {

    private ReliefLandmarks() {}

    /** The height each summit is stood at, in metres over the sea: their own, Everest's and K2's under the roof. */
    private static final double[] SUMMIT = {8200.0, 7950.0, 4478.0};
    /** How far a crop may be squeezed or stretched upwards to stand at its height. */
    private static final double LEAST = 0.8, MOST = 1.75;
    /** Over what share of its crop a mountain comes down to the country round it. */
    private static final double FADE = 0.6;
    /** Within what distance of its own summit, in metres, a mountain stands whole, and out to where that eases off. */
    private static final double SUMMIT_IN = 1200.0, SUMMIT_OUT = 6000.0;
    /** Where round its middle, as a share of its reach, the ground a crop is laid into is read. */
    private static final double RING = 0.85;
    /** How much of the ground round a site has to be mountain. */
    private static final double WANT_RANGE = 0.6;
    /** How much of it has to be high mountain for the two great ones. */
    private static final double WANT_CORE = 0.35;
    /** The most a crop is stretched where its site is chosen: its own floor comes out lower, so it is stretched more. */
    private static final double SITE_MOST = 1.3;
    /** How far past its crop a mountain keeps from a rift's floor, in blocks, and how finely that is looked over. */
    private static final double RIFT_CLEAR = 100.0, RIFT_LOOK = 96.0;

    /** Each site's floor and stretch, worked out once a world. */
    private static final ConcurrentHashMap<Integer, double[]> LAY = new ConcurrentHashMap<>();

    static void clear() {
        LAY.clear();
    }

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]});

    /** Whether a named mountain can stand here: in a range, at a height its crop can be stood on. */
    public static boolean suits(long seed, GeologyParams p, int which, int x, int z) {
        double[][] s = SCRATCH.get();
        double m = ReliefGround.metresStraight(seed, p, x, z, s[0], s[1]);
        double range = s[1][ReliefGround.LOWMTN] + s[1][ReliefGround.MTN];
        if (m < 200.0 || range < WANT_RANGE) return false;
        // The two great ones only in a range's high core: put in its lower country, K2 stood up out of rolling hills.
        if (SUMMIT[which] > 6000.0 && s[1][ReliefGround.MTN] < WANT_CORE) return false;
        double lift = (SUMMIT[which] - m) / TerrainFields.landmarkCrest(which);
        if (lift < LEAST || lift > SITE_MOST) return false;
        return !WorldgenRevision.has(WorldgenRevision.NAMED_QUIET) || offArc(which, x, z);
    }

    /** The most of a subduction zone's volcanic arc a named mountain's crop may reach into (NAMED_QUIET). */
    private static final double ARC_MOST = 0.05;

    /**
     * Whether a crop laid here keeps clear of a volcanic arc, at its middle and eight points round its edge (NAMED_QUIET).
     * The Alps, the Himalaya and the Karakoram are ranges of two continents run together, with no arc and no volcano
     * in them; laid wherever a range was high, the Matterhorn stood in an arc, four kilometres from a stratovolcano
     * taller than itself. Read off the same kernel the volcanoes are sited by.
     */
    private static boolean offArc(int which, int x, int z) {
        if (Relief.arc(x, z) > ARC_MOST) return false;
        double reach = Math.max(DemLibrary.landmarkHalfAlong(which), DemLibrary.landmarkHalfAcross(which))
                / ReliefGround.METRES_PER_BLOCK;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            if (Relief.arc((int) Math.round(x + Math.cos(a) * reach), (int) Math.round(z + Math.sin(a) * reach)) > ARC_MOST) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the range goes on round a named mountain's whole crop here, not its middle alone: on a core's edge a
     * mountain came down on one side into low country, its foot a round rim against the hills. Asked of the sites near
     * spawn first; eight more reads a candidate, too dear for the far rings, where a world with no young range near
     * would look for minutes.
     */
    public static boolean surrounded(long seed, GeologyParams p, int which, int x, int z) {
        double[][] s = SCRATCH.get();
        double reach = 0.9 * Math.max(DemLibrary.landmarkHalfAlong(which), DemLibrary.landmarkHalfAcross(which))
                / ReliefGround.METRES_PER_BLOCK;
        double coreRound = 0;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            ReliefGround.metresStraight(seed, p, (int) Math.round(x + Math.cos(a) * reach), (int) Math.round(z + Math.sin(a) * reach),
                    s[0], s[1]);
            if (s[1][ReliefGround.LOWMTN] + s[1][ReliefGround.MTN] < ROUND_RANGE) return false;
            coreRound += s[1][ReliefGround.MTN] / 8;
        }
        // In a young range's high country: the Matterhorn too, which in an old range's hills stood alone over them.
        return coreRound >= (SUMMIT[which] > 6000.0 ? ROUND_CORE_GREAT : ROUND_CORE);
    }

    /**
     * How much of the ground at every point round a site's crop has to be mountain, and how much high mountain round
     * it on the whole, for the two great ones and for the Matterhorn.
     */
    private static final double ROUND_RANGE = 0.5, ROUND_CORE_GREAT = 0.4, ROUND_CORE = 0.25;

    /** Whether a rift's floor lies under a crop laid here, or near it. */
    public static boolean riftUnder(long seed, GeologyParams p, int which, int x, int z, double bearing) {
        double[][] s = SCRATCH.get();
        double along = DemLibrary.landmarkHalfAlong(which) / ReliefGround.METRES_PER_BLOCK + RIFT_CLEAR;
        double across = DemLibrary.landmarkHalfAcross(which) / ReliefGround.METRES_PER_BLOCK + RIFT_CLEAR;
        double c = Math.cos(bearing), sn = Math.sin(bearing);
        for (double u = -along; u <= along; u += RIFT_LOOK) {
            for (double v = -across; v <= across; v += RIFT_LOOK) {
                int px = (int) Math.round(x + u * c - v * sn), pz = (int) Math.round(z + u * sn + v * c);
                ReliefGround.metresStraight(seed, p, px, pz, s[0], s[1]);
                if (s[0][LargeForm.GRABEN] > 0.15) return true;
            }
        }
        return false;
    }

    /**
     * The ground at a column with any named mountain on it, in blocks: {@code ground} as the valleys left it, given
     * way to the mountain's own over its crop, and {@code cut} how deep the valleys cut it here.
     */
    static double ground(long seed, GeologyParams p, int x, int z, double ground, double cut) {
        if (!DemLibrary.landmarksReady()) return ground;
        LandmarkSites.Site site = LandmarkSites.near(seed, p, x, z);
        if (site == null) return ground;
        int which = site.which();
        double mpb = ReliefGround.METRES_PER_BLOCK;
        double dx = (x - site.x()) * mpb, dz = (z - site.z()) * mpb;
        double c = Math.cos(site.bearing()), sn = Math.sin(site.bearing());
        double along = dx * c + dz * sn, across = -dx * sn + dz * c;
        // Round, not the crop's rectangle: a mountain's foot is no straight line, and a square one stood out as a box.
        double r = Math.hypot(along / DemLibrary.landmarkHalfAlong(which), across / DemLibrary.landmarkHalfAcross(which));
        double env = ReliefGround.smooth((1.0 - r) / FADE);
        // Round about its own summit a mountain stands whole (round 186, the thirty metre crops): K2's summit lies nine
        // kilometres off its crop's middle, where the fade to the country had taken a fifth of it, and K2 stood at
        // 6,200 metres for its 7,950.
        double[] top = DemLibrary.landmarkSummitAt(which);
        if (top != null) {
            double d = Math.hypot(along - top[0], across - top[1]);
            env = Math.max(env, ReliefGround.smooth((SUMMIT_OUT - d) / (SUMMIT_OUT - SUMMIT_IN)));
        }
        if (env <= 0.0) return ground;
        double[] lay = lay(site);
        double own = ReliefGround.blocks(lay[0] + lay[1] * DemLibrary.landmark(which, along, across));
        // The country's valleys run on into the mountain's foot, cut from it too, less and less towards its middle:
        // laid over them, a mountain's foot was a smooth round rim with every valley round it stopping at it. All in all
        // never deeper than the valley itself (1 - env^2 of it).
        return ground + (own - ground) * env - env * (1 - env) * cut;
    }

    /**
     * How a site's crop is laid: {floor in metres, stretch}. Its floor is the ground round it as the valleys left it,
     * so its own valleys come out at the level of the country's: stood on the broad shape the valleys are cut from, a
     * mountain stood a thousand metres up on a box of its own. Stretched for its summit to stand at its height.
     */
    private static double[] lay(LandmarkSites.Site site) {
        return LAY.computeIfAbsent(site.which() + 16 * DemLibrary.landmarkSet(), k -> {
            int w = site.which();
            double ha = DemLibrary.landmarkHalfAlong(w) / ReliefGround.METRES_PER_BLOCK;
            double hc = DemLibrary.landmarkHalfAcross(w) / ReliefGround.METRES_PER_BLOCK;
            double c = Math.cos(site.bearing()), sn = Math.sin(site.bearing());
            double sum = 0;
            int n = 96;
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2 * i / n, u = Math.cos(a) * ha * RING, v = Math.sin(a) * hc * RING;
                int px = (int) Math.round(site.x() + u * c - v * sn), pz = (int) Math.round(site.z() + u * sn + v * c);
                // With every plain as it was filled: kept for the first who asks, a river's lattice or a tile alike.
                sum += (FillEdges.straight(() -> ReliefGround.plainAt(px, pz)) - ReliefGround.SEA) * ReliefGround.METRES_PER_BLOCK;
            }
            double floor = sum / n;
            // Stretched for its own summit to stand at its height (the thirty metre crops, round 186): measured against
            // the crop's highest ground, the Matterhorn's was the Dom's, which the fade takes back into the country, and
            // the Matterhorn stood at 4,240 metres for its 4,478.
            double crest = DemLibrary.landmarkSummitTop(w);
            if (!(crest > 0)) crest = TerrainFields.landmarkCrest(w);
            double lift = ReliefGround.clamp((SUMMIT[w] - floor) / crest, LEAST, MOST);
            return new double[] {floor, lift};
        });
    }
}
