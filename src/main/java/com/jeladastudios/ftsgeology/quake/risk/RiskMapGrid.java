// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The hazard map's grid and picture ({@code /geology risk map}): how a radius and a step make a grid of cells, the
 * colour band each score falls in, and the picture drawn from the cells with its legend, all in code (no texture, no
 * font file: the legend's letters are a small pixel font drawn here). Pure: no game classes, so it can be tried in a
 * test.
 *
 * <p>The grid is square, centred on the place asked for, {@code n} cells a side, a cell every {@code step} blocks, at
 * most {@link #MOST_CELLS} a side: where the radius over the step would make more, the step is made larger until it
 * fits, and the map says so. Row 0 is the north edge (the smallest z), column 0 the west edge (the smallest x), so the
 * picture has north up as the game's map does.</p>
 */
public final class RiskMapGrid {

    private RiskMapGrid() {}

    /** The most cells a side. */
    public static final int MOST_CELLS = 256;
    /** The largest radius, blocks. */
    public static final int MOST_RADIUS = 8192;

    /** A grid: cells a side, the step between them as used, and the west and north edges' cell centres. */
    public record Grid(int n, int step, int x0, int z0) {
        public int x(int col) { return x0 + col * step; }
        public int z(int row) { return z0 + row * step; }
        public int cells() { return n * n; }
    }

    /** The grid for a radius and a step round a centre: the step raised where the cells a side would pass the most. */
    public static Grid grid(int centreX, int centreZ, int radius, int step) {
        int r = Math.max(0, Math.min(MOST_RADIUS, radius));
        int s = Math.max(1, step);
        int half = r / s;
        if (2 * half + 1 > MOST_CELLS) {
            s = (int) Math.ceil(r / (double) ((MOST_CELLS - 1) / 2));
            half = r / s;
        }
        int n = 2 * half + 1;
        return new Grid(n, s, centreX - half * s, centreZ - half * s);
    }

    /** The score bands' lower edges; the last band runs to 100. */
    public static final double[] BANDS = {0, 5, 10, 15, 20, 30, 40, 60};
    /** Each band's colour, green for the lowest to dark red for the highest. */
    public static final int[] BAND_RGB = {0x1A9850, 0x66BD63, 0xA6D96A, 0xD9EF8B, 0xFEE08B, 0xFDAE61, 0xF46D43, 0xA50026};

    /** The band a score falls in, 0 to {@code BANDS.length - 1}; -1 for no number. */
    public static int band(double score) {
        if (Double.isNaN(score)) return -1;
        int b = 0;
        for (int i = 0; i < BANDS.length; i++) if (score >= BANDS[i]) b = i;
        return b;
    }

    /** A band's label, e.g. "10-15", the last "60-100". */
    public static String bandLabel(int b) {
        String hi = b + 1 < BANDS.length ? fmt(BANDS[b + 1]) : "100";
        return fmt(BANDS[b]) + "-" + hi;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }

    // === The picture =========================================================

    /** What a cell is drawn with: its score, whether its ground was read, whether it lies on a plate boundary. */
    public record Cell(double score, boolean groundRead, boolean onBoundary) {}

    /** A point to mark: a house (black square) or the centre (white cross) or an epicentre (red cross). */
    public record Mark(int x, int z, int kind) {
        public static final int HOUSE = 0, CENTRE = 1, EPICENTRE = 2;
    }

    private static final int LEGEND_W = 240, TEXT = 2, BORDER = 8;

    /** Pixels a cell, so the map is some six to eight hundred pixels across. */
    public static int pixels(int n) {
        return Math.max(1, Math.min(12, 768 / Math.max(1, n)));
    }

    /**
     * The picture: the cells coloured by their band (a cell whose ground was not read hatched, as its L counts 0
     * there), plate boundary cells purple, the marks, and the legend at the right with the bands, what the hatching
     * and the marks mean, and the lines given ({@code notes}: the grid's place and step).
     */
    public static BufferedImage draw(Grid g, Cell[] cells, java.util.List<Mark> marks, java.util.List<String> notes) {
        int px = pixels(g.n());
        int side = g.n() * px;
        int legendH = (BANDS.length + 9 + notes.size()) * 7 * TEXT + 40;
        int h = Math.max(side, legendH) + 2 * BORDER;
        int w = side + LEGEND_W + 3 * BORDER;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        fill(img, 0, 0, w, h, 0xF4F4F4);
        for (int row = 0; row < g.n(); row++) {
            for (int col = 0; col < g.n(); col++) {
                Cell c = cells[row * g.n() + col];
                int x = BORDER + col * px, y = BORDER + row * px;
                int rgb = c == null || band(c.score()) < 0 ? 0x808080 : BAND_RGB[band(c.score())];
                if (c != null && c.onBoundary()) rgb = 0x6A3D9A;
                fill(img, x, y, px, px, rgb);
                if (c != null && !c.groundRead() && !c.onBoundary()) {
                    // Hatched: every fourth diagonal of the map darkened, so a run of unread cells shows stripes.
                    for (int yy = 0; yy < px; yy++) {
                        for (int xx = 0; xx < px; xx++) {
                            if (Math.floorMod(x + xx + y + yy, 6) < 2) img.setRGB(x + xx, y + yy, darker(rgb));
                        }
                    }
                }
            }
        }
        for (Mark m : marks) {
            double col = (m.x() - g.x0()) / (double) g.step(), row = (m.z() - g.z0()) / (double) g.step();
            int cx = BORDER + (int) Math.round(col * px + px / 2.0), cy = BORDER + (int) Math.round(row * px + px / 2.0);
            if (cx < BORDER || cy < BORDER || cx >= BORDER + side || cy >= BORDER + side) continue;
            switch (m.kind()) {
                case Mark.HOUSE -> {
                    fill(img, cx - 3, cy - 3, 7, 7, 0x000000);
                    fill(img, cx - 1, cy - 1, 3, 3, 0xFFFFFF);
                }
                case Mark.CENTRE -> {
                    fill(img, cx - 6, cy - 1, 13, 3, 0xFFFFFF);
                    fill(img, cx - 1, cy - 6, 3, 13, 0xFFFFFF);
                    fill(img, cx - 5, cy, 11, 1, 0x000000);
                    fill(img, cx, cy - 5, 1, 11, 0x000000);
                }
                default -> {
                    for (int d = -6; d <= 6; d++) {
                        fill(img, cx + d - 1, cy + d - 1, 3, 3, 0xD7191C);
                        fill(img, cx + d - 1, cy - d - 1, 3, 3, 0xD7191C);
                    }
                }
            }
        }
        // The legend.
        int lx = side + 2 * BORDER, ly = BORDER;
        int line = 7 * TEXT;
        text(img, "RISK, BARE PLACE", lx, ly, 0x000000);
        ly += line;
        text(img, "D=1 H=0 NO ISOLATOR", lx, ly, 0x404040);
        ly += line + 4;
        for (int b = BANDS.length - 1; b >= 0; b--) {
            fill(img, lx, ly - 1, 16, 5 * TEXT + 2, BAND_RGB[b]);
            text(img, bandLabel(b), lx + 22, ly, 0x000000);
            ly += line;
        }
        ly += 4;
        fill(img, lx, ly - 1, 16, 5 * TEXT + 2, 0xFEE08B);
        for (int yy = 0; yy < 5 * TEXT + 2; yy++) {
            for (int xx = 0; xx < 16; xx++) if (Math.floorMod(lx + xx + ly - 1 + yy, 6) < 2) img.setRGB(lx + xx, ly - 1 + yy, darker(0xFEE08B));
        }
        text(img, "GROUND NOT READ, L=0", lx + 22, ly, 0x000000);
        ly += line;
        fill(img, lx, ly - 1, 16, 5 * TEXT + 2, 0x6A3D9A);
        text(img, "PLATE BOUNDARY", lx + 22, ly, 0x000000);
        ly += line;
        fill(img, lx + 4, ly + 1, 7, 7, 0x000000);
        fill(img, lx + 6, ly + 3, 3, 3, 0xFFFFFF);
        text(img, "MARKED HOUSE", lx + 22, ly, 0x000000);
        ly += line;
        fill(img, lx + 2, ly + 3, 11, 3, 0x000000);
        fill(img, lx + 6, ly - 1, 3, 11, 0x000000);
        text(img, "CENTRE", lx + 22, ly, 0x000000);
        ly += line;
        for (int d = -4; d <= 4; d++) {
            fill(img, lx + 7 + d, ly + 4 + d, 2, 2, 0xD7191C);
            fill(img, lx + 7 + d, ly + 4 - d, 2, 2, 0xD7191C);
        }
        text(img, "LAST EPICENTRE", lx + 22, ly, 0x000000);
        ly += line + 4;
        text(img, "NORTH UP", lx, ly, 0x404040);
        ly += line;
        for (String s : notes) {
            text(img, s, lx, ly, 0x404040);
            ly += line;
        }
        return img;
    }

    private static int darker(int rgb) {
        int r = (rgb >> 16) & 0xFF, gg = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return ((r * 3 / 5) << 16) | ((gg * 3 / 5) << 8) | (b * 3 / 5);
    }

    private static void fill(BufferedImage img, int x, int y, int w, int h, int rgb) {
        for (int yy = Math.max(0, y); yy < Math.min(img.getHeight(), y + h); yy++) {
            for (int xx = Math.max(0, x); xx < Math.min(img.getWidth(), x + w); xx++) img.setRGB(xx, yy, rgb);
        }
    }

    // === A small pixel font for the legend ===================================

    /** Each character as five rows of three pixels, top first. Lower case is drawn as upper case. */
    private static final Map<Character, String> GLYPHS = new HashMap<>();

    static {
        String[] g = {
                "0111101101101111", "1010110010010111", "2111001111100111", "3111001111001111", "4101101111001001",
                "5111100111001111", "6111100111101111", "7111001001010010", "8111101111101111", "9111101111001111",
                "A010101111101101", "B110101110101110", "C011100100100011", "D110101101101110", "E111100110100111",
                "F111100110100100", "G011100101101011", "H101101111101101", "I111010010010111", "J001001001101010",
                "K101101110101101", "L100100100100111", "M101111111101101", "N110101101101101", "O010101101101010",
                "P110101110100100", "Q010101101110011", "R110101110101101", "S011100010001110", "T111010010010010",
                "U101101101101111", "V101101101101010", "W101101111111101", "X101101010101101", "Y101101010010010",
                "Z111001010100111", ".000000000000010", "-000000111000000", ":000010000010000", "/001001010100100",
                "%101001010100101", "(010100100100010", ")010001001001010", ",000000000010100", "=000111000111000",
                "+000010111010000", "<001010100010001", " 000000000000000"};
        for (String s : g) GLYPHS.put(s.charAt(0), s.substring(1));
    }

    /** Whether the font draws a character (upper or lower case); others are drawn as a space. */
    public static boolean drawable(char c) {
        return GLYPHS.containsKey(Character.toUpperCase(c));
    }

    /** Writes a line in the pixel font, {@link #TEXT} times its size, its top left at x, y. */
    static void text(BufferedImage img, String s, int x, int y, int rgb) {
        for (int i = 0; i < s.length(); i++) {
            String bits = GLYPHS.getOrDefault(Character.toUpperCase(s.charAt(i)), GLYPHS.get(' '));
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if (bits.charAt(row * 3 + col) == '1') fill(img, x + col * TEXT, y + row * TEXT, TEXT, TEXT, rgb);
                }
            }
            x += 4 * TEXT;
        }
    }
}
