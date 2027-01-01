// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.client.particle.FallFoamRules;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * Foam lying on the rivers, drawn on the water rather than thrown up as particles: thick at the foot of every fall
 * down a step and for a few blocks after it, streaks on the fast water above a step and along the banks, a little more
 * in rain, none on still water. Under a fall of five blocks and more the foam goes further down the river, and is seen
 * from as far off as the fall's mist is ({@link FallFoamRules}).
 *
 * <p>Drawn the way the game draws everything, in pixels: sixteen to a block's side, each one foam or not, with a hard
 * edge, in three shades -- white, a light grey, and at its fringe a white gone the colour of the water -- and carried
 * down the current a whole pixel at a time. A smooth sheet with soft edges, the first way it was drawn, looked like
 * nothing else in the world round it. In cold country the foam is less and takes more of the water's colour, so that
 * it is not taken for snow. It lies on the water as the water is drawn and ends at a step's lip; at a fall it begins at
 * the falling water's own face, where the game lifts the pool's surface to meet it ({@link #corners}).</p>
 *
 * <p>The water round the player is read every half second, the pixels laid out every tick from that, and drawn each
 * frame lit as the water there is and fogged as particles are, from what was sent to the graphics card that tick.
 * The shades are set colours on vanilla's own blank texture: no texture of the mod's. Nothing here is the server's.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class RiverFoamMesh {

    private RiverFoamMesh() {}

    /** How far round the player the rivers are read. */
    private static final int RADIUS = 24, HEIGHT_REACH = 40, ACROSS = 2 * RADIUS + 1;
    /**
     * The reading goes round and round, some of it each tick, so that no one tick bears it whole: so many ticks for the
     * columns, then so many for the look of the blocks that carry foam (their light, colour and slope).
     */
    private static final int COLUMN_TICKS = 12, LOOK_TICKS = 4;
    /** A block's look is made out anew one round in this many, and kept in between while its water stands as it did. */
    private static final int KEPT_ROUNDS = 2;
    /** Within this many blocks of the player the foam is laid out pixel by pixel; past it, two pixels to a side or four. */
    private static final int FINE = 14;
    /** Pixels to a block's side, as the game's textures. */
    private static final int PX = 16;
    /** The most blocks of foam under high falls that are drawn past {@link #RADIUS}, the nearest first. */
    private static final int FAR_MOST = 600;
    /** How much of the foam there is, all told: less than the sheet had, which covered too much of the water. */
    private static final float SHARE = 0.8f;
    /** Foam in cold country, against the rest. */
    private static final float COLD = 0.7f;
    private static final ResourceLocation WHITE = new ResourceLocation("textures/misc/white.png");

    /**
     * One block of water with foam to be seen on it: where its surface is; how much foam at its four corners (north
     * west, north east, south west, south east), and which way and how fast it goes there, pixels a tick, east then
     * south for each; how it is lit; whether a fall comes down on it or right beside it; and whether its foam is a high
     * fall's, drawn from further off. {@code rise} is how far the drawn surface stands over {@code top} at the corners,
     * null where it is level.
     */
    private record Spot(int x, int z, float top, float[] amount, float[] way, int light, boolean fall, int water,
                        boolean cold, boolean high, float[] rise) {}

    /** What a round of reading finds of a column: its foam, its surface, and the way its foam goes, pixels a tick. */
    private record Cell(float amount, float top, float east, float south, int y, boolean high) {}

    private static List<Spot> spots = List.of();
    /** The round of reading in hand: where it stands, round which block, and what it has found. */
    private static int round, roundTick, roundX, roundY, roundZ;
    private static Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
    /** The heights at which water falls into the round's columns, MIN_VALUE for none: still water goes out from those. */
    private static final int[] feet = new int[ACROSS * ACROSS];
    private static Long2LongOpenHashMap churned = new Long2LongOpenHashMap();
    private static List<Cell> wanted = List.of();
    private static long[] wantedAt = new long[0];
    private static List<Spot> looked = new ArrayList<>();
    private static final Long2ObjectOpenHashMap<Spot> known = new Long2ObjectOpenHashMap<>();
    /** The pixels to draw, laid out every tick: per run of foam pixels along a row, x0 z0 x1 z1 r g b a light
     * and the height at its corners, x0 z0, x0 z1, x1 z1, x1 z0. */
    private static FloatArrayList runs = new FloatArrayList(), spare = new FloatArrayList();
    private static final int STRIDE = 13;
    /** As high as the two patterns together stand over a pixel but for a speck now and then. */
    private static final float HIGHEST = 0.98f;
    /** Foam thinner than this nowhere shows: the pattern seldom stands so high. */
    private static final float THINNEST = 0.15f;

    /** Nothing known of any foam: the level it lay in is gone, or it is not drawn. */
    static void forget() {
        spots = List.of();
        known.clear();
        roundTick = 0;
        runs.clear();
        laid = false;
        meshQuads = 0;
    }

    /** Whether the foam is drawn this way: on, and not as particles. */
    public static boolean on() {
        return ClientConfig.RIVER_FOAM.get() && ClientConfig.RIVER_FOAM_SHEET.get();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || !on()) {
            forget();
            return;
        }
        // A paused game's clock stands: on an even tick the same pixels were laid out and sent anew all the while.
        if (mc.isPaused()) return;
        long now = level.getGameTime();
        long s0 = System.nanoTime();
        read(level, mc.player.blockPosition());
        readMs = 0.95 * readMs + 0.05 * (System.nanoTime() - s0) / 1e6;
        // Laid out ten times a second, as the game's own water steps through its frames: every tick, laying the pixels
        // out and sending them to the graphics card took a busy river two milliseconds and more of the render thread.
        if ((now & 1) != 0) return;
        long t0 = System.nanoTime();
        layX = mc.player.getBlockX();
        layZ = mc.player.getBlockZ();
        lay(now, mc.player.getX(), mc.player.getZ(), mc.gameRenderer.getMainCamera());
        layMs = 0.95 * layMs + 0.05 * (System.nanoTime() - t0) / 1e6;
        laid = true;
    }

    /**
     * The pixels as the graphics card holds them, sent once a tick when they are laid out and drawn from there every
     * frame. Building the quads afresh every frame cost a busy river three to four milliseconds a frame in a large pack.
     * Their corners are kept from {@link #originX}, {@link #originZ}, near the player, so a float holds them exactly.
     */
    private static com.mojang.blaze3d.vertex.VertexBuffer mesh;
    private static boolean laid;
    private static int meshQuads;
    private static int originX, originZ;
    /** The block the runs laid last are counted from: a float holds a world's far coordinates to an eighth or worse. */
    private static int layX, layZ;

    /** Sends this tick's pixels to the graphics card. */
    private static void upload(FloatArrayList draw) {
        originX = layX;
        originZ = layZ;
        int n = draw.size() / STRIDE;
        meshQuads = n;
        if (n == 0) return;
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        float[] v = draw.elements();
        for (int k = 0; k < n; k++) {
            int o = k * STRIDE;
            float x0 = v[o], z0 = v[o + 1], x1 = v[o + 2], z1 = v[o + 3];
            float r = v[o + 4], g = v[o + 5], bl = v[o + 6], a = v[o + 7];
            int light = Float.floatToRawIntBits(v[o + 8]);
            vertex(b, x0, v[o + 9], z0, r, g, bl, a, light);
            vertex(b, x0, v[o + 10], z1, r, g, bl, a, light);
            vertex(b, x1, v[o + 11], z1, r, g, bl, a, light);
            vertex(b, x1, v[o + 12], z0, r, g, bl, a, light);
        }
        if (mesh == null) mesh = new com.mojang.blaze3d.vertex.VertexBuffer(com.mojang.blaze3d.vertex.VertexBuffer.Usage.DYNAMIC);
        mesh.bind();
        mesh.upload(b.end());
        com.mojang.blaze3d.vertex.VertexBuffer.unbind();
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** One tick's share of the reading of the river surface round the player and of how much foam lies on each block. */
    private static void read(ClientLevel level, BlockPos at) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        if (roundTick == 0) {
            round++;
            roundX = at.getX();
            roundY = at.getY();
            roundZ = at.getZ();
            cells = new Long2ObjectOpenHashMap<>();
            churned = churn(level, at, m);
            looked.clear();
        }
        if (roundTick < COLUMN_TICKS) {
            float rain = LocalWeather.active() ? LocalWeather.rain(1f) : level.getRainLevel(1f);
            for (int i = roundTick * ACROSS / COLUMN_TICKS; i < (roundTick + 1) * ACROSS / COLUMN_TICKS; i++) {
                for (int k = 0; k < ACROSS; k++) column(level, roundX - RADIUS + i, roundZ - RADIUS + k, i * ACROSS + k, rain, m);
            }
            if (++roundTick == COLUMN_TICKS) gather(level, m);
            return;
        }
        int part = roundTick - COLUMN_TICKS, n = wanted.size();
        for (int i = part * n / LOOK_TICKS; i < (part + 1) * n / LOOK_TICKS; i++) look(level, wantedAt[i], wanted.get(i), m);
        if (++roundTick < COLUMN_TICKS + LOOK_TICKS) return;
        roundTick = 0;
        spots = looked;
        looked = new ArrayList<>();
        known.clear();
        for (Spot s : spots) known.put(key(s.x(), s.z()), s);
    }

    /** Reads one column: its open water and the foam on it, if it has any. */
    private static void column(ClientLevel level, int x, int z, int index, float rain, BlockPos.MutableBlockPos m) {
        feet[index] = Integer.MIN_VALUE;
        int y = surface(level, x, z, m);
        if (y == Integer.MIN_VALUE || Math.abs(y - roundY) > HEIGHT_REACH) return;
        FluidState f = level.getFluidState(m.set(x, y, z));
        if (!f.hasProperty(RiverWaterFluid.FLOW)) return;
        boolean under = fallInto(level, x, y, z, m);
        if (under) feet[index] = y;
        long churn = churned.get(key(x, z));
        float high = churn != 0 && churnY(churn) == y ? churnAmount(churn) : 0f;
        int flow = RiverWaterFluid.runningWay(level, m.set(x, y, z), f);
        Vec3 way = RiverWaterFluid.way(flow);
        cell(level, x, y, z, f, Math.max(high, foam(level, x, y, z, under, way, flow, rain, m)), high > 0f, way, m);
    }

    /** Puts down what was found of a column: its foam, and which way the river takes it (a mod may say so: see the API). */
    private static void cell(ClientLevel level, int x, int y, int z, FluidState f, float a, boolean high, Vec3 way,
                             BlockPos.MutableBlockPos m) {
        a *= SHARE;
        // Only what may be seen is asked its climate: most of a river carries a trace of foam that never shows.
        if (a >= THINNEST && level.getBiome(m.set(x, y, z)).value().coldEnoughToSnow(m)) a *= COLD;
        if (a < 0.02f) return;
        // At the water's drawn height: a mod's hook may draw it under the block's own (see the API).
        float drawn = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.surface(level, m.set(x, y, z), f);
        float top = y + (Float.isNaN(drawn) ? f.getHeight(level, m.set(x, y, z)) : drawn);
        cells.put(key(x, z), new Cell(a, top, (float) way.x * FULL_WAY, (float) way.z * FULL_WAY, y, high));
    }

    /**
     * All columns read: the high falls further off are added, still water by a fall is given its way, and the blocks
     * foam is to be seen on are picked out for {@link #look}.
     */
    private static void gather(ClientLevel level, BlockPos.MutableBlockPos m) {
        // The high falls further off: their foam alone.
        List<long[]> far = new ArrayList<>();
        for (Long2LongMap.Entry e : churned.long2LongEntrySet()) {
            int dx = (int) (e.getLongKey() >> 32) - roundX, dz = (int) e.getLongKey() - roundZ;
            if (Math.abs(dx) > RADIUS || Math.abs(dz) > RADIUS) far.add(new long[] {e.getLongKey(), e.getLongValue(), (long) dx * dx + (long) dz * dz});
        }
        far.sort(java.util.Comparator.comparingLong(c -> c[2]));
        for (int i = 0; i < far.size() && i < FAR_MOST; i++) {
            int x = (int) (far.get(i)[0] >> 32), y = churnY(far.get(i)[1]), z = (int) far.get(i)[0];
            FluidState f = level.getFluidState(m.set(x, y, z));
            cell(level, x, y, z, f, churnAmount(far.get(i)[1]), true, RiverWaterFluid.way(RiverWaterFluid.runningWay(level, m, f)), m);
        }
        for (var e : cells.long2ObjectEntrySet()) {
            Cell c = e.getValue();
            if (c.east() != 0f || c.south() != 0f || c.amount() < THINNEST) continue;
            // A lake's water has no way of its own: the foam at the foot of a step into one goes out from the fall.
            int i = (int) (e.getLongKey() >> 32) - roundX + RADIUS, k = (int) e.getLongKey() - roundZ + RADIUS;
            double[] out = FallFoamRules.outward((dx, dz) -> i + dx >= 0 && k + dz >= 0 && i + dx < ACROSS && k + dz < ACROSS
                    && feet[(i + dx) * ACROSS + k + dz] == c.y());
            if (out != null) e.setValue(new Cell(c.amount(), c.top(), (float) out[0] * FULL_WAY, (float) out[1] * FULL_WAY, c.y(), c.high()));
        }
        List<Cell> seen = new ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongArrayList where = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (var e : cells.long2ObjectEntrySet()) {
            int x = (int) (e.getLongKey() >> 32), z = (int) e.getLongKey();
            float at = e.getValue().top();
            // Too thin at every corner for the pattern ever to stand over it: nothing to lay out.
            if (corner(x, z, at) < THINNEST && corner(x + 1, z, at) < THINNEST && corner(x, z + 1, at) < THINNEST
                    && corner(x + 1, z + 1, at) < THINNEST) continue;
            seen.add(e.getValue());
            where.add(e.getLongKey());
        }
        wanted = seen;
        wantedAt = where.toLongArray();
    }

    /** Makes out how a block with foam on it looks, or keeps what was made out a round or two ago. */
    private static void look(ClientLevel level, long where, Cell c, BlockPos.MutableBlockPos m) {
        int x = (int) (where >> 32), y = c.y(), z = (int) where;
        // Under the falling water itself nothing of the foam is seen, the fall's own face stands before it: its amount
        // is there for the blocks beside it to blend with, and nothing is drawn.
        if (fallInto(level, x, y, z, m)) return;
        float[] amount = new float[4], way = new float[8];
        for (int k = 0; k < 4; k++) {
            amount[k] = corner(x + (k & 1), z + (k >> 1), c.top());
            corner(x + (k & 1), z + (k >> 1), c.top(), way, 2 * k);
        }
        Spot was = known.get(where);
        if (was != null && was.top() == c.top() && was.high() == c.high() && ((x + 3 * z + round) & (KEPT_ROUNDS - 1)) != 0) {
            looked.add(new Spot(x, z, was.top(), amount, way, was.light(), was.fall(), was.water(), was.cold(), was.high(), was.rise()));
            return;
        }
        FluidState f = level.getFluidState(m.set(x, y, z));
        if (!f.is(FluidTags.WATER)) return;
        looked.add(new Spot(x, z, c.top(), amount, way, LevelRenderer.getLightColor(level, m.set(x, y + 1, z)),
                c.high() && c.amount() >= CHURNED * SHARE * COLD || besideFall(level, x, y, z, m),
                BiomeColors.getAverageWaterColor(level, m.set(x, y, z)),
                level.getBiome(m.set(x, y, z)).value().coldEnoughToSnow(m), c.high(), corners(level, x, y, z, f, c.top() - y, m)));
    }

    /** Whether falling water stands right against this block's side: the first water of the pool to be seen at a fall. */
    private static boolean besideFall(ClientLevel level, int x, int y, int z, BlockPos.MutableBlockPos m) {
        return fallInto(level, x + 1, y, z, m) || fallInto(level, x - 1, y, z, m) || fallInto(level, x, y, z + 1, m)
                || fallInto(level, x, y, z - 1, m);
    }

    /**
     * How far the water's surface is drawn over its own height at a block's four corners (north west, north east, south
     * west, south east), or null where it is level: the game's own reckoning (LiquidBlockRenderer). Water with water
     * over it is drawn to the block's very top, and any corner it touches is lifted there, so the pool's first block
     * beside a fall slopes up to the falling water's foot by a ninth of a block. Foam laid level on it was under that
     * slope and not seen, and began a whole block after the fall.
     */
    private static float[] corners(ClientLevel level, int x, int y, int z, FluidState f, float own, BlockPos.MutableBlockPos m) {
        boolean lifted = false;
        for (int dx = -1; dx <= 1 && !lifted; dx++) {
            for (int dz = -1; dz <= 1 && !lifted; dz++) {
                if (dx != 0 || dz != 0) lifted = level.getFluidState(m.set(x + dx, y + 1, z + dz)).is(FluidTags.WATER);
            }
        }
        if (!lifted) return null;
        float north = drawn(level, x, y, z - 1, f, m), south = drawn(level, x, y, z + 1, f, m);
        float west = drawn(level, x - 1, y, z, f, m), east = drawn(level, x + 1, y, z, f, m);
        float[] rise = {corner(level, x - 1, y, z - 1, f, own, north, west, m) - own,
                corner(level, x + 1, y, z - 1, f, own, north, east, m) - own,
                corner(level, x - 1, y, z + 1, f, own, south, west, m) - own,
                corner(level, x + 1, y, z + 1, f, own, south, east, m) - own};
        for (float r : rise) if (Math.abs(r) > 0.002f) return rise;
        return null;
    }

    /** The surface's height at the corner toward a diagonal neighbour, from the block's own height and its two sides'. */
    private static float corner(ClientLevel level, int x, int y, int z, FluidState f, float own, float a, float b,
                                BlockPos.MutableBlockPos m) {
        if (a >= 1f || b >= 1f) return 1f;
        float across = a > 0f || b > 0f ? drawn(level, x, y, z, f, m) : -1f;
        if (across >= 1f) return 1f;
        float sum = 0f, weight = 0f;
        for (float h : new float[] {across, own, a, b}) {
            if (h < 0f) continue;
            float w = h >= 0.8f ? 10f : 1f;
            sum += h * w;
            weight += w;
        }
        return sum / weight;
    }

    /** How high the water of a block is drawn before its corners are blended: 0 in the open air, -1 for a solid block. */
    private static float drawn(ClientLevel level, int x, int y, int z, FluidState f, BlockPos.MutableBlockPos m) {
        BlockState state = level.getBlockState(m.set(x, y, z));
        FluidState there = state.getFluidState();
        if (!f.getType().isSame(there.getType())) return state.isSolid() ? -1f : 0f;
        float hook = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.surface(level, m, there);
        return Float.isNaN(hook) ? there.getHeight(level, m) : hook;
    }

    /** From this much of a high fall's foam on the water is the churned clots of its foot, not the clumps carried off. */
    private static final float CHURNED = 0.8f;

    private static int churnY(long under) {
        return (int) (under >> 32);
    }

    private static float churnAmount(long under) {
        return Float.intBitsToFloat((int) under);
    }

    /**
     * The foam the high falls within {@link FallFoamRules#REACH} lay on their pools, by column: the water's y in the high
     * half, how much foam in the low. It goes out from the face of each column of falling water, then with the current,
     * and stops where the pool ends or steps down.
     */
    private static Long2LongOpenHashMap churn(ClientLevel level, BlockPos at, BlockPos.MutableBlockPos m) {
        Long2LongOpenHashMap churn = new Long2LongOpenHashMap();
        WaterfallMist.feet(at.getX() + 0.5, at.getZ() + 0.5, FallFoamRules.REACH, FallFoamRules.LEAST_FALL, (x, over, z, height, outX, outZ) -> {
            int y = over - 1;
            if (Math.abs(y - at.getY()) > HEIGHT_REACH) return;
            // The foot itself, under the curtain, so that the foam does not thin out against the falling water.
            pool(level, churn, x, y, z, FallFoamRules.amount(height, 0), m);
            double px = x + 0.5, pz = z + 0.5, wx = outX, wz = outZ;
            for (int k = 1; k <= FallFoamRules.reach(height); k++) {
                px += wx;
                pz += wz;
                int cx = Mth.floor(px), cz = Mth.floor(pz);
                float a = FallFoamRules.amount(height, k);
                if (!pool(level, churn, cx, y, cz, a, m)) return;
                int sx = (int) Math.round(-wz), sz = (int) Math.round(wx);
                pool(level, churn, cx + sx, y, cz + sz, FallFoamRules.SIDE * a, m);
                pool(level, churn, cx - sx, y, cz - sz, FallFoamRules.SIDE * a, m);
                int flow = RiverWaterFluid.runningWay(level, m.set(cx, y, cz), level.getFluidState(m));
                if (flow > 0) {
                    Vec3 way = RiverWaterFluid.way(flow);
                    wx = way.x;
                    wz = way.z;
                }
            }
        });
        return churn;
    }

    /** Lays foam on a column where a river's water stands open at {@code y}, or under a fall; whether it does. */
    private static boolean pool(ClientLevel level, Long2LongOpenHashMap churn, int x, int y, int z, float a, BlockPos.MutableBlockPos m) {
        FluidState f = level.getFluidState(m.set(x, y, z));
        if (!f.hasProperty(RiverWaterFluid.FLOW) || falling(f)) return false;
        FluidState over = level.getFluidState(m.set(x, y + 1, z));
        if (!over.isEmpty() && !falling(over)) return false;
        long was = churn.get(key(x, z));
        if (was == 0 || churnAmount(was) < a) churn.put(key(x, z), (long) y << 32 | Float.floatToRawIntBits(a) & 0xFFFFFFFFL);
        return true;
    }

    /**
     * The water's surface in a column: the top of the water that is not falling, under any curtain falling into it.
     * MIN_VALUE where the column's top is not water.
     */
    private static int surface(ClientLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        FluidState f = level.getFluidState(m.set(x, y, z));
        if (!f.is(FluidTags.WATER)) return Integer.MIN_VALUE;
        // As far as a fall may be high: the foot of one over six blocks high was taken for no water at all, and the foam
        // before it thinned out to nothing against it.
        for (int i = 0; i < HEIGHT_REACH && falling(f); i++) {
            y--;
            f = level.getFluidState(m.set(x, y, z));
        }
        return f.is(FluidTags.WATER) && !falling(f) ? y : Integer.MIN_VALUE;
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}, NONE = {};

    /** How much foam lies on the water at a block, 0 to 1. */
    private static float foam(ClientLevel level, int x, int y, int z, boolean under, Vec3 way, int flow, float rain, BlockPos.MutableBlockPos m) {
        float a = 0f;
        // The foot of a fall, and the reach after it.
        if (under) a = 1f;
        if (flow > 0) {
            for (int k = 1; k <= FallFoamRules.afterMost() && a < FallFoamRules.after(k); k++) {
                int ux = x - (int) Math.round(way.x * k), uz = z - (int) Math.round(way.z * k);
                if (fallInto(level, ux, y, uz, m)) a = Math.max(a, FallFoamRules.after(k));
            }
        }
        // Beside a fall the churned water spreads a little.
        if (a < 0.45f) {
            for (int dx = -1; dx <= 1 && a < 0.45f; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0 || dz != 0) && fallInto(level, x + dx, y, z + dz, m)) {
                        a = Math.max(a, 0.45f);
                        break;
                    }
                }
            }
        }
        if (flow == 0) return a;
        // The fast water above a step: the next block down the current is lower.
        int nx = x + (int) Math.round(way.x), nz = z + (int) Math.round(way.z);
        FluidState next = level.getFluidState(m.set(nx, y, nz));
        if (!next.is(FluidTags.WATER) || falling(next)) a = Math.max(a, 0.25f);
        // Along a bank or round a rock in the current: a thin line.
        for (int[] d : a >= 0.25f ? NONE : SIDES) {
            BlockState s = level.getBlockState(m.set(x + d[0], y, z + d[1]));
            if (!s.isAir() && s.getFluidState().isEmpty() && s.isCollisionShapeFullBlock(level, m)) {
                a = Math.max(a, 0.25f);
                break;
            }
        }
        return Math.max(a, 0.04f + 0.1f * rain);
    }

    /** Whether water falls into this block from over it: the foot of a curtain down a step. */
    private static boolean fallInto(ClientLevel level, int x, int y, int z, BlockPos.MutableBlockPos m) {
        return falling(level.getFluidState(m.set(x, y + 1, z)));
    }

    private static boolean falling(FluidState f) {
        return f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING);
    }

    // === The pixels ========================================================

    /** How far the foam goes down a river, pixels a tick: a block and a bit a second. */
    private static final float FULL_WAY = 0.9f;
    /** Ticks after which the pattern is taken up afresh where the current has it (see {@link #lay}). */
    private static final int CARRIED = 32;

    /**
     * Lays out this tick's foam pixels. For every block read, each of its sixteen by sixteen pixels is foam where the
     * pattern there, carried down the current to now, stands over what the foam's amount at that pixel lets through;
     * its shade is from how far over. Neighbouring foam pixels along a row are one run, drawn as one quad.
     *
     * <p>The way and speed are blended from block to block as the amount is, so a pattern carried on for ever would be
     * drawn out into streaks where they differ. It is carried for {@link #CARRIED} ticks and then taken up afresh; two
     * of them half that apart lie over one another, each at its fullest half way and nothing as it is taken up.</p>
     */
    private static void lay(long now, double px, double pz, Camera camera) {
        FloatArrayList out = spare;
        out.clear();
        int into1 = (int) (now % CARRIED), into2 = (int) ((now + CARRIED / 2) % CARRIED);
        int turn1 = (int) (now / CARRIED % 64) * 23, turn2 = (int) ((now + CARRIED / 2) / CARRIED % 64) * 23 + 37;
        float full1 = 1f - Math.abs(2f * into1 / CARRIED - 1f), full2 = 1f - full1;
        float even = 1f / Mth.sqrt(full1 * full1 + full2 * full2);
        org.joml.Vector3f ahead = camera.getLookVector();
        double flat = Math.hypot(ahead.x(), ahead.z());
        double cx = camera.getPosition().x, cz = camera.getPosition().z;
        for (Spot s : spots) {
            double far = (s.x() + 0.5 - px) * (s.x() + 0.5 - px) + (s.z() + 0.5 - pz) * (s.z() + 0.5 - pz);
            double reach = s.high() ? FallFoamRules.REACH : RADIUS;
            if (far > reach * reach) continue;
            // Well behind the eye, when it does not look steeply down or up: not laid out till it turns there.
            if (flat > 0.6 && (s.x() + 0.5 - cx) * ahead.x() + (s.z() + 0.5 - cz) * ahead.z() < -6 * flat) continue;
            // Further off, pixels two and then four to a side, as the game's textures are drawn coarser with distance: a quarter of the
            // work and of the quads there, where one pixel is hardly to be told from the next.
            int step = FallFoamRules.step(Math.sqrt(far), FINE);
            float a00 = s.amount()[0], a10 = s.amount()[1], a01 = s.amount()[2], a11 = s.amount()[3];
            float[] way = s.way();
            float[] pattern = s.fall() ? BLOBS : CLUMPS;
            int wr = s.water() >> 16 & 255, wg = s.water() >> 8 & 255, wb = s.water() & 255;
            float tint = s.cold() ? 0.45f : 0.2f;
            // On a surface folded at a corner the runs are kept short and each row its own, so that they follow the fold.
            boolean folded = folded(s.rise());
            above = 0;
            for (int j = 0; j < PX; j += step) {
                int run = -1, runShade = -1;
                if (folded) above = 0;
                here = 0;
                float fz = (j + 0.5f * step) / PX;
                float aw = Mth.lerp(fz, a00, a01), ae = Mth.lerp(fz, a10, a11);
                float ew = Mth.lerp(fz, way[0], way[4]), ee = Mth.lerp(fz, way[2], way[6]);
                float sw = Mth.lerp(fz, way[1], way[5]), se = Mth.lerp(fz, way[3], way[7]);
                int wz = s.z() * PX + j;
                for (int i = 0; i <= PX; i += step) {
                    int shade = -1;
                    if (i < PX) {
                        float fx = (i + 0.5f * step) / PX, a = Mth.lerp(fx, aw, ae);
                        if (a > 1f - HIGHEST) {
                            int wx = s.x() * PX + i;
                            float e = Mth.lerp(fx, ew, ee), t = Mth.lerp(fx, sw, se);
                            // Coarse pixels are carried a whole one of theirs at a time, or they flicker.
                            float n = 0.5f + even * (full1 * (at(pattern, wx, wz, e, t, into1, turn1, step) - 0.5f)
                                    + full2 * (at(pattern, wx, wz, e, t, into2, turn2, step) - 0.5f));
                            float over = n - (1f - a);
                            if (over > 0f) shade = over > 0.16f ? 0 : over > 0.06f ? 1 : 2;
                            // A speck here and there, as the game's own textures have.
                            if (shade == 0 && speck(wx, wz) < 0.12f) shade = 1;
                        }
                    }
                    if (shade == runShade && !(folded && run >= 0 && i - run >= FOLD_RUN)) continue;
                    if (run >= 0) place(out, s, run, i, j, step, runShade, wr, wg, wb, tint);
                    run = shade >= 0 ? i : -1;
                    runShade = shade;
                }
                // This row's runs are the ones the next row may carry on.
                System.arraycopy(hereRuns, 0, aboveRuns, 0, here * 4);
                above = here;
            }
        }
        spare = runs;
        runs = out;
    }

    /**
     * The runs of the row above in the block being laid out, and of this row, four ints each: first pixel, last pixel,
     * shade, and where its quad starts in the list. A run the same as one straight above it lengthens that quad down a
     * row instead of making one of its own: a fifth fewer quads for the graphics card, and the same pixels drawn.
     */
    private static final int[] aboveRuns = new int[4 * (PX + 1)], hereRuns = new int[4 * (PX + 1)];
    private static int above, here;

    /** One run of pixels of a shade: from pixel {@code i0} to {@code i1} along {@code rows} rows from row {@code j}. */
    private static void place(FloatArrayList out, Spot s, int i0, int i1, int j, int rows, int shade, int wr, int wg,
                              int wb, float tint) {
        for (int k = 0; k < above; k++) {
            if (aboveRuns[4 * k] != i0 || aboveRuns[4 * k + 1] != i1 || aboveRuns[4 * k + 2] != shade) continue;
            int at = aboveRuns[4 * k + 3];
            out.set(at + 3, s.z() - layZ + (j + rows) / (float) PX);
            out.set(at + 10, height(s, i0, j + rows));
            out.set(at + 11, height(s, i1, j + rows));
            keep(i0, i1, shade, at);
            return;
        }
        int at = out.size();
        emit(out, s, i0, i1, j, rows, shade, wr, wg, wb, tint);
        keep(i0, i1, shade, at);
    }

    private static void keep(int i0, int i1, int shade, int at) {
        hereRuns[4 * here] = i0;
        hereRuns[4 * here + 1] = i1;
        hereRuns[4 * here + 2] = shade;
        hereRuns[4 * here + 3] = at;
        here++;
    }

    /** The most pixels of one run on a folded surface. */
    private static final int FOLD_RUN = 4;

    /** Whether a surface's four corners lie in no one plane: it is drawn as two triangles with a fold between them. */
    private static boolean folded(float[] rise) {
        return rise != null && Math.abs(rise[0] + rise[3] - rise[1] - rise[2]) > 0.004f;
    }

    /**
     * How high the foam lies at a pixel's corner, pixels {@code i} and {@code j} into the block: a hundredth over the
     * water as it is drawn there. A renderer may fold a surface's two triangles along either diagonal, so the higher of
     * the two is taken.
     */
    private static float height(Spot s, int i, int j) {
        float y = s.top() + 0.01f;
        float[] r = s.rise();
        if (r == null) return y;
        float u = i / (float) PX, v = j / (float) PX;
        float one = v >= u ? r[0] + (r[2] - r[0]) * v + (r[3] - r[2]) * u : r[0] + (r[1] - r[0]) * u + (r[3] - r[1]) * v;
        float two = u + v <= 1f ? r[0] + (r[1] - r[0]) * u + (r[2] - r[0]) * v
                : r[3] + (r[2] - r[3]) * (1f - u) + (r[1] - r[3]) * (1f - v);
        return y + Math.max(one, two);
    }

    private static void emit(FloatArrayList out, Spot s, int i0, int i1, int j, int rows, int shade, int wr, int wg,
                             int wb, float tint) {
        float r, g, b, alpha;
        switch (shade) {
            case 0 -> { r = 0.94f; g = 0.96f; b = 0.97f; alpha = 0.9f; }
            case 1 -> { r = 0.80f; g = 0.85f; b = 0.88f; alpha = 0.8f; }
            default -> {
                // The fringe takes half the water's colour.
                r = 0.5f + 0.5f * wr / 255f; g = 0.5f + 0.5f * wg / 255f; b = 0.5f + 0.5f * wb / 255f; alpha = 0.55f;
            }
        }
        r = Mth.lerp(tint, r, wr / 255f);
        g = Mth.lerp(tint, g, wg / 255f);
        b = Mth.lerp(tint, b, wb / 255f);
        out.add(s.x() - layX + i0 / (float) PX);
        out.add(s.z() - layZ + j / (float) PX);
        out.add(s.x() - layX + i1 / (float) PX);
        out.add(s.z() - layZ + (j + rows) / (float) PX);
        out.add(r);
        out.add(g);
        out.add(b);
        out.add(alpha);
        out.add(Float.intBitsToFloat(s.light()));
        out.add(height(s, i0, j));
        out.add(height(s, i0, j + rows));
        out.add(height(s, i1, j + rows));
        out.add(height(s, i1, j));
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        if (!on()) {
            drawn = 0;
            drawMs *= 0.95;
            return;
        }
        long t0 = System.nanoTime();
        if (laid) {
            laid = false;
            upload(runs);
        }
        if (meshQuads == 0 || mesh == null) {
            // Nothing drawn costs nothing: the debug screen kept the last figure, a frame's cost with no foam at all.
            drawn = 0;
            drawMs *= 0.95;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(originX - cam.x, -cam.y, originZ - cam.z);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.setShaderTexture(0, WHITE);
        mesh.bind();
        mesh.drawWithShader(pose.last().pose(), event.getProjectionMatrix(), GameRenderer.getParticleShader());
        com.mojang.blaze3d.vertex.VertexBuffer.unbind();
        drawn = meshQuads;
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        pose.popPose();
        drawMs = 0.95 * drawMs + 0.05 * (System.nanoTime() - t0) / 1e6;
    }

    /**
     * How many blocks of the river carry foam round the player now, on the debug screen (F3). Forge asks for the debug
     * screen's lines every frame, open or not, and draws what it is given: only while it is open.
     */
    @SubscribeEvent
    public static void onDebugText(net.minecraftforge.client.event.CustomizeGuiOverlayEvent.DebugText event) {
        if (Minecraft.getInstance().level == null || !Minecraft.getInstance().options.renderDebug || !on()) return;
        int cold = 0;
        for (Spot s : spots) if (s.cold()) cold++;
        event.getLeft().add("River foam: " + spots.size() + " blocks (" + cold + " cold), " + drawn
                + " runs of pixels drawn, " + String.format(java.util.Locale.ROOT, "%.2f ms a tick reading, %.2f ms laying out, %.2f ms a frame", readMs, layMs, drawMs));
    }

    /** Runs drawn in the last frame, for the debug screen. */
    private static int drawn;
    /** What reading the river takes a tick, laying the pixels out each time and drawing them a frame, smoothed. */
    private static double readMs, layMs, drawMs;

    private static void vertex(BufferBuilder b, float x, float y, float z, float r, float g, float bl, float alpha, int light) {
        b.vertex(x, y, z).uv(0.5f, 0.5f).color(r, g, bl, alpha).uv2(light).endVertex();
    }

    /**
     * The foam at a block's corner: the mean of the four blocks that meet there, a block of water a step up or down
     * counted as none -- the foot of a fall does not spread its foam onto the lip above it.
     */
    private static float corner(int x, int z, float at) {
        return 0.25f * (level(x, z, at) + level(x - 1, z, at) + level(x, z - 1, at) + level(x - 1, z - 1, at));
    }

    private static float level(int x, int z, float at) {
        Cell c = cells.get(key(x, z));
        return c != null && Math.abs(c.top() - at) < 0.5f ? c.amount() : 0f;
    }

    /** The way of the foam at a block's corner, east and south into {@code way}: the mean of those blocks' that have any. */
    private static void corner(int x, int z, float at, float[] way, int into) {
        float east = 0f, south = 0f;
        int n = 0;
        for (int k = 0; k < 4; k++) {
            Cell c = cells.get(key(x - (k & 1), z - (k >> 1)));
            if (c == null || c.east() == 0f && c.south() == 0f || Math.abs(c.top() - at) >= 0.5f) continue;
            east += c.east();
            south += c.south();
            n++;
        }
        if (n == 0) return;
        way[into] = east / n;
        way[into + 1] = south / n;
    }

    /** The pattern at a pixel, carried {@code ticks} at so many pixels a tick east and south. */
    private static float at(float[] pattern, int wx, int wz, float east, float south, int ticks, int turn, int step) {
        int u = wx - Mth.floor(east * ticks / step + 0.5f) * step + turn, v = wz - Mth.floor(south * ticks / step + 0.5f) * step + turn;
        return pattern[(u & 63) * 64 + (v & 63)];
    }

    // === The patterns ======================================================

    /**
     * The foam's two patterns, made once, 64 pixels square and repeating without a seam: clumps, which break up and shrink as the foam thins down the reach, and the smaller, closer clots
     * churned up at the foot of a fall. Long streaks, the first way it was drawn, stood up off the water like flames.
     * Values 0 to 1.
     */
    private static final float[] CLUMPS = pattern(64, 64, 6, 6, 3, 3), BLOBS = pattern(64, 64, 5, 5, 2, 2);

    /** A repeating pattern {@code w} by {@code h} pixels, of two octaves of value noise with these cell sizes. */
    private static float[] pattern(int w, int h, int c1u, int c1v, int c2u, int c2v) {
        float[] out = new float[w * h];
        for (int u = 0; u < w; u++) {
            for (int v = 0; v < h; v++) {
                double n = 0.65 * tiled(u, v, c1u, c1v, w, h, 0) + 0.35 * tiled(u, v, c2u, c2v, w, h, 1);
                out[u * h + v] = (float) n;
            }
        }
        return out;
    }

    /** Smooth value noise with cells {@code cu} by {@code cv} pixels, repeating every {@code w} by {@code h}. */
    private static double tiled(int u, int v, int cu, int cv, int w, int h, int salt) {
        int pu = Math.max(1, w / cu), pv = Math.max(1, h / cv);
        double fu = u / (double) cu, fv = v / (double) cv;
        int iu = Mth.floor(fu), iv = Mth.floor(fv);
        double tu = fu - iu, tv = fv - iv;
        tu = tu * tu * (3 - 2 * tu);
        tv = tv * tv * (3 - 2 * tv);
        double a = hash(Math.floorMod(iu, pu), Math.floorMod(iv, pv), salt), b = hash(Math.floorMod(iu + 1, pu), Math.floorMod(iv, pv), salt);
        double c = hash(Math.floorMod(iu, pu), Math.floorMod(iv + 1, pv), salt), d = hash(Math.floorMod(iu + 1, pu), Math.floorMod(iv + 1, pv), salt);
        return Mth.lerp(tv, Mth.lerp(tu, a, b), Mth.lerp(tu, c, d));
    }

    /** 0 to 1, fixed for a pixel of the world. */
    private static float speck(int x, int z) {
        return (float) hash(x, z, 7);
    }

    private static double hash(int x, int y, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ salt * 0x632BE59BD9B4E019L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }
}
