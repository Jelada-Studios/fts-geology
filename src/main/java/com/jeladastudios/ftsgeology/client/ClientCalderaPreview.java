package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.jeladastudios.ftsgeology.volcano.preview.CloudFlow;
import com.jeladastudios.ftsgeology.volcano.preview.CloudNoise;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

/**
 * Draws the caldera preview: one world-space volume of ash, marched per pixel by the {@code caldera_cloud} shader,
 * independently of the chunk range.
 *
 * <p>Without a shader pack it is drawn twice a frame: once right after the sky, whole, so the terrain drawn later hides
 * what stands behind it (Distant Horizons' far terrain too); and once after the level, only over the terrain and only
 * the part of the volume in front of it, with the light the blast throws on the ground. With a shader pack the sky
 * pass is not ours to use, and the late pass draws the whole, stopped at the terrain's depth.</p>
 *
 * <p>The shape is carved from a repeating cube of cellular noise ({@link CloudNoise}), made once off the render thread
 * and kept on the graphics card as a 3D texture, with a small cube of finer billows for the lobes' edges. Light comes
 * from the game's own sun or moon, through the cloud. How finely it is all drawn is the player's
 * {@link ClientConfig#ERUPTION_CLOUD_QUALITY}.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientCalderaPreview {
    private static final double BLOCKS_PER_UNIT = 1_000;
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static final Matrix4f VIEW_TO_WORLD = new Matrix4f();
    /** The texture units the noise cubes are bound to, clear of the samplers the shader instance binds itself. */
    private static final int NOISE_UNIT = 6, DETAIL_UNIT = 7;
    private static CalderaPreviewPacket active;
    /**
     * Small volcanoes' own eruptions drawn with the same cloud (EruptionProfile.summit): the {@link #SUMMITS} nearest
     * the viewer, as ClientEruptions names them every tick they erupt, each in a slot it keeps while it is named.
     * Never sent by the server, and shown only while no scene the server sent is. Faded in as one is first named and
     * out once it is named no more. Their marches share the one budget of the graphics card's time (CloudBudget), so
     * a second cloud costs the picture's size, not the frame.
     */
    static final int SUMMITS = 2;
    private static final CalderaPreviewPacket[] summit = new CalderaPreviewPacket[SUMMITS];
    private static final net.minecraft.core.BlockPos[] summitAt = new net.minecraft.core.BlockPos[SUMMITS];
    private static final long[] summitNamed = {Long.MIN_VALUE, Long.MIN_VALUE}, summitDrawn = {Long.MIN_VALUE, Long.MIN_VALUE};
    private static final float[] summitFade = new float[SUMMITS];
    /** This stage's copy of the depth, taken once however many clouds are drawn in it (0: not yet); and the mask read. */
    private static int stageDepth;
    private static boolean maskFresh;
    /** The coarse ground's key for a summit's cloud: none of them has heights of its own from the server. */
    private static final long SUMMIT_COARSE = 0x5077C0A125EL;
    /** How far the wind leans a summit's column and carries its cap, in the shader's units at a full wind. */
    private static final double SUMMIT_DRIFT = 2.0;

    /**
     * Names the small eruption to draw with the cloud this tick: its vent, how long it has run, the wind over it (as
     * its EruptionPacket has it, a unit vector in a steady wind) and how high its column stands, blocks.
     */
    static void showSummit(ClientLevel level, net.minecraft.core.BlockPos vent, int age, float windX, float windZ, double columnBlocks) {
        long now = level.getGameTime();
        int slot = -1;
        for (int i = 0; i < SUMMITS; i++) {
            // One named in another world is that world's: dropped, not carried over.
            if (summit[i] != null && !level.dimension().location().equals(summit[i].dimension())) summit[i] = null;
            if (summit[i] != null && vent.equals(summitAt[i])) slot = i;
        }
        // A new one takes a free slot, or that of one no longer named (its cloud going out); with both named, none.
        for (int i = 0; i < SUMMITS && slot < 0; i++) if (summit[i] == null) slot = i;
        for (int i = 0; i < SUMMITS && slot < 0; i++) if (now - summitNamed[i] > 2) slot = i;
        if (slot < 0) return;
        if (summit[slot] == null || !vent.equals(summitAt[slot]) || Math.abs(summit[slot].ringScale() - columnBlocks) > 0.5) {
            boolean same = summit[slot] != null && vent.equals(summitAt[slot]);
            summitAt[slot] = vent.immutable();
            summit[slot] = new CalderaPreviewPacket(level.dimension().location(), summitAt[slot], now - age,
                    summitAt[slot].asLong() * 0x9E3779B97F4A7C15L, windX, windZ, true, (float) columnBlocks, 0f, 0f,
                    java.util.List.of(), com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind.SUMMIT);
            if (!same) summitFade[slot] = 0;
        }
        summitNamed[slot] = now;
    }

    /** Whether the cloud drew this vent's eruption within the last ticks: its puffs are then left out (ClientEruptions). */
    static boolean drawsSummit(net.minecraft.core.BlockPos vent, long now) {
        for (int i = 0; i < SUMMITS; i++) {
            if (summit[i] != null && vent.equals(summitAt[i]) && now - summitDrawn[i] <= 4 && summitFade[i] > 0.5f) return true;
        }
        return false;
    }
    private static TextureTarget depthCopy;
    /** The ash's own picture, at the share of the screen's size its quality sets (half of it at MEDIUM). */
    private static TextureTarget half;
    private static final int[] VIEWPORT = new int[4];
    private static CompletableFuture<byte[][]> noiseMaking;
    private static int noiseTexture, detailTexture;

    /**
     * What each of the player's qualities ({@link ClientConfig.CloudQuality}) sets: the most of the screen's size the
     * ash's picture takes and the most pixels across it may have; how long the march's steps are, against MEDIUM's;
     * how many steps the light of the front samples takes to the sun; how far off (units of 1000 blocks) the smallest
     * lobes and the finest billows are drawn; which level of the noise cube the lobes are read from (1: the cube at
     * half its size, the 64 texels of old); the most steps of the march, and how many halvings find a surface.
     *
     * <p>MEDIUM is what the preview always drew: half the screen up to 1000 pixels across, the same steps and light,
     * the lobes from the cube's half-size level (the 64 texels the cube used to have). It halves to a surface three
     * times and not four (the surface then to within a block or two near the eye), which pays for most of the second
     * reads the moving lobes take.</p>
     *
     * <p>HIGH is MEDIUM's lobes from the cube's full size, sharper surfaces and the smallest lobes to six kilometres, at
     * three fifths of the screen up to 1280 pixels and steps a tenth shorter: about one and a half times MEDIUM's cost on
     * the graphics card (measured with timer queries, round 234). It was three quarters of the screen up to 1600 pixels,
     * steps a fifth shorter and the lobes to nine kilometres: some two and a half times, for a change hardly seen.</p>
     */
    private record Quality(double share, int maxWidth, float stride, int lightSteps, float nearDetail, int shapeLevel,
                           int steps, int halvings) {}

    private static final Quality LOW = new Quality(0.5, 640, 1.3f, 2, 2.5f, 1, 96, 2);
    private static final Quality MEDIUM = new Quality(0.5, 1_000, 1.0f, 3, 4.0f, 1, 128, 3);
    private static final Quality HIGH = new Quality(0.6, 1_280, 0.9f, 3, 6.0f, 0, 144, 4);
    private static final Quality ULTRA = new Quality(1.0, Integer.MAX_VALUE, 0.65f, 4, 13.0f, 0, 192, 5);

    /** The uniforms of the lobes' clocks, a layer each (CloudFlow). */
    private static final String[] FLOWS = {"FlowBig", "FlowMid", "FlowSmall", "FlowFine"};

    private static Quality quality() {
        return switch (ClientConfig.ERUPTION_CLOUD_QUALITY.get()) {
            case LOW -> LOW;
            case HIGH -> HIGH;
            case ULTRA -> ULTRA;
            default -> MEDIUM;
        };
    }

    private ClientCalderaPreview() {}

    /** The scene being shown, or null: for the sky its umbrella darkens (ClientAshSky). */
    static CalderaPreviewPacket scene() {
        return active;
    }

    public static void receive(CalderaPreviewPacket packet) {
        active = packet.active() ? packet : null;
        CloudBudget.reset();
        if (active == null) {
            releaseDepth();
            ClientCalderaBombs.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
        java.util.Arrays.fill(summit, null);
        releaseDepth();
        ClientCalderaBombs.clear();
        ClientVolcanoBombs.clear();
        ClientCalderaGround.forgetAll();
    }

    /** The bombs' trails and the wave's dust, a game tick at a time. */
    @SubscribeEvent
    public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        CalderaPreviewPacket scene = active;
        Minecraft mc = Minecraft.getInstance();
        // A summit's cloud comes in over a second and goes out over ten once its eruption is named no more.
        if (mc.level != null && !mc.isPaused()) {
            for (int i = 0; i < SUMMITS; i++) {
                if (summit[i] == null) continue;
                boolean named = mc.level.getGameTime() - summitNamed[i] <= 2;
                summitFade[i] = Math.max(0f, Math.min(1f, summitFade[i] + (named ? 0.05f : -0.005f)));
                if (!named && summitFade[i] <= 0f) summit[i] = null;
            }
        }
        if (scene == null || mc.level == null
                || mc.isPaused() || !mc.level.dimension().location().equals(scene.dimension())) return;
        double age = mc.level.getGameTime() - scene.startTick();
        if (age < 0 || age >= scene.profile().duration()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        ClientCalderaBombs.tick(mc.level, scene, age / 20, eye);
        ClientCalderaBombs.dust(mc.level, scene, (age - scene.profile().ignition()) / 20, eye);
        ashFalling(mc.level, scene, age, eye);
        strokeHeard(scene, age);
    }

    /** The turn of the lightning's clock last heard as thunder: each stroke rolls once. */
    private static int thunderBurst = Integer.MIN_VALUE;

    /**
     * Each stroke of a great column heard as thunder ({@link ThunderVoice}): from where in the world it fell, up the
     * column, so by its true distance and from its side. Asked a game tick at a time and not as the cloud is drawn:
     * the stroke is the scene's clock's and seed's alone (CalderaLightning), and a cloud left undrawn (no shader yet,
     * an eye shut from the sky under a shader pack) thundered no more. The wind's lean on the column is left out.
     */
    private static void strokeHeard(CalderaPreviewPacket scene, double age) {
        var profile = scene.profile();
        CalderaTimeline.Frame frame = profile.frame(age);
        double unit = profile.unitBlocks();
        com.jeladastudios.ftsgeology.volcano.preview.CalderaLightning.Stroke stroke =
                com.jeladastudios.ftsgeology.volcano.preview.CalderaLightning.at((float) frame.ageSeconds(),
                        (float) frame.blastSeconds(), (int) (scene.seed() & 0xFFFF),
                        (float) (CalderaTimeline.COLUMN_HEIGHT * frame.rise() / unit));
        if (!stroke.struck() || stroke.phase() >= 0.25f || stroke.burst() == thunderBurst) return;
        thunderBurst = stroke.burst();
        // As far as the scene is seen, and no farther than thunder carries.
        ThunderVoice.strike(scene.origin().getX() + 0.5 + stroke.x() * unit, scene.origin().getY() + stroke.y() * unit,
                scene.origin().getZ() + 0.5 + stroke.z() * unit, ThunderModel.strength(stroke.strength()),
                stroke.strong(), Math.min(profile.sight(), ThunderModel.REACH));
        // A strong one, with PMWeather installed, also comes down to the ground under the umbrella as one of its bolts
        // (PmWeatherBolts): at a place drawn from the scene's seed and the stroke's turn, the same for all who watch.
        if (stroke.strong()) {
            com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherBolts.underUmbrella(scene.origin().getX() + 0.5,
                    scene.origin().getZ() + 0.5, profile.space(), scene.seed() * 31L + stroke.burst());
        }
    }

    /** Ash flakes drifting down round the viewer while the umbrella is overhead, thicker nearer the vent. */
    private static void ashFalling(ClientLevel level, CalderaPreviewPacket scene, double age, Vec3 eye) {
        double umbrella = CalderaTimeline.UMBRELLA_RADIUS * scene.profile().frame(age).umbrella();
        if (umbrella <= 0) return;
        double[] middle = com.jeladastudios.ftsgeology.volcano.preview.AshSky.umbrellaMiddle(
                scene.origin().getX() + 0.5, scene.origin().getZ() + 0.5, scene.windX(), scene.windZ(), age);
        double carried = com.jeladastudios.ftsgeology.volcano.preview.AshSky.drift(age);
        double rate = com.jeladastudios.ftsgeology.volcano.preview.CalderaFallout.ashRate(
                com.jeladastudios.ftsgeology.volcano.preview.AshSky.umbrellaDistance(eye.x - middle[0], eye.z - middle[1],
                        scene.windX() * carried, scene.windZ() * carried, umbrella), umbrella);
        if (rate <= 0) return;
        net.minecraft.util.RandomSource rng = level.getRandom();
        int flakes = (int) (rate * 14 + rng.nextDouble());
        for (int k = 0; k < flakes; k++) {
            double x = eye.x + (rng.nextDouble() - 0.5) * 48, z = eye.z + (rng.nextDouble() - 0.5) * 48;
            double y = eye.y + 6 + rng.nextDouble() * 18;
            level.addParticle(com.jeladastudios.ftsgeology.registry.ModParticles.ASH_FLAKE.get(), x, y, z,
                    (rng.nextDouble() - 0.5) * 0.02, -0.04 - rng.nextDouble() * 0.03, (rng.nextDouble() - 0.5) * 0.02);
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        stageDepth = 0;
        maskFresh = false;
        // The fog kept whether or not a cloud is drawn: the small eruptions' puffs take its colour for their haze.
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) keepFog();
        if (!AshDebug.off(16)) renderClouds(event);
        // The small eruptions' bombs, after any cloud of this stage: over the ash, as the caldera's bombs are.
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) ClientVolcanoBombs.render(event);
    }

    /**
     * The level's depth as drawn, for puffs drawn after the level (ClientVolcanoBombs): the copy a cloud took this
     * stage, else one taken now, once a frame however many ask; 0 where none can be taken. Only in the late stage.
     * The copy ends by binding framebuffer 0 (RenderTarget.copyDepthFrom), so the framebuffer that was bound before
     * it, and the viewport, are put back as draw() puts them back: else the puffs drawn after it, and whatever the
     * rest of the frame draws, went into framebuffer 0 rather than the target the stage had bound.
     */
    static int sceneDepthNow() {
        if (stageDepth != 0) return stageDepth;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.getDepthTextureId() <= 0) return 0;
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        stageDepth = snapshotDepth(main);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        return stageDepth;
    }

    private static void renderClouds(RenderLevelStageEvent event) {
        boolean late = event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (active != null) {
            draw(event, active, -1, true);
            if (late) CloudBudget.frameDone();
            return;
        }
        // The summits' clouds, the farther first so the nearer is laid over it; the nearer one is the stage's last.
        // Only those that will be drawn: one gone out, or out of its own sight, is neither the nearer nor the farther.
        Vec3 eye = event.getCamera().getPosition();
        int far = -1, near = -1;
        double nearest = Double.MAX_VALUE, farthest = -1;
        for (int i = 0; i < SUMMITS; i++) {
            if (summit[i] == null || summitFade[i] <= 0f) continue;
            double d = Math.hypot(eye.x - (summitAt[i].getX() + 0.5), eye.z - (summitAt[i].getZ() + 0.5));
            if (d > summit[i].profile().sight()) continue;
            if (d < nearest) {
                nearest = d;
                near = i;
            }
            if (d > farthest) {
                farthest = d;
                far = i;
            }
        }
        if (near < 0) return;
        if (far != near) draw(event, summit[far], far, false);
        draw(event, summit[near], near, true);
        // The frame's count for the budget, once a frame whatever was drawn.
        if (late) CloudBudget.frameDone();
    }

    /**
     * One cloud in one stage: a scene the server sent ({@code slot} -1) or a summit's own ({@code slot} its slot: the
     * cloud alone, none of the scene's bombs, wave or veil). {@code last}: the last cloud of this stage, with which
     * the frame's shared work is done (the light on the terrain, the budget's count).
     */
    /** The turn of the lightning's clock the sky was last flashed for: one stroke flashes it once. */
    private static int flashedBurst = Integer.MIN_VALUE;
    /**
     * Within how many blocks of a Plinian column's vent a strong stroke flashes the sky; farther in step with a
     * greater scene. The flash lights all the land the sky reaches alike, so only the strong strokes bring it.
     */
    private static final double FLASH_REACH = 1500;

    private static void draw(RenderLevelStageEvent event, CalderaPreviewPacket scene, int slot, boolean last) {
        boolean small = slot >= 0;
        boolean sky = event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
        boolean afterLevel = event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (!sky && !afterLevel) return;
        boolean shaderPack = ShaderWater.packInUse();
        // The whole cloud in the one pass after the level, none of it on the sky: under a shader pack, and with
        // PMWeather installed. PMWeather draws its sky as a screen-wide pass at the end of the sky's stage (its listener
        // is the stage's last), which sets every pixel to its own sky colour: the column and the umbrella laid on the
        // sky here before it were painted over, and the pass after the level leaves the sky's pixels to this one.
        boolean whole = shaderPack || com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.active();
        if (sky && whole) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(scene.dimension())) {
            // Away from the scene's world its copy of the picture is not needed (made again on coming back): its time
            // may run out meanwhile, and draw() would not reach the end of the scene to give it back.
            if (!small) releaseSceneKey();
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double age = level.getGameTime() - scene.startTick() + partial;
        if (!small && age >= scene.profile().duration()) {
            active = null;
            releaseDepth();
            ClientCalderaBombs.clear();
            return;
        }
        if (age < 0) return;
        if (!noiseReady()) return;

        // The scene's own size and clock: a Plinian eruption's cloud is the caldera's shrunk, its shader fed the same
        // numbers in a smaller unit (EruptionProfile).
        var profile = scene.profile();
        unitBlocks = profile.unitBlocks();
        CalderaTimeline.Frame frame = profile.frame(age);
        float opacity = (float) frame.opacity() * (small ? summitFade[slot] : 1f);
        if (opacity <= 0) return;
        Vec3 eye = event.getCamera().getPosition();
        double x = eye.x - (scene.origin().getX() + 0.5);
        double y = eye.y - scene.origin().getY();
        double z = eye.z - (scene.origin().getZ() + 0.5);
        double distance = Math.hypot(x, z);
        if (distance > profile.sight()) return;
        ShaderInstance shader = CalderaCloudShader.shader();
        if (shader == null) return;
        // An eye shut away from the sky (a cave, a cellar, a closed room) sees none of it where the depth cannot say so:
        // under a shader pack the depth read here need not be the terrain's, and the ash was drawn over the walls. By the
        // sky's light where the eye is, not the ground's top: under trees or at a window the eruption is still seen.
        if (shaderPack && level.getBrightness(net.minecraft.world.level.LightLayer.SKY,
                net.minecraft.core.BlockPos.containing(eye)) == 0) return;

        // Forge's late hook can carry a different pose stack from the sky pass. Build the
        // sky basis from the camera and use the projection's focal lengths for both passes.
        Matrix4f projection = event.getProjectionMatrix();
        projection.invert(INVERSE_PROJECTION);
        var camera = event.getCamera();
        VIEW_TO_WORLD.rotationYXZ((float) Math.toRadians(180 - camera.getYRot()),
                (float) Math.toRadians(-camera.getXRot()), (float) Math.toRadians(-ClientShake.roll()));
        shader.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        shader.safeGetUniform("ViewToWorld").set(VIEW_TO_WORLD);
        shader.safeGetUniform("RayScale").set(1 / projection.m00(), 1 / projection.m11());
        shader.safeGetUniform("WaveFront").set(small ? -1f : units(CalderaTimeline.waveFront(frame.blastSeconds())));
        // Under a shader pack the grey rings vanished against its bright sky; there they are white and
        // fade as they spread.
        shader.safeGetUniform("WaveBoost").set(ShaderWater.packInUse() ? 1f : 0f);
        shader.safeGetUniform("Eye").set(units(x), units(y), units(z));
        double drift = Math.max(0, Math.min(age, 4_000));
        if (small) {
            // By the wind over the mountain now, not by how long it has blown: a lean that comes with the column.
            float lean = (float) (SUMMIT_DRIFT * Math.min(1.0, age / 400.0));
            shader.safeGetUniform("Drift").set(scene.windX() * lean, scene.windZ() * lean);
        } else {
            shader.safeGetUniform("Drift").set(units(scene.windX() * drift), units(scene.windZ() * drift));
        }
        shader.safeGetUniform("Shape").set(units(CalderaTimeline.COLUMN_HEIGHT * frame.rise()),
                units(CalderaTimeline.FRONT_X * frame.front()), units(CalderaTimeline.FRONT_Z * frame.front()),
                units(CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella()));
        // The current turned with its caldera, as the server sweeps it (CalderaFallout.inCurrent).
        shader.safeGetUniform("CurrentTurn").set((float) Math.cos(scene.turn()), (float) Math.sin(scene.turn()));
        shader.safeGetUniform("Clock").set((float) frame.ageSeconds(), (float) frame.blastSeconds(),
                (float) frame.flash(), (float) frame.fire());
        shader.safeGetUniform("Opacity").set(opacity);
        shader.safeGetUniform("Seed").set((float) (scene.seed() & 0xFFFF) / 65536f);
        // The stroke of lightning standing in the column now, for the ash round it and the land under it; a strong
        // one flashes the game's sky as a storm's does, once, where the eye is near enough to be lit by it.
        com.jeladastudios.ftsgeology.volcano.preview.CalderaLightning.Stroke stroke =
                com.jeladastudios.ftsgeology.volcano.preview.CalderaLightning.at((float) frame.ageSeconds(),
                        (float) frame.blastSeconds(), (int) (scene.seed() & 0xFFFF),
                        units(CalderaTimeline.COLUMN_HEIGHT * frame.rise()));
        boolean held = AshDebug.off(256);
        shader.safeGetUniform("Strike").set(stroke.x(), stroke.y(), stroke.z(), held
                ? com.jeladastudios.ftsgeology.volcano.preview.CalderaLightning.STRONG_LIGHT : stroke.strength());
        shader.safeGetUniform("Bolt").set((float) stroke.burst(), held ? 0.02f : stroke.phase());
        if (!small && distance < FLASH_REACH * unitBlocks / 350.0
                && (held || stroke.strong() && stroke.phase() < 0.25f && stroke.burst() != flashedBurst)
                && !Minecraft.getInstance().options.hideLightningFlash().get()) {
            flashedBurst = stroke.burst();
            level.setSkyFlashTime(2);
        }
        shader.safeGetUniform("Detail").set((float) Math.max(0, Math.min(1,
                (9_000 * profile.space() - distance) / (7_000 * profile.space()))));
        shader.safeGetUniform("UnitBlocks").set((float) unitBlocks);
        // No ring of vents (a Plinian eruption's): theirs never open.
        shader.safeGetUniform("VentDelay").set(profile.ringVents() ? 0f : 1.0e6f);
        // The column's own look; its vent down in the bowl once the summit is blown from round it.
        shader.safeGetUniform("VentDrop").set(units(scene.ventDropAt(frame.blastSeconds())));
        shader.safeGetUniform("ColumnBase").set((float) profile.columnBase());
        shader.safeGetUniform("JetTop").set((float) profile.jetTop());
        shader.safeGetUniform("LobeScale").set((float) profile.lobeScale());
        shader.safeGetUniform("GlowSlack").set((float) profile.glowSlack());
        // How low the ground under the cloud may lie: the caldera's 200 blocks; a summit's down to the lowest land
        // round it the coarse mask knows (refreshCoarse, last frame's if it is new), 30 more for the current's foot.
        double low = -200;
        if (!profile.ringVents() && lowestGround != Integer.MAX_VALUE) {
            low = Math.min(low, lowestGround + level.getMinBuildHeight() - scene.origin().getY() - 10.0);
        }
        shader.safeGetUniform("GroundLow").set(units(low));
        groundLowBlocks = low;
        shader.safeGetUniform("TerrainGlow").set((float) frame.terrainGlow());
        shader.safeGetUniform("AshDark").set(ClientAshSky.darkness(partial));
        shader.safeGetUniform("Reach").set(units(Minecraft.getInstance().options.getEffectiveRenderDistance() * 16));
        shader.safeGetUniform("Linger").set((float) frame.columnLeft(), (float) frame.currentLeft());
        float daylight = setLight(shader, level, eye, partial);
        double rs = scene.ringScale(), rt = scene.turn();
        double[] v0 = CalderaScene.vent(scene.seed(), 0, rs, rt), v1 = CalderaScene.vent(scene.seed(), 1, rs, rt);
        double[] v2 = CalderaScene.vent(scene.seed(), 2, rs, rt), v3 = CalderaScene.vent(scene.seed(), 3, rs, rt);
        shader.safeGetUniform("VentsA").set(units(v0[0]), units(v0[1]), units(v1[0]), units(v1[1]));
        shader.safeGetUniform("VentsB").set(units(v2[0]), units(v2[1]), units(v3[0]), units(v3[1]));
        shader.safeGetUniform("Pass").set(whole ? 2 : sky ? 0 : 1);
        shader.safeGetUniform("CloudFogColor").set(FOG[0], FOG[1], FOG[2]);
        shader.safeGetUniform("CloudFogStart").set(FOG[3]);
        shader.safeGetUniform("CloudFogEnd").set(FOG[4]);
        Quality quality = quality();
        shader.safeGetUniform("Quality").set(quality.stride(), quality.lightSteps(), quality.nearDetail(),
                quality.shapeLevel());
        shader.safeGetUniform("QualitySteps").set((float) quality.steps(), (float) quality.halvings());
        // The lobes' clocks (CloudFlow), from the scene's own seconds.
        for (int k = 0; k < FLOWS.length; k++) {
            float[] c = CloudFlow.clock(frame.ageSeconds(), k);
            shader.safeGetUniform(FLOWS[k]).set(c[0], c[1], c[2], c[3]);
        }

        // The ground's top round the viewer, read once a frame: where the ground current runs, and where the light
        // of the blast falls on the open ground and not into caves.
        if ((sky || whole) && !maskFresh) {
            refreshMask(level, eye);
            maskFresh = true;
        }
        if (mask == null) return;
        shader.setSampler("SurfaceMask", mask.getId());
        shader.safeGetUniform("MaskCorner").set((float) (maskX - (scene.origin().getX() + 0.5)),
                (float) (scene.origin().getY() - level.getMinBuildHeight()),
                (float) (maskZ - (scene.origin().getZ() + 0.5)));
        shader.safeGetUniform("MaskCell").set((float) MASK_CELL);
        // And six kilometres round the vent, coarsely, from the heights the server sent (CalderaGround): the current lies
        // on the land out there too, not on a flat sheet at the vent's height that met rising ground in a hard line.
        refreshCoarse(scene, small ? SUMMIT_COARSE : scene.seed());
        if (coarse != null) {
            shader.setSampler("CoarseMask", coarse.getId());
            shader.safeGetUniform("CoarseCell").set((float) COARSE_CELL);
        }
        // Whatever framebuffer the pass found bound (a shader pack's own, or the main one) gets the result back.
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int depth;
        if (afterLevel) {
            if (main.getDepthTextureId() <= 0) return;
            if (stageDepth == 0) stageDepth = snapshotDepth(main);
            depth = stageDepth;
        } else {
            depth = mask.getId();   // unread in the sky pass; any 2D texture will do
        }
        shader.setSampler("SceneDepth", depth);
        // Distant Horizons' far terrain, not in the game's depth: the late pass lays the ash in front of it too.
        // Distant Horizons' far terrain's depth: its own, or under a shader pack the one the pack's pipeline keeps.
        float[] dh = !afterLevel ? null : shaderPack ? com.jeladastudios.ftsgeology.compat.dh.OculusDhDepth.now()
                : com.jeladastudios.ftsgeology.compat.dh.DhDepth.now();
        shader.setSampler("DhDepth", dh != null ? (int) dh[0] : depth);
        shader.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f, dh != null ? dh[2] : 1f,
                dh != null ? dh[3] : 0f);
        if (dh != null) shader.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        shader.safeGetUniform("FarTerrain").set(com.jeladastudios.ftsgeology.compat.dh.DhDepth.installed() ? 1f : 0f);
        // Under PMWeather, the air round the cloud (WeatherHaze): without a shader pack the picture as it stands now,
        // before this cloud is laid on it, copied small; under one the haze colour the shader already has. The sampler
        // is pointed at any 2D texture where no copy is read, and the uniforms are off where neither way runs.
        // The player's strength read every frame (the client's file is read again when it changes); near the vent or
        // inside the ash none of it (WeatherHaze.gate): the picture there is exactly the old one, with no copy made.
        double strength = ClientConfig.ERUPTION_WEATHER_HAZE.get();
        WeatherHaze.Mode air = weatherHaze(small, afterLevel, shaderPack, strength);
        double gate = air == WeatherHaze.Mode.OFF ? 0 : WeatherHaze.gate(distance, ClientCalderaBombs.eyeInAsh(eye));
        if (!(gate > 0)) air = WeatherHaze.Mode.OFF;
        // No copy wanted for the scene's cloud now (strength 0, a shader pack turned on, near): any given back.
        if (air != WeatherHaze.Mode.SCENE && !small && afterLevel) releaseSceneKey();
        int key = air == WeatherHaze.Mode.SCENE ? keepSceneKey(framebuffer) : 0;
        // A copy that could not be made: nothing, rather than the mask read as the air.
        if (air == WeatherHaze.Mode.SCENE && key == 0) air = WeatherHaze.Mode.OFF;
        shader.setSampler("SceneKey", key != 0 ? key : mask.getId());
        // w: how much of the effect is held back for this view (1 - gate), shoulder and share alike.
        shader.safeGetUniform("AirFit").set(air.code, (float) WeatherHaze.REACH, (float) (air.most * strength),
                air != WeatherHaze.Mode.OFF ? (float) (1 - gate) : 0f);
        float[] tone = WeatherHaze.tone(air);
        shader.safeGetUniform("AirTone").set(tone[0], tone[1], tone[2]);
        try {
            // A second cloud's march is timed apart and counted with the first's: the one budget covers both.
            int timed = (afterLevel ? 1 : 0) + (last ? 0 : 2);
            CloudBudget.begin(timed);
            drawHalf(shader, main, quality);
            CloudBudget.end(timed);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        }
        // The light and shade the eruption lays on the terrain, at the screen's own size and under the ash laid next.
        // Under a shader pack only a stroke of lightning's light, while it lasts (pass 4): the pack lights its own
        // terrain, but not by a stroke it knows nothing of.
        boolean strokeLight = held || stroke.struck() && stroke.phase() < 0.4f;
        if (afterLevel && last && (!shaderPack || strokeLight)) {
            shader.safeGetUniform("Pass").set(shaderPack ? 4 : 3);
            bindNoise(shader);
            try {
                quad(shader, true);
            } finally {
                unbindNoise();
            }
        }
        ShaderInstance blit = CalderaCloudShader.blit();
        if (blit == null) return;
        blit.setSampler("Cloud", half.getColorTextureId());
        blit.setSampler("SceneDepth", depth);
        // Distant Horizons' far terrain too, so the ash keeps to its edges as it keeps to the game's own.
        blit.setSampler("DhDepth", dh != null ? (int) dh[0] : depth);
        blit.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f, dh != null ? dh[2] : 1f,
                dh != null ? dh[3] : 0f);
        if (dh != null) blit.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        blit.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        blit.safeGetUniform("HalfSize").set((float) half.width, (float) half.height);
        // The depth-aware upsample only in the game's own late pass: under a shader pack the ash's edges stay as they were.
        blit.safeGetUniform("DepthAware").set(afterLevel && !shaderPack ? 1 : 0);
        quad(blit, true);
        // The bombs, in front of the ash and behind the terrain; and the pressure wave's arrival. Once a frame, in the
        // late pass.
        if (afterLevel) {
            if (small) {
                summitDrawn[slot] = level.getGameTime();
                return;
            }
            waveArrives(level, eye, scene, frame);
            if (!AshDebug.off(32)) ClientCalderaBombs.render(event.getCamera(), event.getProjectionMatrix(), partial, daylight,
                    depth);
        }
    }

    /**
     * The light on the cloud: the sun's direction and colour (warm and weak low in the sky), or the moon's at night,
     * and the sky's colour for the light that comes from all round. Returns how much it is day, 0 to 1.
     */
    private static float setLight(ShaderInstance shader, ClientLevel level, Vec3 eye, float partial) {
        // Vanilla turns the sun about the north-south axis: overhead at noon, in the east (+x) at dawn.
        double angle = level.getSunAngle(partial);
        float sx = (float) -Math.sin(angle), sy = (float) Math.cos(angle);
        float day = smooth(-0.05f, 0.10f, sy), night = smooth(-0.05f, 0.10f, -sy);
        float warm = smooth(0.0f, 0.40f, sy);
        float r, g, b;
        if (day >= night) {
            r = 1.30f * day;
            g = (0.62f + 0.36f * warm) * 1.30f * day;
            b = (0.36f + 0.56f * warm) * 1.30f * day;
            shader.safeGetUniform("SunDir").set(sx, sy, 0.12f);
        } else {
            r = 0.10f * night;
            g = 0.12f * night;
            b = 0.17f * night;
            shader.safeGetUniform("SunDir").set(-sx, -sy, 0.12f);
        }
        shader.safeGetUniform("SunColor").set(r, g, b);
        // The sky's light before the ash took it: the shader darkens the cloud under its own umbrella itself, and the
        // ashed sky here took it down a second time (the umbrella's underside near black without a shader pack).
        Vec3 skyColour = ClientAshSky.unashed(level.getSkyColor(eye, partial));
        shader.safeGetUniform("SkyColor").set((float) skyColour.x + 0.015f, (float) skyColour.y + 0.015f,
                (float) skyColour.z + 0.02f);
        return day;
    }

    private static float smooth(float a, float b, float v) {
        float t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /**
     * Which way the cloud drawn now takes the colour of the weather's air round it (WeatherHaze: under PMWeather, a
     * scene the server sent, after the level, the player's switch on; the picture round it, or under a shader pack the
     * haze colour).
     */
    private static WeatherHaze.Mode weatherHaze(boolean small, boolean afterLevel, boolean shaderPack, double strength) {
        return WeatherHaze.mode(small, afterLevel, shaderPack,
                com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.active(), strength);
    }

    /** The picture before the cloud (keepSceneKey): its texture, the framebuffer that writes it, and its size. */
    private static int keyTexture, keyFramebuffer, keyWidth, keyHeight;

    /**
     * The picture the given framebuffer holds now (under PMWeather the game's own, with PMWeather's air already laid on
     * it), copied to a quarter of the viewport's size with its smaller levels made: what the cloud's shader reads round
     * each pixel, widely blurred, to fit the far ash to that air (caldera_cloud.fsh, AirFit). Two small copies on the
     * graphics card, nothing read back; asked once a frame, as only a scene the server sent asks for it and that is
     * drawn once after the level. The framebuffer is bound again after; 0 where the copy cannot be made. As the Forge
     * line's copy of a shader pack's picture.
     */
    private static int keepSceneKey(int framebuffer) {
        int w = Math.max(16, VIEWPORT[2] / 4), h = Math.max(16, VIEWPORT[3] / 4);
        if (keyTexture == 0 || w != keyWidth || h != keyHeight) {
            if (keyTexture == 0) {
                keyTexture = GlStateManager._genTexture();
                keyFramebuffer = GlStateManager.glGenFramebuffers();
            }
            GlStateManager._bindTexture(keyTexture);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE,
                    null);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            GlStateManager._bindTexture(0);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, keyFramebuffer);
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D,
                    keyTexture, 0);
            boolean whole = GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            if (!whole) return 0;
            keyWidth = w;
            keyHeight = h;
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, keyFramebuffer);
        GlStateManager._glBlitFrameBuffer(VIEWPORT[0], VIEWPORT[1], VIEWPORT[0] + VIEWPORT[2], VIEWPORT[1] + VIEWPORT[3],
                0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._bindTexture(keyTexture);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GlStateManager._bindTexture(0);
        return keyTexture;
    }

    /** The copy's texture and framebuffer given back: the scene is over or the player left. */
    private static void releaseSceneKey() {
        if (keyTexture == 0) return;
        GlStateManager._deleteTexture(keyTexture);
        GlStateManager._glDeleteFramebuffers(keyFramebuffer);
        keyTexture = 0;
        keyFramebuffer = 0;
        keyWidth = 0;
        keyHeight = 0;
    }

    /**
     * The noise cubes on the graphics card: made off the render thread the first time, uploaded once they are ready,
     * each with its smaller levels (mipmaps) so the fine billows far off are read already blended, and do not sparkle
     * as the eye or the cloud moves.
     */
    private static boolean noiseReady() {
        if (noiseTexture != 0) return true;
        if (noiseMaking == null) {
            noiseMaking = CompletableFuture.supplyAsync(() -> new byte[][]{CloudNoise.build(0x5EEDCA1DL),
                    CloudNoise.buildDetail(0x5EEDCA1DL)});
        }
        if (!noiseMaking.isDone()) return false;
        byte[][] cubes = noiseMaking.join();
        // Whatever the last image upload left in the unpack state would skew the cubes.
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);
        detailTexture = upload(cubes[1], CloudNoise.DETAIL_SIZE, GL30.GL_R8, GL11.GL_RED, 1);
        noiseTexture = upload(cubes[0], CloudNoise.SIZE, GL11.GL_RGBA8, GL11.GL_RGBA, 4);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        noiseMaking = null;
        return true;
    }

    /** One repeating cube as a 3D texture, filtered between texels and between its levels. */
    private static int upload(byte[] cube, int n, int internal, int format, int alignment) {
        ByteBuffer buffer = MemoryUtil.memAlloc(cube.length);
        try {
            buffer.put(cube).flip();
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, alignment);
            int id = GL11.glGenTextures();
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, id);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL12.GL_TEXTURE_WRAP_R, GL11.GL_REPEAT);
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, internal, n, n, n, 0, format, GL11.GL_UNSIGNED_BYTE, buffer);
            GL30.glGenerateMipmap(GL12.GL_TEXTURE_3D);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
            return id;
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    /** Copy before sampling so the draw never reads the depth attachment it is drawing into. */
    private static int snapshotDepth(RenderTarget main) {
        // The copy is a blit, which copies nothing unless both depth buffers are of one format: a mod that gives the
        // game's target a stencil (Forge's enableStencil) made it depth and stencil, the copy plain depth, and the copy
        // stayed as cleared. Under a shader pack that read as ground right in front of the eye everywhere and the whole
        // cloud was gone; without one as open sky, and hills hid nothing (round 260, the owner's pack).
        if (depthCopy == null || depthCopy.width != main.width || depthCopy.height != main.height
                || depthCopy.isStencilEnabled() != main.isStencilEnabled()) {
            if (depthCopy != null) depthCopy.destroyBuffers();
            depthCopy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            if (main.isStencilEnabled()) depthCopy.enableStencil();
        }
        depthCopy.copyDepthFrom(main);
        return depthCopy.getDepthTextureId();
    }

    private static void releaseDepth() {
        releaseSceneKey();
        if (half != null) {
            half.destroyBuffers();
            half = null;
        }
        if (depthCopy != null) {
            depthCopy.destroyBuffers();
            depthCopy = null;
        }
        if (mask != null) {
            mask.close();
            mask = null;
        }
    }

    /** Texels a side of the ground mask, and blocks a texel: 512 blocks round the viewer. */
    static final int MASK_SIZE = 256, MASK_CELL = 2;
    /** Rows of the mask read again each frame, so the whole is fresh every few frames at a few thousand reads. */
    private static final int MASK_ROWS_PER_FRAME = 32;
    /** How far the viewer may walk from the mask's middle before it is laid out round them again. */
    private static final int MASK_RECENTRE = 64;
    private static DynamicTexture mask;
    private static int maskX, maskZ, maskRow;
    private static boolean maskWhole;

    /**
     * The ground's top round the viewer, from the loaded chunks' heightmaps: a texel's red and green hold the height
     * over the world floor. Read a few rows a frame; a new place is read whole before it is drawn.
     */
    private static void refreshMask(ClientLevel level, Vec3 eye) {
        int half = MASK_SIZE * MASK_CELL / 2;
        int wantX = Math.floorDiv((int) Math.floor(eye.x) - half, MASK_CELL) * MASK_CELL;
        int wantZ = Math.floorDiv((int) Math.floor(eye.z) - half, MASK_CELL) * MASK_CELL;
        if (mask == null) {
            mask = new DynamicTexture(MASK_SIZE, MASK_SIZE, false);
            maskWhole = true;
        }
        if (maskWhole || Math.abs(wantX - maskX) > MASK_RECENTRE || Math.abs(wantZ - maskZ) > MASK_RECENTRE) {
            maskX = wantX;
            maskZ = wantZ;
            maskRow = 0;
            maskWhole = false;
            // A new place: its canopy worked out afresh.
            if (lastTop != null) java.util.Arrays.fill(lastTop, 0);
            readRows(level, 0, MASK_SIZE);
        } else {
            readRows(level, maskRow, MASK_ROWS_PER_FRAME);
            maskRow = (maskRow + MASK_ROWS_PER_FRAME) % MASK_SIZE;
        }
        mask.upload();
    }

    /**
     * The coarse mask: texels a side and blocks a texel, centred on the vent: some six kilometres each way, past the
     * current's rim at its fullest (5500 along the caldera, turned any way).
     */
    static final int COARSE_SIZE = 256, COARSE_CELL = 48;
    private static DynamicTexture coarse;
    private static int coarseVersion = -1;
    /** The GroundLow last sent, blocks under the vent (the CPU's copy of the current reads it: CalderaSight.Current). */
    private static double groundLowBlocks = -200;

    static double groundLowBlocks() {
        return groundLowBlocks;
    }

    /** The lowest ground the coarse mask holds, over the world floor; MAX_VALUE where it holds none. */
    private static int lowestGround = Integer.MAX_VALUE;
    private static long coarseSeed = Long.MIN_VALUE;

    /** Fills the coarse mask from the server's squares of heights when new ones have come; the world floor where none. */
    private static void refreshCoarse(CalderaPreviewPacket scene, long seed) {
        int v = ClientCalderaGround.version();
        if (coarse != null && v == coarseVersion && seed == coarseSeed) return;
        if (coarse == null) coarse = new DynamicTexture(COARSE_SIZE, COARSE_SIZE, false);
        com.mojang.blaze3d.platform.NativeImage image = coarse.getPixels();
        if (image == null) return;
        ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) return;
        int floor = level.getMinBuildHeight();
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double half = COARSE_SIZE * COARSE_CELL / 2.0;
        int lowest = Integer.MAX_VALUE;
        for (int r = 0; r < COARSE_SIZE; r++) {
            for (int c = 0; c < COARSE_SIZE; c++) {
                double h = ClientCalderaGround.heightAt(ox - half + (c + 0.5) * COARSE_CELL, oz - half + (r + 0.5) * COARSE_CELL);
                int top = Double.isNaN(h) ? 0 : Math.max(1, (int) Math.round(h) - floor);
                if (top > 0) lowest = Math.min(lowest, top);
                image.setPixelRGBA(c, r, 0xFF000000 | (top >> 8 & 0xFF) << 8 | top & 0xFF);
            }
        }
        coarse.upload();
        lowestGround = lowest;
        coarseVersion = v;
        coarseSeed = seed;
    }

    private static void readRows(ClientLevel level, int from, int rows) {
        com.mojang.blaze3d.platform.NativeImage image = mask.getPixels();
        if (image == null) return;
        int floor = level.getMinBuildHeight();
        if (lastTop == null) {
            lastTop = new int[MASK_SIZE * MASK_SIZE];
            canopy = new byte[MASK_SIZE * MASK_SIZE];
        }
        int reads = CANOPY_READS;
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int r = from; r < from + rows; r++) {
            int z = maskZ + r * MASK_CELL;
            for (int c = 0; c < MASK_SIZE; c++) {
                int x = maskX + c * MASK_CELL;
                // An unloaded column reads the world floor: the shader takes that as no ground known there.
                int top = Math.max(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - floor);
                int i = r * MASK_SIZE + c;
                // How far leaves stand over the ground here: kept while the top stays, worked out to a budget of reads
                // a frame (a Forge client keeps no heightmap without leaves). Unknown till then: none.
                if (lastTop[i] != top + 1) {
                    lastTop[i] = top + 1;
                    canopy[i] = (byte) CANOPY_UNKNOWN;
                }
                int leaves = canopy[i] & 0xFF;
                if (leaves == CANOPY_UNKNOWN) {
                    if (reads > 0 && top > 0) {
                        int y = top + floor - 1, k = 0;
                        while (k < 40 && y > floor) {
                            net.minecraft.world.level.block.state.BlockState s = level.getBlockState(at.set(x, y, z));
                            reads--;
                            if (!s.is(net.minecraft.tags.BlockTags.LEAVES) && !s.isAir()
                                    && !s.is(net.minecraft.tags.BlockTags.LOGS)) break;
                            y--;
                            k++;
                        }
                        canopy[i] = (byte) k;
                        leaves = k;
                    } else {
                        leaves = 0;
                    }
                }
                // ABGR: red is the low byte; blue the canopy.
                image.setPixelRGBA(c, r, 0xFF000000 | (leaves & 0xFF) << 16 | (top >> 8 & 0xFF) << 8 | top & 0xFF);
            }
        }
    }

    /** Blocks read a frame for the canopy over the ground, at most; and the mark for one not yet worked out. */
    private static final int CANOPY_READS = 3_000, CANOPY_UNKNOWN = 255;
    /** Each mask texel's last top (plus one; 0 none yet) and how far leaves stand over its ground. */
    private static int[] lastTop;
    private static byte[] canopy;

    /** Blocks to the shader's unit for the scene drawn now: BLOCKS_PER_UNIT times its profile's space. */
    private static double unitBlocks = BLOCKS_PER_UNIT;

    private static float units(double blocks) {
        return (float) (blocks / unitBlocks);
    }

    /**
     * The ash is marched at a share of the screen's width and height (half of each, a quarter of the pixels, at MEDIUM)
     * into its own target, colour already multiplied by opacity; then laid over the scene, smoothed back up.
     */
    private static void drawHalf(ShaderInstance shader, RenderTarget main, Quality quality) {
        // The quality's share of the screen, and never wider than its most pixels: on a large screen the cost would
        // grow with it.
        double scale = Math.min(quality.share(), quality.maxWidth() / (double) main.width) * CloudBudget.scale();
        int w = Math.max(1, (int) Math.round(main.width * scale)), h = Math.max(1, (int) Math.round(main.height * scale));
        if (half == null || half.width != w || half.height != h) {
            if (half != null) half.destroyBuffers();
            half = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            halfFloat(half);
            half.setFilterMode(GL11.GL_LINEAR);
        }
        shader.safeGetUniform("HalfSize").set((float) w, (float) h);
        half.bindWrite(true);
        GlStateManager._clearColor(0, 0, 0, 0);
        GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        bindNoise(shader);
        try {
            quad(shader, false);
        } finally {
            unbindNoise();
        }
    }

    /**
     * The ash's picture in half floats rather than a byte a channel: the fire's colour runs past 1 and would be clipped
     * there, turning its orange towards red, and the dim, thin ash at a cloud's edge would come out in bands. The
     * game's target is made with bytes; its colour texture is laid out again in half floats, which the framebuffer
     * keeps attached. Where the driver will not draw into that, back to bytes.
     */
    private static void halfFloat(TextureTarget target) {
        int id = target.getColorTextureId();
        GlStateManager._bindTexture(id);
        GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, target.width, target.height, 0,
                GL11.GL_RGBA, GL11.GL_FLOAT, null);
        target.bindWrite(false);
        if (GlStateManager.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GlStateManager._bindTexture(id);
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, target.width, target.height, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null);
        }
        GlStateManager._bindTexture(0);
    }

    /**
     * The game's fog as it lies on the terrain, kept from the middle of the level's drawing (after the entities): at the
     * sky pass the sky's own fog is set, and after the level none may be. The sky pass uses the last frame's.
     */
    private static void keepFog() {
        float[] colour = RenderSystem.getShaderFogColor();
        FOG[0] = colour[0];
        FOG[1] = colour[1];
        FOG[2] = colour[2];
        FOG[3] = RenderSystem.getShaderFogStart();
        FOG[4] = Math.max(0, RenderSystem.getShaderFogEnd());
    }

    /** The fog's colour, start and end (blocks); an end of 0 until it is first read. */
    private static final float[] FOG = {0.7f, 0.8f, 1.0f, 0, 0};

    /** The game's fog as it lay on the terrain this frame: colour, start and end, blocks (the bombs' puffs take it). */
    static float[] fog() {
        return FOG;
    }

    /** The noise cubes are not among the shader instance's samplers: bound and pointed at by hand. */
    private static void bindNoise(ShaderInstance shader) {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + NOISE_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, noiseTexture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + DETAIL_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, detailTexture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        ProgramManager.glUseProgram(shader.getId());
        int at = GL20.glGetUniformLocation(shader.getId(), "Noise");
        if (at >= 0) GL20.glUniform1i(at, NOISE_UNIT);
        at = GL20.glGetUniformLocation(shader.getId(), "DetailNoise");
        if (at >= 0) GL20.glUniform1i(at, DETAIL_UNIT);
    }

    private static void unbindNoise() {
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + DETAIL_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + NOISE_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, 0);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
    }

    /** The scene whose pressure wave has reached the viewer, so it shakes and booms once. */
    private static long waveHeard = Long.MIN_VALUE;

    /**
     * The pressure wave reaching the viewer, as fast as its front runs from the main vent: the view shakes, more the
     * nearer, and a deep boom with a roll of thunder and the ground's rumble. Once a scene; not when the scene was
     * started past that moment.
     */
    private static void waveArrives(ClientLevel level, Vec3 eye, CalderaPreviewPacket scene, CalderaTimeline.Frame frame) {
        long key = scene.seed() ^ scene.startTick() * 31;
        if (waveHeard == key) return;
        double distance = Math.sqrt(eye.distanceToSqr(scene.origin().getX() + 0.5, scene.origin().getY(),
                scene.origin().getZ() + 0.5));
        double late = frame.blastSeconds() - CalderaTimeline.waveReaches(distance);
        if (late < 0) return;
        waveHeard = key;
        if (late > 4) return;
        float near = (float) Math.exp(-distance / 5_000);
        ClientShake.add(0.6f + 2.4f * near, 50 + (int) (40 * near), 1.6f);
        float loud = 0.45f + 0.55f * near;
        // The blast, and under it a long deep roll.
        level.playLocalSound(eye.x, eye.y, eye.z, com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BLAST.get(),
                net.minecraft.sounds.SoundSource.WEATHER, loud, 0.85f, false);
        level.playLocalSound(eye.x, eye.y, eye.z, com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BLAST_DEEP.get(),
                net.minecraft.sounds.SoundSource.WEATHER, loud * 0.8f, 0.8f, false);
        level.playLocalSound(eye.x, eye.y, eye.z, net.minecraft.sounds.SoundEvents.LIGHTNING_BOLT_THUNDER,
                net.minecraft.sounds.SoundSource.WEATHER, loud, 0.55f, false);
        level.playLocalSound(eye.x, eye.y, eye.z, com.jeladastudios.ftsgeology.registry.ModSounds.QUAKE_RUMBLE.get(),
                net.minecraft.sounds.SoundSource.WEATHER, loud, 0.8f, false);
    }

    private static void quad(ShaderInstance shader, boolean blend) {
        CalderaCloudShader.settleBlend();
        if (blend) {
            // Colour already multiplied by its opacity.
            RenderSystem.enableBlend();
            // The picture's alpha left as it was: under a shader pack the frame's alpha is the pack's, read again by
            // its later passes, and a cloud drawn into it must not change it.
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        } else {
            RenderSystem.disableBlend();
        }
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            RenderSystem.setShader(() -> shader);
            BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.addVertex(-1, -1, 0);
            buffer.addVertex(1, -1, 0);
            buffer.addVertex(1, 1, 0);
            buffer.addVertex(-1, 1, 0);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.defaultBlendFunc();
        }
    }
}
