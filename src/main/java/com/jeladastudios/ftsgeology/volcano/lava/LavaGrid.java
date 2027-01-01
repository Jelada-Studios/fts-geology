// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.PriorityQueue;

/**
 * One lava flow as a sparse heightfield: a cellular automaton of the MAGFLOW kind (Vicari et al. 2007) on block
 * columns, with no Minecraft types in it, so it can be run and tested on its own (round 306, plan 5.1, step 1).
 *
 * <h2>What a cell holds</h2>
 * Each block column the lava has reached is a cell of {@code dx} by {@code dx} (10 m) with a molten thickness h, a core
 * temperature, a crust age and a few flags, kept in {@link Tile}s of 16 by 16 cells. Lava that has frozen in a cell is
 * kept as {@code solid} and is ground to the lava that comes after.
 *
 * <h2>One substep</h2>
 * <ol>
 * <li><b>Effusion.</b> Each vent gets its share of {@code EffusionCurve.volume(t, t + dt)} at the vent temperature.</li>
 * <li><b>Flux</b> (pass 1, reads the state only). For an awake cell i and each of its eight neighbours j lower in
 *     head ({@code head = ground + roughness + solid + h}) by dz over a distance L (dx, or dx sqrt 2 on a diagonal),
 *     with {@code s = dz / sqrt(dz^2 + L^2)} the sine of the slope between them:
 *     the Bingham critical thickness is {@code hcr = tauY / (rho g s)} (Hulme 1974; written as
 *     {@code tauY sqrt(dz^2 + L^2) / (rho g dz)} in MAGFLOW). Below it the lava holds still on that slope. Above it the
 *     steady flux of a Bingham sheet goes over: {@code q = w dx / (3 mu) (rho g s h^3 - 1.5 tauY h^2 +
 *     0.5 tauY^3 / (rho g s)^2)}, which is MAGFLOW's {@code (tauY hcr^2 dx / 3 mu)(a^3 - 1.5 a^2 + 0.5)} with
 *     {@code a = h / hcr}, multiplied out so it stays finite when tauY is zero (then it is Jeffreys' Newtonian sheet).
 *     The weight w = 1 / (1 + sqrt 2) shares one sheet's flux among the eight directions so a wide sheet moves at
 *     Jeffreys' speed in any direction: summed over the downhill neighbours, the cardinals carry the gradient once and
 *     the diagonals sqrt 2 times (they move lava sqrt 2 further at a slope sqrt 2 gentler), so without w a sheet ran
 *     2.4 times too fast.</li>
 * <li><b>Limiter</b> (plan 3.1). The substep is fixed; a cell never sends more than a quarter of its volume in one,
 *     its outflows scaled down together, which caps the speed at {@code 0.25 dx / dt}, 1.1 m/s. And no single
 *     neighbour gets more than an eighth of the head difference times the cell area, so two cells on nearly level
 *     ground never swap which is higher (the flux of runny lava over a small dz would otherwise overshoot and
 *     oscillate). A cell whose outflow would move its lava slower than {@link #U_CREEP} sends nothing.</li>
 * <li><b>Apply</b> (pass 2). Volumes move, heat mixes with them, new cells become live.</li>
 * <li><b>Heat.</b> The two-part surface radiates ({@link Rheology}), the latent heat slows the last 100 K.</li>
 * <li><b>Crust.</b> {@code 0.0779 sqrt(t_hours)} m since the surface was last torn (Hon et al. 1994); a cell whose
 *     outflow per metre of width passes {@link #TEAR_Q} is torn.</li>
 * <li><b>Regime.</b> Aa once viscosity times shear rate passes the type's threshold (Peterson and Tilling 1980), or
 *     when most of the new lava came from aa; levee on a margin that has hardly moved, and hardly been fed, for 40
 *     substeps beside moving lava (a front cell still filling is not a margin), cleared again if it is torn; channel
 *     after 20 physics ticks of fast outflow.</li>
 * <li><b>Freeze</b>, the three stop rules: the core at the stop temperature; a stalled cell (no flow for 300
 *     substeps) whose crust has grown through it; a film under 5 cm with nothing coming in.</li>
 * <li><b>Sleep</b> (plan 3.2). A cell with no inflow and no outflow for 16 substeps leaves the passes. Its cooling and
 *     crust are then known in closed form, so the time it will freeze is put on a queue; it is woken by inflow, or when
 *     an awake neighbour finds it could now pour into it.</li>
 * </ol>
 *
 * <h2>Determinism</h2>
 * Everything runs in a fixed order from one thread: the awake list, then the cells queued this substep, in the order
 * they were queued; the sleep queue breaks ties by cell. The ground roughness is a hash of the seed and the column. So
 * the same seed and ground give the same field, bit for bit.
 *
 * <h2>The ledger</h2>
 * {@code emitted = molten volume of live cells + frozen}, in m3, to float rounding (plan 4.3 asks 0.1 %).
 */
public final class LavaGrid {

    /** Gravity, m/s2. */
    static final double G = 9.81;
    /** Flux weight per direction, so eight neighbours carry one sheet's flux (see the class comment). */
    static final double W = 1.0 / (1.0 + Math.sqrt(2.0));
    /** Crust growth, m per square root of an hour (Hon et al. 1994, Kilauea pahoehoe). */
    static final double CRUST_RATE = 0.0779;
    /**
     * Crust under which the surface still radiates as open lava, m. A pahoehoe skin stops glowing within minutes of
     * forming (Keszthelyi and Denlinger 1996, recalled); 2 cm of crust is about 4 model minutes old.
     */
    static final double SKIN = 0.02;
    /** Crust over which a cell is drawn as crusted, m (server-model 5.6). */
    static final double CRUSTED_AT = 0.1;
    /**
     * Outflow per metre of width that tears the surface, m2/s: a metre of lava moving at 5 cm/s. Pahoehoe sheets
     * advance under an unbroken skin at 0.01 to 0.1 m/s (Hon et al. 1994), channels do not; the design names
     * {@code tearQ} without a value, this one is chosen between those.
     */
    static final double TEAR_Q = 0.05;
    /** Outflow per metre of width of a channel, m2/s: 1 m3/s per 10 m (server-model 5.8). */
    static final double CHANNEL_Q = 0.1;
    /** Substeps of channel outflow before a cell is a channel: 20 physics ticks of 8 substeps. */
    static final int CHANNEL_STEPS = 160;
    /**
     * A margin whose inflow and outflow are both under this share of its fastest neighbour's outflow is calm
     * (server-model 5.8 counts the outflow only; then every front cell, still below its critical thickness while it
     * fills, became a levee: 1494 of 1508 live cells on a 2 degree plane after 3 hours, against 28 with the inflow).
     */
    static final double LEVEE_SHARE = 0.02;
    /** Calm substeps before a margin is a levee. */
    static final int LEVEE_STEPS = 40;
    /**
     * Still substeps before stop rule 2 may freeze a cell whose crust has grown through it (top crust at half the
     * thickness; the base chills as well). The design's rule 2 freezes any crusted cell still for 300 substeps, which
     * would stop a 2 m crusted sheet after 11 model minutes instead of the 30 to 100 hours of its core cooling (plan
     * section 2, item 2) and leave sleeping cells nothing to do; "crust grown through" keeps the rule for what it is
     * meant for, a stalled thin toe.
     */
    static final int STALL_STEPS = 300;
    /** Stop rule 3: a film thinner than this with no inflow joins the ground, m. */
    static final double FILM = 0.05;
    /** Still substeps before a cell sleeps (plan 3.2). */
    static final int SLEEP_STEPS = 16;
    /** Largest share of its volume a cell sends in one substep (plan 3.1). */
    static final double LIMIT_SHARE = 0.25;
    /** Largest share of the head difference times area one neighbour gets in a substep. */
    static final double RELAX_SHARE = 0.125;
    /**
     * Creep cut-off, m/s: a cell whose outflow would move its lava slower than this on average sends nothing. A
     * Bingham sheet only stops exactly at its critical thickness, which it nears ever more slowly, and with the small
     * yield strength of hot basalt that thickness is a few centimetres: without a cut-off no cell ever falls still and
     * none can sleep. 1 mm/s (3.6 m an hour) is under the slowest pahoehoe toes, 3 to 30 mm/s (Hon et al. 1994), and
     * one block in 40 game seconds at the 72 clock. Not in the plan; added for plan 3.2 to work at all.
     */
    static final double U_CREEP = 1.0e-3;
    /** Crust age at which the skin has formed ({@link #SKIN}), s. */
    static final double SKIN_AGE = 3600.0 * (SKIN / CRUST_RATE) * (SKIN / CRUST_RATE);

    /** Directions: E, SE, S, SW, W, NW, N, NE (x east, z south as in the game). */
    static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
    static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};
    /** Direction of a tile offset, indexed {@code (oz + 1) * 3 + (ox + 1)}; -1 for the tile itself. */
    private static final int[] DIR_OF = {5, 6, 7, 4, -1, 0, 3, 2, 1};

    /** The lava the vents pour: a flow that goes on with a new eruption takes on that eruption's ({@link #again}). */
    public LavaType type;
    public Rheology rheology;
    private final LavaGround ground;
    private final LavaSettings set;
    private final long seed;
    private final double dx, dxDiag, area, dt, roughAmp;
    private final double fluxPre, creepVolume, relax, passOn;
    private double rhoG;

    /**
     * Tiles by key. Primitive keys with fastutil's mixed hash: a boxed {@code Long} of {@code tx << 32 ^ tz} hashes to
     * {@code tx ^ tz}, so every tile on a diagonal lands in one bucket (round 340).
     */
    private final Long2ObjectOpenHashMap<Tile> tiles = new Long2ObjectOpenHashMap<>();
    private final ArrayList<Tile> tileList = new ArrayList<>();
    private int[] awake = new int[256];
    private int nAwake;
    private int[] next = new int[256];
    private int[] queued = new int[64];
    private int nQueued;
    private int[] retired = new int[64];
    private int nRetired;
    private final PriorityQueue<Sleeper> sleepers = new PriorityQueue<>();
    private int[] vents = new int[0];
    private EffusionCurve curve = EffusionCurve.constant(0.0, 0.0);
    /**
     * How far along its curve the vent is, model s since the last eruption began ({@link #again}): the substeps' own time,
     * or, for a flow with a basin, the clock it is asked to keep ({@link #keepPace}).
     */
    private double curveAt;
    /** Where on the curve the vent should be by now, whatever the substeps have managed ({@link #keepPace}). */
    private double curveDue;
    /** Lava the vent owes the basin still, m3, and how far the basin has risen since its sleeping cells were last woken, m. */
    private double owed, risen;
    /** Whether a column is in the basin the vents pour into; null for none. */
    private IntPredicate2 basin;
    /** Where lava has come about as far as it may, null for no limit, and the live cells heaped up there. */
    private IntPredicate2 edge;
    private int edgeCells;

    /** A question about a column. */
    @FunctionalInterface
    public interface IntPredicate2 {
        boolean test(int x, int z);
    }

    /** The most the basin's lava rises by the vents' owed lava in a substep, m. */
    private static final double RISE_MOST = 0.25;
    /** Sleeping lava in the basin wakes after it has risen this much, m, to run on at its shore. */
    private static final double RISE_WAKES = 0.3;
    /** Shallower lava than this in the basin is a front, no pond to well up in, m. */
    private static final double POND_LEAST = 2.0;

    private boolean originSet;
    private double origin;
    private double time;
    private long substeps;
    private double emitted, frozen;
    /** Of {@link #emitted}, the lava that was there before: an old lake's, taken in as melt ({@link #adopt}), m3. */
    private double inherited;
    private int liveCells;
    private long cellSteps;
    /** Sleeping cells woken so far. */
    private long wakes;

    /** Cells a pass goes through between two looks at the deadline ({@link #stepPart}). */
    static final int SLICE = 32;
    /** Where a substep cut by a deadline stands: 0 between substeps, 1 pass 1, 2 pass 2 on the awake, 3 on the queued. */
    private int phase, cursor, nNext;

    /** Cells frozen since the driver last asked, when it keeps a journal (see {@link #drainFrozen}). */
    private boolean journal;
    private int[] frozenLog = new int[64];
    private int nFrozenLog;

    // Scratch for pass 1, one cell at a time.
    private final Tile[] nt = new Tile[8];
    private final int[] nc = new int[8];
    private final double[] dv = new double[8];
    private final double[] dRate = new double[8], dCap = new double[8], dScratch = new double[8];

    public LavaGrid(LavaType type, Rheology rheology, LavaGround ground, LavaSettings settings, long seed) {
        this.type = type;
        this.rheology = rheology;
        this.ground = ground;
        this.set = settings;
        this.seed = seed;
        this.dx = settings.dx;
        this.dxDiag = settings.dx * Math.sqrt(2.0);
        this.area = settings.dx * settings.dx;
        this.dt = settings.dt;
        this.roughAmp = Double.isNaN(settings.roughness) ? type.roughness : settings.roughness;
        this.rhoG = type.rho * G;
        this.fluxPre = W * dx / 3.0;
        this.creepVolume = U_CREEP * dt * dx;
        this.relax = settings.relax;
        this.passOn = settings.passOn;
    }

    // ------------------------------------------------------------------ set-up

    /** Makes a column a vent; the effusion curve is shared out evenly among the vents. */
    public void addVent(int x, int z) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), true);
        int c = (x & 15) | ((z & 15) << 4);
        readGround(t, c);
        t.flags[c] |= Tile.VENT;
        vents = Arrays.copyOf(vents, vents.length + 1);
        vents[vents.length - 1] = pack(t, c);
    }

    /**
     * Pours from these columns and no others from now on, {@code xz} their x and z one after the other (round 418): the
     * row of a flank eruption opens vent by vent and closes again to one. What the curve still holds is shared out among
     * the vents open now; nothing poured already changes. Between substeps.
     */
    public void setVents(int[] xz) {
        if (phase != 0) stepPart(Long.MAX_VALUE);
        for (int p : vents) tileList.get(p >>> 8).flags[p & 255] &= ~Tile.VENT;
        vents = new int[0];
        for (int i = 0; i + 1 < xz.length; i += 2) addVent(xz[i], xz[i + 1]);
    }

    public void setEffusion(EffusionCurve curve) {
        this.curve = curve;
    }

    /** Puts lava straight into a column between substeps, counted as emitted. */
    public void pour(int x, int z, double volume, double temperature) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), true);
        int c = (x & 15) | ((z & 15) << 4);
        readGround(t, c);
        int f = t.flags[c];
        // Asleep it is on no list, though waking marks it awake: it is put on the list here as a dry cell is.
        boolean listed = (f & Tile.AWAKE) != 0;
        if ((f & Tile.SLEEP) != 0) {
            wakeUp(t, c);
            f = t.flags[c];
        }
        if ((f & Tile.LIVE) == 0) {
            activate(t, c, temperature);
            f = t.flags[c];
        }
        double v = t.h[c] * area;
        t.temp[c] = (float) ((t.temp[c] * v + temperature * volume) / (v + volume));
        t.h[c] = (float) ((v + volume) / area);
        emitted += volume;
        if (!listed) {
            t.flags[c] = f | Tile.AWAKE;
            awake = push(awake, nAwake++, pack(t, c));
        }
    }

    /**
     * Takes melt out of a live column for good (round 420): what the sea breaks up where lava runs into it, which lies as
     * rubble under water from then on and is no lava any more. {@code leave} metres stay. The sleeping cells round it are
     * asked again: what was held up by it may run on. Between substeps only. Returns the volume taken, m3.
     */
    public double drain(int x, int z, double volume, double leave) {
        if (phase != 0) return 0.0;
        Tile t = tileOf(x, z);
        if (t == null) return 0.0;
        int c = (x & 15) | ((z & 15) << 4);
        if ((t.flags[c] & Tile.LIVE) == 0 || (t.flags[c] & Tile.VENT) != 0) return 0.0;
        double take = Math.min(volume, (t.h[c] - leave) * area);
        if (!(take > 0.0)) return 0.0;
        if ((t.flags[c] & Tile.SLEEP) != 0) {
            wakeUp(t, c);
            awake = push(awake, nAwake++, pack(t, c));
        }
        t.h[c] = (float) (t.h[c] - take / area);
        drained += take;
        wakeRound(x, z);
        return take;
    }

    /** Volume taken out by {@link #drain} so far, m3. */
    public double drained() {
        return drained;
    }

    private double drained;

    /**
     * Takes in {@code metres} of melt that lies in a column already (round 407): an old lake's, which a new eruption
     * finds in its crater. It is live lava of this flow from now on, and counts as emitted, and as {@link #inherited}.
     */
    public void adopt(int x, int z, double metres, double temperature) {
        if (!(metres > 0.0)) return;
        if (phase != 0) stepPart(Long.MAX_VALUE);
        pour(x, z, metres * area, temperature);
        inherited += metres * area;
    }

    /**
     * Melts a column's set lava again, all of it (round 407): a crater's lake that stays molten has cells the cooling
     * rule froze under a face that never set, and to the next eruption they are the melt they show. Nothing is added:
     * what was frozen is molten. Between substeps. Returns the metres melted.
     */
    public double remelt(int x, int z, double temperature) {
        if (phase != 0) stepPart(Long.MAX_VALUE);
        Tile t = tileOf(x, z);
        if (t == null) return 0.0;
        int c = (x & 15) | ((z & 15) << 4);
        double m = t.solid[c];
        if (!(m > 0.0)) return 0.0;
        double was = emitted;
        t.solid[c] = 0f;
        frozen -= m * area;
        pour(x, z, m * area, temperature);
        emitted = was;
        return m;
    }

    /**
     * A new eruption takes the flow up again (round 407): its vents, its lava and its curve, counted from now. Every
     * cell goes on as it is, with its melt, its heat and its set rock. The lava already out behaves as the new
     * eruption's does; its temperature is its own.
     */
    public void again(LavaType type, EffusionCurve curve) {
        if (phase != 0) stepPart(Long.MAX_VALUE);
        for (int p : vents) tileList.get(p >>> 8).flags[p & 255] &= ~Tile.VENT;
        vents = new int[0];
        this.type = type;
        this.rheology = Rheology.of(type);
        this.rhoG = type.rho * G;
        this.curve = curve;
        this.curveAt = 0.0;
        this.curveDue = 0.0;
        this.owed = 0.0;
    }

    /** Over how many model seconds the vents' rate follows the curve, 0 for at once; and what they hold back for it, m3. */
    private double evenOver, heldBack, lastOut;

    /**
     * Has the vents follow their curve softly (round 428): what it brings is handed on over {@code seconds}, so a rate
     * that jumps comes out as one that swells and dies down, from one eruption of the flow into the next too. Not a cubic
     * metre less is poured for it, only later.
     */
    public void even(double seconds) {
        evenOver = Math.max(0.0, seconds);
    }

    /** What the vents pour now, m3/s. */
    public double rate() {
        return evenOver > 0.0 || heldBack > 0.0 ? lastOut / dt : curve.rate(curveTime());
    }

    /** Whether the curve has run out, whatever the vents still hold back ({@link #even}). */
    public boolean curveOver() {
        return curveAt >= curve.tEnd && owed <= 0.0;
    }

    /** Model seconds along the effusion curve since the last eruption began; short of its end while lava is owed yet. */
    public double curveTime() {
        return owed > 0.0 || heldBack > 0.0 ? Math.min(curveAt, curve.tEnd - dt) : curveAt;
    }

    /**
     * The columns near the furthest this lava may run (round 409); null for no limit. The ground past it, which its
     * driver gives as a wall, turns the lava along the limit, and it spreads there into an apron. While live lava stands
     * {@link #HEAP} blocks thick on one of these columns the vents hold back, as they do with too many live cells, so
     * that no cliff of lava is heaped up at the limit.
     */
    public void setEdge(IntPredicate2 edge) {
        this.edge = edge;
    }

    /** How thick lava may lie near the furthest it may run before the vents hold back, blocks. */
    static final double HEAP = 1.5;

    /** Live cells heaped up near the furthest the lava may run ({@link #setEdge}): with any, the vents hold back. */
    public int edgeCells() {
        return edgeCells;
    }

    /** The columns whose pond takes what the vents owe ({@link #keepPace}); null for none. */
    public void setBasin(IntPredicate2 basin) {
        this.basin = basin;
    }

    /**
     * Asks the vents of a flow with a basin to be {@code seconds} along their curve by the next substep (round 407). A
     * wide crater's lake has thousands of cells, and a server's time does not run them at the clock's full pace: the
     * eruption then poured a tenth of its lava before its volcano fell quiet. What the vents owe beyond a substep's own
     * share wells up through the whole pond, as thin on every column as the next, for a deep pond of melt levels itself in
     * far less time than the substeps here stand for. Every cubic metre is counted as emitted.
     */
    public void keepPace(double seconds) {
        curveDue = Math.max(curveDue, seconds);
    }

    /** Sets the crust age of a live cell, model seconds since its surface was torn. */
    public void setCrustAge(int x, int z, double seconds) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), false);
        if (t != null) t.age[(x & 15) | ((z & 15) << 4)] = (float) seconds;
    }

    /** Keeps a column's surface torn whatever its flux, as a channel through it would (tests, later the driver). */
    public void holdOpen(int x, int z) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), true);
        t.flags[(x & 15) | ((z & 15) << 4)] |= Tile.HELD_OPEN;
    }

    // ------------------------------------------------------------------ the substep

    /** Runs whole substeps until at least {@code seconds} of model time have passed. */
    public void advance(double seconds) {
        double end = time + seconds - 1e-9;
        while (time < end) step();
    }

    /** Runs n substeps. */
    public void run(int n) {
        for (int i = 0; i < n; i++) step();
    }

    /** One substep of {@code dt} model seconds (the rest of it, if one was begun with {@link #stepPart}). */
    public void step() {
        stepPart(Long.MAX_VALUE);
    }

    /**
     * Runs the substep under way, or a new one, until it is done or the {@code System.nanoTime()} deadline passes;
     * true when the substep is done. Pass 1 and pass 2 are each cut into slices of {@link #SLICE} cells and the
     * deadline is looked at between slices, so a server gives the model only the time it has, and a substep too big for
     * one tick goes on in the next (server-model 6.2). Pass 1 only reads the state and adds up inflows, and pass 2 never
     * starts before pass 1 has covered every cell, so a substep cut anywhere gives the same numbers, bit for bit, as
     * one run straight through: the flow's shape does not depend on how busy the server was, only its clock does.
     * Between two calls the driver may read the field and the journal, but must not pour, hold open or stop: those
     * are for between substeps ({@link #freezeAll} finishes the substep itself first).
     */
    public boolean stepPart(long deadline) {
        groundNanos = 0L;
        boolean timed = deadline != Long.MAX_VALUE;
        if (phase == 0) {
            freezeSleepers();
            effuse();
            phase = 1;
            cursor = 0;
        }
        if (phase == 1) {
            while (cursor < nAwake) {
                int to = Math.min(nAwake, cursor + SLICE);
                fluxPass(cursor, to);
                cursor = to;
                if (timed && cursor < nAwake && System.nanoTime() >= deadline) return false;
            }
            cellSteps += nAwake;
            phase = 2;
            cursor = 0;
            nNext = 0;
            if (timed && System.nanoTime() >= deadline) return false;
        }
        if (phase == 2) {
            while (cursor < nAwake) {
                int to = Math.min(nAwake, cursor + SLICE);
                for (int n = cursor; n < to; n++) {
                    int p = awake[n];
                    if (apply(tileList.get(p >>> 8), p & 255)) next = push(next, nNext++, p);
                }
                cursor = to;
                if (timed && cursor < nAwake && System.nanoTime() >= deadline) return false;
            }
            phase = 3;
            cursor = 0;
        }
        while (cursor < nQueued) {
            int to = Math.min(nQueued, cursor + SLICE);
            applyQueued(cursor, to);
            cursor = to;
            if (timed && cursor < nQueued && System.nanoTime() >= deadline) return false;
        }
        nQueued = 0;
        int[] swap = awake;
        awake = next;
        next = swap;
        nAwake = nNext;
        for (int i = 0; i < nRetired; i++) {
            int p = retired[i];
            tileList.get(p >>> 8).vout[p & 255] = 0f;
        }
        nRetired = 0;
        time += dt;
        substeps++;
        phase = 0;
        cursor = 0;
        return true;
    }

    /** How long the last {@link #stepPart} asked the driver for new ground, ns: once a column, the first time lava nears it. */
    public long groundNanos() {
        return groundNanos;
    }

    private long groundNanos;

    /** Whether a substep has been begun and not finished. */
    public boolean midSubstep() {
        return phase != 0;
    }

    private void effuse() {
        double at = curveAt;
        curveAt = at + dt;
        if (vents.length == 0) return;
        double vol = curve.volume(at, at + dt);
        if (basin != null && curveDue > curveAt && curveAt < curve.tEnd) {
            double to = Math.min(curveDue, curve.tEnd);
            owed += curve.volume(curveAt, to);
            curveAt = to;
        }
        if (liveCells >= set.maxLiveCells || edgeCells > 0) {
            owed = 0.0;
            return;
        }
        if (owed > 0.0) {
            double took = wellUp(owed);
            owed -= took;
            // No pond in the basin to take it (its lava ran off, or never stood deep): once the curve is run out, the
            // vents pour what they owe themselves, at the most they poured at. It was owed for ever before, and the flow
            // with it never ended and never set.
            if (took <= 0.0 && curveAt >= curve.tEnd) {
                double late = Math.min(owed, curve.qPeak * dt);
                if (late <= 0.0 || owed - late < 1e-6 * late) late = owed;
                owed -= late;
                vol += late;
            }
        }
        if (evenOver > 0.0 || heldBack > 0.0) {
            heldBack += vol;
            vol = evenOver > 0.0 ? heldBack * -Math.expm1(-dt / evenOver) : heldBack;
            // The last of it at once: it would be a trickle for ever.
            if (curveAt >= curve.tEnd && heldBack < 0.03 * curve.qPeak * evenOver) vol = Math.min(heldBack, Math.max(vol, 0.03 * curve.qPeak * dt));
            heldBack -= vol;
            if (heldBack < 1e-6 * vol) heldBack = 0.0;
        }
        lastOut = vol;
        if (vol <= 0.0) return;
        double each = vol / vents.length;
        for (int p : vents) {
            Tile t = tileList.get(p >>> 8);
            int c = p & 255;
            t.vin[c] += (float) each;
            t.heatIn[c] += (float) (each * type.tVent);
            emitted += each;
            queue(t, c);
        }
    }

    /** Raises the basin's pond by this much lava at most, m3, evenly; what it took. With no pond there yet, nothing. */
    private double wellUp(double volume) {
        int n = 0;
        for (Tile t : tileList) {
            for (int c = 0; c < Tile.CELLS; c++) if (ponded(t, c)) n++;
        }
        if (n == 0) return 0.0;
        double rise = Math.min(volume / (n * area), RISE_MOST), took = 0.0;
        risen += rise;
        boolean wake = risen >= RISE_WAKES;
        if (wake) risen = 0.0;
        for (Tile t : tileList) {
            for (int c = 0; c < Tile.CELLS; c++) {
                if (!ponded(t, c)) continue;
                float was = t.h[c];
                t.h[c] = (float) (was + rise);
                double added = t.h[c] - was;
                t.temp[c] = (float) ((t.temp[c] * (double) was + type.tVent * added) / t.h[c]);
                took += added;
                if (wake && (t.flags[c] & Tile.SLEEP) != 0) queue(t, c);
            }
        }
        emitted += took * area;
        // Rounding must not leave a crumb owed for ever.
        return rise * n * area >= volume * (1.0 - 1e-9) ? volume : took * area;
    }

    /** Whether a cell is the basin's pond: live, deep enough, and in the basin. */
    private boolean ponded(Tile t, int c) {
        return (t.flags[c] & Tile.LIVE) != 0 && t.h[c] >= POND_LEAST && basin.test(t.tx * 16 + (c & 15), t.tz * 16 + (c >> 4));
    }

    private void queue(Tile t, int c) {
        int f = t.flags[c];
        if ((f & (Tile.AWAKE | Tile.QUEUED)) == 0) {
            t.flags[c] = f | Tile.QUEUED;
            queued = push(queued, nQueued++, pack(t, c));
        }
    }

    /** Pass 1 over awake cells {@code from} to {@code to}: their flux out, read only but for the inflow sums it adds up. */
    private void fluxPass(int from, int to) {
        final double dt = this.dt;
        for (int n = from; n < to; n++) {
            int p = awake[n];
            Tile t = tileList.get(p >>> 8);
            int c = p & 255;
            float hi = t.h[c];
            if (hi <= 0f) {
                t.vout[c] = 0f;
                t.dir[c] = -1;
                continue;
            }
            double ti = t.temp[c];
            double mu = rheology.viscosity(ti);
            double tau = rheology.yieldStrength(ti);
            double headI = (double) t.base[c] + t.solid[c] + hi;
            int lx = c & 15, lz = c >>> 4;
            double sum = 0.0;
            double h2 = (double) hi * hi, h3 = h2 * hi;
            for (int d = 0; d < 8; d++) {
                dv[d] = 0.0;
                dRate[d] = 0.0;
                Tile o = neighbour(t, lx, lz, d);
                int oc = ((lx + DX[d]) & 15) | (((lz + DZ[d]) & 15) << 4);
                nt[d] = o;
                nc[d] = oc;
                int of = o.flags[oc];
                if ((of & Tile.GROUND) == 0) {
                    readGround(o, oc);
                    of = o.flags[oc];
                }
                if ((of & Tile.BLOCKED) != 0) continue;
                double headJ = (double) o.base[oc] + o.solid[oc] + o.h[oc];
                double dz = headI - headJ;
                double len = (d & 1) == 0 ? dx : dxDiag;
                if (dz <= 0.0) {
                    if (dz < 0.0 && (of & Tile.SLEEP) != 0 && (of & Tile.QUEUED) == 0) wakeCheck(o, oc, -dz, len);
                    continue;
                }
                double on = passOn > 0.0 ? passOn * o.vout[oc] : 0.0;
                double v = pour(hi, h2, h3, mu, tau, dz, len, on);
                if (v <= 0.0) continue;
                dv[d] = v;
                dRate[d] = dz / len;
                dCap[d] = relax * dz * area + on;
                sum += v;
            }
            double hx = 0.0, hz = 0.0;
            if (sum > 0.0 && set.steer > 0.0) {
                // Down the fall line, not a 45 degree fan (round 394, FlowSteer); the whole outflow kept.
                fallLine(t, lx, lz);
                double gx = fall[0], gz = fall[1], gl = Math.sqrt(gx * gx + gz * gz);
                boolean ground = gl >= FlowSteer.GROUND_FROM;
                if (ground) {
                    hx = gx / gl;
                    hz = gz / gl;
                } else {
                    // Level ground (round 394, round 2): the lava keeps the heading it came with, steered as a gentle
                    // slope would steer it, so a tongue that leaves a slope runs on across the flat rather than opening
                    // into a fan at its foot; at a vent on the flat (no heading yet) it spreads every way as before.
                    double ax = t.headX[c], az = t.headZ[c], al = Math.sqrt(ax * ax + az * az);
                    if (al > HEADING_FROM) {
                        hx = ax / al;
                        hz = az / al;
                        double g = FlowSteer.GROUND_FROM + set.heading * Math.min(1.0, (al - HEADING_FROM) / (1.0 - HEADING_FROM))
                                * (FlowSteer.GROUND_FULL - FlowSteer.GROUND_FROM);
                        gx = hx * g;
                        gz = hz * g;
                    }
                }
                FlowSteer.share(dv, dRate, dCap, dScratch, set.steer, gx, gz, ground);
                if (set.stepSpread > 0.0) {
                    int main = FlowSteer.stepWay(dv, dRate, STEP_RATE);
                    if (main >= 0 && across(t, lx, lz, main) < STEP_WIDTH) FlowSteer.stepSpread(dv, dRate, dCap, STEP_RATE, set.stepSpread);
                }
                sum = 0.0;
                for (int d = 0; d < 8; d++) sum += dv[d];
            }
            if (sum <= 0.0 || sum < creepVolume * hi) {
                t.vout[c] = 0f;
                t.dir[c] = -1;
                continue;
            }
            double limit = LIMIT_SHARE * hi * area;
            double scale = sum > limit ? limit / sum : 1.0;
            boolean aa = (t.flags[c] & Tile.AA) != 0;
            int best = -1;
            double bestV = 0.0;
            for (int d = 0; d < 8; d++) {
                double v = dv[d];
                if (v <= 0.0) continue;
                v *= scale;
                Tile o = nt[d];
                int oc = nc[d];
                o.vin[oc] += (float) v;
                o.heatIn[oc] += (float) (v * ti);
                // The heading the lava takes with it: this cell's own, else the way it goes.
                if (hx != 0.0 || hz != 0.0) {
                    o.inHX[oc] += (float) (v * hx);
                    o.inHZ[oc] += (float) (v * hz);
                } else {
                    double k = (d & 1) == 0 ? 1.0 : INV_SQRT2;
                    o.inHX[oc] += (float) (v * DX[d] * k);
                    o.inHZ[oc] += (float) (v * DZ[d] * k);
                }
                if (aa) o.aaIn[oc] += (float) v;
                queue(o, oc);
                if (v > bestV) {
                    bestV = v;
                    best = d;
                }
            }
            t.vout[c] = (float) (sum * scale);
            t.dir[c] = (byte) best;
        }
    }

    /** Drop, m per m, from which a cell pours over a step (round 399, Y2): a block down over a block. */
    static final double STEP_RATE = 0.8;
    /** Share of a step's outflow that goes to its sides (round 399, Y2, {@link FlowSteer#stepSpread}). */
    static final double STEP_SPREAD = 0.06;

    /**
     * The stream's width at a cell pouring over a step (round 399, Y2), at most this: a stream as wide spreads to its
     * sides no more, so a staircase widens a narrow tongue by a column or so and does not open it into a fan.
     */
    static final int STEP_WIDTH = 4;

    /** Live cells in a row across way {@code d} through a cell, itself included, counted out to two each side. */
    private int across(Tile t, int lx, int lz, int d) {
        int n = 1;
        for (int side = 2; side <= 6; side += 4) {
            int s = (d + side) & 7;
            for (int k = 1; k <= 2; k++) {
                int nx = lx + DX[s] * k, nz = lz + DZ[s] * k;
                int ox = nx >> 4, oz = nz >> 4;
                Tile o = ox == 0 && oz == 0 ? t : t.nb[DIR_OF[(oz + 1) * 3 + ox + 1]];
                if (o == null || (o.flags[(nx & 15) | ((nz & 15) << 4)] & Tile.LIVE) == 0) break;
                n++;
            }
        }
        return n;
    }

    /** Length of a cell's heading under which it has none: its lava came from every way (a vent, a pond). */
    static final double HEADING_FROM = 0.5;
    private static final double INV_SQRT2 = 1.0 / Math.sqrt(2.0);

    /** Scratch: the ground's fall line round the cell pass 1 is on, metres down per metre east and south. */
    private final double[] fall = new double[2];
    /** Columns either side the ground's fall line is taken over (round 394, FlowSteer): a step of three columns. */
    static final int FALL_REACH = 3;

    /**
     * The fall line of the ground round a cell (round 394, T1): central differences of the bare ground over
     * {@link #FALL_REACH} columns each way along x and z, or the furthest both sides of which have been read; 0 along
     * an axis with no such pair. Reads only what is read already (no ground is asked for here), within the cell's own
     * tile and the eight round it. The set lava is left out: a flow's own frozen lava down its middle tipped the fall
     * line out toward its edges, and the flow widened as it went.
     */
    private void fallLine(Tile t, int lx, int lz) {
        fall[0] = fallAlong(t, lx, lz, 1, 0);
        fall[1] = fallAlong(t, lx, lz, 0, 1);
    }

    private double fallAlong(Tile t, int lx, int lz, int ax, int az) {
        for (int r = FALL_REACH; r >= 1; r--) {
            double lo = groundNear(t, lx - ax * r, lz - az * r), hi = groundNear(t, lx + ax * r, lz + az * r);
            if (!Double.isNaN(lo) && !Double.isNaN(hi)) return (lo - hi) / (2.0 * r * dx);
        }
        return 0.0;
    }

    /** The ground at a cell given by its place in tile {@code t}'s frame (within one tile of it); NaN unread. */
    private double groundNear(Tile t, int lx, int lz) {
        int ox = lx >> 4, oz = lz >> 4;
        Tile o = ox == 0 && oz == 0 ? t : t.nb[DIR_OF[(oz + 1) * 3 + ox + 1]];
        if (o == null) return Double.NaN;
        int c = (lx & 15) | ((lz & 15) << 4);
        int f = o.flags[c];
        if ((f & Tile.GROUND) == 0 || (f & Tile.BLOCKED) != 0) return Double.NaN;
        return o.base[c];
    }

    /**
     * The volume a cell of thickness {@code hi} would send down a head drop {@code dz} over {@code len} in a substep:
     * the Bingham flux, capped at the share of the drop that keeps the pair from overshooting; 0 at or under the
     * critical thickness. {@code h2} and {@code h3} are {@code hi} squared and cubed; {@code on} is what the lower cell
     * passes on itself ({@link LavaSettings#passOn}), m3.
     */
    private double pour(double hi, double h2, double h3, double mu, double tau, double dz, double len, double on) {
        double gs = rhoG * dz / Math.sqrt(dz * dz + len * len);
        if (hi * gs <= tau) return 0.0; // at or under the critical thickness: holds still
        double q = fluxPre / mu * (gs * h3 - 1.5 * tau * h2 + 0.5 * tau * tau * tau / (gs * gs));
        if (q <= 0.0) return 0.0;
        double v = q * dt;
        double cap = relax * dz * area + on;
        return v > cap ? cap : v;
    }

    /**
     * A sleeping cell higher than an awake neighbour: wake it if pass 1 would now let it pour, that is if it is over
     * its critical thickness toward that neighbour and its whole outflow passes the creep cut-off ({@link #U_CREEP})
     * that may have put it to sleep. Without the second test a cell stopped by creep alone was woken every substep
     * beside a lower awake cell, fell asleep again sixteen substeps later and left a new sleeper in the queue each
     * time. Its yield strength and viscosity are taken at the temperature it fell asleep with, which is no lower than
     * its true one now, so a cell that could pour is never left asleep.
     */
    private void wakeCheck(Tile o, int oc, double dz, double len) {
        double tau = rheology.yieldStrength(o.temp[oc]);
        double gs = rhoG * dz / Math.sqrt(dz * dz + len * len);
        if (o.h[oc] * gs <= tau) return; // the cheap test first
        if (wouldPour(o, oc)) queue(o, oc);
    }

    /**
     * Whether a cell's outflow this substep, summed as pass 1 sums it over its eight neighbours, passes the creep
     * cut-off. Reads only (but for the ground of a neighbour not yet read, as pass 1 would); it keeps off the scratch
     * arrays pass 1 is using when it asks.
     */
    private boolean wouldPour(Tile t, int c) {
        double hi = t.h[c];
        if (hi <= 0.0) return false;
        double ti = t.temp[c];
        double mu = rheology.viscosity(ti);
        double tau = rheology.yieldStrength(ti);
        double headI = (double) t.base[c] + t.solid[c] + hi;
        double h2 = hi * hi, h3 = h2 * hi;
        int lx = c & 15, lz = c >>> 4;
        double sum = 0.0;
        for (int d = 0; d < 8; d++) {
            Tile o = neighbour(t, lx, lz, d);
            int oc = ((lx + DX[d]) & 15) | (((lz + DZ[d]) & 15) << 4);
            if ((o.flags[oc] & Tile.GROUND) == 0) readGround(o, oc);
            if ((o.flags[oc] & Tile.BLOCKED) != 0) continue;
            double dz = headI - ((double) o.base[oc] + o.solid[oc] + o.h[oc]);
            if (dz <= 0.0) continue;
            sum += pour(hi, h2, h3, mu, tau, dz, (d & 1) == 0 ? dx : dxDiag, 0.0);
        }
        return sum > 0.0 && sum >= creepVolume * hi;
    }

    /**
     * Pass 2 over the cells queued this substep, {@code from} to {@code to} (new lava, woken, or fed by a vent), after
     * the awake ones: each is woken or made live, then applied as an awake cell is ({@link #apply}: volumes and heat,
     * heat loss, crust, regime, freezing and sleep).
     */
    private void applyQueued(int from, int to) {
        for (int n = from; n < to; n++) {
            int p = queued[n];
            Tile t = tileList.get(p >>> 8);
            int c = p & 255;
            int f = t.flags[c] & ~Tile.QUEUED;
            t.flags[c] = f;
            if ((f & Tile.SLEEP) != 0) {
                wakeUp(t, c);
            } else if ((f & Tile.LIVE) == 0) {
                float vin = t.vin[c];
                activate(t, c, vin > 0f ? t.heatIn[c] / vin : type.tVent);
            }
            t.flags[c] |= Tile.AWAKE;
            if (apply(t, c)) next = push(next, nNext++, p);
        }
    }

    /** Applies one awake cell's substep. Returns whether it stays awake. */
    private boolean apply(Tile t, int c) {
        int f = t.flags[c];
        double vin = t.vin[c], vout = t.vout[c];
        double hOld = t.h[c];
        double vRem = hOld * area - vout;
        double vNew = vRem + vin;
        double temp = t.temp[c];
        if (vin > 0.0) {
            temp = (temp * vRem + t.heatIn[c]) / vNew;
            if ((f & Tile.AA) == 0 && t.aaIn[c] > 0.5 * vin) f |= Tile.AA;
            double keep = Math.max(0.0, vRem);
            t.headX[c] = (float) ((t.headX[c] * keep + t.inHX[c]) / (keep + vin));
            t.headZ[c] = (float) ((t.headZ[c] * keep + t.inHZ[c]) / (keep + vin));
        }
        t.inHX[c] = 0f;
        t.inHZ[c] = 0f;
        if (vNew < 0.0) vNew = 0.0;
        double h = vNew / area;
        t.vin[c] = 0f;
        t.heatIn[c] = 0f;
        t.aaIn[c] = 0f;

        double perWidth = vout / (dt * dx);
        // A margin, beside ground with no lava, is torn and made a channel only by a stronger outflow (round 389).
        boolean margin = perWidth > TEAR_Q && (f & Tile.HELD_OPEN) == 0 && atMargin(t, c);
        boolean torn = (f & Tile.HELD_OPEN) != 0 || perWidth > tearQ(TEAR_Q, margin);
        double age = torn ? 0.0 : t.age[c] + dt;
        double crust = CRUST_RATE * Math.sqrt(age / 3600.0);
        f = torn ? f | Tile.TORN : f & ~Tile.TORN;
        f = crust >= CRUSTED_AT ? f | Tile.CRUSTED : f & ~Tile.CRUSTED;

        if (set.cooling && h > 0.0) {
            int regime = regime(f, crust);
            double loss = rheology.radiation(temp, regime) * dt / (type.rho * rheology.cpEff(temp) * h);
            temp -= loss;
        }

        // Pahoehoe or aa: viscosity times shear rate, gamma = 3 u / h with u the mean speed out of the cell.
        if ((f & Tile.AA) == 0 && vout > 0.0 && hOld > 0.0) {
            double u = vout / (dt * hOld * dx);
            if (rheology.viscosity(temp) * 3.0 * u / hOld > type.tauAA) f |= Tile.AA;
        }
        int ch = perWidth > tearQ(CHANNEL_Q, margin) ? Math.min(t.chan[c] + 1, Short.MAX_VALUE) : 0;
        t.chan[c] = (short) ch;
        f = ch >= CHANNEL_STEPS ? f | Tile.CHANNEL : f & ~Tile.CHANNEL;
        if (torn) {
            f &= ~Tile.LEVEE;
            t.calm[c] = 0;
        } else if ((f & Tile.LEVEE) == 0) {
            double fastest = fastestNeighbour(t, c);
            if (fastest > 0.0) {
                if (Math.max(vin, vout) < LEVEE_SHARE * fastest) {
                    int calm = t.calm[c] + 1;
                    t.calm[c] = (short) Math.min(calm, Short.MAX_VALUE);
                    if (calm > LEVEE_STEPS) f |= Tile.LEVEE;
                } else {
                    t.calm[c] = 0;
                }
            }
        }
        int still = vin == 0.0 && vout == 0.0 ? Math.min(t.still[c] + 1, Short.MAX_VALUE) : 0;
        t.still[c] = (short) still;
        t.h[c] = (float) h;
        t.temp[c] = (float) temp;
        t.age[c] = (float) age;
        if (edge != null || (f & Tile.EDGE) != 0) {
            boolean heaped = edge != null && h + t.solid[c] >= HEAP * dx && edge.test(t.worldX(c), t.worldZ(c));
            if (heaped != ((f & Tile.EDGE) != 0)) {
                f ^= Tile.EDGE;
                edgeCells += heaped ? 1 : -1;
            }
        }

        boolean effusing = (f & Tile.VENT) != 0 && curveTime() < curve.tEnd;
        boolean freeze = (set.cooling && temp <= type.tStop)
                || (!effusing && set.cooling && still >= STALL_STEPS && crust >= 0.5 * h)
                || (!effusing && vin == 0.0 && h < FILM);
        if (freeze) {
            t.flags[c] = f;
            freeze(t, c);
            return false;
        }
        if (set.sleeping && still >= SLEEP_STEPS && !effusing && (f & Tile.HELD_OPEN) == 0) {
            t.flags[c] = (f & ~Tile.AWAKE) | Tile.SLEEP;
            fallAsleep(t, c);
            return false;
        }
        t.flags[c] = f;
        return true;
    }

    /** The radiating regime of a cell that is not asleep. */
    private static int regime(int f, double crust) {
        if ((f & Tile.TORN) != 0) return Rheology.OPEN;
        if ((f & Tile.AA) != 0) return Rheology.AA;
        if ((f & Tile.LEVEE) != 0) return Rheology.CRUSTED;
        return crust < SKIN ? Rheology.OPEN : Rheology.CRUSTED;
    }

    /**
     * How many times the outflow that tears a surface (or makes a channel) a margin needs (round 389). A flow's margins
     * are its coolest part: the lava there is thin, drags on the ground beside it and moves slowest, so they skin over
     * first and stand as a crusted band outside the open channel (Hulme 1974). With one threshold for all, the outer
     * column of a flow on a slope, still running downhill, was torn as the channel was and drawn as a rim of open lava
     * outside the crust of its levees, hotter-looking than the crust inside it.
     */
    static final double MARGIN_TEAR = 3.0;

    /** The outflow per metre of width over which a cell is torn or a channel: {@code q}, or for a margin three times it. */
    static double tearQ(double q, boolean margin) {
        return margin ? q * MARGIN_TEAR : q;
    }

    /** Whether a cell is a margin of the flow: a side neighbour holds no live lava (bare ground or set rock). */
    private boolean atMargin(Tile t, int c) {
        int lx = c & 15, lz = c >>> 4;
        for (int d = 0; d < 8; d += 2) {
            int nx = lx + DX[d], nz = lz + DZ[d];
            int ox = nx >> 4, oz = nz >> 4;
            Tile o = ox == 0 && oz == 0 ? t : t.nb[DIR_OF[(oz + 1) * 3 + ox + 1]];
            if (o == null || (o.flags[(nx & 15) | ((nz & 15) << 4)] & Tile.LIVE) == 0) return true;
        }
        return false;
    }

    private double fastestNeighbour(Tile t, int c) {
        int lx = c & 15, lz = c >>> 4;
        double best = 0.0;
        for (int d = 0; d < 8; d++) {
            int nx = lx + DX[d], nz = lz + DZ[d];
            int ox = nx >> 4, oz = nz >> 4;
            Tile o = ox == 0 && oz == 0 ? t : t.nb[DIR_OF[(oz + 1) * 3 + ox + 1]];
            if (o == null) continue;
            float v = o.vout[(nx & 15) | ((nz & 15) << 4)];
            if (v > best) best = v;
        }
        return best;
    }

    private void freeze(Tile t, int c) {
        double h = t.h[c];
        t.solid[c] += (float) h;
        frozen += h * area;
        t.h[c] = 0f;
        if ((t.flags[c] & Tile.EDGE) != 0) edgeCells--;
        t.flags[c] = (t.flags[c] & ~(Tile.LIVE | Tile.AWAKE | Tile.SLEEP | Tile.TORN | Tile.EDGE)) | Tile.FROZEN;
        t.live--;
        liveCells--;
        retire(t, c);
        if (journal) frozenLog = push(frozenLog, nFrozenLog++, pack(t, c));
    }

    /**
     * Freezes every live cell now and stops the vents: the flow is ended by hand (the driver's stop command). A substep
     * under way is finished first, so no volume is on its way between cells and the ledger still holds.
     */
    public void freezeAll() {
        if (phase != 0) stepPart(Long.MAX_VALUE);
        vents = new int[0];
        heldBack = 0.0;
        for (int n = 0; n < nQueued; n++) {
            int p = queued[n];
            Tile t = tileList.get(p >>> 8);
            t.flags[p & 255] &= ~Tile.QUEUED;
        }
        nQueued = 0;
        nAwake = 0;
        sleepers.clear();
        for (Tile t : tileList) {
            if (t.live == 0) continue;
            for (int c = 0; c < Tile.CELLS; c++) {
                if ((t.flags[c] & Tile.LIVE) != 0) freeze(t, c);
            }
        }
        for (Tile t : tileList) Arrays.fill(t.vout, 0f);
        nRetired = 0;
    }

    /** A test of a cell's column, for {@link #freezeWhere}. */
    public interface CellTest {
        boolean test(int x, int z);
    }

    /**
     * Stops the vents and freezes the live cells whose column passes {@code test}, between substeps (round 389): a new
     * flow taking over this one's crater sets the crater's lava, while the lava that spilled out of it runs on down the
     * slope with nothing more coming. Before, the whole flow was frozen at once ({@link #freezeAll}) and a front 354
     * blocks downhill stopped dead. A substep under way is finished first, as there. Returns the cells frozen.
     */
    public int freezeWhere(CellTest test) {
        if (phase != 0) stepPart(Long.MAX_VALUE);
        vents = new int[0];
        heldBack = 0.0;
        int n = 0;
        for (Tile t : tileList) {
            if (t.live == 0) continue;
            for (int c = 0; c < Tile.CELLS; c++) {
                if ((t.flags[c] & Tile.LIVE) == 0 || !test.test(t.worldX(c), t.worldZ(c))) continue;
                freeze(t, c);
                t.vout[c] = 0f;
                n++;
            }
        }
        if (n == 0) return 0;
        // The frozen cells leave the awake list; one left queued is no longer live and is made live again only by
        // lava that comes to it, as any frozen cell is. A sleeper's entry is stale now and is passed over.
        int k = 0;
        for (int i = 0; i < nAwake; i++) {
            int p = awake[i];
            if ((tileList.get(p >>> 8).flags[p & 255] & Tile.LIVE) != 0) awake[k++] = p;
        }
        nAwake = k;
        return n;
    }

    private void retire(Tile t, int c) {
        retired = push(retired, nRetired++, pack(t, c));
    }

    private void activate(Tile t, int c, double temperature) {
        int f = t.flags[c];
        f &= ~(Tile.FROZEN | Tile.AA | Tile.LEVEE | Tile.CHANNEL | Tile.CRUSTED | Tile.TORN);
        t.flags[c] = f | Tile.LIVE;
        t.temp[c] = (float) temperature;
        t.age[c] = 0f;
        t.h[c] = 0f;
        t.headX[c] = 0f;
        t.headZ[c] = 0f;
        t.calm[c] = 0;
        t.still[c] = 0;
        t.chan[c] = 0;
        if (Float.isNaN(t.firstLava[c])) t.firstLava[c] = (float) time;
        t.live++;
        liveCells++;
    }

    // ------------------------------------------------------------------ sleeping cells

    private static final class Sleeper implements Comparable<Sleeper> {
        final float at;
        final int cell;

        Sleeper(float at, int cell) {
            this.at = at;
            this.cell = cell;
        }

        @Override
        public int compareTo(Sleeper o) {
            int k = Float.compare(at, o.at);
            return k != 0 ? k : Integer.compare(cell, o.cell);
        }
    }

    private void fallAsleep(Tile t, int c) {
        double now = time + dt;
        t.sleepAt[c] = (float) now;
        double delay = freezeDelay(t, c);
        float at = (float) Math.min(now + delay, Float.MAX_VALUE);
        t.freezeAt[c] = at;
        if (!Double.isInfinite(delay)) sleepers.add(new Sleeper(at, pack(t, c)));
        retire(t, c);
    }

    /**
     * Time from now until a sleeping cell would freeze: the sooner of its core reaching the stop temperature (stop
     * rule 1) and its crust growing through it after the stall time (stop rule 2), both in closed form.
     */
    private double freezeDelay(Tile t, int c) {
        if (!set.cooling) return Double.POSITIVE_INFINITY;
        int f = t.flags[c];
        double h = t.h[c], t0 = t.temp[c], age0 = t.age[c];
        double toStop;
        int later = sleepRegime(f);
        if (later == Rheology.CRUSTED && (f & Tile.LEVEE) == 0 && age0 < SKIN_AGE) {
            double open = SKIN_AGE - age0;
            double direct = rheology.timeToCool(t0, type.tStop, h, Rheology.OPEN);
            if (direct <= open) {
                toStop = direct;
            } else {
                double t1 = rheology.coolStill(t0, h, open, Rheology.OPEN);
                toStop = open + rheology.timeToCool(t1, type.tStop, h, Rheology.CRUSTED);
            }
        } else {
            toStop = rheology.timeToCool(t0, type.tStop, h, later);
        }
        double half = 0.5 * h / CRUST_RATE;
        double through = Math.max(3600.0 * half * half - age0, (STALL_STEPS - t.still[c]) * dt);
        return Math.max(0.0, Math.min(toStop, through));
    }

    /** The regime a sleeping cell radiates in once its skin has formed. */
    private static int sleepRegime(int f) {
        return (f & Tile.AA) != 0 ? Rheology.AA : Rheology.CRUSTED;
    }

    /** Brings a sleeping cell's temperature and crust up to the start of this substep and puts it back in the passes. */
    private void wakeUp(Tile t, int c) {
        double slept = time - t.sleepAt[c];
        if (slept > 0.0) {
            int f = t.flags[c];
            double h = t.h[c], t0 = t.temp[c], age0 = t.age[c];
            double temp;
            if (!set.cooling || h <= 0.0) {
                temp = t0;
            } else {
                int later = sleepRegime(f);
                if (later == Rheology.CRUSTED && (f & Tile.LEVEE) == 0 && age0 < SKIN_AGE) {
                    double open = Math.min(slept, SKIN_AGE - age0);
                    temp = rheology.coolStill(t0, h, open, Rheology.OPEN);
                    temp = rheology.coolStill(temp, h, slept - open, Rheology.CRUSTED);
                } else {
                    temp = rheology.coolStill(t0, h, slept, later);
                }
            }
            t.temp[c] = (float) temp;
            t.age[c] = (float) (age0 + slept);
        }
        t.still[c] = 0;
        t.flags[c] = (t.flags[c] & ~Tile.SLEEP) | Tile.AWAKE;
        wakes++;
    }

    private void freezeSleepers() {
        while (!sleepers.isEmpty() && sleepers.peek().at <= time) {
            Sleeper s = sleepers.poll();
            Tile t = tileList.get(s.cell >>> 8);
            int c = s.cell & 255;
            if ((t.flags[c] & Tile.SLEEP) == 0 || t.freezeAt[c] != s.at) continue; // woken since
            freeze(t, c);
        }
    }

    // ------------------------------------------------------------------ tiles and ground

    private static long key(int tx, int tz) {
        return ((long) tx << 32) ^ (tz & 0xffffffffL);
    }

    private Tile tileAt(int tx, int tz, boolean create) {
        Tile t = tiles.get(key(tx, tz));
        if (t != null || !create) return t;
        t = new Tile(tx, tz, tileList.size());
        tiles.put(key(tx, tz), t);
        tileList.add(t);
        for (int d = 0; d < 8; d++) {
            Tile o = tiles.get(key(tx + DX[d], tz + DZ[d]));
            if (o != null) {
                t.nb[d] = o;
                o.nb[(d + 4) & 7] = t;
            }
        }
        return t;
    }

    private Tile neighbour(Tile t, int lx, int lz, int d) {
        int nx = lx + DX[d], nz = lz + DZ[d];
        int ox = nx >> 4, oz = nz >> 4;
        if (ox == 0 && oz == 0) return t;
        int k = DIR_OF[(oz + 1) * 3 + ox + 1];
        Tile o = t.nb[k];
        return o != null ? o : tileAt(t.tx + ox, t.tz + oz, true);
    }

    private void readGround(Tile t, int c) {
        if ((t.flags[c] & Tile.GROUND) != 0) return;
        int x = t.worldX(c), z = t.worldZ(c);
        long g0 = System.nanoTime();
        double top = ground.top(x, z);
        groundNanos += System.nanoTime() - g0;
        if (Double.isNaN(top)) {
            t.flags[c] |= Tile.GROUND | Tile.BLOCKED;
            return;
        }
        if (!originSet) {
            origin = top;
            originSet = true;
        }
        t.base[c] = (float) (top - origin + roughness(x, z));
        t.flags[c] |= Tile.GROUND;
    }

    /**
     * Asks the ground again for a dry column whose ground has gone lower since it was read (round 385: the snow that
     * was its ground melted beside the lava). Only a cell that has never held lava, molten or frozen, and is no vent:
     * true where it was read again.
     */
    public boolean reground(int x, int z) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), false);
        if (t == null) return false;
        int c = (x & 15) | ((z & 15) << 4);
        int f = t.flags[c];
        if ((f & Tile.GROUND) == 0 || (f & (Tile.LIVE | Tile.FROZEN | Tile.VENT)) != 0 || t.h[c] > 0 || t.solid[c] > 0) {
            return false;
        }
        t.flags[c] &= ~(Tile.GROUND | Tile.BLOCKED);
        readGround(t, c);
        return true;
    }

    /** Asks the ground again for a column that could not be read, once its chunk is in memory. */
    public void unblock(int x, int z) {
        Tile t = tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), false);
        if (t == null) return;
        int c = (x & 15) | ((z & 15) << 4);
        if ((t.flags[c] & Tile.BLOCKED) != 0) {
            t.flags[c] &= ~(Tile.BLOCKED | Tile.GROUND);
            readGround(t, c);
        }
    }

    /**
     * Wakes the sleeping cells round a column whose ground was read again (round 406): lava asleep behind a wall that
     * would pour now runs on; left asleep it stood at the gap until it froze. Between substeps only: nothing is done
     * in the middle of one. Returns the cells woken.
     */
    public int wakeRound(int x, int z) {
        if (phase != 0) return 0;
        int n = 0;
        for (int d = 0; d < 8; d++) {
            int nx = x + DX[d], nz = z + DZ[d];
            Tile t = tileAt(Math.floorDiv(nx, 16), Math.floorDiv(nz, 16), false);
            if (t == null) continue;
            int c = (nx & 15) | ((nz & 15) << 4);
            if ((t.flags[c] & Tile.SLEEP) == 0 || !wouldPour(t, c)) continue;
            wakeUp(t, c);
            awake = push(awake, nAwake++, pack(t, c));
            n++;
        }
        return n;
    }

    /**
     * The seeded ground roughness of a column, metres, as {@link #roughness} gives it: the driver lifts a deep pond's
     * written surface by it, so that a level head is drawn level (round 355).
     */
    public double roughnessAt(int x, int z) {
        return roughness(x, z);
    }

    /**
     * The seeded ground roughness of a column, metres: two octaves of value noise, 16 and 4 cells across, two thirds
     * and one third of the amplitude (DOWNFLOW's perturbed ground, Favalli et al. 2005). It moves no rock; it only
     * tips the flux so lobes branch where the ground is nearly flat.
     */
    double roughness(int x, int z) {
        if (roughAmp <= 0.0) return 0.0;
        return roughAmp * (valueNoise(x, z, 16, 0x51ED2701L) * (2.0 / 3.0) + valueNoise(x, z, 4, 0x2B992DDFL) / 3.0);
    }

    private double valueNoise(int x, int z, int cells, long salt) {
        int x0 = Math.floorDiv(x, cells), z0 = Math.floorDiv(z, cells);
        double fx = (x - x0 * cells) / (double) cells, fz = (z - z0 * cells) / (double) cells;
        fx = fx * fx * (3.0 - 2.0 * fx);
        fz = fz * fz * (3.0 - 2.0 * fz);
        double a = lattice(x0, z0, salt), b = lattice(x0 + 1, z0, salt);
        double c = lattice(x0, z0 + 1, salt), d = lattice(x0 + 1, z0 + 1, salt);
        double top = a + (b - a) * fx, bottom = c + (d - c) * fx;
        return top + (bottom - top) * fz;
    }

    /** A value in [-1, 1) from the seed and a lattice point (the splitmix64 finaliser). */
    private double lattice(int x, int z, long salt) {
        long k = seed ^ salt ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        k = (k ^ (k >>> 30)) * 0xBF58476D1CE4E5B9L;
        k = (k ^ (k >>> 27)) * 0x94D049BB133111EBL;
        k ^= k >>> 31;
        return (k >>> 11) * 0x1.0p-52 - 1.0;
    }

    // ------------------------------------------------------------------ helpers

    private static int pack(Tile t, int c) {
        return (t.index << 8) | c;
    }

    private static int[] push(int[] a, int n, int v) {
        if (n >= a.length) a = Arrays.copyOf(a, a.length * 2);
        a[n] = v;
        return a;
    }

    private Tile tileOf(int x, int z) {
        return tileAt(Math.floorDiv(x, 16), Math.floorDiv(z, 16), false);
    }

    // ------------------------------------------------------------------ reading the field

    /** Molten thickness at a column, m (0 where there is none). */
    public double thickness(int x, int z) {
        Tile t = tileOf(x, z);
        return t == null ? 0.0 : t.h[(x & 15) | ((z & 15) << 4)];
    }

    /** Lava frozen at a column so far, m. */
    public double deposit(int x, int z) {
        Tile t = tileOf(x, z);
        return t == null ? 0.0 : t.solid[(x & 15) | ((z & 15) << 4)];
    }

    /** Core temperature of a live column now, K, with a sleeping cell's cooling caught up; NaN if not live. */
    public double temperature(int x, int z) {
        Tile t = tileOf(x, z);
        if (t == null) return Double.NaN;
        int c = (x & 15) | ((z & 15) << 4);
        int f = t.flags[c];
        if ((f & Tile.LIVE) == 0) return Double.NaN;
        if ((f & Tile.SLEEP) == 0) return t.temp[c];
        double slept = time - t.sleepAt[c];
        double h = t.h[c], t0 = t.temp[c], age0 = t.age[c];
        if (!set.cooling || slept <= 0.0) return t0;
        int later = sleepRegime(f);
        if (later == Rheology.CRUSTED && (f & Tile.LEVEE) == 0 && age0 < SKIN_AGE) {
            double open = Math.min(slept, SKIN_AGE - age0);
            double temp = rheology.coolStill(t0, h, open, Rheology.OPEN);
            return rheology.coolStill(temp, h, slept - open, Rheology.CRUSTED);
        }
        return rheology.coolStill(t0, h, slept, later);
    }

    /** Volume a column sent out in the last substep, m3. */
    public double outflow(int x, int z) {
        Tile t = tileOf(x, z);
        return t == null ? 0.0 : t.vout[(x & 15) | ((z & 15) << 4)];
    }

    /** Model time a column first got lava, s; NaN never. */
    public double firstLava(int x, int z) {
        Tile t = tileOf(x, z);
        return t == null ? Double.NaN : t.firstLava[(x & 15) | ((z & 15) << 4)];
    }

    public boolean isLive(int x, int z) {
        return has(x, z, Tile.LIVE);
    }

    public boolean isAsleep(int x, int z) {
        return has(x, z, Tile.SLEEP);
    }

    public boolean isAa(int x, int z) {
        return has(x, z, Tile.AA);
    }

    public boolean isLevee(int x, int z) {
        return has(x, z, Tile.LEVEE);
    }

    public boolean isChannel(int x, int z) {
        return has(x, z, Tile.CHANNEL);
    }

    public boolean isCrusted(int x, int z) {
        return has(x, z, Tile.CRUSTED);
    }

    private boolean has(int x, int z, int flag) {
        Tile t = tileOf(x, z);
        return t != null && (t.flags[(x & 15) | ((z & 15) << 4)] & flag) != 0;
    }

    /** What a visitor is told about each column the flow has touched. */
    public interface CellVisitor {
        void cell(int x, int z, double thickness, double deposit, double firstLava, boolean live);
    }

    /** Visits every column that holds lava or rock from this flow, tile by tile in the order they were made. */
    public void visit(CellVisitor v) {
        for (Tile t : tileList) {
            for (int c = 0; c < Tile.CELLS; c++) {
                int f = t.flags[c];
                if ((f & (Tile.LIVE | Tile.FROZEN)) == 0) continue;
                v.cell(t.worldX(c), t.worldZ(c), t.h[c], t.solid[c], t.firstLava[c], (f & Tile.LIVE) != 0);
            }
        }
    }

    // ------------------------------------------------------------------ for the driver

    /** What {@link #visitLive} and {@link #drainFrozen} say about a cell, as bits. */
    public static final int BIT_TORN = 1, BIT_CHANNEL = 2, BIT_AA = 4, BIT_LEVEE = 8, BIT_ASLEEP = 16, BIT_VENT = 32;
    /**
     * Said by {@link #visitLive} alone: a cell the open lava of a stream runs through, one with a skin (see
     * {@link #carried}) or an open one that is the stream itself and no edge of a wider one (see {@link #leads}).
     */
    public static final int BIT_CARRIED = 64;

    private static int bits(int f) {
        return ((f & Tile.TORN) != 0 ? BIT_TORN : 0) | ((f & Tile.CHANNEL) != 0 ? BIT_CHANNEL : 0)
                | ((f & Tile.AA) != 0 ? BIT_AA : 0) | ((f & Tile.LEVEE) != 0 ? BIT_LEVEE : 0)
                | ((f & Tile.SLEEP) != 0 ? BIT_ASLEEP : 0) | ((f & Tile.VENT) != 0 ? BIT_VENT : 0);
    }

    /** What the driver is told about each live cell: where, how much molten and set lava, its crust, its bits. */
    public interface LiveVisitor {
        void cell(int x, int z, double thickness, double deposit, double crust, int bits);
    }

    /**
     * Visits every live cell, awake or asleep, tile by tile in the order the tiles were made: the driver's look at
     * what each column should show, once a physics tick. Only tiles with live cells are gone through, 256 flag reads
     * each. A sleeping cell's crust is caught up to now in closed form, as {@link #temperature} does its heat.
     */
    public void visitLive(LiveVisitor v) {
        for (Tile t : tileList) {
            if (t.live == 0) continue;
            for (int c = 0; c < Tile.CELLS; c++) {
                int f = t.flags[c];
                if ((f & Tile.LIVE) == 0) continue;
                double age = t.age[c];
                if ((f & Tile.SLEEP) != 0) age += Math.max(0.0, time - t.sleepAt[c]);
                double crust = CRUST_RATE * Math.sqrt(age / 3600.0);
                int bits = bits(f);
                if ((f & Tile.SLEEP) != 0 ? corner(t, c) : (f & (Tile.TORN | Tile.CHANNEL)) != 0 ? leads(t, c) : carried(t, c)) bits |= BIT_CARRIED;
                v.cell(t.worldX(c), t.worldZ(c), t.h[c], t.solid[c], crust, bits);
            }
        }
    }

    /**
     * Outflow per metre of width over which a skinned cell between open ones carries their stream, m2/s, and the most
     * such cells in a row that are bridged.
     */
    static final double CARRY_Q = 0.3 * TEAR_Q;
    static final int CARRY_MOST = 3;

    /**
     * Whether a cell with a skin lies in the run of an open stream (round 422), for what is shown and nothing else. The
     * tear threshold asks each cell alone, and the edge of a flow for three times the outflow: a stream a column or two
     * wide is all edge, its cells lie on either side of that threshold as the ground steps, and it was shown as open
     * lava broken by single plates of crust. Lava that comes out of an open cell and is open again a cell or two on has
     * had no time to skin over between. So a cell is carried where:
     * <ul>
     * <li>what it passes on goes to an open cell, and an open cell pours into it, over {@link #CARRY_MOST} skinned cells
     *     in a row at the most, each with an outflow of {@link #CARRY_Q} or more; or</li>
     * <li>it is the corner two cells of the open stream, such ones among them, pour across: cells of a stream that runs
     *     aslant touch at their corners only, and looked like blocks laid apart. Of the two corners the lower is taken,
     *     unless the other is open. A cell may be the corner of several such pairs, and one of them is enough.</li>
     * </ul>
     */
    private boolean carried(Tile t, int c) {
        return between(t, c) || corner(t, c);
    }

    /** The first of the two: a skinned cell in a run of the stream between open cells. */
    private boolean between(Tile t, int c) {
        if (!runs(t, c)) return false;
        int gap = 1;
        // Down the stream to an open cell.
        Tile at = t;
        int ac = c;
        while (true) {
            int d = at.dir[ac];
            Tile o = beside(at, ac, d);
            int oc = besideCell(ac, d);
            if (o == null) return false;
            if (open(o, oc)) break;
            if (++gap > CARRY_MOST || !runs(o, oc)) return false;
            at = o;
            ac = oc;
        }
        // And up it, by the cell that pours the most this way.
        at = t;
        ac = c;
        while (true) {
            Tile from = null;
            int fc = 0;
            float most = 0f;
            boolean open = false;
            for (int d = 0; d < 8; d++) {
                Tile o = beside(at, ac, d);
                int oc = besideCell(ac, d);
                if (o == null || (o.flags[oc] & (Tile.LIVE | Tile.SLEEP)) != Tile.LIVE || o.dir[oc] != ((d + 4) & 7)) continue;
                boolean isOpen = open(o, oc);
                if (isOpen && !open || isOpen == open && o.vout[oc] > most) {
                    from = o;
                    fc = oc;
                    most = o.vout[oc];
                    open = isOpen;
                }
            }
            if (open) return true;
            if (from == null || ++gap > CARRY_MOST || !runs(from, fc)) return false;
            at = from;
            ac = fc;
        }
    }

    /** Whether a cell shows open for the stream's own sake, a corner apart. */
    private boolean streams(Tile t, int c) {
        return open(t, c) || between(t, c);
    }

    /** Share of an open cell's outflow the cells on either side of its way may have at the most for it to lead. */
    static final double LEAD_SHARE = 0.5;

    /**
     * Whether an open cell is its stream (round 422): what runs beside it, across the way it pours, is under
     * {@link #LEAD_SHARE} of its own outflow on either side. The edge of a sheet has the sheet's lava on one side of it
     * and wears the crust of its levee; a stream a column wide that had a skinned column on both sides somewhere up or
     * down its run was taken for such an edge there, and a plate of crust lay across the open lava.
     */
    private boolean leads(Tile t, int c) {
        int way = t.dir[c];
        if (way < 0) return false;
        float most = (float) (LEAD_SHARE * t.vout[c]);
        for (int turn = 2; turn <= 6; turn += 4) {
            int d = (way + turn) & 7;
            Tile o = beside(t, c, d);
            int oc = besideCell(c, d);
            if (o != null && (o.flags[oc] & (Tile.LIVE | Tile.SLEEP)) == Tile.LIVE && o.vout[oc] > most) return false;
        }
        return true;
    }

    /**
     * Whether a cell is the corner open lava pours across from one of its sides to another (see {@link #carried}). Asked
     * of the cells that have stopped too: beside a stream running aslant it is mostly they that lie at its corners.
     */
    private boolean corner(Tile t, int c) {
        for (int d = 0; d < 8; d += 2) {
            Tile a = beside(t, c, d);
            int ac = besideCell(c, d);
            if (a == null) continue;
            int way = a.dir[ac];
            if (way < 0 || (way & 1) == 0 || !streams(a, ac)) continue;
            Tile b = beside(a, ac, way);
            int bc = besideCell(ac, way);
            if (b == null || !streams(b, bc)) continue;
            // The other corner between the two: this cell is one of them where it lies beside b too.
            for (int turn = 1; turn <= 7; turn += 6) {
                int side = (way + turn) & 7, other = (way - turn) & 7;
                if (beside(a, ac, side) != t || besideCell(ac, side) != c) continue;
                Tile o = beside(a, ac, other);
                int oc = besideCell(ac, other);
                if (o == null || (o.flags[oc] & Tile.LIVE) == 0) return true;
                if (streams(o, oc)) continue;
                double mine = (double) t.base[c] + t.solid[c] + t.h[c], its = (double) o.base[oc] + o.solid[oc] + o.h[oc];
                if (mine < its || mine == its && turn == 1) return true;
            }
        }
        return false;
    }

    private static boolean open(Tile t, int c) {
        int f = t.flags[c];
        return (f & (Tile.LIVE | Tile.SLEEP)) == Tile.LIVE && (f & (Tile.TORN | Tile.CHANNEL)) != 0;
    }

    /** Whether an awake cell passes enough on to carry a stream. */
    private boolean runs(Tile t, int c) {
        return (t.flags[c] & (Tile.LIVE | Tile.SLEEP)) == Tile.LIVE && t.dir[c] >= 0 && t.vout[c] >= CARRY_Q * dt * dx;
    }

    /** The tile of the cell {@code d} of cell {@code c}, null where the flow has none; its place in it. */
    private static Tile beside(Tile t, int c, int d) {
        int ox = ((c & 15) + DX[d]) >> 4, oz = ((c >>> 4) + DZ[d]) >> 4;
        return ox == 0 && oz == 0 ? t : t.nb[DIR_OF[(oz + 1) * 3 + ox + 1]];
    }

    private static int besideCell(int c, int d) {
        return (((c & 15) + DX[d]) & 15) | ((((c >>> 4) + DZ[d]) & 15) << 4);
    }

    /** What the client's field is told about each live cell (client-smooth design 2.3). */
    public interface FieldVisitor {
        /**
         * {@code outflow} the volume the cell sent out in the last substep, m3, and {@code dir} its main way out, 0..7
         * as {@link #DX}/{@link #DZ} have them, or -1; {@code firstLava} model seconds.
         */
        void cell(int x, int z, double thickness, double deposit, double crust, int bits, double firstLava, double outflow,
                  int dir);
    }

    /** As {@link #visitLive}, with what the client's field needs on top: when lava came, and how it runs out. */
    public void visitField(FieldVisitor v) {
        for (Tile t : tileList) {
            if (t.live == 0) continue;
            for (int c = 0; c < Tile.CELLS; c++) {
                int f = t.flags[c];
                if ((f & Tile.LIVE) == 0) continue;
                double age = t.age[c];
                boolean asleep = (f & Tile.SLEEP) != 0;
                if (asleep) age += Math.max(0.0, time - t.sleepAt[c]);
                double crust = CRUST_RATE * Math.sqrt(age / 3600.0);
                v.cell(t.worldX(c), t.worldZ(c), t.h[c], t.solid[c], crust, bits(f), t.firstLava[c],
                        asleep ? 0.0 : t.vout[c], asleep ? -1 : t.dir[c]);
            }
        }
    }

    /** The model's time step, s. */
    public double dt() {
        return dt;
    }

    /** What the driver is told about a cell that has frozen. */
    public interface FrozenVisitor {
        void cell(int x, int z, double deposit, int bits);
    }

    /** Keeps a journal of the cells that freeze, for {@link #drainFrozen}. Off by default (tests, the map tool). */
    public void keepJournal() {
        journal = true;
    }

    /**
     * Hands every cell frozen since the last call to the visitor, in the order they froze, and empties the journal.
     * A cell frozen, woken by new lava and frozen again is handed over each time.
     */
    public void drainFrozen(FrozenVisitor v) {
        for (int i = 0; i < nFrozenLog; i++) {
            int p = frozenLog[i];
            Tile t = tileList.get(p >>> 8);
            int c = p & 255;
            if ((t.flags[c] & Tile.LIVE) != 0) continue; // live again already: the live visit has it
            v.cell(t.worldX(c), t.worldZ(c), t.solid[c], bits(t.flags[c]));
        }
        nFrozenLog = 0;
    }

    /** The effusion curve this flow pours by. */
    public EffusionCurve effusion() {
        return curve;
    }

    public double time() {
        return time;
    }

    public long substeps() {
        return substeps;
    }

    public int liveCells() {
        return liveCells;
    }

    public int awakeCells() {
        return nAwake;
    }

    public int tiles() {
        return tileList.size();
    }

    /** Cell-substeps run through the flux pass so far (the cost unit). */
    public long cellSteps() {
        return cellSteps;
    }

    /** Sleeping cells woken so far, by new lava or by a lower neighbour they may pour into. */
    public long wakes() {
        return wakes;
    }

    /** Volume poured so far, m3. */
    public double emitted() {
        return emitted;
    }

    /** Of the volume poured, what the flow took in with an old lake, m3 ({@link #adopt}). */
    public double inherited() {
        return inherited;
    }

    /** Volume frozen so far, m3. */
    public double frozen() {
        return frozen;
    }

    /** Molten volume in live cells, m3, summed now. */
    public double liveVolume() {
        double sum = 0.0;
        for (Tile t : tileList) {
            if (t.live == 0) continue;
            for (int c = 0; c < Tile.CELLS; c++) {
                if ((t.flags[c] & Tile.LIVE) != 0) sum += t.h[c];
            }
        }
        return sum * area;
    }

    /** Relative ledger error {@code |emitted - live - frozen - drained| / emitted}. */
    public double ledgerError() {
        if (emitted <= 0.0) return 0.0;
        return Math.abs(emitted - liveVolume() - frozen - drained) / emitted;
    }
}
