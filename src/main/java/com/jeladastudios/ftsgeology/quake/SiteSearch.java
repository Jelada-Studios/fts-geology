// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The scoring of {@code /geology experiment findsite} ({@link ExperimentSiteFinder}): which shifts of a plan's whole
 * layout to try, in what order, and how good the sites of one shift are by the rules {@code run} checks a site with
 * ({@link ExperimentRun}: no water on it, no ground round it more than {@link ExperimentRun#MOST_WALL} over the middle,
 * the highest top at most the plan's {@code max_spread} over the lowest). Pure: it is handed each site's ground as a
 * few numbers ({@link Patch}); the finder reads them from the world's generator.
 */
public final class SiteSearch {

    private SiteSearch() {}

    /** Why a site is refused, in the order {@code run} asks: none, water, a wall round the patch, a slope. */
    public static final int OK = 0, WATER = 1, WALL = 2, SLOPE = 3;

    /**
     * A site's ground as sampled: the lowest and highest top round it, the top at its middle (where the house's patch is
     * cut level), and whether water stands on any of it.
     */
    public record Patch(int low, int high, int middle, boolean wet) {

        /** How far the highest top stands over the middle. */
        public int wall() {
            return high - middle;
        }

        /** How far the highest top stands over the lowest. */
        public int spread() {
            return high - low;
        }
    }

    /** A site's patch from its sampled tops and wet columns; {@code middle} is the index of its middle column. */
    public static Patch patch(int[] tops, boolean[] wet, int middle) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        boolean anyWet = false;
        for (int i = 0; i < tops.length; i++) {
            low = Math.min(low, tops[i]);
            high = Math.max(high, tops[i]);
            anyWet |= wet[i];
        }
        return new Patch(low, high, tops[middle], anyWet);
    }

    /** Why a site is refused ({@link #OK} where it is not). */
    public static int refusal(Patch p, int mostWall, int mostSpread) {
        if (p.wet()) return WATER;
        if (p.wall() > mostWall) return WALL;
        if (p.spread() > mostSpread) return SLOPE;
        return OK;
    }

    /**
     * One shift of the whole layout and how its sites stand: how many would be taken, how many refused for water, a
     * wall or a slope, by how many blocks in all the walls and slopes go over their limits ({@code excess}), the
     * largest wall and spread of any site, and how far the shift moves the layout, blocks.
     */
    public record Score(int dx, int dz, int accepted, int sites, int water, int walls, int slopes, int excess,
                        int worstWall, int worstSpread) {

        public double distance() {
            return Math.hypot(dx, dz);
        }

        public boolean allTaken() {
            return accepted == sites;
        }
    }

    /** The score of a shift from its sites' patches. */
    public static Score score(int dx, int dz, List<Patch> patches, int mostWall, int mostSpread) {
        int accepted = 0, water = 0, walls = 0, slopes = 0, excess = 0, worstWall = 0, worstSpread = 0;
        for (Patch p : patches) {
            worstWall = Math.max(worstWall, p.wall());
            worstSpread = Math.max(worstSpread, p.spread());
            switch (refusal(p, mostWall, mostSpread)) {
                case OK -> accepted++;
                case WATER -> water++;
                case WALL -> walls++;
                default -> slopes++;
            }
            if (!p.wet()) excess += Math.max(0, p.wall() - mostWall) + Math.max(0, p.spread() - mostSpread);
        }
        return new Score(dx, dz, accepted, patches.size(), water, walls, slopes, excess, worstWall, worstSpread);
    }

    /** Best first: the most sites taken, then the least over the limits, then the nearest, then the flattest. */
    public static final Comparator<Score> BEST = Comparator.comparingInt((Score s) -> -s.accepted())
            .thenComparingInt(s -> s.water() == 0 ? 0 : 1)
            .thenComparingInt(Score::excess)
            .thenComparingDouble(Score::distance)
            .thenComparingInt(Score::worstSpread);

    /** Keeps the {@code most} best scores in {@code best}, best first. */
    public static void keep(List<Score> best, Score s, int most) {
        int i = 0;
        while (i < best.size() && BEST.compare(best.get(i), s) <= 0) i++;
        if (i >= most) return;
        best.add(i, s);
        while (best.size() > most) best.remove(best.size() - 1);
    }

    /** The grid's step for a radius: a whole number of chunks, at least two, some thirty steps out to the radius. */
    public static int step(int radius) {
        return Math.max(32, radius / 30 / 16 * 16);
    }

    /**
     * The shifts to try out to {@code radius} blocks, {@code step} apart on a square grid (a whole number of chunks, so
     * every site moves with the layout from a chunk's middle to a chunk's middle): nearest first, the plan's own place
     * (no shift) the very first, those at one distance in a fixed turn from east.
     */
    public static List<int[]> shifts(int radius, int step) {
        List<int[]> out = new ArrayList<>();
        int n = radius / step;
        long r2 = (long) radius * radius;
        for (int i = -n; i <= n; i++) {
            for (int j = -n; j <= n; j++) {
                long dx = (long) i * step, dz = (long) j * step;
                if (dx * dx + dz * dz <= r2) out.add(new int[]{(int) dx, (int) dz});
            }
        }
        out.sort(Comparator.comparingLong((int[] s) -> (long) s[0] * s[0] + (long) s[1] * s[1])
                .thenComparingDouble(s -> Math.atan2(s[1], s[0])));
        return out;
    }

    /**
     * A plan's JSON text with its epicentre moved by {@code dx}, {@code dz} to {@code x}, {@code z}, and its houses put
     * on {@code side} of the line where that is not 0.
     */
    public static String moved(String json, int dx, int dz, int x, int z, int side) {
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        if (o.has("fault_line")) {
            JsonArray line = o.getAsJsonArray("fault_line");
            JsonArray shifted = new JsonArray();
            for (int i = 0; i < line.size(); i++) shifted.add(line.get(i).getAsDouble() + (i % 2 == 0 ? dx : dz));
            o.add("fault_line", shifted);
        } else {
            JsonArray at = new JsonArray();
            at.add(x);
            at.add(z);
            o.add("epicentre", at);
        }
        if (side != 0) o.addProperty("side", side);
        o.addProperty("note_findsite", "Moved by /geology experiment findsite by " + dx + " " + dz + " blocks.");
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o) + "\n";
    }
}
