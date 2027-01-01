// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The ground a great eruption's pyroclastic current covers, as the server sweeps it: the ellipse of round 229, or (an
 * eruption begun with calderaCurrentFollowsGround on, in one of the mod's worlds) the run over the land of
 * {@link CurrentRunout}. Every place the current is asked about goes through one of these, so the live sweep, the
 * creatures it kills and the land loaded long after (CalderaAftermath) agree.
 *
 * <p>A field is worked out once per eruption (and once again after a restart, the same: it reads only the generator's
 * broad ground), on a worker of the game's own as the scene's ground for the clients is (CalderaGround); until it is
 * ready {@link #of} answers null and the current waits. Some twenty thousand heights and two runs over them: a second
 * or two of the worker's time, well before the column falls back into the current.</p>
 */
public final class CurrentShape {

    /** The fields kept, the latest last: a few eruptions' at once (the live one and those whose land is still owed). */
    private static final int KEEP = 6;
    private static final Map<Key, Job> JOBS = new LinkedHashMap<>();

    /** An eruption's field by its vent, turn and space. */
    private record Key(double ox, double oz, double turn, double full) {}

    private static final class Job {
        volatile CurrentRunout.Field field;
        volatile boolean failed;
    }

    /** The vent's x and z, the current's turn, and its full reach (the eruption's space). */
    public final double ox, oz, turn, full;
    /** The run over the land, or null for the ellipse. */
    public final CurrentRunout.Field field;

    private CurrentShape(double ox, double oz, double turn, double full, CurrentRunout.Field field) {
        this.ox = ox;
        this.oz = oz;
        this.turn = turn;
        this.full = full;
        this.field = field;
    }

    /** The ellipse of round 229 (and the shape of every eruption begun before round 389). */
    public static CurrentShape ellipse(double ox, double oz, double turn, double full) {
        return new CurrentShape(ox, oz, turn, full, null);
    }

    /**
     * The shape of an eruption's current: the ellipse unless {@code follows}, the run over the land once it is worked
     * out (null until then: the caller waits), the ellipse again where the world has no broad ground of the mod's (a
     * world of another generator) or the work failed.
     */
    public static CurrentShape of(ServerLevel level, double ox, double oz, double turn, double full, boolean follows) {
        if (!follows || full <= 0 || !RawGround.ready()) return ellipse(ox, oz, turn, full);
        // The turn as the world keeps it (a float), so the live scene and its aftermath share one field.
        turn = (float) turn;
        Key key = key(ox, oz, turn, full);
        Job job;
        synchronized (JOBS) {
            job = JOBS.get(key);
            if (job == null) {
                job = new Job();
                JOBS.put(key, job);
                while (JOBS.size() > KEEP) JOBS.remove(JOBS.keySet().iterator().next());
                start(job, ox, oz, turn, full, level.getSeaLevel());
            }
        }
        if (job.failed) return ellipse(ox, oz, turn, full);
        CurrentRunout.Field f = job.field;
        return f == null ? null : new CurrentShape(ox, oz, turn, full, f);
    }

    /**
     * The run over the land of an eruption whose current follows the ground, if it is worked out already (nothing is
     * started): null otherwise.
     */
    public static CurrentShape known(double ox, double oz, double turn, double full) {
        if (full <= 0 || !RawGround.ready()) return ellipse(ox, oz, turn, full);
        turn = (float) turn;
        Job job;
        synchronized (JOBS) {
            job = JOBS.get(key(ox, oz, turn, full));
        }
        if (job != null && job.failed) return ellipse(ox, oz, turn, full);
        CurrentRunout.Field f = job == null ? null : job.field;
        return f == null ? null : new CurrentShape(ox, oz, turn, full, f);
    }

    private static Key key(double ox, double oz, double turn, double full) {
        return new Key(ox, oz, turn, full);
    }

    /** The shape of a live scene's current. */
    static CurrentShape of(ServerLevel level, com.jeladastudios.ftsgeology.network.CalderaPreviewPacket scene) {
        return of(level, scene.origin().getX() + 0.5, scene.origin().getZ() + 0.5, scene.turn(), scene.profile().space(),
                CalderaAftermath.follows(level, scene));
    }

    private static void start(Job job, double ox, double oz, double turn, double full, int sea) {
        Runnable work = () -> {
            try {
                long t0 = System.nanoTime();
                job.field = CurrentRunout.build(ox, oz, turn, full, sea,
                        (x, z) -> RawGround.coarseAt((int) Math.floor(x), (int) Math.floor(z)));
                GeysersMod.LOGGER.info("Pyroclastic current over the ground at {} {}: {} by {} cells of {} blocks in {} ms",
                        Math.round(ox), Math.round(oz), job.field.nu, job.field.nv, Math.round(job.field.cell),
                        (System.nanoTime() - t0) / 1_000_000L);
            } catch (Throwable e) {
                job.failed = true;
                GeysersMod.LOGGER.warn("Pyroclastic current over the ground: the work failed, the ellipse instead", e);
            }
        };
        try {
            Util.backgroundExecutor().execute(work);
        } catch (Throwable e) {
            job.failed = true;
        }
    }

    /** The fields are the world's: forgotten as the server stops. */
    static void forgetAll() {
        synchronized (JOBS) {
            JOBS.clear();
        }
    }

    /**
     * Where the current first comes over a place, in its full reach's units (under {@link CalderaFallout#BURN} it is
     * reached at full reach; at a front {@code front}, times {@code full / front}).
     *
     * @param cut the land's own cut there ({@link #cut}), 1 where it is not read
     */
    public double arrive(double x, double z, double cut) {
        if (field == null) return CalderaFallout.inCurrent(x - ox, z - oz, full, turn);
        return field.arrive(x, z) * cut;
    }

    /** The place the bed's rules read (the ellipse's eFull): under {@link CalderaFallout#BEHIND} bedded, to BURN scorched. */
    public double bed(double x, double z, double cut) {
        if (field == null) return CalderaFallout.inCurrent(x - ox, z - oz, full, turn);
        double at = field.bed(x, z) * cut;
        return hill(x, z) ? Math.max(CalderaFallout.BEHIND + HILL, at) : at;
    }

    /** Whether a place is on high ground only the surge came over ({@link CurrentRunout.Field#hill}). */
    public boolean hill(double x, double z) {
        return field != null && field.hill(x, z);
    }

    /** How far inside the scorched band, at either end, a hill only the surge came over is held. */
    private static final double HILL = 0.01;

    /** A column's place against the rim as it really ran ({@link CalderaFallout#rim}): on such a hill never past the scorch. */
    public double rim(int x, int z, double bed) {
        double rim = CalderaFallout.rim(x, z, bed, full);
        return hill(x + 0.5, z + 0.5) ? Math.min(CalderaFallout.BURN - HILL, rim) : rim;
    }

    /**
     * How much sooner or later the current comes to a column for the land's own shape: its valleys sooner, its backs
     * later (CurrentRunout.factors), read on the lattice of the land loaded round it and blended between its points. Never
     * by the column's own block: near the current's rim a single block up or down moved the place by ten blocks and more,
     * so on a stepped slope the rim fell between the steps, and burnt and green ground lay in stripes along the contours.
     */
    public double cut(ServerLevel level, double x, double z) {
        if (field == null) return 1;
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), cx = bx >> 4, cz = bz >> 4;
        return CurrentRunout.between(lattice(level, cx, cz).factors, SPAN,
                (double) (bx - cx * 16 + CurrentRunout.AROUND) / STEP, (double) (bz - cz * 16 + CurrentRunout.AROUND) / STEP);
    }

    /** How deep in a hollow under the ground round it a column lies, 0 to 1 (always 0 for the ellipse). */
    public double hollow(double ground, double around) {
        return field == null ? 0 : CurrentRunout.hollow(ground, around);
    }

    /** A lattice of the ground round a chunk, {@link #STEP} blocks apart, out {@link CurrentRunout#AROUND} past it. */
    private static final int STEP = CurrentRunout.LATTICE, SPAN = (16 + 2 * CurrentRunout.AROUND) / STEP + 1;

    /** The lattice round a chunk: its points' ground (NaN where not loaded), and the live current's cut at each. */
    private record Lattice(double[] heights, float[] factors) {}

    /** The lattices read this tick, by chunk: a shape is asked for anew each tick, so none outlives the land it read. */
    private final Map<Long, Lattice> lattices = new java.util.HashMap<>();

    /** Reads only loaded chunks' heightmaps: some two hundred reads a chunk. */
    private Lattice lattice(ServerLevel level, int cx, int cz) {
        return lattices.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(cx, cz), k -> {
            int x0 = cx * 16 - CurrentRunout.AROUND, z0 = cz * 16 - CurrentRunout.AROUND;
            double[] h = new double[SPAN * SPAN];
            for (int i = 0; i < SPAN; i++) {
                for (int j = 0; j < SPAN; j++) {
                    int x = x0 + i * STEP, z = z0 + j * STEP;
                    h[i * SPAN + j] = com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)
                            ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
                            : Double.NaN;
                }
            }
            return new Lattice(h, CurrentRunout.factors(h, SPAN));
        });
    }

    /**
     * Where a column of the loaded land stands to the current's touch as it runs, at a front of {@code front}: burnt
     * under {@link CalderaFallout#BURN}. The place the clients draw the cloud by (the field and the cut read on the
     * lattice, CurrentRunout.factors), a little behind the front line (CurrentRunout.lag) so the cloud is there first.
     * The ellipse's own place where the current keeps to it.
     */
    public double touch(ServerLevel level, double x, double z, double front) {
        if (field == null || front <= 0) return at(x, z, front);
        double broad = field.arrive(x, z) * full / front * (1 + CurrentRunout.lag(front / full));
        // Out of reach whatever the ground's cut, or well inside: not read.
        if (broad * (1 - CurrentRunout.VALLEY) > CalderaFallout.BURN || broad * (1 + CurrentRunout.RIDGE) < CalderaFallout.BEHIND) return broad;
        return broad * cut(level, x, z);
    }

    /**
     * The mean ground round each column of a chunk (u fastest: index dx * 16 + dz), {@link CurrentRunout#AROUND} blocks
     * each way, from the heightmaps of the chunks loaded there (a lattice {@link #STEP} apart, the land not loaded left
     * out); null for the ellipse.
     */
    public double[] around(net.minecraft.server.level.ServerLevel level, int cx, int cz) {
        if (field == null) return null;
        double[] lattice = lattice(level, cx, cz).heights;
        double[] sum = new double[(SPAN + 1) * (SPAN + 1)];
        int[] cnt = new int[(SPAN + 1) * (SPAN + 1)];
        for (int i = 0; i < SPAN; i++) {
            for (int j = 0; j < SPAN; j++) {
                double h = lattice[i * SPAN + j];
                int c = 1;
                if (Double.isNaN(h)) h = c = 0;
                int k = (i + 1) * (SPAN + 1) + j + 1;
                sum[k] = h + sum[k - (SPAN + 1)] + sum[k - 1] - sum[k - (SPAN + 1) - 1];
                cnt[k] = c + cnt[k - (SPAN + 1)] + cnt[k - 1] - cnt[k - (SPAN + 1) - 1];
            }
        }
        double[] out = new double[256];
        int across = 2 * CurrentRunout.AROUND;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                // Lattice points within AROUND of the column, either way: those from its own offset on.
                int i0 = (dx + STEP - 1) / STEP, j0 = (dz + STEP - 1) / STEP;
                int i1 = Math.min(SPAN, (across + dx) / STEP + 1), j1 = Math.min(SPAN, (across + dz) / STEP + 1);
                int a = i1 * (SPAN + 1) + j1, b = i0 * (SPAN + 1) + j1, c = i1 * (SPAN + 1) + j0, d = i0 * (SPAN + 1) + j0;
                int n = cnt[a] - cnt[b] - cnt[c] + cnt[d];
                out[dx * 16 + dz] = n == 0 ? Double.NaN : (sum[a] - sum[b] - sum[c] + sum[d]) / n;
            }
        }
        return out;
    }

    /** Where a place lies in the current at a front of {@code front}: under 1 inside it (CalderaFallout.inCurrent's). */
    public double at(double x, double z, double front) {
        if (front <= 0) return Double.MAX_VALUE;
        if (field == null) return CalderaFallout.inCurrent(x - ox, z - oz, front, turn);
        return arrive(x, z, 1) * full / front;
    }

    /** Whether any column of a chunk may be reached by the current at a front of {@code front}. */
    public boolean reaches(int cx, int cz, double front) {
        if (front <= 0) return false;
        if (field == null) return CalderaFallout.reaches(cx, cz, ox, oz, front, turn);
        double low = field.lowest(cx * 16, cz * 16, cx * 16 + 16, cz * 16 + 16) * (1 - CurrentRunout.VALLEY);
        return low * full / front <= CalderaFallout.BURN;
    }

    /**
     * Whether a chunk may be reached by an eruption's current at {@code front} whose field is not worked out yet: the
     * most it could be, the ellipse as far out as the field's grid goes.
     */
    public static boolean mayReach(int cx, int cz, double ox, double oz, double front, double turn) {
        return CalderaFallout.reaches(cx, cz, ox, oz, front * CurrentRunout.CAP, turn);
    }
}
