package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.PuffLayer.Puff;
import com.jeladastudios.ftsgeology.network.VolcanoBombPacket;
import com.jeladastudios.ftsgeology.volcano.BombFlight;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;

/**
 * The small eruptions' bombs as the viewer sees them: the glow of each and its trail of smoke, and the dust where it
 * comes down, hidden behind whatever ground stands in front of them.
 *
 * <p>The trail was the server's particles, forced out to every player within some hundreds of blocks. A particle is
 * hidden only by the terrain the game itself has drawn, so Distant Horizons' far hills and the hills past the chunks a
 * player holds hid none of it: at night the glowing trails were drawn in front of the nearer hill they were behind, and
 * the mountain's distance read wrong. Now the server tells of each bomb as it is thrown and as it ends
 * (VolcanoBombPacket), and the bomb is flown here: where the game tracks its falling block, by the block itself; where
 * it does not (past some hundred and sixty blocks), by the block's own flight (BombFlight) from the throw it was told.
 * One told of and never ended is let go {@link #OVERDUE} ticks after it was due down.</p>
 *
 * <p>The puffs are laid and drawn as the caldera preview's bombs' are (PuffLayer, ClientCalderaBombs): a hot head
 * that glows, one or two puffs a tick off its back that start orange and turn to grey smoke as they swell from about a
 * third of a block to a block and a half, and where it comes down a ring of dust and a little standing smoke, only
 * for a bomb seen coming down. Each bomb's line from the eye is tested every other tick against the ground
 * (ClientCalderaGround: the blocks round the eye, the loaded chunks, the summit's ground the server sent as the
 * eruption began), each puff's now and again ({@link #SIGHT_TESTS} a tick), and a puff fades in and out as its line
 * clears or closes; a trail laid while its bomb was hidden shows once the bomb has been seen, never brighter than
 * that. Without a shader pack the puffs' own shader hides them behind Distant Horizons' far terrain too.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientVolcanoBombs {

    /** At most this many puffs at once; the trails leave {@link #LANDING_ROOM} of them to the landings' dust. */
    private static final int MOST = 3_000, LANDING_ROOM = 400;
    /** Puffs whose line of sight is tested again in a tick, at most. */
    private static final int SIGHT_TESTS = 120;
    /** At most this many bombs are flown at once: a burst throws twenty-five at the most. */
    private static final int MOST_FLIGHTS = 256;
    /** Bombs farther off than this lay no trail and throw up no dust, blocks: past where the server tells of them. */
    private static final double SIGHT = 640;
    /** Ticks past when a bomb was due down, with no word of its end, that it is let go. */
    private static final int OVERDUE = 40;
    /** How long after a bomb was last seen its landing still throws up the dust that is seen, ticks. */
    private static final int RECENT = 40;

    private static final PuffLayer LAYER = new PuffLayer(MOST);
    private static final Int2ObjectOpenHashMap<Flight> FLIGHTS = new Int2ObjectOpenHashMap<>();
    /** The level the bombs flown are in: another (a world left, another dimension) has none of them. */
    private static ClientLevel flightsLevel;
    /** Where the puffs' sight tests go on from next tick. */
    private static int sightCursor;

    /** One bomb in the air. */
    private static final class Flight {
        final int id;
        /** Its flight from what was last known of it, where the game does not track its block. */
        BombFlight path;
        final double landY;
        /** Ticks it was expected to fly, from when it was told of. */
        final int expected;
        /** How big its smoke is, of the usual; and whether its eruption goes off as a cannon (Vulcanian). */
        final float scale;
        final boolean cannon;
        int age;
        /** Where it is this tick and where it was the last, and what it carries. */
        double x, y, z, lastX, lastY, lastZ, vx, vy, vz;
        /** Flown down to the ground it was told of, waiting for its end. */
        boolean down;
        /** Followed by the game's own block last tick. */
        boolean tracked;
        /** How much of it is in sight, faded over ticks; NaN before it is first tested. */
        float sight = Float.NaN;
        /** Its best sight so far, which its puffs are capped at. */
        final float[] best = {0};
        /** The game tick it was last well in sight. */
        long seenAt = Long.MIN_VALUE / 2;

        Flight(VolcanoBombPacket p) {
            id = p.entityId();
            path = new BombFlight(p.x(), p.y(), p.z(), p.vx(), p.vy(), p.vz());
            landY = p.landY();
            expected = p.ticks();
            scale = 0.8f + Math.min(30, p.size()) / 40f;
            cannon = p.style() == (byte) com.jeladastudios.ftsgeology.volcano.EruptionStyle.VULCANIAN.ordinal();
            x = lastX = p.x();
            y = lastY = p.y();
            z = lastZ = p.z();
            vx = p.vx();
            vy = p.vy();
            vz = p.vz();
        }
    }

    private ClientVolcanoBombs() {}

    /** Forgets every bomb and puff: the player left, or went to another world. */
    static void clear() {
        FLIGHTS.clear();
        LAYER.puffs.clear();
        flightsLevel = null;
        sightCursor = 0;
    }

    /** A bomb thrown, or one in the air told to a player come near; or one come down, sunk or gone. */
    public static void receive(VolcanoBombPacket packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level != flightsLevel) {
            clear();
            flightsLevel = level;
        }
        if (packet.isLaunch()) {
            Flight was = FLIGHTS.get(packet.entityId());
            if (was == null && FLIGHTS.size() >= MOST_FLIGHTS) return;
            Flight f = new Flight(packet);
            if (was != null) {
                // Told again (come back near): what was seen of it is kept.
                f.sight = was.sight;
                f.best[0] = was.best[0];
                f.seenAt = was.seenAt;
            }
            FLIGHTS.put(packet.entityId(), f);
            return;
        }
        Flight f = FLIGHTS.remove(packet.entityId());
        if (f == null || packet.kind() == VolcanoBombPacket.LOST) return;
        Vec3 eye = PuffLayer.sightEye(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), level.getGameTime());
        ClientCalderaGround.tick(level, eye, level.getGameTime());
        if (packet.kind() == VolcanoBombPacket.LANDED) landed(level, f, packet.x(), packet.y(), packet.z(), eye);
        else sank(level, f, packet.x(), packet.y(), packet.z(), eye);
    }

    /**
     * How much of a point is in sight from the viewer, 0 to 1, against the same ground the bombs are tested against:
     * for a burst's spray of lava at the vent (VolcanoSigns.burst), drawn as the game's particles and hidden by nothing
     * the game did not draw.
     */
    static float inSight(ClientLevel level, double x, double y, double z, double radius) {
        Vec3 eye = PuffLayer.sightEye(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), level.getGameTime());
        ClientCalderaGround.tick(level, eye, level.getGameTime());
        return ClientCalderaGround.sight(level, eye, x, y, z, radius);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) return;
        if (level != flightsLevel) {
            if (flightsLevel != null) clear();
            return;
        }
        if (FLIGHTS.isEmpty() && LAYER.puffs.isEmpty()) return;
        long now = level.getGameTime();
        Vec3 eye = PuffLayer.sightEye(mc.gameRenderer.getMainCamera().getPosition(), now);
        ClientCalderaGround.tick(level, eye, now);
        LAYER.step();
        testPuffs(level, eye);
        RandomSource rng = level.getRandom();
        double setting = ClientEruptions.particleSetting(mc);
        for (Iterator<Flight> it = FLIGHTS.values().iterator(); it.hasNext(); ) {
            Flight f = it.next();
            if (++f.age > f.expected + OVERDUE) {
                it.remove();
                continue;
            }
            fly(level, f);
            double distance = Math.sqrt(eye.distanceToSqr(f.x, f.y, f.z));
            if (distance > SIGHT || f.down) continue;
            float seen = sightOf(level, f, eye, distance, now);
            // The bomb itself: a glowing lump where it is, carried on with it between the ticks, gone the next.
            Puff head = seen(LAYER.add(f.x, f.y + 0.5, f.z, rng, 0.55f * f.scale, 0.5f * f.scale, 1, 1f, 0), seen);
            if (head != null) {
                head.vx = f.vx;
                head.vy = f.vy - BombFlight.GRAVITY;
                head.vz = f.vz;
            }
            trail(level, f, seen, setting, rng, now);
        }
    }

    /**
     * Where a bomb is this tick: its falling block's place where the game tracks it; else on along its flight, from the
     * throw it was told or from where its block was last seen, down to the ground it was told it comes down on.
     */
    private static void fly(ClientLevel level, Flight f) {
        f.lastX = f.x;
        f.lastY = f.y;
        f.lastZ = f.z;
        Entity e = level.getEntity(f.id);
        if (e instanceof FallingBlockEntity && e.isAlive()) {
            f.x = e.getX();
            f.y = e.getY();
            f.z = e.getZ();
            Vec3 v = e.getDeltaMovement();
            f.vx = v.x;
            f.vy = v.y;
            f.vz = v.z;
            f.tracked = true;
            f.down = false;
            return;
        }
        if (f.tracked) {
            // Out of the game's tracking: flown on from where its block was.
            f.path = new BombFlight(f.x, f.y, f.z, f.vx, f.vy, f.vz);
            f.tracked = false;
        }
        if (f.down) return;
        f.path.step();
        f.x = f.path.x();
        f.y = f.path.y();
        f.z = f.path.z();
        f.vx = f.path.vx();
        f.vy = f.path.vy();
        f.vz = f.path.vz();
        if (f.path.down(f.landY)) {
            f.y = f.landY;
            f.down = true;
        }
    }

    /**
     * A bomb's smoke for this tick: one or two puffs along the way it flew since the last, at the player's particle
     * setting; a hidden one lays a puff every fourth tick, enough to show the way it came once it is seen.
     */
    private static void trail(ClientLevel level, Flight f, float seen, double setting, RandomSource rng, long now) {
        if (LAYER.puffs.size() >= MOST - LANDING_ROOM) return;
        boolean hidden = seen <= 0.1f;
        if (hidden && ((f.id + now) & 3) != 0) return;
        if (setting < 0.3 && ((f.id + now) & 1) != 0) return;
        double run = Math.sqrt((f.x - f.lastX) * (f.x - f.lastX) + (f.y - f.lastY) * (f.y - f.lastY)
                + (f.z - f.lastZ) * (f.z - f.lastZ));
        int puffs = hidden || setting < 0.9 || run < 0.8 ? 1 : 2;
        float grow = f.cannon ? 1.25f : 1f;
        for (int k = 0; k < puffs; k++) {
            double t = (k + rng.nextDouble()) / puffs;
            Puff p = seen(LAYER.add(Mth.lerp(t, f.lastX, f.x), Mth.lerp(t, f.lastY, f.y) + 0.5, Mth.lerp(t, f.lastZ, f.z),
                    rng, 0.35f * f.scale, (1.2f + rng.nextFloat() * 0.6f) * f.scale * grow, 30 + rng.nextInt(21),
                    0.18f, 0.03), seen);
            if (p == null) return;
            capped(p, f);
            p.trail = true;
        }
    }

    /**
     * A bomb's sight this tick: tested anew every other tick and faded towards from what it was; its best so far and
     * when it was last well in sight kept for its puffs and its landing.
     */
    private static float sightOf(ClientLevel level, Flight f, Vec3 eye, double distance, long now) {
        float was = f.sight;
        if (!Float.isNaN(was) && ((f.id + now) & 1) != 0) return was;
        float found = ClientCalderaGround.sight(level, eye, f.x, f.y + 0.5, f.z, 0.6 * f.scale);
        // Into sight by degrees, out of it by a half a test at most (as the caldera's bombs).
        float seen = Float.isNaN(was) ? found
                : found < was ? Math.max(found, was - ClientCalderaBombs.SIGHT_DROP) : ClientCalderaBombs.fade(was, found);
        f.sight = seen;
        f.best[0] = Math.max(f.best[0], found);
        if (found > 0.3f) f.seenAt = now;
        return seen;
    }

    /** Some of the puffs' lines tested again, in turn round the list; the heads, gone the next tick, are not. */
    private static void testPuffs(ClientLevel level, Vec3 eye) {
        int n = LAYER.puffs.size();
        int tests = Math.min(SIGHT_TESTS, n);
        for (int k = 0, looked = 0; k < tests && looked < n; looked++) {
            if (sightCursor >= n) sightCursor = 0;
            Puff p = LAYER.puffs.get(sightCursor++);
            if (p.life <= 2) continue;
            k++;
            float size = Mth.lerp((float) Math.sqrt(Math.min(1f, (float) p.age / p.life)), p.from, p.to);
            float test = ClientCalderaGround.sight(level, eye, p.x, p.y + size * 0.35, p.z, size * 0.5);
            p.seen = p.capOf == null ? test : Math.min(test, p.capOf[p.capAt]);
        }
    }

    /**
     * A bomb come down, seen from the viewer: a ring of the ground's dust thrown out and a little smoke standing over
     * the place, a flash of its heat as it strikes. Only for one seen coming down: a bomb hidden behind a ridge to the
     * end threw up dust out of nowhere. Its thud and its jolt are the server's.
     */
    private static void landed(ClientLevel level, Flight f, double x, double y, double z, Vec3 eye) {
        float seen = landingSight(level, f, x, y, z, eye);
        if (seen <= 0.02f) return;
        RandomSource rng = level.getRandom();
        float s = f.scale * (f.cannon ? 1.2f : 1f);
        Puff flash = seen(LAYER.add(x, y + 0.6, z, rng, 1.1f * s, 0.8f * s, 3, 1f, 0), seen);
        capped(flash, f);
        int ring = 10 + (int) (4 * s);
        for (int k = 0; k < ring; k++) {
            double a = Math.PI * 2 * (k + rng.nextDouble() * 0.5) / ring;
            double speed = 0.18 + rng.nextDouble() * 0.12;
            Puff p = seen(LAYER.add(x + Math.cos(a) * 0.6, y + 0.3 + rng.nextDouble() * 0.4, z + Math.sin(a) * 0.6, rng,
                    0.5f * s, (1.8f + rng.nextFloat() * 0.8f) * s, 35 + rng.nextInt(21), 0f, 0), seen);
            if (p == null) break;
            capped(p, f);
            p.pale = true;
            p.vx = Math.cos(a) * speed;
            p.vy = 0.01 + rng.nextDouble() * 0.03;
            p.vz = Math.sin(a) * speed;
        }
        for (int k = 0; k < 3; k++) {
            Puff p = seen(LAYER.add(x + rng.nextGaussian() * 0.4, y + 0.6 + k * 0.5, z + rng.nextGaussian() * 0.4, rng,
                    0.8f * s, (2.6f + rng.nextFloat()) * s, 60 + rng.nextInt(31), 0.06f, 0.02), seen);
            if (p == null) break;
            capped(p, f);
            p.vy = 0.03 + rng.nextDouble() * 0.02;
        }
    }

    /** A bomb sunk in lava, seen from the viewer: a puff of pale fume off the lava where it went in. */
    private static void sank(ClientLevel level, Flight f, double x, double y, double z, Vec3 eye) {
        float seen = landingSight(level, f, x, y, z, eye);
        if (seen <= 0.02f) return;
        RandomSource rng = level.getRandom();
        for (int k = 0; k < 3; k++) {
            Puff p = seen(LAYER.add(x + rng.nextGaussian() * 0.3, y + 0.5, z + rng.nextGaussian() * 0.3, rng,
                    0.6f * f.scale, (2.0f + rng.nextFloat()) * f.scale, 40 + rng.nextInt(21), 0.1f, 0.03), seen);
            if (p == null) break;
            capped(p, f);
            p.pale = true;
            p.vy = 0.04 + rng.nextDouble() * 0.03;
        }
    }

    /** How much of a bomb's landing is in sight: none for a bomb not seen lately or out of sight; at most its best. */
    private static float landingSight(ClientLevel level, Flight f, double x, double y, double z, Vec3 eye) {
        if (level.getGameTime() - f.seenAt > RECENT) return 0;
        if (eye.distanceToSqr(x, y, z) > SIGHT * SIGHT) return 0;
        return Math.min(f.best[0], ClientCalderaGround.sight(level, eye, x, y + 1.0, z, 1.5 * f.scale));
    }

    private static Puff seen(Puff p, float seen) {
        if (p != null) {
            p.vis = seen;
            p.seen = seen;
        }
        return p;
    }

    /** A puff of a bomb's capped at that bomb's best sight so far. */
    private static void capped(Puff p, Flight f) {
        if (p == null) return;
        p.capOf = f.best;
        p.capAt = 0;
        p.seen = Math.min(p.seen, f.best[0]);
        p.vis = Math.min(p.vis, f.best[0]);
    }

    /**
     * Draws the puffs, in the late stage after any eruption's cloud (ClientCalderaPreview.render), as the caldera's
     * bombs' are drawn; the level's depth taken only where Distant Horizons' is read with it.
     */
    static void render(RenderLevelStageEvent event) {
        if (LAYER.puffs.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level != flightsLevel) return;
        float partial = event.getPartialTick();
        LAYER.render(event.getCamera(), event.getProjectionMatrix(), partial, daylight(level, partial),
                ClientCalderaPreview::sceneDepthNow);
    }

    /** How much it is day, 0 to 1, as the eruptions' clouds take it: the sun over the horizon. */
    private static float daylight(ClientLevel level, float partial) {
        float sy = (float) Math.cos(level.getSunAngle(partial));
        float t = Mth.clamp((sy + 0.05f) / 0.15f, 0f, 1f);
        return t * t * (3 - 2 * t);
    }
}
