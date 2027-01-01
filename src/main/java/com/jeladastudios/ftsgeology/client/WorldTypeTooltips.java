// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * A line on what each of the mod's world types is, on the Create World screen's world type button: the relief world
 * the one to play, the tall world and the normal-height one the older kinds. Vanilla gives the button a tooltip only
 * for Amplified, set as the type changes; this one is set over it while one of ours is showing, and vanilla's own
 * comes back as the player moves on to another type.
 *
 * <p>Found among the screen's widgets each frame (one short list, nothing else read), so no mixin into the screen's
 * code is needed and a mod laying out the screen its own way is left alone.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class WorldTypeTooltips {

    private WorldTypeTooltips() {}

    /** One tooltip per type, made once, so that the button's own can be told from ours. */
    private static final Map<ResourceLocation, Tooltip> MADE = new HashMap<>();

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Pre event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen)) return;
        for (var child : screen.children()) {
            if (!(child instanceof CycleButton<?> button) || !button.visible) continue;
            if (!(button.getValue() instanceof WorldCreationUiState.WorldTypeEntry entry) || entry.preset() == null) continue;
            ResourceLocation id = entry.preset().unwrapKey().map(k -> k.location()).orElse(null);
            if (id == null || !GeysersMod.MODID.equals(id.getNamespace())) continue;
            Tooltip tip = MADE.computeIfAbsent(id,
                    k -> Tooltip.create(Component.translatable("generator." + k.getNamespace() + "." + k.getPath() + ".info")));
            if (button.getTooltip() != tip) button.setTooltip(tip);
        }
    }
}
