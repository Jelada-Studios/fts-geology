// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * Where the three named mountains stand in a world: Everest, K2 and the Matterhorn, one of each.
 *
 * <p>Every other mountain in the mod is a consequence -- a belt raises whatever crop the boundary's hash draws,
 * tiled along the line, and no two worlds have it in the same place for the same reason. These three are the
 * opposite: a particular mountain, laid down once, so that a player can be told where it is and go there. They
 * are only in the tall world, because at ten metres to the block a crop keeps its own height and at twenty-five
 * it would be a hill.</p>
 *
 * <p>The site is a pure function of the seed. A ring of candidates is walked in a fixed order and the first that
 * stands on continental ground inside a mountain belt, and far enough from the ones already placed, is taken.
 * Nothing is searched at run time past the first ask: three sites are worked out once and kept.</p>
 */
public final class LandmarkSites {

    private LandmarkSites() {}

    /** One named mountain in one world: where its crop's middle sits, and which way its long axis runs. */
    public record Site(int which, int x, int z, double bearing) {}

    /**
     * Where the sites are looked for first, in blocks from the world's middle whatever its layout: near enough to be a
     * few minutes' flight from spawn and on the horizon with Distant Horizons. They used to be looked for from twenty
     * thousand blocks out -- fifty thousand in the tall world -- and nobody saw them.
     */
    private static final double NEAR_FROM = 3_000.0, NEAR_TO = 10_000.0, NEAR_STEP = 500.0;
    /** Where they are looked for after that, in blocks of the normal world, and how finely: a world with no belt near. */
    private static final double FROM = 10_000.0, TO = 110_000.0, STEP = 2_500.0;
    /** How far past its own crop a mountain keeps from the world's middle, so spawn is never on its flank. */
    private static final double SPAWN_CLEAR = 500.0;

    /** How much ground a candidate has to have: dry, and inside a range. */
    private static final double WANT_LAND = 0.25, WANT_BELT = 0.45;

    /** How far apart two of them have to stand, in crops: they are two thousand blocks wide each. */
    private static final double APART = 2.5;

    /**
     * How far round its crop a named mountain keeps clear of a rift's floor, in metres -- the crop's own valleys fade
     * out at its edge, and a fault step there would stand against them -- and how finely the ground under it is looked
     * over for one, in blocks.
     */
    private static final double RIFT_CLEAR = 1_000.0, RIFT_LOOK = 96.0;

    private static volatile long forSeed = Long.MIN_VALUE;
    private static volatile Site[] sites = new Site[0];

    /** Whether the search is over for this seed. */
    public static boolean found(long seed) {
        return forSeed == seed && sites.length > 0;
    }

    /** The three sites of this world, worked out once. */
    public static synchronized Site[] all(long seed, GeologyParams p) {
        if (forSeed == seed && sites.length > 0) return sites;
        sites = choose(seed, p);
        forSeed = seed;
        return sites;
    }

    private static Site[] choose(long seed, GeologyParams p) {
        if (!DemLibrary.landmarksReady()) return new Site[0];
        Site[] out = new Site[DemLibrary.LANDMARKS.length];
        int made = 0;
        for (int which = 0; which < out.length; which++) {
            double reach = DemLibrary.landmarkHalfAlong(which) / (TerrainFields.METRES_PER_BLOCK / p.horizontal());
            long h = SeedHash.hash(seed, which, 0x1A2D, 0x4E71L);
            double turn = SeedHash.rand01(h) * Math.PI * 2.0;
            double bearing = SeedHash.rand01(SeedHash.mix(h ^ 0x77L)) * Math.PI * 2.0;
            double clear = Math.hypot(DemLibrary.landmarkHalfAlong(which), DemLibrary.landmarkHalfAcross(which))
                    / (TerrainFields.METRES_PER_BLOCK / p.horizontal()) + SPAWN_CLEAR;
            // The relief world first looks near spawn for a site with its range all round it, then for any.
            boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
            Site found = relief
                    ? ring(seed, p, which, turn, bearing, Math.max(NEAR_FROM, clear), NEAR_TO, NEAR_STEP, out, made, reach, true)
                    : null;
            if (found == null) {
                found = ring(seed, p, which, turn, bearing, Math.max(NEAR_FROM, clear), NEAR_TO, NEAR_STEP, out, made, reach, false);
            }
            if (found == null) {
                // On out from where the near ring stopped. In the tall world the far ring began at twenty-five thousand,
                // its layout's ten, and the ground between was never looked at: a world whose near belts the first two
                // had taken put its third mountain thirty kilometres off.
                // In steps a fraction of the far ring's, so it is the nearest belt with room that is taken, not the
                // first of a few rings six kilometres apart.
                boolean near = WorldgenRevision.has(WorldgenRevision.NEAR_LANDMARKS);
                found = ring(seed, p, which, turn, bearing, near ? NEAR_TO : FROM * p.horizontal(), TO * p.horizontal(),
                        (near ? NEAR_STEP : STEP) * p.horizontal(), out, made, reach, false);
            }
            if (found == null) continue;
            out[made++] = found;
            GeysersMod.LOGGER.info("{} stands at {}, {}", DemLibrary.LANDMARKS[which], found.x(), found.z());
        }
        Site[] kept = new Site[made];
        System.arraycopy(out, 0, kept, 0, made);
        if (made < out.length) {
            GeysersMod.LOGGER.warn("Only {} of the named mountains found ground to stand on", made);
        }
        return kept;
    }

    /**
     * The first candidate on a spiral out from {@code from} to {@code to} that suits. A spiral rather than a scan: the
     * candidates come out spread over the whole ring instead of marching outwards along one line, so a world whose
     * first belt is far away does not put all three in it.
     */
    private static Site ring(long seed, GeologyParams p, int which, double turn, double bearing, double from, double to,
                             double step, Site[] out, int made, double reach, boolean surrounded) {
        for (double r = from; r <= to; r += step) {
            int ring = Math.max(8, (int) (r / step) * 2);
            for (int i = 0; i < ring; i++) {
                SearchThread.check();
                double a = turn + Math.PI * 2.0 * ((i * 0.6180339887) % 1.0);
                int cx = (int) Math.round(Math.cos(a) * r), cz = (int) Math.round(Math.sin(a) * r);
                // The relief world lays its own ranges, so it asks its own ground whether a mountain can stand there.
                boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
                if (relief ? !com.jeladastudios.ftsgeology.worldgen.relief.ReliefLandmarks.suits(seed, p, which, cx, cz)
                        : !suits(seed, p, cx, cz)) continue;
                if (tooNear(out, made, cx, cz, reach * APART)) continue;
                if (surrounded && !com.jeladastudios.ftsgeology.worldgen.relief.ReliefLandmarks.surrounded(seed, p, which, cx, cz)) {
                    continue;
                }
                if (relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefLandmarks.riftUnder(seed, p, which, cx, cz, bearing)
                        : WorldgenRevision.has(WorldgenRevision.CLEAR_LANDMARKS) && riftUnder(seed, p, which, cx, cz, bearing)) continue;
                if (!relief && WorldgenRevision.has(WorldgenRevision.LANDMARKS_ASHORE) && !cropAshore(seed, p, which, cx, cz, bearing)) continue;
                return new Site(which, cx, cz, bearing);
            }
        }
        return null;
    }

    /** Dry continental ground inside a range, read off the plate model alone so nothing has to be generated. */
    private static boolean suits(long seed, GeologyParams p, int x, int z) {
        return TerrainFields.field(TerrainFields.Field.CONTINENTS, seed, p, x, z) > WANT_LAND
                && TerrainFields.field(TerrainFields.Field.BELT, seed, p, x, z) > WANT_BELT;
    }

    /**
     * Whether a rift between continents has its floor under the crop or near it. The crop is laid over the ground the
     * plates make, so a mountain put across a rift stood in its graben: the rift's lakes and fault steps ran up its
     * flank and its rivers met them from below. A rift ends against a range or cuts it through; it does not run on
     * under a summit.
     */
    private static boolean riftUnder(long seed, GeologyParams p, int which, int x, int z, double bearing) {
        double mpb = TerrainFields.METRES_PER_BLOCK / p.horizontal();
        double along = (DemLibrary.landmarkHalfAlong(which) + RIFT_CLEAR) / mpb;
        double across = (DemLibrary.landmarkHalfAcross(which) + RIFT_CLEAR) / mpb;
        double c = Math.cos(bearing), sn = Math.sin(bearing);
        for (double u = -along; u <= along; u += RIFT_LOOK) {
            for (double v = -across; v <= across; v += RIFT_LOOK) {
                int px = (int) Math.round(x + u * c - v * sn), pz = (int) Math.round(z + u * sn + v * c);
                if (TerrainFields.field(TerrainFields.Field.GRABEN, seed, p, px, pz) > 0.0) return true;
            }
        }
        return false;
    }

    /**
     * How the body of a crop is looked over for the sea: its middle this share of its length and width, at this many
     * points either way. The crop's outer half is the mountain's foothills and valleys, and a range near a coast reached
     * the sea with them: asked of the whole crop, no site near spawn was left.
     */
    private static final double ASHORE_BODY = 0.5;
    private static final int ASHORE_LOOK = 3;

    /**
     * Whether the body of the crop stands on a continent (LANDMARKS_ASHORE, the tall world): only its middle was
     * asked, and a crop two thousand blocks long ran out over an oceanic plate beside a subduction coast. The
     * Matterhorn of 1524132292291228941 had its summit there, sixty percent of it basalt over y 300 and none of its own
     * dark gneiss.
     */
    private static boolean cropAshore(long seed, GeologyParams p, int which, int x, int z, double bearing) {
        double mpb = TerrainFields.METRES_PER_BLOCK / p.horizontal();
        double along = DemLibrary.landmarkHalfAlong(which) / mpb * ASHORE_BODY;
        double across = DemLibrary.landmarkHalfAcross(which) / mpb * ASHORE_BODY;
        double c = Math.cos(bearing), sn = Math.sin(bearing);
        for (int i = -ASHORE_LOOK; i <= ASHORE_LOOK; i++) {
            for (int j = -ASHORE_LOOK; j <= ASHORE_LOOK; j++) {
                double u = along * i / ASHORE_LOOK, v = across * j / ASHORE_LOOK;
                int px = (int) Math.round(x + u * c - v * sn), pz = (int) Math.round(z + u * sn + v * c);
                if (com.jeladastudios.ftsgeology.tectonics.TectonicMap.sampleSeededEdges(seed, px, pz, p).first()
                        .plateKind().isOceanic()) return false;
            }
        }
        return true;
    }

    private static boolean tooNear(Site[] out, int made, int x, int z, double apart) {
        for (int i = 0; i < made; i++) {
            double dx = out[i].x() - x, dz = out[i].z() - z;
            if (dx * dx + dz * dz < apart * apart) return true;
        }
        return false;
    }

    /**
     * The named mountain whose crop covers this column, or null. The crop is turned to its bearing, so it is tested in
     * its own frame: a square round the site, as this once was, cut off the crop's corners in straight walls a hundred
     * and more blocks high wherever the mountain still stood there.
     */
    public static Site near(long seed, GeologyParams p, int x, int z) {
        Site[] all = all(seed, p);
        double mpb = TerrainFields.METRES_PER_BLOCK / p.horizontal();
        for (Site s : all) {
            double halfAlong = DemLibrary.landmarkHalfAlong(s.which()) / mpb;
            double halfAcross = DemLibrary.landmarkHalfAcross(s.which()) / mpb;
            double dx = x - s.x(), dz = z - s.z();
            if (dx * dx + dz * dz > halfAlong * halfAlong + halfAcross * halfAcross) continue;
            double c = Math.cos(s.bearing()), sn = Math.sin(s.bearing());
            if (Math.abs(dx * c + dz * sn) <= halfAlong && Math.abs(-dx * sn + dz * c) <= halfAcross) return s;
        }
        return null;
    }

    /** Where one named mountain is, for the find command; null where it found nowhere to stand. */
    public static Site of(long seed, GeologyParams p, String name) {
        for (Site s : all(seed, p)) {
            if (DemLibrary.LANDMARKS[s.which()].equals(name)) return s;
        }
        return null;
    }

    public static void clear() {
        forSeed = Long.MIN_VALUE;
        sites = new Site[0];
    }
}
