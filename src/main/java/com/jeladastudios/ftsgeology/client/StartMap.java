// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.volcano.VolcanoActivity;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoSetting;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefPreview;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The picture of the start place's map (round 416, {@link StartMapScreen}): square tiles of {@value #SIDE} dots, each dot
 * a column of the world asked on the preview's threads ({@link ReliefPreview}). A view is ordered in passes: first the
 * whole of it in blocks {@value #COARSE} dots wide, by height alone while the named places are still looked for and then
 * with the biomes; then at its own fineness; then the large volcanoes of its squares, whose mountains are drawn over the tiles already made; and close in ({@link #RIVER_DOT}) the valleys and
 * rivers, the dearest to ask. A tile once made is kept while the screen is open, so going back costs nothing. The screen
 * only uploads finished tiles and draws them.
 */
final class StartMap {

    /** Dots along a tile's side; the ground is read one dot past each side, for the shading. */
    static final int SIDE = 64;
    private static final int PAD = SIDE + 2;
    /** Blocks a dot covers at the finest; each level doubles it. */
    private static final int DOT0 = 4;
    private static final int LEVELS = 9;
    /** From this many blocks a dot down, the valleys and rivers are asked for too. */
    static final int RIVER_DOT = 8;
    /** Tiles kept at most, the farthest from the view let go first. */
    private static final int KEEP = 900;
    /** How often a tile's work may fail before it is left as it is. */
    private static final int TRIES = 3;
    /** Tiles handed to the graphics card in one frame at most. */
    private static final int UPLOADS = 12;

    /** Dots along the side of one block of the first, coarse passes. */
    private static final int COARSE = 8;

    private static final int SKETCH = 1, ROUGH = 2, FINE = 3, RIVERS = 4;

    private record Key(int level, int x, int z) {}

    /** A large volcano of the map: where it is, what kind (a language key's end) and how alive. */
    record Volcano(VolcanoField.Site site, String kind, VolcanoActivity activity, boolean alive) {}

    private final class Tile {
        final Key key;
        final int dot;
        /** How far it has been worked out: 0 not at all, else the last pass done. */
        volatile int done;
        /** How often its work has failed: after a few times it is left as it is, and the rest of the map goes on. */
        volatile int failed;
        float[] ground;
        int[] base;
        byte[] line;
        byte[] water;
        /** The finished dots waiting for the graphics card, or null. */
        volatile int[] pixels;
        DynamicTexture texture;

        Tile(Key key) {
            this.key = key;
            this.dot = DOT0 << key.level();
        }

        double x0() {
            return (double) key.x() * SIDE * dot;
        }

        double z0() {
            return (double) key.z() * SIDE * dot;
        }
    }

    private final ReliefPreview preview;
    private final long since = System.nanoTime();
    private final Map<Key, Tile> tiles = new ConcurrentHashMap<>();
    private final Map<Long, java.util.Optional<Volcano>> volcanoes = new ConcurrentHashMap<>();
    /** What is being worked on now, by tile or volcano square: not ordered a second time. */
    private final Set<Object> running = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicInteger seeking = new java.util.concurrent.atomic.AtomicInteger();
    /** How many volcano squares are being worked out now. */
    private final java.util.concurrent.atomic.AtomicInteger siting = new java.util.concurrent.atomic.AtomicInteger();
    private int level = -1;
    private double viewX, viewZ, halfW, halfH;
    /** The passes finished for the view as first shown, for the log. */
    private int logged;
    private volatile int left;

    StartMap(ReliefPreview preview) {
        this.preview = preview;
    }

    // === The screen's side =================================================

    /**
     * Orders what the view lacks, the most urgent first; whatever was ordered for an earlier view and not begun is taken
     * back. {@code perPixel} is how many blocks one of the monitor's own dots covers.
     */
    void look(double cx, double cz, double halfWidth, double halfHeight, double perPixel) {
        viewX = cx;
        viewZ = cz;
        halfW = halfWidth;
        halfH = halfHeight;
        level = level(perPixel);
        preview.drop();
        List<Tile> view = visible(level);
        if (preview.state() != ReliefPreview.State.READY) {
            int sketch = 0;
            for (Tile t : view) sketch += order(t, SKETCH);
            if (sketch == 0) log(1, "sketch");
            left = Math.max(1, sketch);
            return;
        }
        int waiting = 0;
        for (Tile t : view) waiting += order(t, ROUGH);
        if (waiting == 0) log(2, "first rough picture with biomes");
        for (Tile t : view) waiting += order(t, FINE);
        if (waiting == 0) log(4, "fine picture");
        waiting += volcanoOrders();
        if (waiting == 0) log(8, "volcanoes");
        if ((DOT0 << level) <= RIVER_DOT) {
            for (Tile t : view) waiting += order(t, RIVERS);
            if (waiting == 0) log(16, "valleys and rivers");
        }
        left = waiting;
        forget();
    }

    private void log(int bit, String what) {
        if ((logged & bit) != 0) return;
        logged |= bit;
        GeysersMod.LOGGER.info("Start map: {} after {} ms", what, (System.nanoTime() - since) / 1_000_000);
    }

    /** How much of the view is still to come, in pieces of work. */
    int left() {
        return left;
    }

    /** The level whose dots are the narrowest that still cover one and a half of the monitor's. */
    static int level(double perPixel) {
        int l = 0;
        while (l < LEVELS - 1 && (DOT0 << l) < perPixel * 1.5) l++;
        return l;
    }

    private List<Tile> visible(int lv) {
        double side = (double) SIDE * (DOT0 << lv);
        int x0 = (int) Math.floor((viewX - halfW) / side), x1 = (int) Math.floor((viewX + halfW) / side);
        int z0 = (int) Math.floor((viewZ - halfH) / side), z1 = (int) Math.floor((viewZ + halfH) / side);
        List<Tile> out = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) out.add(tiles.computeIfAbsent(new Key(lv, x, z), Tile::new));
        }
        return out;
    }

    /** 1 where the tile is not yet that far, its work ordered unless it is being done; 0 where it is. */
    private int order(Tile t, int want) {
        if (t.done >= want || t.failed >= TRIES) return 0;
        if (running.contains(t)) return 1;
        double half = SIDE * t.dot * 0.5;
        long away = (long) Math.hypot(t.x0() + half - viewX, t.z0() + half - viewZ);
        preview.work(want * 1_000_000_000_000L + away, () -> {
            if (!running.add(t)) return;
            try {
                if (t.done >= want) return;
                if (want <= ROUGH) coarse(t, want == SKETCH);
                else gather(t, want == RIVERS);
            } catch (com.jeladastudios.ftsgeology.volcano.VolcanoField.GivenUp e) {
                throw e;
            } catch (RuntimeException | Error e) {
                t.failed++;
                throw e;
            } finally {
                running.remove(t);
            }
        });
        return 1;
    }

    private int volcanoOrders() {
        int size = preview.volcanoCell(), waiting = 0;
        int x0 = (int) Math.floor((viewX - halfW) / size), x1 = (int) Math.floor((viewX + halfW) / size);
        int z0 = (int) Math.floor((viewZ - halfH) / size), z1 = (int) Math.floor((viewZ + halfH) / size);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                long k = cell(x, z);
                if (volcanoes.containsKey(k)) continue;
                waiting++;
                if (running.contains(k)) continue;
                int cx = x, cz = z;
                long away = (long) Math.hypot((x + 0.5) * size - viewX, (z + 0.5) * size - viewZ);
                // Between the fine picture and the rivers.
                preview.work(FINE * 1_000_000_000_000L + 500_000_000_000L + away, () -> {
                    // Never on every thread at once: a square can take many seconds, and a view moved meanwhile, or a
                    // click, wants its answer now. One turned away here is ordered again with the next look.
                    if (siting.incrementAndGet() > Math.max(1, preview.threads() - 2) || !running.add(k)) {
                        siting.decrementAndGet();
                        return;
                    }
                    try {
                        if (!volcanoes.containsKey(k)) volcano(k, cx, cz);
                    } catch (VolcanoField.GivenUp e) {
                        throw e;
                    } catch (RuntimeException | Error e) {
                        // The map does without this square's rather than ask for it for ever.
                        volcanoes.put(k, java.util.Optional.empty());
                        throw e;
                    } finally {
                        running.remove(k);
                        siting.decrementAndGet();
                    }
                });
            }
        }
        return waiting;
    }

    private static long cell(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** Draws the view: the tiles other views left, the coarser first, and over them its own. {@code drawer} puts a tile's square up. */
    void draw(Drawer drawer) {
        if (level < 0) return;
        int[] uploads = {UPLOADS};
        for (int lv = Math.min(LEVELS - 1, level + 3); lv >= level; lv--) {
            double side = (double) SIDE * (DOT0 << lv);
            int x0 = (int) Math.floor((viewX - halfW) / side), x1 = (int) Math.floor((viewX + halfW) / side);
            int z0 = (int) Math.floor((viewZ - halfH) / side), z1 = (int) Math.floor((viewZ + halfH) / side);
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    Tile t = tiles.get(new Key(lv, x, z));
                    if (t == null || !upload(t, uploads)) continue;
                    drawer.tile(t.texture.getId(), t.x0(), t.z0(), side);
                }
            }
        }
    }

    interface Drawer {
        void tile(int texture, double x, double z, double side);
    }

    private static boolean upload(Tile t, int[] uploads) {
        int[] p = t.pixels;
        if (p != null && uploads[0] > 0) {
            uploads[0]--;
            t.pixels = null;
            if (t.texture == null) t.texture = new DynamicTexture(SIDE, SIDE, false);
            NativeImage image = t.texture.getPixels();
            for (int z = 0; z < SIDE; z++) for (int x = 0; x < SIDE; x++) image.setPixelRGBA(x, z, p[z * SIDE + x]);
            t.texture.upload();
        }
        return t.texture != null;
    }

    /** Lets the tiles farthest from the view go once there are too many. */
    private void forget() {
        if (tiles.size() <= KEEP) return;
        List<Tile> all = new ArrayList<>(tiles.values());
        all.sort(Comparator.comparingDouble(t -> -Math.hypot(t.x0() - viewX, t.z0() - viewZ) - 1e7 * Math.abs(t.key.level() - level)));
        for (Tile t : all) {
            if (tiles.size() <= KEEP * 3 / 4) return;
            if (running.contains(t) || t.key.level() == level) continue;
            tiles.remove(t.key);
            if (t.texture != null) t.texture.close();
            t.texture = null;
        }
    }

    void close() {
        for (Tile t : tiles.values()) {
            if (t.texture != null) t.texture.close();
            t.texture = null;
        }
        tiles.clear();
        volcanoes.clear();
    }

    List<Volcano> volcanoes() {
        List<Volcano> out = new ArrayList<>();
        for (var v : volcanoes.values()) v.ifPresent(out::add);
        return out;
    }

    // === The preview's threads =============================================

    private void volcano(long k, int cx, int cz) {
        VolcanoField.Site s = preview.volcano(cx, cz);
        if (preview.closed()) return;
        if (s == null) {
            volcanoes.put(k, java.util.Optional.empty());
            return;
        }
        volcanoes.put(k, java.util.Optional.of(new Volcano(s, s.kindKey(), s.activity(),
                s.setting() == VolcanoSetting.LAND || s.setting() == VolcanoSetting.ISLAND)));
        if (s.setting() != VolcanoSetting.LAND) return;
        // Its mountain over the tiles made before it was known.
        for (Tile t : tiles.values()) {
            if (t.done >= FINE && near(t, s)) paint(t);
        }
    }

    private static boolean near(Tile t, VolcanoField.Site s) {
        double side = SIDE * t.dot, r = s.reach() + 2.0 * t.dot;
        return s.x() + r > t.x0() && s.x() - r < t.x0() + side && s.z() + r > t.z0() && s.z() - r < t.z0() + side;
    }

    /** A tile's first picture: one column for every {@value #COARSE} dots each way. */
    private void coarse(Tile t, boolean sketch) {
        int n = SIDE / COARSE, pad = n + 2, step = t.dot * COARSE;
        int x0 = (int) t.x0() + step / 2, z0 = (int) t.z0() + step / 2;
        float[] g = new float[pad * pad];
        for (int j = 0; j < pad; j++) {
            if (preview.closed()) return;
            for (int i = 0; i < pad; i++) {
                int x = x0 + (i - 1) * step, z = z0 + (j - 1) * step;
                g[j * pad + i] = (float) (sketch ? preview.sketch(x, z) : preview.coarse(x, z));
            }
        }
        int[] out = new int[SIDE * SIDE];
        for (int j = 0; j < n; j++) {
            if (preview.closed()) return;
            for (int i = 0; i < n; i++) {
                int p = (j + 1) * pad + i + 1, x = x0 + i * step, z = z0 + j * step;
                float h = g[p];
                int base = h < ReliefGround.SEA ? 0 : sketch ? StartMapColours.height(h) : StartMapColours.of(preview.biome(x, z, h), x, (int) h, z);
                double fall = ((g[p + 1] - g[p - 1]) + (g[p + pad] - g[p - pad])) / (2.0 * step);
                int c = StartMapColours.dot(h, base, fall, 0, false, false, (byte) 0, step);
                for (int k = 0; k < COARSE; k++) java.util.Arrays.fill(out, (j * COARSE + k) * SIDE + i * COARSE, (j * COARSE + k) * SIDE + (i + 1) * COARSE, c);
            }
        }
        synchronized (t) {
            if (t.done >= FINE) return;
            t.pixels = out;
            t.done = sketch ? SKETCH : ROUGH;
        }
    }

    /** Asks the world for a tile's columns, and paints it. */
    private void gather(Tile t, boolean rivers) {
        float[] g = new float[PAD * PAD];
        int[] base = t.base != null ? t.base : new int[SIDE * SIDE];
        byte[] line = t.line != null ? t.line : new byte[SIDE * SIDE];
        byte[] water = new byte[SIDE * SIDE];
        int x0 = (int) t.x0() + t.dot / 2, z0 = (int) t.z0() + t.dot / 2;
        for (int j = 0; j < PAD; j++) {
            if (preview.closed()) return;
            for (int i = 0; i < PAD; i++) {
                int x = x0 + (i - 1) * t.dot, z = z0 + (j - 1) * t.dot;
                g[j * PAD + i] = (float) (rivers ? preview.exact(x, z) : preview.coarse(x, z));
            }
        }
        if (t.base == null) {
            // One row and column more than the tile has, for the borders' lines.
            long[] plate = new long[(SIDE + 1) * (SIDE + 1)];
            FaultType[] type = new FaultType[plate.length];
            for (int j = 0; j <= SIDE; j++) {
                if (preview.closed()) return;
                for (int i = 0; i <= SIDE; i++) {
                    PlateSample p = preview.plate(x0 + i * t.dot, z0 + j * t.dot);
                    plate[j * (SIDE + 1) + i] = p.plateId();
                    type[j * (SIDE + 1) + i] = p.faultType();
                }
            }
            for (int j = 0; j < SIDE; j++) {
                if (preview.closed()) return;
                for (int i = 0; i < SIDE; i++) {
                    int k = j * (SIDE + 1) + i;
                    if (plate[k] != plate[k + 1] || plate[k] != plate[k + SIDE + 1]) line[j * SIDE + i] = (byte) (type[k].ordinal() + 1);
                }
            }
        }
        for (int j = 0; j < SIDE; j++) {
            if (preview.closed()) return;
            for (int i = 0; i < SIDE; i++) {
                int x = x0 + i * t.dot, z = z0 + j * t.dot, k = j * SIDE + i;
                float h = g[(j + 1) * PAD + i + 1];
                // The sea needs no biome; land the valleys lowered under it keeps the colour it had. With the valleys the
                // biomes the landform lays are asked for again, of the finished ground.
                if ((base[k] == 0 || rivers) && h >= ReliefGround.SEA) base[k] = StartMapColours.of(preview.biome(x, z, h, rivers), x, (int) h, z);
                if (rivers && preview.rivers() && h >= ReliefGround.SEA - 8) {
                    RiverNetwork.At at = preview.river(x, z);
                    if (at != null && (at.lake() ? at.distance() <= at.halfWidth() : at.distance() <= Math.max(at.halfWidth(), t.dot * 0.55))
                            && !at.strand()) water[k] = 1;
                }
            }
        }
        fill(base, g);
        t.ground = g;
        t.base = base;
        t.line = line;
        t.water = water;
        t.done = rivers ? RIVERS : FINE;
        paint(t);
    }

    /** Land the climate gave no colour of its own takes its nearest neighbour's. */
    private static void fill(int[] base, float[] ground) {
        int[] from = base.clone();
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                if (from[j * SIDE + i] != 0 || ground[(j + 1) * PAD + i + 1] < ReliefGround.SEA) continue;
                int c = 0;
                for (int r = 1; r <= 12 && c == 0; r++) {
                    if (i >= r) c = from[j * SIDE + i - r];
                    if (c == 0 && i + r < SIDE) c = from[j * SIDE + i + r];
                    if (c == 0 && j >= r) c = from[(j - r) * SIDE + i];
                    if (c == 0 && j + r < SIDE) c = from[(j + r) * SIDE + i];
                }
                base[j * SIDE + i] = c == 0 ? StartMapColours.PLAIN : c;
            }
        }
    }

    /** A tile's dots from what was asked: any volcano's mountain over the ground, then the light and the colours. */
    private void paint(Tile t) {
        // One at a time: whoever paints last knows every volcano known when it began.
        synchronized (t) {
            t.pixels = dots(t);
        }
    }

    private int[] dots(Tile t) {
        float[] g = t.ground;
        List<VolcanoField.Site> near = null;
        for (var v : volcanoes.values()) {
            if (v.isEmpty() || v.get().site().setting() != VolcanoSetting.LAND || !near(t, v.get().site())) continue;
            if (near == null) near = new ArrayList<>();
            near.add(v.get().site());
        }
        boolean[] cone = null;
        if (near != null) {
            g = g.clone();
            cone = new boolean[g.length];
            int x0 = (int) t.x0() - t.dot / 2, z0 = (int) t.z0() - t.dot / 2;
            for (VolcanoField.Site s : near) {
                for (int j = 0; j < PAD; j++) {
                    for (int i = 0; i < PAD; i++) {
                        int x = x0 + i * t.dot, z = z0 + j * t.dot;
                        if (Math.hypot(x - s.x(), z - s.z()) > s.reach()) continue;
                        float was = g[j * PAD + i];
                        g[j * PAD + i] = (float) preview.withVolcano(s, x, z, was);
                        cone[j * PAD + i] |= g[j * PAD + i] > was + 12;
                    }
                }
            }
        }
        int[] out = new int[SIDE * SIDE];
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                int k = j * SIDE + i, p = (j + 1) * PAD + i + 1;
                double fall = ((g[p + 1] - g[p - 1]) + (g[p + PAD] - g[p - PAD])) / (2.0 * t.dot);
                double steep = Math.hypot(g[p + 1] - g[p - 1], g[p + PAD] - g[p - PAD]) / (2.0 * t.dot);
                out[k] = StartMapColours.dot(g[p], t.base[k], fall, steep, t.water[k] != 0 && !(cone != null && cone[p]),
                        cone != null && cone[p], t.line[k], t.dot);
            }
        }
        return out;
    }

    // === What stands at a point ============================================

    /** What the screen says of the column under the mouse. */
    record Point(int x, int z, int y, Holder<Biome> biome, boolean sea, FaultType border) {}

    /** Asks what a column is, ahead of the picture's own work; {@code to} gets it on one of the preview's threads. */
    void ask(int x, int z, double near, java.util.function.Consumer<Point> to) {
        preview.work(1, () -> {
            double h = preview.coarse(x, z);
            PlateSample p = preview.plate(x, z);
            boolean sea = h < ReliefGround.SEA;
            to.accept(new Point(x, z, (int) Math.floor(h), sea ? null : preview.biome(x, z, h), sea,
                    p.faultType() != FaultType.INTERIOR && p.faultDistance() <= near ? p.faultType() : null));
        });
    }

    /** Looks for the fit place nearest a column; {@code to} gets it, or null, on one of the preview's threads. */
    void fit(int x, int z, java.util.function.Consumer<ReliefPreview.Spot> to) {
        preview.work(0, () -> {
            seeking.incrementAndGet();
            ReliefPreview.Spot s = null;
            try {
                s = preview.fit(x, z);
            } finally {
                seeking.decrementAndGet();
                if (!preview.closed()) to.accept(s);
            }
        });
    }

    /** Whether a search for a fit place is under way (one ordered and not begun is taken back by {@link #look}). */
    boolean seeking() {
        return seeking.get() > 0;
    }
}
