// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.quake.risk.RiskMapGrid;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The hazard map ({@code /geology risk map <radius> <step>}): the student's risk score for a bare place, and its terms,
 * on a grid round the place asked for, written as a picture and a table to {@code config/fts_geology/experiments/maps/}.
 *
 * <p>Each cell is read as {@code /geology risk} reads a bare place (D 1, no footing, no isolators, no height), but only
 * from what is cheap and never loads a chunk:</p>
 * <ul>
 *   <li><b>F</b>: the distance to the plate boundary as the ground shows it ({@code ShownBoundary}), worked out from the
 *   world's plan wherever the cell is, loaded or not (five plate readings a cell).</li>
 *   <li><b>V</b>: the volcanoes gathered once for the whole map: the large ones of the world's plan in the cells round
 *   the map ({@link VolcanoField#largeAround}, as the score reads them) and the cores in the loaded chunks within
 *   {@link RiskReader#CORE_SEARCH} blocks of it; each cell's distance to each, and its reach down to the cell's ground
 *   ({@link RiskReader#reach}). Where the cell's ground is not loaded the reach is taken down to the world's blunt
 *   regional ground ({@code RawGround.coarseAt}, no valley cut; never under sea level), written as
 *   {@code reach_ground_y}.</li>
 *   <li><b>L</b>: the ground under the cell, only where its chunk is loaded ({@code ground_read} 1); elsewhere "not
 *   read", L 0 (as the formula counts unknown ground), and the picture hatches the cell.</li>
 *   <li><b>Slope</b>: the relief ({@link SiteResponse#relief}: the ground over the ground in two rings round it, the
 *   topography term G's input, 1 while it is off) and the steepest slope across the cell's column, degrees, from the
 *   chunk's height map four blocks across; only where loaded. Not in the student's formula: told beside it, for the
 *   landslides, which go on steep loose ground.</li>
 * </ul>
 *
 * <p>What it costs: at most {@link RiskMapGrid#MOST_CELLS} by {@code MOST_CELLS} cells, worked through a few
 * milliseconds a tick ({@link #BUDGET_NS}) so the server keeps its pace; the chat tells how long it took in all and
 * how much of the ticks it used. One map at a time.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class RiskMap {

    private RiskMap() {}

    /** The time a tick may spend on the map, nanoseconds. */
    static final long BUDGET_NS = 6_000_000L;
    /** The water table is worked out for a cell's sand no longer than this, nanoseconds; past it the sand counts dry. */
    private static final long WATER_NS = 2_000_000L;

    /** A volcano gathered for the map: where, what, and its power. */
    private record Source(int x, int z, VolcanoType type, int magnitude, int craterR, int summitY, double power) {}

    /** The map being made. */
    private static final class Job {
        final ResourceKey<Level> dimension;
        final CommandSourceStack source;
        final RiskMapGrid.Grid grid;
        final int centreX, centreZ, radius, askedStep;
        final RiskScore.Params params = RiskReader.params();
        /** The large volcanoes of the plan, the cores in loaded chunks, and the two put together for the cells. */
        final List<Source> large = new ArrayList<>(), cores = new ArrayList<>(), volcanoes = new ArrayList<>();
        final double[] dist, f, v, l, s, relief, slope, g, score;
        final byte[] ground;
        /** The ground each cell's volcano reach was worked out down to. */
        final int[] reachY;
        final int[] covering;
        final boolean[] read;
        /** 0 the large volcanoes, 1 the cores, 2 the cells, 3 the table's text, 4 the picture and the files. */
        int phase, next;
        long nanos, startedMs, longestTick;
        /** Nanoseconds spent in each phase, for the log. */
        final long[] phaseNanos = new long[5];
        /** The table's text, built a share a tick; the cells as the picture draws them. */
        final StringBuilder text = new StringBuilder();
        RiskMapGrid.Cell[] cells;
        int ticks, groundRead;

        Job(ServerLevel level, CommandSourceStack source, int x, int z, int radius, int step) {
            this.dimension = level.dimension();
            this.source = source;
            this.centreX = x;
            this.centreZ = z;
            this.radius = radius;
            this.askedStep = step;
            this.grid = RiskMapGrid.grid(x, z, radius, step);
            int n = grid.cells();
            dist = new double[n];
            f = new double[n];
            v = new double[n];
            l = new double[n];
            s = new double[n];
            relief = new double[n];
            slope = new double[n];
            g = new double[n];
            score = new double[n];
            ground = new byte[n];
            reachY = new int[n];
            covering = new int[n];
            read = new boolean[n];
            startedMs = System.currentTimeMillis();
        }
    }

    private static Job job;

    /** Starts a map; false where one is being made already. Server thread. */
    public static boolean start(ServerLevel level, CommandSourceStack source, int x, int z, int radius, int step) {
        if (job != null) return false;
        job = new Job(level, source, x, z, radius, step);
        return true;
    }

    /** The grid a map of this radius and step would have, for the command's first line. */
    public static RiskMapGrid.Grid grid(int x, int z, int radius, int step) {
        return RiskMapGrid.grid(x, z, radius, step);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || job == null || event.getServer() == null) return;
        MinecraftServer server = event.getServer();
        Job j = job;
        ServerLevel level = server.getLevel(j.dimension);
        if (level == null) {
            job = null;
            return;
        }
        long t0 = System.nanoTime(), end = t0 + BUDGET_NS;
        int phase = j.phase;
        try {
            work(level, j, end);
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.warn("Risk map failed", e);
            j.source.sendFailure(Component.translatable("command.fts_geology.risk.map.failed", e.toString()));
            job = null;
            return;
        }
        long spent = System.nanoTime() - t0;
        j.nanos += spent;
        j.phaseNanos[Math.min(4, phase)] += spent;
        j.longestTick = Math.max(j.longestTick, spent);
        j.ticks++;
        if (j.phase > 4) {
            job = null;
            GeysersMod.LOGGER.info("Risk map cost by phase, ms: large volcanoes {}, cores {}, cells {}, table {}, picture and files {}; longest tick {} ms",
                    ms(j.phaseNanos[0]), ms(j.phaseNanos[1]), ms(j.phaseNanos[2]), ms(j.phaseNanos[3]), ms(j.phaseNanos[4]),
                    ms(j.longestTick));
        }
    }

    private static void work(ServerLevel level, Job j, long end) {
        RiskMapGrid.Grid gr = j.grid;
        int minX = gr.x(0), maxX = gr.x(gr.n() - 1), minZ = gr.z(0), maxZ = gr.z(gr.n() - 1);
        if (j.phase == 0) {
            // The large volcanoes: the plan's cells round every part of the map, a point a cell apart, a few a tick (a
            // cell not known yet is worked out on this thread).
            int cell = VolcanoField.cell();
            int across = (maxX - minX + 2 * cell) / cell + 1;
            while (System.nanoTime() < end) {
                int a = j.next % across, b = j.next / across;
                if (b >= across) {
                    j.phase = 1;
                    j.next = 0;
                    return;
                }
                for (VolcanoField.Site site : VolcanoField.largeAround(level, minX - cell + a * cell, minZ - cell + b * cell)) {
                    addLarge(level, j, site);
                }
                j.next++;
            }
            return;
        }
        if (j.phase == 1) {
            // The cores in loaded chunks, a row of chunks at a time.
            int reach = RiskReader.CORE_SEARCH;
            int cx0 = (minX - reach) >> 4, cx1 = (maxX + reach) >> 4, cz0 = (minZ - reach) >> 4, cz1 = (maxZ + reach) >> 4;
            while (System.nanoTime() < end) {
                int cz = cz0 + j.next;
                if (cz > cz1) {
                    // A core this near a large volcano of the plan is that volcano's own: counted once, as the core.
                    j.volcanoes.addAll(j.cores);
                    for (Source o : j.large) {
                        boolean own = false;
                        for (Source c : j.cores) own |= Math.hypot(c.x() - o.x(), c.z() - o.z()) <= SAME_VOLCANO;
                        if (!own) j.volcanoes.add(o);
                    }
                    j.phase = 2;
                    j.next = 0;
                    return;
                }
                for (int cx = cx0; cx <= cx1; cx++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    for (BlockEntity be : chunk.getBlockEntities().values()) {
                        if (be instanceof VolcanoCoreBlockEntity core && !core.isRemoved() && !core.isFieldPending()) addCore(level, j, core);
                    }
                }
                j.next++;
            }
            return;
        }
        if (j.phase == 2) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            while (j.next < gr.cells() && System.nanoTime() < end) {
                cell(level, j, j.next, m);
                j.next++;
            }
            if (j.next >= gr.cells()) {
                j.phase = 3;
                j.next = 0;
            }
            return;
        }
        if (j.phase == 3) {
            if (j.next == 0) {
                j.text.append("row,col,x,z,dist_plate_boundary,F,V,volcanoes_covering,L,ground,ground_read,soil_s,relief,slope_deg,G,risk_score,reach_ground_y\n");
                j.cells = new RiskMapGrid.Cell[gr.cells()];
            }
            while (j.next < gr.cells() && System.nanoTime() < end) {
                for (int k = 0; k < 64 && j.next < gr.cells(); k++, j.next++) row(j, j.next);
            }
            if (j.next >= gr.cells()) j.phase = 4;
            return;
        }
        if (j.phase == 4) {
            write(level, j);
            j.phase = 5;
        }
    }

    /** Cores this near a large volcano of the plan are taken for its own, as {@link RiskReader} takes them. */
    private static final int SAME_VOLCANO = 64;
    /** The crater radius taken for a large volcano of the plan, as {@link RiskReader} takes it. */
    private static final int LARGE_CRATER = 5;

    private static void addLarge(ServerLevel level, Job j, VolcanoField.Site site) {
        for (Source o : j.large) if (o.x() == site.x() && o.z() == site.z()) return;
        j.large.add(new Source(site.x(), site.z(), site.type(), site.magnitude(), LARGE_CRATER, site.summitY(),
                RiskReader.power(level, site.type(), site.magnitude(), LARGE_CRATER, site.summitY())));
    }

    private static void addCore(ServerLevel level, Job j, VolcanoCoreBlockEntity core) {
        BlockPos p = core.getBlockPos();
        VolcanoType type = core.volcanoKind() == null ? VolcanoType.STRATOVOLCANO : core.volcanoKind();
        // The vent sits just over the core.
        j.cores.add(new Source(p.getX(), p.getZ(), type, core.magnitude(), core.craterRadius(), p.getY() + 1,
                RiskReader.power(level, type, core.magnitude(), core.craterRadius(), p.getY() + 1)));
    }

    /** Reads cell {@code i}. */
    private static void cell(ServerLevel level, Job j, int i, BlockPos.MutableBlockPos m) {
        RiskMapGrid.Grid gr = j.grid;
        int x = gr.x(i % gr.n()), z = gr.z(i / gr.n());
        double d = RiskReader.faultDistance(level, x, z);
        j.dist[i] = d;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        int gy = Integer.MIN_VALUE;
        RiskScore.Ground kind = null;
        if (chunk != null) {
            LongSet placed = PlayerBuilt.inChunk(level, x >> 4, z >> 4);
            int[] top = QuakePlanner.naturalGround(chunk, x, z, placed, List.of(), m);
            if (top != null) {
                gy = top[0];
                kind = Liquefaction.groundKind(level, chunk, m, x, gy, z, System.nanoTime() + WATER_NS);
            }
        }
        // The ground the flows' energy line runs down to: the column's own where loaded, else the world's blunt
        // regional ground (no valley cut), never under the sea's top.
        int reachY = gy;
        if (reachY == Integer.MIN_VALUE) {
            double coarse = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.ready()
                    ? com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.coarseAt(x, z) : Double.NaN;
            reachY = Double.isNaN(coarse) ? level.getSeaLevel() : Math.max(level.getSeaLevel(), (int) Math.round(coarse));
        }
        j.reachY[i] = reachY;
        List<RiskScore.Volcano> vs = new ArrayList<>(j.volcanoes.size());
        for (Source o : j.volcanoes) {
            double dv = Math.hypot(x - o.x(), z - o.z());
            vs.add(new RiskScore.Volcano(dv, RiskReader.reach(o.type(), o.magnitude(), o.craterR(), o.summitY(), reachY), o.power()));
        }
        double soil = kind == null ? Double.NaN : RiskReader.soil(kind);
        double rel = chunk == null ? Double.NaN : SiteResponse.relief(level, x, z);
        RiskScore.Inputs in = new RiskScore.Inputs(d, vs, soil, 1.0, 0.0, false, 0.0, rel);
        RiskScore.Result r = RiskScore.score(in, j.params);
        j.f[i] = r.f();
        j.v[i] = r.v();
        j.l[i] = r.l();
        j.g[i] = r.g();
        j.s[i] = soil;
        j.score[i] = r.score();
        j.relief[i] = rel;
        j.covering[i] = in.covering();
        j.ground[i] = (byte) (kind == null ? -1 : kind.ordinal());
        j.read[i] = kind != null;
        if (kind != null) j.groundRead++;
        j.slope[i] = slope(level, x, z);
    }

    /** The steepest slope across a column, degrees, from the height map two blocks each way; NaN where not loaded. */
    private static double slope(ServerLevel level, int x, int z) {
        int e = height(level, x + 2, z), w = height(level, x - 2, z), s = height(level, x, z + 2), n = height(level, x, z - 2);
        if (e == Integer.MIN_VALUE || w == Integer.MIN_VALUE || s == Integer.MIN_VALUE || n == Integer.MIN_VALUE) return Double.NaN;
        double rise = Math.max(Math.abs(e - w), Math.abs(s - n));
        return Math.toDegrees(Math.atan(rise / 4.0));
    }

    private static int height(ServerLevel level, int x, int z) {
        LevelChunk c = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return c == null ? Integer.MIN_VALUE : c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
    }

    // === The files ===========================================================

    /** The folder the maps go to. */
    public static Path folder() {
        return Experiments.folder().resolve("maps");
    }

    /** One cell's line of the table, and the cell as the picture draws it. */
    private static void row(Job j, int i) {
        RiskMapGrid.Grid gr = j.grid;
        StringBuilder sb = j.text;
        int row = i / gr.n(), col = i % gr.n();
        String kind = j.ground[i] < 0 ? "" : RiskScore.name(RiskScore.Ground.values()[j.ground[i]]);
        sb.append(row).append(',').append(col).append(',').append(gr.x(col)).append(',').append(gr.z(row)).append(',')
                .append(ExperimentCsv.cell(j.dist[i])).append(',').append(ExperimentCsv.cell(j.f[i])).append(',')
                .append(ExperimentCsv.cell(j.v[i])).append(',').append(j.covering[i]).append(',')
                .append(j.read[i] ? ExperimentCsv.cell(j.l[i]) : "").append(',').append(j.read[i] ? kind : "not read").append(',')
                .append(j.read[i] ? 1 : 0).append(',').append(ExperimentCsv.cell(j.s[i])).append(',')
                .append(ExperimentCsv.cell(j.relief[i])).append(',').append(ExperimentCsv.cell(j.slope[i])).append(',')
                .append(ExperimentCsv.cell(j.g[i])).append(',').append(ExperimentCsv.cell(j.score[i])).append(',')
                .append(j.reachY[i]).append('\n');
        // A cell counts as on the boundary where the line passes within three quarters of a step of its middle.
        j.cells[i] = new RiskMapGrid.Cell(j.score[i], j.read[i], j.dist[i] <= gr.step() * 0.75);
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1.0e6);
    }

    private static void write(ServerLevel level, Job j) {
        RiskMapGrid.Grid gr = j.grid;
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String base = Experiments.worldPart(level) + "-map-" + j.centreX + "_" + j.centreZ + "-r" + j.radius + "-s" + gr.step() + "-" + stamp;
        Path csv = folder().resolve(base + ".csv"), png = folder().resolve(base + ".png");
        long w0 = System.nanoTime();
        RiskMapGrid.Cell[] cells = j.cells;
        StringBuilder sb = j.text;
        List<RiskMapGrid.Mark> marks = new ArrayList<>();
        ExperimentHouses houses = ExperimentHouses.peek(level);
        if (houses != null) {
            for (ExperimentHouses.House h : houses.all()) marks.add(new RiskMapGrid.Mark(h.centreX(), h.centreZ(), RiskMapGrid.Mark.HOUSE));
            if (houses.last() != null) {
                marks.add(new RiskMapGrid.Mark(houses.last().x(), houses.last().z(), RiskMapGrid.Mark.EPICENTRE));
            }
        }
        marks.add(new RiskMapGrid.Mark(j.centreX, j.centreZ, RiskMapGrid.Mark.CENTRE));
        List<String> notes = List.of("CENTRE " + j.centreX + " " + j.centreZ, "RADIUS " + j.radius + " BLOCKS",
                "CELL EVERY " + gr.step() + " BLOCKS", gr.n() + " X " + gr.n() + " CELLS",
                "X " + gr.x(0) + " TO " + gr.x(gr.n() - 1), "Z " + gr.z(0) + " TO " + gr.z(gr.n() - 1));
        try {
            Files.createDirectories(folder());
            Files.writeString(csv, sb, StandardCharsets.UTF_8);
            javax.imageio.ImageIO.write(RiskMapGrid.draw(gr, cells, marks, notes), "png", png.toFile());
        } catch (IOException e) {
            j.source.sendFailure(Component.translatable("command.fts_geology.risk.map.failed", e.toString()));
            return;
        }
        long writeNs = System.nanoTime() - w0;
        double ms = (j.nanos + writeNs) / 1.0e6, wall = (System.currentTimeMillis() - j.startedMs) / 1000.0;
        GeysersMod.LOGGER.info("Risk map {}: {} cells ({} with the ground read), {} volcanoes, {} ms over {} ticks, {} s",
                base, gr.cells(), j.groundRead, j.volcanoes.size(), String.format(Locale.ROOT, "%.1f", ms), j.ticks + 1,
                String.format(Locale.ROOT, "%.1f", wall));
        Component done = Component.translatable("command.fts_geology.risk.map.done", String.valueOf(gr.cells()),
                String.valueOf(j.groundRead), String.valueOf(j.volcanoes.size()), String.format(Locale.ROOT, "%.0f", ms),
                String.valueOf(j.ticks + 1), String.format(Locale.ROOT, "%.1f", wall), png.toString(), csv.toString(),
                ms(Math.max(j.longestTick, writeNs)));
        j.source.sendSuccess(() -> done.copy().withStyle(ChatFormatting.GOLD), true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        job = null;
    }
}
