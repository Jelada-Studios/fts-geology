package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.api.ThunderHeardEvent;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The one voice of the mod's thunder: an eruption column's strokes (the great scene's and the small eruptions') and the
 * storm clouds' flashes all come here with the place the stroke fell, and are heard by how far off that was
 * ({@link ThunderModel}).
 *
 * <p>Each of the three had played the game's one thunder sound its own way. The great column's was the same at any
 * distance to the ear: measured to the vent along the ground and not to the stroke kilometres up, in the middle of
 * the head with no side, and made while its cloud was drawn, so that a cloud not drawn was silent. The small
 * eruptions' was put at the stroke itself with a reach to match, which the game plays at full loudness or not at
 * all, and held back by the game's own rule, forty blocks a second.</p>
 *
 * <p>Here a stroke is put in a queue with the time its sound takes to come, 343 blocks a second. When it is due it
 * is worked out for the listener as they stand then: which sounds, how loud, how low. Each sound is played a dozen
 * blocks from the eye towards the stroke and keeps that side while the player walks, so it is heard from where the
 * stroke fell, the subtitle points to it, and Sound Physics Remastered muffles it for a listener indoors. Without
 * that mod a listener shut away from the sky hears it duller here.</p>
 *
 * <p>Not more than a few peals sound at once: a column strikes every second or two and each recording lasts seven
 * seconds and more, which played all together made one steady drone.</p>
 *
 * <p>With PMWeather installed a peal is one of PMWeather's own thunder recordings in place of this mod's sounds,
 * picked by the stroke's distance and kind (PmWeatherMath.thunderSound); the queue, the travel time, the loudness
 * and the side it comes from stay as here. Its sounds are found by their ids only: if one is not there, the peal is
 * this mod's.</p>
 *
 * <p>Client only. Every peal that starts posts {@link ThunderHeardEvent}.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ThunderVoice {

    private ThunderVoice() {}

    /**
     * Another player of thunder that may take a stroke over (a weather mod's own thunder, bound by a compat class).
     * Not part of the mod's API.
     */
    @FunctionalInterface
    public interface ThunderSink {
        /**
         * A stroke has fallen.
         *
         * @param x          where it fell, in the world
         * @param strength   how strong, 0 to 1
         * @param strong     one of the strong strokes, which are never left out
         * @param distance   slant distance from the listener's eye, blocks
         * @param delayTicks how long its sound takes to come
         * @return true if this one plays its thunder; false to leave it to {@link ThunderVoice}
         */
        boolean strike(double x, double y, double z, float strength, boolean strong, double distance, int delayTicks);
    }

    /** The one that takes strokes over, or null: set by a compat class, never from the mod's API. */
    static ThunderSink external;

    /** How far from the eye, towards the stroke, a peal is played, blocks. */
    static final double PROXY = 12;
    /**
     * How far the thunder sounds carry ({@code attenuation_distance} in {@code sounds.json}): the game fades a sound
     * evenly to nothing over it, so one played {@link #PROXY} blocks off has lost a tenth, which is given back.
     */
    static final double CARRY = 128;
    private static final float PROXY_GAIN = (float) (CARRY / (CARRY - PROXY));
    /** At most this many peals sounding at once, this many ticks between two starting, and this many waiting. */
    static final int MOST_SOUNDING = 4, START_GAP = 8, MOST_WAITING = 24;
    /** How long a peal that cannot start yet is kept waiting, ticks; after it, it is let go. */
    static final int PATIENCE = 20;
    /** Seconds a thunder recording lasts at its own pitch: longer the lower it is played. */
    private static final double PEAL_SECONDS = 8;
    /** A peal that makes way for a louder one goes out over this many ticks. */
    private static final int FADE_TICKS = 10;
    /** The tail of another mod's long recording goes out over this many ticks once its counted time is up. */
    private static final int TAIL_TICKS = 60;
    /** Shut away from the sky, without a mod that muffles sound: this much of the loudness and of the pitch. */
    private static final float INDOOR_VOLUME = 0.45f, INDOOR_PITCH = 0.9f;
    private static final String SOUND_PHYSICS = "sound_physics_remastered";

    /** A stroke whose thunder is on its way. {@code silent}: played by {@link #external}, only told of here. */
    private static final class Pending {
        final double x, y, z, distance, reach;
        final float strength;
        final boolean strong, silent;
        final int delay;
        final long due;

        Pending(double x, double y, double z, double distance, double reach, float strength, boolean strong,
                boolean silent, int delay, long due) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.distance = distance;
            this.reach = reach;
            this.strength = strength;
            this.strong = strong;
            this.silent = silent;
            this.delay = delay;
            this.due = due;
        }
    }

    /** A sound of a peal that starts a little after its first. */
    private record Later(long due, ThunderModel.Layer layer, double dx, double dy, double dz, Sounding peal) {}

    /** A peal being heard: until when, how loud, and its sounds. */
    private static final class Sounding {
        final long end;
        final float volume;
        final List<Proxy> sounds = new ArrayList<>(3);
        boolean fading;
        /** Another mod's recording, longer than it is counted for: faded out when its time is up. */
        boolean theirs;

        Sounding(long end, float volume) {
            this.end = end;
            this.volume = volume;
        }
    }

    private static final List<Pending> WAITING = new ArrayList<>();
    private static final List<Later> LATER = new ArrayList<>();
    private static final List<Sounding> SOUNDING = new ArrayList<>();
    private static final Random RANDOM = new Random();
    /** The voice's own clock: the game's ticks while it is not paused. */
    private static long clock;
    private static long lastStart = Long.MIN_VALUE / 2;
    private static ClientLevel heardIn;
    private static Boolean soundPhysics;

    /** {@link #strike(double, double, double, float, boolean, double)} with the model's full reach. */
    public static void strike(double x, double y, double z, float strength, boolean strong) {
        strike(x, y, z, strength, strong, ThunderModel.REACH);
    }

    /**
     * A stroke of lightning has fallen at a place in the world: its thunder comes when its sound has had the time.
     *
     * @param strength how strong, 0 to 1 ({@link ThunderModel#strength} for a column's stroke)
     * @param strong   one of the strong strokes: heard however far within reach, and the last to be left out
     * @param reach    how far this thunder carries, blocks
     */
    public static void strike(double x, double y, double z, float strength, boolean strong, double reach) {
        Vec3 eye = eye();
        if (eye == null) return;
        reach = Math.min(reach, ThunderModel.REACH);
        double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
        if (!(distance < reach) || strength <= 0f) return;
        int delay = ThunderModel.delay(distance);
        ThunderSink sink = external;
        boolean taken = false;
        if (sink != null) {
            try {
                taken = sink.strike(x, y, z, strength, strong, distance, delay);
            } catch (RuntimeException | LinkageError e) {
                // The other mod's side is broken: its thunder is ours again from here on.
                external = null;
            }
        }
        // Far off the faint strokes blend into one roll: only some of them are heard.
        if (!taken && RANDOM.nextFloat() >= ThunderModel.hearChance(distance, strong)) return;
        if (WAITING.size() >= MOST_WAITING && !makeRoom(strong)) return;
        WAITING.add(new Pending(x, y, z, distance, reach, strength, strong, taken, delay, clock + delay));
    }

    /** Room in a full queue: the oldest faint stroke goes; a strong one may push out the oldest of all. */
    private static boolean makeRoom(boolean strong) {
        for (int i = 0; i < WAITING.size(); i++) {
            if (!WAITING.get(i).strong && !WAITING.get(i).silent) {
                WAITING.remove(i);
                return true;
            }
        }
        if (!strong) return false;
        WAITING.remove(0);
        return true;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != heardIn) {
            // Another world or dimension: what was on its way belonged to the one left.
            clear();
            heardIn = level;
        }
        if (level == null || mc.isPaused()) return;
        clock++;
        SOUNDING.removeIf(s -> {
            if (s.end > clock) return false;
            if (s.theirs) for (Proxy sound : s.sounds) sound.fadeOut(TAIL_TICKS);
            return true;
        });
        Vec3 eye = eye();
        if (eye == null) return;
        // By their place in the lists, not an iterator: one who listens for the event may bring a stroke of its own.
        for (int i = 0; i < LATER.size(); ) {
            Later l = LATER.get(i);
            if (l.due() > clock) {
                i++;
                continue;
            }
            LATER.remove(i);
            if (!l.peal().fading) play(l.layer(), eye, l.dx(), l.dy(), l.dz(), l.peal());
        }
        for (int i = 0; i < WAITING.size(); ) {
            Pending p = WAITING.get(i);
            if (p.due > clock) {
                i++;
                continue;
            }
            float volume = ThunderModel.volume(p.distance, p.strength, p.reach);
            if (p.silent) {
                WAITING.remove(i);
                NeoForge.EVENT_BUS.post(new ThunderHeardEvent(p.x, p.y, p.z, p.delay, volume));
                continue;
            }
            boolean lastChance = clock - p.due >= PATIENCE;
            // Too soon after the last one: it waits its turn, but not for long.
            if (clock - lastStart < START_GAP) {
                if (lastChance) WAITING.remove(i);
                else i++;
                continue;
            }
            if (SOUNDING.size() >= MOST_SOUNDING) {
                Sounding quietest = quietest();
                // Fainter than all that is sounding: lost among them. Louder: it waits a moment for one to end, and
                // then the quietest makes way for it.
                if (quietest == null || volume <= quietest.volume) {
                    WAITING.remove(i);
                    continue;
                }
                if (!lastChance) {
                    i++;
                    continue;
                }
                fade(quietest);
            }
            WAITING.remove(i);
            start(level, p, eye);
        }
    }

    /** The quietest peal sounding that is not already going out. */
    private static Sounding quietest() {
        Sounding quietest = null;
        for (Sounding s : SOUNDING) {
            if (!s.fading && (quietest == null || s.volume < quietest.volume)) quietest = s;
        }
        return quietest;
    }

    private static void fade(Sounding peal) {
        peal.fading = true;
        for (Proxy sound : peal.sounds) sound.fadeOut();
        SOUNDING.remove(peal);
    }

    /** A peal starts: worked out for the listener as they stand now, its first sound played and the rest set to follow. */
    private static void start(ClientLevel level, Pending p, Vec3 eye) {
        List<ThunderModel.Layer> layers = ThunderModel.layers(p.distance, p.strength, p.reach, RANDOM);
        if (layers.isEmpty()) return;
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-3) {
            dx = 0;
            dy = 1;
            dz = 0;
        } else {
            dx /= len;
            dy /= len;
            dz /= len;
        }
        // Shut away from the sky: duller and without the crack, unless a mod is there to muffle it by the walls. By
        // the sky's light where the eye is, read once: under trees or at a window it is heard as in the open.
        boolean indoors = !soundPhysics() && level.dimensionType().hasSkyLight()
                && level.getBrightness(LightLayer.SKY, BlockPos.containing(eye)) == 0;
        float dull = indoors ? INDOOR_VOLUME : 1f, low = indoors ? INDOOR_PITCH : 1f;
        List<ThunderModel.Layer> played = new ArrayList<>(layers.size());
        // How long it sounds by its body, not its crack, which is over in three seconds.
        float heard = 0f, lowest = 2f;
        for (ThunderModel.Layer layer : layers) {
            if (indoors && layer.voice() == ThunderModel.Voice.CRACK) continue;
            float pitch = Math.max(0.5f, layer.pitch() * low);
            played.add(new ThunderModel.Layer(layer.voice(), layer.delay(), layer.volume() * dull, pitch));
            heard = Math.max(heard, layer.volume() * dull);
            if (layer.voice() != ThunderModel.Voice.CRACK) lowest = Math.min(lowest, pitch);
        }
        if (played.isEmpty()) return;
        SoundEvent theirs = pmWeatherSound(p.distance, p.strong);
        if (theirs != null) {
            // One recording of PMWeather's, made for this distance: played as it is, a little off its pitch.
            float pitch = low * (0.9f + 0.2f * RANDOM.nextFloat());
            double seconds = com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.thunderSeconds(
                    theirs.getLocation().getPath());
            Sounding peal = new Sounding(clock + Math.round(20 * seconds / pitch), heard);
            peal.theirs = true;
            SOUNDING.add(peal);
            lastStart = clock;
            Proxy sound = new Proxy(theirs, Math.min(1f, heard), pitch, eye, dx, dy, dz, false);
            peal.sounds.add(sound);
            Minecraft.getInstance().getSoundManager().play(sound);
            NeoForge.EVENT_BUS.post(new ThunderHeardEvent(p.x, p.y, p.z, p.delay, heard));
            return;
        }
        Sounding peal = new Sounding(clock + Math.round(20 * PEAL_SECONDS / lowest), heard);
        SOUNDING.add(peal);
        lastStart = clock;
        for (ThunderModel.Layer layer : played) {
            if (layer.delay() <= 0) play(layer, eye, dx, dy, dz, peal);
            else LATER.add(new Later(clock + layer.delay(), layer, dx, dy, dz, peal));
        }
        NeoForge.EVENT_BUS.post(new ThunderHeardEvent(p.x, p.y, p.z, p.delay, heard));
    }

    /** One sound of a peal played now, on the side the stroke fell as the peal started. */
    private static void play(ThunderModel.Layer layer, Vec3 eye, double dx, double dy, double dz, Sounding peal) {
        SoundEvent event = switch (layer.voice()) {
            case CRACK -> ModSounds.THUNDER_CRACK.get();
            case NEAR -> ModSounds.THUNDER_NEAR.get();
            case ROLL -> ModSounds.THUNDER_ROLL.get();
        };
        Proxy sound = new Proxy(event, Math.min(1f, layer.volume() * PROXY_GAIN), layer.pitch(), eye, dx, dy, dz, true);
        peal.sounds.add(sound);
        Minecraft.getInstance().getSoundManager().play(sound);
    }

    /**
     * PMWeather's thunder recording for a stroke, or null: PMWeather not installed, the setting off, or the sound not
     * registered under that name (its names have changed between versions), and then the peal is this mod's.
     */
    private static SoundEvent pmWeatherSound(double distance, boolean strong) {
        if (!com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.active()
                || !com.jeladastudios.ftsgeology.config.ClientConfig.PMWEATHER_THUNDER.get()) return null;
        // PMWeather has one far recording of a strong stroke and three of a common one: far off, where a column's
        // strokes mostly are, a strong one takes its own only every other time, or it would be the same sound over and over.
        boolean positive = strong && (distance < com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.THUNDER_NEAR
                || RANDOM.nextBoolean());
        String path = com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.thunderSound(distance, positive);
        return BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.fromNamespaceAndPath("pmweather", path))
                .orElse(null);
    }

    /** The listener's eye: the camera's place, or the player's own eye before the first frame is drawn. */
    private static Vec3 eye() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        var camera = mc.gameRenderer.getMainCamera();
        if (camera.isInitialized()) return camera.getPosition();
        return mc.player == null ? null : mc.player.getEyePosition();
    }

    /** Whether Sound Physics Remastered is there: it muffles a sound by what stands between, better than is done here. */
    private static boolean soundPhysics() {
        if (soundPhysics == null) soundPhysics = ModList.get().isLoaded(SOUND_PHYSICS);
        return soundPhysics;
    }

    /** All thunder on its way forgotten and all that sounds stopped: the world is left. */
    private static void clear() {
        WAITING.clear();
        LATER.clear();
        for (Sounding s : SOUNDING) for (Proxy sound : s.sounds) sound.halt();
        SOUNDING.clear();
        lastStart = Long.MIN_VALUE / 2;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        heardIn = null;
    }

    /**
     * PMWeather's own thunder told to this mod's listeners as this mod's is ({@link ThunderHeardEvent}), so an addon
     * that ducks its sounds under a peal does so under PMWeather's storms too. Known by the sound's id alone as the
     * game starts it (after the game's own delay by distance, where PMWeather asks for one): nothing of PMWeather's
     * is read, and a sound of another name is simply not told. Not this mod's own peals played in PMWeather's
     * recordings: those are told where they start.
     */
    @SubscribeEvent
    public static void onSound(net.neoforged.neoforge.client.event.sound.PlaySoundEvent event) {
        if (!com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.active()) return;
        SoundInstance sound = event.getOriginalSound();
        if (sound == null || sound instanceof Proxy) return;
        ResourceLocation id = sound.getLocation();
        if (!"pmweather".equals(id.getNamespace())
                || !com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.thunderPath(id.getPath())) return;
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double x = sound.getX(), y = sound.getY(), z = sound.getZ();
        double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
        NeoForge.EVENT_BUS.post(new ThunderHeardEvent(x, y, z,
                com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.gameSoundDelay(distance),
                com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherMath.thunderHeard(id.getPath())));
    }

    /**
     * One sound of a peal, kept {@link #PROXY} blocks from the eye on the stroke's side. From where the stroke fell
     * the game would play it at full loudness or not at all; from the eye itself it has no side.
     */
    private static final class Proxy extends AbstractTickableSoundInstance {
        private final double dx, dy, dz;
        private float fadeStep;

        /**
         * @param fades whether the game fades it over the sound's own reach (this mod's sounds, whose reach is known
         *              and made up for); another mod's sound is played at the loudness given, from the same side
         */
        Proxy(SoundEvent event, float volume, float pitch, Vec3 eye, double dx, double dy, double dz, boolean fades) {
            super(event, SoundSource.WEATHER, RandomSource.create());
            this.volume = volume;
            this.pitch = pitch;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.looping = false;
            this.delay = 0;
            this.relative = false;
            this.attenuation = fades ? SoundInstance.Attenuation.LINEAR : SoundInstance.Attenuation.NONE;
            place(eye);
        }

        private void place(Vec3 eye) {
            this.x = eye.x + dx * PROXY;
            this.y = eye.y + dy * PROXY;
            this.z = eye.z + dz * PROXY;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) {
                stop();
                return;
            }
            var camera = mc.gameRenderer.getMainCamera();
            if (camera.isInitialized()) place(camera.getPosition());
            if (fadeStep > 0f) {
                volume -= fadeStep;
                if (volume <= 0f) {
                    volume = 0f;
                    stop();
                }
            }
        }

        /** Goes out over half a second: a louder peal takes its place. */
        void fadeOut() {
            fadeOut(FADE_TICKS);
        }

        /** Goes out over this many ticks; one already going out keeps the pace it has. */
        void fadeOut(int ticks) {
            if (fadeStep <= 0f) fadeStep = Math.max(0.002f, volume / ticks);
        }

        void halt() {
            stop();
        }
    }
}
