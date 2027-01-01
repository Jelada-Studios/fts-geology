// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.ArrayList;
import java.util.List;

/**
 * The shape a stratovolcano's summit is cut down to when a Plinian eruption blows its top off. A real blown summit
 * (Mount St Helens after 1980, Vesuvius) is never a turned bowl with a circular lava pond in its middle: the blast
 * tears an irregular, drawn-out amphitheatre whose rim wanders in broad bays, rocky points and collapse notches,
 * breaches one whole side deep down so the ground outside runs out from it down a tapering horseshoe valley, leaves
 * steep headwalls broken by tilted strata ledges and fallen scree aprons, and drops the floor off the middle while the
 * eruption column still keeps the vent column near the bottom.
 *
 * <p>Every column's new top is worked out from the summit's old top, its cut depth, the eruption's seed and the
 * column's world place alone, with no state and no knowledge of its neighbours, so chunks may be cut in any order and
 * at any time without leaving seams. Both bearing around the summit and world position perturb the outline, walls and
 * lake shore, keeping contours from radiating like spokes from the middle.</p>
 *
 * <p>Outside the rim the cut goes on up to the old flank, steep on some sides and gentle on others. On the breached side
 * it is a valley, running out nearly level until the flank has come down to it, and lifting clear of the flank ahead of
 * {@link #REACH}, so that no cliff stands at the cut's outer edge.</p>
 */
public final class BlastCrater {

    /** How far out from the summit anything is cut, at most, blocks. */
    public static final int REACH = 176;

    /** How far above the floor at the vent the crater's lava lake stands, blocks. */
    private static final int LAKE_DEPTH = 2;

    /** How far from the vent the joined fill looks for lake columns, blocks: past any lake's shore, within the ground SummitBlast waits for. */
    private static final int LAKE_SCAN = SummitBlast.LAKE_REACH - 1;

    private static final double TWO_PI = 2.0 * StrictMath.PI;

    // Distinct 64-bit salts for each independent feature drawn from the eruption's seed.
    private static final long S_MAJOR_ANG   = 0x6A09E667F3BCC908L;
    private static final long S_ELONG       = 0xBB67AE8584CAA73BL;
    private static final long S_BREACH_ANG  = 0x3C6EF372FE94F82BL;
    private static final long S_BREACH_HALF = 0xA54FF53A5F1D36F1L;
    private static final long S_BREACH_DROP = 0x510E527FADE682D1L;
    private static final long S_BOWL_DEPTH  = 0x9B05688C2B3E6C1FL;
    private static final long S_FLOOR_ANG   = 0x1F83D9ABFB41BD6BL;
    private static final long S_FLOOR_RAD   = 0x5BE0CD19137E2179L;
    private static final long S_LAKE_RAD    = 0x428A2F98D728AE22L;
    private static final long S_LAKE_ANG    = 0x7137449123EF65CDL;
    private static final long S_CHUTE_SLOPE = 0xB5C0FBCFEC4D3B2FL;
    private static final long S_LEDGE_PHASE = 0xE9B5DBA58189DBBCL;
    private static final long S_FAN_BASE    = 0x3956C25BF348B538L;

    // Noise field salts.
    private static final long N_RIM_BROAD   = 0x59F111F1B605D019L;
    private static final long N_RIM_MED     = 0x923F82A4AF194F9BL;
    private static final long N_RIM_NOTCH   = 0xAB1C5ED5DA6D8118L;
    private static final long N_PLACE_BROAD = 0xD807AA98A3030242L;
    private static final long N_PLACE_FINE  = 0x12835B0145706FBEL;
    private static final long N_RIMH_BROAD  = 0x243185BE4EE4B28CL;
    private static final long N_RIMH_FINE   = 0x550C7DC3D5FFB4E2L;
    private static final long N_RIMH_PLACE  = 0x72BE5D74F27B896FL;
    private static final long N_BREACH_WARP = 0x80DEB1FE3B1696B1L;
    private static final long N_LAKE_BROAD  = 0x9BDC06A725C71235L;
    private static final long N_LAKE_FINE   = 0xC19BF174CF692694L;
    private static final long N_LAKE_BAYS   = 0xE49B69C19EF14AD2L;
    private static final long N_LAKE_PTS    = 0xEFBE4786384F25E3L;
    private static final long N_FLOOR_ROUGH = 0x0FC19DC68B8CD5B5L;
    private static final long N_WALL_WARP   = 0x240CA1CC77AC9C65L;
    private static final long N_WALL_STEEP  = 0x2DE92C6F592B0275L;
    private static final long N_WALL_STEEP2 = 0x4A7484AA6EA6E483L;
    private static final long N_LEDGE_MASK  = 0x5CB0A9DCBD41FBD4L;
    private static final long N_WALL_RIB    = 0x76F988DA831153B5L;
    private static final long N_WALL_CRAG   = 0x983E5152EE66DFABL;
    private static final long N_OUT_SLOPE   = 0xA831C66D2DB43210L;
    private static final long N_OUT_ROUGH   = 0xBF597FC7BEEF0EE4L;
    private static final long N_FAN_WARP    = 0xC6E00BF33DA88FC2L;

    private BlastCrater() {}

    /**
     * Immutable per-seed macro parameters cached across columns of the same eruption. Purely a function of
     * {@code seed}, safely published via a volatile reference, so {@link #cut} stays completely deterministic,
     * thread-safe and order-free while avoiding repeated trigonometric setup on every column.
     */
    private static final class Params {
        final long seed;
        final double cosMaj, sinMaj, elong;
        final double cosBr, sinBr, sinBreachHalf, breachDrop, breachMeanShift;
        final double cp1, sp1, cp3, sp3, cp4, sp4, a1, a3, a4;
        final double ch2, sh2, ch3, sh3;
        final double chuteSlope, bowlDepth, fx, fz, cosLk, sinLk, lakeBaseR, ledgePhase;
        final double cosF0, sinF0, halfF0, topF0, slopeF0;
        final double cosF1, sinF1, halfF1, topF1, slopeF1;
        final double cosF2, sinF2, halfF2, topF2, slopeF2;

        Params(long seed) {
            this.seed = seed;
            double majorAng = seedRand(seed, S_MAJOR_ANG) * StrictMath.PI;
            this.cosMaj = StrictMath.cos(majorAng);
            this.sinMaj = StrictMath.sin(majorAng);
            this.elong = 0.072 + 0.036 * seedRand(seed, S_ELONG);

            double breachAng = seedRand(seed, S_BREACH_ANG) * TWO_PI;
            this.cosBr = StrictMath.cos(breachAng);
            this.sinBr = StrictMath.sin(breachAng);
            double breachHalf = StrictMath.toRadians(38.0 + 12.0 * seedRand(seed, S_BREACH_HALF));
            this.sinBreachHalf = StrictMath.sin(breachHalf);
            this.breachDrop = 9.5 + 2.3 * seedRand(seed, S_BREACH_DROP);
            this.breachMeanShift = this.breachDrop * (breachHalf * (48.0 / 35.0) / TWO_PI);

            double p1 = seedRand(seed, N_RIM_BROAD) * TWO_PI;
            double p3 = seedRand(seed, N_RIM_BROAD ^ 0x123456789ABCDEF0L) * TWO_PI;
            double p4 = seedRand(seed, N_RIM_BROAD ^ 0x0FEDCBA987654321L) * TWO_PI;
            this.cp1 = StrictMath.cos(p1); this.sp1 = StrictMath.sin(p1);
            this.cp3 = StrictMath.cos(p3); this.sp3 = StrictMath.sin(p3);
            this.cp4 = StrictMath.cos(p4); this.sp4 = StrictMath.sin(p4);
            this.a1 = 1.5 + 1.5 * seedRand(seed, N_RIM_BROAD ^ 0x1111222233334444L);
            this.a3 = 2.6 + 2.0 * seedRand(seed, N_RIM_BROAD ^ 0x5555666677778888L);
            this.a4 = 1.2 + 1.3 * seedRand(seed, N_RIM_BROAD ^ 0x9999AAAABBBBCCCCL);

            double ph2 = seedRand(seed, N_RIMH_BROAD) * StrictMath.PI;
            double ph3 = seedRand(seed, N_RIMH_BROAD ^ 0x3333444455556666L) * TWO_PI;
            this.ch2 = StrictMath.cos(ph2); this.sh2 = StrictMath.sin(ph2);
            this.ch3 = StrictMath.cos(ph3); this.sh3 = StrictMath.sin(ph3);

            this.chuteSlope = 0.08 + 0.04 * seedRand(seed, S_CHUTE_SLOPE);

            double lipBelowMean = this.breachDrop - this.breachMeanShift;
            double minBowl = StrictMath.max(15.2, lipBelowMean + 7.9);
            double maxBowl = StrictMath.max(minBowl + 0.2, 18.2);
            this.bowlDepth = minBowl + seedRand(seed, S_BOWL_DEPTH) * (maxBowl - minBowl);

            double floorAng = seedRand(seed, S_FLOOR_ANG) * TWO_PI;
            double floorOffR = 3.2 + 2.4 * seedRand(seed, S_FLOOR_RAD);
            this.fx = floorOffR * StrictMath.cos(floorAng);
            this.fz = floorOffR * StrictMath.sin(floorAng);

            double lakeAng = seedRand(seed, S_LAKE_ANG) * StrictMath.PI;
            this.cosLk = StrictMath.cos(lakeAng);
            this.sinLk = StrictMath.sin(lakeAng);
            this.lakeBaseR = 10.7 + 1.4 * seedRand(seed, S_LAKE_RAD);
            this.ledgePhase = seedRand(seed, S_LEDGE_PHASE);

            long fs0 = S_FAN_BASE;
            double aF0 = breachAng + StrictMath.PI - 1.45 + (seedRand(seed, fs0) - 0.5) * 0.75;
            this.cosF0 = StrictMath.cos(aF0); this.sinF0 = StrictMath.sin(aF0);
            this.halfF0 = 0.30 + 0.16 * seedRand(seed, fs0 ^ 0x1111111111111111L);
            this.topF0 = 0.58 + 0.22 * seedRand(seed, fs0 ^ 0x2222222222222222L);
            this.slopeF0 = 0.40 + 0.12 * seedRand(seed, fs0 ^ 0x3333333333333333L);

            long fs1 = S_FAN_BASE + 0x9E3779B97F4A7C15L;
            double aF1 = breachAng + StrictMath.PI + (seedRand(seed, fs1) - 0.5) * 0.75;
            this.cosF1 = StrictMath.cos(aF1); this.sinF1 = StrictMath.sin(aF1);
            this.halfF1 = 0.30 + 0.16 * seedRand(seed, fs1 ^ 0x1111111111111111L);
            this.topF1 = 0.58 + 0.22 * seedRand(seed, fs1 ^ 0x2222222222222222L);
            this.slopeF1 = 0.40 + 0.12 * seedRand(seed, fs1 ^ 0x3333333333333333L);

            long fs2 = S_FAN_BASE + 2L * 0x9E3779B97F4A7C15L;
            double aF2 = breachAng + StrictMath.PI + 1.45 + (seedRand(seed, fs2) - 0.5) * 0.75;
            this.cosF2 = StrictMath.cos(aF2); this.sinF2 = StrictMath.sin(aF2);
            this.halfF2 = 0.30 + 0.16 * seedRand(seed, fs2 ^ 0x1111111111111111L);
            this.topF2 = 0.58 + 0.22 * seedRand(seed, fs2 ^ 0x2222222222222222L);
            this.slopeF2 = 0.40 + 0.12 * seedRand(seed, fs2 ^ 0x3333333333333333L);
        }
    }

    private static volatile Params cached;

    private static Params params(long seed) {
        Params p = cached;
        if (p != null && p.seed == seed) return p;
        p = new Params(seed);
        cached = p;
        return p;
    }

    /**
     * The new top of a column {@code dx, dz} blocks from the blown summit, or {@link Integer#MAX_VALUE} beyond
     * {@link #REACH} where nothing is cut.
     *
     * @param top   the summit's old top before the blast, blocks
     * @param depth how far under {@code top} the mean new rim lies (typically 30 to 40 blocks)
     * @param seed  the eruption's seed, fixing the outline, breach, walls and floor
     * @param x     the column's world X coordinate (safe up to +-30 million)
     * @param z     the column's world Z coordinate (safe up to +-30 million)
     * @param dx    blocks east of the summit's vent
     * @param dz    blocks south of the summit's vent
     * @return the column's new top in blocks, or {@link Integer#MAX_VALUE} beyond {@link #REACH}
     */
    public static int cut(int top, int depth, long seed, int x, int z, int dx, int dz) {
        long r2 = (long) dx * dx + (long) dz * dz;
        if (r2 > (long) REACH * REACH) return Integer.MAX_VALUE;

        Params p = params(seed);
        double r = StrictMath.sqrt((double) r2);
        double ux = r > 0.0 ? dx / r : 1.0;
        double uz = r > 0.0 ? dz / r : 0.0;

        // Summit world coordinates (exact in double well past +-30 million).
        double sx = (double) x - dx;
        double sz = (double) z - dz;

        // 1. Crater rim radius: elongated up to 1.25:1, bold asymmetric bays and headlands, smaller collapse notches,
        // and 2D spatial breakup. Low-order terms use random phases via Chebyshev polynomials so their circular mean
        // is strictly zero (keeping mean radius right around 42 blocks).
        double projMaj = ux * p.cosMaj + uz * p.sinMaj;
        double cos2Maj = 2.0 * projMaj * projMaj - 1.0;

        double c1 = ux * p.cp1 + uz * p.sp1;
        double c3 = ux * p.cp3 + uz * p.sp3;
        double c4 = ux * p.cp4 + uz * p.sp4;
        double cos3 = 4.0 * c3 * c3 * c3 - 3.0 * c3;
        double cos4 = 8.0 * c4 * c4 * (c4 * c4 - 1.0) + 1.0;

        double nBroad = p.a1 * c1 + p.a3 * cos3 + p.a4 * cos4;
        double nMed = ringNoise(seed, ux, uz, 3.6, N_RIM_MED);
        double nNotch = ringNoise(seed, ux, uz, 6.4, N_RIM_NOTCH);
        // Deepen sharp inward notches to mimic landslide scars along the headwall crest.
        double scar = nNotch < -0.25 ? -2.2 * (-0.25 - nNotch) : 0.0;
        double rAng = 41.0 + 42.0 * p.elong * cos2Maj + nBroad + 3.0 * nMed + 1.9 * nNotch + scar;

        // Place-based breakup evaluated at the rim's own world position so contours are broken up by place without
        // distorting the outward cut slope beyond the rim.
        double rimX = sx + rAng * ux;
        double rimZ = sz + rAng * uz;
        double dRPlace = 2.6 * noise2(seed, rimX, rimZ, 12.0, N_PLACE_BROAD)
                + 1.4 * noise2(seed, rimX, rimZ, 6.5, N_PLACE_FINE);
        double rimR = softClamp(rAng + dRPlace, 32.0, 54.4, 2.2);

        // Breach profile at the rim: broad U-shaped amphitheatre opening using sine-ratio coordinates so it matches
        // the perpendicular-width outflow valley seamlessly at r = rimR.
        double fwdUnit = ux * p.cosBr + uz * p.sinBr;
        double latUnit = uz * p.cosBr - ux * p.sinBr;
        double bw = 0.0;
        double bWarpRim = 0.0;
        if (fwdUnit > 0.0) {
            bWarpRim = 0.07 * noise2(seed, rimX, rimZ, 18.0, N_BREACH_WARP);
            double bOff = StrictMath.abs(latUnit + bWarpRim) / p.sinBreachHalf;
            if (bOff < 1.0) {
                double bt = bOff * bOff;
                bw = 1.0 - bt * bt * (3.0 - 2.0 * bt);
            }
        }

        // 2. Rim height: unbreached arc undulates 3 to 5 blocks (zero-mean low harmonics plus fine/place noise so
        // mean rim height stays closely centred on top - depth); breached side eases 8 to 16 blocks lower.
        double meanRim = top - depth;
        double rh2 = ux * p.ch2 + uz * p.sh2;
        double rh3 = ux * p.ch3 + uz * p.sh3;
        double rimUndul = 1.15 * (2.0 * rh2 * rh2 - 1.0)
                + 0.75 * (4.0 * rh3 * rh3 * rh3 - 3.0 * rh3)
                + 0.65 * ringNoise(seed, ux, uz, 4.4, N_RIMH_FINE)
                + 0.55 * noise2(seed, rimX, rimZ, 14.0, N_RIMH_PLACE);
        rimUndul = softClamp(rimUndul, -2.2, 2.2, 0.4);
        double rimH = meanRim + p.breachMeanShift + rimUndul * (1.0 - 0.90 * bw) - p.breachDrop * bw;

        // 5. Outside the rim: rising flank cut (0.45 to 0.70) around the summit, and a tapering horseshoe outflow
        // valley running gently downward from the breach lip into the mountain's flank without flaring outward.
        if (r > rimR) {
            double dr = r - rimR;
            // The wall goes on up from the inner rim to where the old flank stands: steep here and laid back there, so the
            // crest one sees against the mountain is as ragged as the rim under it. With one slope all round it was a
            // circle, a large cone's top being flat out to some 45 blocks and falling 0.6 a block from there.
            double steep = 0.5 + 0.62 * ringNoise(seed, ux, uz, 1.9, N_OUT_SLOPE)
                    + 0.30 * noise2(seed, x, z, 26.0, N_OUT_ROUGH ^ 0x5A5AL);
            steep = steep < 0.0 ? 0.0 : steep > 1.0 ? 1.0 : steep;
            double outSlope = 0.60 + 1.15 * steep * steep * (3.0 - 2.0 * steep);
            double hOut = rimH + outSlope * dr;

            if (fwdUnit > 0.0) {
                // The valley out of the breach: a floor that hardly falls, till the flank has come down to it, some 130 to 150
                // blocks out; its sides rise ever steeper. It lifts at its end, so it never stops at a wall of rock.
                double halfW = StrictMath.max(16.0, rimR * p.sinBreachHalf - 0.10 * dr);
                double lat = StrictMath.abs(r * latUnit + rimR * bWarpRim
                        + 4.5 * (dr / (dr + 10.0)) * noise2(seed, x, z, 19.0, N_BREACH_WARP));
                double side = StrictMath.max(0.0, lat - 0.5 * halfW);
                double hChute = rimH - 0.3 * p.chuteSlope * dr + 0.8 * side + 0.03 * side * side;
                double mouth = StrictMath.max(0.0, (r - 146.0) / (REACH - 146.0));
                hChute += 46.0 * mouth * mouth;
                hOut = -smoothMax(-hOut, -hChute, 5.0);
            }

            // Rough tuff finish outside the rim, easing in from the rim crest.
            double roughFade = dr / (dr + 5.0);
            hOut += 0.9 * roughFade * noise2(seed, x, z, 9.0, N_OUT_ROUGH);
            return (int) StrictMath.floor(hOut);
        }

        // 3 & 4. Bowl floor: 14 to 20 blocks below mean rim, at least 6 below breach lip, lowest place off-centre.
        double baseFloor = meanRim - p.bowlDepth;

        double lx = dx - p.fx, lz = dz - p.fz;
        double rl = StrictMath.sqrt(lx * lx + lz * lz);
        double lux = rl > 0.0 ? lx / rl : 1.0;
        double luz = rl > 0.0 ? lz / rl : 0.0;

        // Ragged lake basin outline around (fx, fz): elongated, with strong bearing and place-based bays and points.
        double projLk = lux * p.cosLk + luz * p.sinLk;
        double cos2Lk = 2.0 * projLk * projLk - 1.0;
        double lakeR = p.lakeBaseR * (1.0 + 0.14 * cos2Lk)
                + 2.6 * ringNoise(seed, lux, luz, 1.9, N_LAKE_BROAD)
                + 1.3 * ringNoise(seed, lux, luz, 4.2, N_LAKE_FINE)
                + 3.0 * noise2(seed, x, z, 10.0, N_LAKE_BAYS)
                + 1.1 * noise2(seed, x, z, 5.0, N_LAKE_PTS);
        double maxLakeR = StrictMath.min(14.8, 0.50 * rimR);
        lakeR = softClamp(lakeR, 7.2, maxLakeR, 1.5);

        // Uneven floor bed: enough rise from (fx, fz) to anchor the lowest column within 8 blocks of the vent while
        // keeping the vent 0 to 3 blocks above it (lake depth 2 to 5 blocks).
        double floorNoise = 0.28 * noise2(seed, x, z, 7.5, N_FLOOR_ROUGH);
        double s = rl / lakeR;

        if (s <= 1.0) {
            double s2 = s * s;
            double bed = baseFloor + 1.25 * s + 2.25 * s2 * s2 + floorNoise;
            return (int) StrictMath.floor(bed);
        }

        // Between the lake shore and the rim: steep headwalls, intermittent strata ledges and fallen scree fans.
        double shoreH = baseFloor + 3.50 + floorNoise;
        double dShore = rl - lakeR;
        double dRim = rimR - r;
        double t = dShore / (dShore + dRim);
        // Gentle spatial warp of the wall coordinate breaks up radial contour lines.
        t += 0.06 * 4.0 * t * (1.0 - t) * noise2(seed, x, z, 15.0, N_WALL_WARP);
        if (t < 0.0) t = 0.0;
        else if (t > 1.0) t = 1.0;

        double wallH = StrictMath.max(2.0, rimH - shoreH);

        // Steep concave headwalls (1.2 to 2.0 blocks/block on upper faces), easing smoothly into the breach and
        // tempering the power exponent on narrow headlands so the cliff never turns vertical.
        double wallW = dShore + dRim;
        double maxGamma = StrictMath.min(2.68, 1.55 + 0.040 * wallW);
        double gamma = 2.38 + 0.45 * ringNoise(seed, ux, uz, 1.5, N_WALL_STEEP)
                + 0.20 * noise2(seed, x, z, 22.0, N_WALL_STEEP2);
        gamma = gamma * (1.0 - bw) + 1.35 * bw;
        if (gamma < 1.30) gamma = 1.30;
        else if (gamma > maxGamma) gamma = maxGamma;

        double u = 0.18 * t + 0.82 * StrictMath.pow(t, gamma);

        // Intermittent gently-tilted strata ledges carved monotonically into the unbreached headwall.
        double ledgeMask = 0.50 + 0.85 * noise2(seed, x, z, 22.0, N_LEDGE_MASK);
        if (ledgeMask < 0.0) ledgeMask = 0.0;
        else if (ledgeMask > 1.0) ledgeMask = 1.0;
        ledgeMask *= (1.0 - bw);
        double strata = 2.0 * u + 0.0025 * dx - 0.0018 * dz + p.ledgePhase;
        double uLedged = u - (0.56 * ledgeMask * 4.0 * t * (1.0 - t))
                * StrictMath.sin(TWO_PI * strata) / (4.0 * StrictMath.PI);

        double wallY = shoreH + wallH * uLedged;

        // Rocky ribs and gullies on the walls, fading cleanly at both shore and rim.
        double midWeight = 4.0 * t * (1.0 - t);
        wallY += midWeight * (1.30 * noise2(seed, x, z, 11.0, N_WALL_RIB)
                + 0.50 * noise2(seed, x, z, 5.5, N_WALL_CRAG));

        // Three fallen scree fans aprons spilling down from notches in the unbreached walls at angle of repose.
        if (r > 8.0) {
            double ventFade = r >= 14.0 ? 1.0 : (r - 8.0) / 6.0;
            wallY = applyFan(wallY, seed, x, z, ux, uz, dRim, shoreH, wallH, ventFade,
                    p.cosF0, p.sinF0, p.halfF0, p.topF0, p.slopeF0);
            wallY = applyFan(wallY, seed, x, z, ux, uz, dRim, shoreH, wallH, ventFade,
                    p.cosF1, p.sinF1, p.halfF1, p.topF1, p.slopeF1);
            wallY = applyFan(wallY, seed, x, z, ux, uz, dRim, shoreH, wallH, ventFade,
                    p.cosF2, p.sinF2, p.halfF2, p.topF2, p.slopeF2);
        }

        // Keep wall below the rim crest right at the lip so scree never bulges above the rim.
        if (dRim < 3.0) {
            double cap = rimH + 0.25 * (3.0 - dRim);
            if (wallY > cap) wallY = cap;
        }

        return (int) StrictMath.floor(wallY);
    }

    /** Smoothly raises the inner wall where a talus scree fan spills inward from the headwall. */
    private static double applyFan(double wallY, long seed, int x, int z, double ux, double uz,
                                   double dRim, double shoreH, double wallH, double ventFade,
                                   double cosF, double sinF, double fanHalf, double topFrac, double fanSlope) {
        double dotF = ux * cosF + uz * sinF;
        if (dotF <= 0.75) return wallY;
        double fanWarp = 0.08 * noise2(seed, x, z, 14.0, N_FAN_WARP);
        double fa = StrictMath.atan2(uz * cosF - ux * sinF, dotF) + fanWarp;
        double fn = StrictMath.abs(fa) / fanHalf;
        if (fn >= 1.0) return wallY;
        double lat = (1.0 - fn * fn) * (1.0 - fn * fn);
        double fanApex = shoreH + wallH * topFrac;
        double fanCone = fanApex - fanSlope * dRim * (1.0 + 0.45 * fn * fn);
        double fanSurface = shoreH + (fanCone - shoreH) * lat * ventFade;
        return smoothMax(wallY, fanSurface, 2.0);
    }

    /**
     * The new crater's floor at the vent column ({@code dx = dz = 0}).
     *
     * @param top   the summit's old top before the blast, blocks
     * @param depth how far under {@code top} the mean new rim lies
     * @param seed  the eruption's seed
     * @param x     the summit's world X coordinate
     * @param z     the summit's world Z coordinate
     * @return the floor elevation at the vent, blocks
     */
    public static int floor(int top, int depth, long seed, int x, int z) {
        return cut(top, depth, seed, x, z, 0, 0);
    }

    /** The height of the lava lake's top block over the crater's floor, as {@link #lake} fills it. */
    static int line(int top, int depth, long seed, int x, int z) {
        return floor(top, depth, seed, x, z) + LAKE_DEPTH;
    }

    /**
     * The columns of the lava lake that pools in the blown crater's bottom, each {@code {x, z, floor}}: every column
     * joined four-way from the vent whose cut floor lies strictly below the lake's surface ({@link #floor} plus two
     * blocks). Because the bowl rises on every side and the breach lip stands well above the lake's line, the lake is
     * held all round by rock.
     *
     * @param top   the summit's old top before the blast, blocks
     * @param depth how far under {@code top} the mean new rim lies
     * @param seed  the eruption's seed
     * @param x     the summit's world X coordinate
     * @param z     the summit's world Z coordinate
     * @return the lake's columns, each {@code {worldX, worldZ, floorY}}
     */
    public static List<int[]> lake(int top, int depth, long seed, int x, int z) {
        int line = line(top, depth, seed, x, z);
        int side = LAKE_SCAN * 2 + 1;
        boolean[] seen = new boolean[side * side];
        int[] qx = new int[side * side];
        int[] qz = new int[side * side];
        int head = 0, tail = 0;

        int originIdx = LAKE_SCAN * side + LAKE_SCAN;
        seen[originIdx] = true;
        qx[tail] = 0;
        qz[tail] = 0;
        tail++;

        List<int[]> out = new ArrayList<>(400);
        while (head < tail) {
            int dx = qx[head], dz = qz[head];
            head++;
            int g = cut(top, depth, seed, x + dx, z + dz, dx, dz);
            if (g >= line) continue;
            out.add(new int[]{x + dx, z + dz, g});

            for (int d = 0; d < 4; d++) {
                int nx = dx + (d == 0 ? 1 : d == 1 ? -1 : 0);
                int nz = dz + (d == 2 ? 1 : d == 3 ? -1 : 0);
                if (nx < -LAKE_SCAN || nx > LAKE_SCAN || nz < -LAKE_SCAN || nz > LAKE_SCAN) continue;
                int idx = (nx + LAKE_SCAN) * side + (nz + LAKE_SCAN);
                if (!seen[idx]) {
                    seen[idx] = true;
                    qx[tail] = nx;
                    qz[tail] = nz;
                    tail++;
                }
            }
        }
        return out;
    }

    /** Uniform double in [0, 1) drawn from the eruption seed and a feature salt. */
    private static double seedRand(long seed, long salt) {
        return SeedHash.rand01(SeedHash.mix(seed ^ salt));
    }

    /** Smooth value noise in [-1, 1] over square cells {@code cell} blocks across. */
    private static double noise2(long seed, double x, double z, double cell, long salt) {
        double fx = x / cell, fz = z / cell;
        int ix = (int) StrictMath.floor(fx), iz = (int) StrictMath.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3.0 - 2.0 * tx);
        tz = tz * tz * (3.0 - 2.0 * tz);
        double a = SeedHash.rand01(SeedHash.hash(seed, ix, iz, salt));
        double b = SeedHash.rand01(SeedHash.hash(seed, ix + 1, iz, salt));
        double c = SeedHash.rand01(SeedHash.hash(seed, ix, iz + 1, salt));
        double d = SeedHash.rand01(SeedHash.hash(seed, ix + 1, iz + 1, salt));
        double v = (a + (b - a) * tx) * (1.0 - tz) + (c + (d - c) * tx) * tz;
        return v * 2.0 - 1.0;
    }

    /**
     * Smooth periodic noise in [-1, 1] around the summit, sampled along a circle of radius {@code waves} in lattice
     * space so there is no seam at +-pi and no flower-like regular petals.
     */
    private static double ringNoise(long seed, double ux, double uz, double waves, long salt) {
        return noise2(seed, ux * waves, uz * waves, 1.0, salt);
    }

    /**
     * Smoothly bounds {@code v} strictly inside {@code [lo, hi]}, staying exact until within {@code margin} of either
     * end so the derivative never jumps and the crater outline stays monotonic along every ray.
     */
    private static double softClamp(double v, double lo, double hi, double margin) {
        if (v < lo + margin) {
            double ex = (lo + margin) - v;
            return (lo + margin) - margin * (ex / (ex + margin));
        }
        if (v > hi - margin) {
            double ex = v - (hi - margin);
            return (hi - margin) + margin * (ex / (ex + margin));
        }
        return v;
    }

    /** Polynomial C1 smooth maximum, blending only within {@code k} blocks of equality and exact outside. */
    private static double smoothMax(double a, double b, double k) {
        double h = StrictMath.max(k - StrictMath.abs(a - b), 0.0) / k;
        return StrictMath.max(a, b) + h * h * k * 0.25;
    }
}
