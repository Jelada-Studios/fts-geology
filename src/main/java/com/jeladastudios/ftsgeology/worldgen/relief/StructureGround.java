// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * The relief world's ground made to fit the structures standing on it (STRUCTURE_GROUND), as the game's own generator
 * does it: a structure says how the ground is to meet it ({@link TerrainAdjustment}), and the game adds that to its
 * noise's density (its Beardifier). The relief world has no density, only a height for every column, so none of it was
 * heard: a village's houses hung in the air on the lower side of a slope and stood in the hill on the upper one, and an
 * ancient city was laid into solid rock.
 *
 * <p>Two things are done, both from the pieces' boxes alone, which are settled before any ground is made:</p>
 * <ul>
 * <li>Under and round a piece on the surface the column's height is brought to the piece's floor: exactly under it and a
 * block round it, and from there out it may differ more and more ({@link #give}), so the ground banks up to a house or
 * is cut back from it in a slope that runs out into the hillside within {@link #REACH} blocks. The fill makes the column
 * at that height, so the surface on it is the country's own. A piece that is to be buried only has ground drawn over
 * it.</li>
 * <li>Round the pieces of a structure that stands in a hall of its own under the ground (an ancient city) the rock is
 * taken out where the game's own rule would have taken it out ({@link #halls}).</li>
 * </ul>
 *
 * <p>Where two houses close together stand at different heights, each keeps its own floor and the ground between goes
 * from one to the other. A river's or a lake's edge, the sea, a rift's crack and a large volcano's body are left as they
 * are, and no ground is cut below the water beside it. Only the boxes and the ground's own function are read, never a
 * block of another chunk, so a chunk comes out the same whatever order the chunks are made in.</p>
 */
public final class StructureGround {

    /** How far from a piece the ground is changed, in blocks: the game notes a structure in every chunk that far off. */
    static final int REACH = 12;
    /** The flat strip round a piece's own box, in blocks: one block, at the corners too. */
    static final double FLAT = 1.5;
    /**
     * A piece whose floor lies more than this many blocks under the lowest ground on it was meant to be sunk there: a
     * house over its own cellars, a dungeon's rooms. The ground over it is not dug away; the game's own rule does not
     * reach that high over a floor either.
     */
    static final int SUNK = 5;
    /**
     * A piece that has all the ground under it more than this many blocks below its floor was meant to be in the air: a
     * walk between two towers, a tower's upper room beside the lower. No ground is raised to it. A village's house has
     * its door on the ground wherever it stands.
     */
    static final int ALOFT = 7;
    /** Ground raised by this many blocks is raised in full, by the second figure not at all: no pillar under a tower in the air. */
    static final double RAISED = 20, NOT_RAISED = 36;
    /** The same for ground cut away. */
    static final double CUT = 24, NOT_CUT = 48;
    /** How far past a channel's or a lake's bed the ground is left alone, and over how many more blocks the change sets in. */
    private static final double BANK = 2.5, BANK_FADE = 6.0;
    /** Over how many blocks from a large volcano's foot the change sets in. */
    private static final double FOOT_FADE = 8.0;
    /** The piece's floor stands this far over the block's bottom: no part of a layer of snow is laid on the flat. */
    private static final double LEVEL = 0.05;

    /** A piece as the ground sees it: its box from above, the top block the ground should have there, and how. */
    record Pad(int x0, int z0, int x1, int z1, int level, boolean bury) {}

    /**
     * A piece as it stands among the others of its structure: its box, the first block over its floor, and the lowest
     * and the highest ground under it.
     */
    record Stood(int x0, int y0, int z0, int x1, int y1, int z1, int floor, double low, double high) {

        /** Whether the ground is to meet this piece at all: not where it is sunk in it, nor where it hangs clear of it. */
        boolean grounded() {
            return low < floor + SUNK && high >= floor - 1 - ALOFT;
        }

        /**
         * Whether this piece leaves the ground to another of its structure: they stand one on the other (or one in the
         * other), over half of this one, and the ground lies nearer to the other's floor. A tower's upper storey asked
         * for ground up to its own floor all round the storey under it, and a cellar for a pit round the house over it.
         */
        boolean yieldsTo(Stood o) {
            if (y0 > o.y1 + 2 || o.y0 > y1 + 2 || floor == o.floor) return false;
            long w = Math.min(x1, o.x1) - Math.max(x0, o.x0) + 1, d = Math.min(z1, o.z1) - Math.max(z0, o.z0) + 1;
            if (w <= 0 || d <= 0 || 2 * w * d < (long) (x1 - x0 + 1) * (z1 - z0 + 1) || !o.grounded()) return false;
            double g = Math.min(low, o.low), mine = Math.abs(floor - 1 - g), its = Math.abs(o.floor - 1 - g);
            return its < mine || its == mine && o.floor < floor;
        }
    }

    /** A piece of a structure in a hall: the box, and the first open block over its floor. */
    private record Hall(int x0, int z0, int x1, int z1, int top, int floor) {}

    /** Where two pieces of such a structure are joined. */
    private record Joint(int x, int z, int floor) {}

    private final List<Pad> pads;
    private final List<Hall> halls;
    private final List<Joint> joints;
    /** The boxes no ravine is to open under (WHOLE_WATERS): every piece on the surface, the streets among them. */
    private final List<BoundingBox> whole;

    StructureGround(List<Pad> pads) {
        this(pads, List.of(), List.of(), List.of());
    }

    StructureGround(List<Pad> pads, List<Hall> halls, List<Joint> joints, List<BoundingBox> whole) {
        this.pads = pads;
        this.whole = whole;
        this.halls = halls;
        this.joints = joints;
    }

    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.STRUCTURE_GROUND);
    }

    // === The chunk being made ===============================================

    /** What changes the ground round the chunk this thread is making, for the reads just over its edge. */
    private static final ThreadLocal<StructureGround> HERE = new ThreadLocal<>();

    static void enter(StructureGround ground) {
        if (ground != null) HERE.set(ground);
    }

    static void leave() {
        HERE.remove();
    }

    /**
     * A column's top block as it is laid, for work on the chunk this thread is making that looks a few blocks over its
     * edge: with the structures' ground where the chunk has any. Everywhere else the ground's own function.
     */
    public static int laidTop(int x, int z) {
        StructureGround s = HERE.get();
        return s == null ? ReliefChunkGenerator.top(x, z) : s.top(x, z);
    }

    /** {@link ReliefChunkGenerator#surfaceWg}, the same way. */
    public static int laidSurfaceWg(int x, int z) {
        StructureGround s = HERE.get();
        if (s == null || !s.touches(x, z)) return ReliefChunkGenerator.surfaceWg(x, z);
        int bare = ReliefChunkGenerator.top(x, z), t = s.top(x, z);
        return t == bare ? ReliefChunkGenerator.surfaceWg(x, z) : Math.max(t, ReliefGround.SEA - 1);
    }

    /** {@link #laidTop} to a fraction of a block: the height the fill laid the column by. */
    public static double laidLevel(int x, int z) {
        StructureGround s = HERE.get();
        double g = natural(x, z);
        return s == null || !s.touches(x, z) ? g : s.fit(x, z, g);
    }

    private int top(int x, int z) {
        if (!touches(x, z)) return ReliefChunkGenerator.top(x, z);
        return (int) Math.floor(fit(x, z, natural(x, z)));
    }

    /** The ground as the fill lays it where no structure stands: the rivers cut in, a dune laid over. */
    private static double natural(int x, int z) {
        double g = RiverDensity.cut(x, z, ReliefGround.groundAt(x, z));
        return g + Dunes.over(x, z, g);
    }

    // === Which pieces =======================================================

    /** The pieces that change the ground of a chunk; null where there are none, which is nearly everywhere. */
    static StructureGround of(StructureManager structures, ChunkPos pos) {
        if (!on() || structures == null) return null;
        List<StructureStart> starts;
        try {
            starts = structures.startsForStructure(pos, s -> s.terrainAdaptation() != TerrainAdjustment.NONE);
        } catch (RuntimeException e) {
            // A generator not run by the game's own steps: its structures cannot be asked about.
            return null;
        }
        if (starts.isEmpty()) return null;
        List<Pad> pads = new ArrayList<>();
        List<Hall> halls = new ArrayList<>();
        List<Joint> joints = new ArrayList<>();
        List<BoundingBox> whole = new ArrayList<>();
        boolean cover = RavineCover.on();
        int minX = pos.getMinBlockX(), minZ = pos.getMinBlockZ();
        for (StructureStart start : starts) {
            TerrainAdjustment how = start.getStructure().terrainAdaptation();
            boolean hall = false;
            for (StructurePiece piece : start.getPieces()) {
                if (!piece.isCloseToChunk(pos, REACH)) continue;
                BoundingBox b = piece.getBoundingBox();
                if (!rigid(piece)) {
                    // A street lies on the ground wherever that is: no pad, but no ravine across it either.
                    if (cover && how != TerrainAdjustment.BURY) whole.add(b);
                    continue;
                }
                Stood s = stood(piece);
                if (cover && how != TerrainAdjustment.BURY && s.grounded()) whole.add(b);
                if (how == TerrainAdjustment.BURY) {
                    if (s.low <= b.maxY() + 1) pads.add(new Pad(b.minX(), b.minZ(), b.maxX(), b.maxZ(), b.maxY() + 1, true));
                } else if (s.grounded()) {
                    if (!yields(s, piece, start)) pads.add(new Pad(b.minX(), b.minZ(), b.maxX(), b.maxZ(), s.floor - 1, false));
                } else if (s.low >= s.floor + SUNK && how == TerrainAdjustment.BEARD_BOX) {
                    halls.add(new Hall(b.minX(), b.minZ(), b.maxX(), b.maxZ(), b.maxY(), s.floor));
                    hall = true;
                }
            }
            if (!hall) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof PoolElementStructurePiece p) || !piece.isCloseToChunk(pos, REACH)) continue;
                for (var j : p.getJunctions()) {
                    int x = j.getSourceX(), z = j.getSourceZ();
                    if (x > minX - REACH && z > minZ - REACH && x < minX + 15 + REACH && z < minZ + 15 + REACH) {
                        joints.add(new Joint(x, z, j.getSourceGroundY()));
                    }
                }
            }
        }
        return pads.isEmpty() && halls.isEmpty() && whole.isEmpty() ? null : new StructureGround(pads, halls, joints, whole);
    }

    /** Whether a piece asks for ground: a path follows the ground laid for the houses and asks for none of its own. */
    private static boolean rigid(StructurePiece piece) {
        return !(piece instanceof PoolElementStructurePiece p)
                || p.getElement().getProjection() == StructureTemplatePool.Projection.RIGID;
    }

    /** A piece with the ground at its box's corners and its middle. */
    private static Stood stood(StructurePiece piece) {
        BoundingBox b = piece.getBoundingBox();
        double low = natural((b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2), high = low;
        for (int x : new int[] {b.minX(), b.maxX()}) {
            for (int z : new int[] {b.minZ(), b.maxZ()}) {
                double g = natural(x, z);
                low = Math.min(low, g);
                high = Math.max(high, g);
            }
        }
        int floor = b.minY() + (piece instanceof PoolElementStructurePiece p ? p.getGroundLevelDelta() : 0);
        return new Stood(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ(), floor, low, high);
    }

    /** Whether a piece put together from a pool lies whole under the ground, {@code over} blocks of it and more on top. */
    static boolean under(PoolElementStructurePiece piece, int over) {
        return stood(piece).low >= piece.getBoundingBox().maxY() + 1 + over;
    }

    /**
     * Whether another piece of the structure has the ground a piece stands over ({@link Stood#yieldsTo}). Every piece of
     * the structure is asked, near the chunk or not, so that all the chunks round it get the one answer.
     */
    private static boolean yields(Stood s, StructurePiece piece, StructureStart start) {
        for (StructurePiece o : start.getPieces()) {
            BoundingBox b = o.getBoundingBox();
            if (o == piece || b.minX() > s.x1 || b.maxX() < s.x0 || b.minZ() > s.z1 || b.maxZ() < s.z0
                    || b.minY() > s.y1 + 2 || b.maxY() + 2 < s.y0 || !rigid(o)) continue;
            if (s.yieldsTo(stood(o))) return true;
        }
        return false;
    }

    // === The height of a column =============================================

    /** Whether any piece on the surface reaches a column. */
    private boolean touches(int x, int z) {
        for (Pad p : pads) {
            if (x > p.x0 - REACH && x < p.x1 + REACH && z > p.z0 - REACH && z < p.z1 + REACH) return true;
        }
        return false;
    }

    /**
     * The ground at a column fitted to the pieces round it, and left alone where water, a crack or a volcano is there.
     *
     * @param g the column's own height, rivers cut in
     */
    double fit(int x, int z, double g) {
        double v = shape(x, z, g);
        if (v == g || g < ReliefGround.SEA - 1) return g;
        RiverNetwork.At a = RiverNetwork.ready() ? RiverNetwork.at(x, z) : null;
        double water = ReliefGround.SEA + 0.2;
        if (a != null && a.distance() != Double.MAX_VALUE) {
            double share = ramp((a.distance() - a.halfWidth() - BANK) / BANK_FADE);
            if (a.lake() && a.within(BANK) || share <= 0) return g;
            v = g + (v - g) * share;
            water = Math.max(water, a.water() + 1.2);
        }
        if (v < g) v = Math.max(v, Math.min(g, water));
        if (ReliefGround.tileAt(x, z).rift() && ReliefGround.fissureAt(x, z) != null) return g;
        ServerLevel level = overworld();
        if (level == null) return v;
        double foot = VolcanoField.bodyMargin(level, x, z);
        return foot >= FOOT_FADE ? v : g + (v - g) * ramp(foot / FOOT_FADE);
    }

    private static ServerLevel overworld() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.overworld();
    }

    /** {@link #fit} by the pieces alone. */
    double shape(int x, int z, double g) {
        double lo = Double.NEGATIVE_INFINITY, hi = Double.POSITIVE_INFINITY, aLo = 0, aHi = 0;
        for (Pad p : pads) {
            int dx = Math.max(0, Math.max(p.x0 - x, x - p.x1)), dz = Math.max(0, Math.max(p.z0 - z, z - p.z1));
            if (dx >= REACH || dz >= REACH) continue;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d >= REACH) continue;
            double a = give(d <= FLAT ? 0 : (d - FLAT) * (1 + 0.18 * ValueNoise.noise(x + 77, z - 19, 7.0)));
            double level = p.level + LEVEL;
            if (level - a > lo || level - a == lo && a < aLo) {
                lo = level - a;
                aLo = a;
            }
            if (!p.bury && (level + a < hi || level + a == hi && a < aHi)) {
                hi = level + a;
                aHi = a;
            }
        }
        double v = between(g, lo, aLo, hi, aHi), change = v - g;
        if (change == 0) return g;
        double kept = change > 0 ? 1 - ramp((change - RAISED) / (NOT_RAISED - RAISED)) : 1 - ramp((-change - CUT) / (NOT_CUT - CUT));
        return g + change * kept;
    }

    /**
     * How much the ground may differ from a piece's floor this far past its flat strip, in blocks: a slope of about one
     * in two at first, steeper further out, and at the end of the reach any amount, so nothing ends in a step there.
     */
    static double give(double e) {
        double end = REACH - FLAT;
        if (e <= 0) return 0;
        if (e >= end) return 1e6;
        double s = e / end;
        return Math.min(1e6, (0.45 * e + 0.05 * e * e) / (1 - s * s * s * s));
    }

    /**
     * The height held between the lowest and the highest the pieces allow. Where the piece that asks for the most ground
     * and the one that allows the least cannot both be had, the ground lies between their two bounds, the nearer piece's
     * counting more: under either it is that piece's own floor. Under both at once, the lower floor.
     */
    static double between(double g, double lo, double aLo, double hi, double aHi) {
        if (lo <= hi) return Math.max(lo, Math.min(hi, g));
        double sum = aLo + aHi;
        return sum <= 0 ? hi : (lo * aHi + hi * aLo) / sum;
    }

    static double ramp(double t) {
        double c = Math.max(0, Math.min(1, t));
        return c * c * (3 - 2 * c);
    }

    /** How deep under a piece's floor, and how far past its box, the carvers are kept off, in blocks. */
    private static final int KEPT_UNDER = 7, KEPT_SIDE = 2;

    /**
     * Keeps the carvers out from under the pieces on the surface, as they are kept out from under the rivers: a canyon
     * opening beside a house took the ground made for it away again. It passes deeper.
     */
    void guard(ChunkAccess chunk, CarvingMask mask) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int bottom = chunk.getMinBuildHeight(), top = chunk.getMaxBuildHeight() - 1;
        for (Pad p : pads) {
            if (p.bury) continue;
            int x1 = Math.min(minX + 15, p.x1 + KEPT_SIDE), z1 = Math.min(minZ + 15, p.z1 + KEPT_SIDE);
            for (int x = Math.max(minX, p.x0 - KEPT_SIDE); x <= x1; x++) {
                for (int z = Math.max(minZ, p.z0 - KEPT_SIDE); z <= z1; z++) {
                    for (int y = Math.max(bottom, p.level - KEPT_UNDER); y <= Math.min(top, p.level + 1); y++) mask.set(x & 15, y, z & 15);
                }
            }
        }
    }

    /**
     * How far a column is from the nearest piece on the surface, a street or a house, in blocks: 0 under one,
     * {@link Double#MAX_VALUE} with none within {@link #REACH} (WHOLE_WATERS).
     */
    double fromPiece(int x, int z) {
        double best = Double.MAX_VALUE;
        for (BoundingBox b : whole) {
            int dx = Math.max(0, Math.max(b.minX() - x, x - b.maxX())), dz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
            if (dx >= REACH || dz >= REACH) continue;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < best && d < REACH) best = d;
        }
        return best;
    }

    /**
     * Whether a block is a surface piece's own ground or stands where the piece will, for the chunk this thread is
     * making: the mod's underground work takes nothing away there. A sinkhole or a cave of the karst opening under a
     * village took the ground from under its houses.
     */
    static boolean kept(BlockPos at) {
        StructureGround s = HERE.get();
        if (s == null) return false;
        int x = at.getX(), y = at.getY(), z = at.getZ();
        for (Pad p : s.pads) {
            if (y >= p.level - KEPT_UNDER && !p.bury && x >= p.x0 - KEPT_SIDE && x <= p.x1 + KEPT_SIDE
                    && z >= p.z0 - KEPT_SIDE && z <= p.z1 + KEPT_SIDE) return true;
        }
        return false;
    }

    // === Halls under the ground =============================================

    /** How far from a box its hall's rock is looked at, sideways and over it, in blocks. */
    private static final int HALL_SIDE = 7, HALL_OVER = 7;
    /** How strongly the pieces must ask for a block to be open: the density of the game's own solid rock. */
    private static final double ROCK = 0.15, ROCK_VARIES = 0.09;
    /** Rock left over a hall under the ground's own top, in blocks: no hall opens into a river's bed or the sea. */
    private static final int COVER = 10;

    /**
     * Opens the hall round the pieces of a structure that asks for one. The strength at a block is the game's own sum
     * over the pieces and their joints (the Beardifier's figures); the game takes it off its rock's density, and here the
     * block goes where it is over that density.
     */
    void halls(ChunkAccess chunk, int[] top) {
        if (halls.isEmpty()) return;
        long t0 = System.nanoTime();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int bottom = chunk.getMinBuildHeight() + 6;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.CAVE_AIR.defaultBlockState();
        List<Hall> near = new ArrayList<>();
        List<Joint> joined = new ArrayList<>();
        int taken = 0;
        for (int k = 0; k < 256; k++) {
            int x = minX + (k >> 4), z = minZ + (k & 15);
            near.clear();
            joined.clear();
            int from = Integer.MAX_VALUE, to = Integer.MIN_VALUE;
            for (Hall h : halls) {
                if (x < h.x0 - HALL_SIDE || x > h.x1 + HALL_SIDE || z < h.z0 - HALL_SIDE || z > h.z1 + HALL_SIDE) continue;
                near.add(h);
                from = Math.min(from, h.floor);
                to = Math.max(to, h.top + HALL_OVER);
            }
            if (near.isEmpty()) continue;
            for (Joint j : joints) if (Math.abs(x - j.x) <= HALL_SIDE && Math.abs(z - j.z) <= HALL_SIDE) joined.add(j);
            from = Math.max(from, bottom);
            to = Math.min(to, top[k] - COVER);
            for (int y = from; y <= to; y++) {
                double pull = 0;
                for (Hall h : near) {
                    int dx = Math.max(0, Math.max(h.x0 - x, x - h.x1)), dz = Math.max(0, Math.max(h.z0 - z, z - h.z1));
                    pull += 0.8 * open(dx, Math.max(0, Math.max(h.floor - y, y - h.top)), dz, y - h.floor);
                }
                for (Joint j : joined) pull += 0.4 * open(x - j.x, y - j.floor, z - j.z, y - j.floor);
                if (pull <= ROCK - ROCK_VARIES) continue;
                if (pull < ROCK + ROCK_VARIES && pull < ROCK + ROCK_VARIES * (0.65 * ValueNoise.noise3D(x, y, z, 13.0, 9.0)
                        + 0.35 * ValueNoise.noise3D(x, y, z, 4.0, 3.0))) continue;
                BlockState s = chunk.getBlockState(at.set(x, y, z));
                if (s.isAir() || s.is(Blocks.BEDROCK) || s.is(Blocks.MAGMA_BLOCK) || !s.getFluidState().isEmpty()) continue;
                chunk.setBlockState(at, air, false);
                taken++;
            }
        }
        HALLED.add(taken);
        HALL_NANOS.add(System.nanoTime() - t0);
    }

    /**
     * How strongly a piece opens a block: over its floor more than nought, under it less, falling off with the distance
     * to its box ({@code dx, dy, dz}) as the game's kernel does.
     */
    static double open(int dx, int dy, int dz, int overFloor) {
        double h = overFloor + 0.5, up = dy + 0.5, flat = dx * dx + dz * dz;
        return h / Math.sqrt(2 * (flat + h * h)) * Math.exp(-(flat + up * up) / 16.0);
    }

    // === What it cost =======================================================

    private static final LongAdder CHUNKS = new LongAdder(), COLUMNS = new LongAdder(), NANOS = new LongAdder(),
            HALLED = new LongAdder(), HALL_NANOS = new LongAdder();

    static void count(int columns, long nanos) {
        CHUNKS.increment();
        COLUMNS.add(columns);
        NANOS.add(nanos);
    }

    static String summaryAndReset() {
        String s = String.format(java.util.Locale.ROOT, "; ground fitted to structures in %d chunks, %d columns, %.1f ms; "
                + "%d blocks taken out of halls, %.1f ms", CHUNKS.sum(), COLUMNS.sum(), NANOS.sum() / 1e6, HALLED.sum(), HALL_NANOS.sum() / 1e6);
        for (LongAdder a : new LongAdder[] {CHUNKS, COLUMNS, NANOS, HALLED, HALL_NANOS}) a.reset();
        return s;
    }
}
