// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Offline run of the lava model on a height grid (round 306, plan step 2). Test scope only, never in the jar.
 *
 * <p>Reads a height file in blocks, runs one basalt flow from a vent, and writes two pictures over a hill-shade of the
 * ground: the final lava thickness (molten plus frozen) and the time the lava first reached each column. It prints the
 * flow's length (the furthest column with lava, straight from the vent) and the ledger.
 *
 * <pre>
 * java LavaMapTool &lt;heights.txt|heights.png&gt; &lt;ventX&gt; &lt;ventZ&gt; &lt;Q m3/s&gt; &lt;hours&gt; &lt;outDir&gt; [seed] [pngBlocksPerLevel]
 * java LavaMapTool --cone &lt;outDir&gt;      writes cone.txt (a 300-block stratovolcano with radial noise) and runs on it
 * </pre>
 *
 * <p>The text format is a first line {@code width depth} and then {@code depth} lines of {@code width} heights in
 * blocks (whole numbers or decimals; the model's ground is the top surface of the column). A PNG is read as grey
 * levels, each level {@code pngBlocksPerLevel} blocks (default 1). One block is 10 m both ways. The effusion is the
 * prototype's: a rise over 72 model minutes (one game minute), an 8-hour decline, stopping at {@code hours}.
 */
public final class LavaMapTool {

    private static final double DX = 10.0;

    public static void main(String[] args) throws IOException {
        Locale.setDefault(Locale.ROOT);
        if (args.length >= 2 && args[0].equals("--cone")) {
            File out = new File(args[1]);
            out.mkdirs();
            File cone = new File(out, "cone.txt");
            int[] vent = writeCone(cone, 400, 99L);
            run(read(cone, 1.0), vent[0], vent[1], 15.0, 6.0, out, 306L, "cone");
            return;
        }
        if (args.length < 6) {
            System.out.println("usage: LavaMapTool <heights.txt|png> <ventX> <ventZ> <Q> <hours> <outDir> [seed] "
                    + "[pngBlocksPerLevel] | --cone <outDir>");
            return;
        }
        double perLevel = args.length > 7 ? Double.parseDouble(args[7]) : 1.0;
        File out = new File(args[5]);
        out.mkdirs();
        run(read(new File(args[0]), perLevel), Integer.parseInt(args[1]), Integer.parseInt(args[2]),
                Double.parseDouble(args[3]), Double.parseDouble(args[4]), out,
                args.length > 6 ? Long.parseLong(args[6]) : 306L, "flow");
    }

    /** Height grid in blocks, [z][x]. */
    static double[][] read(File f, double perLevel) throws IOException {
        if (f.getName().toLowerCase(Locale.ROOT).endsWith(".png")) {
            Raster r = ImageIO.read(f).getRaster();
            double[][] g = new double[r.getHeight()][r.getWidth()];
            for (int z = 0; z < r.getHeight(); z++) {
                for (int x = 0; x < r.getWidth(); x++) g[z][x] = r.getSample(x, z, 0) * perLevel;
            }
            return g;
        }
        try (BufferedReader in = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
            String[] head = in.readLine().trim().split("\\s+");
            int w = Integer.parseInt(head[0]), d = Integer.parseInt(head[1]);
            double[][] g = new double[d][w];
            for (int z = 0; z < d; z++) {
                String[] row = in.readLine().trim().split("\\s+");
                for (int x = 0; x < w; x++) g[z][x] = Double.parseDouble(row[x]);
            }
            return g;
        }
    }

    /**
     * A stratovolcano 300 blocks across on a plain: a concave cone {@code H (1 - r/R)^2} with H = 60 blocks (600 m,
     * flanks of 39 degrees at the top easing to nothing at the foot, a mean of 22 degrees), radial ridges and gullies
     * of up to 2 blocks from a seeded sum of angular waves growing with distance from the summit, and whole-block
     * steps as the game's ground has. Returns the vent: on the east flank, 40 blocks from the summit.
     */
    static int[] writeCone(File f, int size, long seed) throws IOException {
        java.util.Random rnd = new java.util.Random(seed);
        int waves = 12;
        int[] k = new int[waves];
        double[] phase = new double[waves], amp = new double[waves];
        for (int i = 0; i < waves; i++) {
            k[i] = 3 + rnd.nextInt(22);
            phase[i] = rnd.nextDouble() * 2 * Math.PI;
            amp[i] = 0.5 + rnd.nextDouble();
        }
        double sumAmp = 0;
        for (double a : amp) sumAmp += a;
        double cx = size / 2.0, cz = size / 2.0, radius = 150.0, peak = 60.0;
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8))) {
            w.println(size + " " + size);
            for (int z = 0; z < size; z++) {
                StringBuilder row = new StringBuilder();
                for (int x = 0; x < size; x++) {
                    double r = Math.hypot(x + 0.5 - cx, z + 0.5 - cz);
                    double theta = Math.atan2(z + 0.5 - cz, x + 0.5 - cx);
                    double y = 0.0;
                    if (r < radius) {
                        double s = 1.0 - r / radius;
                        double noise = 0.0;
                        for (int i = 0; i < waves; i++) noise += amp[i] * Math.sin(k[i] * theta + phase[i]);
                        y = peak * s * s + 2.0 * (noise / sumAmp) * Math.min(1.0, r / 30.0) * Math.min(1.0, s * 4.0);
                    }
                    if (x > 0) row.append(' ');
                    row.append((int) Math.floor(Math.max(0.0, y)));
                }
                w.println(row);
            }
        }
        return new int[]{(int) cx + 40, (int) cz};
    }

    static void run(double[][] heights, int vx, int vz, double q, double hours, File out, long seed, String name)
            throws IOException {
        int d = heights.length, w = heights[0].length;
        LavaGround ground = (x, z) -> x < 0 || z < 0 || x >= w || z >= d ? Double.NaN : heights[z][x] * DX;
        LavaGrid g = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), ground, new LavaSettings(), seed);
        g.addVent(vx, vz);
        double end = hours * 3600.0;
        g.setEffusion(new EffusionCurve(q, Math.min(4320.0, end), 8 * 3600.0, end));
        long t0 = System.nanoTime();
        int maxLive = 0;
        while (g.time() < end) {
            g.step();
            maxLive = Math.max(maxLive, g.liveCells());
        }
        long ns = System.nanoTime() - t0;

        double[][] thick = new double[d][w];
        double[][] first = new double[d][w];
        for (double[] row : first) java.util.Arrays.fill(row, Double.NaN);
        final double[] len = {0.0};
        final int[] cells = {0};
        g.visit((x, z, h, deposit, firstLava, live) -> {
            if (x < 0 || z < 0 || x >= w || z >= d) return;
            double t = h + deposit;
            thick[z][x] = t;
            first[z][x] = firstLava;
            if (t > 0.05) {
                cells[0]++;
                len[0] = Math.max(len[0], Math.hypot(x - vx, z - vz));
            }
        });
        double maxThick = 0.0;
        for (double[] row : thick) for (double v : row) maxThick = Math.max(maxThick, v);
        System.out.printf("%s: Q=%.1f m3/s for %.1f model h, emitted %.0f m3 (%.0f blocks), %d columns with lava, "
                        + "length %.0f blocks from the vent, thickest %.2f m, live at end %d (max %d), frozen %.0f "
                        + "%%, ledger error %.1e, %d substeps in %.1f s (%.0f ns per awake cell-substep)%n", name, q,
                hours, g.emitted(), g.emitted() / 1000.0, cells[0], len[0], maxThick, g.liveCells(), maxLive,
                100.0 * g.frozen() / g.emitted(), g.ledgerError(), g.substeps(), ns / 1e9,
                ns / (double) g.cellSteps());

        ImageIO.write(picture(heights, thick, maxThick, false, end), "png", new File(out, name + "_thickness.png"));
        ImageIO.write(picture(heights, first, end, true, end), "png", new File(out, name + "_arrival.png"));
    }

    /** Hill-shade of the ground with the field over it; thickness in reds to yellow, arrival from yellow to blue. */
    private static BufferedImage picture(double[][] heights, double[][] field, double top, boolean time, double end) {
        int d = heights.length, w = heights[0].length;
        BufferedImage img = new BufferedImage(w, d, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < d; z++) {
            for (int x = 0; x < w; x++) {
                double e = x + 1 < w ? heights[z][x + 1] : heights[z][x];
                double s = z + 1 < d ? heights[z + 1][x] : heights[z][x];
                double shade = 0.55 + 0.12 * (heights[z][x] - e) + 0.12 * (heights[z][x] - s)
                        + 0.25 * heights[z][x] / 80.0;
                shade = Math.max(0.15, Math.min(0.95, shade));
                int grey = (int) (shade * 255);
                int rgb = (grey << 16) | (grey << 8) | grey;
                double v = field[z][x];
                if (time ? !Double.isNaN(v) : v > 0.01) {
                    double u = time ? v / end : Math.sqrt(v / top);
                    u = Math.max(0.0, Math.min(1.0, u));
                    int r, gr, b;
                    if (time) { // yellow (early) to deep blue (late)
                        r = (int) (255 * (1 - u));
                        gr = (int) (220 * (1 - u) + 40 * u);
                        b = (int) (40 + 200 * u);
                    } else { // dark red (thin) to yellow-white (thick)
                        r = (int) (120 + 135 * Math.min(1.0, u * 1.5));
                        gr = (int) (230 * u);
                        b = (int) (60 * u * u);
                    }
                    rgb = (r << 16) | (gr << 8) | b;
                }
                img.setRGB(x, z, rgb);
            }
        }
        return img;
    }
}
