// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.MonumentFloor;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Optional;

/**
 * An ocean monument of the relief world starts only where the sea's floor bears it ({@link MonumentFloor}). Asked before
 * all else, so that neither the chunks nor a search ({@code /locate}, an explorer's map) read the biomes round every place
 * the grid has for one; and asked here, over the game's own rule that the biome be a deep ocean, since the floors that bear
 * one lie mostly in the ordinary oceans.
 */
@Mixin(OceanMonumentStructure.class)
public abstract class OceanMonumentStructureMixin extends Structure {

    protected OceanMonumentStructureMixin(StructureSettings settings) {
        super(settings);
    }

    @Override
    public Optional<GenerationStub> findValidGenerationPoint(GenerationContext context) {
        if (!MonumentFloor.on(context.biomeSource())) return super.findValidGenerationPoint(context);
        return MonumentFloor.fits(context.chunkPos().x, context.chunkPos().z, context.biomeSource(), context.randomState().sampler())
                ? findGenerationPoint(context) : Optional.empty();
    }
}
