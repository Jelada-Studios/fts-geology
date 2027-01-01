// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.particle.IslandParticles;
import com.jeladastudios.ftsgeology.network.IslandAgainPacket;
import com.jeladastudios.ftsgeology.network.SeaIslandPacket;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import com.jeladastudios.ftsgeology.volcano.island.AgainRule;
import com.jeladastudios.ftsgeology.volcano.island.IslandClock.Stage;
import com.jeladastudios.ftsgeology.volcano.island.IslandJets;
import com.jeladastudios.ftsgeology.volcano.island.IslandPulse;
import com.jeladastudios.ftsgeology.volcano.island.IslandShape;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * An island being born, as one watching it sees it (round 409): bubbles over the unseen mound, domes of water and the
 * first short jets as it nears the face, then black jets with white tips one after another, a long uprush every few
 * minutes, and over it all the steam, leaning on the wind. Worked out here from what the server tells every two seconds
 * and the jets both sides reckon alike ({@link IslandJets}).
 *
 * <p>There is no bang: those who watched Surtsey from a boat heard next to nothing. What is heard is the rush of water
 * and the ground, low and far.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientSeaIslands {

    private ClientSeaIslands() {}

    /** Two tellings missed and the island is not drawn any more, ticks. */
    private static final int GRACE = 110;
    /** How far off it is drawn at the most, blocks. */
    private static final double SIGHT = 1700;
    /** How long a blast throws, ticks; an uprush's grains a tick from each of its fingers, and the ticks between two of these. */
    private static final int THROWS = 16, RUSH_GRAINS = 14, BEAT = 6;

    private static final class View {
        SeaIslandPacket p;
        IslandShape.Plan plan;
        long until;
        /** The slot whose jet was worked out last, and that jet; the last one heard and splashed. */
        long slot = Long.MIN_VALUE, struck = Long.MIN_VALUE;
        IslandJets.Jet[] jets = new IslandJets.Jet[2];
        long rumbled;
        double owed, owedSteam;
        /** The last blast of the lava's vent that broke out here. */
        long blasted;
    }

    private static final Map<Integer, View> VIEWS = new HashMap<>();
    /** The later eruptions being told of (round 423), and until when each holds. */
    private static final Map<Integer, Woken> WOKEN = new HashMap<>();

    private static final class Woken {
        IslandAgainPacket p;
        long until, rumbled;
        double owed;
        /** The steam owed by each mouth of its lava. */
        final double[] owedOut = new double[8];
        final long[] struck = new long[IslandAgainPacket.STREAMS];
    }
    private static ClientLevel in;

    public static void update(SeaIslandPacket p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (p.stage() == SeaIslandPacket.OVER) {
            VIEWS.remove(p.id());
            return;
        }
        View v = VIEWS.computeIfAbsent(p.id(), k -> new View());
        if (v.plan == null || v.p.seed() != p.seed()) v.plan = IslandShape.plan(p.seed(), p.x(), p.z(), p.depth(), p.r());
        v.p = p;
        v.until = level.getGameTime() + GRACE;
        stain(v);
    }

    /** A later eruption as the server tells it. */
    public static void update(IslandAgainPacket p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        VIEWS.remove(p.id());
        if (p.phase() == 0) {
            WOKEN.remove(p.id());
            SeaStain.tell(p.id(), p.x(), p.z(), 0, 0, 1, 0, p.seed(), p.sea() - 1);
            return;
        }
        Woken w = WOKEN.computeIfAbsent(p.id(), k -> new Woken());
        w.p = p;
        w.until = level.getGameTime() + GRACE;
        // Less than its birth stained: only what its lava breaks up at the shore clouds the sea.
        double r = p.phase() == LAVA ? 1.25 * p.r() : p.phase() == COOLING ? 1.1 * p.r() : 0;
        SeaStain.tell(p.id(), p.x(), p.z(), r, p.phase() == LAVA ? 0.45 : 0.3, 1, 0, p.seed(), p.sea() - 1);
    }

    /** The phases of a later eruption, as {@code IslandAgain.Phase} numbers them. */
    private static final int CINDERS = 2, LAVA = 3, COOLING = 4;

    /** One tick of a later eruption: steam that thickens before it, black blasts with glowing clots while its cone grows,
     * steam and gas over the mouths of its lava while that runs, wisps after it. */
    private static void again(ClientLevel level, Woken w, Vec3 eye, long now, double setting, double drawn) {
        IslandAgainPacket p = w.p;
        double x = p.vx() + 0.5, y = p.vy(), z = p.vz() + 0.5, dist = Math.hypot(eye.x - x, eye.z - z);
        if (dist > drawn) return;
        RandomSource rng = level.random;
        double lod = setting * (dist < 160 ? 1.0 : dist < 420 ? 0.75 : 0.5);
        float grow = (float) (1 + Math.min(2.4, dist * dist / (dist + 220) / 260));
        double windX = LocalWeather.windX() / 20.0, windZ = LocalWeather.windZ() / 20.0;
        if (Math.hypot(windX, windZ) < 0.06) windX = 0.08;
        boolean throwing = p.phase() == CINDERS && p.part() < 1;
        if (p.phase() != COOLING && dist < 260 && now - w.rumbled >= 170) {
            w.rumbled = now + rng.nextInt(120);
            play(level, eye, x, y, z, ModSounds.QUAKE_RUMBLE.get(), (float) (0.3 * (1 - dist / 260)), 0.45f);
        }
        double wide = 1.4 + 1.2 * p.size();
        if (throwing) {
            for (int s = 0; s < IslandAgainPacket.STREAMS; s++) {
                long seed = IslandAgainPacket.stream(p.seed(), s), slot = IslandJets.slot(now);
                for (long q = slot - 1; q <= slot; q++) {
                    IslandJets.Jet jet = IslandJets.jet(seed, q, 40);
                    long since = now - jet.at();
                    if (since < 0 || since > THROWS + 20) continue;
                    double part = 0.34 + 0.3 * p.size();
                    if (w.struck[s] < jet.at()) {
                        w.struck[s] = jet.at();
                        burst(level, x, y, z, wide, jet.height() * part * 0.5, lod, grow, windX, windZ, rng, Math.max(dist, 97));
                    }
                    for (IslandJets.Finger f : jet.fingers()) {
                        long t = since - f.after();
                        if (t < 0 || t >= THROWS) continue;
                        finger(level, x, y, z, wide, f, IslandJets.launch(f.height() * part), t, THROWS, 26 * lod * f.spread(), grow, y - 0.5, true,
                                windX, windZ, rng);
                    }
                }
            }
        }
        int n = Math.min(w.owedOut.length, p.mouths().length / 3);
        AgainRule.Steam steam = AgainRule.steam(p.phase(), p.part(), n > 0);
        double puffs = 13 * lod * (0.75 + 0.5 * Math.sin(now * 0.037) * Math.sin(now * 0.011 + 2));
        w.owed = puffs(level, w.owed + puffs * steam.top(), x, y + 0.2, z, wide * 1.4, throwing ? 0.5 : 0.14, grow, windX, windZ, rng);
        for (int i = 0; i < n; i++) {
            // Off the melt itself: a little brown and grey with its gas, over the open lava of the mouth and its rim.
            w.owedOut[i] = puffs(level, w.owedOut[i] + puffs * steam.mouths() * AgainRule.mouthShare(i, n), p.mouths()[3 * i], p.mouths()[3 * i + 1] + 0.2,
                    p.mouths()[3 * i + 2], 2.6, p.phase() == LAVA ? 0.34 : 0.14, grow, windX, windZ, rng);
        }
    }

    /** The puffs of steam owed at a place; returns what is left owing. {@code grey}: how much grit and gas they carry at the most. */
    private static double puffs(ClientLevel level, double owed, double x, double y, double z, double wide, double grey, float grow, double windX,
                                double windZ, RandomSource rng) {
        for (; owed >= 1; owed--) {
            double a = rng.nextDouble() * 2 * Math.PI, r = Math.sqrt(rng.nextDouble()) * wide, far = rng.nextDouble();
            IslandParticles.steam(level, x + Math.cos(a) * r, y, z + Math.sin(a) * r, gauss(rng) * 0.02, 0.16 + rng.nextDouble() * 0.16,
                    gauss(rng) * 0.02, (0.4f + rng.nextFloat() * 0.5f) * Math.min(1.6f, grow), (int) (80 + 60 * rng.nextDouble() + 200 * far * far),
                    (float) (grey * rng.nextDouble()), windX, windZ);
        }
        return owed;
    }

    /** The sea it stains: from some way under the face on, wider the deeper the sea; paler and smaller as it falls quiet. */
    private static void stain(View v) {
        SeaIslandPacket p = v.p;
        Stage stage = Stage.values()[Math.max(0, Math.min(Stage.values().length - 1, p.stage()))];
        double wide = Math.max(55, Math.min(120, 3.6 * p.depth())), grown = Math.max(0, Math.min(1, (p.crest() + 14) / 22.0));
        double r = switch (stage) {
            case TREMOR -> 0;
            case MOUND, SHOAL, RING -> wide * (0.25 + 0.75 * grown) * (grown > 0 ? 1 : 0);
            case CLOSING, LAVA -> wide;
            case QUIET -> 0.75 * wide;
            case OLD -> 0;
        };
        // Beyond the shore, not from the vent: the island itself stands in the middle of it.
        if (r > 0 && p.crest() > 0) r += 1.0 * IslandShape.crater(v.plan, p.crest());
        double strong = stage == Stage.QUIET ? 0.4 : 0.35 + 0.5 * grown;
        SeaStain.tell(p.id(), p.x(), p.z(), r, strong, Math.cos(v.plan.wind()), Math.sin(v.plan.wind()), p.seed(), p.sea() - 1);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != in) {
            VIEWS.clear();
            WOKEN.clear();
            SeaStain.clear();
            in = level;
        }
        if (level == null || mc.isPaused()) return;
        SeaStain.tick();
        if (VIEWS.isEmpty() && WOKEN.isEmpty()) return;
        long now = level.getGameTime();
        // One gone from sight keeps its stain: the sea there is still what it was when last heard of.
        VIEWS.values().removeIf(v -> now > v.until);
        WOKEN.values().removeIf(w -> now > w.until);
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        for (Woken w : WOKEN.values()) again(level, w, eye, now, ClientEruptions.particleSetting(mc), Math.min(SIGHT, mc.gameRenderer.getDepthFar()));
        for (View v : VIEWS.values()) {
            if (!v.p.ahead()) draw(level, v, eye, now, ClientEruptions.particleSetting(mc), Math.min(SIGHT, mc.gameRenderer.getDepthFar()));
        }
    }

    private static void draw(ClientLevel level, View v, Vec3 eye, long now, double setting, double drawn) {
        SeaIslandPacket p = v.p;
        Stage stage = Stage.values()[Math.max(0, Math.min(Stage.values().length - 1, p.stage()))];
        double dist = Math.hypot(eye.x - p.x(), eye.z - p.z());
        if (dist > drawn || stage == Stage.OLD) return;
        RandomSource rng = level.random;
        double lod = setting * (dist < 160 ? 1.0 : dist < 420 ? 0.75 : 0.5);
        // Fewer and larger the further off they are: one far grain is less than a pixel.
        float grow = (float) (1 + Math.min(2.4, dist * dist / (dist + 220) / 260));
        double windX = LocalWeather.windX() / 20.0, windZ = LocalWeather.windZ() / 20.0;
        double wind = Math.hypot(windX, windZ);
        if (wind < 0.06) {
            // Never quite still over the sea: the island's own prevailing wind, or the steam stands up like a wall.
            windX = Math.cos(v.plan.wind()) * 0.08;
            windZ = Math.sin(v.plan.wind()) * 0.08;
        }
        rumble(level, v, eye, dist, now, stage);
        if (stage == Stage.MOUND || stage == Stage.SHOAL) underWater(level, v, eye, rng, setting, stage);
        if (stage == Stage.TREMOR || stage == Stage.MOUND) return;
        blasts(level, v, stage, now, dist, lod, grow, windX, windZ, rng);
        steam(level, v, stage, now, lod, grow, windX, windZ, rng);
    }

    /** The low growl of the ground, felt more than heard. */
    private static void rumble(ClientLevel level, View v, Vec3 eye, double dist, long now, Stage stage) {
        if (dist > 260 || stage == Stage.QUIET || now - v.rumbled < 170) return;
        v.rumbled = now + level.random.nextInt(120);
        play(level, eye, v.p.x(), v.p.sea(), v.p.z(), ModSounds.QUAKE_RUMBLE.get(), (float) (0.3 * (1 - dist / 260)), 0.45f);
    }

    /** A sound from the vent heard as from its way but near by, so that its loudness is the one given. */
    private static void play(ClientLevel level, Vec3 eye, double x, double y, double z, SoundEvent sound, float volume, float pitch) {
        if (volume < 0.01f) return;
        Vec3 way = new Vec3(x, y, z).subtract(eye);
        double d = Math.max(1, way.length());
        Vec3 at = eye.add(way.scale(Math.min(1, 6 / d)));
        level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.WEATHER, volume, pitch, false);
    }

    private static double gauss(RandomSource rng) {
        return rng.nextGaussian();
    }

    /** Bubbles off the vents and clouds of fine black mud in the water; at the face the bubbles burst. */
    private static void underWater(ClientLevel level, View v, Vec3 eye, RandomSource rng, double setting, Stage stage) {
        SeaIslandPacket p = v.p;
        if (Math.hypot(eye.x - p.x(), eye.z - p.z()) > 120) return;
        double busy = stage == Stage.SHOAL ? 2 : 1;
        for (int i = 0; i < v.plan.vents().length; i++) {
            double crest = v.plan.ventCrest(i, p.crest()), rc = 2.5 + 0.35 * IslandShape.crater(v.plan, p.crest());
            double x = v.plan.ventX(i), z = v.plan.ventZ(i), y = p.sea() + Math.max(-p.depth(), crest) - 1;
            for (double n = 5 * busy * setting; n > 0; n--) {
                if (n < 1 && rng.nextDouble() > n) break;
                double bx = x + gauss(rng) * rc, bz = z + gauss(rng) * rc;
                double by = y + rng.nextDouble() * Math.max(1, p.sea() - y - 1);
                level.addAlwaysVisibleParticle(ParticleTypes.BUBBLE_COLUMN_UP, true, bx, by, bz, 0, 0.5, 0);
            }
            if (rng.nextDouble() < 0.5 * busy * setting) {
                level.addAlwaysVisibleParticle(ParticleTypes.SQUID_INK, true, x + gauss(rng) * rc, y + 1 + rng.nextDouble() * 2, z + gauss(rng) * rc,
                        gauss(rng) * 0.03, 0.06 + rng.nextDouble() * 0.08, gauss(rng) * 0.03);
            }
            double face = p.sea() + 0.05;
            for (double n = 4 * busy * setting; n > 0; n--) {
                if (n < 1 && rng.nextDouble() > n) break;
                double r = rc * (1.2 + 0.05 * p.depth());
                level.addAlwaysVisibleParticle(ParticleTypes.BUBBLE_POP, true, x + gauss(rng) * r, face, z + gauss(rng) * r, 0, 0.02, 0);
            }
        }
    }

    /** The vent a slot's blast comes out of: mostly the main one, a side vent now and then while it is not yet buried. */
    private static int vent(View v, long slot) {
        int n = v.plan.vents().length;
        long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(v.p.seed(), (int) slot, (int) (slot >> 32), 0x7E27);
        if (n < 2 || v.p.crest() > 12 || com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) > 0.4) return 0;
        return 1 + (int) Math.floorMod(h >>> 9, n - 1);
    }

    /** The jets: single blasts, and the long uprush when one is on. */
    private static void blasts(ClientLevel level, View v, Stage stage, long now, double dist, double lod, float grow, double windX,
                               double windZ, RandomSource rng) {
        SeaIslandPacket p = v.p;
        if (stage == Stage.LAVA) lavaBlast(level, v, now, dist, lod, grow, windX, windZ, rng);
        if (stage == Stage.LAVA || stage == Stage.QUIET) return;
        if (stage == Stage.SHOAL && p.crest() < -4.5) return;
        long slot = IslandJets.slot(now);
        if (slot != v.slot) {
            v.slot = slot;
            v.jets[0] = IslandJets.jet(p.seed(), slot - 1, p.crest());
            v.jets[1] = IslandJets.jet(p.seed(), slot, p.crest());
        }
        double fail = stage == Stage.CLOSING ? p.open() : IslandPulse.high(p.power());
        for (int j = 0; j < 2; j++) {
            IslandJets.Jet jet = v.jets[j];
            long s = slot - 1 + j;
            // As the breach fills the blasts grow shorter and fail, one after another.
            if (stage == Stage.CLOSING && Math.floorMod(s * 31, 10) / 10.0 > fail * 1.2) continue;
            // Between two bursts of the eruption hardly one comes, and a low one (round 423).
            if (stage != Stage.CLOSING && !IslandPulse.fires(p.seed(), s, p.power())) continue;
            int i = vent(v, s);
            double x = v.plan.ventX(i), z = v.plan.ventZ(i), y = p.sea() - 0.5;
            double wide = Math.max(1.6, 0.22 * IslandShape.crater(v.plan, v.plan.ventCrest(i, p.crest())));
            if (now >= jet.at() && v.struck < s) {
                v.struck = s;
                burst(level, x, y, z, wide, jet.height() * fail, lod, grow, windX, windZ, rng, dist);
            }
            for (IslandJets.Finger f : jet.fingers()) {
                long t = now - jet.at() - f.after();
                if (t < 0 || t >= THROWS) continue;
                finger(level, x, y, z, wide, f, IslandJets.launch(f.height() * (0.4 + 0.6 * fail)), t, THROWS,
                        30 * lod * f.spread(), grow, p.sea() - 0.6, false, windX, windZ, rng);
            }
        }
        IslandJets.Rush rush = stage == Stage.RING && p.power() >= 0.8 ? IslandJets.rush(p.seed(), now) : null;
        if (rush != null && rush.on(now) && p.crest() > 1) {
            double t = (now - rush.from()) / (double) (rush.until() - rush.from());
            // It comes up over a few seconds, beats, and sinks away; late in it the grit goes brown and glows.
            double power = Math.min(1, Math.min(t * 8, (1 - t) * 5)) * (0.78 + 0.22 * Math.sin(now * 0.21) * Math.sin(now * 0.057));
            double height = rush.height() * Math.min(1, (p.crest() + 6) / 14) * power, x = v.plan.ventX(0), z = v.plan.ventZ(0);
            double wide = Math.max(2, 0.2 * IslandShape.crater(v.plan, p.crest()));
            // Finger upon finger, a new one every few ticks and each its own way: drawn at random over the whole of its
            // breadth it was a swarm of black dots with the sky between them.
            long beat = Math.floorDiv(now, BEAT);
            for (long b = beat - THROWS / BEAT; b <= beat; b++) {
                long t0 = now - b * BEAT;
                if (t0 < 0 || t0 >= THROWS) continue;
                IslandJets.Finger f = IslandJets.beat(p.seed(), b, height);
                double at = f.bearing() * 7.3, off = wide * f.spread() * 0.6;
                finger(level, x + Math.cos(at) * off, p.sea() - 0.5, z + Math.sin(at) * off, wide * 0.5, f, IslandJets.launch(f.height()), t0,
                        THROWS, RUSH_GRAINS * lod * f.spread() * (0.4 + 0.6 * power), grow, p.sea() - 0.6, t > 0.55, windX, windZ, rng);
            }
            // Dry ash rubbing against dry ash: lightning, once the uprush has stood a while.
            if (power > 0.7 && t > 0.15 && rng.nextInt(70) == 0) {
                ClientEruptions.bolt(level, (int) height, x, p.sea(), z, windX, windZ, dist, rng, true);
            }
            if (now % 45 == 0 && dist < 500) {
                play(level, Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), x, p.sea(), z, ModSounds.GEYSER_WATER.get(),
                        (float) (0.5 * (1 - dist / 500)), 0.5f);
            }
        }
    }

    /** A blast from the lava's vent between two pulses: lower than the wet ones were, black grit with glowing clots in it. */
    private static void lavaBlast(ClientLevel level, View v, long now, double dist, double lod, float grow, double windX, double windZ,
                                  RandomSource rng) {
        SeaIslandPacket p = v.p;
        if (p.blast() == 0 || now < p.blast() || now > p.blast() + 60) return;
        IslandJets.Jet jet = IslandJets.jet(p.seed(), 1_000_003L + p.blast(), 40);
        double y = p.sea() + p.vent(), wide = 2.2, part = 0.55;
        if (v.blasted != p.blast()) {
            v.blasted = p.blast();
            // Never nearer than where the splash of the sea is left out: this one breaks out on dry ground.
            burst(level, p.x() + 0.5, y, p.z() + 0.5, wide, jet.height() * part, lod, grow, windX, windZ, rng, Math.max(dist, 97));
        }
        for (IslandJets.Finger f : jet.fingers()) {
            long t = now - p.blast() - f.after();
            if (t < 0 || t >= THROWS) continue;
            finger(level, p.x() + 0.5, y, p.z() + 0.5, wide, f, IslandJets.launch(f.height() * part), t, THROWS, 30 * lod * f.spread(), grow,
                    y - 0.5, true, windX, windZ, rng);
        }
    }

    /**
     * One tick of one finger: grit thrown at every speed up to its full one, so that it is unbroken from the sea to its
     * tip, and the fine ash between the grains. {@code full}: the speed its tip leaves at; {@code t} of {@code throwing}
     * ticks; {@code many}: grains a tick as it begins.
     */
    private static void finger(ClientLevel level, double x, double y, double z, double wide, IslandJets.Finger f, double full, long t,
                               int throwing, double many, float grow, double floor, boolean hot, double windX, double windZ, RandomSource rng) {
        for (double n = many * (1 - 0.6 * t / throwing); n > 0; n--) {
            if (n < 1 && rng.nextDouble() > n) break;
            double weak = 1 - 0.25 * t / throwing, u = (1 - 0.8 * rng.nextDouble()) * weak;
            double lean = f.lean() + gauss(rng) * 0.018 * f.spread(), way = f.bearing() + gauss(rng) * 0.05;
            double sp = full * u, up = sp * Math.cos(lean), out = sp * Math.sin(lean);
            boolean tip = u > 0.93 * weak;
            double gx = x + Math.cos(way) * wide * 0.4 + gauss(rng) * 0.35, gz = z + Math.sin(way) * wide * 0.4 + gauss(rng) * 0.35;
            // Mostly fine grit, a clot of it here and there.
            float size = (0.17f + 0.38f * (float) Math.pow(rng.nextFloat(), 2.3)) * grow;
            IslandParticles.grit(level, gx, y, gz, Math.cos(way) * out, up, Math.sin(way) * out, size,
                    (int) (IslandJets.flight(up) * 1.05) + 12, floor, tip ? 16 + rng.nextInt(14) : rng.nextInt(5) < 2 ? 34 + rng.nextInt(40) : 0,
                    tip && rng.nextInt(3) == 0, hot && rng.nextInt(12) == 0, windX, windZ);
            if (rng.nextInt(2) == 0) {
                double s = 1.12 * u * full;
                IslandParticles.dust(level, gx + gauss(rng) * 0.5, y + 0.3, gz + gauss(rng) * 0.5, Math.cos(way) * s * Math.sin(lean), s * Math.cos(lean),
                        Math.sin(way) * s * Math.sin(lean), (0.55f + 0.5f * rng.nextFloat()) * grow, 45 + rng.nextInt(45), hot, windX, windZ);
            }
        }
    }

    /** The moment a blast breaks out: the water thrown aside, a low ring of wet steam running out over the sea. */
    private static void burst(ClientLevel level, double x, double y, double z, double wide, double height, double lod, float grow,
                              double windX, double windZ, RandomSource rng, double dist) {
        int n = (int) ((10 + height * 0.7) * lod);
        for (int i = 0; i < n; i++) {
            double a = rng.nextDouble() * 2 * Math.PI, sp = (0.12 + 0.35 * rng.nextDouble()) * Math.min(1.4, 0.5 + height / 60);
            IslandParticles.steam(level, x + Math.cos(a) * wide, y + 0.8 + rng.nextDouble(), z + Math.sin(a) * wide, Math.cos(a) * sp,
                    0.03 + rng.nextDouble() * 0.06, Math.sin(a) * sp, (0.35f + rng.nextFloat() * 0.35f) * Math.min(1.35f, grow), 45 + rng.nextInt(40), 0.12f, windX, windZ);
        }
        if (dist < 96) {
            for (int i = 0; i < 40 * lod; i++) {
                double a = rng.nextDouble() * 2 * Math.PI;
                level.addAlwaysVisibleParticle(ParticleTypes.SPLASH, true, x + Math.cos(a) * wide * 1.5, y + 0.7, z + Math.sin(a) * wide * 1.5,
                        Math.cos(a) * 0.3, 0.4 + rng.nextDouble() * 0.4, Math.sin(a) * 0.3);
            }
        }
        if (dist < 420) {
            play(level, Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), x, y, z, ModSounds.GEYSER_WATER.get(),
                    (float) (0.55 * (1 - dist / 420) * Math.min(1, height / 35)), 0.55f + rng.nextFloat() * 0.12f);
        }
    }

    /** The steam: a white column off the vent, thicker after a blast, wisps off the hot shore. */
    private static void steam(ClientLevel level, View v, Stage stage, long now, double lod, float grow, double windX, double windZ,
                              RandomSource rng) {
        SeaIslandPacket p = v.p;
        double strong = switch (stage) {
            case SHOAL -> 0.35 * Math.max(0, Math.min(1, (p.crest() + 6) / 6));
            case RING -> (0.6 + 0.4 * Math.min(1, p.crest() / 10)) * Math.min(1.2, 0.45 + 0.55 * p.power());
            case CLOSING -> 0.35 + 0.65 * p.open();
            case LAVA -> 0.12;
            case QUIET -> 0.06;
            default -> 0;
        };
        if (strong <= 0) return;
        double x = v.plan.ventX(0), z = v.plan.ventZ(0), wide = Math.max(2, 0.3 * IslandShape.crater(v.plan, p.crest()));
        // Each blast leaves its cloud behind it; between two the vent only smokes, and the black jets stand in the clear.
        double since = 999;
        if (stage == Stage.SHOAL || stage == Stage.RING || stage == Stage.CLOSING) {
            for (IslandJets.Jet jet : v.jets) if (jet != null && now >= jet.at() + 18) since = Math.min(since, now - jet.at() - 18);
            strong *= 0.35 + 0.95 * Math.exp(-since / 35);
        }
        v.owedSteam += 13 * strong * lod * (0.75 + 0.5 * Math.sin(now * 0.037) * Math.sin(now * 0.011 + 2));
        for (; v.owedSteam >= 1; v.owedSteam--) {
            double a = rng.nextDouble() * 2 * Math.PI, r = Math.sqrt(rng.nextDouble()) * wide, far = rng.nextDouble();
            // Most of it is gone a little way off and some of it goes far: the plume thins out as it leans away.
            int puff = (int) (80 + 60 * rng.nextDouble() + 230 * far * far);
            IslandParticles.steam(level, x + Math.cos(a) * r, p.sea() + 0.2, z + Math.sin(a) * r, gauss(rng) * 0.02,
                    0.16 + rng.nextDouble() * 0.16, gauss(rng) * 0.02, (0.4f + rng.nextFloat() * 0.5f) * Math.min(1.6f, grow), puff,
                    (float) (0.14 * rng.nextDouble()), windX, windZ);
        }
    }
}
