// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The counts of a comparison of the far view's columns with the real chunks' ({@link LodCompare}): how far the ground
 * is off, how often the surface shows another kind of block, how often water, ice and trees stand where the other has
 * none, over all the columns and biome by biome. Plain sums, with nothing of the game in them, so that a test can check
 * the arithmetic.
 */
public final class LodTally {

    /** The kinds of block a surface is sorted into, from far off: what tells one landscape from another. */
    public enum Kind { GRASS, DIRT, SNOW, SAND, ROCK, TERRACOTTA, WATER, ICE, TREE, OTHER;

        String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The sums of one set of columns: all of them, those on or off the map's grid, or one biome's. */
    static final class Group {
        long n, surfaceMiss, treeMiss, wetMiss, lodTree, chunkTree;
        double dy, absDy;

        void add(int dy, boolean surfaceMiss, boolean lodTree, boolean chunkTree, boolean wetMiss) {
            n++;
            this.dy += dy;
            absDy += Math.abs(dy);
            if (surfaceMiss) this.surfaceMiss++;
            if (lodTree != chunkTree) treeMiss++;
            if (lodTree) this.lodTree++;
            if (chunkTree) this.chunkTree++;
            if (wetMiss) this.wetMiss++;
        }

        double meanDy() { return n == 0 ? 0.0 : dy / n; }
        double meanAbsDy() { return n == 0 ? 0.0 : absDy / n; }
    }

    final Group all = new Group(), onGrid = new Group(), offGrid = new Group();
    final Map<String, Group> byBiome = new HashMap<>();
    /** Columns by the kind the far view shows (first index) and the kind the chunk shows (second). */
    final long[][] kinds = new long[Kind.values().length][Kind.values().length];
    private int[] absDy = new int[256];
    private int count;
    long coarseAbsDy, topDy, topAbsDy, lodWetOnly, chunkWetOnly, lodIce, chunkIce, bothIce, skipped;

    /**
     * Counts one column. {@code dy} is the far view's ground less the chunk's, read between the map's samples;
     * {@code coarseDy} the same read off the nearest sample; {@code topDy} the highest blocks', trees and water
     * included.
     */
    public void add(String biome, boolean grid, int dy, int coarseDy, int topDy, Kind lod, Kind chunk,
                    boolean lodTree, boolean chunkTree, boolean lodWet, boolean chunkWet, boolean lodIced, boolean chunkIced) {
        boolean surfaceMiss = lod != chunk, wetMiss = lodWet != chunkWet;
        all.add(dy, surfaceMiss, lodTree, chunkTree, wetMiss);
        (grid ? onGrid : offGrid).add(dy, surfaceMiss, lodTree, chunkTree, wetMiss);
        byBiome.computeIfAbsent(biome, k -> new Group()).add(dy, surfaceMiss, lodTree, chunkTree, wetMiss);
        kinds[lod.ordinal()][chunk.ordinal()]++;
        if (count == absDy.length) absDy = Arrays.copyOf(absDy, count * 2);
        absDy[count++] = Math.abs(dy);
        coarseAbsDy += Math.abs(coarseDy);
        this.topDy += topDy;
        topAbsDy += Math.abs(topDy);
        if (lodWet && !chunkWet) lodWetOnly++;
        if (chunkWet && !lodWet) chunkWetOnly++;
        if (lodIced) lodIce++;
        if (chunkIced) chunkIce++;
        if (lodIced && chunkIced) bothIce++;
    }

    /** A column that could not be read: its chunk not loaded. */
    public void skip() {
        skipped++;
    }

    public long columns() {
        return all.n;
    }

    /** The {@code q} quantile (0 to 1) of the ground's distance, in blocks. */
    int absDyQuantile(double q) {
        if (count == 0) return 0;
        int[] s = Arrays.copyOf(absDy, count);
        Arrays.sort(s);
        return s[Math.min(count - 1, (int) Math.floor(q * count))];
    }

    /** The share of columns whose ground is further off than {@code blocks}, in percent. */
    double shareOver(int blocks) {
        if (count == 0) return 0.0;
        int over = 0;
        for (int i = 0; i < count; i++) if (absDy[i] > blocks) over++;
        return 100.0 * over / count;
    }

    /** Of the columns whose chunk shows {@code chunk}, how many show something else from far off, in percent. */
    double missOf(Kind chunk) {
        long n = 0, same = 0;
        for (Kind lod : Kind.values()) {
            n += kinds[lod.ordinal()][chunk.ordinal()];
            if (lod == chunk) same += kinds[lod.ordinal()][chunk.ordinal()];
        }
        return n == 0 ? 0.0 : 100.0 * (n - same) / n;
    }

    long chunkCount(Kind chunk) {
        long n = 0;
        for (Kind lod : Kind.values()) n += kinds[lod.ordinal()][chunk.ordinal()];
        return n;
    }

    private static double pct(long part, long whole) {
        return whole == 0 ? 0.0 : 100.0 * part / whole;
    }

    /** The comparison as lines of plain text, for the log and the chat; {@code biomes} the commonest biomes to list. */
    public List<String> report(int biomes) {
        List<String> out = new ArrayList<>();
        long n = all.n;
        out.add(String.format(Locale.ROOT,
                "ground dy (far view less chunk): mean %+.2f, |dy| mean %.2f p50 %d p90 %d p99 %d max %d, over 2 %.1f%%, over 8 %.1f%%;"
                        + " on the 4-block grid |dy| %.2f (%d), off it %.2f (%d); nearest sample (detail 3+) |dy| %.2f;"
                        + " top with trees and water mean %+.2f |dy| %.2f",
                all.meanDy(), all.meanAbsDy(), absDyQuantile(0.5), absDyQuantile(0.9), absDyQuantile(0.99), absDyQuantile(1.0),
                shareOver(2), shareOver(8), onGrid.meanAbsDy(), onGrid.n, offGrid.meanAbsDy(), offGrid.n,
                n == 0 ? 0.0 : (double) coarseAbsDy / n, n == 0 ? 0.0 : (double) topDy / n, n == 0 ? 0.0 : (double) topAbsDy / n));
        StringBuilder miss = new StringBuilder(String.format(Locale.ROOT, "surface kind differs %.1f%%; by the chunk's kind:",
                pct(all.surfaceMiss, n)));
        for (Kind k : Kind.values()) {
            long c = chunkCount(k);
            if (c > 0) miss.append(String.format(Locale.ROOT, " %s %.1f%% of %d,", k.label(), missOf(k), c));
        }
        out.add(trim(miss));
        StringBuilder pairs = new StringBuilder("commonest misses (far view>chunk):");
        List<long[]> list = new ArrayList<>();
        for (Kind a : Kind.values()) {
            for (Kind b : Kind.values()) {
                long c = kinds[a.ordinal()][b.ordinal()];
                if (a != b && c > 0) list.add(new long[]{c, a.ordinal(), b.ordinal()});
            }
        }
        list.sort((p, q) -> Long.compare(q[0], p[0]));
        for (int i = 0; i < Math.min(12, list.size()); i++) {
            long[] p = list.get(i);
            pairs.append(' ').append(Kind.values()[(int) p[1]].label()).append('>').append(Kind.values()[(int) p[2]].label())
                    .append(' ').append(p[0]).append(',');
        }
        out.add(trim(pairs));
        out.add(String.format(Locale.ROOT,
                "water: wet here only %d, in the chunk only %d (%.1f%%); ice: here %d, chunk %d, both %d;"
                        + " trees: here %.1f%%, chunk %.1f%%, differ %.1f%%",
                lodWetOnly, chunkWetOnly, pct(all.wetMiss, n), lodIce, chunkIce, bothIce,
                pct(all.lodTree, n), pct(all.chunkTree, n), pct(all.treeMiss, n)));
        byBiome.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().n, a.getValue().n)).limit(biomes).forEach(e -> {
            Group g = e.getValue();
            out.add(String.format(Locale.ROOT,
                    "  %s: %d, dy %+.1f |dy| %.1f, surface differs %.1f%%, trees here %.0f%% chunk %.0f%% differ %.1f%%, water differs %.1f%%",
                    e.getKey(), g.n, g.meanDy(), g.meanAbsDy(), pct(g.surfaceMiss, g.n), pct(g.lodTree, g.n), pct(g.chunkTree, g.n),
                    pct(g.treeMiss, g.n), pct(g.wetMiss, g.n)));
        });
        return out;
    }

    private static String trim(StringBuilder sb) {
        int end = sb.length();
        if (end > 0 && sb.charAt(end - 1) == ',') sb.setLength(end - 1);
        return sb.toString();
    }
}
