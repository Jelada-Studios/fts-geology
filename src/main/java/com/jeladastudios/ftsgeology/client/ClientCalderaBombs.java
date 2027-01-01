// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.PuffLayer.Puff;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaSight;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/**
 * The caldera preview's volcanic bombs and the dust its pressure wave raises, a game tick at a time.
 *
 * <p>Each bomb is a glowing lump on its arc, and behind it hangs its trail, from the crater to where it is now: hot and
 * orange at the bomb's end, then grey-brown smoke that swells and thins, a ragged smoky streak ({@link BombTrails}, laid
 * anew each tick from the bomb's arc). Where it strikes the ground it throws up a last burst. The puffs are the same size in the world
 * however far off they are seen, so a trail kilometres away is as thin as it would be: one grown with its distance to
 * keep its share of the view read as if it were near, and stood out over the ridges in front of it. A puff smaller
 * than a couple of pixels is drawn that big and as much fainter.</p>
 *
 * <p>Besides the real bombs (CalderaScene.bombs, each a crater on the server), a shower of some three and a half times
 * as many for the look only (CalderaScene.shower): sparks and lumps with a short glowing streak, the largest fifth with
 * a smoke trail as the real ones have. They come down in a little dust, with no sound and no crater.</p>
 *
 * <p>What stands between the viewer and a puff hides it ({@link ClientCalderaGround}): the line from the eye is tested
 * against the blocks round the viewer and the ground beyond, the coarse ground the server sent where no chunk is
 * loaded, so smoke behind a hill is hidden whatever draws the hill (Distant Horizons' far terrain is in no depth the
 * puffs are tested against, so its own depth is read by the puffs' shader where it draws). Where all of the land that is
 * drawn can be read there, it alone hides them, pixel by pixel, and no line is tested ({@link ClientCalderaGround
 * #drawnLandHides}). Each bomb is tested every other tick (every fourth past {@link #NEAR_BOMB}), each puff of dust now
 * and again ({@link #SIGHT_TESTS} a tick), each trail at some places along its arc, and all fade in and out over a few
 * ticks as their lines clear or close. The eruption's own cloud and the ground current's dark billows hide what lies
 * behind them or in them by as much as they are drawn there (CalderaSight.behindCloud, and the ash's picture read by the
 * puffs' shader); and the game's fog, where it closes in well short of the render distance, lies over them as over the
 * terrain.</p>
 *
 * <p>The puffs are this class's own list (a {@link PuffLayer}, which the small eruptions' bombs draw theirs with too),
 * drawn after the level with the camera's own view, not handed to the particle engine: renderers that cull particles
 * by the chunks in sight (Embeddium) dropped trails hanging over chunks not in view, so a trail broke off as the head
 * turned; and a shader pack's view of the late pass put them in the wrong place. The mist's sprites give them their
 * shape. They are drawn farthest first, so the see-through ones do not flicker as the order they were made in
 * changes.</p>
 */
final class ClientCalderaBombs {

    /** At most this many puffs at once in the list: heads, streaks and the strikes' dust. */
    private static final int MOST = 4_000;
    /** How many puffs all the smoke trails are laid with at the most, shared out among them. */
    private static final int TRAILS_MOST = 7_500;
    /** The shower's streaks: at most this many puffs at once, and this many new ones a tick. */
    private static final int STREAKS_MOST = 2_000, STREAKS_PER_TICK = 220;
    /**
     * The share of the puffs above the cloud's quality allows (ClientConfig.ERUPTION_CLOUD_QUALITY), less under a shader
     * pack: every puff is a see-through sprite drawn over the others, and in the main blast, the sky full of trails, they
     * cost a pack a third of its frame rate.
     */
    static float share() {
        float q = switch (com.jeladastudios.ftsgeology.config.ClientConfig.ERUPTION_CLOUD_QUALITY.get()) {
            case LOW -> 0.35f;
            case MEDIUM -> 0.6f;
            case HIGH -> 0.85f;
            case ULTRA -> 1f;
        };
        return ShaderWater.packInUse() ? q * 0.7f : q;
    }

    /** Bombs farther off than this leave no trail, blocks. */
    private static final double SIGHT = 9_000;
    /** Puffs whose line of sight is tested again in a tick, at most. */
    private static final int SIGHT_TESTS = 480;
    /** Bombs nearer than this are tested every other tick, the farther ones every fourth, blocks. */
    private static final double NEAR_BOMB = 1_000;
    /**
     * How far a puff's sight moves to what was last found in a tick: coming into sight over some five ticks, going out
     * of it over half a second, so a line that grazes a hill does not blink. (Out over a second and a half, a trail
     * that had gone behind the ash stayed drawn on it for as long.)
     */
    private static final float FADE = 0.3f, FADE_OUT = 0.2f;

    /** The most a bomb's own sight falls in one test (its puffs fade as above). */
    static final float SIGHT_DROP = 0.5f;

    /** A sight moved a tick towards what was found: quicker into sight than out of it. */
    static float fade(float was, float now) {
        return was + (now - was) * (now > was ? FADE : FADE_OUT);
    }

    /**
     * How much room the list has left for dust, 0 to 1: whole until two thirds are taken, none with it full. The strikes and
     * the wave's front make fewer puffs by it, so a sky full of trails thins their dust rather than cutting it off.
     */
    static double room() {
        return Mth.clamp(3.0 * (MOST - PUFFS.size()) / MOST, 0, 1);
    }

    /** How much of a puff {@code size} blocks round is in sight past the ground and the eruption's own cloud, 0 to 1. */
    static float inSight(ClientLevel level, Vec3 eye, double x, double y, double z, double size) {
        return ClientCalderaGround.sight(level, eye, x, y, z, size) * cloud(eye, x, y, z);
    }

    /** This tick's sight eye, for the wave's dust drawn after the bombs. */
    private static Vec3 lastSightEye;
    /** A puff grows to at most this many blocks each way from its middle. */
    private static final float NEAR_GROWN = 40f;
    /** The puffs, drawn by the one way all bombs' puffs are (PuffLayer). */
    private static final PuffLayer LAYER = new PuffLayer(MOST);
    private static final List<Puff> PUFFS = LAYER.puffs;
    /** The smoke trails, the real bombs' and the shower's smoky ones'. */
    private static final BombTrails TRAILS = new BombTrails();
    private static int streaks;
    /** Where the sight tests go on from next tick. */
    private static int sightCursor;
    /** The scene the bomb lists are for: a scene played again at the same place (the same seed) is still another. */
    private static CalderaPreviewPacket listScene;
    private static List<CalderaScene.Bomb> list = List.of(), shower = List.of();
    /** Bombs that have struck, and bombs whose whistle has been heard, this scene; shower bombs that are down. */
    private static final BitSet LANDED = new BitSet(), WHISTLED = new BitSet(), SHOWER_LANDED = new BitSet();
    /** How much of each bomb is in sight, faded over ticks; NaN before it is first tested. */
    private static float[] listSight = new float[0], showerSight = new float[0];
    /** Each bomb's best sight so far, and the game tick it was last well in sight (Long.MIN_VALUE never). */
    private static float[] listBest = new float[0], showerBest = new float[0];
    private static long[] listSeenAt = new long[0], showerSeenAt = new long[0];
    /** How long after a bomb was last seen its landing still throws up the dust that is seen, ticks. */
    private static final int RECENT = 40;

    private ClientCalderaBombs() {}

    /** Forgets every puff: the scene ended or the player left. */
    static void clear() {
        PUFFS.clear();
        TRAILS.clear();
        LAYER.laid = List.of();
        LAYER.forgetOrder();
        streaks = 0;
        lastSightEye = null;
        PuffLayer.forgetEye();
        LANDED.clear();
        WHISTLED.clear();
        SHOWER_LANDED.clear();
        listScene = null;
        ClientCalderaGround.clear();
        // No cloud until the next scene's first tick: the eye read in its ash (eyeInAsh) as it stood in the last one's.
        cloudTop = 0;
        cloudLinger = 0;
        cloudUmbrella = 0;
        cloudOpacity = 0;
        cloudCurrent = null;
    }

    static void tick(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 camera) {
        Vec3 eye = PuffLayer.sightEye(camera, level.getGameTime());
        lastSightEye = eye;
        ClientCalderaGround.tick(level, eye, level.getGameTime());
        cloudAt(level, scene, seconds);
        for (int i = PUFFS.size() - 1; i >= 0; i--) {
            Puff p = PUFFS.get(i);
            if (++p.age >= p.life) {
                if (p.streak) streaks--;
                PUFFS.set(i, PUFFS.get(PUFFS.size() - 1));
                PUFFS.remove(PUFFS.size() - 1);
                continue;
            }
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            p.vx *= 0.92;
            p.vy *= 0.92;
            p.vz *= 0.92;
            p.vis = fade(p.vis, p.seen);
        }
        // Some of the puffs' lines tested again, in turn round the list; those not worth a test do not count.
        boolean drawn = ClientCalderaGround.drawnLandHides();
        int tests = Math.min(SIGHT_TESTS, PUFFS.size());
        for (int k = 0, looked = 0; k < tests && looked < PUFFS.size(); looked++) {
            if (sightCursor >= PUFFS.size()) sightCursor = 0;
            Puff p = PUFFS.get(sightCursor++);
            // The heads are tested with their bombs; a streak's puff lives too short to be worth it.
            if (p.life <= 2 || p.streak) continue;
            k++;
            float size = Mth.lerp((float) Math.sqrt(Math.min(1f, (float) p.age / p.life)), p.from, p.to);
            float test = drawn ? 1 : ClientCalderaGround.sight(level, eye, p.x, p.y + size * 0.35, p.z, size * 0.5);
            p.seen = p.capOf == null ? test : Math.min(test, p.capOf[p.capAt]);
            p.behind = Mth.lerp(0.6f, p.behind, behind(eye, p.x, p.y + size * 0.35, p.z));
        }
        if (!scene.equals(listScene)) {
            list = CalderaScene.bombs(scene);
            shower = CalderaScene.shower(scene);
            listScene = scene;
            LANDED.clear();
            WHISTLED.clear();
            SHOWER_LANDED.clear();
            listSight = new float[list.size()];
            showerSight = new float[shower.size()];
            Arrays.fill(listSight, Float.NaN);
            Arrays.fill(showerSight, Float.NaN);
            listBest = new float[list.size()];
            showerBest = new float[shower.size()];
            listSeenAt = new long[list.size()];
            showerSeenAt = new long[shower.size()];
            // Never seen: far enough back that no subtraction from it overflows.
            Arrays.fill(listSeenAt, Long.MIN_VALUE / 2);
            Arrays.fill(showerSeenAt, Long.MIN_VALUE / 2);
            TRAILS.clear();
            listTrailed.clear();
            showerTrailed.clear();
        }
        RandomSource rng = level.getRandom();
        real(level, scene, seconds, eye, rng);
        shower(level, scene, seconds, eye, rng);
        TRAILS.lay(seconds, eye.x, eye.y, eye.z, pixelsPerRadian(), (int) (TRAILS_MOST * share()), SIGHT, level.getGameTime(),
                new BombTrails.Sight() {
                    @Override
                    public float land(double x, double y, double z, double radius) {
                        return drawn ? 1 : ClientCalderaGround.sight(level, eye, x, y, z, radius);
                    }

                    @Override
                    public float ash(double x, double y, double z) {
                        return behind(eye, x, y, z);
                    }
                });
        LAYER.laid = TRAILS.puffs();
    }

    /** From this size on a bomb of the shower has a smoke trail: with all the smoky ones' the sky was one web of them. */
    private static final double TRAILING = 0.8;

    /** The bombs that have been given their trails, the real ones and the shower's. */
    private static final BitSet listTrailed = new BitSet(), showerTrailed = new BitSet();

    /** Pixels on the screen to a radian in the middle of the view, by the game's field of view setting. */
    private static double pixelsPerRadian() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc.getWindow().getHeight() / (2 * Math.tan(Math.toRadians(mc.options.fov().get()) / 2));
    }

    /**
     * Gives a bomb its trail as it is first seen in the air: its arc from its vent to where it will come down, found now
     * by the ground under its way, since a trail is laid with its whole flight in view (BombTrail) and must not learn
     * of a nearer end half way. {@code size} the puffs' size at the bomb, blocks; {@code id} tells the trails apart.
     */
    private static void trail(ClientLevel level, CalderaPreviewPacket scene, CalderaScene.Bomb bomb, double ox, double oy,
                              double oz, double more, float size, int id) {
        double end = bomb.flight() + more;
        for (double t = bomb.flight() * 0.5; t < end; t += 0.05) {
            double[] at = bomb.at(t);
            if (oy + at[1] > groundAt(level, scene, ox + at[0], oz + at[2], oy)) continue;
            end = t;
            break;
        }
        TRAILS.add(new BombTrails.Trail(new BombTrail.Arc(bomb.start(), ox + bomb.x(), oy, oz + bomb.z(), bomb.vx(), bomb.vy(),
                bomb.vz(), CalderaScene.GRAVITY, bomb.start() + end, size, id)));
    }

    /** The real bombs: the ones the server has strike the ground, each with its trail, its whistle and its bang. */
    private static void real(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye, RandomSource rng) {
        double ox = scene.origin().getX() + 0.5, oy0 = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        // A summit's bombs fall on past their vent's height to the land below.
        double more = scene.profile().fallMore();
        for (int n = 0; n < list.size(); n++) {
            CalderaScene.Bomb bomb = list.get(n);
            double t = seconds - bomb.start();
            // Thrown from where its vent stands then: down in a blown summit's bowl after the main blast.
            double oy = oy0 - scene.ventDropAt(bomb.start() - scene.profile().ignitionSeconds());
            // A bomb is watched until it is down, a little past its flight so a skipped tick does not lose its strike.
            if (t <= 0 || t > bomb.flight() + more + 1.0 || LANDED.get(n)) continue;
            double[] now = bomb.at(Math.min(t, bomb.flight() + more));
            double x = ox + now[0], y = oy + now[1], z = oz + now[2];
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            if (distance > SIGHT) continue;
            float size = (float) (4 * (0.6 + 0.8 * bomb.size()));
            if (!listTrailed.get(n)) {
                listTrailed.set(n);
                trail(level, scene, bomb, ox, oy, oz, more, size, 2 * n);
            }
            // Down on the ground: where the terrain is loaded, its top; elsewhere the coarse ground's, or the vent's.
            double ground = groundAt(level, scene, x, z, oy);
            if (t > bomb.flight() + more || t > bomb.flight() * 0.5 && y <= ground) {
                LANDED.set(n);
                double floor = landing(level, x, ground, z);
                double far = Math.sqrt(eye.distanceToSqr(x, floor, z));
                // Its dust and ring only for a bomb seen coming down, on ground that is known: a bomb hidden in the
                // cloud or behind a ridge to the end threw up dust out of nowhere. Heard and felt all the same.
                boolean shown = level.getGameTime() - listSeenAt[n] <= RECENT && knownGround(level, scene, x, z);
                float seen = !shown ? 0 : Math.min(listBest[n], ClientCalderaGround.sight(level, eye, x,
                        floor + size, z, size) * cloud(eye, x, floor + size, z));
                for (int k = 0; seen > 0.02f && k < 6; k++) {
                    Puff p = seen(add(x, floor + size * 0.4, z, rng, size * 1.4f, grown(size * 1.4f, size * 5f, far),
                            120 + rng.nextInt(60), 0.12f, 0.15), seen);
                    capped(p, listBest, n);
                }
                StrikeDust.strike(level, x, floor, z, bomb.size(), far, eye, rng, seen, true);
                continue;
            }
            float seen = sightOf(listSight, listBest, listSeenAt, n, level, scene, eye, x, y, z, size, distance);
            // Coming down near the viewer: its whistle, a couple of seconds before it strikes.
            if (!WHISTLED.get(n) && t > bomb.flight() - 2.5 && t > bomb.flight() * 0.5) {
                double[] end = bomb.at(bomb.flight() + more);
                double landing = Math.sqrt(eye.distanceToSqr(ox + end[0], oy, oz + end[2]));
                if (landing < 350) {
                    WHISTLED.set(n);
                    // To its landing, or as long as it may still fall: lower the bigger the bomb, and sinking.
                    BlastVoice.whistle(ox + end[0], ground, oz + end[2], bomb.size(), landing,
                            (int) Math.max(12, (bomb.flight() - t) * 20));
                }
            }
            // The bomb itself: a bright puff where it is, gone the next tick.
            head(add(x, y, z, rng, size * 1.6f, size * 1.2f, 2, 1f, 0), seen, eye);
        }
    }

    /** A bomb's own glow: shown by the land drawn before it where that hides it, else by its bomb's {@code seen}. */
    private static void head(Puff p, float seen, Vec3 eye) {
        if (p == null) return;
        seen(p, ClientCalderaGround.drawnLandHides() ? 1 : seen);
        p.behind = behind(eye, p.x, p.y, p.z);
        p.vy = 0;
    }

    /**
     * The shower: for the look only. Sparks and small lumps with a short glowing streak, the bigger ones (CalderaScene
     * .smoky) with a longer dust where it falls, the largest with a smoke trail as a real bomb's; where one comes down,
     * a little dust and no more.
     */
    private static void shower(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye, RandomSource rng) {
        double ox = scene.origin().getX() + 0.5, oy0 = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        float share = share();
        int streakBudget = (int) (STREAKS_PER_TICK * share), streaksMost = (int) (STREAKS_MOST * share);
        double step = 0.05;
        // The streaks round the list from another bomb each tick, so that their share of puffs goes to all in turn.
        int first = shower.isEmpty() ? 0 : (int) Math.floorMod(level.getGameTime() * 37, (long) shower.size());
        double more = scene.profile().fallMore();
        for (int i = 0; i < shower.size(); i++) {
            int n = (first + i) % shower.size();
            CalderaScene.Bomb bomb = shower.get(n);
            double t = seconds - bomb.start();
            // Thrown from where its vent stands then: down in a blown summit's bowl after the main blast.
            double oy = oy0 - scene.ventDropAt(bomb.start() - scene.profile().ignitionSeconds());
            if (t <= 0 || t > bomb.flight() + more + 1.0 || SHOWER_LANDED.get(n)) continue;
            double[] now = bomb.at(Math.min(t, bomb.flight() + more));
            double x = ox + now[0], y = oy + now[1], z = oz + now[2];
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            if (distance > SIGHT) continue;
            boolean smoky = CalderaScene.smoky(bomb);
            // The largest of them smoke all the way as the real ones do; the rest have the short streak.
            boolean trailing = bomb.size() >= TRAILING;
            // Smaller for its size than a real bomb, the sparks least of all.
            float size = (float) (3 * (0.35 + 1.0 * bomb.size()));
            if (trailing && !showerTrailed.get(n)) {
                showerTrailed.set(n);
                trail(level, scene, bomb, ox, oy, oz, more, size, 2 * n + 1);
            }
            double ground = groundAt(level, scene, x, z, oy);
            if (t > bomb.flight() + more || t > bomb.flight() * 0.5 && y <= ground) {
                SHOWER_LANDED.set(n);
                if (distance > 5_000) continue;
                // Only for one seen coming down, on ground that is known (not the vent's height, where none is).
                if (level.getGameTime() - showerSeenAt[n] > RECENT || !knownGround(level, scene, x, z)) continue;
                double floor = landing(level, x, ground, z);
                float seen = Math.min(showerBest[n], ClientCalderaGround.sight(level, eye, x, floor + size, z,
                        size) * cloud(eye, x, floor + size, z));
                if (seen <= 0.02f) continue;
                if (smoky) {
                    double far = Math.sqrt(eye.distanceToSqr(x, floor, z));
                    // Pale ground dust that settles soon: dark and long-lived, the shower's strikes left the ground
                    // spotted with lingering blots.
                    for (int k = 0; k < 2; k++) {
                        Puff p = seen(add(x, floor + size * 0.4, z, rng, size * 1.2f, grown(size * 1.2f, size * 3f, far),
                                40 + rng.nextInt(30), 0.05f, 0.15), seen);
                        capped(p, showerBest, n);
                        if (p != null) p.pale = true;
                    }
                    StrikeDust.strike(level, x, floor, z, bomb.size() * 0.6, far, eye, rng, seen, false);
                } else {
                    // A spark or a small lump: a little dust where it falls.
                    int puffs = bomb.size() > 0.2 ? 2 : 1;
                    for (int k = 0; k < puffs; k++) {
                        Puff p = seen(add(x, floor + size * 0.3, z, rng, size * 0.9f, grown(size * 0.9f, size * 2.6f, distance),
                                30 + rng.nextInt(25), 0.05f, 0.1), seen);
                        capped(p, showerBest, n);
                        if (p != null) p.pale = true;
                    }
                }
                continue;
            }
            float seen = sightOf(showerSight, showerBest, showerSeenAt, n, level, scene, eye, x, y, z, size, distance);
            // The lump itself, glowing.
            head(add(x, y, z, rng, size * 1.4f, size * 1.0f, 2, 1f, 0), seen, eye);
            if (trailing || seen <= 0.02f && !ClientCalderaGround.drawnLandHides()) continue;
            // A short streak: a puff or a few along the tick's way, still glowing, gone within a second.
            if (streakBudget <= 0 || streaks >= streaksMost) continue;
            double[] before = bomb.at(Math.max(0, t - step));
            double bx0 = ox + before[0], by0 = oy + before[1], bz0 = oz + before[2];
            double run = Math.sqrt((x - bx0) * (x - bx0) + (y - by0) * (y - by0) + (z - bz0) * (z - bz0));
            int puffs = Math.min(streakBudget, Math.min(3, 1 + (int) (run / (size * 1.5))));
            for (int k = 0; k < puffs; k++) {
                double f = (k + rng.nextDouble()) / puffs;
                Puff p = seen(add(bx0 + (x - bx0) * f, by0 + (y - by0) * f, bz0 + (z - bz0) * f, rng, size * 0.9f,
                        grown(size * 0.9f, size * 1.8f, distance), 8 + rng.nextInt(9), 0.7f, 0.02), 1);
                if (p == null) break;
                if (!ClientCalderaGround.drawnLandHides()) seen(p, seen);
                p.behind = behind(eye, p.x, p.y, p.z);
                p.streak = true;
                p.strength = 0.75f;
                streaks++;
                streakBudget--;
            }
        }
    }

    /**
     * How big a puff grows to, from {@code from}: {@code to}, but no bigger than {@link #NEAR_GROWN} blocks, however
     * far off it is seen ({@code distance} is no longer read: the puffs keep their size in the world).
     */
    static float grown(float from, float to, double distance) {
        return Math.min(to, Math.max(from * 1.2f, NEAR_GROWN));
    }

    /**
     * A bomb's sight this tick: tested anew every other tick (every fourth past {@link #NEAR_BOMB}, where it crosses
     * the view slowly), and faded towards from what it was.
     */
    private static float sightOf(float[] sights, float[] best, long[] seenAt, int n, ClientLevel level,
                                 CalderaPreviewPacket scene, Vec3 eye, double x, double y, double z, float size,
                                 double distance) {
        float was = sights[n];
        int every = distance < NEAR_BOMB ? 1 : 3;
        if (!Float.isNaN(was) && ((n + level.getGameTime()) & every) != 0) return was;
        float now = ClientCalderaGround.sight(level, eye, x, y, z, size * 0.6) * cloud(eye, x, y, z);
        // Into sight by degrees, out of it by a half a test at most: a bomb gone behind a ridge laid its trail and
        // showed its glowing head there for a second or two more while its sight faded a fifth at a time; but one
        // blocked reading close to the eye (a leaf on the line) must not put the head out.
        float seen = Float.isNaN(was) ? now : now < was ? Math.max(now, was - SIGHT_DROP) : fade(was, now);
        sights[n] = seen;
        // Its best sight so far, which its puffs are capped at, and when it was last well in sight.
        best[n] = Math.max(best[n], now);
        if (now > 0.3f) seenAt[n] = level.getGameTime();
        return seen;
    }

    /** A puff of a bomb's capped at that bomb's best sight so far. */
    private static void capped(Puff p, float[] best, int n) {
        if (p == null) return;
        p.capOf = best;
        p.capAt = n;
        p.seen = Math.min(p.seen, best[n]);
        p.vis = Math.min(p.vis, best[n]);
    }

    /** Whether the ground under a point is known: a loaded chunk, or a coarse height the server sent. */
    private static boolean knownGround(ClientLevel level, CalderaPreviewPacket scene, double x, double z) {
        return !Double.isNaN(ClientCalderaGround.ground(level, x, z));
    }

    /** The cloud's shapes this tick, blocks from the main vent: its column's top, how much of it is left, the
     * umbrella's radius, the wind's carry of the high cloud, the whole's opacity; and the vent. */
    private static double cloudTop, cloudLinger, cloudUmbrella, cloudDriftX, cloudDriftZ, cloudOpacity;
    private static double ventX, ventY, ventZ;
    /** The ground current's cloud this tick, its ground read about the vent; null before it runs out. */
    private static CalderaSight.Current cloudCurrent;
    /** Blocks to the cloud shader's unit for this scene (EruptionProfile.unitBlocks). */
    private static double cloudUnit = 1_000;
    /** The main column's look this tick, units. */
    private static CalderaSight.Column cloudColumn = CalderaSight.Column.CALDERA;

    private static void cloudAt(ClientLevel level, CalderaPreviewPacket scene, double seconds) {
        double ticks = seconds * 20;
        CalderaTimeline.Frame frame = scene.profile().frame(ticks);
        cloudUnit = scene.profile().unitBlocks();
        // The column as the cloud draws it: narrow as the scene starts, no head before its blast, and come in over the
        // same time (ClientCalderaPreview, ColumnGrow; the old start with AshDebug 524288).
        boolean oldStart = AshDebug.off(524288);
        cloudColumn = new CalderaSight.Column(scene.profile().columnBase(), scene.profile().jetTop(),
                scene.ventDropAt(frame.blastSeconds()) / cloudUnit, oldStart ? 1 : scene.profile().columnGrow(ticks),
                oldStart || frame.blastSeconds() >= 0 ? 1 : 0);
        cloudTop = CalderaTimeline.COLUMN_HEIGHT * frame.rise();
        cloudLinger = frame.columnLeft();
        cloudUmbrella = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        double drift = Math.max(0, Math.min(ticks, 4_000));
        cloudDriftX = scene.windX() * drift;
        cloudDriftZ = scene.windZ() * drift;
        cloudOpacity = frame.opacity() * (oldStart ? 1 : scene.profile().startFade(ticks));
        ventX = scene.origin().getX() + 0.5;
        LAYER.pivotX = ventX;
        LAYER.pivotY = scene.origin().getY();
        LAYER.pivotZ = scene.origin().getZ() + 0.5;
        ventY = scene.origin().getY();
        ventZ = scene.origin().getZ() + 0.5;
        double vx = ventX, vy = ventY, vz = ventZ;
        cloudCurrent = frame.front() <= 0 || frame.currentLeft() <= 0 ? null : new CalderaSight.Current(
                CalderaTimeline.FRONT_X * frame.front(), CalderaTimeline.FRONT_Z * frame.front(), frame.currentLeft(),
                Math.cos(scene.turn()), Math.sin(scene.turn()),
                (x, z) -> ClientCalderaGround.ground(level, vx + x, vz + z) - vy,
                scene.profile().ringVents() ? -200 : ClientCalderaPreview.groundLowBlocks(), scene.profile().ringVents(),
                ClientCurrentField.place(scene, frame.front()));
    }

    /** The ground current's cloud this tick as the bombs' sight reads it, blocks from the vent; null when there is none. */
    static CalderaSight.Current current() {
        return cloudCurrent;
    }

    /** How much of a point the eruption's own cloud leaves in sight: a bomb behind the column or over the umbrella is
     * hidden in the ash, as the cloud is drawn opaque over it. */
    private static float cloud(Vec3 eye, double x, double y, double z) {
        return CalderaSight.throughCloud(eye.x - ventX, eye.y - ventY, eye.z - ventZ, x - ventX, y - ventY, z - ventZ,
                cloudTop, cloudLinger, cloudUmbrella, cloudDriftX, cloudDriftZ, cloudOpacity, cloudCurrent, cloudUnit,
                cloudColumn);
    }

    /**
     * How far a point lies behind the eruption's cloud or in it, 0 to 1 (CalderaSight.behindCloud): the puffs' shader
     * hides it by the ash that is drawn there. Without that shader nothing reads it, and the puffs are drawn over the ash.
     */
    static float behind(Vec3 eye, double x, double y, double z) {
        return CalderaSight.behindCloud(eye.x - ventX, eye.y - ventY, eye.z - ventZ, x - ventX, y - ventY, z - ventZ,
                cloudTop, cloudLinger, cloudUmbrella, cloudDriftX, cloudDriftZ, cloudOpacity, cloudCurrent, cloudUnit,
                cloudColumn);
    }

    /**
     * How deep in the eruption's own cloud the eye stands, 0 to 1, from the bombs' copy of its shapes as the shader read
     * them at the eye (CalderaSight.inCloud: full from five blocks outside the smooth shape): for the cloud's shader,
     * its view from inside, worked out here once a frame rather than by every pixel of its march. The ring's vents'
     * columns the shader adds itself.
     */
    static float eyeInAsh(Vec3 eye) {
        return CalderaSight.inCloud(eye.x - ventX, eye.y - ventY, eye.z - ventZ, cloudTop, cloudLinger, cloudUmbrella,
                cloudDriftX, cloudDriftZ, cloudOpacity, cloudCurrent, cloudUnit, cloudColumn);
    }

    /** A puff given what is in sight of it, and drawn so from its first frame; null is let by. */
    static Puff seen(Puff p, float seen) {
        if (p != null) {
            p.vis = seen;
            p.seen = seen;
        }
        return p;
    }

    /** The ground's top under a point: the loaded chunk's, else the coarse ground's the server sent, else the vent's. */
    private static double groundAt(ClientLevel level, CalderaPreviewPacket scene, double x, double z, double fallback) {
        double g = ClientCalderaGround.ground(level, x, z);
        return Double.isNaN(g) ? fallback : g;
    }

    /**
     * Where a bomb comes down in a loaded chunk, under the trees: the client is sent no heightmap without leaves (its
     * chunks have one, never filled in, so it reads the bottom of the world), so the
     * leaves over the ground are stepped through.
     */
    static double landing(ClientLevel level, double x, double ground, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        if (!ClientCalderaGround.loaded(level, bx >> 4, bz >> 4)) return ground;
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos(bx, (int) ground - 1, bz);
        for (int k = 0; k < 24 && at.getY() > level.getMinBuildHeight(); k++) {
            net.minecraft.world.level.block.state.BlockState s = level.getBlockState(at);
            if (!s.is(net.minecraft.tags.BlockTags.LEAVES) && !s.isAir()) break;
            at.move(0, -1, 0);
        }
        return at.getY() + 1;
    }

    /** A new puff, or null with the list full. */
    static Puff add(double x, double y, double z, RandomSource rng, float from, float to, int life, float hot,
                            double spread) {
        return LAYER.add(x, y, z, rng, from, to, life, hot, spread);
    }

    /**
     * Draws the puffs, after the level (PuffLayer.render).
     *
     * @param sceneDepth the level's depth as drawn (ClientCalderaPreview's snapshot of it): Distant Horizons' far
     *                   terrain hides a puff only where the game itself drew no terrain
     */
    static void render(Camera camera, Matrix4f projection, float partial, int sceneDepth) {
        LAYER.ash = ClientCalderaPreview.ashPictures();
        LAYER.render(camera, projection, partial, sceneDepth);
    }

    /**
     * The dust the pressure wave raises round the viewer as its front goes by: for some seconds after it passes, the
     * ground just behind the front smokes up and the dust is carried on outwards.
     */
    static void dust(ClientLevel level, CalderaPreviewPacket scene, double blastSeconds, Vec3 eye) {
        if (lastSightEye != null) eye = lastSightEye;
        if (blastSeconds <= 0) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double front = CalderaTimeline.waveFront(blastSeconds);
        WaveFrontDust.band(level, scene, front, eye);
        double here = Math.hypot(eye.x - ox, eye.z - oz);
        // From when the front is just short of the viewer till it is some way past.
        if (front < here - 60 || front > here + 260) return;
        RandomSource rng = level.getRandom();
        for (int k = 0; k < 12; k++) {
            double a = rng.nextDouble() * Math.PI * 2, r = 4 + rng.nextDouble() * 70;
            double x = eye.x + Math.cos(a) * r, z = eye.z + Math.sin(a) * r;
            double from = Math.hypot(x - ox, z - oz);
            if (from > front || from < front - 140) continue;      // just behind the front, where it has passed
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (!ClientCalderaGround.loaded(level, bx >> 4, bz >> 4)) continue;
            // The ground's top, under any trees (the client has no heightmap without leaves).
            double y = landing(level, x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz), z) + 0.3;
            double ux = (x - ox) / Math.max(1, from), uz = (z - oz) / Math.max(1, from);
            double push = 0.25 + rng.nextDouble() * 0.25;
            net.minecraft.world.level.block.state.BlockState top = level.getBlockState(
                    new net.minecraft.core.BlockPos(bx, (int) Math.floor(y) - 1, bz));
            if (!top.isAir()) {
                net.minecraft.core.particles.BlockParticleOption dirt =
                        new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, top);
                for (int d = 0; d < 6; d++) {
                    level.addAlwaysVisibleParticle(dirt, true, x + rng.nextDouble() - 0.5, y, z + rng.nextDouble() - 0.5,
                            ux * push * 3, 0.2 + rng.nextDouble() * 0.3, uz * push * 3);
                }
            }
            if (rng.nextInt(3) == 0) {
                level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z,
                        ux * push * 0.5, 0.02, uz * push * 0.5);
            }
        }
    }
}
