// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.DhDepth;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Morning fog in the valleys (round 423; when and where it lies is {@link ValleyFog}'s): a layer of fog with a top, which
 * lies in the low ground below an eye on a ridge and closes the view in round one on the valley's floor.
 *
 * <p>Laid over the finished picture in one pass: the fog along each pixel's line up to the ground there, worked out from
 * the level's depth and past it from Distant Horizons', so its far land has it too and none of its settings is touched.
 * The game's fog, which knows only how far off a thing is, is left as it was. Where it lies comes from one low height a
 * chunk, read once when the chunk is first seen while there is fog; nothing runs in the hours or the weather without.</p>
 *
 * <p>None under a shader pack, in rain, in a desert or a strong wind, under an eruption's ash or cloud.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class MorningFog {

    private MorningFog() {}

    /** Chunks a side of the square of low ground kept round the eye, and of the texture made of it. */
    private static final int SIDE = 48, SPAN = SIDE * 16;
    /** Chunks looked through a tick, and chunks read a tick at the most, until all that are loaded are read. */
    private static final int LOOKS = 64, READS = 4;
    /** How much of the light goes in a block of the thickest fog: at 0.030, two thirds of it in some thirty-five blocks. */
    private static final float THICKEST = 0.030f;
    /** So little of it is not drawn at all. */
    private static final float FAINT = 0.02f;
    /** How far under its top a bank of it reaches, blocks. */
    private static final float DEEP = 60f;

    private static final short[] HEIGHT = new short[SIDE * SIDE], SQUARE = new short[SIDE * SIDE];
    private static final byte[] KIND = new byte[SIDE * SIDE], SQUARE_KIND = new byte[SIDE * SIDE];
    /** Which chunk each slot of the two above holds: a slot is a chunk's place wrapped round the square. */
    private static final long[] CHUNK = new long[SIDE * SIDE];
    private static final ValleyFog.Layer LAYER = new ValleyFog.Layer(SIDE);
    private static int cursor;
    private static boolean changed, laid;
    /** Whether any chunk as last laid has fog to speak of. */
    private static boolean any;
    /** The first chunk of the square as last laid, and the height its texture counts from; the fog's lowest and top. */
    private static int cornerX, cornerZ;
    private static float base, highest;
    private static long laidAt;
    private static DynamicTexture texture;

    /** How thick the fog is now and a tick ago, 0 to 1, and how open to the sky the eye is. */
    private static float amount, lastAmount, open = 1f;
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f(), VIEW_TO_WORLD = new Matrix4f();
    private static final Vector3f FORWARD = new Vector3f();
    private static final float[] SKY = new float[4];

    static {
        ValleyFog.clear(HEIGHT);
    }

    /**
     * How much fog there is to be here now, 0 to 1, from the hour, the air's water, the wind and the sky, with the hills
     * standing {@code relief} blocks over the low ground here and {@code wet} of it water.
     */
    private static float wanted(ClientLevel level, Vec3 eye, float relief, float wet) {
        ClientConfig.MorningFog set = ClientConfig.MORNING_FOG.get();
        if (set == ClientConfig.MorningFog.OFF || ShaderWater.packInUse()) return 0f;
        if (level.effects().skyType() != DimensionSpecialEffects.SkyType.NORMAL || !level.dimensionType().hasSkyLight()) return 0f;
        float f = ValleyFog.hour(level.getDayTime());
        if (f <= 0f || ClientCalderaPreview.scene() != null) return 0f;
        f *= 1f - Mth.clamp(ClientAshSky.overhead() * 3f, 0f, 1f);
        if (f <= 0f) return 0f;
        if (LocalWeather.active()) {
            float damp = LocalWeather.damp();
            f *= ValleyFog.byWater(damp < 0f ? climate(level, eye) : damp, wet);
            f *= ValleyFog.calm(LocalWeather.windX(), LocalWeather.windZ(), relief);
            float cover = 0f;
            if (ClientSky.ready()) {
                ClientSky.sample(eye.x, eye.z, level.getGameTime(), SKY);
                cover = SKY[0];
            }
            return f * ValleyFog.clear(cover, LocalWeather.storm(1f));
        }
        if (!ValleyFog.still(level.getDayTime())) return 0f;
        return f * ValleyFog.byWater(climate(level, eye), wet) * ValleyFog.clear(0f, level.getRainLevel(1f));
    }

    /** The air's water where the server tells of none: the biome's own. */
    private static float climate(ClientLevel level, Vec3 eye) {
        Biome biome = level.getBiome(BlockPos.containing(eye)).value();
        if (!biome.hasPrecipitation()) return 0f;
        return ValleyFog.damp(0.28 + 0.26 * Mth.clamp(biome.getModifiedClimateSettings().downfall(), 0f, 1f));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            amount = lastAmount = 0f;
            return;
        }
        if (mc.isPaused()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        int x = (Mth.floor(eye.x) >> 4) - SIDE / 2, z = (Mth.floor(eye.z) >> 4) - SIDE / 2;
        // Until the ground here is read, as in a deep valley with a lake in it: whether it is worth reading.
        boolean known = laid && Math.abs(x - cornerX) <= 4 && Math.abs(z - cornerZ) <= 4;
        int here = SIDE / 2 * SIDE + SIDE / 2;
        float want = wanted(level, eye, known ? LAYER.relief[here] : 60f, known ? LAYER.wet[here] : 1f);
        lastAmount = amount;
        // Slow to come and to go, as the weather it hangs on is told in steps: some fifteen seconds from none to all.
        amount += Mth.clamp((laid ? want : 0f) - amount, -0.005f, 0.0035f);
        if (want <= 0f && amount <= 0f) return;
        float sky = level.getBrightness(LightLayer.SKY, BlockPos.containing(eye)) / 15f;
        open += (sky - open) * 0.05f;
        read(level, eye);
        long now = level.getGameTime();
        boolean moved = Math.abs(x - cornerX) > 2 || Math.abs(z - cornerZ) > 2;
        if (!laid || moved || changed && Math.abs(now - laidAt) >= 40) lay(x, z, now);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() == null || !event.getLevel().isClientSide()) return;
        ValleyFog.clear(HEIGHT);
        laid = changed = false;
        amount = lastAmount = 0f;
    }

    // === The low ground ============================================================

    private static int slot(int cx, int cz) {
        return Math.floorMod(cz, SIDE) * SIDE + Math.floorMod(cx, SIDE);
    }

    /** Goes on round the square and reads the chunks not read yet, a few a tick. */
    private static void read(ClientLevel level, Vec3 eye) {
        int x0 = (Mth.floor(eye.x) >> 4) - SIDE / 2, z0 = (Mth.floor(eye.z) >> 4) - SIDE / 2;
        int reads = 0;
        for (int i = 0; i < LOOKS && reads < READS; i++) {
            cursor = (cursor + 1) % (SIDE * SIDE);
            int cx = x0 + cursor % SIDE, cz = z0 + cursor / SIDE, slot = slot(cx, cz);
            long chunk = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
            if (HEIGHT[slot] != ValleyFog.UNREAD && CHUNK[slot] == chunk) continue;
            if (HEIGHT[slot] != ValleyFog.UNREAD) {
                HEIGHT[slot] = ValleyFog.UNREAD;
                changed = true;
            }
            if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk c)) continue;
            readChunk(level, c, slot);
            CHUNK[slot] = chunk;
            changed = true;
            reads++;
        }
    }

    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    /** The lowest of four columns' ground in a chunk, the trees looked through, and whether water, a desert or land. */
    private static void readChunk(ClientLevel level, LevelChunk c, int slot) {
        int low = Integer.MAX_VALUE;
        boolean water = false;
        for (int k = 0; k < 4; k++) {
            int x = c.getPos().getMinBlockX() + 3 + 8 * (k & 1), z = c.getPos().getMinBlockZ() + 3 + 8 * (k >> 1);
            int y = c.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            for (int down = 0; down < 40 && y > level.getMinBuildHeight(); down++) {
                BlockState s = c.getBlockState(AT.set(x, y, z));
                if (!s.isAir() && !s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS)) break;
                y--;
            }
            if (y < low) {
                low = y;
                water = !c.getBlockState(AT.set(x, y, z)).getFluidState().isEmpty();
            }
        }
        Holder<Biome> biome = level.getBiome(AT.set(c.getPos().getMinBlockX() + 8, low, c.getPos().getMinBlockZ() + 8));
        boolean dry = !biome.value().hasPrecipitation() || water && biome.is(BiomeTags.IS_OCEAN);
        HEIGHT[slot] = (short) low;
        KIND[slot] = dry ? ValleyFog.DRY : water ? ValleyFog.WATER : ValleyFog.LAND;
    }

    /** Lays the fog over the low ground as read so far, and hands it to the card. */
    private static void lay(int x, int z, long now) {
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                int slot = slot(x + i, z + j), at = j * SIDE + i;
                boolean held = HEIGHT[slot] != ValleyFog.UNREAD
                        && CHUNK[slot] == net.minecraft.world.level.ChunkPos.asLong(x + i, z + j);
                SQUARE[at] = held ? HEIGHT[slot] : ValleyFog.UNREAD;
                SQUARE_KIND[at] = held ? KIND[slot] : ValleyFog.LAND;
            }
        }
        changed = false;
        laidAt = now;
        cornerX = x;
        cornerZ = z;
        laid = ValleyFog.lay(SQUARE, SQUARE_KIND, LAYER);
        if (!laid) return;
        float least = Float.MAX_VALUE;
        for (float t : LAYER.top) least = Math.min(least, t);
        base = (float) Math.floor(least) - 4f;
        highest = base;
        any = false;
        if (texture == null) texture = new DynamicTexture(SIDE, SIDE, false);
        NativeImage image = texture.getPixels();
        if (image == null) return;
        for (int j = 0; j < SIDE; j++) {
            for (int i = 0; i < SIDE; i++) {
                int at = j * SIDE + i;
                float bank = ValleyFog.bank(x + i, z + j), top = LAYER.top[at] + 5f * (bank - 0.5f), soft = LAYER.soft[at];
                int up = Mth.clamp(Math.round((top - base) * 2f), 0, 510);
                // Half blocks: eight bits hold the first 127 of them, the next channel the rest, each read smoothly.
                int thick = Mth.clamp(Math.round(LAYER.density[at] * (0.55f + 0.6f * bank) * ValleyFog.edge(LAYER.left[at], bank) * 255f), 0, 255);
                image.setPixelRGBA(i, j, Mth.clamp(Math.round(soft * 8f), 1, 255) << 24 | thick << 16 | Math.max(0, up - 255) << 8 | Math.min(255, up));
                any |= thick > 8;
                if (thick > 2) highest = Math.max(highest, top + 0.7f * soft);
            }
        }
        texture.upload();
        RenderSystem.bindTexture(texture.getId());
        RenderSystem.texParameter(3553, 10241, 9729);
        RenderSystem.texParameter(3553, 10240, 9729);
        RenderSystem.texParameter(3553, 10242, 33071);
        RenderSystem.texParameter(3553, 10243, 33071);
    }

    // === The picture ===============================================================

    /** After the level. An eruption's cloud, which is laid in this stage too, is never there with it ({@link #wanted}). */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        float partial = event.getPartialTick();
        float thick = Mth.lerp(partial, lastAmount, amount) * ClientConfig.MORNING_FOG.get().share;
        // Next to nothing of it is not drawn, and the depth not copied for it; nor where no chunk in reach has any.
        thick = (thick - FAINT) / (1f - FAINT);
        if (thick <= 0f || !laid || !any || texture == null || ShaderWater.packInUse()) return;
        ClientLevel level = Minecraft.getInstance().level;
        Camera camera = event.getCamera();
        if (level == null || camera.getFluidInCamera() != FogType.NONE) return;
        if (camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) return;
        ShaderInstance shader = CalderaCloudShader.valleyFog();
        if (shader == null) return;
        int depth = ClientCalderaPreview.sceneDepthNow();
        if (depth == 0) return;
        Vec3 eye = camera.getPosition();
        event.getProjectionMatrix().invert(INVERSE_PROJECTION);
        VIEW_TO_WORLD.rotationYXZ((float) Math.toRadians(180 - camera.getYRot()),
                (float) Math.toRadians(-camera.getXRot()), (float) Math.toRadians(-ClientShake.roll()));
        shader.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        shader.safeGetUniform("ViewToWorld").set(VIEW_TO_WORLD);
        VIEW_TO_WORLD.transformDirection(FORWARD.set(0f, 0f, -1f));
        shader.safeGetUniform("Forward").set(FORWARD.x, FORWARD.y, FORWARD.z);
        shader.setSampler("SceneDepth", depth);
        shader.setSampler("Low", texture.getId());
        float[] dh = DhDepth.now();
        shader.setSampler("DhDepth", dh != null ? (int) dh[0] : depth);
        shader.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f, dh != null ? dh[2] : 1f,
                dh != null ? dh[3] : 0f);
        if (dh != null) shader.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        shader.safeGetUniform("Eye").set((float) (eye.x - cornerX * 16.0), (float) (eye.y - base), (float) (eye.z - cornerZ * 16.0));
        shader.safeGetUniform("Span").set((float) SPAN);
        shader.safeGetUniform("Slab").set(-DEEP, highest - base + 1f);
        shader.safeGetUniform("Thick").set(THICKEST * thick);
        // Indoors and in caves there is none in the room, only out past its walls and none at all well down.
        shader.safeGetUniform("Clear").set(24f * (1f - open));
        shader.safeGetUniform("Steps").set(thick < 0.55f ? 4f : 8f);
        shader.safeGetUniform("Most").set(0.94f * (open + (1f - open) * outside(level, eye)));
        colours(level, shader, partial);
        CalderaCloudShader.settleBlend();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            RenderSystem.setShader(() -> shader);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.vertex(-1, -1, 0).endVertex();
            buffer.vertex(1, -1, 0).endVertex();
            buffer.vertex(1, 1, 0).endVertex();
            buffer.vertex(-1, 1, 0).endVertex();
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }

    /** How near under the open air the eye is, 1 in a house or under a tree to 0 a dozen blocks down in a cave. */
    private static float outside(ClientLevel level, Vec3 eye) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(eye.x), Mth.floor(eye.z));
        return 1f - ValleyFog.smooth(8f, 16f, (float) (top - eye.y));
    }

    /**
     * The fog's colour: half the game's own far fog, whatever the hour and every mod have made of it, half a plain pale
     * grey as light as the day is; and towards a low sun a little of the sunrise's glow, which shines through it.
     */
    private static void colours(ClientLevel level, ShaderInstance shader, float partial) {
        float day = Mth.clamp((level.getSkyDarken(partial) - 0.2f) / 0.8f, 0f, 1f), light = 0.05f + 0.90f * day;
        float[] fog = ClientAshSky.fogColour();
        shader.safeGetUniform("FogTint").set(Mth.lerp(0.5f, fog[0], 0.80f * light), Mth.lerp(0.5f, fog[1], 0.84f * light),
                Mth.lerp(0.5f, fog[2], 0.88f * light));
        float time = level.getTimeOfDay(partial), turn = time * Mth.TWO_PI;
        shader.safeGetUniform("SunDir").set(-Mth.sin(turn), Mth.cos(turn), 0f);
        float[] glow = level.effects().getSunriseColor(time, partial);
        float k = glow == null ? 0f : 0.35f * glow[3];
        shader.safeGetUniform("SunTint").set(k * (glow == null ? 0f : glow[0]), k * (glow == null ? 0f : glow[1]),
                k * (glow == null ? 0f : glow[2]));
    }
}
