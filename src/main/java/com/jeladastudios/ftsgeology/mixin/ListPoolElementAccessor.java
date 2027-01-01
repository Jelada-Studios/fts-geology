// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.levelgen.structure.pools.ListPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The parts a village's piece is put together from (worldgen.relief.BuiltColumns). */
@Mixin(ListPoolElement.class)
public interface ListPoolElementAccessor {

    @Accessor("elements")
    List<StructurePoolElement> ftsGeology$elements();
}
