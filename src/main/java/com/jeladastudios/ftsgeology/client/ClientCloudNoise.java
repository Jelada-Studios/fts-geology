// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.volcano.preview.CloudNoise;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The great eruptions' cloud's noise cubes (CloudNoise) on the graphics card: made before the cloud is first drawn and
 * handed over a little at a time, so the eruption's start does not freeze.
 *
 * <p>The cubes were made the moment the cloud was first drawn, the big one's slices shared out over every core at once,
 * then sent to the graphics card whole, eight megabytes and their smaller levels in one frame, and the cloud's shader
 * used for the first time in the next. A Yellowstone eruption's first second and a half froze two or three frames for
 * a hundred milliseconds to a second each (round 309). Now:</p>
 * <ul>
 *   <li>the making starts at the first sign that a cloud may come ({@link #prepare}: Yellowstone's unrest within a day
 *   of its window, a volcano waking for a Plinian eruption, a small one erupting with a column, any scene the server
 *   sends), long before the cloud is drawn as a rule;</li>
 *   <li>it is made four slices of z at a time, one task after another on the game's own worker pool: one core at a
 *   time for a few seconds, the other workers free for the chunks. Only where a cloud is already waiting for it (a
 *   scene sent with no warning before it, a player joining in one) does a second run of tasks help ({@link #hurry}).
 *   No thread of its own, no shared cache;</li>
 *   <li>the smaller levels are made with it (CloudNoise.mips), not by the graphics card in one frame;</li>
 *   <li>the big cube goes over sixteen slices a frame, a megabyte; then its smaller levels and the detail cube;</li>
 *   <li>a frame after, the cloud's shader is drawn once into a single pixel (ClientCalderaPreview.warm), so the driver
 *   has it ready before the first real frame of ash.</li>
 * </ul>
 * <p>The bytes are let go once they are on the card; the textures, some nine megabytes, stay for the session.</p>
 */
final class ClientCloudNoise {

    private ClientCloudNoise() {}

    /** The seed the cubes have always been made with: the cloud keeps its shapes. */
    private static final long SEED = 0x5EEDCA1DL;
    /** Slices of z made by one task on the worker pool: a tenth of a second to a quarter on one core. */
    private static final int SLICES_A_TASK = 4;
    /** The most runs of tasks at once: one, and a second where a cloud waits. */
    private static final int MOST_RUNS = 2;
    /** Slices of z of the big cube sent to the graphics card a frame: a megabyte. */
    private static final int SLICES_A_FRAME = 16;

    private static final int NONE = 0, MAKING = 1, MADE = 2, SENDING = 3, SENT = 4, WARM = 5, FAILED = -1;
    /** Where it stands; written by the worker's last task (MADE) and by the render thread. */
    private static volatile int state = NONE;
    /** The cubes as made, and their smaller levels (level 1 first); null once sent. */
    private static volatile byte[] cube, detail;
    private static volatile byte[][] cubeMips, detailMips;
    private static long startedAt;
    /** The cube being made, the next slice no run has taken yet, the slices made, and the runs going. */
    private static CloudNoise.Slices making;
    private static final AtomicInteger nextSlice = new AtomicInteger(), slicesMade = new AtomicInteger();
    private static int runs;
    private static int sentSlices, framesSending;
    private static int noiseTexture, detailTexture;
    private static ByteBuffer staging;

    /** Starts making the cubes, if they are not made or being made. From any thread of the client. */
    static synchronized void prepare() {
        if (state != NONE) return;
        state = MAKING;
        startedAt = System.nanoTime();
        making = new CloudNoise.Slices(SEED);
        nextSlice.set(0);
        slicesMade.set(0);
        runs = 1;
        CloudNoise.Slices slices = making;
        submit(() -> makeSome(slices));
    }

    /**
     * As {@link #prepare}, and where the cubes are still being made a second run of tasks beside the first: a cloud is
     * waiting to be drawn (its scene came with no sign before it), and one core would keep it from view for some
     * seconds.
     */
    static synchronized void hurry() {
        prepare();
        CloudNoise.Slices now = making;
        if (state != MAKING || now == null || runs >= MOST_RUNS || nextSlice.get() >= now.size()) return;
        runs++;
        submit(() -> makeSome(now));
    }

    private static void submit(Runnable task) {
        try {
            net.minecraft.Util.backgroundExecutor().execute(task);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // The game shutting down.
            state = FAILED;
        }
    }

    /**
     * One task's share: the next few slices no run has taken, then the run's next task. The task that makes the last
     * of them makes the smaller levels and the detail cube too.
     */
    private static void makeSome(CloudNoise.Slices slices) {
        try {
            int size = slices.size();
            int from = nextSlice.getAndAdd(SLICES_A_TASK);
            if (from >= size) return;
            int to = Math.min(size, from + SLICES_A_TASK);
            slices.make(from, to);
            // Counted after the bytes are written: the task that counts the last slice sees every run's bytes.
            if (slicesMade.addAndGet(to - from) < size) {
                if (nextSlice.get() < size) submit(() -> makeSome(slices));
                return;
            }
            byte[] big = slices.cube();
            byte[][] bigMips = CloudNoise.mips(big, CloudNoise.SIZE, 4);
            byte[] small = CloudNoise.buildDetail(SEED);
            byte[][] smallMips = CloudNoise.mips(small, CloudNoise.DETAIL_SIZE, 1);
            cube = big;
            cubeMips = bigMips;
            detail = small;
            detailMips = smallMips;
            GeysersMod.LOGGER.debug("Eruption cloud noise made in {} ms, {} run(s)",
                    (System.nanoTime() - startedAt) / 1_000_000, runs);
            state = MADE;
        } catch (Throwable t) {
            GeysersMod.LOGGER.warn("Eruption cloud noise could not be made", t);
            state = FAILED;
        }
    }

    /** Whether the cubes are on the graphics card, ready to be read. */
    static boolean ready() {
        return state >= SENT;
    }

    /** Whether the cloud's shader is yet to be drawn once to have the driver ready it (ClientCalderaPreview.warm). */
    static boolean warmDue() {
        return state == SENT;
    }

    /** The shader has been drawn: by the warm-up, or by the cloud itself. */
    static void warmed() {
        if (state == SENT) state = WARM;
    }

    static int noise() {
        return noiseTexture;
    }

    static int detail() {
        return detailTexture;
    }

    /**
     * A frame's share of the sending, on the render thread: nothing until the cubes are made; then the textures laid
     * out and the detail cube sent; then the big cube sixteen slices a frame, and its smaller levels at the end.
     */
    static void frame() {
        int now = state;
        if (now != MADE && now != SENDING) return;
        resetUnpack();
        try {
            if (now == MADE) {
                framesSending = 0;
                sentSlices = 0;
                // The most sent at once: a frame's slices of the big cube, or its first smaller level whole.
                int half = CloudNoise.SIZE / 2;
                int detailBytes = CloudNoise.DETAIL_SIZE * CloudNoise.DETAIL_SIZE * CloudNoise.DETAIL_SIZE;
                staging = MemoryUtil.memAlloc(Math.max(Math.max(SLICES_A_FRAME * CloudNoise.SIZE * CloudNoise.SIZE * 4,
                        half * half * half * 4), detailBytes));
                detailTexture = layOut(CloudNoise.DETAIL_SIZE, detailMips.length, GL30.GL_R8, GL11.GL_RED);
                GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 1);
                send(detailTexture, 0, 0, CloudNoise.DETAIL_SIZE, CloudNoise.DETAIL_SIZE, detail, 0, GL11.GL_RED, 1);
                for (int l = 0; l < detailMips.length; l++) {
                    int n = CloudNoise.DETAIL_SIZE >> (l + 1);
                    send(detailTexture, l + 1, 0, n, n, detailMips[l], 0, GL11.GL_RED, 1);
                }
                noiseTexture = layOut(CloudNoise.SIZE, cubeMips.length, GL11.GL_RGBA8, GL11.GL_RGBA);
                state = SENDING;
                return;
            }
            framesSending++;
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
            int n = CloudNoise.SIZE;
            if (sentSlices < n) {
                int slices = Math.min(SLICES_A_FRAME, n - sentSlices);
                send(noiseTexture, 0, sentSlices, slices, n, cube, sentSlices * n * n * 4, GL11.GL_RGBA, 4);
                sentSlices += slices;
                return;
            }
            for (int l = 0; l < cubeMips.length; l++) {
                int m = n >> (l + 1);
                send(noiseTexture, l + 1, 0, m, m, cubeMips[l], 0, GL11.GL_RGBA, 4);
            }
            GeysersMod.LOGGER.debug("Eruption cloud noise sent over {} frames, {} ms after it was asked for",
                    framesSending, (System.nanoTime() - startedAt) / 1_000_000);
            // The bytes are on the card: let go of them.
            making = null;
            cube = null;
            detail = null;
            cubeMips = null;
            detailMips = null;
            MemoryUtil.memFree(staging);
            staging = null;
            state = SENT;
        } finally {
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        }
    }

    /** Whatever the last image upload left in the unpack state would skew the cubes. */
    private static void resetUnpack() {
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);
    }

    /**
     * A repeating cube's texture with room for every level, none of it filled yet: filtered between texels and between
     * its levels, as the cloud reads it.
     */
    private static int layOut(int size, int smaller, int internal, int format) {
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, id);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
        GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_MAX_LEVEL, smaller);
        for (int l = 0; l <= smaller; l++) {
            int n = size >> l;
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, l, internal, n, n, n, 0, format, GL11.GL_UNSIGNED_BYTE,
                    (ByteBuffer) null);
        }
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
        return id;
    }

    /**
     * Slices {@code from} to {@code from + depth} of one level of a cube, {@code side} texels a side, from
     * {@code bytes} at {@code offset}, through the staging buffer.
     */
    private static void send(int id, int level, int from, int depth, int side, byte[] bytes, int offset, int format,
                             int channels) {
        int length = side * side * depth * channels;
        ByteBuffer buffer = staging;
        buffer.clear();
        buffer.put(bytes, offset, length).flip();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, id);
        GL12.glTexSubImage3D(GL12.GL_TEXTURE_3D, level, 0, 0, from, side, side, depth, format, GL11.GL_UNSIGNED_BYTE,
                buffer);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
    }
}
