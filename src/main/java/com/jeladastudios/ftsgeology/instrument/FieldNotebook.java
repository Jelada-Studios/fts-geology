// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.advancement.GeologyTrigger;
import com.jeladastudios.ftsgeology.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * A field notebook's pages, kept with the player: every kind of rock and mineral the hammer has named, with where it was
 * first struck; the finds -- a deposit prospected, an ore body, gold in the pan, a density reading that turned
 * something up -- each as it was read out; and the quakes felt. Written only while a notebook is carried, as a
 * geologist writes in the field; read with the notebook ({@code FieldNotebookItem}).
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class FieldNotebook {

    private FieldNotebook() {}

    private static final String KEY = "fts_geology_notebook";
    /** How many finds and quakes a notebook keeps; the oldest go first. */
    private static final int FINDS = 96, QUAKES = 48;
    /** How many kinds of rock make a field geologist, for the advancement. */
    private static final int ROCKS_FOR_ADVANCEMENT = 10;

    /** Whether the player has a notebook on them. */
    public static boolean carried(Player player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(ModItems.FIELD_NOTEBOOK.get())) return true;
        return false;
    }

    /** The notebook's pages, for the screen. */
    public static CompoundTag pages(Player player) {
        return player.getPersistentData().getCompound(KEY).copy();
    }

    private static CompoundTag book(Player player) {
        CompoundTag root = player.getPersistentData();
        if (!root.contains(KEY, Tag.TAG_COMPOUND)) root.put(KEY, new CompoundTag());
        return root.getCompound(KEY);
    }

    private static CompoundTag where(Player player, BlockPos at) {
        CompoundTag e = new CompoundTag();
        e.putInt("X", at.getX());
        e.putInt("Y", at.getY());
        e.putInt("Z", at.getZ());
        e.putLong("Day", player.level().getDayTime() / 24000L);
        return e;
    }

    /** A rock or mineral struck with the hammer: written down the first time its kind is. */
    public static void struck(ServerPlayer player, BlockState s, BlockPos at) {
        if (!carried(player) || !RockTypes.readable(s)) return;
        String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
        String list = RockTypes.display(s) == RockTypes.Rock.ORE ? "Minerals" : "Rocks";
        CompoundTag kinds = book(player).getCompound(list);
        if (kinds.contains(id)) return;
        kinds.put(id, where(player, at));
        book(player).put(list, kinds);
        player.displayClientMessage(Component.translatable("notebook.fts_geology.written", s.getBlock().getName()), true);
        if (list.equals("Rocks") && kinds.size() >= ROCKS_FOR_ADVANCEMENT) GeologyTrigger.award(player, "notebook");
    }

    /** A find, as it was read out to the player; a second one in the same place and words is not written again. */
    public static void find(ServerPlayer player, Component line, BlockPos at) {
        if (!carried(player)) return;
        String text = Component.Serializer.toJson(line);
        ListTag finds = book(player).getList("Finds", Tag.TAG_COMPOUND);
        for (int i = 0; i < finds.size(); i++) {
            CompoundTag f = finds.getCompound(i);
            if (f.getString("Text").equals(text) && Math.abs(f.getInt("X") - at.getX()) < 32
                    && Math.abs(f.getInt("Z") - at.getZ()) < 32) return;
        }
        CompoundTag e = where(player, at);
        e.putString("Text", text);
        finds.add(e);
        while (finds.size() > FINDS) finds.remove(0);
        book(player).put("Finds", finds);
    }

    /**
     * A quake felt: how hard (Mercalli), and, when an instrument near the player read it, its magnitude and how far and
     * which way its epicentre lay; NaN magnitude if not.
     */
    public static void quake(ServerPlayer player, int mercalli, double magnitude, int blocks, String bearing) {
        if (!carried(player)) return;
        ListTag quakes = book(player).getList("Quakes", Tag.TAG_COMPOUND);
        CompoundTag e = where(player, player.blockPosition());
        e.putInt("Mmi", mercalli);
        if (!Double.isNaN(magnitude)) {
            e.putDouble("M", magnitude);
            e.putInt("Away", blocks);
            e.putString("Dir", bearing);
        }
        quakes.add(e);
        while (quakes.size() > QUAKES) quakes.remove(0);
        book(player).put("Quakes", quakes);
    }

    /** The notebook goes on with the player past death: it is the player's own record, not an item's. */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag old = event.getOriginal().getPersistentData();
        if (old.contains(KEY, Tag.TAG_COMPOUND)) event.getEntity().getPersistentData().put(KEY, old.getCompound(KEY).copy());
    }
}
