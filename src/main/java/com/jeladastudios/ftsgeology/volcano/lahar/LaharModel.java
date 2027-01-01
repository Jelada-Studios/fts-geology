// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

import com.jeladastudios.ftsgeology.volcano.lava.EffusionCurve;
import com.jeladastudios.ftsgeology.volcano.lava.LavaGrid;
import com.jeladastudios.ftsgeology.volcano.lava.LavaSettings;
import com.jeladastudios.ftsgeology.volcano.lava.LavaType;
import com.jeladastudios.ftsgeology.volcano.lava.Rheology;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * A lahar's body on the ground, run by the lava flows' own grid ({@link LavaGrid}, round 409): the same Bingham law
 * with mud's numbers in place of lava's, so nothing of the engine is written twice. What is set for mud:
 *
 * <ul>
 * <li>a cell is two blocks by two, and a block is a metre: a lahar is written at the scale it is. A cell a block wide
 *     took ten milliseconds a tick for 30 000 blocks of mud, since mud a metre deep runs at metres a second and the
 *     step has to be short; at two blocks there are a quarter of the cells and half the steps;</li>
 * <li>the yield strength and viscosity are fixed ({@link LaharLaw}) and nothing cools: the mud stops only where it is
 *     too thin for its slope. The grid's weight comes from its lava type, 2500 kg/m3, and only the ratios of yield and
 *     viscosity to weight are in the law, so both are given it times 2500 / 1900;</li>
 * <li>the ground is taken as it is, with no roughness added, and the flow is not steered down its fall line as lava
 *     is: steered, it stood dozens of blocks deep in a narrow valley, where mud spreads to the walls;</li>
 * <li>more goes from cell to cell in a step ({@link LavaSettings#relax}, {@link LavaSettings#passOn}): held to lava's
 *     share the mud could not leave its source as fast as it came;</li>
 * <li>a substep is a game tick, which lets the mud run at ten blocks a second.</li>
 * </ul>
 *
 * <p><b>Inside a cell</b> the mud finds its level: the four columns' own ground is kept, and the cell's volume fills
 * them from the lowest up to one height ({@link #level}), so a step or a gully a block wide inside a cell is filled as
 * mud would fill it and a column is never drawn with mud hanging over it.</p>
 *
 * <p>The mud comes out at its source by a curve that rises over its first fifth and tails off, as a lahar's
 * hydrograph does. When the source has run dry and the mud has come to rest the driver sets it.</p>
 */
public final class LaharModel {

    /** Side of a cell, blocks. */
    public static final int CELL = 2;
    /** Substep, game seconds: one a tick. */
    public static final double DT = 0.05;
    private static final double AREA = CELL * CELL;
    /** Any temperature inside the lava tables: the mud has none, and never cools. */
    private static final double WARM = 1300.0;

    /** The top of the ground at a block column, blocks; NaN where no mud can stand (a wall, ground not in memory). */
    @FunctionalInterface
    public interface Ground {
        double top(int x, int z);
    }

    /**
     * Visits every cell that holds mud: its lowest corner, the height its mud stands to ({@link #level}) and its four
     * columns' ground, by {@code dx + 2 dz}, NaN for one no mud stands in.
     */
    @FunctionalInterface
    public interface Visitor {
        void cell(int x, int z, double level, double[] tops);
    }

    private final Ground ground;
    private final LavaGrid grid;
    private final double sourceEnd;
    /** The tops of a cell's four columns, by {@code dx + 2 dz}. */
    private final Long2ObjectOpenHashMap<double[]> tops = new Long2ObjectOpenHashMap<>();

    /**
     * @param volume  what comes out at the source, m3; none for a flow put back from a save
     * @param seconds how long it goes on coming, game seconds
     */
    public LaharModel(Ground ground, long seed, int x, int z, double volume, double seconds) {
        this.ground = ground;
        LavaSettings s = new LavaSettings();
        s.dx = CELL;
        s.dt = DT;
        s.cooling = false;
        s.roughness = 0.0;
        s.steer = 0.0;
        s.relax = 0.3;
        s.passOn = 0.9;
        double k = LavaType.BASALT.rho / LaharLaw.RHO;
        this.grid = new LavaGrid(LavaType.BASALT, Rheology.fixed(LavaType.BASALT, LaharLaw.VISCOSITY * k, LaharLaw.YIELD * k),
                this::cellGround, s, seed);
        this.sourceEnd = volume > 0.0 ? seconds : 0.0;
        if (volume > 0.0) {
            // A source as wide as the flow it feeds: one cell alone would stand as a tower of mud before it ran.
            int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL), r = volume > 20_000.0 ? 2 : 1;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz <= r * r && !Double.isNaN(cellGround(cx + dx, cz + dz))) grid.addVent(cx + dx, cz + dz);
                }
            }
            grid.setEffusion(curve(volume, seconds));
        }
    }

    /** A rise over the first fifth, then a tail of one e-fold every third of the time, pouring exactly {@code volume}. */
    static EffusionCurve curve(double volume, double seconds) {
        EffusionCurve one = new EffusionCurve(1.0, seconds / 5.0, seconds / 3.0, seconds);
        return new EffusionCurve(volume / one.volumeTo(seconds), one.tRise, one.tDecay, seconds);
    }

    /** What a source of that volume and time has let out after {@code time} seconds, m3: for a save. */
    public static double poured(double volume, double seconds, double time) {
        return volume <= 0.0 ? 0.0 : Math.min(volume, curve(volume, seconds).volumeTo(Math.min(time, seconds)));
    }

    // ------------------------------------------------------------------ cells and columns

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** A cell's ground, blocks: the mean of its open columns; NaN where fewer than two are open. */
    private double cellGround(int cx, int cz) {
        double[] t = new double[4];
        double sum = 0.0;
        int n = 0;
        for (int i = 0; i < 4; i++) {
            t[i] = ground.top(cx * CELL + (i & 1), cz * CELL + (i >> 1));
            if (Double.isNaN(t[i])) continue;
            sum += t[i];
            n++;
        }
        if (n < 2) return Double.NaN;
        tops.put(key(cx, cz), t);
        return sum / n;
    }

    /** The height the mud of a cell stands to when it is {@code depth} deep on average over its open columns. */
    static double level(double[] tops, double depth) {
        double sum = 0.0, hi = Double.NEGATIVE_INFINITY;
        int n = 0;
        for (double t : tops) {
            if (Double.isNaN(t)) continue;
            sum += t;
            hi = Math.max(hi, t);
            n++;
        }
        if (n == 0) return Double.NaN;
        double want = depth * n, level = (sum + want) / n;
        // Over the highest column every one is covered. Else the highest stands out dry: the others share it.
        while (level < hi && n > 1) {
            double under = Double.NEGATIVE_INFINITY;
            sum = 0.0;
            n = 0;
            for (double t : tops) {
                if (Double.isNaN(t) || t >= hi) continue;
                sum += t;
                under = Math.max(under, t);
                n++;
            }
            if (n == 0) return hi;
            hi = under;
            level = (sum + want) / n;
        }
        return level;
    }

    /** Mud standing over a block column's own ground, moving or come to rest, blocks. */
    public double depth(int x, int z) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        double h = grid.thickness(cx, cz) + grid.deposit(cx, cz);
        if (h <= 0.0) return 0.0;
        double[] t = tops.get(key(cx, cz));
        if (t == null) return 0.0;
        double own = t[(x - cx * CELL) + 2 * (z - cz * CELL)];
        return Double.isNaN(own) ? 0.0 : Math.max(0.0, level(t, h) - own);
    }

    // ------------------------------------------------------------------ running

    /** Runs a substep, or the rest of one, until the deadline; true once it is done (see {@link LavaGrid#stepPart}). */
    public boolean stepPart(long deadline) {
        return grid.stepPart(deadline);
    }

    /** Puts mud into a column's cell: what the flow picks up as it goes, or what a saved flow held. Between substeps only. */
    public void add(int x, int z, double volume) {
        if (volume <= 0.0) return;
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        if (!tops.containsKey(key(cx, cz)) && Double.isNaN(cellGround(cx, cz))) return;
        grid.pour(cx, cz, volume, WARM);
    }

    /**
     * Lets what stands over {@code keep} blocks deep in a column's cell go, and tells how much that was, m3: at the edge
     * of the ground in memory the mud runs on where nobody sees it, or it would stand there as a wall of mud. Between
     * substeps only.
     */
    public double drain(int x, int z, double keep) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        double over = (grid.thickness(cx, cz) - keep) * AREA;
        if (over <= 0.0 || keep <= 0.0) return 0.0;
        grid.pour(cx, cz, -over, WARM);
        return over;
    }

    /** Whether a substep is under way: {@link #add} has to wait. */
    public boolean midSubstep() {
        return grid.midSubstep();
    }

    /** Whether all the mud is out of its source. */
    public boolean sourceDry() {
        return grid.time() >= sourceEnd;
    }

    /** Whether nothing moves any more. */
    public boolean still() {
        return sourceDry() && grid.awakeCells() == 0;
    }

    /** How fast the mud leaves a column's cell, blocks a second. */
    public double speed(int x, int z) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        double h = grid.thickness(cx, cz);
        return h < 0.1 ? 0.0 : grid.outflow(cx, cz) / (h * CELL * DT);
    }

    public void visit(Visitor v) {
        grid.visit((cx, cz, h, solid, first, live) -> {
            if (h + solid <= 0.0) return;
            double[] t = tops.get(key(cx, cz));
            if (t != null) v.cell(cx * CELL, cz * CELL, level(t, h + solid), t);
        });
    }

    /** The mean depth of the mud in a column's cell, blocks: what a save keeps of it ({@link #restore}). */
    public double cellDepth(int x, int z) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        return grid.thickness(cx, cz) + grid.deposit(cx, cz);
    }

    /** Puts back a saved cell's mud ({@link #cellDepth}), before the first substep. */
    public void restore(int x, int z, double depth) {
        if (depth > 0.0) add(x, z, depth * AREA);
    }

    /**
     * What stood in a column is gone, and its ground is at {@code top} now. A cell with no mud yet is read again; one
     * that has some keeps its place in the grid, and its mud finds its level over the new hole.
     */
    public void opened(int x, int z, double top) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        if (grid.midSubstep()) return;
        if (grid.reground(cx, cz)) {
            grid.wakeRound(cx, cz);
            return;
        }
        double[] t = tops.get(key(cx, cz));
        if (t != null) t[(x - cx * CELL) + 2 * (z - cz * CELL)] = top;
    }

    /** Asks the ground again for the cell of a column that could not be read, and wakes the mud beside it. */
    public void unblock(int x, int z) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        grid.unblock(cx, cz);
        grid.wakeRound(cx, cz);
    }

    /** Cells whose mud still counts as moving, or could. */
    public int live() {
        return grid.liveCells();
    }

    public int awake() {
        return grid.awakeCells();
    }

    /** Game seconds run. */
    public double time() {
        return grid.time();
    }

    /** All the mud there is or was: what came out of the source and what was put in along the way, m3. */
    public double volume() {
        return grid.emitted();
    }

    /** Share of the mud that has gone missing in the arithmetic (tests). */
    public double ledgerError() {
        return grid.ledgerError();
    }

    /** Cell-substeps run, the measure of the work done. */
    public long work() {
        return grid.cellSteps();
    }
}
