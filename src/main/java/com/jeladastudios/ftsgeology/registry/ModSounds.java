package com.jeladastudios.ftsgeology.registry;
import net.neoforged.neoforge.registries.DeferredHolder;


import net.minecraft.core.registries.BuiltInRegistries;
import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The mod's own sounds.
 *
 * <h2>Mono, not stereo</h2>
 * Both files are converted to a single channel on purpose. Minecraft only applies distance
 * attenuation and panning to <b>mono</b> Ogg Vorbis; a stereo file plays at the same volume
 * wherever the listener is standing, which for a siren that is supposed to warn you about somewhere
 * else would be exactly wrong. This is the single most common mistake in modded audio and it is
 * invisible until someone walks away from the source and notices the sound is not fading.
 */
public final class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(BuiltInRegistries.SOUND_EVENT, GeysersMod.MODID);

    /** The seismograph's alert, sounded through the warning window before the ground moves. */
    public static final DeferredHolder<SoundEvent, SoundEvent> QUAKE_SIREN = register("quake_siren");

    /** The ground itself, while a rupture is being applied. */
    public static final DeferredHolder<SoundEvent, SoundEvent> QUAKE_RUMBLE = register("quake_rumble");

    // --- Geothermal sounds: vanilla stand-ins (sounds.json) until the owner's own recordings come -----------
    // Each is the mod's own event, so a file put under assets/fts_geology/sounds and named in sounds.json takes over
    // without a line of code changing.

    /** A fumarole's or steam vent's hiss, close to: steady, from near. */
    public static final DeferredHolder<SoundEvent, SoundEvent> FUMAROLE_HISS = register("fumarole_hiss");
    /** A mud pot's bubble bursting. */
    public static final DeferredHolder<SoundEvent, SoundEvent> MUD_POT_BUBBLE = register("mud_pot_bubble");
    /** A geyser's preplay: the bubbling and short bursts before it goes off. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GEYSER_PREPLAY = register("geyser_preplay");
    /** A geyser's water column, played at a lower pitch the bigger the geyser. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GEYSER_WATER = register("geyser_water");
    /** The steam phase after the water: a long thick roar, dying away. */
    public static final DeferredHolder<SoundEvent, SoundEvent> GEYSER_STEAM = register("geyser_steam");
    /** A big hot pool's quiet boil at its middle. */
    public static final DeferredHolder<SoundEvent, SoundEvent> POOL_BOIL = register("pool_boil");

    // --- The caldera preview: from HBM's Nuclear Tech (hbm_m, GPL-3), with its authors' leave; see CREDITS.md ------

    /** The pressure wave arriving: the mini-nuke's blast. */
    public static final DeferredHolder<SoundEvent, SoundEvent> CALDERA_BLAST = register("caldera_blast");
    /** Under it, the long deep roll of the big one. */
    public static final DeferredHolder<SoundEvent, SoundEvent> CALDERA_BLAST_DEEP = register("caldera_blast_deep");
    /** A volcanic bomb coming down. */
    public static final DeferredHolder<SoundEvent, SoundEvent> CALDERA_BOMB_WHISTLE = register("caldera_bomb_whistle");
    /** A bomb striking, close by and far off. */
    public static final DeferredHolder<SoundEvent, SoundEvent> CALDERA_BOMB_NEAR = register("caldera_bomb_near");
    public static final DeferredHolder<SoundEvent, SoundEvent> CALDERA_BOMB_FAR = register("caldera_bomb_far");

    // --- Thunder by distance (client/ThunderVoice): the game's own recordings, named in sounds.json ---------------
    // The mod's own events and not the game's thunder: each has its own set of files and carries 128 blocks, and a
    // mod that leaves the game's thunder alone (Sound Physics Remastered does by default) still muffles these indoors.

    /** The sharp crack of a stroke close by. */
    public static final DeferredHolder<SoundEvent, SoundEvent> THUNDER_CRACK = register("thunder_crack");
    /** The body of a near peal: crisp. */
    public static final DeferredHolder<SoundEvent, SoundEvent> THUNDER_NEAR = register("thunder_near");
    /** A roll, from the middle distance and beyond: played lower the farther. */
    public static final DeferredHolder<SoundEvent, SoundEvent> THUNDER_ROLL = register("thunder_roll");

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name,
                () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, name)));
    }

    private ModSounds() {}
}
