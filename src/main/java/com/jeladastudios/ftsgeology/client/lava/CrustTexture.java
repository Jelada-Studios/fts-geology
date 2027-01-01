// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.InputStream;
import java.util.Optional;

/**
 * The crust ramp as a texture (client-smooth design section 3.3, layer 2): made by the client from sprites the game and
 * the mod already have, never a picture of its own in the jar. Sixteen frames of sixteen pixels across, one row of
 * frames a material ({@link CrustRamp#MATERIALS}); a pixel of a frame is the warm crust, the cracked glowing rock or the
 * material's cold rock as {@link CrustRamp#stage} says, or clear.
 *
 * <p>The sprites are read from the resource packs in force, so a pack that draws basalt otherwise has its own basalt on
 * the lava too: the first square of each (an animated sprite is a strip of frames; the first is taken), brought to
 * sixteen pixels by taking the nearest. Made again after every resource reload, on the render thread when next asked
 * for.</p>
 *
 * <p>Under the ramp lie the cells of the channels' moving crust ({@link CrustScroll}): small pictures of a frame moved
 * down a channel by the tick's offset, written again once a tick where their offset has stepped, and only their rows
 * sent to the graphics card. The ramp's frames are kept here as numbers too, to write the cells from.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CrustTexture {

    private CrustTexture() {}

    /** Where the texture is kept in the texture manager. */
    public static final ResourceLocation LOCATION = new ResourceLocation(GeysersMod.MODID, "dynamic/lava_crust");
    /** The texture's size: the ramp, sixteen frames across and a row a material, and the moving cells under it. */
    public static final int WIDTH = Math.max(CrustRamp.FRAMES * CrustRamp.SIZE, CrustScroll.WIDTH), HEIGHT = CrustScroll.HEIGHT;

    private static final ResourceLocation WARM = new ResourceLocation(GeysersMod.MODID, "textures/block/cooling_lava_crust.png");
    private static final ResourceLocation CRACKED = new ResourceLocation("minecraft", "textures/block/magma.png");
    /** The cold rock of each material: pahoehoe, aa, blocky andesite, lava under water. */
    private static final ResourceLocation[] COLD = {
            new ResourceLocation("minecraft", "textures/block/smooth_basalt.png"),
            new ResourceLocation("minecraft", "textures/block/basalt_top.png"),
            new ResourceLocation("minecraft", "textures/block/blackstone.png"),
            new ResourceLocation("minecraft", "textures/block/smooth_basalt.png")};

    private static DynamicTexture texture;
    private static volatile boolean stale = true;
    /** The ramp's frames as they were written, 256 pixels a frame, a material's sixteen frames after another's. */
    private static final int[] FRAMES = new int[CrustRamp.MATERIALS * CrustRamp.FRAMES * 256];
    private static final int[] CELL = new int[256], FRAME = new int[256];
    /** The rows of the texture written since the last upload, in pixels; none while {@code dirtyLo > dirtyHi}. */
    private static int dirtyLo = Integer.MAX_VALUE, dirtyHi = -1;

    @SubscribeEvent
    public static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) rm -> stale = true);
    }

    /** The texture's place, made or made again first if the resources have changed. On the render thread. */
    public static ResourceLocation location() {
        if (stale || texture == null) build();
        return LOCATION;
    }

    /** The ramp as it stands, for a look at it; null before it is made. */
    public static NativeImage image() {
        return texture == null ? null : texture.getPixels();
    }

    private static void build() {
        stale = false;
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        int[] warm = sprite(rm, WARM), cracked = sprite(rm, CRACKED);
        if (texture == null) {
            texture = new DynamicTexture(WIDTH, HEIGHT, true);
            Minecraft.getInstance().getTextureManager().register(LOCATION, texture);
        }
        NativeImage img = texture.getPixels();
        if (img == null) return;
        fill(img, warm, cracked, rm);
        texture.upload();
        dirtyLo = Integer.MAX_VALUE;
        dirtyHi = -1;
        // The cells hold pictures of the old ramp: written again at the next tick.
        LavaMesh.SCROLL.invalidate();
    }

    /** Writes every frame of every material into the image. */
    private static void fill(NativeImage img, int[] warm, int[] cracked, ResourceManager rm) {
        float[] p = CrustRamp.pattern();
        for (int m = 0; m < CrustRamp.MATERIALS; m++) {
            int[] cold = sprite(rm, COLD[m]);
            for (int k = 0; k < CrustRamp.FRAMES; k++) {
                for (int z = 0; z < CrustRamp.SIZE; z++) {
                    for (int x = 0; x < CrustRamp.SIZE; x++) {
                        int i = z * CrustRamp.SIZE + x;
                        int st = CrustRamp.stage(p[i], k);
                        int c = st < 0 ? 0 : st == CrustRamp.WARM ? warm[i] : st == CrustRamp.CRACKED ? cracked[i] : cold[i];
                        // Covered pixels are wholly opaque, whatever the sprite holds: the sheet is cut out, not blended.
                        if (st >= 0) c |= 0xFF000000;
                        img.setPixelRGBA(k * CrustRamp.SIZE + x, m * CrustRamp.SIZE + z, c);
                        FRAMES[(m * CrustRamp.FRAMES + k) * 256 + i] = c;
                    }
                }
            }
        }
    }

    /**
     * Writes cell {@code cell} as frame {@code frame} of material row {@code row} moved by {@code offset}
     * ({@link CrustScroll#shift}); sent to the graphics card at the next {@link #uploadCells}. Only once the ramp is made
     * ({@link #ready}). On the render thread.
     */
    static void writeCell(int cell, int row, int frame, int offset) {
        NativeImage img = image();
        if (img == null) return;
        System.arraycopy(FRAMES, (row * CrustRamp.FRAMES + frame) * 256, FRAME, 0, 256);
        CrustScroll.shift(FRAME, offset, CELL);
        int x0 = CrustScroll.cellX(cell), y0 = CrustScroll.cellY(cell);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) img.setPixelRGBA(x0 + x, y0 + z, CELL[z << 4 | x]);
        }
        dirtyLo = Math.min(dirtyLo, y0);
        dirtyHi = Math.max(dirtyHi, y0 + 15);
    }

    /**
     * Whether the ramp is made and stands, so that cells can be written from it. While it is not, the cells wait: making
     * it marks them all for writing again.
     */
    static boolean ready() {
        return texture != null && !stale && texture.getPixels() != null;
    }

    /** Sends the rows of cells written since the last time to the graphics card, in one piece. On the render thread. */
    static void uploadCells() {
        if (dirtyLo > dirtyHi || texture == null) return;
        NativeImage img = texture.getPixels();
        if (img != null) {
            texture.bind();
            img.upload(0, 0, dirtyLo, 0, dirtyLo, WIDTH, dirtyHi - dirtyLo + 1, false, false);
        }
        dirtyLo = Integer.MAX_VALUE;
        dirtyHi = -1;
    }

    /**
     * A sprite's first square as sixteen by sixteen pixels, as the image keeps them (alpha, blue, green, red), index
     * {@code z * 16 + x}; a plain dark grey where it cannot be read.
     */
    private static int[] sprite(ResourceManager rm, ResourceLocation loc) {
        int[] out = new int[CrustRamp.SIZE * CrustRamp.SIZE];
        java.util.Arrays.fill(out, 0xFF303030);
        Optional<Resource> r = rm.getResource(loc);
        if (r.isEmpty()) {
            GeysersMod.LOGGER.warn("Lava crust: no sprite {}", loc);
            return out;
        }
        try (InputStream in = r.get().open(); NativeImage img = NativeImage.read(in)) {
            int side = Math.min(img.getWidth(), img.getHeight());
            for (int z = 0; z < CrustRamp.SIZE; z++) {
                for (int x = 0; x < CrustRamp.SIZE; x++) {
                    out[z * CrustRamp.SIZE + x] = img.getPixelRGBA(x * side / CrustRamp.SIZE, z * side / CrustRamp.SIZE);
                }
            }
        } catch (Exception e) {
            GeysersMod.LOGGER.warn("Lava crust: sprite {} not read: {}", loc, e.toString());
        }
        return out;
    }
}
