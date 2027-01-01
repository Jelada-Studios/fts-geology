// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.PrecursorSchedule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The steam and ash that rise over Yellowstone, or over a volcano waking for a great Plinian eruption, in the last
 * stretch before it: drawn on each client from what it is already told, by the timetable all clients share
 * ({@link PrecursorSchedule}), with puffs of its own ({@link PuffLayer}) and no march of the ash cloud's shader.
 * Yellowstone's unrest lasts two game days, some forty minutes of play: a cloud marched all that while would cost the
 * frame for nothing much to see.
 *
 * <p>First thin white steam from the hot ground, a plume and then two or three, bending downwind (Yellowstone's from
 * its basins, a volcano's from its crater). Then grey bursts from the vent, each a cauliflower of puffs thrown up and
 * left drifting, each higher than the last, the ash falling out of them downwind. Then, in the last minutes, a grey
 * column standing over the vent and growing, with short pulses in it, the sky downwind a little dimmer
 * ({@link #overhead}). Then the eruption's own scene takes over: nothing new is laid, and what is up fades out over
 * twenty seconds rather than drift off another way than the scene's wind (Yellowstone's wind here is the window's own
 * gentle drift, not the weather's, which a client cannot work out for a place far off).</p>
 *
 * <p>Yellowstone's is read from the unrest's window (GeyserClock.window, as the server sends it to every player: when it
 * began, when it erupts, and the caldera's middle and basins on the ground); a volcano's from its heartbeat
 * (ClientEruptions.plinianWakings, within 1024 blocks of it). Only in the overworld for Yellowstone; nothing is written
 * to the window, which in a game of one's own the server's side shares.</p>
 *
 * <p>The puffs are few for what they show: at most {@link #MOST} at once, {@link #STEAM_MOST} in each steam plume, a
 * burst's {@link #BURST_MOST} and {@link #COLUMN_MOST} in the column, fewer still where the player's detail distance is
 * under 1 ({@link #share}). Puffs under a pixel across are left out. The eruptionPrecursor client setting turns it all
 * off.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class PrecursorPlume {

    private PrecursorPlume() {}

    /** Puffs alive at once, all kinds together. */
    static final int MOST = 1_200;
    /** At most this many in each steam plume, and in the clearing column, at the full share. */
    static final int STEAM_MOST = 250, COLUMN_MOST = 400;
    /** Puffs thrown by the first burst, and how many more by each after it; never more than BURST_MOST, at the full share. */
    static final int BURST_FIRST = 20, BURST_MORE = 8, BURST_MOST = 60;
    /** Puffs in a Vulcanian pulse of the clearing column, at the full share. */
    static final int PULSE_PUFFS = 30;

    private static final PuffLayer LAYER = new PuffLayer(MOST);

    static {
        LAYER.dropSubPixel = true;
    }

    /** The kinds of puff, Puff.tag: steam of plume 0 to 2, a burst's, the clearing column's, ash falling out of a burst. */
    private static final int STEAM = 0, BURST = 3, COLUMN = 4, FALL = 5, KINDS = 6;

    /**
     * Yellowstone's heights, blocks: steam to 120 at its tallest, its last burst thrown to 200, the column from 150 to
     * 300 as the vent clears, some 45 blocks round at its foot (a sixth of the eruption's own column there, which the
     * scene then starts from: ClientCalderaPreview, ColumnGrow).
     */
    private static final double STEAM_TOP = 120, BURST_TOP = 200, COLUMN_LOW = 150, COLUMN_HIGH = 300, COLUMN_FOOT = 45;
    /**
     * A volcano's: the same steam, bursts a little over half as high, the column from 40 to 110 (the scene's own jet
     * before its main blast stands 112 high), five blocks round its foot.
     */
    private static final double STRATO_BURSTS = 0.55, STRATO_COLUMN_LOW = 40, STRATO_COLUMN_HIGH = 110, STRATO_FOOT = 5;
    /** How fast the steam and the column's ash rise at their foot, blocks a tick. */
    private static final double STEAM_RISE = 0.12, COLUMN_RISE = 0.3;
    /** How far off Yellowstone's are laid, blocks: well past anything else a player sees. */
    private static final double YELLOWSTONE_REACH = 16_000;
    /** How strong Yellowstone's drift is, of a steady wind (the heartbeat's wind over a volcano is the weather's own). */
    private static final double CALDERA_WIND = 0.7;
    /** Ticks what is up fades out over once the eruption's own scene is shown. */
    private static final int HAND_OVER = 400;

    /**
     * One place something rises over now: its key and seed, the vent (x, y, z), where its steam comes up, the wind, how
     * far its unrest has gone, its window's length in ticks, and whether it is a caldera's.
     */
    private record Source(long key, long seed, double x, double y, double z, double[][] steam, double windX,
                          double windZ, double progress, double length, boolean caldera) {}

    /** The sources of the last tick, for the sky's dimming downwind ({@link #overhead}). */
    private static volatile List<Source> live = List.of();
    /** Each source's progress at the tick before: bursts and pulses fall between it and the progress now. */
    private static final Map<Long, Double> LAST = new HashMap<>();
    /** The world the puffs were laid in. */
    private static ClientLevel shownIn;
    /** 1 while no scene is shown, falling to 0 over {@link #HAND_OVER} ticks once one is. */
    private static float fade = 1f;
    private static final int[] COUNT = new int[KINDS];

    /**
     * The share of the puffs drawn: all of them at the usual detail distance and over, half at half of it (the
     * PERFORMANCE ready setting), never under a quarter.
     */
    static double share() {
        return Math.max(0.25, Math.min(1.0, ClientConfig.ERUPTION_DETAIL_DISTANCE.get()));
    }

    /** Nothing kept: another world, the setting off, the player gone. */
    private static void clear() {
        LAYER.puffs.clear();
        LAST.clear();
        live = List.of();
        fade = 1f;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !ClientConfig.ERUPTION_PRECURSOR.get()) {
            if (!LAYER.puffs.isEmpty() || !LAST.isEmpty()) clear();
            shownIn = level;
            return;
        }
        if (level != shownIn) {
            clear();
            shownIn = level;
        }
        if (mc.isPaused()) return;
        long now = level.getGameTime();
        CalderaPreviewPacket scene = ClientCalderaPreview.scene();
        boolean sceneShown = scene != null && level.dimension().location().equals(scene.dimension());
        fade = sceneShown ? Math.max(0f, fade - 1f / HAND_OVER) : Math.min(1f, fade + 0.05f);
        step();
        if (sceneShown) {
            // The eruption's own: nothing new, and once all is faded, nothing kept.
            live = List.of();
            LAST.clear();
            if (fade <= 0f) LAYER.puffs.clear();
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        List<Source> sources = sources(level, now);
        live = sources;
        double share = share();
        RandomSource rng = level.getRandom();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Source s : sources) {
            seen.add(s.key());
            Double was = LAST.put(s.key(), s.progress());
            double reach = s.caldera() ? YELLOWSTONE_REACH : 1_500;
            if (Math.hypot(eye.x - s.x(), eye.z - s.z()) > reach) continue;
            // Heard for the first time, or the clock jumped (a command, a long pause): what fell between is not thrown.
            double from = was == null || s.progress() - was > 0.05 || s.progress() < was ? s.progress() : was;
            emit(s, from, share, rng);
        }
        LAST.keySet().retainAll(seen);
    }

    /** The places something rises over now. */
    private static List<Source> sources(ClientLevel level, long now) {
        List<Source> out = new ArrayList<>(2);
        GeyserClock.Window w = GeyserClock.window();
        if (w != null && w.end() > w.from() && Level.OVERWORLD.equals(level.dimension())) {
            double length = w.end() - w.from();
            double p = (now - w.from()) / length;
            if (p >= PrecursorSchedule.STEAM && p < PrecursorSchedule.HIDE) out.add(caldera(level, w, p, length, now));
        }
        for (ClientEruptions.Waking k : ClientEruptions.plinianWakings(now)) {
            if (k.progress() < PrecursorSchedule.STEAM) continue;
            // Out of its crater's lake or floor (round 416), and known by its summit wherever that is.
            BlockPos at = k.vent();
            long id = k.summit().asLong(), seed = id * 0x9E3779B97F4A7C15L;
            double turn = 2 * Math.PI * PrecursorSchedule.hash01(seed, 7, 0, 0xA1);
            double[][] steam = new double[PrecursorSchedule.STEAM_PLUMES][];
            for (int j = 0; j < steam.length; j++) {
                double a = turn + 2 * Math.PI * j / steam.length;
                steam[j] = new double[]{at.getX() + 0.5 + 6 * Math.cos(a), at.getY() + 1.0, at.getZ() + 0.5 + 6 * Math.sin(a)};
            }
            out.add(new Source(id, seed, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5, steam, k.windX(),
                    k.windZ(), k.progress(), plinianUnrestTicks(), false));
        }
        return out;
    }

    /**
     * Yellowstone's: from the caldera's middle, its steam from three of its basins, on the ground as the server found it
     * (the window's points; where none were told, a little over the sea, round the middle). Its drift turns gently over
     * the days, from the window's own seed.
     */
    private static Source caldera(ClientLevel level, GeyserClock.Window w, double p, double length, long now) {
        long seed = w.from() * 0x9E3779B97F4A7C15L ^ (long) w.x() * 0xC2B2AE3D27D4EB4FL ^ w.z();
        List<BlockPos> points = w.points();
        double guess = level.getSeaLevel() + 20;
        double x = w.x() + 0.5, z = w.z() + 0.5, y = points.isEmpty() ? guess : points.get(0).getY() + 1.0;
        double[][] steam = new double[PrecursorSchedule.STEAM_PLUMES][];
        for (int j = 0; j < steam.length; j++) {
            if (points.size() > j + 1) {
                BlockPos b = points.get(j + 1);
                steam[j] = new double[]{b.getX() + 0.5, b.getY() + 1.0, b.getZ() + 0.5};
            } else {
                double a = w.turn() + 2 * Math.PI * j / steam.length;
                steam[j] = new double[]{x + 400 * Math.cos(a), guess, z + 400 * Math.sin(a)};
            }
        }
        double angle = 2 * Math.PI * PrecursorSchedule.hash01(seed, 3, 0, 0xD1F7) + 0.4 * Math.sin(now / 24_000.0 * 2 * Math.PI);
        return new Source(seed, seed, x, y, z, steam, CALDERA_WIND * Math.cos(angle), CALDERA_WIND * Math.sin(angle), p,
                length, true);
    }

    /** A Plinian waking's length, ticks: the server's setting, which it sends its players; its usual ten minutes else. */
    private static double plinianUnrestTicks() {
        try {
            return com.jeladastudios.ftsgeology.config.GeyserConfig.STRATO_PLINIAN_UNREST_MINUTES.get() * 1_200;
        } catch (RuntimeException notLoaded) {
            return 12_000;
        }
    }

    /** What one source lays this tick; {@code from} its progress at the tick before. */
    private static void emit(Source s, double from, double share, RandomSource rng) {
        double p = s.progress();
        if (p >= PrecursorSchedule.END) return;
        double bursts = s.caldera() ? 1 : STRATO_BURSTS;
        // Steam, all through the last stretch.
        double steamTop = STEAM_TOP * PrecursorSchedule.steamHeight(p);
        int steamLife = (int) Math.min(1_900, 1.5 * steamTop / STEAM_RISE);
        for (int j = 0; j < PrecursorSchedule.STEAM_PLUMES; j++) {
            if (!PrecursorSchedule.steamOn(s.seed(), j, p, s.length())) continue;
            double most = STEAM_MOST * share;
            if (COUNT[STEAM + j] >= most) continue;
            double[] at = s.steam()[j];
            for (int n = lay(0.8 * most / steamLife, rng); n > 0; n--) {
                float tall = (float) steamTop;
                // White, and widening as it rises into wisps that thin away (step): drawn grey and as wide at its top
                // as a little over its foot, each plume read as a grey comma.
                PuffLayer.Puff made = puff(STEAM + j, at[0] + rng.nextGaussian() * 1.5, at[1],
                        at[2] + rng.nextGaussian() * 1.5, rng.nextGaussian() * 0.01, STEAM_RISE, rng.nextGaussian() * 0.01,
                        1.5f + 0.02f * tall, 4f + 0.14f * tall, steamLife - rng.nextInt(steamLife / 5 + 1),
                        1f, 1f, 1f, 0.5f, steamTop, s.windX(), s.windZ(), rng);
                if (made != null) made.pale = true;
                COUNT[STEAM + j]++;
            }
        }
        // The bursts and the column's pulses that fell since the tick before.
        for (int k = 0; k < PrecursorSchedule.BURSTS_COUNT; k++) {
            double at = PrecursorSchedule.burstAt(s.seed(), k);
            if (at > from && at <= p) {
                burst(s, BURST_TOP * bursts * PrecursorSchedule.burstHeight(k),
                        Math.min(BURST_MOST, BURST_FIRST + BURST_MORE * k) * share, false, rng);
            }
        }
        for (double at : PrecursorSchedule.PULSES) {
            if (at > from && at <= p) burst(s, 1.3 * columnTop(s, at), PULSE_PUFFS * share, true, rng);
        }
        // The column, as the vent clears.
        if (p >= PrecursorSchedule.CLEARING) {
            double top = columnTop(s, p);
            double foot = s.caldera() ? COLUMN_FOOT : STRATO_FOOT;
            int life = (int) Math.min(1_900, 1.4 * top / COLUMN_RISE);
            double most = COLUMN_MOST * share;
            for (int n = lay(most / life, rng); n > 0 && COUNT[COLUMN] < most; n--) {
                // A narrow grey plume rising out of the vent and widening as it climbs: its puffs under half the
                // foot's width where they set out, and two to three times that by its top. Begun nearly as wide as
                // the foot and darker, they heaped up over the vent as a dark knot under a bunch of grapes.
                double a = rng.nextDouble() * 2 * Math.PI, r = foot * 0.3 * Math.sqrt(rng.nextDouble());
                float wide = (float) (0.6 * foot + 0.12 * top);
                puff(COLUMN, s.x() + r * Math.cos(a), s.y(), s.z() + r * Math.sin(a), 0, COLUMN_RISE, 0,
                        (float) foot * 0.45f, wide, life - rng.nextInt(life / 5 + 1),
                        0.55f, 0.53f, 0.50f, 0.7f, top, s.windX(), s.windZ(), rng);
                COUNT[COLUMN]++;
            }
        }
    }

    /** The clearing column's height at a progress, blocks. */
    private static double columnTop(Source s, double p) {
        double g = PrecursorSchedule.columnGrowth(p);
        return s.caldera() ? COLUMN_LOW + (COLUMN_HIGH - COLUMN_LOW) * g
                : STRATO_COLUMN_LOW + (STRATO_COLUMN_HIGH - STRATO_COLUMN_LOW) * g;
    }

    /**
     * A burst from the vent, thrown to {@code high} blocks: puffs thrown up to between a third of it and all of it,
     * spreading a little, slowing, then drifting downwind; the higher ones the larger and the longer lived, so the head
     * is left hanging on its own as the stem thins away. A few puffs of ash then fall out of the head downwind.
     * {@code dark}: a Vulcanian pulse of the clearing column, darker.
     */
    private static void burst(Source s, double high, double puffs, boolean dark, RandomSource rng) {
        int count = (int) Math.round(puffs);
        float r = dark ? 0.40f : 0.52f, g = dark ? 0.38f : 0.50f, b = dark ? 0.36f : 0.47f;
        for (int i = 0; i < count; i++) {
            double f = 0.35 + 0.65 * rng.nextDouble();
            double top = high * f;
            double up = (1 - BURST_DRAG) * top;
            double side = (1 - BURST_DRAG) * 0.25 * top;
            int life = (int) (500 + 1_000 * f * f + 200 * rng.nextDouble());
            puff(BURST, s.x() + rng.nextGaussian() * 2, s.y(), s.z() + rng.nextGaussian() * 2,
                    rng.nextGaussian() * side, up, rng.nextGaussian() * side,
                    (float) (0.04 * high * (0.5 + f)), (float) (0.12 * high * (0.5 + 0.5 * f)), life, r, g, b, 0.9f,
                    top, s.windX(), s.windZ(), rng);
        }
        if (dark) return;
        // The first streaks of ash falling out of the head downwind, shown once the head is up.
        int falls = (int) Math.round(Math.max(1, count / 8.0));
        for (int i = 0; i < falls; i++) {
            puff(FALL, s.x() + s.windX() * 0.1 * high + rng.nextGaussian() * 0.1 * high, s.y() + 0.8 * high,
                    s.z() + s.windZ() * 0.1 * high + rng.nextGaussian() * 0.1 * high, 0, 0, 0,
                    (float) (0.05 * high), (float) (0.09 * high), 900 + rng.nextInt(300), 0.45f, 0.42f, 0.39f, 0.5f,
                    high, s.windX(), s.windZ(), rng);
        }
    }

    /** How a burst's puffs slow, of their speed a tick. */
    private static final double BURST_DRAG = 0.97;

    /** How many to lay this tick for this many a tick on the whole, by chance for the part of one. */
    private static int lay(double perTick, RandomSource rng) {
        int n = (int) perTick;
        return n + (rng.nextDouble() < perTick - n ? 1 : 0);
    }

    private static PuffLayer.Puff puff(int tag, double x, double y, double z, double vx, double vy, double vz, float from,
                                       float to, int life, float r, float g, float b, float strength, double top,
                                       double windX, double windZ, RandomSource rng) {
        PuffLayer.Puff p = LAYER.add(x, y, z, rng, from, to, Math.max(10, life), 0f, 0);
        if (p == null) return null;
        p.vx = vx;
        p.vy = vy;
        p.vz = vz;
        // A few ticks in: a puff of no heat is drawn with a glow in its very first ticks (PuffLayer, hot 0).
        p.age = 3;
        p.tintR = r;
        p.tintG = g;
        p.tintB = b;
        p.strength = strength;
        p.tag = tag;
        p.baseY = y;
        p.top = Math.max(1, top);
        p.driftX = windX;
        p.driftZ = windZ;
        p.vis = p.seen = tag == FALL ? 0f : fade;
        return p;
    }

    /**
     * A tick of every puff: older, and moved, each kind its own way, its speed easing towards where that kind goes. The
     * steam and the column's ash rise, slowing as they near their top, and lean downwind the higher they are; a burst's
     * puffs slow from their throw and then drift downwind; the falling ash sinks as it drifts, shown once its head is up.
     */
    private static void step() {
        java.util.Arrays.fill(COUNT, 0);
        List<PuffLayer.Puff> puffs = LAYER.puffs;
        for (int i = puffs.size() - 1; i >= 0; i--) {
            PuffLayer.Puff p = puffs.get(i);
            if (++p.age >= p.life || fade <= 0f) {
                puffs.set(i, puffs.get(puffs.size() - 1));
                puffs.remove(puffs.size() - 1);
                continue;
            }
            double share = Mth.clamp((p.y - p.baseY) / p.top, 0, 1);
            double keep, ty, tx, tz;
            if (p.tag == COLUMN || p.tag < BURST) {
                double rise = p.tag == COLUMN ? COLUMN_RISE : STEAM_RISE;
                keep = 0.97;
                // Still rising, slower, at the top: slowed to a twentieth there, the puffs heaped up into a round head
                // (a comma's on the steam, a bunch of grapes on the column). They thin away up there instead (below).
                ty = rise * Math.max(0.25, 1 - share);
                double lean = (p.tag == COLUMN ? 0.10 : 0.12) * (0.15 + share);
                tx = p.driftX * lean;
                tz = p.driftZ * lean;
            } else if (p.tag == BURST) {
                keep = BURST_DRAG;
                ty = 0.01;
                double carried = 0.1 * Math.min(1, p.age / 60.0);
                tx = p.driftX * carried;
                tz = p.driftZ * carried;
            } else {
                keep = 0.98;
                ty = -0.04;
                tx = p.driftX * 0.1;
                tz = p.driftZ * 0.1;
            }
            p.vx = p.vx * keep + tx * (1 - keep);
            p.vy = p.vy * keep + ty * (1 - keep);
            p.vz = p.vz * keep + tz * (1 - keep);
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            float shown = p.tag == FALL ? Mth.clamp((p.age - 60) / 60f, 0f, 1f) : 1f;
            // The steam thins into wisps over the upper half of its height, the column's ash over its top third, and the
            // column comes up a little thinner out of the vent, so its newest puffs do not heap into a dark knot there.
            if (p.tag < BURST) shown *= (float) (1 - smooth(0.45, 1.0, share));
            else if (p.tag == COLUMN) shown *= (float) ((0.55 + 0.45 * smooth(0.0, 0.15, share)) * (1 - smooth(0.65, 1.0, share)));
            p.vis = p.seen = shown * fade;
            if (p.tag >= 0 && p.tag < KINDS) COUNT[p.tag]++;
        }
    }

    /**
     * How much the clearing column's ash dims the sky at a place, 0 to 0.15: downwind of the vent, out to three
     * kilometres from Yellowstone and some eight hundred blocks from a volcano, growing with the column. Taken into the
     * ash's darkness overhead (ClientAshSky), as the eruption's own umbrella is.
     */
    static float overhead(double x, double z) {
        if (!ClientConfig.ERUPTION_PRECURSOR.get()) return 0f;
        float most = 0f;
        for (Source s : live) {
            if (s.progress() < PrecursorSchedule.CLEARING || s.progress() >= PrecursorSchedule.END) continue;
            double reach = s.caldera() ? 3_000 : 800;
            double dx = x - s.x(), dz = z - s.z();
            double wind = Math.hypot(s.windX(), s.windZ());
            double along = wind > 1e-4 ? (dx * s.windX() + dz * s.windZ()) / wind : 0;
            double across = wind > 1e-4 ? Math.abs(dx * s.windZ() - dz * s.windX()) / wind : Math.hypot(dx, dz);
            double lobe = smooth(-0.15 * reach, 0.1 * reach, along) * (1 - smooth(0.4 * reach, reach, along))
                    * (1 - smooth(0.15 * reach, 0.35 * reach, across));
            most = Math.max(most, (float) (0.15 * PrecursorSchedule.columnGrowth(s.progress()) * lobe));
        }
        return most * fade;
    }

    private static double smooth(double a, double b, double x) {
        double t = Mth.clamp((x - a) / (b - a), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /**
     * Draws the puffs in the late stage (ClientCalderaPreview.render), as the small eruptions' bombs' are drawn: past
     * the render distance too, hidden behind Distant Horizons' far terrain and under a shader pack by the depth, hazed
     * with distance.
     */
    static void render(RenderLevelStageEvent event) {
        if (LAYER.puffs.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level != shownIn) return;
        float partial = event.getPartialTick();
        LAYER.render(event.getCamera(), event.getProjectionMatrix(), partial, ClientCalderaPreview::sceneDepthNow);
    }
}
