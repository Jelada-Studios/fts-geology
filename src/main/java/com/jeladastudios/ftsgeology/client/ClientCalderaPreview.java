// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Draws the caldera preview: one world-space volume of ash, marched per pixel by the {@code caldera_cloud} shader,
 * independently of the chunk range.
 *
 * <p>Without a shader pack it is drawn twice a frame: once right after the sky, whole, so the terrain drawn later hides
 * what stands behind it (Distant Horizons' far terrain too); and once after the level, only over the terrain and only
 * the part of the volume in front of it, with the light the blast throws on the ground. With a shader pack the sky
 * pass is not ours to use, and the late pass draws the whole, stopped at the terrain's depth. Without a
 * shader pack, what stands behind glass, water or ice and in front of the terrain behind them is laid under them
 * after the level too (keepBeforeSeeThrough): the late pass stops at the glass.</p>
 *
 * <p>The shape is carved from a repeating cube of cellular noise ({@link CloudNoise}), made once off the render thread
 * before it is needed and kept on the graphics card as a 3D texture (ClientCloudNoise), with a small cube of finer
 * billows for the lobes' edges. Light comes from the game's own sun or moon, through the cloud. How finely it is all drawn is the player's
 * {@link ClientConfig#ERUPTION_CLOUD_QUALITY}.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientCalderaPreview {
    private static final double BLOCKS_PER_UNIT = 1_000;
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static final Matrix4f VIEW_TO_WORLD = new Matrix4f();
    /** The texture units the noise cubes are bound to, clear of the samplers the shader instance binds itself. */
    private static final int NOISE_UNIT = 8, DETAIL_UNIT = 9;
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
     * Names the small eruption to draw with the cloud this tick: its volcano ({@code vent}, by which it is known from
     * tick to tick), where its column stands ({@code from}, which may shift as the lake it rises from spreads: the same
     * cloud goes on there), how long it has run, the wind over it (as
     * its EruptionPacket has it, a unit vector in a steady wind) and how high its column stands, blocks.
     */
    static void showSummit(ClientLevel level, net.minecraft.core.BlockPos vent, net.minecraft.core.BlockPos from, int age, float windX, float windZ, double columnBlocks) {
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
        if (summit[slot] == null || !vent.equals(summitAt[slot]) || !from.equals(summit[slot].origin()) || Math.abs(summit[slot].ringScale() - columnBlocks) > 0.5) {
            boolean same = summit[slot] != null && vent.equals(summitAt[slot]);
            summitAt[slot] = vent.immutable();
            summit[slot] = new CalderaPreviewPacket(level.dimension().location(), from.immutable(), now - age,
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
    /**
     * The ash as the sky pass drew it this frame, kept beside {@link #half}, which the late pass marches into anew: for
     * the bombs' smoke, hidden by the ash as it is drawn (PuffLayer). {@link #keptSkyFrame} is the frame it is of.
     */
    private static TextureTarget keptSky;
    private static long keptSkyFrame = -1;

    /** Keeps the sky pass's ash (keptSky): the same size and in the same half floats, a copy of a sixth of the screen. */
    private static void keepSky() {
        if (keptSky == null || keptSky.width != half.width || keptSky.height != half.height) {
            if (keptSky != null) keptSky.destroyBuffers();
            keptSky = new TextureTarget(half.width, half.height, false, Minecraft.ON_OSX);
            halfFloat(keptSky);
            keptSky.setFilterMode(GL11.GL_LINEAR);
        }
        copyColour(half.frameBufferId, half, keptSky);
        keptSkyFrame = frameNo;
    }

    /** The ash's pictures of this frame, once the late pass has drawn its own: {late, sky's} GL textures, 0 for none. */
    static int[] ashPictures() {
        return new int[] {half == null ? 0 : half.getColorTextureId(),
                keptSky == null || keptSkyFrame != frameNo || ShaderWater.packInUse() ? 0 : keptSky.getColorTextureId()};
    }
    private static final int[] VIEWPORT = new int[4];

    /**
     * What each of the player's qualities ({@link ClientConfig.CloudQuality}) sets: the most of the screen's size the
     * ash's picture takes and the most pixels across it may have; how long the march's steps are, against MEDIUM's;
     * how many steps the light of the front samples takes to the sun; how far off (units of 1000 blocks) the smallest
     * lobes and the finest billows are drawn; which level of the noise cube the lobes are read from (1: the cube at
     * half its size, the 64 texels of old); the most steps of the march, and how many halvings find a surface.
     *
     * <p>MEDIUM is what the preview always drew: half the screen up to 1000 pixels across (two fifths since round 310,
     * the sky pass's picture smoothed back up sharper to make up for it: caldera_blit.fsh), the same steps and light,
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
    private static final Quality MEDIUM = new Quality(0.4, 1_000, 1.0f, 3, 4.0f, 1, 128, 3);
    /**
     * The cost levers of round 310, each with its old way on a bit of {@code /ftsdebug ash} so the frames and the
     * pictures of each can be set beside the old: MEDIUM's picture at half the screen and laid on the sky smoothed
     * plainly (OLD_SIZE); the far samples' light in three steps (2097152, in the shader) and the march going on to
     * the last fiftieth of the light (4194304, in the shader); the sky pass marched over terrain too (OLD_SKY_ALL).
     */
    private static final int OLD_SIZE = 1_048_576, OLD_SKY_ALL = 8_388_608;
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
        // The noise made now if nothing asked for it before, and in haste: the cloud comes in a moment.
        if (active != null) ClientCloudNoise.hurry();
        CloudBudget.reset();
        if (active == null) {
            releaseDepth();
            ClientCalderaBombs.clear();
            ClientCurrentField.clear();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
        java.util.Arrays.fill(summit, null);
        releaseDepth();
        ClientCalderaBombs.clear();
        ClientCurrentField.clear();
        ClientVolcanoBombs.clear();
        ClientCalderaGround.forgetAll();
    }

    /** The bombs' trails and the wave's dust, a game tick at a time. */
    @SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        CalderaPreviewPacket scene = active;
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && mc.level != null) {
            // Yellowstone's unrest under way, or due within a game day: its cloud will be wanted, so its noise is made
            // now, long before (ClientCloudNoise). The scene's cloud is drawn whatever eruptionClouds says. Not once the
            // unrest is over (PrecursorSchedule.noiseWanted): the server keeps the window after the eruption.
            com.jeladastudios.ftsgeology.eruption.GeyserClock.Window unrest =
                    com.jeladastudios.ftsgeology.eruption.GeyserClock.window();
            if (unrest != null && com.jeladastudios.ftsgeology.volcano.preview.PrecursorSchedule.noiseWanted(
                    mc.level.getGameTime(), unrest.from(), unrest.end())) {
                ClientCloudNoise.prepare();
            }
        }
        // A summit's cloud comes in over a second and goes out over ten once its eruption is named no more.
        if (event.phase == net.minecraftforge.event.TickEvent.Phase.END && mc.level != null && !mc.isPaused()) {
            for (int i = 0; i < SUMMITS; i++) {
                if (summit[i] == null) continue;
                boolean named = mc.level.getGameTime() - summitNamed[i] <= 2;
                summitFade[i] = Math.max(0f, Math.min(1f, summitFade[i] + (named ? 0.05f : -0.005f)));
                if (!named && summitFade[i] <= 0f) summit[i] = null;
            }
        }
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || scene == null || mc.level == null
                || mc.isPaused() || !mc.level.dimension().location().equals(scene.dimension())) return;
        double age = mc.level.getGameTime() - scene.startTick();
        if (age < 0 || age >= scene.profile().duration()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        com.jeladastudios.ftsgeology.volcano.preview.CalderaSight.oldCurrentShape = AshDebug.off(4096);
        // The land's own cut under the current, where the server burns it by the same rule.
        CalderaTimeline.Frame running = scene.profile().frame(age);
        if (running.front() > 0 && running.currentLeft() > 0) ClientCurrentField.tick(mc.level, scene, eye);
        ClientCalderaBombs.tick(mc.level, scene, age / 20, eye);
        ClientCalderaBombs.dust(mc.level, scene, (age - scene.profile().ignition()) / 20, eye);
        ashFalling(mc.level, scene, age, eye);
        if (!AshDebug.off(65536)) grainInCurrent(mc.level, scene, eye);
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
    }

    /** The grit blown past the eye inside the current: at most this many alive at once, and this many new a tick. */
    private static final int GRAIN_MOST = 250, GRAIN_PER_TICK = 8;
    /** How far round the eye the grit is laid, blocks. */
    private static final double GRAIN_REACH = 24;
    /** Ticks an ash flake lives at most (VolcanicParticles.AshFlake): how long one laid is counted as alive. */
    private static final int GRAIN_LIFE = 140;
    /** The grit laid in each of the last ticks, a ring GRAIN_LIFE long, and their sum: the ones still alive. */
    private static final int[] GRAIN_LAID = new int[GRAIN_LIFE];
    private static int grainAlive;

    /**
     * Grit blown past the eye while it is inside the ground current (CalderaSight's copy of it, the bombs' own): ash
     * flakes laid round the eye, flying out from the vent at the current's pace, so the inside of the current moves
     * and the view has something near to hold on to, not one still colour. Vanilla particles, the ash flake's sprite.
     */
    private static void grainInCurrent(ClientLevel level, CalderaPreviewPacket scene, Vec3 eye) {
        int slot = (int) Math.floorMod(level.getGameTime(), (long) GRAIN_LIFE);
        grainAlive -= GRAIN_LAID[slot];
        GRAIN_LAID[slot] = 0;
        double vx = eye.x - (scene.origin().getX() + 0.5), vy = eye.y - scene.origin().getY();
        double vz = eye.z - (scene.origin().getZ() + 0.5);
        double inside = com.jeladastudios.ftsgeology.volcano.preview.CalderaSight.inCurrent(vx, vy, vz,
                ClientCalderaBombs.current(), scene.profile().unitBlocks());
        if (inside <= 0) return;
        int lay = Math.min(GRAIN_PER_TICK, GRAIN_MOST - grainAlive);
        if (lay <= 0) return;
        double out = Math.hypot(vx, vz);
        double ox = out > 1 ? vx / out : 1, oz = out > 1 ? vz / out : 0;
        net.minecraft.util.RandomSource rng = level.getRandom();
        for (int k = 0; k < lay; k++) {
            double x = eye.x + (rng.nextDouble() - 0.5) * 2 * GRAIN_REACH;
            double z = eye.z + (rng.nextDouble() - 0.5) * 2 * GRAIN_REACH;
            double y = eye.y - 3 + rng.nextDouble() * 9;
            // Out from the vent at 0.3 to 0.8 blocks a tick, a little lifted and scattered.
            double pace = 0.3 + 0.5 * rng.nextDouble();
            level.addParticle(com.jeladastudios.ftsgeology.registry.ModParticles.ASH_FLAKE.get(), x, y, z,
                    ox * pace + (rng.nextDouble() - 0.5) * 0.1, 0.01 + rng.nextDouble() * 0.04,
                    oz * pace + (rng.nextDouble() - 0.5) * 0.1);
        }
        GRAIN_LAID[slot] = lay;
        grainAlive += lay;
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
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            keepFog();
            keepSkyDepth(event);
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) keepBeforeSeeThrough();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // The noise cubes sent to the graphics card a share a frame, and a frame after the last share the shader
            // drawn once, before any cloud is (ClientCloudNoise).
            if (ClientCloudNoise.warmDue()) warm();
            ClientCloudNoise.frame();
        }
        if (!AshDebug.off(16)) renderClouds(event);
        // The steam and ash before a great eruption (fading out under the scene's cloud as it takes over), and the small
        // eruptions' bombs, after any cloud of this stage: over the ash, as the caldera's bombs are.
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            PrecursorPlume.render(event);
            ClientVolcanoBombs.render(event);
            WaterfallMist.render(event);
            LatePuffs.render(event);
            frameNo++;
        }
    }

    /**
     * The frame's count, one up after each late stage; the frame the sky pass last marched a cloud in, and the frame
     * whose mask {@link #skyMask} holds: the sky pass reads it only the frame after it was made.
     */
    private static int frameNo, skyMarchedFrame = -1, skyDepthFrame = -1;

    /** AshDebug's bit for the ash laid on a shader pack's picture as it was drawn, not fitted to it (round 313). */
    private static final int OLD_PACK = 268_435_456;
    /** The pack's picture before the ash (keepSceneKey): its texture, framebuffer, size, and the frame it was kept in. */
    private static int keyTexture, keyFramebuffer, keyWidth, keyHeight, keyFrame = -1;

    /**
     * The picture the given framebuffer holds now (a shader pack's finished one, before the ash is laid on it), copied
     * once a frame to a quarter of the viewport's size with its smaller levels made: what the blit reads round each
     * pixel to fit the ash to the pack (caldera_blit.fsh, packFit). Two small copies on the graphics card, nothing read
     * back. The framebuffer is bound again after; 0 where the copy cannot be made.
     */
    private static int keepSceneKey(int framebuffer) {
        if (keyFrame == frameNo && keyTexture != 0) return keyTexture;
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
        keyFrame = frameNo;
        return keyTexture;
    }

    /**
     * How far a shader pack's own air has taken the land at each cloud's distance (caldera_blit.fsh, airNow): one
     * texel to a cloud, kept from frame to frame and moved towards what this frame's picture says, so that it neither
     * flickers as the view turns nor is lost while the land is out of the view. Its texture and framebuffer, and by
     * cloud the frame it was last worked out in and the scene it was worked out for.
     */
    private static int airTexture, airFramebuffer;
    private static final int[] AIR_FRAME = new int[SUMMITS + 1];
    private static final long[] AIR_SCENE = new long[SUMMITS + 1];
    private static final long[] AIR_MILLIS = new long[SUMMITS + 1];
    /** Seconds in which the kept air comes most of the way to what the picture says. */
    private static final double AIR_SECONDS = 0.6;

    /**
     * Works out {@link #airTexture} for one cloud from the pack's picture before the ash, all of it set in the blit
     * already. The framebuffer and the viewport are bound again after.
     */
    private static void measureAir(ShaderInstance blit, int cloud, long scene, int framebuffer) {
        if (airTexture == 0) {
            airTexture = GlStateManager._genTexture();
            airFramebuffer = GlStateManager.glGenFramebuffers();
            GlStateManager._bindTexture(airTexture);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, SUMMITS + 1, 1, 0, GL11.GL_RGBA, GL11.GL_FLOAT,
                    null);
            GlStateManager._bindTexture(0);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, airFramebuffer);
            GlStateManager._glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D,
                    airTexture, 0);
        }
        long now = net.minecraft.Util.getMillis();
        boolean first = AIR_SCENE[cloud] != scene || frameNo - AIR_FRAME[cloud] > 1;
        if (AIR_FRAME[cloud] == frameNo) return;
        double seconds = Math.max(0, Math.min(now - AIR_MILLIS[cloud], 500)) / 1000.0;
        AIR_MILLIS[cloud] = now;
        AIR_FRAME[cloud] = frameNo;
        AIR_SCENE[cloud] = scene;
        blit.safeGetUniform("Measure").set(first ? 2f : 1f, (float) (1 - Math.exp(-seconds / AIR_SECONDS)));
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, airFramebuffer);
        GlStateManager._viewport(cloud, 0, 1, 1);
        try {
            quad(blit, true);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
            blit.safeGetUniform("Measure").set(0f, 0f);
        }
    }

    /**
     * What the level's depth after its entities came to for each texel of the ash's picture (caldera_skymask.fsh),
     * made in a frame the sky pass marched a cloud in, for the next frame's sky pass to leave out what terrain covered
     * (caldera_cloud.fsh, coveredLastFrame); that frame's turn of the view times its projection; and where the eye
     * stood.
     */
    private static TextureTarget skyMask;
    private static final Matrix4f LAST_VIEW = new Matrix4f();
    private static Vec3 skyDepthEye = Vec3.ZERO;
    /** Texels of the ash's picture round a ray that must all have met terrain; the nearest terrain that counts, blocks. */
    private static final float SKY_MARGIN = 2.5f, SKY_NEAREST = 24f;
    /**
     * The most pixels of the screen a texel of the ash's picture may span across, for the mask to be made: each texel
     * reads all of its own (caldera_skymask.fsh). Past it (a very large screen at a low share) the sky pass marches all.
     */
    private static final int SKY_MOST_SPAN = 12;

    /**
     * After the entities, the frame's opaque terrain is all drawn and nothing see-through yet (glass, water, the game's
     * clouds): what its depth comes to for each texel of the ash's picture is kept for the next frame's sky pass, where
     * a cloud was marched in this one's. Read straight from the game's depth, which is not drawn into meanwhile: the
     * mask is drawn into its own target. Not under a shader pack, which has no sky pass of ours.
     */
    private static void keepSkyDepth(RenderLevelStageEvent event) {
        if (skyMarchedFrame != frameNo || ShaderWater.packInUse() || AshDebug.off(OLD_SKY_ALL) || half == null) return;
        ShaderInstance reduce = CalderaCloudShader.skyMask();
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (reduce == null || main.getDepthTextureId() <= 0) return;
        int w = half.width, h = half.height;
        if (main.width > SKY_MOST_SPAN * w || main.height > SKY_MOST_SPAN * h) return;
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        if (skyMask == null || skyMask.width != w || skyMask.height != h) {
            if (skyMask != null) skyMask.destroyBuffers();
            skyMask = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            skyMask.setFilterMode(GL11.GL_NEAREST);
        }
        reduce.setSampler("Depth", main.getDepthTextureId());
        // Distant Horizons' far terrain, drawn by now, covers the sky pass's ash as the game's own does.
        float[] dh = com.jeladastudios.ftsgeology.compat.dh.DhDepth.now();
        reduce.setSampler("DhDepth", dh != null ? (int) dh[0] : main.getDepthTextureId());
        reduce.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f, dh != null ? dh[2] : 1f,
                dh != null ? dh[3] : 0f);
        if (dh != null) reduce.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        reduce.safeGetUniform("InverseProjection").set(new Matrix4f(event.getProjectionMatrix()).invert());
        reduce.safeGetUniform("MaskSize").set((float) w, (float) h);
        try {
            skyMask.bindWrite(true);
            quad(reduce, false);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        }
        var camera = event.getCamera();
        Matrix4f toView = new Matrix4f().rotationYXZ((float) Math.toRadians(180 - camera.getYRot()),
                (float) Math.toRadians(-camera.getXRot()), (float) Math.toRadians(-ClientShake.roll())).transpose();
        LAST_VIEW.set(event.getProjectionMatrix()).mul(toView);
        skyDepthEye = camera.getPosition();
        skyDepthFrame = frameNo;
    }

    /** AshDebug's bit for the ash behind glass, water and ice left out, as before round 352. */
    private static final int OLD_GLASS = 67_108_864;
    /**
     * The level as it stood just before its see-through blocks (glass, water, ice, the game's translucent layer) were
     * drawn: its depth and its picture; the picture as it stands after the level, copied for the ash under the glass;
     * the frame they were kept in; and the clear colour put back after the frame's alpha is cleared.
     */
    private static TextureTarget opaqueDepth, beforeColour, sceneColour;
    private static int seeThroughFrame = -1;
    private static final float[] CLEAR_COLOUR = new float[4];

    /**
     * After the block entities, the last stage before the see-through blocks: the level's depth and picture are kept,
     * and the frame's alpha cleared, so that once the see-through blocks are laid over it (each by its own cover, with
     * "over" blending) the alpha holds how much of what lies behind them they hide. The late pass then lays the ash that
     * stands behind them under them (behindSeeThrough). Before, the column behind a window, the sea's surface seen from
     * under it or a sheet of ice was drawn only where the sky lay behind them (the sky pass), and where terrain lay
     * behind, not at all: the late pass stops at the nearest depth, which is the glass's.
     *
     * <p>Only without a shader pack (its pipeline keeps its own pictures and depths), not under the game's fabulous
     * graphics (the see-through blocks are drawn into a picture of their own there, and the frame's depth is the
     * opaque level's anyway), only while a cloud is shown, and only into the game's own target. Two copies of the
     * screen's size and one clear, nothing read back.</p>
     */
    private static void keepBeforeSeeThrough() {
        if (ShaderWater.packInUse() || Minecraft.useShaderTransparency() || AshDebug.off(OLD_GLASS) || AshDebug.off(16)
                || !cloudWanted()) return;
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.getDepthTextureId() <= 0 || main.getColorTextureId() <= 0) return;
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        if (framebuffer != main.frameBufferId) return;
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        try {
            opaqueDepth = depthLike(opaqueDepth, main);
            opaqueDepth.copyDepthFrom(main);
            beforeColour = colourLike(beforeColour, main);
            copyColour(framebuffer, main, beforeColour);
        } finally {
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
        }
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, CLEAR_COLOUR);
        RenderSystem.colorMask(false, false, false, true);
        GlStateManager._clearColor(0, 0, 0, 0);
        GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.colorMask(true, true, true, true);
        GlStateManager._clearColor(CLEAR_COLOUR[0], CLEAR_COLOUR[1], CLEAR_COLOUR[2], CLEAR_COLOUR[3]);
        seeThroughFrame = frameNo;
    }

    /** Whether a cloud may be drawn this frame: the scene's in this world, or a summit's; the noise on the card. */
    private static boolean cloudWanted() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !ClientCloudNoise.ready()) return false;
        CalderaPreviewPacket scene = active;
        if (scene != null) return level.dimension().location().equals(scene.dimension());
        for (int i = 0; i < SUMMITS; i++) if (summit[i] != null && summitFade[i] > 0f) return true;
        return false;
    }

    /** A target with a colour picture of the main target's size, no depth: this one, or a new one. */
    private static TextureTarget colourLike(TextureTarget target, RenderTarget main) {
        if (target != null && target.width == main.width && target.height == main.height) return target;
        if (target != null) target.destroyBuffers();
        TextureTarget made = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        made.setFilterMode(GL11.GL_NEAREST);
        return made;
    }

    /** The given framebuffer's picture copied whole into the target, as it is; the framebuffer is not bound again here. */
    private static void copyColour(int framebuffer, RenderTarget main, TextureTarget into) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, into.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, into.width, into.height,
                GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
    }

    /**
     * The ash behind glass, water or ice (pass 5 of caldera_cloud.fsh: from the see-through surface to the terrain the
     * level had drawn behind it before, Distant Horizons' far terrain where the level shows the sky, or on to the sky
     * where {@code skyBehind}), marched into the ash's picture and laid
     * under the see-through blocks (caldera_under.fsh), before the late pass lays the ash in front of them over all.
     * The cloud's shader is left as the late pass wants it: its pass {@code pass}, the late depth {@code depth}.
     */
    private static void behindSeeThrough(ShaderInstance shader, RenderTarget main, Quality quality, int framebuffer,
                                         int depth, int pass, boolean skyBehind) {
        ShaderInstance under = CalderaCloudShader.under();
        if (under == null || opaqueDepth == null || beforeColour == null) return;
        try {
            shader.safeGetUniform("Pass").set(5);
            shader.safeGetUniform("SkyBehind").set(skyBehind ? 1f : 0f);
            shader.setSampler("SceneDepth", opaqueDepth.getDepthTextureId());
            shader.setSampler("NearDepth", depth);
            drawHalf(shader, main, quality);
            // The picture as it stands, its alpha the see-through blocks' cover.
            sceneColour = colourLike(sceneColour, main);
            copyColour(framebuffer, main, sceneColour);
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
            under.setSampler("Cloud", half.getColorTextureId());
            under.setSampler("Scene", sceneColour.getColorTextureId());
            under.setSampler("Before", beforeColour.getColorTextureId());
            under.setSampler("SceneDepth", opaqueDepth.getDepthTextureId());
            under.setSampler("NearDepth", depth);
            quad(under, false);
        } finally {
            shader.safeGetUniform("Pass").set(pass);
            shader.safeGetUniform("SkyBehind").set(0f);
            shader.setSampler("SceneDepth", depth);
            shader.setSampler("NearDepth", depth);
        }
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
        boolean shaderPack = ShaderWater.packInUse();
        if (sky && shaderPack) return;
        if (!sky && !afterLevel) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(scene.dimension())) return;
        float partial = event.getPartialTick();
        double age = level.getGameTime() - scene.startTick() + partial;
        if (!small && age >= scene.profile().duration()) {
            active = null;
            releaseDepth();
            ClientCalderaBombs.clear();
            ClientCurrentField.clear();
            return;
        }
        if (age < 0) return;
        if (!noiseReady()) return;

        // The scene's own size and clock: a Plinian eruption's cloud is the caldera's shrunk, its shader fed the same
        // numbers in a smaller unit (EruptionProfile).
        var profile = scene.profile();
        unitBlocks = profile.unitBlocks();
        CalderaTimeline.Frame frame = profile.frame(age);
        // The scene's start drawn the old way (AshDebug 524288): whole and full width at once, its head on it.
        boolean oldStart = AshDebug.off(524288);
        float opacity = (float) (frame.opacity() * (oldStart ? 1 : profile.startFade(age))) * (small ? summitFade[slot] : 1f);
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
        // The column narrow as the scene starts, widening to its blast and opening out after it, and with no head before
        // it (EruptionProfile.columnGrow): the vent clearing, then the blast sudden.
        shader.safeGetUniform("ColumnGrow").set(oldStart ? 1f : (float) profile.columnGrow(age),
                oldStart || frame.blastSeconds() >= 0 ? 1f : 0f);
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
        setLight(shader, level, eye, partial);
        setRing(shader, scene, profile.ringVents(), frame.ageSeconds());
        shader.safeGetUniform("Pass").set(shaderPack ? 2 : sky ? 0 : 1);
        // The looks drawn the old way, for pictures of the old beside the new (AshDebug, 4096 and up).
        shader.safeGetUniform("OldLook").set(AshDebug.oldLook());
        // Whether the eye is in the scene's ash, from the bombs' copy of its shapes (a summit's cloud: never).
        shader.safeGetUniform("EyeInside").set(small ? 0f : ClientCalderaBombs.eyeInAsh(eye));
        shader.safeGetUniform("CloudFogColor").set(FOG[0], FOG[1], FOG[2]);
        shader.safeGetUniform("CloudFogStart").set(FOG[3]);
        shader.safeGetUniform("CloudFogEnd").set(FOG[4]);
        setLandFog(shader, shaderPack);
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
        if ((sky || shaderPack) && !maskFresh) {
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
        // The current over the land as the server runs it, or its ellipse where it is told none.
        ClientCurrentField.give(shader, scene, small ? 0 : frame.front(), unitBlocks, mask.getId());
        // Whatever framebuffer the pass found bound (a shader pack's own, or the main one) gets the result back.
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int depth;
        if (afterLevel) {
            if (main.getDepthTextureId() <= 0) return;
            if (stageDepth == 0) {
                stageDepth = snapshotDepth(main);
                // The copy ends by binding framebuffer 0 (RenderTarget.copyDepthFrom): the target the stage had bound is
                // bound again at once, so that whatever is drawn next goes into the stage's picture.
                GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
                GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
            }
            depth = stageDepth;
        } else {
            depth = mask.getId();   // unread in the sky pass; any 2D texture will do
        }
        shader.setSampler("SceneDepth", depth);
        shader.setSampler("NearDepth", depth);
        if (shaderPack) {
            // The pack's picture before the ash, for the haze it lays on the land (caldera_cloud.fsh, packLandFog).
            int picture = keepSceneKey(framebuffer);
            if (picture != 0) shader.setSampler("NearDepth", picture);
            else shader.safeGetUniform("LandFogEnd").set(-1f, 0f, 0f);
        }
        // Distant Horizons' far terrain, not in the game's depth: the late pass lays the ash in front of it too.
        // Distant Horizons' far terrain's depth: its own, or under a shader pack the one the pack's pipeline keeps.
        float[] dh = !afterLevel ? null : shaderPack ? com.jeladastudios.ftsgeology.compat.dh.OculusDhDepth.now()
                : com.jeladastudios.ftsgeology.compat.dh.DhDepth.now();
        shader.setSampler("DhDepth", dh != null ? (int) dh[0] : depth);
        shader.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f, dh != null ? dh[2] : 1f,
                dh != null ? dh[3] : 0f);
        if (dh != null) shader.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        shader.safeGetUniform("FarTerrain").set(com.jeladastudios.ftsgeology.compat.dh.DhDepth.drawingOn() ? 1f : 0f);
        // The sky pass leaves out what last frame's terrain covered all round (keepSkyDepth): the terrain drawn after
        // it hides that ash anyway. Only with last frame's mask, of the size the ash's picture has now (AshDebug
        // 8388608: as before).
        if (sky) ensureHalf(main, quality);
        boolean skip = sky && !AshDebug.off(OLD_SKY_ALL) && skyMask != null && skyDepthFrame == frameNo - 1
                && skyMask.width == half.width && skyMask.height == half.height;
        if (sky) skyMarchedFrame = frameNo;
        // Under a shader pack its place holds the pack's own air instead (measureAir, last frame's), LastSky.x saying so.
        int cloud = small ? slot + 1 : 0;
        boolean air = shaderPack && airTexture != 0 && AIR_SCENE[cloud] == scene.startTick() && frameNo - AIR_FRAME[cloud] <= 1;
        shader.setSampler("LastDepth", air ? airTexture : skip ? skyMask.getColorTextureId() : depth);
        if (skip) shader.safeGetUniform("LastView").set(LAST_VIEW);
        shader.safeGetUniform("LastSky").set(skip ? 1f : air ? -1f - cloud : 0f, SKY_MARGIN, (float) (skip ? eye.distanceTo(skyDepthEye) : 0),
                SKY_NEAREST);
        try {
            // A second cloud's march is timed apart and counted with the first's: the one budget covers both.
            int timed = (afterLevel ? 1 : 0) + (last ? 0 : 2);
            CloudBudget.begin(timed);
            // The ash behind glass, water and ice first, laid under them (keepBeforeSeeThrough kept what it needs).
            if (afterLevel && !shaderPack && seeThroughFrame == frameNo) {
                behindSeeThrough(shader, main, quality, framebuffer, depth, 1, false);
            }
            drawHalf(shader, main, quality);
            if (sky && !small) keepSky();
            CloudBudget.end(timed);
            ClientCloudNoise.warmed();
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
        // Where it is smoothed up plainly (the sky pass, a shader pack's pass), the sharp way: MEDIUM's picture is
        // smaller than it was (AshDebug 1048576 the old plain way).
        blit.safeGetUniform("Sharp").set(AshDebug.off(OLD_SIZE) ? 0 : 1);
        // Under a shader pack, fitted to the pack's own picture (AshDebug 268435456: laid on it as drawn).
        boolean fit = shaderPack && afterLevel && !AshDebug.off(OLD_PACK);
        int key = shaderPack && afterLevel ? keepSceneKey(framebuffer) : 0;
        if (key != 0) {
            blit.setSampler("SceneKey", key);
            float[] k = EruptionLight.SKY;
            float behind = 0.6f * (0.2126f * FOG[0] + 0.7152f * FOG[1] + 0.0722f * FOG[2])
                    + 0.4f * (0.2126f * k[0] + 0.7152f * k[1] + 0.0722f * k[2]);
            blit.safeGetUniform("PackFit").set(fit ? 1f : 0f, 1f, behind, small ? 0f : ClientCalderaBombs.eyeInAsh(eye));
            // The pack's air between the eye and the cloud: where the vent and which way up lie in the view's own axes.
            Matrix4f toView = new Matrix4f(VIEW_TO_WORLD).transpose();
            org.joml.Vector3f foot = toView.transformDirection(new org.joml.Vector3f((float) -x, (float) -y, (float) -z));
            org.joml.Vector3f up = toView.transformDirection(new org.joml.Vector3f(0, 1, 0));
            blit.safeGetUniform("FootAt").set(foot.x, foot.y, foot.z, (float) distance);
            blit.safeGetUniform("UpAt").set(up.x, up.y, up.z);
            blit.safeGetUniform("RayScale").set(1 / projection.m00(), 1 / projection.m11());
            measureAir(blit, cloud, scene.startTick(), framebuffer);
        } else {
            blit.setSampler("SceneKey", half.getColorTextureId());
            blit.safeGetUniform("PackFit").set(0f, 0f, 0.5f, 0f);
        }
        quad(blit, true);
        // The bombs, in front of the ash and behind the terrain; and the pressure wave's arrival. Once a frame, in the
        // late pass.
        if (afterLevel) {
            if (small) {
                summitDrawn[slot] = level.getGameTime();
                return;
            }
            waveArrives(level, eye, scene, frame);
            if (!AshDebug.off(32)) ClientCalderaBombs.render(event.getCamera(), event.getProjectionMatrix(), partial, depth);
        }
    }

    /**
     * The haze that lies on the land the frame draws, for the cloud's foot to go into it with the land
     * (caldera_cloud.fsh, footHaze): Distant Horizons' own far fog where it draws the far terrain; else the game's, which
     * ends all of its terrain. A shader pack fogs the land by itself and says nothing of how: only how far off the last of
     * it stands is told, and the shader reads the rest off the pack's picture (packLandFog), given to it below as
     * NearDepth; {@code LandFogEnd.x} -1 where that picture is not to be had.
     */
    private static void setLandFog(ShaderInstance shader, boolean shaderPack) {
        float[] far = com.jeladastudios.ftsgeology.compat.dh.DhDepth.farFog();
        float reach = far != null ? far[6] : FOG[4] > 0 && !shaderPack ? FOG[4]
                : Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f;
        if (shaderPack) {
            shader.safeGetUniform("LandFog").set(0f, units(reach), 0f, 0f);
            shader.safeGetUniform("LandFogEnd").set(1f, 0f, units(reach));
        } else if (far != null) {
            shader.safeGetUniform("LandFog").set(units(far[0]), units(far[1]), far[2], far[3]);
            shader.safeGetUniform("LandFogEnd").set(far[4], far[5], units(reach));
        } else {
            shader.safeGetUniform("LandFog").set(units(FOG[3]), units(Math.max(1, FOG[4] - FOG[3])), 0f, 1f);
            shader.safeGetUniform("LandFogEnd").set(1f, 0f, units(reach));
        }
    }

    /**
     * The light on the cloud, as the puffs take it too (EruptionLight): the sun's direction and colour, or the moon's at
     * night, the sky's light from all round, the weather's and the night's share for the fire's glow. Returns how much
     * it is day, 0 to 1.
     */
    private static float setLight(ShaderInstance shader, ClientLevel level, Vec3 eye, float partial) {
        EruptionLight.update(level, eye, partial);
        float[] d = EruptionLight.SUN_DIR, s = EruptionLight.SUN, k = EruptionLight.SKY;
        shader.safeGetUniform("SunDir").set(d[0], d[1], d[2]);
        shader.safeGetUniform("SunColor").set(s[0], s[1], s[2]);
        shader.safeGetUniform("SkyColor").set(k[0], k[1], k[2]);
        shader.safeGetUniform("LightState").set(EruptionLight.nightness, EruptionLight.overcast);
        return EruptionLight.day;
    }

    /**
     * The noise cubes on the graphics card (ClientCloudNoise): asked for here too, in haste, should nothing have asked
     * before (the cloud of a small volcano's eruption seen from far off), and drawn from once they are all there.
     */
    private static boolean noiseReady() {
        if (ClientCloudNoise.ready()) return true;
        ClientCloudNoise.hurry();
        return false;
    }

    /**
     * The cloud's shader and its blit drawn once each into a single pixel, the frame after the noise is on the card
     * and before the cloud is first drawn: a driver may finish making a long shader only when it is first used, and
     * the first frame of ash took some tens of milliseconds more than the next (round 309). Nothing of it is seen:
     * the cloud's own picture is cleared before it is drawn, and the blit goes into a pixel of its own.
     */
    private static void warm() {
        ShaderInstance shader = CalderaCloudShader.shader();
        ShaderInstance blit = CalderaCloudShader.blit();
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (shader == null || blit == null || main.getColorTextureId() <= 0) {
            ClientCloudNoise.warmed();
            return;
        }
        int framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, VIEWPORT);
        TextureTarget pixel = null;
        // Any 2D texture for the samplers it reads: the frame's colour, never the target drawn into.
        int any = main.getColorTextureId();
        try {
            ensureHalf(main, quality());
            for (String name : WARM_SAMPLERS) shader.setSampler(name, any);
            shader.safeGetUniform("Opacity").set(0f);
            shader.safeGetUniform("HalfSize").set(1f, 1f);
            half.bindWrite(false);
            GlStateManager._viewport(0, 0, 1, 1);
            bindNoise(shader);
            try {
                for (int pass : WARM_PASSES) {
                    shader.safeGetUniform("Pass").set(pass);
                    quad(shader, pass == 3);
                }
            } finally {
                unbindNoise();
            }
            pixel = new TextureTarget(1, 1, false, Minecraft.ON_OSX);
            blit.setSampler("Cloud", half.getColorTextureId());
            blit.setSampler("SceneDepth", any);
            blit.setSampler("DhDepth", any);
            blit.safeGetUniform("HalfSize").set(1f, 1f);
            blit.safeGetUniform("DepthAware").set(0);
            blit.safeGetUniform("Sharp").set(1);
            pixel.bindWrite(true);
            quad(blit, true);
        } finally {
            // The samplers left unset again, as a real draw finds them: it sets each it reads.
            for (String name : WARM_SAMPLERS) shader.setSampler(name, null);
            blit.setSampler("SceneDepth", null);
            blit.setSampler("DhDepth", null);
            if (pixel != null) pixel.destroyBuffers();
            GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GlStateManager._viewport(VIEWPORT[0], VIEWPORT[1], VIEWPORT[2], VIEWPORT[3]);
            ClientCloudNoise.warmed();
        }
    }

    /** The samplers of the cloud's shader set for the warm-up, and the passes it is drawn in: the sky's, the late, the light. */
    private static final String[] WARM_SAMPLERS = {"SceneDepth", "SurfaceMask", "CoarseMask", "DhDepth", "LastDepth",
            "NearDepth"};
    private static final int[] WARM_PASSES = {0, 1, 3};

    /** Copy before sampling so the draw never reads the depth attachment it is drawing into. */
    private static int snapshotDepth(RenderTarget main) {
        // The copy is a blit, which copies nothing unless both depth buffers are of one format: a mod that gives the
        // game's target a stencil (Forge's enableStencil) made it depth and stencil, the copy plain depth, and the copy
        // stayed as cleared. Under a shader pack that read as ground right in front of the eye everywhere and the whole
        // cloud was gone; without one as open sky, and hills hid nothing (round 260, the owner's pack).
        depthCopy = depthLike(depthCopy, main);
        depthCopy.copyDepthFrom(main);
        return depthCopy.getDepthTextureId();
    }

    /** A target whose depth the main target's can be copied into: this one, or a new one of its size and format. */
    private static TextureTarget depthLike(TextureTarget target, RenderTarget main) {
        if (target != null && target.width == main.width && target.height == main.height
                && target.isStencilEnabled() == main.isStencilEnabled()) return target;
        if (target != null) target.destroyBuffers();
        TextureTarget made = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        if (main.isStencilEnabled()) made.enableStencil();
        return made;
    }

    private static void releaseDepth() {
        if (keptSky != null) {
            keptSky.destroyBuffers();
            keptSky = null;
        }
        if (half != null) {
            half.destroyBuffers();
            half = null;
        }
        if (depthCopy != null) {
            depthCopy.destroyBuffers();
            depthCopy = null;
        }
        if (skyMask != null) {
            skyMask.destroyBuffers();
            skyMask = null;
        }
        if (opaqueDepth != null) {
            opaqueDepth.destroyBuffers();
            opaqueDepth = null;
        }
        if (beforeColour != null) {
            beforeColour.destroyBuffers();
            beforeColour = null;
        }
        if (sceneColour != null) {
            sceneColour.destroyBuffers();
            sceneColour = null;
        }
        skyDepthFrame = -1;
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
        int[] tops = new int[COARSE_SIZE * COARSE_SIZE];
        for (int r = 0; r < COARSE_SIZE; r++) {
            for (int c = 0; c < COARSE_SIZE; c++) {
                double h = ClientCalderaGround.heightAt(ox - half + (c + 0.5) * COARSE_CELL, oz - half + (r + 0.5) * COARSE_CELL);
                int top = Double.isNaN(h) ? 0 : Math.max(1, (int) Math.round(h) - floor);
                if (top > 0) lowest = Math.min(lowest, top);
                tops[r * COARSE_SIZE + c] = top;
            }
        }
        // Round a summit the server tells the highest ground of each height's own square, so that no current is buried
        // in a steep mountain: tens of blocks over the real flanks, and the current stood on them as on a wall. The
        // least of the heights round each takes that off the flanks again and leaves the summit nearly as high.
        if (!scene.profile().ringVents()) tops = leastRound(tops, COARSE_SIZE);
        for (int r = 0; r < COARSE_SIZE; r++) {
            for (int c = 0; c < COARSE_SIZE; c++) {
                int top = tops[r * COARSE_SIZE + c];
                image.setPixelRGBA(c, r, 0xFF000000 | (top >> 8 & 0xFF) << 8 | top & 0xFF);
            }
        }
        coarse.upload();
        lowestGround = lowest;
        coarseVersion = v;
        coarseSeed = seed;
    }

    /**
     * Each of a square of heights ({@code size} a side) lowered to the least of itself and its eight neighbours; 0 is
     * none known: it stays, and lowers nothing.
     */
    static int[] leastRound(int[] tops, int size) {
        int[] out = new int[tops.length];
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                int least = tops[r * size + c];
                for (int j = Math.max(0, r - 1); j <= Math.min(size - 1, r + 1) && least > 0; j++) {
                    for (int i = Math.max(0, c - 1); i <= Math.min(size - 1, c + 1); i++) {
                        int t = tops[j * size + i];
                        if (t > 0) least = Math.min(least, t);
                    }
                }
                out[r * size + c] = least;
            }
        }
        return out;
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

    /** The uniforms of the ring's vents, the age's seconds after the scene's start. */
    private static final String[] VENT_UNIFORMS = new String[CalderaScene.RING_MOST];
    private static final float[] VENT_AGES = new float[CalderaScene.RING_MOST];
    private static final int[] NO_VENTS = new int[0];

    static {
        for (int i = 0; i < VENT_UNIFORMS.length; i++) VENT_UNIFORMS[i] = "Vent" + i;
    }

    /**
     * The ring's vents for the shader (CalderaScene.ring), in the order they open: each one's place, its column's top
     * and foot by how long it has been open, and how long that is; how many are open (OpenVents, where the shader's
     * loops over them stop); the ring's columns' widening at its climax. None open in an eruption with no ring of
     * vents (a Plinian one's). And which of them are the later ones between the first four (FillMask), and the band
     * they stand in (RingSpan: their least and greatest distance from the middle, the tallest top, the widest foot),
     * so the shader leaves them out of its sums away from it.
     */
    private static void setRing(ShaderInstance shader, CalderaPreviewPacket scene, boolean ringVents, double age) {
        CalderaScene.Ring ring = ringVents ? CalderaScene.ring(scene.seed(), scene.ringScale(), scene.turn()) : null;
        int[] order = ring == null ? NO_VENTS : ring.order();
        // How many of them are drawn by the quality: all from HIGH up, the first four alone at MEDIUM and LOW
        // (CalderaScene.drawn). At MEDIUM every other one between the first four cost half as much again as the
        // first four at the ring's climax (round 341); MEDIUM is the default, and kept its old cost.
        int share = switch (ClientConfig.ERUPTION_CLOUD_QUALITY.get()) {
            case HIGH, ULTRA -> 2;
            default -> 0;
        };
        int open = 0;
        int fills = 0;
        float least = Float.MAX_VALUE, most = 0, tallest = 0, widest = 0;
        for (int k = 0; k < order.length && open < VENT_UNIFORMS.length; k++) {
            double since = age - ring.opens()[order[k]];
            if (since <= 0) break;
            if (!CalderaScene.drawn(ring, order[k], share)) continue;
            boolean first = CalderaScene.isFirst(ring, order[k]);
            double[] v = ring.at()[order[k]];
            float top = (float) CalderaScene.ventTop(since, first);
            float foot = (float) CalderaScene.ventFoot(since, first);
            shader.safeGetUniform(VENT_UNIFORMS[open]).set(units(v[0]), units(v[1]), top, foot);
            float out = units(Math.hypot(v[0], v[1]));
            least = Math.min(least, out);
            most = Math.max(most, out);
            tallest = Math.max(tallest, top);
            widest = Math.max(widest, foot);
            if (!first) fills |= 1 << open;
            VENT_AGES[open++] = (float) since;
        }
        if (open == 0) least = 0;
        shader.safeGetUniform("FillMask").set(fills);
        shader.safeGetUniform("RingSpan").set(least, most, tallest, widest);
        for (int i = open; i < VENT_UNIFORMS.length; i++) {
            shader.safeGetUniform(VENT_UNIFORMS[i]).set(0f, 0f, 0f, 0f);
            VENT_AGES[i] = -1.0e6f;
        }
        shader.safeGetUniform("VentAgeA").set(VENT_AGES[0], VENT_AGES[1], VENT_AGES[2], VENT_AGES[3]);
        shader.safeGetUniform("VentAgeB").set(VENT_AGES[4], VENT_AGES[5], VENT_AGES[6], VENT_AGES[7]);
        shader.safeGetUniform("VentAgeC").set(VENT_AGES[8], VENT_AGES[9], VENT_AGES[10], VENT_AGES[11]);
        shader.safeGetUniform("OpenVents").set(open);
        shader.safeGetUniform("RingWide").set(ring == null ? 1f
                : (float) (1 + CalderaScene.CLIMAX_WIDEN * CalderaScene.climax(ring, age)));
    }

    private static float units(double blocks) {
        return (float) (blocks / unitBlocks);
    }

    /**
     * The ash is marched at a share of the screen's width and height (two fifths of each, a sixth of the pixels, at
     * MEDIUM) into its own target, colour already multiplied by opacity; then laid over the scene, smoothed back up.
     */
    private static void drawHalf(ShaderInstance shader, RenderTarget main, Quality quality) {
        ensureHalf(main, quality);
        int w = half.width, h = half.height;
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
     * The ash's own picture at the size this frame wants: the quality's share of the screen, and never wider than its
     * most pixels (on a large screen the cost would grow with it), times the budget's scale (CloudBudget).
     */
    private static void ensureHalf(RenderTarget main, Quality quality) {
        // MEDIUM's old half of the screen, for pictures of the old beside the new (AshDebug 1048576).
        double share = quality == MEDIUM && AshDebug.off(OLD_SIZE) ? 0.5 : quality.share();
        double scale = Math.min(share, quality.maxWidth() / (double) main.width) * CloudBudget.scale();
        int w = Math.max(1, (int) Math.round(main.width * scale)), h = Math.max(1, (int) Math.round(main.height * scale));
        if (half == null || half.width != w || half.height != h) {
            if (half != null) half.destroyBuffers();
            half = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            halfFloat(half);
            half.setFilterMode(GL11.GL_LINEAR);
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
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, ClientCloudNoise.noise());
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + DETAIL_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, ClientCloudNoise.detail());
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
        BlastVoice.blast(loud);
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
}
