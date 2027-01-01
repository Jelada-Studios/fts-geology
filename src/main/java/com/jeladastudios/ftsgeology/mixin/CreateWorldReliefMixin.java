// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.ReliefByDefault;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.OptionalLong;

/** A fresh world on the Create World screen starts as FT's Geology (Relief); see {@link ReliefByDefault}. */
@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldReliefMixin {

    @Shadow @Final WorldCreationUiState uiState;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void fts_geology$reliefByDefault(Minecraft minecraft, Screen parent, WorldCreationContext context,
                                             Optional<ResourceKey<WorldPreset>> preset, OptionalLong seed, CallbackInfo ci) {
        ReliefByDefault.apply(uiState, preset, seed);
    }
}
