// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyChunkGenerator;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/** Chunk generator types, referenced from the mod's world presets by id. */
public final class ModChunkGenerators {

    private ModChunkGenerators() {}

    public static final DeferredRegister<Codec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, GeysersMod.MODID);

    /** The noise generator that keeps villages out of the rivers. See {@link GeologyChunkGenerator}. */
    public static final RegistryObject<Codec<? extends ChunkGenerator>> NOISE =
            CHUNK_GENERATORS.register("noise", () -> GeologyChunkGenerator.CODEC);

    /** The relief world's generator, filling chunks from a map. See {@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator}. */
    public static final RegistryObject<Codec<? extends ChunkGenerator>> RELIEF =
            CHUNK_GENERATORS.register("relief", () -> com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.CODEC);
}
