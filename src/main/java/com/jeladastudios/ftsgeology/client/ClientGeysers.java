package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.GeyserNozzleBlock;
import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.client.particle.SteamShear;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import com.jeladastudios.ftsgeology.eruption.GeyserTiming;
import com.jeladastudios.ftsgeology.network.GeyserPacket;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import com.jeladastudios.ftsgeology.util.SeedHash;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Geysers as the person watching them sees them: the core geysers' columns from their heartbeat, and the small block
 * geysers' whole cycle from a clock of the client's own.
 *
 * <h2>Core geysers</h2>
 * A core says every two seconds what it is doing (GeyserPacket): its preplay, its water, how high, for how much longer,
 * or its steam. Everything between is drawn here, out to its class's sight -- 128, 160 and 256 blocks -- with the column's
 * puffs bigger and fewer the further off it is watched from.
 *
 * <h2>Block geysers</h2>
 * The lips of the geyser_nozzle cones in the loaded chunks are found as their chunks arrive (and as their blocks show
 * up in the random display tick, for one a player has just set), and each plays the cycle {@link GeyserClock} gives it.
 * Nothing about them ever comes from the server.
 *
 * <h2>Budget</h2>
 * A lone geyser in full detail holds about 300, 450 or 650 puffs according to its size. The client budget covers
 * all geysers together; distance, the particle setting and a crowd reduce each column's share.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientGeysers {

    private ClientGeysers() {}

    /** A core's last heartbeat: when it was heard and until when it is drawn without another. */
    private record Beat(GeyserPacket p, long heard, long expires) {
        int age(long now) {
            return p.age() + (int) Math.max(0, now - heard);
        }
    }

    private static final Map<BlockPos, Beat> CORES = new HashMap<>();

    /**
     * Rain steam belongs beside a known mouth, not across its cone. Probe only the small position
     * sets already maintained by this client, with a fixed number of lookups and no block reads.
     * Expired core packets cannot leave a hot patch behind.
     */
    static boolean nearTrackedMouth(BlockPos ground, long now) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int reach = GroundSteamRange.REACH;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (!GroundSteamRange.near(dx, dy, dz)) continue;
                    at.set(ground.getX() + dx, ground.getY() + dy, ground.getZ() + dz);
                    if (LIPS.containsKey(at.asLong())) return true;
                    Beat beat = CORES.get(at);
                    if (beat != null && now <= beat.expires()) return true;
                }
            }
        }
        return false;
    }
    private static final ArrayDeque<GeothermalParticles.Column> PUFFS = new ArrayDeque<>();
    private static final int PUFF_LIFE = 38;

    /** Weather and settings common to all geysers this tick. */
    private record SteamStyle(double density, int cap, boolean reduce, boolean shaderLighting, boolean vanillaPass,
                              float rain, boolean night, double windX, double windZ, double driftScale) {}
    private static final Long2IntOpenHashMap TAILS_THIS_TICK = new Long2IntOpenHashMap();
    private static final int TAILS_PER_GEYSER_PER_TICK = 2;
    private static long tailTick = Long.MIN_VALUE;
    /** Lips of block geysers in the loaded chunks, packed position to class. */
    private static final Long2IntOpenHashMap LIPS = new Long2IntOpenHashMap();
    /** A first sight of a lip never starts its water halfway through; this client waits for the next quiet. */
    private static final Long2LongOpenHashMap LIP_WAIT_UNTIL = new Long2LongOpenHashMap();
    /** Two missed heartbeats and the stage is taken to be over, unless the core said how long it had left. */
    private static final int GRACE_TICKS = 90;
    /** How many geysers may play in sight at full detail; with more, each gets half. */
    static final int CROWD = 3;
    /** How far off a block geyser is drawn: a middling one's sight. */
    private static final int LIP_SIGHT = 160;
    /** Revisit the nearby loaded chunk palettes every five seconds, at most six chunks in a client tick. */
    private static final int LIP_SCAN_INTERVAL = 100, LIP_SCAN_CHUNKS_PER_TICK = 6;
    private static final int LIP_SCAN_RADIUS = (LIP_SIGHT + 15) / 16;
    private static final int LIP_SCAN_SIDE = LIP_SCAN_RADIUS * 2 + 1;
    private static int lipScanCursor = LIP_SCAN_SIDE * LIP_SCAN_SIDE, lipScanX, lipScanZ;
    private static long nextLipScan = Long.MIN_VALUE;

    /** For the readout (-Dftsgeo.geyserlog=true): what was drawn in the last stretch. */
    private static final boolean LOG = Boolean.getBoolean("ftsgeo.geyserlog");
    private static int logTicks, logPlaying, logMostLive, logMostAll, logVanilla, logMade;

    /** Every particle the engine holds now, for the readout only (read by reflection: its queues are private). */
    private static int engineParticles(Minecraft mc) {
        try {
            for (java.lang.reflect.Field f : net.minecraft.client.particle.ParticleEngine.class.getDeclaredFields()) {
                if (!Map.class.isAssignableFrom(f.getType()) || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Object m = f.get(mc.particleEngine);
                int n = 0;
                boolean queues = false;
                for (Object v : ((Map<?, ?>) m).values()) {
                    if (v instanceof java.util.Collection<?> c) {
                        n += c.size();
                        queues = true;
                    }
                }
                if (queues) return n;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
        return -1;
    }

    /** A vanilla particle of the geysers', counted for the readout. */
    private static void add(ClientLevel level, net.minecraft.core.particles.ParticleOptions type, boolean force, double x, double y,
                            double z, double vx, double vy, double vz) {
        level.addParticle(type, force, x, y, z, vx, vy, vz);
        if (LOG) logVanilla++;
    }

    private static void add(ClientLevel level, net.minecraft.core.particles.ParticleOptions type, double x, double y, double z,
                            double vx, double vy, double vz) {
        add(level, type, false, x, y, z, vx, vy, vz);
    }
    /** The level the lips and heartbeats were gathered in: another dimension, or another world, starts afresh. */
    private static ClientLevel gathered;

    /** Forgets what was gathered in another level than this one. */
    private static void same(ClientLevel level) {
        if (level == gathered) return;
        CORES.clear();
        LIPS.clear();
        LIP_WAIT_UNTIL.clear();
        lipScanCursor = LIP_SCAN_SIDE * LIP_SCAN_SIDE;
        nextLipScan = Long.MIN_VALUE;
        TAILS_THIS_TICK.clear();
        tailTick = Long.MIN_VALUE;
        while (!PUFFS.isEmpty()) PUFFS.removeFirst().remove();
        gathered = level;
    }

    public static void update(GeyserPacket p) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        same(level);
        if (p.stage() == GeyserPacket.OFF) {
            CORES.remove(p.mouth());
            return;
        }
        long now = level.getGameTime();
        // A preplay's beat carries the whole splashing's length for its strength, not for how long to keep drawing it:
        // its heartbeat comes again while it lasts, so it is kept no longer than the grace a heartbeat has.
        long keep = p.stage() == GeyserPacket.PREPLAY ? GRACE_TICKS : Math.max(GRACE_TICKS, p.left());
        CORES.put(p.mouth(), new Beat(p, now, now + keep));
    }

    /** A lip its random display tick came on: the way one a player has just set is found. */
    public static void lipSeen(Level level, BlockPos pos) {
        if (!(level instanceof ClientLevel cl)) return;
        same(cl);
        rememberLip(cl, pos, false);
    }

    /**
     * A lip found. {@code late}: found by the rescan, built after its chunk reached this client; one in its
     * preplay then is drawn quiet until its next cycle or its water, whichever comes first, so lips do not seem to
     * switch on as a player comes up, and never quiet while the server has it erupting. Lips found any other
     * way are drawn as their clock is, as the server plays them.
     */
    private static void rememberLip(ClientLevel level, BlockPos pos, boolean late) {
        long key = pos.asLong();
        if (LIPS.containsKey(key)) return;
        int cls = classOf(level, pos);
        LIPS.put(key, cls);
        if (!late) return;
        long now = level.getGameTime();
        int wait = GeyserClock.ticksUntilQuiet(key, cls, now);
        if (wait > 0) LIP_WAIT_UNTIL.put(key, now + wait);
    }

    /** Small over a mound or alone, middling over a throat. */
    private static int classOf(Level level, BlockPos lip) {
        BlockState under = level.getBlockState(lip.below());
        return under.is(ModBlocks.GEYSER_NOZZLE.get()) && under.getValue(GeyserNozzleBlock.PART) == GeyserNozzleBlock.Part.THROAT
                ? GeyserClass.MEDIUM : GeyserClass.SMALL;
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ClientLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        same(level);
        scanLips(level, chunk, false);
    }

    /** The palette rejects almost every section; only sections containing nozzle blocks are read cell by cell. */
    private static void scanLips(ClientLevel level, LevelChunk chunk, boolean late) {
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection s = sections[i];
            if (s == null || s.hasOnlyAir() || !s.getStates().maybeHas(b -> b.is(ModBlocks.GEYSER_NOZZLE.get()))) continue;
            int baseY = chunk.getMinBuildHeight() + i * 16;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState b = s.getBlockState(x, y, z);
                        if (!b.is(ModBlocks.GEYSER_NOZZLE.get()) || b.getValue(GeyserNozzleBlock.PART) != GeyserNozzleBlock.Part.LIP) continue;
                        m.set(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                        rememberLip(level, m, late);
                    }
                }
            }
        }
    }

    /**
     * Surface features may place a nozzle after its chunk has already reached the client. Reuse the load scan on a
     * bounded sweep of chunks already present, without fetching missing chunks or scanning a whole field in one tick.
     */
    private static void rescanLips(ClientLevel level, Vec3 eye, long now) {
        if (lipScanCursor >= LIP_SCAN_SIDE * LIP_SCAN_SIDE) {
            if (now < nextLipScan) return;
            lipScanCursor = 0;
            lipScanX = Mth.floor(eye.x) >> 4;
            lipScanZ = Mth.floor(eye.z) >> 4;
            nextLipScan = now + LIP_SCAN_INTERVAL;
        }
        int end = Math.min(lipScanCursor + LIP_SCAN_CHUNKS_PER_TICK, LIP_SCAN_SIDE * LIP_SCAN_SIDE);
        for (; lipScanCursor < end; lipScanCursor++) {
            int cx = lipScanX + lipScanCursor % LIP_SCAN_SIDE - LIP_SCAN_RADIUS;
            int cz = lipScanZ + lipScanCursor / LIP_SCAN_SIDE - LIP_SCAN_RADIUS;
            double dx = Math.max(0, Math.max(cx * 16.0 - eye.x, eye.x - (cx * 16.0 + 16)));
            double dz = Math.max(0, Math.max(cz * 16.0 - eye.z, eye.z - (cz * 16.0 + 16)));
            if (dx * dx + dz * dz > (double) LIP_SIGHT * LIP_SIGHT) continue;
            LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (chunk != null) scanLips(level, chunk, true);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level) || level != gathered || LIPS.isEmpty()) return;
        int cx = event.getChunk().getPos().x, cz = event.getChunk().getPos().z;
        for (var it = LIPS.keySet().iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            if ((BlockPos.getX(k) >> 4) == cx && (BlockPos.getZ(k) >> 4) == cz) {
                it.remove();
                LIP_WAIT_UNTIL.remove(k);
            }
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        same(level);
        if (level == null) return;
        if (mc.isPaused()) return;
        long now = level.getGameTime();
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        rescanLips(level, eye, now);
        if (!PUFFS.isEmpty()) PUFFS.removeIf(puff -> puff.expired(now));
        double density = ClientConfig.GEYSER_STEAM_DENSITY.get();
        int cap = density == 0 ? 0 : ClientConfig.GEYSER_STEAM_MAX_PARTICLES.get();
        while (PUFFS.size() > cap) PUFFS.removeFirst().remove();
        if ((CORES.isEmpty() && LIPS.isEmpty()) || !GeothermalParticles.columnsReady()) return;
        CORES.values().removeIf(b -> now > b.expires());
        long day = Math.floorMod(level.getDayTime(), 24000);
        boolean night = day >= 13000 && day <= 23000;
        boolean shaders = ShaderWater.packInUse();
        boolean vanillaPass = switch (ClientConfig.GEYSER_STEAM_SHADER_MODE.get()) {
            case AUTO -> shaders;
            case VANILLA -> true;
            case CUSTOM -> false;
        };
        boolean localWeather = LocalWeather.active();
        float rain = localWeather ? LocalWeather.rain(1) : level.getRainLevel(1);
        SteamStyle style = new SteamStyle(density, cap,
                shaders && ClientConfig.GEYSER_STEAM_SHADER_REDUCTION.get(), shaders, vanillaPass, rain, night,
                localWeather ? LocalWeather.windX() : 0, localWeather ? LocalWeather.windZ() : 0,
                ClientConfig.GEYSER_STEAM_WIND_DRIFT.get());
        double setting = switch (mc.options.particles().get()) {
            case ALL -> 1.0;
            case DECREASED -> 0.45;
            case MINIMAL -> 0.15;
        };
        // Who plays this tick, so a crowd can share.
        int playing = 0;
        for (Beat b : CORES.values()) {
            if (b.p().stage() >= GeyserPacket.WATER && near(eye, b.p().mouth(), GeyserClass.seenFrom(b.p().size()))) playing++;
        }
        int[][] lipStates = new int[LIPS.size()][];
        long[] lipKeys = new long[LIPS.size()];
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (var it = LIPS.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            var e = it.next();
            long k = e.getLongKey();
            m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
            if (!near(eye, m, LIP_SIGHT)) continue;
            // A lip that is gone (dug up, built over) is forgotten the moment it is next in sight.
            if ((now + k) % 40 == 0) {
                BlockState s = level.getBlockState(m);
                if (!s.is(ModBlocks.GEYSER_NOZZLE.get()) || s.getValue(GeyserNozzleBlock.PART) != GeyserNozzleBlock.Part.LIP) {
                    it.remove();
                    LIP_WAIT_UNTIL.remove(k);
                    continue;
                }
                e.setValue(classOf(level, m));
            }
            int[] st = GeyserClock.at(k, e.getIntValue(), now);
            if (LIP_WAIT_UNTIL.containsKey(k)) {
                long until = LIP_WAIT_UNTIL.get(k);
                // Held quiet only while the server's clock is short of the water too: never a quiet lip while the
                // server has it scald and throw its plug.
                if (now < until && st[0] < GeyserClock.WATER) st = new int[]{GeyserClock.QUIET, 0, (int) (until - now)};
                else LIP_WAIT_UNTIL.remove(k);
            }
            lipKeys[n] = k;
            lipStates[n++] = st;
            if (st[0] >= GeyserClock.WATER) playing++;
        }
        double share = setting * (playing > CROWD ? 0.5 : 1.0);
        RandomSource rng = level.random;
        for (Beat b : CORES.values()) {
            GeyserPacket p = b.p();
            int cls = p.size();
            BlockPos mouth = p.mouth();
            double dist = Math.sqrt(eye.distanceToSqr(mouth.getX() + 0.5, mouth.getY() + 1.0, mouth.getZ() + 0.5));
            if (!near(eye, mouth, GeyserClass.seenFrom(cls))) continue;
            int age = b.age(now);
            double x = mouth.getX() + 0.5, y = mouth.getY() + 1.0, z = mouth.getZ() + 0.5;
            switch (p.stage()) {
                // The heartbeat carries the warning's elapsed age, so neither its rhythm nor its growing strength
                // restarts when the next packet arrives.
                case GeyserPacket.PREPLAY -> preplay(level, mouth.asLong(), x, y, z, cls, age, p.age() + p.left(),
                        dist, share, style, rng);
                case GeyserPacket.WATER -> water(level, x, y, z, cls, p.height(), age, dist, share, style, rng);
                case GeyserPacket.STEAM -> steam(level, x, y, z, cls, p.height(), age, p.age() + p.left(), dist, share, style, rng);
                default -> { }
            }
        }
        for (int i = 0; i < n; i++) {
            long k = lipKeys[i];
            int[] st = lipStates[i];
            int cls = LIPS.get(k);
            m.set(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k));
            double dist = Math.sqrt(eye.distanceToSqr(m.getX() + 0.5, m.getY() + 0.6, m.getZ() + 0.5));
            // The lip's vent is its top, a little under the block's: it is ten pixels high.
            double x = m.getX() + 0.5, y = m.getY() + 0.6, z = m.getZ() + 0.5;
            switch (st[0]) {
                case GeyserClock.QUIET -> quiet(level, x, y, z, dist, share, style, rng);
                case GeyserClock.PREPLAY -> preplay(level, k, x, y, z, cls, st[1], st[2], dist, share, style, rng);
                case GeyserClock.WATER -> water(level, x, y, z, cls, GeyserClock.columnHeight(k, cls), st[1], dist, share, style, rng);
                default -> steam(level, x, y, z, cls, GeyserClock.columnHeight(k, cls), st[1], st[2], dist, share, style, rng);
            }
        }
        if (LOG) {
            logPlaying = Math.max(logPlaying, playing);
            logMostLive = Math.max(logMostLive, PUFFS.size());
            logMostAll = Math.max(logMostAll, engineParticles(mc));
            if (++logTicks >= 100) {
                GeysersMod.LOGGER.info("[geysers] cores {} lips {} playing {} | column particles alive now {} most {} | all particles most {} | spawned {} columns {} vanilla in 5 s",
                        CORES.size(), LIPS.size(), logPlaying, PUFFS.size(), logMostLive, logMostAll,
                        logMade, logVanilla);
                logTicks = logPlaying = logMostLive = logMostAll = logVanilla = logMade = 0;
            }
        }
    }

    private static boolean near(Vec3 eye, BlockPos p, int range) {
        double dx = eye.x - p.getX() - 0.5, dz = eye.z - p.getZ() - 0.5;
        return dx * dx + dz * dz <= (double) range * range;
    }

    /** Far columns keep their shape with fewer and slightly wider puffs. */
    private static double lod(double dist) {
        return Mth.clamp(1.0 - (dist - 64) / 96.0, 1.0 / 3.0, 1.0);
    }

    private static float puffSize(double dist, RandomSource rng) {
        float distanceScale = (float) Mth.clamp(1.0 + (dist - 64) / 85.0, 1.0, 1.75);
        return (0.94f + rng.nextFloat() * 0.18f) * distanceScale;
    }

    /** {@code expected} on average: the fraction left over is the chance of one more. */
    private static int count(double expected, RandomSource rng) {
        int n = (int) expected;
        return rng.nextDouble() < expected - n ? n + 1 : n;
    }

    /** A sleeping block geyser: a thin wisp off its lip, seen only from near. */
    private static void quiet(ClientLevel level, double x, double y, double z, double dist,
                              double share, SteamStyle style, RandomSource rng) {
        if (dist > 48 || PUFFS.size() >= style.cap()
                || rng.nextDouble() >= 0.12 * share * style.density() * (style.reduce() ? 0.78 : 1.0)) return;
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(x, y, z));
        puff(level, x, y + 0.1, z, 0.75, 0.06, 0, 0, 0, puffSize(dist, rng), PUFF_LIFE, light, style, null);
    }

    /**
     * The preplay: bubbling at the mouth, a short burst of steam and spatter every second or so, with a short spurt of
     * water now and then, from x, y, z, where the column rises.
     */
    private static void preplay(ClientLevel level, long key, double x, double y, double z, int cls, int age, int duration, double dist,
                                double share, SteamStyle style, RandomSource rng) {
        double strength = GeyserTiming.preplayStrength(age, duration);
        int beat = 20 + (int) Long.remainderUnsigned(key * 31, 14);
        int inBeat = age % beat;
        if (inBeat < 4 && dist < 96) {
            emitColumn(level, x, y, z, cls, 1, dist, share * (0.10 + 0.16 * strength), false, style, rng);
            if (dist < 48) {
                for (int i = count((1 + 3 * strength) * share, rng); i > 0; i--) {
                    add(level, ParticleTypes.SPLASH, x + rng.nextGaussian() * 0.2, y, z + rng.nextGaussian() * 0.2,
                            rng.nextGaussian() * 0.1, 0.12 + strength * 0.12 + rng.nextDouble() * 0.16, rng.nextGaussian() * 0.1);
                }
            }
        }
        // Spurts become taller and more frequent towards the end of the warning.
        int beatsPerSpurt = strength < 0.35 ? 5 : strength < 0.75 ? 4 : 3;
        if (inBeat == 0 && (age / beat) % beatsPerSpurt == beatsPerSpurt - 1) {
            int spurt = 1 + (int) Math.round((1 + cls * 2) * strength);
            emitColumn(level, x, y, z, cls, spurt, dist, share * (0.18 + 0.22 * strength), true, style, rng);
        }
        if (inBeat == 0 && dist < 48) play(level, x, y, z, ModSounds.GEYSER_PREPLAY.get(),
                (float) ((0.5 + 0.25 * cls) * (0.55 + 0.45 * strength)), 0.9f - 0.1f * cls, rng);
    }

    /**
     * The water column: puffs shot from the mouth to stop about its top, the first few seconds higher, drops falling back
     * round it and spatter at its foot.
     */
    private static void water(ClientLevel level, double x, double y, double z, int cls, int height, int age, double dist,
                              double share, SteamStyle style, RandomSource rng) {
        if (height < 2) return;
        emitColumn(level, x, y, z, cls, height, dist, share, true, style, rng);
        groundMist(level, x, y, z, dist, share, style, rng);
        if (dist < 64) {
            // Water falling back out of the column, and the spray where it lands.
            for (int i = count((0.25 + 0.08 * cls) * share, rng); i > 0; i--) {
                double h = height * (0.4 + rng.nextDouble() * 0.6), spread = 0.4 + h * 0.06;
                add(level, ParticleTypes.FALLING_WATER, true, x + rng.nextGaussian() * spread, y + h,
                        z + rng.nextGaussian() * spread, 0.0, 0.0, 0.0);
            }
            for (int i = count(0.55 * share, rng); i > 0; i--) {
                add(level, ParticleTypes.SPLASH, x + rng.nextGaussian() * GroundSteamRange.splashSpread(cls), y, z + rng.nextGaussian() * GroundSteamRange.splashSpread(cls),
                        0.0, 0.1, 0.0);
            }
        }
        if (age % 30 == 0) {
            // Deeper and louder the bigger it is; a volume over one only widens how far it carries.
            float volume = cls == GeyserClass.SMALL ? 1.0f : cls == GeyserClass.MEDIUM ? 3.0f : 6.0f;
            play(level, x, y + 1, z, ModSounds.GEYSER_WATER.get(), volume, 0.75f - 0.15f * cls, rng);
        }
    }

    /** The steam phase: a thick, slow, rising cloud off the mouth, thinning out as the phase goes on. */
    private static void steam(ClientLevel level, double x, double y, double z, int cls, int height, int age, int length,
                              double dist, double share, SteamStyle style, RandomSource rng) {
        double left = Math.max(0.15, 1.0 - age / (double) Math.max(1, length));
        if (height > 0) {
            emitColumn(level, x, y, z, cls, height, dist, share * (0.28 + 0.65 * left), false, style, rng);
            groundMist(level, x, y, z, dist, share * left, style, rng);
        }
        if (age % 40 == 0) {
            float volume = (cls == GeyserClass.SMALL ? 0.8f : cls == GeyserClass.MEDIUM ? 2.5f : 5.0f) * (float) left;
            play(level, x, y + 1, z, ModSounds.GEYSER_STEAM.get(), volume, 0.6f - 0.1f * cls, rng);
        }
    }

    /** The water's curtain starts off axis. Pure steam starts at the mouth and billows out as it climbs. */
    private static void emitColumn(ClientLevel level, double x, double y, double z, int cls, int height,
                                   double dist, double share, boolean curtain, SteamStyle style, RandomSource rng) {
        if (PUFFS.size() >= style.cap()) return;
        BlockPos mouth = BlockPos.containing(x, y, z);
        boolean loaded = level.hasChunk(mouth.getX() >> 4, mouth.getZ() >> 4);
        float temperature = loaded ? level.getBiome(mouth).value().getBaseTemperature() : 0.8f;
        // Sample light at the source once, instead of reading the world for every puff every frame.
        int light = loaded ? LevelRenderer.getLightColor(level, mouth) : LightTexture.pack(0, 15);
        double climate = Mth.clamp(1.0 + (0.8 - temperature) * 0.20
                + style.rain() * 0.21 + (style.night() ? 0.12 : 0), 0.76, 1.35);
        int target = cls == GeyserClass.SMALL ? 300 : cls == GeyserClass.MEDIUM ? 450 : 650;
        double rate = target / (double) PUFF_LIFE * share * lod(dist) * style.density()
                * (style.reduce() ? 0.78 : 1.0) * Math.sqrt(climate);
        int life = (int) Math.round(PUFF_LIFE * climate);
        int emit = Math.min(style.cap() - PUFFS.size(), count(rate, rng));
        double wind = Math.hypot(style.windX(), style.windZ());
        double lean = SteamShear.windOffset(height, wind, style.driftScale());
        double leanX = wind > 0 ? lean * style.windX() / wind : 0;
        double leanZ = wind > 0 ? lean * style.windZ() / wind : 0;
        GeothermalParticles.Tail tail = height >= 8 && style.driftScale() > 0 ? tail(level, mouth.asLong(), style, wind) : null;
        for (int i = 0; i < emit; i++) {
            float angle = rng.nextFloat() * Mth.TWO_PI;
            double dx = Mth.cos(angle), dz = Mth.sin(angle);
            double start = (curtain ? 0.25 + 0.06 * cls : 0.06) + rng.nextDouble() * 0.12;
            double spread = (0.55 + 0.19 * cls) * (0.45 + rng.nextDouble());
            puff(level, x + dx * start, y, z + dz * start, height * (0.91 + 0.09 * rng.nextDouble()),
                    dx * spread, dz * spread, leanX, leanZ, puffSize(dist, rng),
                    life - 4 + rng.nextInt(9), light, style, tail != null && rng.nextInt(3) == 0 ? tail : null);
        }
    }

    /** A little warm mist spreads along the ground below the mouth, visible only from close by. */
    private static void groundMist(ClientLevel level, double x, double y, double z, double dist,
                                   double share, SteamStyle style, RandomSource rng) {
        if (dist > 32 || PUFFS.size() >= style.cap()
                || rng.nextDouble() >= 0.28 * share * style.density() * (style.reduce() ? 0.78 : 1.0)) return;
        float angle = rng.nextFloat() * Mth.TWO_PI;
        double dx = Mth.cos(angle), dz = Mth.sin(angle);
        double px = x + dx * 1.5, pz = z + dz * 1.5;
        int bx = Mth.floor(px), bz = Mth.floor(pz);
        if (!level.hasChunk(bx >> 4, bz >> 4)) return;
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        if (ground < y - 5 || ground > y + 0.5) return;
        int light = LevelRenderer.getLightColor(level, new BlockPos(bx, ground, bz));
        puff(level, px, ground + 0.10, pz, 0.18, dx * 1.25, dz * 1.25,
                style.windX() * 0.05 * style.driftScale(), style.windZ() * 0.05 * style.driftScale(),
                puffSize(dist, rng), 26, light, style, null);
    }

    private static void puff(ClientLevel level, double x, double y, double z, double height,
                             double driftX, double driftZ, double windX, double windZ, float size, int life, int light,
                             SteamStyle style, GeothermalParticles.Tail tail) {
        GeothermalParticles.Column puff = new GeothermalParticles.Column(level, x, y, z, height,
                driftX, driftZ, windX, windZ, size, life, style.shaderLighting() ? LightTexture.FULL_BRIGHT : light,
                style.vanillaPass(), style.shaderLighting(), tail);
        PUFFS.addLast(puff);
        Minecraft.getInstance().particleEngine.add(puff);
        if (LOG) logMade++;
    }

    /** A position chooses a stable direction in calm air. The handoff limit is applied at the top. */
    private static GeothermalParticles.Tail tail(ClientLevel level, long key, SteamStyle style, double wind) {
        double angle = wind >= 0.1 ? Math.atan2(style.windZ(), style.windX())
                : SeedHash.rand01(SeedHash.mix(key)) * Mth.TWO_PI;
        double speed = (wind >= 0.1 ? Mth.clamp(wind * 0.012, 0.04, 0.12) : 0.02) * style.driftScale();
        return new GeothermalParticles.Tail(Math.cos(angle) * speed, Math.sin(angle) * speed, () -> {
            long now = level.getGameTime();
            if (tailTick != now) {
                TAILS_THIS_TICK.clear();
                tailTick = now;
            }
            int count = TAILS_THIS_TICK.get(key);
            if (count >= TAILS_PER_GEYSER_PER_TICK) return false;
            TAILS_THIS_TICK.put(key, count + 1);
            return true;
        });
    }

    private static void play(ClientLevel level, double x, double y, double z, SoundEvent sound, float volume, float pitch, RandomSource rng) {
        level.playLocalSound(x, y, z, sound, SoundSource.BLOCKS, volume, Math.max(0.5f, pitch + (rng.nextFloat() - 0.5f) * 0.1f), false);
    }
}
