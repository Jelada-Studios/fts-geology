// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.ToughAsNailsTemperature;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

/**
 * Under the name of a block of volcanic stone (the tag {@code fts_geology:insulating_stone}), where Tough As Nails is
 * installed: a room walled and roofed with it keeps out heat and cold ({@link ToughAsNailsTemperature}). Block tags
 * reach the client from the server, so a pack's own additions show too.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class InsulatingStoneTooltip {

    private InsulatingStoneTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (!ModList.get().isLoaded("toughasnails")) return;
        if (!(event.getItemStack().getItem() instanceof BlockItem item)) return;
        if (!item.getBlock().defaultBlockState().is(ToughAsNailsTemperature.INSULATING_STONE)) return;
        event.getToolTip().add(Component.translatable("tooltip.fts_geology.insulating_stone").withStyle(ChatFormatting.GRAY));
    }
}
