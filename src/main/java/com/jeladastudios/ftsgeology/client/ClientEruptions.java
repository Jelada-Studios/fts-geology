package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.network.EruptionPacket;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * An eruption as the person watching it sees it: the column, the fumaroles and the falling ash,
 * drawn here from the state the volcano's core sends.
 *
 * <h2>Detail where it is seen</h2>
 * The column is sized as it always was - thirty blocks plus twenty a magnitude, leaning downwind the
 * higher it goes - but what fills it depends on the viewer. On the slopes it is dense; from the far
 * ridge it is a silhouette, which is all that distance can show anyway. The player's own particle
 * setting scales everything on top of that, so "minimal" means minimal here too.
 *
 * <p>An explosive eruption also climbs for its first twenty seconds, then spreads a cloud off the top that the wind
 * carries away, seen from over a kilometre off, with lightning in it (the {@code eruptionClouds} client setting). The
 * lava thrown up and the booms are drawn here too: the game holds a far sound back by how far it has to come.</p>
 *
 * <p>Particles are added with force, which skips vanilla's 32-block cut-off: a column meant to be
 * seen from three hundred blocks is useless if it is only drawn from thirty.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientEruptions {

    private ClientEruptions() {}

    /** Two missed heartbeats and the eruption is taken to be over. */
    private static final int GRACE_TICKS = 90;

    private record Active(EruptionPacket state, long expires, long heard, long rumbleFrom) {
        /** Ticks the eruption has gone on, from the last heartbeat and the time since. */
        int age(long now) {
            return state.age() + (int) Math.max(0, now - heard);
        }
    }

    /** How far off an eruption is drawn: the server stops telling at 1024 blocks. */
    private static final double DRAW_RANGE = 1100.0;

    private static final Map<BlockPos, Active> ACTIVE = new HashMap<>();

    /** Whether a small eruption is going off in sight now (for ClientReport). */
    static boolean anyErupting() {
        for (Active a : ACTIVE.values()) {
            if (a.state().phase() == 2) return true;
        }
        return false;
    }
    /** The world the eruptions held were heard in: another one (a portal, a respawn elsewhere) starts with none. */
    private static ClientLevel heardIn;

    /** A pyroclastic flow as the client sees it: the way its front has come, for the cloud rising off its path. */
    private static final class FlowView {
        final ArrayDeque<Vec3> trail = new ArrayDeque<>();
        float width;
        boolean done;
        long expires;
    }

    private static final Map<Integer, FlowView> FLOWS = new HashMap<>();
    /** Points of a flow's path kept for its cloud. */
    private static final int TRAIL = 48;

    /** How thick the ash is in the air round the viewer, 0 to 1, eased towards where it should be. */
    private static double fog;

    public static void update(EruptionPacket p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Active was = ACTIVE.get(p.summit());
        // A new steam blast of a waking volcano: drawn as it is told (the first heard only counts them).
        // (Any change of the count: the core's starts again from nothing when it is loaded anew.)
        if (was != null && (p.phase() == 3 || p.phase() == 1) && p.blasts() != was.state().blasts()) {
            Minecraft mc = Minecraft.getInstance();
            VolcanoSigns.blast(level, p, particleSetting(mc), Math.min(DRAW_RANGE, mc.gameRenderer.getDepthFar()));
        }
        // A burst of an erupting one (EruptionStyle): the same way.
        if (was != null && p.phase() == 2 && p.blasts() != was.state().blasts()) {
            Minecraft mc = Minecraft.getInstance();
            VolcanoSigns.burst(level, p, particleSetting(mc), Math.min(DRAW_RANGE, mc.gameRenderer.getDepthFar()));
        }
        // The first eruption this player's game draws: one line telling where its settings are, once.
        if (p.phase() == 2 && !ClientConfig.ERUPTION_HINT_SHOWN.get()) {
            ClientConfig.ERUPTION_HINT_SHOWN.set(true);
            ClientConfig.SPEC.save();
            Minecraft.getInstance().gui.getChat().addMessage(net.minecraft.network.chat.Component.translatable(
                    "message.fts_geology.eruption_settings_hint").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        // A cloud may come: a volcano waking for a Plinian eruption (the server's scene, drawn whatever the settings),
        // or one erupting with a column whose cloud may be drawn (cloudMayCome). The cloud's noise made now, before it
        // is drawn (ClientCloudNoise).
        if (p.plinian() && p.phase() != 0 || cloudMayCome(level, p)) {
            ClientCloudNoise.prepare();
        }
        if (p.phase() == 0) ACTIVE.remove(p.summit());
        // The core stops beating when its chunk falls out of the range blocks tick in: the eruption it told of goes on.
        else {
            // When its rumbling was first heard, kept while it rumbles (the packet tells only that it does).
            long now = level.getGameTime();
            long rumbleFrom = p.phase() != 1 ? 0 : was != null && was.state().phase() == 1 ? was.rumbleFrom() : now;
            ACTIVE.put(p.summit(), new Active(p, now + Math.max(GRACE_TICKS, p.left()), now, rumbleFrom));
        }
    }

    /**
     * A volcano waking for a great Plinian eruption, as PrecursorPlume draws the steam and ash over it: its summit, the
     * wind over it, and how far its waking has gone on the unrest's scale (PrecursorSchedule.strato).
     */
    record Waking(BlockPos summit, float windX, float windZ, double progress) {}

    /**
     * The volcanoes heard waking for a Plinian eruption now, restless or rumbling: the ones the server's heartbeat
     * tells of (within 1024 blocks), kept as long as the others are and dropped as their eruption begins.
     */
    static java.util.List<Waking> plinianWakings(long now) {
        java.util.List<Waking> out = new java.util.ArrayList<>(2);
        for (Active a : ACTIVE.values()) {
            EruptionPacket p = a.state();
            if (!p.plinian() || (p.phase() != 3 && p.phase() != 1) || now > a.expires()) continue;
            double rumbled = p.phase() == 1 ? (now - a.rumbleFrom()) / (double) rumbleTicks() : 0;
            double progress = com.jeladastudios.ftsgeology.volcano.preview.PrecursorSchedule.strato(p.phase(), p.unrest(), rumbled);
            if (progress >= 0) out.add(new Waking(p.summit(), p.windX(), p.windZ(), progress));
        }
        return out;
    }

    /** How long a volcano rumbles before it erupts, ticks: the server's setting, which it sends its players. */
    private static int rumbleTicks() {
        try {
            return Math.max(20, com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANO_RUMBLE_TICKS.get());
        } catch (RuntimeException notLoaded) {
            return 600;
        }
    }

    /**
     * A distance as the detail by distance is chosen for it (eruptionDetailDistance): the blocks themselves at the
     * setting's 1, twice as many at a half, so everything thins out at half the way.
     */
    static double near(double dist) {
        return dist / ClientConfig.ERUPTION_DETAIL_DISTANCE.get();
    }

    /** The player's particle setting as a share of the full show. */
    static double particleSetting(Minecraft mc) {
        return switch (mc.options.particles().get()) {
            case ALL -> 1.0;
            case DECREASED -> 0.45;
            case MINIMAL -> 0.15;
        };
    }

    public static void flow(com.jeladastudios.ftsgeology.network.FlowPacket p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        FlowView v = FLOWS.computeIfAbsent(p.id(), k -> new FlowView());
        Vec3 at = new Vec3(p.x(), p.y(), p.z());
        if (v.trail.isEmpty() || v.trail.peekLast().distanceToSqr(at) > 0.25) {
            v.trail.addLast(at);
            while (v.trail.size() > TRAIL) v.trail.removeFirst();
        }
        v.width = p.width();
        v.done = p.done();
        // A stopped flow's cloud goes on rising and drifting off for a while.
        v.expires = level.getGameTime() + (p.done() ? 160 : 40);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE.clear();   // nothing carries over into the next world
            FLOWS.clear();
            VolcanoSigns.clear();
            heardIn = null;
            fog = 0;
            com.jeladastudios.ftsgeology.compat.dh.DhAshFog.update(0.0);
            return;
        }
        // Nor into another dimension: the eruptions are kept by their place alone, and one in the overworld was drawn
        // on at the same place in the Nether.
        if (level != heardIn) {
            ACTIVE.clear();
            FLOWS.clear();
            VolcanoSigns.clear();
            heardIn = level;
        }
        // The eruptions' settings, by their own key (ClientSetup.ERUPTION_SETTINGS; unbound until the player binds it).
        while (ClientSetup.ERUPTION_SETTINGS.consumeClick()) {
            if (mc.screen == null) mc.setScreen(ClientConfigScreen.eruptions(null));
        }
        if (mc.isPaused()) return;
        VolcanoSigns.tick(level);
        if (ACTIVE.isEmpty() && FLOWS.isEmpty()) {
            fog = Math.max(0.0, fog - 0.015);
            com.jeladastudios.ftsgeology.compat.dh.DhAshFog.update(fog);
            return;
        }
        long now = level.getGameTime();
        ACTIVE.values().removeIf(a -> now > a.expires());
        FLOWS.values().removeIf(v -> now > v.expires);
        double setting = particleSetting(mc);
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        // Past the far plane nothing is drawn, whatever the fog does.
        double drawn = Math.min(DRAW_RANGE, mc.gameRenderer.getDepthFar());
        // Several eruptions at once share the big puffs: each is many screens of overdraw.
        double share = 1.0 / Math.max(1, ACTIVE.size());
        nameSummit(level, eye, now, drawn);
        // While a volcano only wakes no bomb flies to keep the ground's skyline read (ClientCalderaGround.tick): the
        // smoke's sight test (VolcanoSigns.clearOver) wants it up to date as the viewer moves.
        for (Active a : ACTIVE.values()) {
            int ph = a.state().phase();
            if (ph == 3 || ph == 1) {
                ClientCalderaGround.tick(level, PuffLayer.sightEye(eye, now), now);
                break;
            }
        }
        for (Active a : ACTIVE.values()) emit(level, a.state(), a.age(now), eye, setting, share, drawn, level.random);
        for (FlowView v : FLOWS.values()) emitFlow(level, v, eye, setting, level.random);
        double target = ashInAir(eye);
        fog += (target - fog) * (target > fog ? 0.03 : 0.015);
        // Distant Horizons turns the game fog off unless told otherwise.
        com.jeladastudios.ftsgeology.compat.dh.DhAshFog.update(fog);
    }

    /** How high an eruption's column stands when it has climbed, blocks over its crater: its size's and its style's. */
    private static double columnFull(ClientLevel level, EruptionPacket p) {
        return Math.min(30 + p.magnitude() * 20, level.getMaxBuildHeight() - (p.summit().getY() + 1.0) - 2) * p.eruptionStyle().column;
    }

    /** How far off a summit's eruption is still drawn with the cloud, as a share of how far the cloud itself is seen. */
    private static final double SUMMIT_NEAR = 0.9;
    /** From what share of the particles' reach the cloud takes over an eruption drawn with particles. */
    static final double FAR_HANDOVER = 0.85;

    /**
     * From what share of the particles' reach the cloud's noise is made for an eruption drawn with particles: somewhat
     * short of where the cloud takes over ({@link #FAR_HANDOVER}), so a viewer going away from it finds the noise made.
     */
    private static final double NOISE_HANDOVER = 0.7;

    /**
     * Whether this eruption's column may be drawn with the cloud, so that the cloud's noise is wanted: as
     * {@link #nameSummit} picks them, with eruptionClouds on and a column to draw, near only with smallEruptionClouds
     * on, and otherwise only where the far plane cuts the particles short and the viewer stands near where the cloud
     * takes over. Where it never can (the particles reach as far as the cloud would be drawn), none is made: a cloud
     * that does come later asks for the noise itself, in haste.
     */
    private static boolean cloudMayCome(ClientLevel level, EruptionPacket p) {
        if (p.phase() != 2 || !ClientConfig.ERUPTION_CLOUDS.get()
                || p.eruptionStyle() == com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN) return false;
        if (columnFull(level, p) < com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.SUMMIT_LEAST) return false;
        if (ClientConfig.SMALL_ERUPTION_CLOUDS.get()) return true;
        Minecraft mc = Minecraft.getInstance();
        double drawn = Math.min(DRAW_RANGE, mc.gameRenderer.getDepthFar());
        if (drawn >= DRAW_RANGE) return false;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double d = Math.hypot(eye.x - (p.summit().getX() + 0.5), eye.z - (p.summit().getZ() + 0.5));
        return d >= drawn * NOISE_HANDOVER;
    }

    /**
     * The eruptions drawn with the big eruptions' cloud (ClientCalderaPreview.showSummit): the two nearest that are
     * erupting with a column of ash, a Vulcanian or a Strombolian vent's, near enough for the cloud to be seen. The
     * others, and all of them with eruptionClouds off, keep their puffs.
     */
    private static void nameSummit(ClientLevel level, Vec3 eye, long now, double drawn) {
        if (!ClientConfig.ERUPTION_CLOUDS.get()) return;
        // Near, only where the player has asked for it (smallEruptionClouds): particles are what most machines draw
        // faster. Far, past where particles are drawn at all, the cloud draws it whatever that setting: the game draws
        // nothing past its far plane, which on a server is the server's view distance (eight chunks: 512 blocks), and a
        // small volcano erupting half a kilometre off was gone.
        boolean always = ClientConfig.SMALL_ERUPTION_CLOUDS.get();
        // The two nearest of those that have a column to draw (ClientCalderaPreview.SUMMITS).
        Active best = null, next = null;
        double nearest = Double.MAX_VALUE, second = Double.MAX_VALUE;
        for (Active a : ACTIVE.values()) {
            EruptionPacket p = a.state();
            if (p.phase() != 2 || p.eruptionStyle() == com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN) continue;
            double full = columnFull(level, p);
            if (full < com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.SUMMIT_LEAST) continue;
            double d = Math.hypot(eye.x - (p.summit().getX() + 0.5), eye.z - (p.summit().getZ() + 0.5));
            if (d > com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.summit(full).sight() * SUMMIT_NEAR) continue;
            // Only where the far plane cuts the particles short of their own reach (a server's view distance).
            if (!always && (drawn >= DRAW_RANGE || d < drawn * FAR_HANDOVER)) continue;
            if (d < nearest) {
                second = nearest;
                next = best;
                nearest = d;
                best = a;
            } else if (d < second) {
                second = d;
                next = a;
            }
        }
        for (Active a : new Active[]{best, next}) {
            if (a == null) continue;
            EruptionPacket p = a.state();
            ClientCalderaPreview.showSummit(level, p.summit().above(), a.age(now), p.windX(), p.windZ(), columnFull(level, p));
        }
    }

    /**
     * How thick the ash is where the viewer stands: in an eruption's downwind lobe, heaviest near the mountain, and
     * thickest of all in a pyroclastic flow's cloud.
     */
    private static double ashInAir(Vec3 eye) {
        double most = 0.0;
        for (Active a : ACTIVE.values()) {
            EruptionPacket p = a.state();
            if (p.phase() != 2 || !p.ashfall()) continue;
            double sx = p.summit().getX() + 0.5, sz = p.summit().getZ() + 0.5;
            double dist = Math.hypot(eye.x - sx, eye.z - sz);
            double reach = EruptionPacket.ashReach(p.magnitude()), haze = EruptionPacket.ashHaze(p.magnitude());
            if (dist > haze) continue;
            double align = dist < 1 ? 1.0 : ((eye.x - sx) / dist) * p.windX() + ((eye.z - sz) / dist) * p.windZ();
            double lobe = 0.15 + 0.85 * Math.pow((align + 1.0) * 0.5, 2.2);
            double thick = dist < reach ? 0.35 + 0.65 * (1.0 - dist / reach) : 0.35 * tail(dist, reach, haze);
            // As thick as its style throws ash: a lava fountain's air stays all but clear.
            most = Math.max(most, Math.min(1.0, 1.1 * lobe * thick) * Math.min(1.0, p.eruptionStyle().ash));
        }
        for (FlowView v : FLOWS.values()) {
            int i = 0;
            for (Vec3 p : v.trail) {
                if (i++ % 3 != 0 && p != v.trail.peekLast()) continue;
                double d = Math.sqrt(p.distanceToSqr(eye));
                double inside = 1.0 - (d - v.width - 4) / 10.0;
                if (inside > 0) most = Math.max(most, Math.min(1.0, inside) * (v.done ? 0.7 : 1.0));
            }
        }
        return most;
    }

    /** From 1 at {@code reach} down to 0 at {@code haze}, falling away fast at first. */
    private static double tail(double dist, double reach, double haze) {
        double left = 1.0 - (dist - reach) / (haze - reach);
        return left * left;
    }

    /**
     * A pyroclastic flow: a dark, ground-hugging avalanche at its front, and pale ash boiling up off the whole of the way
     * it has come, as the hot cloud lifts off it.
     */
    private static void emitFlow(ClientLevel level, FlowView v, Vec3 eye, double setting, RandomSource rng) {
        if (v.trail.isEmpty()) return;
        Vec3 front = v.trail.peekLast();
        double dist = Math.hypot(eye.x - front.x, eye.z - front.z);
        if (dist > 640) return;
        double near = near(dist);
        double lod = setting * (near < 96 ? 1.0 : near < 256 ? 0.55 : 0.3);
        double w = v.width;
        if (!v.done) {
            Vec3 back = v.trail.size() > 2 ? (Vec3) v.trail.toArray()[v.trail.size() - 3] : front;
            double hx = front.x - back.x, hz = front.z - back.z, h = Math.max(0.01, Math.hypot(hx, hz));
            hx /= h;
            hz /= h;
            spawn(level, ModParticles.VOLCANIC_SMOKE.get(), 3.0 * lod, front.x, front.y + 0.8, front.z, w * 0.5, 0.6, rng,
                    hx * 0.18, 0.03, hz * 0.18);
            spawn(level, ModParticles.ASH_CLOUD.get(), 3.5 * lod, front.x, front.y + 2.5, front.z, w * 0.6, 1.2, rng,
                    hx * 0.12, 0.05, hz * 0.12);
        }
        int i = 0;
        for (java.util.Iterator<Vec3> it = v.trail.descendingIterator(); it.hasNext(); i++) {
            Vec3 p = it.next();
            if (i % 4 != 0) continue;
            double rise = 2.5 + i * 0.25;
            spawn(level, ModParticles.ASH_CLOUD.get(), (v.done ? 0.35 : 0.5) * lod, p.x, p.y + rise, p.z, w * 0.7,
                    1.5, rng, 0.0, 0.07, 0.0);
        }
    }

    /** Whether nothing is closing the view in, so that what stands over the fog may show: no ash here, nothing in the eyes. */
    public static boolean clearAir() {
        Minecraft mc = Minecraft.getInstance();
        if (fog >= 0.02 || mc.gameRenderer.getMainCamera().getFluidInCamera() != FogType.NONE) return false;
        return !(mc.player != null && (mc.player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
                || mc.player.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS)));
    }

    /** Ash in the air closes the view in and greys it: what standing under an eruption's fallout looks like. */
    // Seen though another of the mod's fogs has cancelled it (each scales the fog it finds), so none hides the rest.
    @SubscribeEvent(receiveCanceled = true)
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (fog < 0.01 || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        float far = event.getFarPlaneDistance();
        // Never further than the fog it is handed (another of the mod's fogs may have closed it in already).
        float thick = Math.min(far, Math.max(12.0f, far * 0.08f));
        float end = Mth.lerp((float) fog, far, thick);
        event.setFarPlaneDistance(end);
        event.setNearPlaneDistance(Mth.lerp((float) fog, event.getNearPlaneDistance(), 0.0f));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (fog < 0.01) return;
        float k = (float) fog * 0.85f;
        event.setRed(Mth.lerp(k, event.getRed(), 0.42f));
        event.setGreen(Mth.lerp(k, event.getGreen(), 0.40f));
        event.setBlue(Mth.lerp(k, event.getBlue(), 0.37f));
    }

    private static void emit(ClientLevel level, EruptionPacket p, int age, Vec3 eye, double setting, double share, double drawn, RandomSource rng) {
        double sx = p.summit().getX() + 0.5, sy = p.summit().getY() + 1.0, sz = p.summit().getZ() + 0.5;
        double dist = Math.hypot(eye.x - sx, eye.z - sz);
        if (dist > drawn) return;
        double near = near(dist);
        double lod = setting * (near < 96 ? 1.0 : near < 256 ? 0.55 : 0.3);
        double wx = p.windX(), wz = p.windZ();
        com.jeladastudios.ftsgeology.volcano.EruptionStyle style = p.eruptionStyle();

        if (p.phase() == 3) {
            // Restless: a plume off the crater, and the fumaroles smoking harder than they do asleep; both grow as it
            // wakes, and ash puffs from the crater now and then (VolcanoSigns). Before a Plinian eruption the
            // fumaroles fall quiet at the very end, as the vent seals.
            double u = p.unrest();
            double surge = (1 + 3 * u) * (p.plinian() && u > 0.8 ? 0.3 : 1);
            if (near < 256) wisps(level, p, 1.2 * surge * lod, (float) (0.5 * u), rng);
            // The crater's own smoke and ash from where the vent's air is in sight: not on the rim in front of it.
            double clear = VolcanoSigns.clearOver(level, sx, sy, sz);
            if (clear < 0) return;
            spawn(level, ModParticles.VOLCANIC_SMOKE.get(), 1.2 * (1 + 2 * u) * lod, sx, sy + 1.5 + clear, sz, 0.8 + u, 0.5, rng,
                    wx * 0.02, 0.08 + 0.06 * u, wz * 0.02);
            // A shield's waking shows no ash: its magma lets its gas go quietly.
            if (style != com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN) VolcanoSigns.ashPuffs(level, p, sx, sy + clear, sz, lod, setting, rng);
            return;
        }
        if (p.phase() == 1) {
            // Rumbling: a dark throat and no column yet, the waking's last signs at their height (never less than its
            // last restless second): fumaroles hard at it (quiet before a Plinian eruption), ash puffing.
            if (near < 256) wisps(level, p, 1.2 * (p.plinian() ? 0.3 : 4) * lod, 0.8f, rng);
            double clear = VolcanoSigns.clearOver(level, sx, sy, sz);
            if (clear < 0) return;
            spawn(level, ModParticles.VOLCANIC_SMOKE.get(), 3.6 * lod, sx, sy + 1.5 + clear, sz, 1.8, 0.5, rng, wx * 0.02, 0.14, wz * 0.02);
            if (style != com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN) VolcanoSigns.ashPuffs(level, p, sx, sy + clear, sz, lod, setting, rng);
            return;
        }

        // Only a Vulcanian eruption's column billows into cloud; a fountain's and a Strombolian's is a thin plume.
        boolean clouds = style == com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN && ClientConfig.ERUPTION_CLOUDS.get();
        // From far off small puffs are specks: big ones hold the shape instead, where the shaded cloud draws the rest
        // (smallEruptionClouds). Drawn with particles (the default), the column keeps its own puffs at any distance:
        // the big ones alone left a short stub of a column under a lone puff.
        boolean big = clouds && ClientConfig.SMALL_ERUPTION_CLOUDS.get() && dist > 256;
        // Drawn with the cloud (the nearest one): its column, its cap and its strokes are the cloud's own, and only
        // the thunder and the flash of a stroke are still made here.
        boolean shaded = ClientCalderaPreview.drawsSummit(p.summit().above(), level.getGameTime());
        // The throat, black and dense, so the column grows out of something already thick; thin over a lava fountain.
        // Not under the cloud's column: its black puffs stood mixed in the cloud's pale foot.
        if (!big && !shaded) spawn(level, ModParticles.VOLCANIC_SMOKE.get(), 6 * lod * Math.max(0.25, style.ash), sx, sy + 2.5, sz, 1.6, 1.2, rng, wx * 0.03, 0.22, wz * 0.03);

        // Between its blasts a Vulcanian vent still booms; the others are heard at their bursts, a fountain as a roar.
        if (style == com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN) boom(level, p, sx, sy, sz, dist, rng);
        if (near < 400) fountain(level, p, style, sx, sy, sz, lod, rng);

        // It takes the column some twenty seconds to climb; how high is its style's.
        double full = columnFull(level, p);
        double climbed = Math.min(1.0, 0.2 + 0.8 * age / COLUMN_CLIMB);
        int height = (int) (full * climbed);
        if (clouds && height >= 40 && climbed > 0.6) {
            if (!shaded) cloud(level, height, climbed, sx, sy, sz, wx, wz, setting * share, rng);
            if (age > COLUMN_CLIMB / 2 && rng.nextInt(BOLT_EVERY) == 0) bolt(level, height, sx, sy, sz, wx, wz, dist, rng, !shaded);
        }
        if (height >= 12 && !shaded) {
            int segments = 6;
            for (int i = 0; i < segments; i++) {
                double t = (i + 0.5) / segments;
                double lean = t * t * height * LEAN;
                double spread = 1.0 + t * height * 0.10;
                boolean upper = t > 0.45;
                double drift = (0.04 + 0.12 * t) * DRIFT;
                if (!big) spawn(level, upper ? ModParticles.ASH_CLOUD.get() : ModParticles.VOLCANIC_SMOKE.get(),
                        (upper ? 1.2 : 1.6) * lod,
                        sx + wx * lean, sy + t * height, sz + wz * lean, spread, height / (double) segments * 0.4,
                        rng, wx * drift, 0.02, wz * drift);
                if (clouds) {
                    spawn(level, ModParticles.VOLCANIC_PLUME.get(), 1.0 * setting * share, sx + wx * lean, sy + t * height, sz + wz * lean,
                            spread * 0.6, height / (double) segments * 0.4, rng, wx * drift, 0.01, wz * drift);
                }
            }
        }

        // The flank vents while it erupts: the same fine wisps as before it (wisps), thick and dark with ash; the big
        // puffs they had here stood out coarse on a large mountain, where the vents are many and seen from near.
        if (near < 256) wisps(level, p, 2.4 * lod, 0.9f, rng);

        if (p.ashfall()) {
            // Ash in the air around the viewer, heaviest in the downwind lobe the deposit follows.
            double reach = EruptionPacket.ashReach(p.magnitude()), haze = EruptionPacket.ashHaze(p.magnitude());
            if (dist <= haze) {
                double align = dist < 1 ? 1.0 : ((eye.x - sx) / dist) * wx + ((eye.z - sz) / dist) * wz;
                double far = dist < reach ? 1.0 : tail(dist, reach, haze);
                spawn(level, ModParticles.ASH_FLAKE.get(), 3.0 * style.ash * setting * far * (0.25 + 0.75 * (align + 1.0) * 0.5),
                        eye.x, eye.y + 9, eye.z, 12.0, 5.0, rng, wx * 0.05, -0.03, wz * 0.05);
            }
        }
    }

    /** The fastest a lava spatter is thrown up, blocks a tick: one thrown faster is still climbing when it goes out. */
    static final double SPATTER_FASTEST = 1.7;

    /** The ticks a column takes to reach its height. */
    private static final int COLUMN_CLIMB = 400;
    /** About how many ticks between strokes of lightning in a column. */
    private static final int BOLT_EVERY = 50;
    /** How far from the crater a stroke in its column still lights the land round the viewer, blocks. */
    private static final double BOLT_LIGHTS = 480;

    /**
     * How far the wind leans a small eruption's column at its top, as a share of its height, and how many times as
     * fast as it used to its smoke and its cloud drift off downwind: the column leaned 0.45 of its height and its smoke
     * went out some forty blocks from it, a neat puff over the crater; it now trails well away from the mountain.
     */
    private static final double LEAN = 0.65, DRIFT = 1.7;

    /** The crater going off, heard long after it is seen by anyone far away: the game holds a sound back by distance. */
    private static void boom(ClientLevel level, EruptionPacket p, double sx, double sy, double sz, double dist, RandomSource rng) {
        if (level.getGameTime() % 30L != 0L) return;
        // The second boom of each two is lost in the distance.
        if (dist > 128 && (level.getGameTime() % 60L != 0L || rng.nextInt(3) == 0)) return;
        // A volume over one only widens the reach, sixteen blocks for each.
        float reach = p.explosive() ? 512.0f : 192.0f;
        level.playLocalSound(sx, sy, sz, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS,
                reach / 16.0f, 0.45f + rng.nextFloat() * 0.1f, true);
    }

    /**
     * Lava thrown up out of the crater, the higher the bigger the mountain: by its style a standing fountain many times
     * as high and as thick (a shield's), a low spray between bursts (a Strombolian cone's), or a little at the foot of
     * an ash column (a Vulcanian vent's).
     */
    private static void fountain(ClientLevel level, EruptionPacket p, com.jeladastudios.ftsgeology.volcano.EruptionStyle style,
                                 double sx, double sy, double sz, double lod, RandomSource rng) {
        boolean standing = style == com.jeladastudios.ftsgeology.volcano.EruptionStyle.HAWAIIAN;
        // No faster than a spatter comes back down within its life, or the fountain's top is a ceiling it blinks out at.
        double up = Math.min(SPATTER_FASTEST, ((standing ? 0.6 : 0.9) + Math.min(0.5, p.magnitude() * 0.02)) * style.fountain);
        double wide = standing ? 0.05 : 0.09;
        double thick = 8 * lod * (standing ? 3.0 : style.fountain);
        int n = (int) thick + (rng.nextDouble() < thick - (int) thick ? 1 : 0);
        // A standing fountain roars: the low rush of it, now and then, for those near.
        if (standing && level.getGameTime() % 50L == 0L) {
            level.playLocalSound(sx, sy, sz, net.minecraft.sounds.SoundEvents.LAVA_AMBIENT, net.minecraft.sounds.SoundSource.BLOCKS,
                    8.0f, 0.5f + rng.nextFloat() * 0.2f, true);
        }
        for (int i = 0; i < n; i++) {
            level.addParticle(ModParticles.LAVA_SPATTER.get(), true, sx + rng.nextGaussian() * 0.8, sy + rng.nextDouble(),
                    sz + rng.nextGaussian() * 0.8, rng.nextGaussian() * wide, up * (0.45 + rng.nextDouble() * 0.55),
                    rng.nextGaussian() * wide);
        }
    }

    /** The cloud off the top of the column, spreading all round it and carried off downwind. */
    private static void cloud(ClientLevel level, int height, double climbed, double sx, double sy, double sz, double wx, double wz,
                              double setting, RandomSource rng) {
        double tx = sx + wx * height * LEAN, ty = sy + height, tz = sz + wz * height * LEAN;
        double out = 0.15 + height * 0.0012;
        double expected = 2.5 * setting * climbed;
        int n = (int) expected + (rng.nextDouble() < expected - (int) expected ? 1 : 0);
        for (int i = 0; i < n; i++) {
            double a = rng.nextDouble() * Math.PI * 2, o = out * Math.sqrt(rng.nextDouble());
            level.addParticle(ModParticles.VOLCANIC_PLUME.get(), true, tx + rng.nextGaussian() * height * 0.06,
                    ty + rng.nextGaussian() * height * 0.02, tz + rng.nextGaussian() * height * 0.06,
                    Math.cos(a) * o + wx * 0.25 * DRIFT, -0.004, Math.sin(a) * o + wz * 0.25 * DRIFT);
        }
    }

    /**
     * A stroke of lightning in the column, as ash grains charge by rubbing together: a jagged line of bright points through
     * the upper part of it, sized so that they join up from where they are watched.
     */
    private static void bolt(ClientLevel level, int height, double sx, double sy, double sz, double wx, double wz, double dist,
                             RandomSource rng, boolean drawn) {
        double t = 0.35 + rng.nextDouble() * 0.5;
        double spread = 1.0 + t * height * 0.10;
        double x = sx + wx * t * t * height * LEAN + rng.nextGaussian() * spread, y = sy + t * height,
                z = sz + wz * t * t * height * LEAN + rng.nextGaussian() * spread;
        double topX = x, topY = y, topZ = z;
        double a = rng.nextDouble() * Math.PI * 2;
        double step = Math.max(1.5, dist * 0.012), size = step * 0.6;
        // As long as a good part of the column, however far off it is watched from.
        int points = (int) Mth.clamp(height * (0.15 + rng.nextDouble() * 0.2) / step, 5, 30);
        for (int i = 0; i < points; i++) {
            if (drawn) level.addParticle(ModParticles.COLUMN_BOLT.get(), true, x, y, z, size, 0, 0);
            if (rng.nextInt(4) == 0) a += (rng.nextBoolean() ? 1 : -1) * 0.9;
            x += Math.cos(a) * step;
            z += Math.sin(a) * step;
            y -= step * (0.2 + rng.nextDouble() * 0.8);
        }
        // Its thunder, heard as far as the column is seen, from the middle of the stroke and by how far off that is
        // (ThunderVoice): a crack and a bright peal for those near, a lower and softer roll the farther, late by the
        // time sound takes. It was the game's thunder put at the stroke with a reach to match, which is played at
        // full loudness wherever it is heard, and held back by the game's own rule, forty blocks a second: a roll
        // from a kilometre off came twenty-five seconds late.
        float strength = 0.55f + 0.45f * rng.nextFloat();
        ThunderVoice.strike((topX + x) * 0.5, (topY + y) * 0.5, (topZ + z) * 0.5, strength, strength >= 0.9f, DRAW_RANGE);
        // Its light: for one near enough the sky and the land flash as under a thunderstorm's stroke (the game's own
        // flash, which the player's "hide lightning flashes" setting turns off). The stroke was a line of bright
        // points that lit nothing.
        if (dist < BOLT_LIGHTS && !net.minecraft.client.Minecraft.getInstance().options.hideLightningFlash().get()) {
            level.setSkyFlashTime(2);
        }
    }

    /** {@code expected} particles on average - fractions carry over as a chance of one more. */
    /** Wisps a fumarole makes for each puff of smoke it used to: finer, so more of them, and no more than this a tick. */
    private static final double WISPS_FOR_A_PUFF = 2.2, MOST_WISPS = 8;

    /**
     * The fumaroles' steam before the mountain erupts: threads of small pale wisps off each vent (VolcanicParticles.Wisp),
     * leaning with the wind. {@code puffs}: how many of the old coarse puffs a vent made a tick; {@code dark}: how grey.
     */
    private static void wisps(ClientLevel level, EruptionPacket p, double puffs, float dark, RandomSource rng) {
        double expected = Math.min(MOST_WISPS, puffs * WISPS_FOR_A_PUFF);
        double wx = p.windX(), wz = p.windZ();
        for (long f : p.fumaroles()) {
            BlockPos v = BlockPos.of(f);
            int n = (int) expected;
            if (rng.nextDouble() < expected - n) n++;
            for (int i = 0; i < n; i++) {
                com.jeladastudios.ftsgeology.client.particle.VolcanicParticles.wisp(level,
                        v.getX() + 0.5 + rng.nextGaussian() * 0.14, v.getY() + 2.1 + rng.nextDouble() * 0.3,
                        v.getZ() + 0.5 + rng.nextGaussian() * 0.14,
                        wx * 0.025 + rng.nextGaussian() * 0.012, 0.13 + rng.nextDouble() * 0.1,
                        wz * 0.025 + rng.nextGaussian() * 0.012, dark);
            }
        }
    }

    private static void spawn(ClientLevel level, ParticleOptions type, double expected,
                              double x, double y, double z, double spreadXZ, double spreadY,
                              RandomSource rng, double vx, double vy, double vz) {
        int n = (int) expected;
        if (rng.nextDouble() < expected - n) n++;
        for (int i = 0; i < n; i++) {
            level.addParticle(type, true,
                    x + rng.nextGaussian() * spreadXZ, y + rng.nextGaussian() * spreadY, z + rng.nextGaussian() * spreadXZ,
                    vx + rng.nextGaussian() * 0.01, vy + rng.nextGaussian() * 0.01, vz + rng.nextGaussian() * 0.01);
        }
    }
}
