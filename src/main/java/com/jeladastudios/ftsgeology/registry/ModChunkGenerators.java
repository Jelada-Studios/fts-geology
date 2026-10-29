package com.jeladastudios.ftsgeology.registry;
import net.neoforged.neoforge.registries.DeferredHolder;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyChunkGenerator;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Chunk generator types, referenced from the mod's world presets by id. */
public final class ModChunkGenerators {

    private ModChunkGenerators() {}

    public static final DeferredRegister<MapCodec<? extends ChunkGenerator>> CHUNK_GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, GeysersMod.MODID);

    /** The noise generator that keeps villages out of the rivers. See {@link GeologyChunkGenerator}. */
    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<? extends ChunkGenerator>> NOISE =
            CHUNK_GENERATORS.register("noise", () -> GeologyChunkGenerator.CODEC);

    /** The relief world's generator, filling chunks from a map. See {@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator}. */
    public static final DeferredHolder<MapCodec<? extends ChunkGenerator>, MapCodec<? extends ChunkGenerator>> RELIEF =
            CHUNK_GENERATORS.register("relief", () -> com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.CODEC);
}
