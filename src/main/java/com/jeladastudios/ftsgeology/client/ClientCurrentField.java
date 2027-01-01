// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.network.CurrentFieldPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaSight;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.jeladastudios.ftsgeology.volcano.preview.CurrentRunout;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

/**
 * Where the running eruption's current comes over the land, as the server told it (CurrentFieldPacket): the cloud's
 * shader reads it as a small texture in place of the ellipse's distance, and the client's own checks (whether the eye or
 * a bomb is in the current: CalderaSight) read the same field here. With none told, or one of another scene, everything
 * keeps to the ellipse.
 *
 * <p>The field knows only the broad ground. How a valley's floor is reached earlier and a ridge's back later the server
 * works out from the loaded land's own heights (CurrentRunout.factors), on a lattice of every eighth block; so does this,
 * from the client's own chunks, {@link #SPAN} points a side round the viewer, some of them a tick, for the shader as a
 * second small texture. Past them, and where nothing is loaded, the broad ground alone counts.</p>
 */
public final class ClientCurrentField {

    /** Lattice points a side round the viewer: five hundred blocks each way, as far as a server sweeps the current. */
    static final int SPAN = 128;
    /** Lattice points looked at a tick, and the most blocks read for them (down through the leaves over the ground). */
    private static final int POINTS_A_TICK = 2_048, READS_A_TICK = 4_000;
    /** How many points the viewer may go from the lattice's middle before it is laid out round them again. */
    private static final int RECENTRE = 8;
    /** The bit of {@code /ftsdebug ash} that draws the plain ellipse again (AshDebug). */
    static final int ELLIPSE = 1 << 29;

    private static long seed;
    private static CurrentRunout.Field field;
    private static double full = 1;
    private static int fieldTexture, dipTexture;
    private static boolean fieldFresh, dipFresh;

    private static ClientLevel level;
    /** The lattice's first point, in lattice steps; the top each point last had ({@link Integer#MIN_VALUE}: not read). */
    private static int firstX, firstZ, next;
    private static int[] tops;
    private static double[] ground;
    private static float[] factor;

    private ClientCurrentField() {}

    public static void receive(CurrentFieldPacket packet) {
        CurrentRunout.Field told = packet.field();
        if (told == null) {
            clear();
            return;
        }
        seed = packet.seed();
        full = packet.full();
        field = told;
        fieldFresh = false;
    }

    /** The scene is over, or the player left the world. */
    static void clear() {
        field = null;
        level = null;
        tops = null;
        ground = null;
        factor = null;
        dipFresh = false;
        if (fieldTexture != 0) GlStateManager._deleteTexture(fieldTexture);
        if (dipTexture != 0) GlStateManager._deleteTexture(dipTexture);
        fieldTexture = dipTexture = 0;
        fieldFresh = false;
    }

    /** Whether the scene's current is drawn over the land by the field told for it. */
    static boolean leads(CalderaPreviewPacket scene) {
        return field != null && scene != null && seed == scene.seed() && !AshDebug.off(ELLIPSE)
                && Math.abs(field.ox - scene.origin().getX() - 0.5) < 1 && Math.abs(field.oz - scene.origin().getZ() - 0.5) < 1;
    }

    /**
     * Where a place lies in the scene's current at a front of {@code front}, blocks from the vent: under 1 inside, as
     * the shader reads it; null where the ellipse says so.
     */
    static CalderaSight.Place place(CalderaPreviewPacket scene, double front) {
        if (front <= 0 || !leads(scene)) return null;
        CurrentRunout.Field f = field;
        double grown = full / front;
        return (x, z) -> f.arrive(f.ox + x, f.oz + z) * dip(f.ox + x, f.oz + z) * grown;
    }

    /** The valley's or the ridge's share of a place (CurrentRunout.factors), 1 where it is not known. */
    static double dip(double x, double z) {
        float[] a = factor;
        if (a == null) return 1;
        double gx = (x - 0.5) / CurrentRunout.LATTICE - firstX, gz = (z - 0.5) / CurrentRunout.LATTICE - firstZ;
        if (gx < 0 || gz < 0 || gx > SPAN - 1.001 || gz > SPAN - 1.001) return 1;
        return CurrentRunout.between(a, SPAN, gx, gz);
    }

    /** A game tick with the scene's current out: some of the lattice's heights read again, its shares worked out. */
    static void tick(ClientLevel now, CalderaPreviewPacket scene, Vec3 eye) {
        if (!leads(scene)) return;
        int wantX = Math.floorDiv((int) Math.floor(eye.x), CurrentRunout.LATTICE) - SPAN / 2;
        int wantZ = Math.floorDiv((int) Math.floor(eye.z), CurrentRunout.LATTICE) - SPAN / 2;
        if (now != level || tops == null) {
            level = now;
            tops = new int[SPAN * SPAN];
            ground = new double[SPAN * SPAN];
            java.util.Arrays.fill(tops, Integer.MIN_VALUE);
            java.util.Arrays.fill(ground, Double.NaN);
            factor = null;
            firstX = wantX;
            firstZ = wantZ;
            next = 0;
        } else if (Math.abs(wantX - firstX) > RECENTRE || Math.abs(wantZ - firstZ) > RECENTRE) {
            move(wantX, wantZ);
            work();
        }
        int reads = READS_A_TICK;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        var solid = Heightmap.Types.MOTION_BLOCKING_NO_LEAVES.isOpaque();
        int floor = now.getMinBuildHeight();
        for (int n = 0; n < POINTS_A_TICK && reads > 0; n++) {
            int k = next;
            next = (next + 1) % (SPAN * SPAN);
            int x = (firstX + k / SPAN) * CurrentRunout.LATTICE, z = (firstZ + k % SPAN) * CurrentRunout.LATTICE;
            if (!ClientCalderaGround.loaded(now, x >> 4, z >> 4)) {
                tops[k] = Integer.MIN_VALUE;
                ground[k] = Double.NaN;
            } else {
                int top = now.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                // The same top as last time: the ground under its leaves is kept (a client is sent no heightmap
                // without leaves, so they are stepped down through).
                if (top != tops[k]) {
                    int y = top - 1;
                    while (y > floor && y > top - 48 && !solid.test(now.getBlockState(at.set(x, y, z)))) {
                        y--;
                        reads--;
                    }
                    tops[k] = top;
                    ground[k] = y;
                }
            }
            if (next == 0) {
                work();
                break;
            }
        }
    }

    /** The lattice laid out from another first point, what both cover kept. */
    private static void move(int toX, int toZ) {
        int[] t = new int[SPAN * SPAN];
        double[] g = new double[SPAN * SPAN];
        java.util.Arrays.fill(t, Integer.MIN_VALUE);
        java.util.Arrays.fill(g, Double.NaN);
        int dx = toX - firstX, dz = toZ - firstZ;
        for (int i = Math.max(0, -dx); i < SPAN && i + dx < SPAN; i++) {
            for (int j = Math.max(0, -dz); j < SPAN && j + dz < SPAN; j++) {
                t[i * SPAN + j] = tops[(i + dx) * SPAN + j + dz];
                g[i * SPAN + j] = ground[(i + dx) * SPAN + j + dz];
            }
        }
        tops = t;
        ground = g;
        firstX = toX;
        firstZ = toZ;
        next = 0;
    }

    /** The lattice's shares worked out from its heights; none on its outermost points, which the texture repeats outward. */
    private static void work() {
        float[] f = CurrentRunout.factors(ground, SPAN);
        for (int i = 0; i < SPAN; i++) {
            f[i] = f[(SPAN - 1) * SPAN + i] = f[i * SPAN] = f[i * SPAN + SPAN - 1] = 1;
        }
        factor = f;
        dipFresh = false;
    }

    /**
     * The field given to the cloud's shader for this frame, its textures sent to the card where they are new; or the
     * ellipse ({@code spare} any texture, bound where none is read).
     *
     * @param unit blocks to the shader's unit
     */
    static void give(ShaderInstance shader, CalderaPreviewPacket scene, double front, double unit, int spare) {
        if (front <= 0 || !leads(scene)) {
            shader.setSampler("CurrentField", spare);
            shader.setSampler("CurrentDips", spare);
            shader.safeGetUniform("CurrentRun").set(0f, 0f, 1f, 0f);
            return;
        }
        if (!fieldFresh) sendField();
        if (!dipFresh || dipTexture == 0) sendDips();
        shader.setSampler("CurrentField", fieldTexture);
        shader.setSampler("CurrentDips", dipTexture);
        shader.safeGetUniform("CurrentRun").set((float) (unit / (field.cell * (field.nu + 2))),
                (float) (unit / (field.cell * (field.nv + 2))), (float) (full / front), 1f);
        // From the vent to the lattice's texture: its first point's middle is half a texel in. Its second axis (z) is
        // the texture's first, as it lies in memory.
        double span = SPAN * (double) CurrentRunout.LATTICE;
        double ox = factor == null ? -1e6 : field.ox - 0.5 - firstX * (double) CurrentRunout.LATTICE;
        double oz = factor == null ? -1e6 : field.oz - 0.5 - firstZ * (double) CurrentRunout.LATTICE;
        shader.safeGetUniform("CurrentDip").set((float) (ox / span + 0.5 / SPAN), (float) (oz / span + 0.5 / SPAN),
                (float) (unit / span), (float) (field.out(front / full / (1 - CurrentRunout.VALLEY)) / unit));
    }

    /**
     * The field's arrivals, how steep they rise (Field.steep) and how fast they change at the most on the way to any
     * other place (Field.reachSlopes), a ring of never reached round them, in half floats read between texels.
     */
    private static void sendField() {
        int w = field.nu + 2, h = field.nv + 2;
        FloatBuffer data = MemoryUtil.memAllocFloat(3 * w * h);
        float[] slopes = field.reachSlopes(CalderaTimeline.FRONT_Z * full);
        try {
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    boolean rim = i == 0 || j == 0 || i == w - 1 || j == h - 1;
                    data.put(3 * (j * w + i), rim ? CurrentRunout.NEVER : field.arriveAt(i - 1, j - 1));
                    data.put(3 * (j * w + i) + 1, rim ? 1 : field.steep(i - 1, j - 1, CalderaTimeline.FRONT_Z * full));
                    // On the ring, the nearest cell's: it knows of all that lies further in.
                    int si = Math.max(0, Math.min(field.nu - 1, i - 1)), sj = Math.max(0, Math.min(field.nv - 1, j - 1));
                    data.put(3 * (j * w + i) + 2, slopes[sj * field.nu + si]);
                }
            }
            if (fieldTexture == 0) fieldTexture = GlStateManager._genTexture();
            lay(fieldTexture, 4);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGB16F, w, h, 0, GL11.GL_RGB, GL11.GL_FLOAT, data);
        } finally {
            settle();
            MemoryUtil.memFree(data);
        }
        fieldFresh = true;
    }

    /** The lattice's shares, a byte each from the least a valley's floor can have to the most a ridge's back can. */
    private static void sendDips() {
        ByteBuffer data = MemoryUtil.memAlloc(SPAN * SPAN);
        try {
            for (int k = 0; k < SPAN * SPAN; k++) {
                double f = factor == null ? 1 : factor[k];
                data.put(k, (byte) Math.round((f - (1 - CurrentRunout.VALLEY)) / (CurrentRunout.VALLEY + CurrentRunout.RIDGE) * 255));
            }
            if (dipTexture == 0) dipTexture = GlStateManager._genTexture();
            lay(dipTexture, 1);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R8, SPAN, SPAN, 0, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, data);
        } finally {
            settle();
            MemoryUtil.memFree(data);
        }
        dipFresh = true;
    }

    /** A texture bound for its image, read between its texels and no further than its edge; the unpacking set plain. */
    private static void lay(int id, int alignment) {
        GlStateManager._bindTexture(id);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, alignment);
    }

    private static void settle() {
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        GlStateManager._bindTexture(0);
    }
}
