// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The molten surface of a lava flow, drawn by the mod over the blocks (client-smooth design sections 3.3, layer 1, and
 * 3.4): quads on the flow's surface, their corners at the mean height of the columns round them on the same level as
 * the game's fluids set theirs, so that slopes are smooth and the edge is pixel-hard; where the sheet steps down with
 * the ground, or ends, its side is a face of lava down to its own ground, the step's riser under it left to the blocks,
 * and over a drop a face of crust ({@link LavaSheet}). The textures are vanilla's own lava, still
 * and flowing, from the block atlas, which the game animates itself; the flowing one is turned to the way the lava runs,
 * as vanilla turns it. Fully lit.
 *
 * <p>Each tile of sixteen by sixteen columns has a mesh of its own on the graphics card, built in the tile's own
 * coordinates and drawn moved to its place, so that a step of the camera never builds anything. A tile is built again
 * only when a pixel of its edge has come in or a column's height has stepped a sixteenth, at most once a tick, and the
 * tiles waiting are built nearest first while the tick's budget lasts; one left over keeps its old mesh a tick longer.
 * Within {@link #FINE} blocks the edge is cut pixel by pixel, out to {@link #COARSE} in quarter blocks, out to
 * {@link #FAR} in half blocks (round 385: the colour and the shape jumped where the mesh ended at 64 blocks); past that
 * only the blocks are drawn, tinted with the same glow ({@link LavaTint}).</p>
 *
 * <p>Drawn after the block entities, before the translucent terrain, so that water over lava is laid over it; with the
 * particle shader, which gives the lightmap and the fog and which a shader pack replaces with its own; depth tested
 * and written, not blended, and drawn a hair nearer than a block at the same place.</p>
 *
 * <p><b>The look (round 355).</b> By default the crust is drawn as the blocks under it are ({@link CrustLook}): a
 * column is open lava, or crusted or hot crust in the mod's cooling crust (the hot darker), each a whole sprite at
 * sixteen pixels a block from the block atlas, so that a column changes its crust twice in its life at most and the
 * surface looks like vanilla lava beside it. Walls, of the sheet and of the crust, are cut into strips a block high
 * from their top down, so that a step two blocks high shows the sprite twice, not once pulled out. The made-up crust
 * below (plates, its ramp of frames and its rafting) is drawn only with {@code lavaCrustPlates} on.</p>
 *
 * <p>Over the molten sheet lies the crust (design 3.3, layer 2): the same quads a hair higher, textured from the crust
 * ramp ({@link CrustTexture}, {@link CrustRamp}), each column at the frame its crust state gives, cut out where the ramp
 * is clear so that the lava shows through. It follows the sheet's levels and walls, so that a crusted staircase is
 * crusted on its steps too. Each column's picture is moved by a few whole pixels of its own, so that a wide crust does
 * not show the blocks' grid, split where the picture wraps. In a fast channel near the player it is moved on down the
 * flow a whole pixel at a time; that move is not in the vertices but in the texture: such a column draws from a cell
 * of the crust texture that holds its frame already moved, written again each tick ({@link CrustScroll}), so that the
 * plates raft on while the tile's buffers stand. It takes the world's light at the column, its block light raised by
 * the glow of its crust ({@link CrustRamp#glow}).</p>
 *
 * <p>The crust changes far more often than the sheet under it: the heights settle, while each column's crust state goes
 * on ramping slowly and steps its frame now here, now there. A tile whose sheet stands but whose crust has stepped is
 * therefore built by a cheaper way ({@link #buildCrust}): only its crust, laid again from the shape the last full build
 * kept ({@link CrustCache}), and only the crust's buffer sent to the graphics card. Which way a tile goes is
 * {@link CrustCache#path}; both ways share the tick's budget, nearest first, and the tick stops before a build that
 * would run past it ({@link CrustCache#withinBudget}).</p>
 *
 * <p><b>The blocks under it (round 385).</b> Each build looks at the top molten block of every column it draws
 * ({@link BlockAgree}): the surface stands on that block's top and at most a pixel over it, so the foot no longer
 * sinks into what is seen; the look is never more crusted than the block, so a crust broken open shows open lava; and
 * a column whose block has gone is not drawn, its neighbours closing the hole with their sides. Blocks change without
 * the field, so the tiles within {@link #NEAR} blocks of the player, and one more tile in turn each tick, have their
 * columns' blocks looked at again, and are built again when one differs.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class LavaMesh {

    private LavaMesh() {}

    /** The bands of detail, in blocks from the player to the nearest point of a tile, and the slack before one changes. */
    static final int FINE = 24, COARSE = 64, FAR = 128, SLACK = 4;
    /** The time a tick may spend building tiles, in milliseconds; one tile is always built. */
    static final double BUDGET_MS = 0.5;
    /** The lowest the surface lies over the ground under it, in blocks, so that it is never lost in the ground's top. */
    static final double LEAST = 1 / 32.0;
    private static final ResourceLocation STILL = new ResourceLocation("block/lava_still"),
            FLOW = new ResourceLocation("block/lava_flow"),
            HOT_CRUST = new ResourceLocation(GeysersMod.MODID, "block/cooling_lava_crust");

    private static TextureAtlasSprite still, flow, hotCrust;
    /** Whether the crust is drawn as the plates of the ramp ({@link ClientConfig#LAVA_CRUST_PLATES}), as last built. */
    private static boolean plates;
    /** Last tick's figures, and since the flow started, for the debug screen, the command and the log. */
    static double buildMs, buildSum, buildMax;
    static int builtTiles, queued, quadsAll, tilesAll, crustAll;
    /**
     * Last tick's full builds and crust-only builds, and since the flow started: how many of each and the time they
     * took, for the mean cost of one build of each kind in the log line.
     */
    static int fullTiles, crustTiles;
    static long fullSum, crustSum;
    static double fullMsSum, crustMsSum;
    /**
     * Why tiles wanted their crust built last tick, and since the flow started: a column's frame stepped, a column's
     * moving picture changed its cell, or a column drawn without a cell had its picture step (the pool full). Each tile
     * is counted once, by the first column found changed.
     */
    static int wantFrame, wantMoved, wantScroll;
    static long wantFrameSum, wantMovedSum, wantScrollSum;
    /** Last tick's look for changed tiles and its mean, and the moving cells: written, held, and the time they took. */
    static double scanMs, scanSum, cellMs, cellSum;
    static int cellsWritten;
    /** The moving cells of the channels' crust. */
    static final CrustScroll SCROLL = new CrustScroll();
    /** Ticks for the cells' holding, never reset. */
    private static long scrollTick;
    /** Debug: a crust state every column is drawn with, 0 to 255; -1 the flow's own ({@code /ftsdebug lava crust}). */
    public static int crustOverride = -1;
    /** The clock at the tick being built, for the channels' moving crust. */
    private static double nowTick;
    /** How far the crust lies over the molten sheet, in blocks. */
    static final float LIFT = 1 / 256f;
    /** How far the crust's walls stand outside the sheet's, in blocks: inside the crust top's overhang (round 385). */
    static final float SKIN = 1 / 1024f;
    static long ticks;

    public static boolean on() {
        return ClientConfig.LAVA_MESH.get();
    }

    static void resetCounts() {
        buildSum = buildMax = 0;
        ticks = 0;
        fullSum = crustSum = 0;
        fullMsSum = crustMsSum = 0;
        wantFrameSum = wantMovedSum = wantScrollSum = 0;
        scanSum = cellSum = 0;
    }

    /** The tick's work: which tiles want building, and building as many as the budget lets, nearest first. */
    static void tick(ClientLevel level, double px, double pz, double now) {
        SCROLL.begin(++scrollTick);
        if (!on()) {
            for (FlowView v : ClientLavaFlows.all()) for (FlowView.Tile t : v.tiles.values()) {
                t.close();
                t.band = -1;
                t.meshDirty = true;
            }
            SCROLL.sweep();
            return;
        }
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite s = atlas.getSprite(STILL), f = atlas.getSprite(FLOW);
        boolean p = ClientConfig.LAVA_CRUST_PLATES.get();
        // A column's built frame means a frame of the ramp or a look, as the crust is drawn: all built again on a change.
        boolean reload = s != still || f != flow || p != plates;
        still = s;
        flow = f;
        hotCrust = atlas.getSprite(HOT_CRUST);
        plates = p;
        List<FlowView.Tile> want = new ArrayList<>();
        List<FlowView> owners = new ArrayList<>();
        List<Integer> paths = new ArrayList<>();
        nowTick = now;
        int quads = 0, tileCount = 0, crustQuads = 0, ordinal = 0;
        long s0 = System.nanoTime();
        wantFrame = wantMoved = wantScroll = 0;
        for (FlowView v : ClientLavaFlows.all()) {
            double td = now - (v.nextIn + LAG);
            for (FlowView.Tile t : v.tiles.values()) {
                tileCount++;
                double far = far(t, px, pz);
                int band = band(t.band, far);
                if (band != t.band) {
                    t.band = band;
                    t.meshDirty = true;
                }
                if (band > 2) {
                    if (t.buffer != null) t.close();
                    continue;
                }
                if (reload) t.meshDirty = true;
                // Each look only while the ones before it found nothing: a tile already dirty need not be looked at.
                boolean heights = !t.meshDirty && heightsStepped(v, t, td);
                // Kept until the tile is built: one the budget leaves over still wants a full build next tick.
                if (heights) t.meshDirty = true;
                // The blocks under it, near the player every tick and one tile in turn (round 385).
                boolean roll = ordinal++ == rollPick;
                if (!t.meshDirty && (far < NEAR || roll) && blocksChanged(level, v, t, td)) {
                    t.meshDirty = true;
                    heights = true;
                }
                boolean crust = !t.meshDirty && crustStepped(v, t, td);
                int path = CrustCache.path(t.meshDirty, heights, crust, t.crustCache != null && t.crustCache.valid);
                if (path != CrustCache.NONE) {
                    want.add(t);
                    owners.add(v);
                    paths.add(path);
                }
                quads += t.quads;
                crustQuads += t.crustQuads;
            }
        }
        rollPick = ordinal == 0 ? 0 : (rollPick + 1) % ordinal;
        wantFrameSum += wantFrame;
        wantMovedSum += wantMoved;
        wantScrollSum += wantScroll;
        scanMs = (System.nanoTime() - s0) / 1e6;
        scanSum += scanMs;
        // Nearest first.
        Integer[] order = new Integer[want.size()];
        for (int k = 0; k < order.length; k++) order[k] = k;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(far(want.get(a), px, pz), far(want.get(b), px, pz)));
        long t0 = System.nanoTime();
        int built = 0, full = 0, crustOnly = 0;
        for (Integer k : order) {
            long b0 = System.nanoTime();
            FlowView v = owners.get(k);
            FlowView.Tile t = want.get(k);
            // A tile built before this one may have stepped a height on their border and marked it for a full build.
            int path = CrustCache.atTurn(paths.get(k), t.meshDirty);
            double next = path == CrustCache.FULL ? fullMsSum / Math.max(1, fullSum) : crustMsSum / Math.max(1, crustSum);
            if (!CrustCache.withinBudget(built, (b0 - t0) / 1e6, next, BUDGET_MS)) break;
            if (path == CrustCache.FULL) {
                build(v, t, now - (v.nextIn + LAG));
                full++;
                fullMsSum += (System.nanoTime() - b0) / 1e6;
            } else {
                buildCrust(v, t, now - (v.nextIn + LAG));
                crustOnly++;
                crustMsSum += (System.nanoTime() - b0) / 1e6;
            }
            built++;
        }
        fullTiles = full;
        crustTiles = crustOnly;
        fullSum += full;
        crustSum += crustOnly;
        buildMs = (System.nanoTime() - t0) / 1e6;
        buildSum += buildMs;
        buildMax = Math.max(buildMax, buildMs);
        moveCells();
        ticks++;
        builtTiles = built;
        queued = want.size() - built;
        quadsAll = quads;
        crustAll = crustQuads;
        tilesAll = tileCount;
        if (ticks % 100 == 0 && ClientConfig.LAVA_RISE_LOG.get()) {
            GeysersMod.LOGGER.info("Lava mesh: {}", status());
        }
    }

    /**
     * The figures in one line, for the log and the command. The mesh's part says how many tiles were built last tick,
     * split into full builds and crust-only builds, and since the flow started how many of each there were and what one
     * took on the mean: a crust-only build should cost well under a full one, and should be most of the builds once a
     * flow's heights have settled.
     */
    static String status() {
        long n = Math.max(1, ticks), c = Math.max(1, ClientLavaFlows.ticksCounted);
        int gaps = 0;
        for (FlowView v : ClientLavaFlows.all()) gaps += v.gaps;
        return String.format(Locale.ROOT,
                "%d tiles, %d edge blocks, %d quads, %d crust quads; contour %.3f ms a tick (mean %.3f, most %.3f); "
                        + "mesh %.3f ms a tick (mean %.3f, most %.3f), %d tiles built (%d full, %d crust only), "
                        + "%d waiting; builds so far %d full at %.3f ms each, %d crust only at %.3f ms each; "
                        + "packets %d (%d keyframe parts), %d bytes, apply %.3f ms (most %.3f), %d gaps; "
                        + "edge took %d pixels last tick, %d at most; "
                        + "crust wants %d frame, %d moved, %d scroll (so far %d, %d, %d); "
                        + "scan %.3f ms (mean %.3f); cells %d held, %d written, %.3f ms (mean %.3f); fall faces %d",
                tilesAll, ClientLavaFlows.crossing, quadsAll, crustAll, ClientLavaFlows.contourMs, ClientLavaFlows.contourSum / c,
                ClientLavaFlows.contourMax, buildMs, buildSum / n, buildMax, builtTiles, fullTiles, crustTiles, queued,
                fullSum, fullMsSum / Math.max(1, fullSum), crustSum, crustMsSum / Math.max(1, crustSum),
                ClientLavaFlows.packetsIn, ClientLavaFlows.keyPartsIn, ClientLavaFlows.bytesIn, ClientLavaFlows.applyMs,
                ClientLavaFlows.applyMax, gaps, ClientLavaFlows.pixelsAdded, ClientLavaFlows.pixelsMost,
                wantFrame, wantMoved, wantScroll, wantFrameSum, wantMovedSum, wantScrollSum, scanMs, scanSum / n,
                SCROLL.used(), cellsWritten, cellMs, cellSum / n, fallFaces);
    }

    /** How far the nearest point of a tile is from the player, across the ground. */
    private static double far(FlowView.Tile t, double px, double pz) {
        double x0 = t.tx << 4, z0 = t.tz << 4;
        double dx = Math.max(0, Math.max(x0 - px, px - (x0 + 16))), dz = Math.max(0, Math.max(z0 - pz, pz - (z0 + 16)));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** The band of detail for a tile so far off, kept as it was while within {@link #SLACK} blocks of a boundary. */
    static int band(int was, double far) {
        int band = far < FINE ? 0 : far < COARSE ? 1 : far < FAR ? 2 : 3;
        if (was < 0 || was == band) return band;
        int inner = Math.min(was, band);
        double edge = inner == 0 ? FINE : inner == 1 ? COARSE : FAR;
        return Math.abs(far - edge) < SLACK ? was : band;
    }

    /** The distance within which a tile's blocks are looked at every tick, in blocks: the player's reach and more. */
    static final double NEAR = 8;
    /** The tile, counted among those drawn, whose blocks are looked at this tick besides the near ones. */
    private static int rollPick;

    /**
     * What the top molten block of column {@code (x, z)} is ({@link BlockAgree}), for a surface drawn at {@code h}:
     * one to three block reads from the chunk the client holds; {@link BlockAgree#UNKNOWN} where it holds none.
     */
    private static int probe(ClientLevel level, int x, int z, double h) {
        if (level == null) return BlockAgree.UNKNOWN;
        LevelChunk ch = level.getChunkSource().getChunk(x >> 4, z >> 4, false);
        if (ch == null) return BlockAgree.UNKNOWN;
        for (int y = BlockAgree.probeHigh(h), lo = BlockAgree.probeLow(h); y >= lo; y--) {
            BlockState s = ch.getBlockState(POS.set(x, y, z));
            if (s.getBlock() instanceof MoltenLavaBlock) {
                return BlockAgree.pack(y, s.getValue(MoltenLavaBlock.LAYERS), s.getValue(MoltenLavaBlock.STAGE));
            }
        }
        return BlockAgree.NONE;
    }

    /** Ticks the field's lava has stood at a column, by its arrival; NaN where none is expected. */
    private static double age(FlowView v, FlowView.Tile t, int i, double td) {
        int a = t.next.arrive[i];
        return a == FlowView.NOT_EXPECTED ? Double.NaN : td - v.epoch - a;
    }

    /** Whether any column's top molten block differs from what the tile's last build found. */
    private static boolean blocksChanged(ClientLevel level, FlowView v, FlowView.Tile t, double td) {
        int x0 = t.tx << 4, z0 = t.tz << 4;
        for (int i = 0; i < 256; i++) {
            double h = drawn(v, t, i, td);
            if (Double.isNaN(h)) continue;
            if (probe(level, x0 + (i & 15), z0 + (i >> 4), h) != t.blockCode[i]) return true;
        }
        return false;
    }

    /** Ticks past {@code nextIn} that heights are drawn behind the clock (design 3.2). */
    static final int LAG = 2;

    /**
     * A column's drawn height, in blocks, at {@code td} (absolute ticks, {@code nextIn + LAG} behind the clock), taken
     * straight between the two of the last three snapshots that lie round it; the newest once td is past it (a late
     * snapshot: the heights hold), the oldest before it. NaN where the column is not in the flow. Straight, not eased:
     * an easing over each gap would stop the surface at every snapshot, a pulse four times a second.
     */
    static double drawn(FlowView v, FlowView.Tile t, int i, double td) {
        short c = t.next.top[i];
        if (c == FlowView.ABSENT) return Double.NaN;
        double q = LavaContour.between(td, v.olderTick, t.older.top[i], v.prevTick, t.prev.top[i], v.nextTick, c);
        return v.baseY + q / 16.0;
    }

    /** Whether any column's drawn height has stepped a sixteenth since the tile was built. */
    private static boolean heightsStepped(FlowView v, FlowView.Tile t, double td) {
        for (int i = 0; i < 256; i++) {
            double h = drawn(v, t, i, td);
            short q = Double.isNaN(h) ? FlowView.ABSENT : (short) Math.round((h - v.baseY) * 16);
            if (q != t.builtTop[i]) return true;
            if (q != FlowView.ABSENT && glowLevel(v, t, i, td) != t.builtTint[i]) return true;
        }
        return false;
    }

    /**
     * A column's glow level now (round 375, {@link LavaGlow}): its heat from its crust and from how far down the
     * flow's timeline it lies, its arrival over the flow's age.
     */
    static int glowLevel(FlowView v, FlowView.Tile t, int i, double td) {
        int a = t.next.arrive[i];
        double arrive = a == FlowView.NOT_EXPECTED ? Double.NaN : a;
        return LavaGlow.level(LavaGlow.heat(crustAt(v, t, i, td), LavaGlow.travel(arrive, td - v.epoch)));
    }

    /** A column's crust state at {@code td}, 0 to 255, taken straight between snapshots as its height is. */
    static int crustAt(FlowView v, FlowView.Tile t, int i, double td) {
        if (crustOverride >= 0) return crustOverride;
        double c = LavaContour.between(td, v.olderTick, (short) (t.older.crust[i] & 0xFF), v.prevTick,
                (short) (t.prev.crust[i] & 0xFF), v.nextTick, (short) (t.next.crust[i] & 0xFF));
        return (int) Math.round(c);
    }

    /**
     * A column's crust frame now, 0 none: a frame of the ramp where the crust is drawn as plates, else its look
     * ({@link CrustLook#stage}), which steps twice in a column's life at most.
     */
    static int frameOf(FlowView v, FlowView.Tile t, int i, double td) {
        if (!plates) return CrustLook.stage(crustAt(v, t, i, td));
        int bits = t.next.bits[i] & 0xFF;
        boolean channel = (bits & CHANNEL) != 0 && (t.next.vel[i] & 15) != 0;
        return CrustRamp.frame(crustAt(v, t, i, td), (bits & MARGIN) != 0, channel);
    }

    /**
     * The key of a column's moving crust picture ({@link CrustScroll#key}), -1 where its picture does not move: a
     * column with crust, in a fast channel, near the player (band 0; the band further out has no rafting).
     */
    static int scrollKey(FlowView.Tile t, int i, int frame, int row) {
        if (!plates || t.band != 0 || frame <= 0) return -1;
        int vel = t.next.vel[i] & 0xFF, cls = vel & 15;
        if (!CrustRamp.scrolls((t.next.bits[i] & CHANNEL) != 0, cls)) return -1;
        return CrustScroll.key(row, frame, cls, vel >> 4);
    }

    /**
     * How a column's built crust is marked in {@link FlowView.Tile#builtKey}: -1 still, else its key, flagged
     * {@link CrustScroll#NO_CELL} where it got no cell.
     */
    static int builtMark(int key, int cell) {
        return key < 0 ? -1 : cell >= 0 ? key : key | CrustScroll.NO_CELL;
    }

    /**
     * How far a column's crust picture is moved in its texture coordinates now, whole pixels: its own fixed offset
     * ({@link CrustRamp#jitter}); and for a moving picture that got no cell ({@code key} at least 0, {@code cell} -1),
     * the way it has rafted ({@link CrustRamp#offset}) as well. One with a cell is moved by the cell itself.
     */
    static int shiftOf(FlowView.Tile t, int i, int key, int cell) {
        if (!plates) return 0;
        int own = CrustRamp.jitter((t.tx << 4) + (i & 15), (t.tz << 4) + (i >> 4));
        if (key < 0 || cell >= 0) return own;
        return CrustRamp.add(CrustScroll.offsetAt(key, nowTick), own);
    }

    /** The packet's column bits for a channel and for a margin (levee). */
    static final int CHANNEL = 1 << 3, MARGIN = 1 << 4;

    /**
     * Whether any column's crust frame or moved picture has changed since the tile was built: its frame stepped, its
     * moving picture is now another cell (or none, or one where it had none), or, drawn without a cell, its picture
     * stepped. A column drawn from a cell is not changed by its cell's moving: that is the texture's work. Nor is a
     * still column, whose own offset is fixed.
     */
    private static boolean crustStepped(FlowView v, FlowView.Tile t, double td) {
        int row = Math.floorMod(v.material, CrustRamp.MATERIALS);
        for (int i = 0; i < 256; i++) {
            if (t.next.top[i] == FlowView.ABSENT || t.state[i] == LavaContour.OUTSIDE) continue;
            int f = frameOf(v, t, i, td);
            if (f != t.builtFrame[i]) {
                wantFrame++;
                return true;
            }
            if (f == 0) continue;
            int key = scrollKey(t, i, f, row);
            int cell = key < 0 ? -1 : SCROLL.find(key);
            if (builtMark(key, cell) != t.builtKey[i]) {
                wantMoved++;
                return true;
            }
            if (key >= 0 && cell < 0 && shiftOf(t, i, key, cell) != t.builtShift[i]) {
                wantScroll++;
                return true;
            }
        }
        return false;
    }

    /** The column's crust as it is now into {@link #curFrame}, {@link #curCell} and {@link #curShift}, marked as built. */
    private static void crustNow(FlowView v, FlowView.Tile t, int i, double td) {
        curFrame = frameOf(v, t, i, td);
        int key = scrollKey(t, i, curFrame, curRow);
        curCell = key < 0 ? -1 : SCROLL.acquire(key);
        curShift = curFrame > 0 ? shiftOf(t, i, key, curCell) : 0;
        t.builtFrame[i] = (byte) curFrame;
        t.builtShift[i] = (short) curShift;
        t.builtKey[i] = (short) builtMark(key, curCell);
        if (curCell >= 0 && CELL_STAMP[curCell] != buildSerial) {
            CELL_STAMP[curCell] = buildSerial;
            if (t.cellCount == t.cells.length) t.cells = java.util.Arrays.copyOf(t.cells, 2 * t.cells.length);
            t.cells[t.cellCount++] = curCell;
        }
    }

    /** Starts a tile's crust: the cells it holds are counted afresh. */
    private static void crustBegin(FlowView.Tile t) {
        buildSerial++;
        t.cellCount = 0;
    }

    /**
     * The tick's moving cells: those every built tile still draws from are held and the rest let go; then every held
     * cell whose offset has stepped since it was written is written again at the tick's offset, and the rows written
     * sent to the graphics card in one piece.
     */
    private static void moveCells() {
        long c0 = System.nanoTime();
        for (FlowView v : ClientLavaFlows.all()) {
            for (FlowView.Tile t : v.tiles.values()) {
                for (int k = 0; k < t.cellCount; k++) SCROLL.hold(t.cells[k]);
            }
        }
        SCROLL.sweep();
        int written = 0;
        if (SCROLL.used() > 0) {
            CrustTexture.location();
            if (CrustTexture.ready()) {
                for (int c = 0; c < CrustScroll.CELLS; c++) {
                    if (!SCROLL.due(c, nowTick, OFFSET)) continue;
                    int key = SCROLL.keyAt(c);
                    CrustTexture.writeCell(c, CrustScroll.rowOf(key), CrustScroll.frameOf(key), OFFSET[0]);
                    written++;
                }
                CrustTexture.uploadCells();
            }
        }
        cellsWritten = written;
        cellMs = (System.nanoTime() - c0) / 1e6;
        cellSum += cellMs;
    }

    // === Building ==========================================================

    /** The drawn heights of a tile's columns and the ring round it, 18 by 18, NaN outside the flow. */
    private static final double[] H = new double[18 * 18];
    /** The columns of the tile and its ring whose molten block has gone ({@link BlockAgree#gone}): not drawn. */
    private static final boolean[] GONE = new boolean[18 * 18];
    private static final int[] RECTS = new int[4 * 128];
    private static final double[] UV = new double[2];
    /** Per quad: four corners of x y z u v, tile-local. */
    private static final FloatArrayList OUT = new FloatArrayList();
    /** The crust's quads: four corners of x y z u v and the packed light as a float's bits. */
    private static final FloatArrayList CRUST = new FloatArrayList();
    /**
     * The column being built: its crust frame (0 none), its moved picture, its light, its material's row, and the moving
     * cell it draws from (-1 the ramp).
     */
    private static int curFrame, curShift, curLight, curRow, curCell = -1;
    /** Which tile build last counted each cell into its tile's cells, so that each is counted once. */
    private static final int[] CELL_STAMP = new int[CrustScroll.CELLS];
    private static int buildSerial;
    private static final int[] OFFSET = new int[1];
    /** The cache a full build is filling, and the column it is at; null between builds. */
    private static CrustCache geo;
    private static int curColumn;
    /** The column's glow tint as packed RGB (no alpha, so never a NaN) in a float's bits, laid on every corner of its sheet (round 375). */
    private static float curTint = Float.intBitsToFloat(0xFFFFFF);
    private static final int[] SPLIT_X = new int[6], SPLIT_Z = new int[6];
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static final BufferBuilder BUILDER = new BufferBuilder(1 << 16);

    /** The glow level of each column of the tile and its ring, NaN where no lava is drawn (round 389, smooth tint). */
    private static final double[] GLOWS = new double[18 * 18];
    /** The glow levels at the four corners of the column being laid: (0,0), (1,0), (0,1), (1,1). */
    private static final double[] CORNER_GLOW = new double[4];
    /** Whether the sheet's corners take {@link #CORNER_GLOW} blended, rather than the column's one tint. */
    private static boolean smoothTint;

    private static void build(FlowView v, FlowView.Tile t, double td) {
        t.meshDirty = false;
        int x0 = t.tx << 4, z0 = t.tz << 4;
        for (int lz = -1; lz <= 16; lz++) {
            for (int lx = -1; lx <= 16; lx++) {
                int x = x0 + lx, z = z0 + lz;
                FlowView.Tile src = lx >= 0 && lx < 16 && lz >= 0 && lz < 16 ? t : v.tiles.get(FlowView.key(x >> 4, z >> 4));
                int ci = (z & 15) << 4 | (x & 15);
                GLOWS[(lz + 1) * 18 + lx + 1] = src == null || src.next.top[ci] == FlowView.ABSENT
                        || src.state[ci] == LavaContour.OUTSIDE ? Double.NaN : glowLevel(v, src, ci, td);
                H[(lz + 1) * 18 + lx + 1] = src == null ? Double.NaN : drawn(v, src, (z & 15) << 4 | (x & 15), td);
            }
        }
        // A height stepped on the tile's border moves the corners of the tiles beside it: they are built next.
        boolean border = false;
        for (int i = 0; i < 256; i++) {
            double h = H[((i >> 4) + 1) * 18 + (i & 15) + 1];
            short q = Double.isNaN(h) ? FlowView.ABSENT : (short) Math.round((h - v.baseY) * 16);
            int x = i & 15, z = i >> 4;
            if (q != t.builtTop[i] && (x == 0 || x == 15 || z == 0 || z == 15)) border = true;
            t.builtTop[i] = q;
        }
        ClientLevel level = Minecraft.getInstance().level;
        // The blocks under the surface (round 385): each column stands on its top molten block, or is not drawn once
        // that block has gone. The ring too, so that the tiles' shared corners agree.
        for (int lz = -1; lz <= 16; lz++) {
            for (int lx = -1; lx <= 16; lx++) {
                int k = (lz + 1) * 18 + lx + 1;
                GONE[k] = false;
                double h = H[k];
                if (Double.isNaN(h)) continue;
                int x = x0 + lx, z = z0 + lz, ci = (z & 15) << 4 | (x & 15);
                FlowView.Tile src = tileOf(v, t, lx, lz);
                int code = probe(level, x, z, h);
                if (BlockAgree.found(code)) src.blockSeen[ci] = true;
                if (src == t) {
                    if (code != t.blockCode[ci] && (lx == 0 || lx == 15 || lz == 0 || lz == 15)) border = true;
                    t.blockCode[ci] = code;
                }
                if (BlockAgree.gone(code, src.blockSeen[ci], age(v, src, ci, td))) {
                    H[k] = Double.NaN;
                    GONE[k] = true;
                } else {
                    H[k] = BlockAgree.clamp(h, code);
                }
            }
        }
        if (border) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    FlowView.Tile n = dx == 0 && dz == 0 ? null : v.tiles.get(FlowView.key(t.tx + dx, t.tz + dz));
                    if (n != null) n.meshDirty = true;
                }
            }
        }
        float meshY = Float.MAX_VALUE;
        for (int i = 0; i < 256; i++) {
            if (t.next.top[i] == FlowView.ABSENT) continue;
            float g = v.baseY + (t.next.top[i] - (t.next.thick[i] & 0xFF)) / 16f;
            meshY = Math.min(meshY, (float) Math.floor(g));
        }
        if (meshY == Float.MAX_VALUE) meshY = v.baseY;
        t.meshY = meshY;
        OUT.clear();
        CRUST.clear();
        curRow = Math.floorMod(v.material, CrustRamp.MATERIALS);
        // Cells of a pixel near, of four pixels further, of half a block out to FAR (round 385).
        int cell = t.band == 0 ? 1 : t.band == 1 ? 4 : 8;
        if (t.crustCache == null) t.crustCache = new CrustCache();
        CrustCache g = t.crustCache;
        geo = g;
        g.begin();
        crustBegin(t);
        for (int i = 0; i < 256; i++) {
            byte st = t.state[i];
            if (st == LavaContour.OUTSIDE || t.next.top[i] == FlowView.ABSENT) continue;
            int lx = i & 15, lz = i >> 4;
            if (GONE[(lz + 1) * 18 + lx + 1]) continue;
            double own = H[(lz + 1) * 18 + lx + 1];
            double floor = v.baseY + (t.next.top[i] - (t.next.thick[i] & 0xFF)) / 16.0 + LEAST;
            double c00 = cornerAt(lx, lz, own, floor), c10 = cornerAt(lx + 1, lz, own, floor);
            double c01 = cornerAt(lx, lz + 1, own, floor), c11 = cornerAt(lx + 1, lz + 1, own, floor);
            int vel = t.next.vel[i] & 0xFF;
            boolean runs = (vel & 15) != 0;
            double angle = LavaContour.angle16(vel >> 4);
            float[] c = {(float) (c00 - meshY), (float) (c10 - meshY), (float) (c01 - meshY), (float) (c11 - meshY)};
            crustNow(v, t, i, td);
            curFrame = BlockAgree.look(curFrame, t.blockCode[i], plates);
            int glow = glowLevel(v, t, i, td);
            t.builtTint[i] = (byte) glow;
            curTint = Float.intBitsToFloat(LavaGlow.argb(glow) & 0xFFFFFF);
            // The corners' levels from the columns sharing them, so the tint blends across the block (round 389).
            for (int k = 0; k < 4; k++) {
                int cx = lx + (k & 1), cz = lz + (k >> 1);
                double cl = LavaGlow.cornerLevel(GLOWS[cz * 18 + cx], GLOWS[cz * 18 + cx + 1], GLOWS[(cz + 1) * 18 + cx],
                        GLOWS[(cz + 1) * 18 + cx + 1]);
                CORNER_GLOW[k] = Double.isNaN(cl) ? glow : cl;
            }
            smoothTint = true;
            int lightY = (int) Math.floor(own + 1 / 32.0);
            g.column(i, c, lightY);
            if (curFrame > 0) g.light[i] = light(level, x0 + lx, lightY, z0 + lz, curFrame);
            curColumn = i;
            if (st == LavaContour.INSIDE) {
                quad(lx, lz, 0, 0, 16, 16, c, runs, angle);
            } else {
                int n = LavaContour.rects(t.latch[i], cell, RECTS);
                for (int r = 0; r < n; r++) {
                    quad(lx, lz, RECTS[4 * r], RECTS[4 * r + 1], RECTS[4 * r + 2], RECTS[4 * r + 3], c, runs, angle);
                }
            }
            smoothTint = false;
            sides(v, t, lx, lz, cell, c, (float) (floor - LEAST - meshY), meshY);
            // The crust laid from what was just kept, as a crust-only build lays it, so that the two never differ.
            if (curFrame > 0) crustColumn(g, i);
        }
        g.end();
        geo = null;
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int k = 1, size = OUT.size(); k < size; k += 6) {
            lo = Math.min(lo, OUT.getFloat(k));
            hi = Math.max(hi, OUT.getFloat(k));
        }
        t.minY = meshY + (lo == Float.MAX_VALUE ? 0 : lo);
        t.maxY = meshY + (hi == -Float.MAX_VALUE ? 1 : hi) + LIFT;
        upload(t);
        uploadCrust(t);
    }

    /**
     * Builds a tile's crust alone, its sheet left as it is (the cheaper way of {@link CrustCache#path}): each column's
     * frame and moved picture worked out afresh and its crust laid again from the shape the last full build kept, the
     * same quads in the same places, a hair over the sheet as before; then the crust's buffer alone sent to the
     * graphics card. The heights, the corners, the edge's rectangles and the walls are not worked out at all.
     *
     * <p>Light: a column whose frame has changed has its light read from the world again, since its glow goes with its
     * frame and a fresh read costs little for the few columns that step in a tick; one whose picture has only moved
     * keeps the light it had, as nothing that light depends on has changed with it. So the crust's light is never older
     * than the column's frame, as with a full build, which reads it whenever it builds.</p>
     *
     * <p>Every column the crust test looks at has its frame and picture marked as built, also one the cache holds no
     * shape for (the edge has come to it but no pixel of it is in yet): it draws nothing, as a full build would draw
     * nothing for it, and it is not found changed again and again.</p>
     */
    private static void buildCrust(FlowView v, FlowView.Tile t, double td) {
        CrustCache g = t.crustCache;
        int x0 = t.tx << 4, z0 = t.tz << 4;
        CRUST.clear();
        curRow = Math.floorMod(v.material, CrustRamp.MATERIALS);
        ClientLevel level = Minecraft.getInstance().level;
        crustBegin(t);
        for (int i = 0; i < 256; i++) {
            if (t.next.top[i] == FlowView.ABSENT || t.state[i] == LavaContour.OUTSIDE) continue;
            int was = t.builtFrame[i];
            crustNow(v, t, i, td);
            boolean stepped = curFrame != was;
            curFrame = BlockAgree.look(curFrame, t.blockCode[i], plates);
            if (curFrame == 0 || !g.drawn[i]) continue;
            if (stepped) g.light[i] = light(level, x0 + (i & 15), g.lightY[i], z0 + (i >> 4), curFrame);
            crustColumn(g, i);
        }
        uploadCrust(t);
    }

    /** The column's corners, read back from the cache for the crust. */
    private static final float[] C4 = new float[4];

    /**
     * Lays column {@code i}'s crust from the cache, at the frame, picture and row set in {@link #curFrame},
     * {@link #curShift} and {@link #curRow}: its rectangles of pixels, then its walls. The one way the crust is laid,
     * by a full build and by a crust-only one alike.
     */
    private static void crustColumn(CrustCache g, int i) {
        int lx = i & 15, lz = i >> 4;
        curLight = g.light[i];
        g.corners(i, C4);
        for (int r = g.rectFrom[i]; r < g.rectTo[i]; r++) {
            crustQuad(lx, lz, g.rectAt(r, 0), g.rectAt(r, 1), g.rectAt(r, 2), g.rectAt(r, 3), C4);
        }
        for (int w = g.wallFrom[i]; w < g.wallTo[i]; w++) {
            // A wall running along z stands with both ends at one x: shaded as the sheet's wall under it (round 386).
            curShade = LavaSheet.shade(g.wallAt(w, 0) == g.wallAt(w, 4));
            crustWall(g.wallAt(w, 0), g.wallAt(w, 1), g.wallAt(w, 2), g.wallAt(w, 3), g.wallAt(w, 4), g.wallAt(w, 5),
                    g.wallAt(w, 6), g.wallAt(w, 7), (int) g.wallAt(w, 8), (int) g.wallAt(w, 9));
        }
        curShade = 1f;
    }

    /**
     * The crust's light at a column: the world's at block height {@code y}, the top of its surface, the block light
     * raised to the crust's glow (design section 5).
     */
    private static int light(ClientLevel level, int x, int y, int z, int frame) {
        int block = 0, sky = 15;
        if (level != null) {
            POS.set(x, y, z);
            block = level.getBrightness(LightLayer.BLOCK, POS);
            sky = level.getBrightness(LightLayer.SKY, POS);
        }
        return LightTexture.pack(Math.max(block, plates ? CrustRamp.glow(frame) : CrustLook.glow(frame)), sky);
    }

    /**
     * A corner's height from the ring of drawn heights: the mean of the columns of the flow that meet there and lie on
     * the column's own level ({@link LavaSheet#corner}), never under the floor.
     */
    private static double cornerAt(int cx, int cz, double own, double floor) {
        int a = cz * 18 + cx, b = a + 1, c = a + 18, d = c + 1;
        double h = LavaSheet.corner(own, H[a], H[b], H[c], H[d], LavaSheet.STEP);
        if (Double.isNaN(h)) h = own;
        return Math.max(h, floor);
    }

    /**
     * One quad over pixels {@code i0..i1, j0..j1} of block {@code (lx, lz)} of the tile, its heights from the corners.
     * Each quad reaches a hair ({@link #OVERLAP}) past its pixels on every side: where a block cut into pixels meets a
     * whole one, the corners of the small quads lie along the edge of the big one, and the graphics card, rounding,
     * left single pixels of the ground showing through along such seams, a different few each frame.
     */
    private static void quad(int lx, int lz, int i0, int j0, int i1, int j1, float[] c, boolean runs, double angle) {
        corner(lx, lz, i0, j0, -1, -1, c, runs, angle);
        corner(lx, lz, i0, j1, -1, 1, c, runs, angle);
        corner(lx, lz, i1, j1, 1, 1, c, runs, angle);
        corner(lx, lz, i1, j0, 1, -1, c, runs, angle);
        // Kept for the crust, crusted or not: the column may skin over while the sheet stands.
        geo.rect(curColumn, i0, j0, i1, j1);
    }

    /** How far the crust's UVs keep inside their pixels, in pixels, so that nearest sampling never reads the next frame. */
    private static final float INSET = 0.02f;

    /**
     * The crust over pixels {@code i0..i1, j0..j1} of block {@code (lx, lz)}: one quad, or up to four where the column's
     * moved picture wraps inside the run ({@link CrustRamp#split}), {@link #LIFT} over the sheet.
     */
    private static void crustQuad(int lx, int lz, int i0, int j0, int i1, int j1, float[] c) {
        if (!plates) {
            // The look's sprite, whole, sixteen pixels a block as the blocks have it.
            TextureAtlasSprite sp = lookSprite();
            float u0 = sp.getU(i0), u1 = sp.getU(i1), v0 = sp.getV(j0), v1 = sp.getV(j1);
            lookCorner(lx, lz, i0, j0, -1, -1, c, u0, v0);
            lookCorner(lx, lz, i0, j1, -1, 1, c, u0, v1);
            lookCorner(lx, lz, i1, j1, 1, 1, c, u1, v1);
            lookCorner(lx, lz, i1, j0, 1, -1, c, u1, v0);
            return;
        }
        int nx = CrustRamp.split(i0, i1, curShift & 15, SPLIT_X);
        int nz = CrustRamp.split(j0, j1, curShift >> 4, SPLIT_Z);
        // A moving picture's frame is its cell, already moved; a still one's is the ramp's frame.
        float fu = curCell >= 0 ? CrustScroll.cellX(curCell) : curFrame * CrustRamp.SIZE;
        float fv = curCell >= 0 ? CrustScroll.cellY(curCell) : curRow * CrustRamp.SIZE;
        for (int a = 0; a < nx; a++) {
            int x0 = SPLIT_X[3 * a], x1 = SPLIT_X[3 * a + 1];
            float u0 = fu + SPLIT_X[3 * a + 2] + INSET, u1 = fu + SPLIT_X[3 * a + 2] + (x1 - x0) - INSET;
            for (int b = 0; b < nz; b++) {
                int z0 = SPLIT_Z[3 * b], z1 = SPLIT_Z[3 * b + 1];
                float v0 = fv + SPLIT_Z[3 * b + 2] + INSET, v1 = fv + SPLIT_Z[3 * b + 2] + (z1 - z0) - INSET;
                crustCorner(lx, lz, x0, z0, -1, -1, c, u0, v0);
                crustCorner(lx, lz, x0, z1, -1, 1, c, u0, v1);
                crustCorner(lx, lz, x1, z1, 1, 1, c, u1, v1);
                crustCorner(lx, lz, x1, z0, 1, -1, c, u1, v0);
            }
        }
    }

    private static void crustCorner(int lx, int lz, int i, int j, int sx, int sz, float[] c, float u, float v) {
        double px = i / 16.0 + sx * OVERLAP, pz = j / 16.0 + sz * OVERLAP;
        double y = LavaContour.bilinear(c[0], c[1], c[2], c[3], px, pz) + LIFT;
        crustPut(lx + (float) px, (float) y, lz + (float) pz, u, v);
    }

    private static void crustPut(float x, float y, float z, float u, float v) {
        atlasPut(x, y, z, u / CrustTexture.WIDTH, v / CrustTexture.HEIGHT);
    }

    /** A crust corner with its texture coordinates as they are, in the atlas. */
    private static void atlasPut(float x, float y, float z, float u, float v) {
        CRUST.add(x);
        CRUST.add(y);
        CRUST.add(z);
        CRUST.add(u);
        CRUST.add(v);
        CRUST.add(Float.intBitsToFloat(curLight));
        CRUST.add(plates ? curShade : curShade * CrustLook.dim(curFrame));
    }

    /** The shade of the crust being laid: 1 on its top, a side's shade on its walls ({@link LavaSheet#shade}). */
    private static float curShade = 1f;

    /**
     * The sprite of the column's look ({@link #curFrame}): the mod's cooling crust, black with glowing cracks, for both
     * crusted and hot crust (round 389; vanilla's magma before, a floor of magma boxes in a regular grid), the thicker
     * hot crust darker ({@link CrustLook#dim}).
     */
    private static TextureAtlasSprite lookSprite() {
        return hotCrust;
    }

    private static void lookCorner(int lx, int lz, int i, int j, int sx, int sz, float[] c, float u, float v) {
        double px = i / 16.0 + sx * OVERLAP, pz = j / 16.0 + sz * OVERLAP;
        double y = LavaContour.bilinear(c[0], c[1], c[2], c[3], px, pz) + LIFT;
        atlasPut(lx + (float) px, (float) y, lz + (float) pz, u, v);
    }

    /** How far a quad reaches past its pixels, in blocks: a thirty-second of a pixel. */
    static final double OVERLAP = 1 / 512.0;

    private static void corner(int lx, int lz, int i, int j, int sx, int sz, float[] c, boolean runs, double angle) {
        double fx = i / 16.0, fz = j / 16.0;
        double px = fx + sx * OVERLAP, pz = fz + sz * OVERLAP;
        double y = LavaContour.bilinear(c[0], c[1], c[2], c[3], px, pz);
        TextureAtlasSprite sprite;
        if (runs) {
            LavaContour.flowUv(angle, fx, fz, UV);
            sprite = flow;
        } else {
            UV[0] = 16 * fx;
            UV[1] = 16 * fz;
            sprite = still;
        }
        OUT.add(lx + (float) px);
        OUT.add((float) y);
        OUT.add(lz + (float) pz);
        OUT.add(sprite.getU(UV[0]));
        OUT.add(sprite.getV(UV[1]));
        if (smoothTint) {
            double level = LavaContour.bilinear(CORNER_GLOW[0], CORNER_GLOW[1], CORNER_GLOW[2], CORNER_GLOW[3], fx, fz);
            OUT.add(Float.intBitsToFloat(LavaGlow.argb(level) & 0xFFFFFF));
        } else {
            OUT.add(curTint);
        }
    }

    /** The cells of a block and the ring of its neighbours' cells, for {@link LavaSheet#faces}; the faces found. */
    private static final boolean[] GRID = new boolean[18 * 18];
    private static final int[] FACES = new int[5 * LavaSheet.most(16)];
    private static final float[] EDGE = new float[8];
    /** How far a wall reaches under the sheet or ground at its foot, in blocks: a quarter of a pixel. */
    static final float SEAM = 1 / 64f;

    /**
     * The sides of a block's sheet (client-smooth design 3.3, layer 3): where the sheet ends against ground or air, a
     * face of lava from its own ground up to its surface; where it meets a neighbour's sheet at another height, the
     * wall of the step between the two, drawn by the higher down to the lower sheet ({@link LavaSheet#coats}, round
     * 385); a side over a drop of {@link LavaSheet#DROP} blocks in the crust's look ({@link #lipWall}). Cells as the surface's: a pixel near, four pixels further;
     * a block wholly inside among four wholly inside is one cell. {@code c} the block's corners and {@code ground} its
     * ground, over the mesh's height.
     */
    private static void sides(FlowView v, FlowView.Tile t, int lx, int lz, int cell, float[] c, float ground, float meshY) {
        int i = lz << 4 | lx;
        boolean inside = t.state[i] == LavaContour.INSIDE;
        int n = 16 / cell;
        if (inside && whole(v, t, lx + 1, lz) && whole(v, t, lx - 1, lz) && whole(v, t, lx, lz + 1) && whole(v, t, lx, lz - 1)) {
            n = 1;
        }
        int px = 16 / n, half = px / 2;
        for (int r = 0; r < n; r++) {
            for (int k = 0; k < n; k++) {
                GRID[LavaSheet.at(n, k, r)] = inside || LavaContour.set(t.latch[i], k * px + half, r * px + half);
            }
        }
        for (int k = 0; k < n; k++) {
            int along = k * px + half, far = (n - 1) * px + half;
            GRID[LavaSheet.at(n, -1, k)] = lavaAt(v, t, lx - 1, lz, far, along);
            GRID[LavaSheet.at(n, n, k)] = lavaAt(v, t, lx + 1, lz, half, along);
            GRID[LavaSheet.at(n, k, -1)] = lavaAt(v, t, lx, lz - 1, along, far);
            GRID[LavaSheet.at(n, k, n)] = lavaAt(v, t, lx, lz + 1, along, half);
        }
        int count = LavaSheet.faces(GRID, n, FACES);
        boolean edges = false;
        int vel = t.next.vel[i] & 0xFF;
        for (int f = 0; f < count; f++) {
            int o = 5 * f, side = FACES[o], line = FACES[o + 1] * px, from = FACES[o + 2] * px, to = FACES[o + 3] * px;
            boolean alongZ = side == LavaSheet.WEST || side == LavaSheet.EAST;
            int ax = alongZ ? line : from, az = alongZ ? from : line, bx = alongZ ? line : to, bz = alongZ ? to : line;
            float a1 = (float) LavaContour.bilinear(c[0], c[1], c[2], c[3], ax / 16.0, az / 16.0);
            float b1 = (float) LavaContour.bilinear(c[0], c[1], c[2], c[3], bx / 16.0, bz / 16.0);
            float a0, b0;
            boolean lip, fall = false;
            if (FACES[o + 4] == LavaSheet.OPEN) {
                a0 = b0 = ground;
                // On the block's border, what is beyond is the next column: a lip where its ground lies far under.
                boolean border = side == LavaSheet.WEST || side == LavaSheet.NORTH ? line == 0 : line == 16;
                double beyond = border ? beyondTop(side, lx, lz) - meshY : Double.NaN;
                lip = LavaSheet.overDrop(beyond, beyond, ground);
                // Lava running over the lip onto the bare ground below falls down the step to it (round 375).
                if (border && falls(t, i, side, vel, beyond, beyond, ground)) {
                    a0 = b0 = (float) beyond;
                    lip = false;
                    fall = true;
                }
            } else {
                if (!edges) {
                    borders(v, t, lx, lz, meshY);
                    edges = true;
                }
                float e0 = EDGE[2 * side], e1 = EDGE[2 * side + 1];
                a0 = e0 + (e1 - e0) * from / 16f;
                b0 = e0 + (e1 - e0) * to / 16f;
                if (!LavaSheet.ownsWall(a1, b1, a0, b0, side == LavaSheet.EAST || side == LavaSheet.SOUTH)) continue;
                if (falls(t, i, side, vel, a0, b0, ground)) {
                    // Lava pouring down the step to the sheet below: a fall over the whole riser (round 375).
                    lip = false;
                    fall = true;
                } else if (LavaSheet.coats(a0, b0, ground)) {
                    // A step inside the flow, lava on both treads: its riser is coated down to the lower sheet, so a
                    // flow on a staircase reads as one body of lava draped over the steps (round 385).
                    lip = false;
                } else {
                    // Over a real drop the riser under the sheet's own ground is the ground's: the wall stops there.
                    lip = LavaSheet.overDrop(a0, b0, ground);
                    a0 = (float) LavaSheet.wallFoot(a0, ground);
                    b0 = (float) LavaSheet.wallFoot(b0, ground);
                }
            }
            if (a1 - a0 <= 1e-3f && b1 - b0 <= 1e-3f) continue;
            // A wall reaches a little under the sheet below it and a hair over the one above: its runs end mid-edge
            // where the sheets' quads do not, and the graphics card left the ground showing in dotted seams there.
            a0 = Math.min(a0, a1) - SEAM;
            b0 = Math.min(b0, b1) - SEAM;
            a1 += (float) OVERLAP;
            b1 += (float) OVERLAP;
            if (fall) fallFaces++;
            // Shaded as the game shades a block's side, so that coated steps read as steps (round 386).
            float top = curTint;
            curTint = Float.intBitsToFloat(LavaSheet.shaded(Float.floatToRawIntBits(top), LavaSheet.shade(alongZ)));
            if (lip) {
                lipWall(lx + ax / 16f, lz + az / 16f, a0, a1, lx + bx / 16f, lz + bz / 16f, b0, b1, from, to);
            } else {
                wall(lx + ax / 16f, lz + az / 16f, a0, a1, lx + bx / 16f, lz + bz / 16f, b0, b1, from / 2f, to / 2f);
            }
            curTint = top;
            // The crust's wall, a hair outside, kept whether the column is crusted yet or not. It stands under the
            // overhang of the crust's top (which reaches OVERLAP past its pixels) and up past that top: with the wall
            // a LIFT outside and no higher than the sheet's, a sliver between the two showed the glowing sheet as a
            // thin orange line along every edge of a crusted step (round 385).
            float ox = side == LavaSheet.WEST ? -SKIN : side == LavaSheet.EAST ? SKIN : 0;
            float oz = side == LavaSheet.NORTH ? -SKIN : side == LavaSheet.SOUTH ? SKIN : 0;
            geo.wall(curColumn, lx + ax / 16f + ox, lz + az / 16f + oz, a0, a1 + LIFT, lx + bx / 16f + ox,
                    lz + bz / 16f + oz, b0, b1 + LIFT, from, to);
        }
    }

    /**
     * Whether column {@code i} of the tile pours over side {@code side} as a lava fall (round 375): the surface beyond
     * lies a step under its ground ({@link LavaSheet#fallDrop}) and its lava runs out that way now
     * ({@link LavaSheet#pours}), or it has poured there before while the tile has been held: the face of the fall stays,
     * a drape that crusts over with the column (its crust is laid on every wall), until the column has set and the
     * server's basalt takes its place. A side found pouring is marked in the tile's {@link FlowView.Tile#poured}.
     */
    private static boolean falls(FlowView.Tile t, int i, int side, int vel, double beyond0, double beyond1, double ground) {
        if (!LavaSheet.fallDrop(beyond0, beyond1, ground)) return false;
        int bit = 1 << side;
        if (LavaSheet.pours(vel, side)) {
            t.poured[i] |= (byte) bit;
            return true;
        }
        return (t.poured[i] & bit) != 0;
    }

    /** Fall faces laid since the counts were reset, for the debug line. */
    static long fallFaces;

    /** Whether block {@code (lx, lz)} of the tile (or of the tile beside it) is in the flow and wholly inside its edge. */
    private static boolean whole(FlowView v, FlowView.Tile t, int lx, int lz) {
        if (GONE[(lz + 1) * 18 + lx + 1]) return false;
        FlowView.Tile nt = tileOf(v, t, lx, lz);
        if (nt == null) return false;
        int ni = (((t.tz << 4) + lz) & 15) << 4 | (((t.tx << 4) + lx) & 15);
        return nt.next.top[ni] != FlowView.ABSENT && nt.state[ni] == LavaContour.INSIDE;
    }

    /** Whether pixel {@code (px, pz)} of block {@code (lx, lz)} of the tile (or of the tile beside it) holds lava. */
    private static boolean lavaAt(FlowView v, FlowView.Tile t, int lx, int lz, int px, int pz) {
        if (GONE[(lz + 1) * 18 + lx + 1]) return false;
        FlowView.Tile nt = tileOf(v, t, lx, lz);
        if (nt == null) return false;
        int ni = (((t.tz << 4) + lz) & 15) << 4 | (((t.tx << 4) + lx) & 15);
        if (nt.next.top[ni] == FlowView.ABSENT) return false;
        byte st = nt.state[ni];
        if (st == LavaContour.INSIDE) return true;
        return st == LavaContour.CROSSING && nt.latch[ni] != null && LavaContour.set(nt.latch[ni], px, pz);
    }

    private static FlowView.Tile tileOf(FlowView v, FlowView.Tile t, int lx, int lz) {
        if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) return t;
        return v.tiles.get(FlowView.key(((t.tx << 4) + lx) >> 4, ((t.tz << 4) + lz) >> 4));
    }

    /**
     * The heights of the four neighbours' sheets along this block's borders, over the mesh's height, into
     * {@link #EDGE}: for each side (west, east, north, south) the neighbour's own corner heights at the border's two
     * ends, the end of least z or x first. A neighbour not in the flow is left as it was: no shared face asks for it.
     */
    private static void borders(FlowView v, FlowView.Tile t, int lx, int lz, float meshY) {
        for (int side = 0; side < 4; side++) {
            boolean alongZ = side == LavaSheet.WEST || side == LavaSheet.EAST;
            int nx = lx + (side == LavaSheet.WEST ? -1 : side == LavaSheet.EAST ? 1 : 0);
            int nz = lz + (side == LavaSheet.NORTH ? -1 : side == LavaSheet.SOUTH ? 1 : 0);
            double own = H[(nz + 1) * 18 + nx + 1];
            FlowView.Tile nt = tileOf(v, t, nx, nz);
            if (nt == null || Double.isNaN(own)) continue;
            int ni = (((t.tz << 4) + nz) & 15) << 4 | (((t.tx << 4) + nx) & 15);
            double floor = v.baseY + (nt.next.top[ni] - (nt.next.thick[ni] & 0xFF)) / 16.0 + LEAST;
            int ax = side == LavaSheet.EAST ? lx + 1 : lx, az = side == LavaSheet.SOUTH ? lz + 1 : lz;
            int bx = alongZ ? ax : lx + 1, bz = alongZ ? lz + 1 : az;
            EDGE[2 * side] = (float) (cornerAt(ax, az, own, floor) - meshY);
            EDGE[2 * side + 1] = (float) (cornerAt(bx, bz, own, floor) - meshY);
        }
    }

    /**
     * A wall from {@code (ax, az)} to {@code (bx, bz)}, tile-local, between the heights given at each end, in the
     * flowing lava as the game draws the side of a fluid: half the sprite across a block ({@code u0} to {@code u1}),
     * its top row as high as the wall, so that the sprite's own run reads as lava pouring down. Drawn both ways round.
     */
    private static void wall(float ax, float az, float a0, float a1, float bx, float bz, float b0, float b1, float u0, float u1) {
        // A block high at a time from the top down (CrustLook.strips), so that a tall step is not one pulled-out sprite.
        int n = CrustLook.strips(a0, a1, b0, b1, STRIPS);
        for (int s = 0; s < n; s++) {
            int o = CrustLook.STRIP * s;
            float sa0 = STRIPS[o], sa1 = STRIPS[o + 1], sb0 = STRIPS[o + 2], sb1 = STRIPS[o + 3];
            float va = 8 * STRIPS[o + 4], vb = 8 * STRIPS[o + 5];
            float[][] q = {{ax, sa0, az, u0, va}, {ax, sa1, az, u0, 0}, {bx, sb1, bz, u1, 0}, {bx, sb0, bz, u1, vb}};
            for (int k = 0; k < 4; k++) put(q[k]);
            for (int k = 3; k >= 0; k--) put(q[k]);
        }
    }

    /**
     * The lip of a step, a side of the sheet over a drop ({@link LavaSheet#overDrop}): drawn as the wall is, but in the
     * crust's look, the cooling crust, its pixels along the wall from {@code p0} to {@code p1} and a block of the sprite a
     * block high, its top row at the top of the wall. The face the lava turns to the drop is its chilled skin, not a
     * glowing coat hung on the step. Drawn both ways round.
     */
    private static void lipWall(float ax, float az, float a0, float a1, float bx, float bz, float b0, float b1, int p0, int p1) {
        TextureAtlasSprite sp = hotCrust;
        float u0 = sp.getU(p0), u1 = sp.getU(p1), top = sp.getV(0);
        int n = CrustLook.strips(a0, a1, b0, b1, STRIPS);
        for (int s = 0; s < n; s++) {
            int o = CrustLook.STRIP * s;
            float va = sp.getV(16 * STRIPS[o + 4]), vb = sp.getV(16 * STRIPS[o + 5]);
            float[][] q = {{ax, STRIPS[o], az, u0, va}, {ax, STRIPS[o + 1], az, u0, top},
                    {bx, STRIPS[o + 3], bz, u1, top}, {bx, STRIPS[o + 2], bz, u1, vb}};
            for (int k = 0; k < 4; k++) putAtlas(q[k]);
            for (int k = 3; k >= 0; k--) putAtlas(q[k]);
        }
    }

    /** A corner of the sheet whose texture coordinates are in the atlas already. */
    private static void putAtlas(float[] p) {
        OUT.add(p[0]);
        OUT.add(p[1]);
        OUT.add(p[2]);
        OUT.add(p[3]);
        OUT.add(p[4]);
        OUT.add(curTint);
    }

    /**
     * The drawn top of the column beyond side {@code side} of block {@code (lx, lz)} of the tile being built: its
     * sheet, or its bare ground where the field has it ahead of the front; NaN where the field has nothing there.
     */
    private static double beyondTop(int side, int lx, int lz) {
        int nx = lx + (side == LavaSheet.WEST ? -1 : side == LavaSheet.EAST ? 1 : 0);
        int nz = lz + (side == LavaSheet.NORTH ? -1 : side == LavaSheet.SOUTH ? 1 : 0);
        return H[(nz + 1) * 18 + nx + 1];
    }

    /** A wall's strips, {@link CrustLook#strips}. */
    private static final float[] STRIPS = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];

    /**
     * The crust on a wall, a hair outside it: the column's frame, its pixels along the wall from {@code p0} to {@code
     * p1}, its top row at the top of the wall, as deep as the wall in pixels (a block at most). Drawn both ways round.
     */
    private static void crustWall(float ax, float az, float a0, float a1, float bx, float bz, float b0, float b1, int p0, int p1) {
        if (!plates) {
            TextureAtlasSprite sp = lookSprite();
            float u0 = sp.getU(p0), u1 = sp.getU(p1), top = sp.getV(0);
            int n = CrustLook.strips(a0, a1, b0, b1, STRIPS);
            for (int s = 0; s < n; s++) {
                int o = CrustLook.STRIP * s;
                float va = sp.getV(16 * STRIPS[o + 4]), vb = sp.getV(16 * STRIPS[o + 5]);
                float[][] q = {{ax, STRIPS[o], az, u0, va}, {ax, STRIPS[o + 1], az, u0, top},
                        {bx, STRIPS[o + 3], bz, u1, top}, {bx, STRIPS[o + 2], bz, u1, vb}};
                for (int k = 0; k < 4; k++) atlasPut(q[k][0], q[k][1], q[k][2], q[k][3], q[k][4]);
                for (int k = 3; k >= 0; k--) atlasPut(q[k][0], q[k][1], q[k][2], q[k][3], q[k][4]);
            }
            return;
        }
        float fu = curFrame * CrustRamp.SIZE, fv = curRow * CrustRamp.SIZE;
        float u0 = fu + p0 + INSET, u1 = fu + p1 - INSET;
        float va = fv + 16 * Math.min(1, a1 - a0) - INSET, vb = fv + 16 * Math.min(1, b1 - b0) - INSET, top = fv + INSET;
        float[][] q = {{ax, a0, az, u0, va}, {ax, a1, az, u0, top}, {bx, b1, bz, u1, top}, {bx, b0, bz, u1, vb}};
        for (int k = 0; k < 4; k++) crustPut(q[k][0], q[k][1], q[k][2], q[k][3], q[k][4]);
        for (int k = 3; k >= 0; k--) crustPut(q[k][0], q[k][1], q[k][2], q[k][3], q[k][4]);
    }

    private static void put(float[] p) {
        OUT.add(p[0]);
        OUT.add(p[1]);
        OUT.add(p[2]);
        OUT.add(flow.getU(p[3]));
        OUT.add(flow.getV(p[4]));
        OUT.add(curTint);
    }

    private static void upload(FlowView.Tile t) {
        int n = OUT.size() / 24;
        t.quads = n;
        if (n == 0) return;
        BufferBuilder b = BUILDER;
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        float[] e = OUT.elements();
        for (int k = 0; k < n * 4; k++) {
            int o = k * 6;
            int c = Float.floatToRawIntBits(e[o + 5]);
            b.vertex(e[o], e[o + 1], e[o + 2]).uv(e[o + 3], e[o + 4]).color(c >> 16 & 255, c >> 8 & 255, c & 255, 255)
                    .uv2(LightTexture.FULL_BRIGHT).endVertex();
        }
        if (t.buffer == null) t.buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        t.buffer.bind();
        t.buffer.upload(b.end());
        VertexBuffer.unbind();
    }

    private static void uploadCrust(FlowView.Tile t) {
        int n = CRUST.size() / 28;
        t.crustQuads = n;
        if (n == 0) return;
        BufferBuilder b = BUILDER;
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        float[] e = CRUST.elements();
        for (int k = 0; k < n * 4; k++) {
            int o = k * 7;
            b.vertex(e[o], e[o + 1], e[o + 2]).uv(e[o + 3], e[o + 4]).color(e[o + 6], e[o + 6], e[o + 6], 1f)
                    .uv2(Float.floatToRawIntBits(e[o + 5])).endVertex();
        }
        if (t.crustBuffer == null) t.crustBuffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        t.crustBuffer.bind();
        t.crustBuffer.upload(b.end());
        VertexBuffer.unbind();
    }

    // === Drawing ===========================================================

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || !on()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || ClientLavaFlows.all().isEmpty()) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        boolean begun = false;
        for (FlowView v : ClientLavaFlows.all()) {
            for (FlowView.Tile t : v.tiles.values()) {
                if (t.buffer == null || t.quads == 0 || t.band > 2) continue;
                int x0 = t.tx << 4, z0 = t.tz << 4;
                if (!event.getFrustum().isVisible(new AABB(x0, t.minY - 0.1, z0, x0 + 16, t.maxY + 0.1, z0 + 16))) continue;
                if (!begun) {
                    begun = true;
                    RenderSystem.enableDepthTest();
                    RenderSystem.depthMask(true);
                    RenderSystem.disableBlend();
                    RenderSystem.enableCull();
                    RenderSystem.enablePolygonOffset();
                    RenderSystem.polygonOffset(-1f, -1f);
                    mc.gameRenderer.lightTexture().turnOnLightLayer();
                    RenderSystem.setShader(GameRenderer::getParticleShader);
                    RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                }
                pose.pushPose();
                pose.translate(x0 - cam.x, t.meshY - cam.y, z0 - cam.z);
                t.buffer.bind();
                t.buffer.drawWithShader(pose.last().pose(), event.getProjectionMatrix(), GameRenderer.getParticleShader());
                pose.popPose();
            }
        }
        if (!begun) return;
        // The crust, over the sheet: its own texture, cut out by the shader where the ramp is clear.
        boolean crustBegun = false;
        for (FlowView v : ClientLavaFlows.all()) {
            for (FlowView.Tile t : v.tiles.values()) {
                if (t.crustBuffer == null || t.crustQuads == 0 || t.band > 2) continue;
                int x0 = t.tx << 4, z0 = t.tz << 4;
                if (!event.getFrustum().isVisible(new AABB(x0, t.minY - 0.1, z0, x0 + 16, t.maxY + 0.1, z0 + 16))) continue;
                if (!crustBegun) {
                    crustBegun = true;
                    RenderSystem.polygonOffset(-2f, -4f);
                    RenderSystem.setShaderTexture(0, plates ? CrustTexture.location() : TextureAtlas.LOCATION_BLOCKS);
                }
                pose.pushPose();
                pose.translate(x0 - cam.x, t.meshY - cam.y, z0 - cam.z);
                t.crustBuffer.bind();
                t.crustBuffer.drawWithShader(pose.last().pose(), event.getProjectionMatrix(), GameRenderer.getParticleShader());
                pose.popPose();
            }
        }
        VertexBuffer.unbind();
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
    }

    /** The mesh's figures on the debug screen (F3), while a flow is known. */
    @SubscribeEvent
    public static void onDebugText(CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.options.renderDebug) return;
        if (CraterSmoke.near()) event.getLeft().add("Crater smoke: " + CraterSmoke.status(mc.level));
        if (ClientLavaFlows.all().isEmpty()) return;
        event.getLeft().add("Lava mesh: " + (on() ? status() : "off"));
        event.getLeft().add("Lava steam: " + com.jeladastudios.ftsgeology.client.particle.LavaSteamParticle.status(mc.level));
    }
}
