// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.util.Optional;
import java.util.OptionalLong;

/**
 * A new world starts as FT's Geology (Relief) on the Create World screen (ClientConfig.reliefByDefault).
 *
 * <p>Only a fresh world: the game opens one on vanilla's Default with no seed. Re-creating an existing world passes
 * that world's seed and its own type, and is left as it is, a Default world included. The choice is made through the
 * screen's own setWorldType, so the dimensions follow it as if the player had picked it, and every other type stays in
 * the list. Left as vanilla's when another terrain mod is loaded, whose own world the player came for. A dedicated
 * server's own default is set in the same way (worldgen.relief.ReliefDefault). The Default entry itself stays vanilla's
 * world (round 316): a player who switches back to it gets a world that opens without the mod.</p>
 */
public final class ReliefByDefault {

    private ReliefByDefault() {}

    /** The relief world's preset. */
    public static final ResourceKey<WorldPreset> RELIEF =
            ResourceKey.create(Registries.WORLD_PRESET, new ResourceLocation(GeysersMod.MODID, "geology_relief"));

    public static void apply(WorldCreationUiState ui, Optional<ResourceKey<WorldPreset>> preset, OptionalLong seed) {
        if (!ClientConfig.RELIEF_BY_DEFAULT.get() || seed.isPresent() || !preset.equals(Optional.of(WorldPresets.NORMAL))) return;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefDefault.otherTerrain()) return;
        for (WorldCreationUiState.WorldTypeEntry entry : ui.getNormalPresetList()) {
            if (entry.preset() != null && entry.preset().is(RELIEF)) {
                ui.setWorldType(entry);
                return;
            }
        }
    }
}
