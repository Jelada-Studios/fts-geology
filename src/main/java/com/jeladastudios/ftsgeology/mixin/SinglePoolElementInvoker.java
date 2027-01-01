// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The template a village's piece is built from (worldgen.relief.BuiltColumns). */
@Mixin(SinglePoolElement.class)
public interface SinglePoolElementInvoker {

    @Invoker("getTemplate")
    StructureTemplate ftsGeology$template(StructureTemplateManager templates);
}
