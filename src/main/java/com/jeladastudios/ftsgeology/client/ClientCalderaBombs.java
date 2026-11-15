package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaSight;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/**
 * The caldera preview's volcanic bombs and the dust its pressure wave raises, a game tick at a time.
 *
 * <p>Each bomb is a glowing lump on its arc, and every tick it leaves puffs along the way it flew that tick: hot and
 * orange for a moment, then grey-brown smoke that swells and thins, so the trail is a ragged smoky streak, fire-tinged
 * at the bomb's end. Where it strikes the ground it throws up a last burst. The puffs are the same size in the world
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
 * puffs are tested against, so its own depth is read by the puffs' shader where it draws). Each bomb is tested every
 * other tick (every fourth past {@link #NEAR_BOMB}), each puff now and again ({@link #SIGHT_TESTS} a tick), and a puff
 * fades in and out over a few ticks as its line clears or closes. Every bomb lays its whole trail, in sight or not, and
 * each puff of it, the bomb's own glow and the dust where it strikes come and go by their own lines: what is in sight is
 * drawn whole, what is not is not drawn. The eruption's own cloud hides them as the ground does (CalderaSight
 * .throughCloud), the ground current's dark billows too; and the game's fog, where it closes in well short of the render
 * distance, lies over them as over the terrain.</p>
 *
 * <p>The puffs are this class's own, drawn after the level with the camera's own view, not handed to the particle
 * engine: renderers that cull particles by the chunks in sight (Embeddium) dropped trails hanging over chunks not in
 * view, so a trail broke off as the head turned; and a shader pack's view of the late pass put them in the wrong place.
 * The mist's sprites give them their shape. They are drawn farthest first, so the see-through ones do not flicker as
 * the order they were made in changes.</p>
 */
final class ClientCalderaBombs {

    /** At most this many puffs at once, and this many new ones a tick for the smoke trails. */
    private static final int MOST = 8_800, PER_TICK = 160;
    /** The shower's smoky bombs' own share of new trail puffs a tick. */
    private static final int SMOKY_PER_TICK = 60;
    /** How many puffs the trails may fill the list with (streaks apart), leaving the rest for the strikes. */
    private static final int TRAILS_MOST = 4_800;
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

    /** A sight moved a tick towards what was found: quicker into sight than out of it. */
    static float fade(float was, float now) {
        return was + (now - was) * (now > was ? FADE : FADE_OUT);
    }

    /**
     * The eye the bombs' sight lines are drawn from: on the ground, the camera's; in a jump (a short time in the air,
     * not far over where the player last stood), the last eye on the ground at the camera's x and z, so a jump does not
     * lift the lines over a hill and back; in a long fall or flight, the camera's.
     */
    private static Vec3 sightEye(Vec3 eye) {
        net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        boolean steady = player == null || player.onGround() || player.isInWater() || player.getAbilities().flying
                || player.isPassenger();
        if (steady) {
            groundEye = eye.y;
            airTicks = 0;
            return eye;
        }
        airTicks++;
        if (!Double.isNaN(groundEye) && airTicks <= 30 && Math.abs(eye.y - groundEye) <= 2) {
            return new Vec3(eye.x, groundEye, eye.z);
        }
        return eye;
    }

    private static double groundEye = Double.NaN;
    /** This tick's sight eye, for the wave's dust drawn after the bombs. */
    private static Vec3 lastSightEye;
    private static int airTicks;
    /** A puff grows to at most this many blocks each way from its middle. */
    private static final float NEAR_GROWN = 40f;
    /** A puff drawn smaller than this many pixels across is drawn this big, and as much fainter as it was smaller. */
    private static final float LEAST_PIXELS = 2f;

    private static final class Puff {
        double x, y, z, vx, vy, vz;
        float from, to, hot;
        int age, life, variant;
        /** The wave's darker smoke. */
        boolean dark;
        /** A strike's ring of pale dust, its little shock wave, seen from afar. */
        boolean pale;
        /** One of the shower's short streaks, counted apart from the trails. */
        boolean streak;
        /** A bomb's smoke trail, counted apart from the strikes' rings and dust. */
        boolean trail;
        /** How much of it is in sight, as drawn and as last tested. */
        float vis = 1, seen = 1;
        /**
         * Its bomb's best sight so far (that array at that index), over which a test never raises it: a trail laid
         * while its bomb was hidden shows once the bomb has been seen, and a landing's dust no more than its bomb was.
         */
        float[] capOf;
        int capAt;
        /** How thick it is drawn, of the usual. */
        float strength = 1;
    }

    private static final List<Puff> PUFFS = new ArrayList<>();
    private static int streaks, trails;
    /** Where the real bombs' and the shower's trails go on from next tick, so each bomb in the air gets its share. */
    private static int realCursor, showerCursor;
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
        streaks = 0;
        trails = 0;
        lastSightEye = null;
        groundEye = Double.NaN;
        LANDED.clear();
        WHISTLED.clear();
        SHOWER_LANDED.clear();
        listScene = null;
        ClientCalderaGround.clear();
    }

    static void tick(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 camera) {
        Vec3 eye = sightEye(camera);
        lastSightEye = eye;
        ClientCalderaGround.tick(level, eye, level.getGameTime(), scene.seed());
        cloudAt(level, scene, seconds);
        for (int i = PUFFS.size() - 1; i >= 0; i--) {
            Puff p = PUFFS.get(i);
            if (++p.age >= p.life) {
                if (p.streak) streaks--;
                if (p.trail) trails--;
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
        long seed = scene.seed();
        // Some of the puffs' lines tested again, in turn round the list; those not worth a test do not count.
        int tests = Math.min(SIGHT_TESTS, PUFFS.size());
        for (int k = 0, looked = 0; k < tests && looked < PUFFS.size(); looked++) {
            if (sightCursor >= PUFFS.size()) sightCursor = 0;
            Puff p = PUFFS.get(sightCursor++);
            // The heads are tested with their bombs; a streak's puff lives too short to be worth it.
            if (p.life <= 2 || p.streak) continue;
            k++;
            float size = Mth.lerp((float) Math.sqrt(Math.min(1f, (float) p.age / p.life)), p.from, p.to);
            float test = ClientCalderaGround.sight(level, seed, eye, p.x, p.y + size * 0.35, p.z, size * 0.5)
                    * cloud(eye, p.x, p.y + size * 0.35, p.z);
            p.seen = p.capOf == null ? test : Math.min(test, p.capOf[p.capAt]);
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
        }
        RandomSource rng = level.getRandom();
        real(level, scene, seconds, eye, rng);
        shower(level, scene, seconds, eye, rng);
    }

    /** The real bombs: the ones the server has strike the ground, each with its trail, its whistle and its bang. */
    private static void real(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye, RandomSource rng) {
        double ox = scene.origin().getX() + 0.5, oy0 = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        float share = share();
        int budget = (int) (PER_TICK * share), trailsMost = (int) (TRAILS_MOST * share);
        double step = 0.05;
        // Round the list from after the last bomb given a trail, so the trails' share of puffs goes to all in turn.
        int first = list.isEmpty() ? 0 : realCursor % list.size(), served = -1;
        // A summit's bombs fall on past their vent's height to the land below.
        double more = scene.profile().fallMore();
        for (int i = 0; i < list.size(); i++) {
            int n = (first + i) % list.size();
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
            // Down on the ground: where the terrain is loaded, its top; elsewhere the coarse ground's, or the vent's.
            double ground = groundAt(level, scene, x, z, oy);
            if (t > bomb.flight() + more || t > bomb.flight() * 0.5 && y <= ground) {
                LANDED.set(n);
                double floor = landing(level, x, ground, z);
                double far = Math.sqrt(eye.distanceToSqr(x, floor, z));
                // Its dust and ring only for a bomb seen coming down, on ground that is known: a bomb hidden in the
                // cloud or behind a ridge to the end threw up dust out of nowhere. Heard and felt all the same.
                boolean shown = level.getGameTime() - listSeenAt[n] <= RECENT && knownGround(level, scene, x, z);
                float seen = !shown ? 0 : Math.min(listBest[n], ClientCalderaGround.sight(level, scene.seed(), eye, x,
                        floor + size, z, size) * cloud(eye, x, floor + size, z));
                for (int k = 0; seen > 0.02f && k < 6; k++) {
                    Puff p = seen(add(x, floor + size * 0.4, z, rng, size * 1.4f, grown(size * 1.4f, size * 5f, far),
                            120 + rng.nextInt(60), 0.12f, 0.15), seen);
                    capped(p, listBest, n);
                }
                strike(level, x, floor, z, bomb.size(), far, eye, rng, seen, true);
                continue;
            }
            float seen = sightOf(listSight, listBest, listSeenAt, n, level, scene, eye, x, y, z, size, distance);
            // Coming down near the viewer: its whistle, a couple of seconds before it strikes.
            if (!WHISTLED.get(n) && t > bomb.flight() - 2.5 && t > bomb.flight() * 0.5) {
                double[] end = bomb.at(bomb.flight() + more);
                double landing = Math.sqrt(eye.distanceToSqr(ox + end[0], oy, oz + end[2]));
                if (landing < 350) {
                    WHISTLED.set(n);
                    // Lower the bigger the bomb. The sound itself is pitched down (the game plays nothing under half its
                    // pitch), so the range here stays above that floor and is heard whole.
                    level.playLocalSound(x, y, z, com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_WHISTLE.get(),
                            net.minecraft.sounds.SoundSource.WEATHER, 4.0f,
                            0.82f - 0.3f * (float) Math.min(1, bomb.size()) + rng.nextFloat() * 0.08f, false);
                }
            }
            // The bomb itself: a bright puff where it is, gone the next tick.
            Puff head = seen(add(x, y, z, rng, size * 1.6f, size * 1.2f, 2, 1f, 0), seen);
            if (head != null) head.vy = 0;
            // Only the trails share out the tick's puffs, and leave room in the list for the strikes' rings. A bomb
            // behind a hill or in the cloud lays its whole trail too, each puff drawn as its own line clears: a bomb
            // coming out from behind a ridge or under the cloud shows the trail it left there.
            if (budget <= 0 || trails >= trailsMost) continue;
            // The puffs to the bombs in sight first: a hidden one lays a thin trail, a puff every fourth tick, enough to
            // show the way it came once it is seen, so in the main blast the seen ones are not starved of theirs.
            boolean hidden = seen <= 0.1f;
            if (hidden && ((n + level.getGameTime()) & 3) != 0) continue;
            int most = hidden || trails > trailsMost * 0.8 ? 1 : budget;
            budget -= trail(bomb, t, step, ox, oy, oz, x, y, z, size, distance, rng, seen, most, listBest, n);
            served = n;
        }
        if (served >= 0) realCursor = served + 1;
    }

    /**
     * The shower: for the look only. Sparks and small lumps with a short glowing streak, the bigger ones (CalderaScene
     * .smoky) with a smoke trail as a real bomb's; where one comes down, a little dust and no more.
     */
    private static void shower(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye, RandomSource rng) {
        double ox = scene.origin().getX() + 0.5, oy0 = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        float share = share();
        int smokyBudget = (int) (SMOKY_PER_TICK * share), streakBudget = (int) (STREAKS_PER_TICK * share);
        int trailsMost = (int) (TRAILS_MOST * share), streaksMost = (int) (STREAKS_MOST * share);
        double step = 0.05;
        int first = shower.isEmpty() ? 0 : showerCursor % shower.size(), served = -1;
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
            // Smaller for its size than a real bomb, the sparks least of all.
            float size = (float) (3 * (0.35 + 1.0 * bomb.size()));
            double ground = groundAt(level, scene, x, z, oy);
            if (t > bomb.flight() + more || t > bomb.flight() * 0.5 && y <= ground) {
                SHOWER_LANDED.set(n);
                if (distance > 5_000) continue;
                // Only for one seen coming down, on ground that is known (not the vent's height, where none is).
                if (level.getGameTime() - showerSeenAt[n] > RECENT || !knownGround(level, scene, x, z)) continue;
                double floor = landing(level, x, ground, z);
                float seen = Math.min(showerBest[n], ClientCalderaGround.sight(level, scene.seed(), eye, x, floor + size, z,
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
                    strike(level, x, floor, z, bomb.size() * 0.6, far, eye, rng, seen, false);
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
            Puff head = seen(add(x, y, z, rng, size * 1.4f, size * 1.0f, 2, 1f, 0), seen);
            if (head != null) head.vy = 0;
            if (smoky) {
                if (smokyBudget <= 0 || trails >= trailsMost) continue;
                boolean hidden = seen <= 0.1f;
                if (hidden && ((n + level.getGameTime()) & 3) != 0) continue;
                int most = hidden || trails > trailsMost * 0.8 ? 1 : smokyBudget;
                smokyBudget -= trail(bomb, t, step, ox, oy, oz, x, y, z, size, distance, rng, seen, most, showerBest, n);
                served = n;
                continue;
            }
            if (seen <= 0.02f) continue;
            // A short streak: a puff or a few along the tick's way, still glowing, gone within a second.
            if (streakBudget <= 0 || streaks >= streaksMost) continue;
            double[] before = bomb.at(Math.max(0, t - step));
            double bx0 = ox + before[0], by0 = oy + before[1], bz0 = oz + before[2];
            double run = Math.sqrt((x - bx0) * (x - bx0) + (y - by0) * (y - by0) + (z - bz0) * (z - bz0));
            int puffs = Math.min(streakBudget, Math.min(3, 1 + (int) (run / (size * 1.5))));
            for (int k = 0; k < puffs; k++) {
                double f = (k + rng.nextDouble()) / puffs;
                Puff p = seen(add(bx0 + (x - bx0) * f, by0 + (y - by0) * f, bz0 + (z - bz0) * f, rng, size * 0.9f,
                        grown(size * 0.9f, size * 1.8f, distance), 8 + rng.nextInt(9), 0.7f, 0.02), seen);
                if (p == null) break;
                p.streak = true;
                p.strength = 0.75f;
                streaks++;
                streakBudget--;
            }
        }
        if (served >= 0) showerCursor = served + 1;
    }

    /**
     * A bomb's smoke trail for this tick: puffs along the way it flew since the last, at most {@code budget}.
     *
     * @return how many were made
     */
    private static int trail(CalderaScene.Bomb bomb, double t, double step, double ox, double oy, double oz,
                             double x, double y, double z, float size, double distance, RandomSource rng, float seen,
                             int budget, float[] best, int n) {
        double[] before = bomb.at(Math.max(0, t - step));
        double bx0 = ox + before[0], by0 = oy + before[1], bz0 = oz + before[2];
        double run = Math.sqrt((x - bx0) * (x - bx0) + (y - by0) * (y - by0) + (z - bz0) * (z - bz0));
        int puffs = Math.min(budget, Math.min(4, 1 + (int) (run / (size * 0.6))));
        for (int k = 0; k < puffs; k++) {
            double f = (k + rng.nextDouble()) / puffs;
            Puff p = seen(add(bx0 + (x - bx0) * f, by0 + (y - by0) * f, bz0 + (z - bz0) * f, rng, size,
                    grown(size, size * (3.5f + rng.nextFloat() * 3f), distance), 60 + rng.nextInt(50), 0.2f, 0.05), seen);
            if (p == null) return k;
            capped(p, best, n);
            p.trail = true;
            trails++;
        }
        return puffs;
    }

    /**
     * How big a puff grows to, from {@code from}: {@code to}, but no bigger than {@link #NEAR_GROWN} blocks, however
     * far off it is seen ({@code distance} is no longer read: the puffs keep their size in the world).
     */
    private static float grown(float from, float to, double distance) {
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
        float now = ClientCalderaGround.sight(level, scene.seed(), eye, x, y, z, size * 0.6) * cloud(eye, x, y, z);
        float seen = Float.isNaN(was) ? now : fade(was, now);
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
        return !Double.isNaN(ClientCalderaGround.ground(level, scene.seed(), x, z));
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
        cloudColumn = new CalderaSight.Column(scene.profile().columnBase(), scene.profile().jetTop(),
                scene.ventDropAt(frame.blastSeconds()) / cloudUnit);
        cloudTop = CalderaTimeline.COLUMN_HEIGHT * frame.rise();
        cloudLinger = frame.columnLeft();
        cloudUmbrella = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        double drift = Math.max(0, Math.min(ticks, 4_000));
        cloudDriftX = scene.windX() * drift;
        cloudDriftZ = scene.windZ() * drift;
        cloudOpacity = frame.opacity();
        ventX = scene.origin().getX() + 0.5;
        ventY = scene.origin().getY();
        ventZ = scene.origin().getZ() + 0.5;
        long seed = scene.seed();
        double vx = ventX, vy = ventY, vz = ventZ;
        cloudCurrent = frame.front() <= 0 || frame.currentLeft() <= 0 ? null : new CalderaSight.Current(
                CalderaTimeline.FRONT_X * frame.front(), CalderaTimeline.FRONT_Z * frame.front(), frame.currentLeft(),
                Math.cos(scene.turn()), Math.sin(scene.turn()),
                (x, z) -> ClientCalderaGround.ground(level, seed, vx + x, vz + z) - vy,
                scene.profile().ringVents() ? -200 : ClientCalderaPreview.groundLowBlocks(), scene.profile().ringVents());
    }

    /** How much of a point the eruption's own cloud leaves in sight: a bomb behind the column or over the umbrella is
     * hidden in the ash, as the cloud is drawn opaque over it. */
    private static float cloud(Vec3 eye, double x, double y, double z) {
        return CalderaSight.throughCloud(eye.x - ventX, eye.y - ventY, eye.z - ventZ, x - ventX, y - ventY, z - ventZ,
                cloudTop, cloudLinger, cloudUmbrella, cloudDriftX, cloudDriftZ, cloudOpacity, cloudCurrent, cloudUnit,
                cloudColumn);
    }

    private static Puff seen(Puff p, float seen) {
        if (p != null) {
            p.vis = seen;
            p.seen = seen;
        }
        return p;
    }

    /** The ground's top under a point: the loaded chunk's, else the coarse ground's the server sent, else the vent's. */
    private static double groundAt(ClientLevel level, CalderaPreviewPacket scene, double x, double z, double fallback) {
        double g = ClientCalderaGround.ground(level, scene.seed(), x, z);
        return Double.isNaN(g) ? fallback : g;
    }

    /**
     * Where a bomb comes down in a loaded chunk, under the trees: the client is sent no heightmap without leaves (its
     * chunks have one, never filled in, so it reads the bottom of the world), so the
     * leaves over the ground are stepped through.
     */
    private static double landing(ClientLevel level, double x, double ground, double z) {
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

    /**
     * A bomb striking the ground seen from the viewer: a ring of the ground's own dust thrown outwards (the bomb's small
     * shock wave), and for a real bomb a bang heard at its distance, and near enough, a jolt. The crater itself is the
     * server's.
     *
     * @param seen how much of the strike is in sight
     * @param real a real bomb's, with its dirt, its jolt and its sound; a shower bomb's has only its ring
     */
    private static void strike(ClientLevel level, double x, double ground, double z, double bombSize, double distance,
                               Vec3 eye, RandomSource rng, float seen, boolean real) {
        if (distance > 4_000) return;
        if (seen > 0.02f) {
            // The impact's own shock wave, as HBM's mini-nuke impact draws it: a ring of dust racing out from it, wider
            // the bigger the bomb; the same size however far off it is seen.
            float far = 1;
            int smoke = real ? 30 + (int) (60 * bombSize) : 10 + (int) (24 * bombSize);
            // Fewer as the list fills: the strikes' dust does not crowd out the trails still in the air.
            int room = MOST - (int) (TRAILS_MOST * share()) - (PUFFS.size() - trails);
            if (room < 1_000) smoke = Math.max(4, smoke * Math.max(0, room) / 1_000);
            for (int k = 0; k < smoke; k++) {
                double a = Math.PI * 2 * k / smoke;
                double start = (1.5 + rng.nextDouble() * 2) * (0.6 + bombSize) * far;
                double speed = (0.85 + rng.nextDouble() * 0.35) * (0.8 + 2.4 * bombSize) * Math.sqrt(far);
                float size = (float) (1.5 + 2.5 * bombSize) * (0.8f + rng.nextFloat() * 0.4f) * far;
                Puff p = seen(add(x + Math.cos(a) * start, ground + 0.6 + rng.nextDouble() * 1.2, z + Math.sin(a) * start,
                        rng, size, grown(size, size * 3f, distance), 50 + rng.nextInt(30), 0f, 0), seen);
                if (p != null) {
                    p.pale = true;
                    p.vx = Math.cos(a) * speed;
                    p.vy = -0.02 + rng.nextDouble() * 0.08;
                    p.vz = Math.sin(a) * speed;
                }
            }
        }
        if (!real || distance > 600) return;
        int bx = Mth.floor(x), bz = Mth.floor(z);
        if (seen > 0.02f && ClientCalderaGround.loaded(level, bx >> 4, bz >> 4)) {
            net.minecraft.world.level.block.state.BlockState top = level.getBlockState(
                    new net.minecraft.core.BlockPos(bx, (int) ground - 1, bz));
            if (!top.isAir()) {
                net.minecraft.core.particles.BlockParticleOption dirt =
                        new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, top);
                int ring = 24 + (int) (40 * bombSize);
                for (int k = 0; k < ring; k++) {
                    double a = Math.PI * 2 * k / ring + rng.nextDouble() * 0.2;
                    double speed = 0.6 + 1.4 * bombSize * (0.6 + 0.4 * rng.nextDouble());
                    level.addAlwaysVisibleParticle(dirt, true, x, ground + 0.2, z,
                            Math.cos(a) * speed, 0.15 + rng.nextDouble() * 0.35, Math.sin(a) * speed);
                }
            }
        }
        float near = (float) Math.max(0, 1 - distance / (80 + 220 * bombSize));
        if (near > 0) ClientShake.add((0.3f + 1.4f * (float) bombSize) * near, 14 + (int) (16 * bombSize), 2.2f);
        // Heard where the viewer is, softer the farther off.
        float loud = (float) Math.max(0.1, 1 - distance / 600) * (0.5f + 0.5f * (float) bombSize);
        net.minecraft.sounds.SoundEvent bang = distance < 150
                ? com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_NEAR.get()
                : com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_FAR.get();
        level.playLocalSound(eye.x, eye.y, eye.z, bang, net.minecraft.sounds.SoundSource.WEATHER, loud,
                0.8f - 0.2f * (float) bombSize + rng.nextFloat() * 0.1f, false);
    }

    /**
     * The wave's front where the viewer can see it, as HBM's mini-nuke draws its shock wave: a ring of dark smoke rolling
     * out along the ground, a little ahead of the dust, thinning as it goes. Only the part of the ring within some
     * hundreds of blocks of the viewer, and only out to where the wave still does anything.
     */
    private static void waveRing(ClientLevel level, CalderaPreviewPacket scene, double front, Vec3 eye) {
        double reach = scene.profile().shockReach();
        if (front < 30 || front > reach + 400) return;
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        double here = Math.hypot(eye.x - ox, eye.z - oz);
        double sight = 700;
        if (Math.abs(here - front) > sight) return;
        // The arc of the ring within sight of the viewer.
        double toward = Math.atan2(eye.z - oz, eye.x - ox);
        double cos = (front * front + here * here - sight * sight) / (2 * front * Math.max(1, here));
        double half = cos <= -1 ? Math.PI : Math.acos(Math.min(1, cos));
        if (half <= 0) return;
        RandomSource rng = level.getRandom();
        float fade = (float) Math.max(0.25, 1 - front / (reach + 400));
        int count = (int) (24 * fade) + 4;
        for (int k = 0; k < count; k++) {
            double a = toward + (rng.nextDouble() * 2 - 1) * half;
            double x = ox + Math.cos(a) * front, z = oz + Math.sin(a) * front;
            double y = groundAt(level, scene, x, z, oy);
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            float size = 6 * (0.7f + rng.nextFloat() * 0.6f) * fade;
            float seen = ClientCalderaGround.sight(level, scene.seed(), eye, x, y + size, z, size * 0.5);
            if (seen <= 0.02f) continue;
            Puff p = seen(add(x, y + size * 0.5, z, rng, size, grown(size, size * 3f, distance), 40 + rng.nextInt(30), 0f, 0),
                    seen);
            if (p != null) {
                double out = 0.6 + rng.nextDouble() * 0.5;
                p.vx = Math.cos(a) * out;
                p.vy = 0.02 + rng.nextDouble() * 0.05;
                p.vz = Math.sin(a) * out;
                p.dark = true;
            }
        }
    }

    private static Puff add(double x, double y, double z, RandomSource rng, float from, float to, int life, float hot,
                            double spread) {
        if (PUFFS.size() >= MOST) return null;
        Puff p = new Puff();
        p.x = x;
        p.y = y;
        p.z = z;
        p.vx = (rng.nextDouble() - 0.5) * spread * from;
        p.vy = 0.015 * from;
        p.vz = (rng.nextDouble() - 0.5) * spread * from;
        p.from = from;
        p.to = to;
        p.hot = hot;
        p.life = life;
        p.variant = rng.nextInt(6);
        PUFFS.add(p);
        return p;
    }

    /** The puffs to draw this frame, farthest first: each its squared distance's bits over its index. */
    private static long[] order = new long[0];

    /**
     * Draws the puffs, after the level, with the camera's own turn and the level's projection: the view the ash cloud
     * is drawn with too, whatever a shader pack does to the late pass. Farthest first, the ones beyond the level's
     * far plane before the rest, so each see-through puff is laid over what is behind it.
     *
     * @param daylight how much the sun lights the smoke, 0 to 1
     */
    /**
     * @param sceneDepth the level's depth as drawn (ClientCalderaPreview's snapshot of it): Distant Horizons' far
     *                   terrain hides a puff only where the game itself drew no terrain
     */
    static void render(Camera camera, Matrix4f projection, float partial, float daylight, int sceneDepth) {
        if (PUFFS.isEmpty() || GeothermalParticles.mistSprite(0) == null) return;
        Vec3 eye = camera.getPosition();
        Matrix4f view = new Matrix4f()
                .rotationZ((float) Math.toRadians(ClientShake.roll()))
                .rotateX((float) Math.toRadians(camera.getXRot()))
                .rotateY((float) Math.toRadians(camera.getYRot() + 180));
        Vector3f right = camera.rotation().transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.rotation().transform(new Vector3f(0, 1, 0));
        Vector3f look = camera.getLookVector();
        // Lit by the day, and darkened under the ash as the land under it is: in the dark under the umbrella a trail
        // stood out pale against the black.
        float smoke = (0.22f + 0.78f * daylight) * (1 - 0.75f * ClientAshSky.darkness(partial));
        // The game's fog, as it lay on the terrain, where it closes in well short of the render distance (a mist,
        // blindness, a mod's thick fog): as the ash cloud takes it (caldera_cloud.fsh, gameFog). The ordinary fog at
        // the render distance would have washed out every trail past it. Not under a shader pack, whose fog is its own.
        float[] fog = ClientCalderaPreview.fog();
        float reach = net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f;
        float fogThick = ShaderWater.packInUse() || fog[4] <= 0 ? 0
                : 0.85f * (1 - smoothstep(0.2f, 0.35f, fog[4] / Math.max(reach, 1)));
        // Pixels across a block one block ahead: for the puffs too small to draw whole.
        float pixels = projection.m11() * 0.5f * net.minecraft.client.Minecraft.getInstance().getWindow().getHeight();
        // Drawn with the mod's own puff shader, which hides them behind Distant Horizons' far terrain where its depth
        // can be read; under a shader pack with the game's own, as before (the pack replaces it), whose cut-off at a
        // tenth of full alpha drops the faintest: those are kept at that.
        boolean own = !ShaderWater.packInUse() && CalderaCloudShader.puff() != null;
        float[] dh = own ? com.jeladastudios.ftsgeology.compat.dh.DhDepth.now() : null;
        // The level's projection stops at its far plane, a few chunks past the render distance: puffs beyond it are
        // drawn with the far plane pushed out, and with no depth test (no terrain the game draws stands out there).
        float far = projection.m32() / (projection.m22() + 1);
        float edge = far * 0.9f;
        Matrix4f distant = new Matrix4f(projection);
        // Their depth pinned just short of the far plane: anything the game drew in front of them, a wall, a tree, a
        // hill, still hides them; only where nothing is drawn (the sky) do they show.
        distant.m02(0).m12(0).m22(-0.99999f).m32(0);
        // Farthest first. Those out of sight, behind the eye or behind the ground, are left out.
        if (order.length < PUFFS.size()) order = new long[PUFFS.size() + 512];
        int count = 0;
        for (int i = 0; i < PUFFS.size(); i++) {
            Puff p = PUFFS.get(i);
            if (p.vis <= 0.01f) continue;
            float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
            float z = (float) (p.z + p.vz * partial - eye.z);
            float d2 = x * x + y * y + z * z;
            // Behind the eye, by more than the puff's own size.
            float ahead = x * look.x + y * look.y + z * look.z;
            if (ahead < -Math.max(p.from, p.to) * 1.5f) continue;
            order[count++] = (long) Float.floatToIntBits(d2) << 32 | i;
        }
        if (count == 0) return;
        Arrays.sort(order, 0, count);
        for (int pass = 0; pass < 2; pass++) {
            // The ones beyond the far plane first: they are the farther.
            boolean outer = pass == 0;
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            int quads = 0;
            for (int k = count - 1; k >= 0; k--) {
                Puff p = PUFFS.get((int) order[k]);
                float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
                float z = (float) (p.z + p.vz * partial - eye.z);
                if (x * x + y * y + z * z > edge * edge != outer) continue;
                float t = Math.min(1, (p.age + partial) / p.life);
                float size = Mth.lerp((float) Math.sqrt(t), p.from, p.to);
                float glow = p.hot >= 1 ? 1 : Math.max(0, 1 - t / Math.max(0.001f, p.hot));
                float tone = p.dark ? 0.6f : p.pale ? 1.5f : 1f;
                float r = Mth.lerp(glow, 0.46f * smoke * tone, 1.0f);
                float g = Mth.lerp(glow * glow, 0.43f * smoke * tone, 0.62f);
                float b = Mth.lerp(glow * glow, 0.40f * smoke * tone, 0.22f);
                float a = p.hot >= 1 ? 1.0f : 0.62f * (t < 0.45f ? 1 : 1 - (t - 0.45f) / 0.55f);
                a *= p.strength * Mth.clamp(p.vis, 0, 1);
                if (fogThick > 0) {
                    // The terrain's fog is a cylinder: its distance the farther of the level one and the height.
                    float f = fogThick * smoothstep(fog[3], Math.max(fog[4], fog[3] + 1),
                            Math.max((float) Math.sqrt(x * x + z * z), Math.abs(y)));
                    r = Mth.lerp(f, r, fog[0]);
                    g = Mth.lerp(f, g, fog[1]);
                    b = Mth.lerp(f, b, fog[2]);
                    a *= 1 - f;
                }
                // Too small to draw whole: drawn at the least size, as much fainter.
                float across = 2 * size * pixels / Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z));
                if (across < LEAST_PIXELS) {
                    float share = Math.max(0.05f, across / LEAST_PIXELS);
                    size /= share;
                    a = own ? a * share * share : Math.max(a * share * share, Math.min(a, 0.12f));
                }
                if (a <= 0.004f) continue;
                TextureAtlasSprite sprite = GeothermalParticles.mistSprite(1 + p.variant * 4 + Math.min(3, (int) (t * 4)));
                float rx = right.x * size, ry = right.y * size, rz = right.z * size;
                float ux = up.x * size, uy = up.y * size, uz = up.z * size;
                buffer.vertex(view, x - rx - ux, y - ry - uy, z - rz - uz).uv(sprite.getU1(), sprite.getV1()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x - rx + ux, y - ry + uy, z - rz + uz).uv(sprite.getU1(), sprite.getV0()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x + rx + ux, y + ry + uy, z + rz + uz).uv(sprite.getU0(), sprite.getV0()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x + rx - ux, y + ry - uy, z + rz - uz).uv(sprite.getU0(), sprite.getV1()).color(r, g, b, a).endVertex();
                quads++;
            }
            if (quads == 0) {
                buffer.end().release();
                continue;
            }
            draw(buffer, outer ? distant : projection, own, dh, sceneDepth);
        }
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    /**
     * @param own drawn with the mod's puff shader (else the game's own)
     * @param dh  Distant Horizons' depth (DhDepth.now), its far terrain then hiding the puffs behind it; null for none
     */
    private static void draw(BufferBuilder buffer, Matrix4f projection, boolean own, float[] dh, int sceneDepth) {
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        net.minecraft.client.renderer.ShaderInstance puff = own ? CalderaCloudShader.puff() : null;
        if (puff != null) {
            // Without Distant Horizons' depth both samplers are the scene's, never read past the switch.
            puff.setSampler("SceneDepth", sceneDepth);
            puff.setSampler("DhDepth", dh != null ? (int) dh[0] : sceneDepth);
            puff.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f,
                    dh != null ? dh[2] : 1f, dh != null ? dh[3] : 0f);
            if (dh != null) puff.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
            RenderSystem.setShader(() -> puff);
        } else {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        }
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
        // The blending set here kept through the shader's own (CalderaCloudShader.settleBlend).
        CalderaCloudShader.settleBlend();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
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
        waveRing(level, scene, front, eye);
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
