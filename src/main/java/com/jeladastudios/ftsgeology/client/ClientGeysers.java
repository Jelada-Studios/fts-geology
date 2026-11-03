package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.GeyserNozzleBlock;
import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import com.jeladastudios.ftsgeology.network.GeyserPacket;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Geysers as the person watching them sees them: the core geysers' columns from their heartbeat, and the small block
 * geysers' whole cycle from a clock of the client's own.
 *
 * <h2>Core geysers</h2>
 * A core says every two seconds what it is doing (GeyserPacket): its preplay, its water, how high, for how much longer,
 * or its steam. Everything between is drawn here, out to its class's sight -- 64, 96 and 160 blocks -- with the column's
 * puffs bigger and fewer the further off it is watched from.
 *
 * <h2>Block geysers</h2>
 * The lips of the geyser_nozzle cones in the loaded chunks are found as their chunks arrive (and as their blocks show
 * up in the random display tick, for one a player has just set), and each plays the cycle {@link GeyserClock} gives it.
 * Nothing about them ever comes from the server.
 *
 * <h2>Budget</h2>
 * About 250 to 400 particles alive a geyser at the most, by the rates and lives below; the player's particle setting
 * scales them, and with more than {@link #CROWD} geysers playing in sight at once each gets half.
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
    /** Lips of block geysers in the loaded chunks, packed position to class. */
    private static final Long2IntOpenHashMap LIPS = new Long2IntOpenHashMap();
    /** Two missed heartbeats and the stage is taken to be over, unless the core said how long it had left. */
    private static final int GRACE_TICKS = 90;
    /** How many geysers may play in sight at full detail; with more, each gets half. */
    static final int CROWD = 3;
    /** How far off a block geyser is drawn: a middling one's sight. */
    private static final int LIP_SIGHT = 96;

    /** For the readout (-Dftsgeo.geyserlog=true): what was drawn in the last stretch. */
    private static final boolean LOG = Boolean.getBoolean("ftsgeo.geyserlog");
    private static int logTicks, logPlaying, logMostLive, logMostAll, logVanilla;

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
        CORES.put(p.mouth(), new Beat(p, now, now + Math.max(GRACE_TICKS, p.left())));
    }

    /** A lip its random display tick came on: the way one a player has just set is found. */
    public static void lipSeen(Level level, BlockPos pos) {
        if (!(level instanceof ClientLevel cl)) return;
        same(cl);
        if (LIPS.containsKey(pos.asLong())) return;
        LIPS.put(pos.asLong(), classOf(level, pos));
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
                        LIPS.put(m.asLong(), classOf(level, m));
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level) || level != gathered || LIPS.isEmpty()) return;
        int cx = event.getChunk().getPos().x, cz = event.getChunk().getPos().z;
        for (var it = LIPS.keySet().iterator(); it.hasNext(); ) {
            long k = it.nextLong();
            if ((BlockPos.getX(k) >> 4) == cx && (BlockPos.getZ(k) >> 4) == cz) it.remove();
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        same(level);
        if (level == null) return;
        if (mc.isPaused() || (CORES.isEmpty() && LIPS.isEmpty()) || !GeothermalParticles.columnsReady()) return;
        long now = level.getGameTime();
        CORES.values().removeIf(b -> now > b.expires());
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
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
                    continue;
                }
                e.setValue(classOf(level, m));
            }
            int[] st = GeyserClock.at(k, e.getIntValue(), now);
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
            if (dist > GeyserClass.seenFrom(cls)) continue;
            int age = b.age(now);
            double x = mouth.getX() + 0.5, y = mouth.getY() + 1.0, z = mouth.getZ() + 0.5;
            switch (p.stage()) {
                // The preplay's beats run on the game time: its heartbeat says nothing of how long it has bubbled, and
                // counted from the last one the beat count started again every two seconds, so the spurt every third
                // beat never came.
                case GeyserPacket.PREPLAY -> preplay(level, mouth.asLong(), x, y, z, cls, (int) Math.floorMod(now, 1L << 30),
                        dist, share, rng);
                case GeyserPacket.WATER -> water(level, x, y, z, cls, p.height(), age, dist, share, rng);
                case GeyserPacket.STEAM -> steam(level, x, y, z, cls, p.height(), age, p.age() + p.left(), dist, share, rng);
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
                case GeyserClock.QUIET -> quiet(level, x, y, z, dist, rng);
                case GeyserClock.PREPLAY -> preplay(level, k, x, y, z, cls, st[1], dist, share, rng);
                case GeyserClock.WATER -> water(level, x, y, z, cls, GeyserClock.columnHeight(k, cls), st[1], dist, share, rng);
                default -> steam(level, x, y, z, cls, GeyserClock.columnHeight(k, cls), st[1], st[2], dist, share, rng);
            }
        }
        if (LOG) {
            logPlaying = Math.max(logPlaying, playing);
            logMostLive = Math.max(logMostLive, GeothermalParticles.Column.LIVE.get());
            logMostAll = Math.max(logMostAll, engineParticles(mc));
            if (++logTicks >= 100) {
                GeysersMod.LOGGER.info("[geysers] cores {} lips {} playing {} | column particles alive now {} most {} | all particles most {} | spawned {} columns {} vanilla in 5 s",
                        CORES.size(), LIPS.size(), logPlaying, GeothermalParticles.Column.LIVE.get(), logMostLive, logMostAll,
                        GeothermalParticles.Column.MADE.getAndSet(0), logVanilla);
                logTicks = logPlaying = logMostLive = logMostAll = logVanilla = 0;
            }
        }
    }

    private static boolean near(Vec3 eye, BlockPos p, int range) {
        double dx = eye.x - p.getX() - 0.5, dz = eye.z - p.getZ() - 0.5;
        return dx * dx + dz * dz <= (double) range * range;
    }

    /** How much of the near detail is drawn from this far off: all of it close to, a third at the edge of sight. */
    private static double lod(double dist) {
        return dist < 48 ? 1.0 : dist < 96 ? 0.6 : 0.35;
    }

    /** How much bigger the puffs are drawn from this far off, so the column keeps its shape with fewer of them. */
    private static float far(double dist) {
        return (float) Math.max(1.0, dist / 48.0);
    }

    /** {@code expected} on average: the fraction left over is the chance of one more. */
    private static int count(double expected, RandomSource rng) {
        int n = (int) expected;
        return rng.nextDouble() < expected - n ? n + 1 : n;
    }

    /** A sleeping block geyser: a thin wisp off its lip, seen only from near. */
    private static void quiet(ClientLevel level, double x, double y, double z, double dist, RandomSource rng) {
        if (dist > 48 || rng.nextInt(8) != 0) return;
        add(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, x + rng.nextGaussian() * 0.05, y + 0.1,
                z + rng.nextGaussian() * 0.05, 0.0, 0.015 + rng.nextDouble() * 0.01, 0.0);
    }

    /**
     * The preplay: bubbling at the mouth, a short burst of steam and spatter every second or so, with a short spurt of
     * water now and then, from x, y, z, where the column rises.
     */
    private static void preplay(ClientLevel level, long key, double x, double y, double z, int cls, int age, double dist,
                                double share, RandomSource rng) {
        int beat = 20 + (int) Long.remainderUnsigned(key * 31, 14);
        int inBeat = age % beat;
        if (inBeat < 4 && dist < 96) {
            for (int i = count(3 * share * lod(dist), rng); i > 0; i--) {
                add(level, ParticleTypes.CLOUD, true, x + rng.nextGaussian() * 0.15, y + rng.nextDouble() * 0.5,
                        z + rng.nextGaussian() * 0.15, rng.nextGaussian() * 0.01, 0.06 + rng.nextDouble() * 0.08, rng.nextGaussian() * 0.01);
            }
            if (dist < 48) {
                for (int i = count(3 * share, rng); i > 0; i--) {
                    add(level, ParticleTypes.SPLASH, x + rng.nextGaussian() * 0.2, y, z + rng.nextGaussian() * 0.2,
                            rng.nextGaussian() * 0.1, 0.2 + rng.nextDouble() * 0.2, rng.nextGaussian() * 0.1);
                }
            }
        }
        // Every few beats a spurt a few blocks high.
        if (inBeat == 0 && (age / beat) % 3 == 2) {
            int spurt = 2 + cls * 2;
            for (int i = count(6 * share * lod(dist), rng); i > 0; i--) column(level, x, y, z, spurt, cls, dist, rng, 0.9f);
        }
        if (inBeat == 0 && dist < 48) play(level, x, y, z, ModSounds.GEYSER_PREPLAY.get(), 0.5f + 0.25f * cls, 0.9f - 0.1f * cls, rng);
    }

    /**
     * The water column: puffs shot from the mouth to stop about its top, the first few seconds higher, drops falling back
     * round it and spatter at its foot.
     */
    private static void water(ClientLevel level, double x, double y, double z, int cls, int height, int age, double dist,
                              double share, RandomSource rng) {
        if (height < 2) return;
        double burst = 1.0 + 0.2 * Math.exp(-age / 40.0);
        int top = (int) Math.round(height * burst);
        double rate = (4 + 2 * cls) * share * lod(dist);
        for (int i = count(rate, rng); i > 0; i--) column(level, x, y, z, top, cls, dist, rng, 1.0f);
        if (dist < 64) {
            // Water falling back out of the column, and the spray where it lands.
            for (int i = count((1.5 + cls) * share, rng); i > 0; i--) {
                double h = top * (0.4 + rng.nextDouble() * 0.6), spread = 0.4 + h * 0.06;
                add(level, ParticleTypes.FALLING_WATER, true, x + rng.nextGaussian() * spread, y + h,
                        z + rng.nextGaussian() * spread, 0.0, 0.0, 0.0);
            }
            for (int i = count(2 * share, rng); i > 0; i--) {
                add(level, ParticleTypes.SPLASH, x + rng.nextGaussian() * (0.5 + cls), y, z + rng.nextGaussian() * (0.5 + cls),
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
                              double dist, double share, RandomSource rng) {
        double left = Math.max(0.15, 1.0 - age / (double) Math.max(1, length));
        double rate = (1.5 + cls) * share * lod(dist) * left;
        float f = far(dist);
        for (int i = count(rate, rng); i > 0; i--) {
            double up = Math.max(0.15, height * 0.35 * left / 25.0);
            float size = (1.2f + rng.nextFloat() * 0.8f + cls * 0.5f) * f;
            Minecraft.getInstance().particleEngine.add(new GeothermalParticles.Column(level,
                    x + rng.nextGaussian() * 0.3, y + rng.nextDouble() * 0.5, z + rng.nextGaussian() * 0.3,
                    rng.nextGaussian() * 0.02, up * (0.7 + rng.nextDouble() * 0.6), rng.nextGaussian() * 0.02,
                    size, 60 + rng.nextInt(30), 0.96f, 2.5f, 0.92f, 0.75f));
        }
        if (dist < 32 && rng.nextInt(3) == 0) {
            add(level, ParticleTypes.CLOUD, x + rng.nextGaussian() * 0.3, y + 0.3, z + rng.nextGaussian() * 0.3,
                    0.0, 0.08 + rng.nextDouble() * 0.05, 0.0);
        }
        if (age % 40 == 0) {
            float volume = (cls == GeyserClass.SMALL ? 0.8f : cls == GeyserClass.MEDIUM ? 2.5f : 5.0f) * (float) left;
            play(level, x, y + 1, z, ModSounds.GEYSER_STEAM.get(), volume, 0.6f - 0.1f * cls, rng);
        }
    }

    /** One puff of the column: shot to stop at about {@code top} blocks, the air slowing it as water slows. */
    private static void column(ClientLevel level, double x, double y, double z, int top, int cls, double dist,
                               RandomSource rng, float grey) {
        int life = 32 + rng.nextInt(9);
        float drag = 0.9f;
        // Under drag alone a puff goes v0 (1 - drag^life) / (1 - drag) before it dies.
        double reach = (1.0 - Math.pow(drag, life)) / (1.0 - drag);
        double v0 = top * (0.75 + rng.nextDouble() * 0.3) / reach;
        float size = (0.6f + rng.nextFloat() * 0.5f + 0.2f * cls) * far(dist);
        double side = 0.03 + 0.01 * cls;
        Minecraft.getInstance().particleEngine.add(new GeothermalParticles.Column(level,
                x + rng.nextGaussian() * 0.15, y, z + rng.nextGaussian() * 0.15,
                rng.nextGaussian() * side, v0, rng.nextGaussian() * side, size, life, drag, 2.4f, grey, 1.0f));
    }

    private static void play(ClientLevel level, double x, double y, double z, SoundEvent sound, float volume, float pitch, RandomSource rng) {
        level.playLocalSound(x, y, z, sound, SoundSource.BLOCKS, volume, Math.max(0.5f, pitch + (rng.nextFloat() - 0.5f) * 0.1f), false);
    }
}
