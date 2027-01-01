// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The mod's own particles.
 *
 * <h2>Why vanilla's were not enough, having been enough for thirty rounds</h2>
 * Almost everything here has been drawn with campfire smoke, and for smoke that is the right answer:
 * a fumarole really does breathe a thin grey wisp, and borrowing the vanilla particle kept the mod
 * consistent with the game around it. But three effects were being drawn with a particle that means
 * something else entirely, and each of them is a headline feature:
 *
 * <ul>
 *   <li>a geyser blowing a column of water forty blocks up was a few round smoke puffs rising
 *       gently, which is the opposite of pressure;</li>
 *   <li>a mud pot - thick, hot, slow - was vanilla bubble pop, which is the sound of a fish tank;</li>
 *   <li>sulfurous ground had white smoke, when the whole point of it is that it is yellow and
 *       stays low.</li>
 * </ul>
 *
 * <p>These three are the cases where the vanilla vocabulary has no word for what is happening, so
 * the mod supplies one. Everything else keeps borrowing.</p>
 */
public final class ModParticles {

    private ModParticles() {}

    public static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, GeysersMod.MODID);

    /** Water atomised by pressure: fires upward hard, slows, and spreads into fog at the top. */
    public static final RegistryObject<SimpleParticleType> GEYSER_MIST =
            PARTICLES.register("geyser_mist", () -> new SimpleParticleType(false));

    /** A puff of steam where lava runs into water: vanilla's campfire smoke drawn white, on the wind (round 407). */
    public static final RegistryObject<SimpleParticleType> LAVA_STEAM =
            PARTICLES.register("lava_steam", () -> new SimpleParticleType(true));

    /** A gobbet of hot mud: heavy, arcing, and gone as soon as it lands. */
    public static final RegistryObject<SimpleParticleType> MUD_BLOB =
            PARTICLES.register("mud_blob", () -> new SimpleParticleType(false));

    /** Sulfurous vapour, denser than air: creeps along the ground rather than rising. */
    public static final RegistryObject<SimpleParticleType> SULFUR_HAZE =
            PARTICLES.register("sulfur_haze", () -> new SimpleParticleType(false));

    // The volcano's smoke joined these once the whole eruption column moved to the client: black
    // throat smoke lit by the lava, and pale ash high up, are two more things vanilla has no word for.

    /** Black eruption smoke, glowing for its first moments. Also the throat while it rumbles. */
    public static final RegistryObject<SimpleParticleType> VOLCANIC_SMOKE =
            PARTICLES.register("volcanic_smoke", () -> new SimpleParticleType(false));

    /** The pale, slow cloud high in the column. */
    public static final RegistryObject<SimpleParticleType> ASH_CLOUD =
            PARTICLES.register("ash_cloud", () -> new SimpleParticleType(false));

    /** Ash falling through the air downwind. */
    public static final RegistryObject<SimpleParticleType> ASH_FLAKE =
            PARTICLES.register("ash_flake", () -> new SimpleParticleType(false));

    /** Black smoke out of a flank chimney while the mountain erupts. */
    public static final RegistryObject<SimpleParticleType> VENT_SMOKE =
            PARTICLES.register("vent_smoke", () -> new SimpleParticleType(false));

    /** The huge, slow cloud spreading off the top of an explosive column; also the column itself from far off. */
    public static final RegistryObject<SimpleParticleType> VOLCANIC_PLUME =
            PARTICLES.register("volcanic_plume", () -> new SimpleParticleType(false));

    /** A gobbet of lava thrown up out of the crater, cooling as it flies. */
    public static final RegistryObject<SimpleParticleType> LAVA_SPATTER =
            PARTICLES.register("lava_spatter", () -> new SimpleParticleType(false));

    /** A small drop of a lava fountain, an eruption's or a lava flow's (round 385). */
    public static final RegistryObject<SimpleParticleType> LAVA_DROPLET =
            PARTICLES.register("lava_droplet", () -> new SimpleParticleType(false));

    /** One point of a lightning stroke in an eruption column. */
    public static final RegistryObject<SimpleParticleType> COLUMN_BOLT =
            PARTICLES.register("column_bolt", () -> new SimpleParticleType(false));

    // What a river carries on its surface (see client.particle.RiverParticles): flat on the water and moved with it,
    // which no vanilla particle is.

    /** Foam where a river comes down a step. */
    public static final RegistryObject<SimpleParticleType> RIVER_FOAM =
            PARTICLES.register("river_foam", () -> new SimpleParticleType(false));

    /** A leaf drifting down a river. */
    public static final RegistryObject<SimpleParticleType> RIVER_LEAF =
            PARTICLES.register("river_leaf", () -> new SimpleParticleType(false));

    /** A bit of twig drifting down a river. */
    public static final RegistryObject<SimpleParticleType> RIVER_TWIG =
            PARTICLES.register("river_twig", () -> new SimpleParticleType(false));
}
