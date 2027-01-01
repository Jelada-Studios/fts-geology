// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.particle.FallMistParticle;
import com.jeladastudios.ftsgeology.client.particle.FallMistRules;
import com.jeladastudios.ftsgeology.client.particle.SteamBillow;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * The spray at a river's falls, on this client alone: a soft white mist hanging at the foot of every fall three blocks
 * high and more within {@link FallMistRules#REACH} of the player, thicker the higher and the wider the fall, and fine
 * drops off its lip. The river's foam ({@link RiverFoamMesh}) stays what lies on the water; this is what is in the air.
 *
 * <p>The foam reads the 24 blocks round the player at one go and only the open top of the water, which is no way to find
 * a fall 60 blocks off or under the trees. So the chunks are read here one after another, the nearest first, a tenth of
 * a millisecond a tick: a chunk's section says from its list of block kinds whether it can hold falling river water at
 * all, and all but the few that do are passed over with that. What was found is kept by chunk and read again a few
 * seconds later.</p>
 *
 * <p>Only the river's own water hung down a step counts ({@link RiverWaterFluid}, falling and not running): no water a
 * player pours, no river let out through a dug bank, and no fall of a single column. Nor is there mist where the sky
 * does not reach the foot: a river under a mountain is seldom seen and would fill its tunnel.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class WaterfallMist {

    private WaterfallMist() {}

    /** The chunks read round the player's own, nearest first, two numbers each. */
    private static final int[] RINGS = FallMistRules.rings((int) Math.ceil(FallMistRules.REACH / 16.0));
    /** The time a tick's reading may take, nanoseconds, and the most chunks in it; ticks between two whole rounds. */
    private static final long BUDGET = 100_000L;
    private static final int CHUNKS = 4, REST = 60;
    /** Sky light a fall's foot must have. */
    private static final int LEAST_SKY = 4;
    /** Ticks between two reckonings of what each fall asks for from where the player now is. */
    private static final int WEIGH = 10;
    /** How near a fall must be for its drops to be drawn: they are too fine to be seen further off. */
    private static final double DROPS_WITHIN = 36.0;

    /**
     * A column of falling water with a face to the open: the block over the pool, how high the water falls to it, and the
     * way out of it into the air, a unit vector.
     */
    private record Column(int x, int y, int z, int height, float outX, float outZ) {}

    private static Long2ObjectOpenHashMap<List<Column>> chunks = new Long2ObjectOpenHashMap<>(), reading = new Long2ObjectOpenHashMap<>();
    private static ClientLevel of;
    private static int next, rest, centreX, centreZ;

    /** The columns within reach as last weighed, and the running sums of the puffs, and of the drops, they ask for. */
    private static final List<Column> near = new ArrayList<>();
    private static double[] puffSums = new double[64], dropSums = new double[64];
    private static double owedPuffs, owedDrops;
    private static double readMs;

    private static ClientConfig.WaterfallMist setting() {
        try {
            return ClientConfig.WATERFALL_MIST.get();
        } catch (IllegalStateException e) {
            return ClientConfig.WaterfallMist.NORMAL;
        }
    }

    private static void forget() {
        chunks = new Long2ObjectOpenHashMap<>();
        reading = new Long2ObjectOpenHashMap<>();
        near.clear();
        next = rest = 0;
        owedPuffs = owedDrops = 0;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        ClientConfig.WaterfallMist mist = setting();
        // The foam under the high falls (RiverFoamMesh) is laid from what is read here, mist or none.
        if (level == null || mc.player == null || !mist.drawn && !RiverFoamMesh.on()) {
            if (of != null) forget();
            of = null;
            return;
        }
        if (mc.isPaused()) return;
        if (level != of) {
            forget();
            of = level;
        }
        // From the camera, not the player: they part in the spectator's and the film's views.
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        long t0 = System.nanoTime();
        read(level, BlockPos.containing(eye), t0);
        readMs = 0.95 * readMs + 0.05 * (System.nanoTime() - t0) / 1e6;
        if (!mist.drawn) {
            near.clear();
            return;
        }
        if (level.getGameTime() % WEIGH == 0) weigh(eye);
        if (!near.isEmpty()) send(mc, level, mist);
    }

    /** Reads on through the chunks round the camera for as long as a tick allows. */
    private static void read(ClientLevel level, BlockPos eye, long t0) {
        if (rest > 0) {
            // Another place altogether, after a teleport, is not waited for.
            if (Math.abs((eye.getX() >> 4) - centreX) + Math.abs((eye.getZ() >> 4) - centreZ) > 2) rest = 0;
            else rest--;
            if (rest > 0) return;
        }
        if (next == 0) {
            centreX = eye.getX() >> 4;
            centreZ = eye.getZ() >> 4;
        }
        for (int k = 0; k < CHUNKS && next < RINGS.length; k++) {
            int cx = centreX + RINGS[next], cz = centreZ + RINGS[next + 1];
            next += 2;
            LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
            if (chunk != null) {
                List<Column> found = columns(level, chunk);
                long key = ChunkPos.asLong(cx, cz);
                if (!found.isEmpty()) {
                    reading.put(key, found);
                    // Seen at once, not after the round.
                    chunks.put(key, found);
                } else {
                    chunks.remove(key);
                }
            }
            if (System.nanoTime() - t0 > BUDGET) break;
        }
        if (next >= RINGS.length) {
            // The round is done: what was not met in it is out of reach or gone.
            chunks = reading;
            reading = new Long2ObjectOpenHashMap<>();
            next = 0;
            rest = REST;
        }
    }

    /** Is told of a column of falling water: the block over its pool, how high it falls, and the way out of it. */
    interface Foot {
        void at(int x, int y, int z, int height, float outX, float outZ);
    }

    /** Tells {@code foot} of the columns read that fall {@code least} blocks or more, within {@code reach} of a place. */
    static void feet(double x, double z, double reach, int least, Foot foot) {
        for (List<Column> list : chunks.values()) {
            for (Column c : list) {
                double dx = c.x + 0.5 - x, dz = c.z + 0.5 - z;
                if (c.height >= least && dx * dx + dz * dz <= reach * reach) foot.at(c.x, c.y, c.z, c.height, c.outX, c.outZ);
            }
        }
    }

    private static boolean falls(BlockState s) {
        return falls(s.getFluidState());
    }

    /** Whether this is a river's water hung down a step: falling, and not let out to run by a player's digging. */
    private static boolean falls(FluidState f) {
        return f.getType() instanceof RiverWaterFluid && f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING)
                && !RiverWaterFluid.running(f);
    }

    /** The columns of a chunk's falls that throw up mist. */
    private static List<Column> columns(ClientLevel level, LevelChunk chunk) {
        List<Column> out = List.of();
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = sections.length - 1; i >= 0; i--) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(WaterfallMist::falls)) continue;
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 15; y >= 0; y--) {
                        if (!falls(section.getFluidState(x, y, z))) continue;
                        int wx = chunk.getPos().getMinBlockX() + x, wz = chunk.getPos().getMinBlockZ() + z, top = y0 + y;
                        int foot = top;
                        while (foot > level.getMinBuildHeight() && falls(chunk.getFluidState(m.set(wx, foot - 1, wz)))) foot--;
                        y = foot - y0;
                        // The head of it is in the section above, and was measured from there.
                        if (falls(chunk.getFluidState(m.set(wx, top + 1, wz)))) continue;
                        Column c = top - foot + 1 < FallMistRules.LEAST_FALL ? null : column(level, wx, foot, top, wz, m);
                        if (c == null) continue;
                        if (out.isEmpty()) out = new ArrayList<>();
                        out.add(c);
                    }
                }
            }
        }
        return out;
    }

    /** A column of falling water from {@code top} down to {@code foot}, or null where it has no face, company or sky. */
    private static Column column(ClientLevel level, int x, int foot, int top, int z, BlockPos.MutableBlockPos m) {
        // The pool may stand over the lowest of the falling water: up to where its face is in the open.
        for (int y = foot; y <= foot + 2 && top - y + 1 >= FallMistRules.LEAST_FALL; y++) {
            int ox = 0, oz = 0, open = 0, company = 0, sky = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    BlockState s = level.getBlockState(m.set(x + dx, y, z + dz));
                    if (falls(s)) {
                        company++;
                    } else if ((dx == 0 || dz == 0) && s.getFluidState().isEmpty() && !s.canOcclude()) {
                        open++;
                        ox += dx;
                        oz += dz;
                        sky = Math.max(sky, level.getBrightness(LightLayer.SKY, m));
                    }
                }
            }
            if (open == 0) continue;
            if (company == 0 || sky < LEAST_SKY) return null;
            Vec3 way = new Vec3(ox, 0, oz);
            if (ox == 0 && oz == 0) {
                FluidState f = level.getFluidState(m.set(x, y, z));
                way = RiverWaterFluid.way(f.getValue(RiverWaterFluid.FLOW));
            }
            way = way.normalize();
            return new Column(x, y, z, top - y + 1, (float) way.x, (float) way.z);
        }
        return null;
    }

    /** What each column within reach asks for, from where the camera now is. */
    private static void weigh(Vec3 eye) {
        near.clear();
        double puffs = 0, drops = 0;
        for (List<Column> list : chunks.values()) {
            for (Column c : list) {
                double dx = c.x + 0.5 - eye.x, dz = c.z + 0.5 - eye.z;
                // A high fall is seen as well from its lip as from its foot.
                double dy = Math.max(0, Math.max(c.y - eye.y, eye.y - (c.y + c.height)));
                double far = Math.sqrt(dx * dx + dy * dy + dz * dz), share = FallMistRules.near(far);
                if (share <= 0) continue;
                int n = near.size();
                if (n == puffSums.length) {
                    puffSums = java.util.Arrays.copyOf(puffSums, 2 * n);
                    dropSums = java.util.Arrays.copyOf(dropSums, 2 * n);
                }
                puffSums[n] = puffs += share * FallMistRules.puffs(c.height);
                dropSums[n] = drops += far < DROPS_WITHIN ? 1 : 0;
                near.add(c);
            }
        }
    }

    private static void send(Minecraft mc, ClientLevel level, ClientConfig.WaterfallMist mist) {
        RandomSource rnd = level.random;
        ParticleStatus status = mc.options.particles().get();
        double factor = mist.share * SteamBillow.particleFactor(status == ParticleStatus.ALL ? 0 : status == ParticleStatus.DECREASED ? 1 : 2);
        int n = near.size();
        owedPuffs += FallMistRules.perTick(puffSums[n - 1], factor, mist.cap);
        for (; owedPuffs >= 1; owedPuffs--) {
            if (FallMistParticle.puffs(level) >= mist.cap) continue;
            Column c = near.get(FallMistRules.pick(puffSums, n, rnd.nextDouble()));
            // Out in front of the water, off the pool and some way up the foot of a high fall, most of it low.
            double out = 0.3 + 1.2 * rnd.nextDouble(), up = rnd.nextDouble();
            double speed = (0.09 + 0.012 * Math.min(20, c.height)) * (0.3 + 1.2 * rnd.nextDouble()), side = (rnd.nextDouble() - 0.5) * 0.08;
            FallMistParticle.puff(level, c.x + rnd.nextDouble() + c.outX * out,
                    c.y + 0.1 + up * up * FallMistRules.startsWithin(c.height), c.z + rnd.nextDouble() + c.outZ * out,
                    c.outX * speed - c.outZ * side, 0.015 + 0.035 * rnd.nextDouble(), c.outZ * speed + c.outX * side, c.height);
        }
        // A drop from a column once in some twenty ticks, held to the drops' own cap.
        owedDrops += Math.min(dropSums[n - 1] * 0.05 * factor, mist.drops / 25.0);
        for (; owedDrops >= 1; owedDrops--) {
            int k = FallMistRules.pick(dropSums, n, rnd.nextDouble());
            if (k < 0 || FallMistParticle.drops(level) >= mist.drops) continue;
            Column c = near.get(k);
            double speed = 0.04 + 0.08 * rnd.nextDouble();
            FallMistParticle.drop(level, c.x + 0.5 + c.outX * 0.6 + (rnd.nextDouble() - 0.5) * (1 - Math.abs(c.outX)),
                    c.y + c.height - 0.3 * rnd.nextDouble(), c.z + 0.5 + c.outZ * 0.6 + (rnd.nextDouble() - 0.5) * (1 - Math.abs(c.outZ)),
                    c.outX * speed + (rnd.nextDouble() - 0.5) * 0.03, 0.05 * rnd.nextDouble(),
                    c.outZ * speed + (rnd.nextDouble() - 0.5) * 0.03, Math.min(50, 8 + 3 * c.height));
        }
    }

    // === Under a shader pack ================================================

    /** The puffs as the mod's late layer draws them (see {@link PuffLayer}), and those kept to be filled again each frame. */
    private static final PuffLayer LAYER = new PuffLayer(2000);
    private static final List<PuffLayer.Puff> KEPT = new ArrayList<>();
    /**
     * How much more solid a puff is there: the layer's sprites are soft at the edge where the campfire's are whole. Over
     * the layer's own share for a trail of smoke.
     */
    private static final float LATE_SOLID = 2.0f / 0.62f;

    /**
     * Under a shader pack, after the level: the puffs the particle engine found in view ({@link FallMistParticle#late}),
     * laid over the pack's finished picture as the bombs' trails are, behind whatever the level drew nearer.
     */
    static void render(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        List<FallMistParticle> late = FallMistParticle.late();
        if (!late.isEmpty()) {
            float partial = event.getPartialTick();
            Vec3 eye = event.getCamera().getPosition();
            LAYER.puffs.clear();
            for (int i = 0; i < late.size() && i < LAYER.most(); i++) {
                FallMistParticle m = late.get(i);
                if (i == KEPT.size()) KEPT.add(new PuffLayer.Puff());
                PuffLayer.Puff p = KEPT.get(i);
                p.x = m.at(0, true);
                p.y = m.at(1, true);
                p.z = m.at(2, true);
                p.vx = m.at(0, false) - p.x;
                p.vy = m.at(1, false) - p.y;
                p.vz = m.at(2, false) - p.z;
                p.from = p.to = m.halfWidth();
                // Its own fading is reckoned already: held at the age the layer draws whole.
                p.age = 40;
                p.life = 100;
                p.trail = true;
                p.variant = m.look(6);
                p.strength = m.solid(eye) * LATE_SOLID;
                float shade = 0.35f + 0.65f * m.sky();
                p.tintR = 0.98f * shade;
                p.tintG = p.tintB = shade;
                LAYER.puffs.add(p);
            }
            LAYER.render(event.getCamera(), event.getProjectionMatrix(), partial, ClientCalderaPreview::sceneDepthNow);
        }
        FallMistParticle.lateDone();
    }

    /** The mist's figures on the debug screen (F3), only while it is open. */
    @SubscribeEvent
    public static void onDebugText(net.minecraftforge.client.event.CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.options.renderDebug || of == null) return;
        ClientConfig.WaterfallMist mist = setting();
        if (!mist.drawn) return;
        int highest = 0;
        for (Column c : near) highest = Math.max(highest, c.height);
        event.getLeft().add("Waterfall mist: " + near.size() + " columns of falling water, highest " + highest + ", "
                + FallMistParticle.puffs(mc.level) + " puffs (cap " + mist.cap + "), " + FallMistParticle.drops(mc.level) + " drops (cap "
                + mist.drops + "), " + String.format(java.util.Locale.ROOT, "%.3f ms a tick reading", readMs));
    }
}
