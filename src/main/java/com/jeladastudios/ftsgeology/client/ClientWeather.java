// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.LocalWeatherPacket;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The player's own weather on the client: what the server says of the storm over them, eased in and out a tick at a
 * time (see {@link LocalWeather}), which the sky, the rain and the shaders then read; and how the rain looks where they
 * stand: water dripping from leaves and from the edges of roofs while it rains and for a minute or two after, and a
 * downpour closing the view in a little.
 *
 * <p>The rain and the wind are not heard from here. Where the weather is the server's, vanilla's own rain sound plays
 * from where the rain lands (see {@link SkyEffects#tickRain}); the sound of rain and wind on what they fall on and blow
 * through is the Feel the Nature addon's, which reads this weather.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientWeather {

    private ClientWeather() {}

    /** How wet the world round the player still is: the rain, and after it a while of dripping. */
    private static float wet;
    /** How open to the sky the player stands, 0 indoors to 1 in the open, worked out every half second. */
    private static float open = 1f;

    public static void set(LocalWeatherPacket p) {
        LocalWeather.set(p);
    }

    /**
     * How hard it rains where the player is, 0 to 1: the storm's rain where the server tells it, else vanilla's one
     * weather (a light rain, a heavy one in a thunderstorm).
     */
    public static float intensity(ClientLevel level) {
        if (LocalWeather.active()) return LocalWeather.rain(1f);
        float rain = level.getRainLevel(1f);
        return rain * (level.getThunderLevel(1f) > 0.5f ? 1f : 0.45f);
    }

    /**
     * The rain a shader pack is told, from the rain where the player stands: vanilla's one weather tells a pack 1 for any
     * rain at all, and a pack draws its overcast, its darkness and its wet ground from that. Told how hard the rain is, a
     * steady rain of a half was half a sky of cloud. Full from a fifth of the heaviest rain, less only at a shower's edge.
     */
    public static float shaderRain(float told) {
        if (!LocalWeather.active() || !com.jeladastudios.ftsgeology.config.ClientConfig.SHADER_OVERCAST.get()) return told;
        return smooth((told - 0.01f) / 0.19f);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        // Under, in or over the storm's cloud: the rain reaching the player, and so the sky and the drops.
        if (level != null && player != null && LocalWeather.active()) {
            LocalWeather.overhead(ClientSky.overhead(level, player.getX(), player.getEyeY(), player.getZ()));
        }
        LocalWeather.tick();
        if (level == null || player == null) return;
        if (mc.isPaused()) return;
        LocalWeather.quietTick();
        overcastTick(level, player);
        if (CloudDebug.ON) CloudDebug.tick(level, player);
        CloudRenderer.local(player.getX(), player.getZ(), LocalWeather.active() ? LocalWeather.storm(1f) : 0f);
        float rain = intensity(level);
        BlockPos at = player.blockPosition();
        Biome.Precipitation fall = level.getBiome(at).value().getPrecipitationAt(at);
        if (fall != Biome.Precipitation.RAIN || !level.dimensionType().hasSkyLight()) rain = 0;
        wet = Math.max(wet * 0.9995f, rain);
        ClientRiverMud.tick(player, rain);
        ClientGroundSteam.tick(player, rain);
        if (level.getGameTime() % 10 == 0) open = openness(level, player);
        drips(level, player);
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    // === The sky and the fog under the deck =======================================

    /**
     * How far the sky's and the fog's colour are drawn towards the deck's own grey, eased, and how dark the deck over the
     * player is (see {@link Overcast}). Worked out once a tick; read each frame.
     */
    private static float overcast, oOvercast, deckDark, oDeckDark;
    private static final float[] SKY = new float[4], DECK = new float[2];

    /**
     * The deck over the player as it is drawn there: only where this mod's clouds are drawn, without a shader pack (a
     * pack draws its own sky and fog from the game's colours, which are left to it as they were), and not where a
     * caldera's ash fills the sky or under its veil, whose own colours win. Eased over some four seconds, as the deck
     * closes cell by cell.
     *
     * <p>Not at all in a world with no cloud deck (the Nether, the End): the weather told in the overworld is kept a
     * while after the last word of it, and would grey the fog of the world gone to. And not while this mod's clouds are
     * not drawn ({@link CloudRenderer#drawnLately}): the grey would be that of a deck nowhere on the screen. Under
     * Distant Horizons they are drawn from the mod's own pass though it switches the Clouds option off (CloudPass), and
     * the grey follows them there.</p>
     */
    private static void overcastTick(ClientLevel level, LocalPlayer player) {
        oOvercast = overcast;
        oDeckDark = deckDark;
        if (ShaderWater.packInUse()) {
            overcast = oOvercast = 0f;
            return;
        }
        if (Float.isNaN(level.effects().getCloudHeight())) {
            overcast = oOvercast = deckDark = oDeckDark = 0f;
            return;
        }
        float want = 0f, dark = deckDark;
        if (LocalWeather.active() && ClientSky.ready() && com.jeladastudios.ftsgeology.config.ClientConfig.STORM_CLOUDS.get()
                && CloudRenderer.drawnLately()
                && !ClientAshSky.hidesClouds(1f)) {
            ClientSky.sample(player.getX(), player.getZ(), level.getGameTime(), SKY);
            Overcast.deck(SKY[0], SKY[1], LocalWeather.storm(1f), DECK);
            want = Overcast.weight(DECK[0], LocalWeather.overheadNow(1f), CloudRenderer.farDrawnLately())
                    * (1f - Mth.clamp(ClientAshSky.darkness(1f) * 2f, 0f, 1f));
            dark = DECK[1];
        }
        overcast += Mth.clamp(want - overcast, -0.01f, 0.01f);
        deckDark += Mth.clamp(dark - deckDark, -0.01f, 0.01f);
    }

    /** How far the sky's and the fog's colour go towards the deck's this frame, 0 under a fair sky. */
    private static float overcast(float partial) {
        return Mth.lerp(partial, oOvercast, overcast);
    }

    /**
     * The deck's own grey this frame: the game's colour for the clouds (dark at night, warm at sunrise and sunset, ashed
     * under ash), shaded as a rain deck's underside is drawn.
     */
    private static Vec3 deckColour(ClientLevel level, float partial) {
        Vec3 c = level.getCloudColor(partial);
        float s = Overcast.deckShade(Mth.lerp(partial, oDeckDark, deckDark));
        return new Vec3(c.x * s, c.y * s, c.z * s);
    }

    /**
     * The sky's colour under the weather's deck (ClientLevelAshSkyMixin, before the ash's own): drawn towards the deck's
     * grey by as much as the deck is shut over the player, so that from the ground its far edge goes into a sky of nearly
     * its own colour, where vanilla greyed it only by the rain at the player's place and left a band of fair-weather blue
     * under its rim. Blended, not replaced: night stays night and a lightning flash still lights the sky.
     */
    public static Vec3 overcastSky(ClientLevel level, Vec3 sky, float partial) {
        float k = overcast(partial);
        if (k <= 0.001f) return sky;
        int flash = level.getSkyFlashTime();
        if (flash > 0) k *= 1f - 0.6f * Mth.clamp(flash - partial, 0f, 1f);
        Vec3 d = deckColour(level, partial);
        return new Vec3(Overcast.blend((float) sky.x, (float) d.x, k), Overcast.blend((float) sky.y, (float) d.y, k),
                Overcast.blend((float) sky.z, (float) d.z, k));
    }

    /** How much of the sky the player is under: a three by three spread round the head, open where the sky is seen. */
    private static float openness(ClientLevel level, LocalPlayer player) {
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        int seen = 0;
        for (int dx = -3; dx <= 3; dx += 3) {
            for (int dz = -3; dz <= 3; dz += 3) {
                if (level.canSeeSky(eye.offset(dx, 0, dz))) seen++;
            }
        }
        return seen / 9f;
    }

    // === Drips and the downpour's haze ============================================

    /**
     * Water dripping from leaves, and from the edges of roofs and ledges open to the rain, round the player: as the
     * rain falls, and fewer and fewer for a minute or two after it stops.
     */
    private static void drips(ClientLevel level, LocalPlayer player) {
        if (wet < 0.02f) return;
        RandomSource rnd = level.random;
        int tries = (int) (wet * 24);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tries; i++) {
            int x = player.getBlockX() + rnd.nextInt(21) - 10, y = player.getBlockY() + rnd.nextInt(12) - 3,
                    z = player.getBlockZ() + rnd.nextInt(21) - 10;
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            if (!level.getBlockState(m.set(x, y - 1, z)).isAir()) continue;
            boolean leaves = s.is(BlockTags.LEAVES);
            // A roof's or a ledge's edge: rained on from above, open on a side for the water to run off.
            boolean edge = !leaves && s.isCollisionShapeFullBlock(level, m.set(x, y, z)) && level.canSeeSky(m.set(x, y + 1, z))
                    && (level.getBlockState(m.set(x + 1, y, z)).isAir() || level.getBlockState(m.set(x - 1, y, z)).isAir()
                    || level.getBlockState(m.set(x, y, z + 1)).isAir() || level.getBlockState(m.set(x, y, z - 1)).isAir());
            if (!leaves && !edge) continue;
            if (leaves && !level.canSeeSky(m.set(x, y + 1, z)) && rnd.nextInt(3) != 0) continue;
            level.addParticle(ParticleTypes.DRIPPING_WATER, x + rnd.nextDouble(), y - 0.05, z + rnd.nextDouble(), 0, 0, 0);
        }
    }

    /**
     * The ground fog round the camera, 0 to 1: the server's fog where the player stands, lying in the lowest dozen-odd
     * blocks over the ground under the camera, thinning above that; none indoors.
     */
    private static float groundFog(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.world.phys.Vec3 cam) {
        float f = LocalWeather.fog();
        if (f <= 0f || open < 0.3f) return 0f;
        int g = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, Mth.floor(cam.x), Mth.floor(cam.z));
        double above = cam.y - g;
        return f * Mth.clamp((float) (1.0 - (above - 12.0) / 10.0), 0f, 1f);
    }

    /**
     * A downpour closes the view in: at the heaviest rain, by about a third, outdoors. Inside a cloud, on a mountain or
     * flying, the mist closes it to some twenty blocks; a ground fog to under thirty.
     */
    // Seen though another of the mod's fogs has cancelled it (each asks for its own share of the game's fog, FogBase),
    // so none hides the rest.
    @SubscribeEvent(receiveCanceled = true)
    public static void onFog(ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || event.getType() != FogType.NONE || mc.player == null) return;
        var cam = event.getCamera().getPosition();
        float mist = ClientSky.inCloud(mc.level, cam.x, cam.y, cam.z);
        float ground = groundFog(mc.level, cam);
        float h = open < 0.3f ? 0f : smooth((intensity(mc.level) - 0.5f) / 0.5f);
        if (h <= 0 && mist <= 0 && ground <= 0) return;
        // The downpour's share of the game's own fog (with the ash's, the nearer wins; they no longer multiply).
        if (h > 0) FogBase.closeTo(event, 1f - 0.35f * h);
        float far = event.getFarPlaneDistance(), near = event.getNearPlaneDistance();
        if (ground > 0) {
            far = Mth.lerp(ground, far, Math.min(far, 28f));
            near = Mth.lerp(ground, near, 0f);
        }
        if (mist > 0) {
            far = Mth.lerp(mist, far, Math.min(far, 20f));
            near = Mth.lerp(mist, near, 0f);
        }
        event.setFarPlaneDistance(far);
        event.setNearPlaneDistance(near);
        event.setCanceled(true);
    }

    /**
     * Under the deck the far view goes into its grey as the sky does ({@link #overcastSky}), outside water and lava.
     *
     * <p>Before the ash's and the eruptions' own fog colours, which win, as in the sky: listeners of one priority are
     * called in no order that can be counted on. And not where the game has already taken the fog to black, which this
     * would undo: under blindness or the warden's darkness, deep by the void, or while a boss darkens the world.</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onFogOvercast(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !LocalWeather.active()) return;
        float partial = (float) event.getPartialTick();
        float k = overcast(partial);
        if (k <= 0.001f || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        if (event.getCamera().getEntity() instanceof net.minecraft.world.entity.LivingEntity living
                && (living.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
                    || living.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS))) return;
        if ((event.getCamera().getPosition().y - mc.level.getMinBuildHeight())
                * mc.level.getLevelData().getClearColorScale() < 1) return;
        if (mc.gameRenderer.getDarkenWorldAmount(partial) > 0f) return;
        Vec3 d = deckColour(mc.level, partial);
        event.setRed(Overcast.blend(event.getRed(), (float) d.x, k));
        event.setGreen(Overcast.blend(event.getGreen(), (float) d.y, k));
        event.setBlue(Overcast.blend(event.getBlue(), (float) d.z, k));
    }

    /**
     * A downpour greys the far view: the fog's colour drawn towards a rain-grey, by up to a third, outdoors. A cloud's mist
     * is a pale grey, lit by the day.
     */
    @SubscribeEvent
    public static void onFogColour(ViewportEvent.ComputeFogColor event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !LocalWeather.active()) return;
        // Under water, in lava or in powder snow the fog is that one's own.
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;
        var cam = event.getCamera().getPosition();
        float mist = Math.max(ClientSky.inCloud(mc.level, cam.x, cam.y, cam.z), 0.85f * groundFog(mc.level, cam));
        if (mist > 0) {
            float day = Mth.clamp(Mth.cos(mc.level.getTimeOfDay((float) event.getPartialTick()) * Mth.TWO_PI) * 2f + 0.5f, 0.1f, 1f);
            float pale = 0.78f * day;
            event.setRed(Mth.lerp(mist, event.getRed(), pale));
            event.setGreen(Mth.lerp(mist, event.getGreen(), pale));
            event.setBlue(Mth.lerp(mist, event.getBlue(), pale * 1.03f));
        }
        if (open < 0.3f) return;
        float h = smooth((intensity(mc.level) - 0.4f) / 0.6f) * 0.33f;
        if (h <= 0) return;
        float grey = (event.getRed() * 0.3f + event.getGreen() * 0.59f + event.getBlue() * 0.11f) * 0.85f;
        event.setRed(Mth.lerp(h, event.getRed(), grey));
        event.setGreen(Mth.lerp(h, event.getGreen(), grey));
        event.setBlue(Mth.lerp(h, event.getBlue(), grey * 1.05f));
    }

    /** The belt biomes of this world's registry, for the season's snow line (SeasonLine) on the client's side. */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (event.getPlayer() != null) com.jeladastudios.ftsgeology.worldgen.SeasonLine.bind(event.getPlayer().level().registryAccess());
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        forgetWeather();
        ClientRiverMud.reset();
        ClientGroundSteam.reset();
        wet = 0;
    }

    /** The weather of the level being left; the next one's is told as it comes, and taken at once. */
    static void forgetWeather() {
        LocalWeather.reset();
        overcast = oOvercast = deckDark = oDeckDark = 0f;
    }
}
