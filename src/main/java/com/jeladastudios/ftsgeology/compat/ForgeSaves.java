package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.jetbrains.annotations.Nullable;

import java.io.File;

/**
 * What a world made with the Forge 1.20.1 build of the mod saved in a form this NeoForge 1.21.1 build does not read by
 * itself, read here once so that nothing a player kept in the old world comes up empty.
 *
 * <p>Three things moved between the two. A player's own data -- the field notebook, the hot-spring soak and cure
 * timers, the carbon monoxide in the blood and the air hunger -- Forge kept under {@code ForgeData} in the player's
 * file; NeoForge keeps the same data under {@code NeoForgeData} and never looks at the old name, so on the first load
 * the notebook was blank and the timers were reset. A fluid tank Forge saved flat, the fluid's name and amount
 * straight in the tank's tag ({@code FluidName}, {@code Amount}); NeoForge saves a {@code Fluid} compound and reads only
 * that, so a pump, wellhead or electrolyser came back dry. And an item Forge saved as 1.20.1 saved items
 * ({@code Count} and {@code tag}); 1.21 items are {@code count} and {@code components}, and the game's own upgrade of
 * an old world does not reach the slots inside this mod's machines, so the digester's feed was lost.</p>
 *
 * <p>Each reader takes the new form first and falls back to the old one only where the new one is missing, copies only
 * this mod's own keys, and never writes over anything already there. Once a block or player has been saved again it is
 * in the new form, and the old form is not met with any more.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID)
public final class ForgeSaves {

    private ForgeSaves() {}

    /** Every key this mod keeps in a player's own data starts with this, with a dot or an underscore after it. */
    private static final String OURS = "fts_geology";
    /** Set in the player's data once the old file has been looked at, so that later logins do not read it again. */
    private static final String LOOKED = "fts_geology_forge_data_read";
    /** Where Forge kept an entity's own data; NeoForge's name for it is {@code NeoForgeData}. */
    private static final String FORGE_DATA = "ForgeData";
    /** Minecraft 1.20.1's data version, the version the Forge build's items were saved under. */
    private static final int DATA_VERSION_1_20_1 = 3465;

    // ------------------------------------------------------------------ player data

    /**
     * A player has just been read from the save. If their data was last written by the Forge build, this mod's keys
     * are still sitting under {@code ForgeData} in the saved tag, which NeoForge passed over; they are copied into the
     * player's data here, each only where the player has none of its own yet.
     *
     * <p>The event does not hand over the tag the player was read from, so it is fetched again the way the game fetched
     * it: the world's own copy for the owner of a single-player world (the game reads the owner from
     * {@code level.dat}, not from the player file), the player's file otherwise. The look is made once per player; a
     * flag in the player's data stops it afterwards.</p>
     */
    @SubscribeEvent
    public static void onPlayerLoad(PlayerEvent.LoadFromFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag data = player.getPersistentData();
        if (data.getBoolean(LOOKED)) return;
        CompoundTag saved = savedTag(player, event);
        if (saved == null) return; // the file could not be read now; look again next time
        data.putBoolean(LOOKED, true);
        if (!saved.contains(FORGE_DATA, Tag.TAG_COMPOUND)) return;
        CompoundTag forge = saved.getCompound(FORGE_DATA);

        int copied = copyOurs(forge, data);
        if (forge.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) {
            CompoundTag kept = data.getCompound(Player.PERSISTED_NBT_TAG);
            int more = copyOurs(forge.getCompound(Player.PERSISTED_NBT_TAG), kept);
            if (more > 0) data.put(Player.PERSISTED_NBT_TAG, kept);
            copied += more;
        }
        if (copied > 0) {
            GeysersMod.LOGGER.info("Read {} of {}'s FT's Geology entries from the Forge build's save", copied,
                    player.getGameProfile().getName());
        }
    }

    /**
     * Copies the keys of {@code from} that belong to this mod into {@code to}, each only where {@code to} has no such
     * key; a key of the same name already there is the newer one and stays. Other mods' keys are left where they are.
     * Returns how many were copied.
     */
    private static int copyOurs(CompoundTag from, CompoundTag to) {
        int n = 0;
        for (String key : from.getAllKeys()) {
            if (!key.startsWith(OURS) || key.equals(LOOKED) || to.contains(key)) continue;
            Tag value = from.get(key);
            if (value == null) continue;
            to.put(key, value.copy());
            n++;
        }
        return n;
    }

    /**
     * The tag the player was just read from, or null when it cannot be read just now. Mirrors the game's own choice:
     * the single-player owner from the world's copy, everyone else from {@code <uuid>.dat}, or {@code <uuid>.dat_old}
     * when that is missing or will not read. An absent file gives an empty tag: nothing is there to carry over.
     */
    @Nullable
    private static CompoundTag savedTag(ServerPlayer player, PlayerEvent.LoadFromFile event) {
        if (player.server.isSingleplayerOwner(player.getGameProfile())) {
            CompoundTag own = player.server.getWorldData().getLoadedPlayerTag();
            if (own != null) return own;
        }
        boolean failed = false;
        for (String suffix : new String[]{"dat", "dat_old"}) {
            // Built by hand: the event's getPlayerFile refuses "dat", which it keeps for the game's own file, and the
            // refusal threw out of the login, so a player whose file was there could not join at all.
            File file = new File(event.getPlayerDirectory(), event.getPlayerUUID() + "." + suffix);
            if (!file.isFile()) continue;
            try {
                return NbtIo.readCompressed(file.toPath(), NbtAccounter.unlimitedHeap());
            } catch (Exception e) {
                failed = true;
                GeysersMod.LOGGER.warn("Could not read {} for the Forge build's data: {}", file.getName(), e.toString());
            }
        }
        return failed ? null : new CompoundTag();
    }

    // ------------------------------------------------------------------ fluid tanks

    /**
     * Reads a fluid tank saved either way. NeoForge 1.21 saves the tank's fluid as a {@code Fluid} compound and reads
     * only that; the Forge 1.20.1 build saved the fluid's name and amount flat in the tank's tag, which NeoForge reads
     * as an empty tank. When the new compound is missing and the old name is there, the fluid is set from the old pair;
     * otherwise the tank is read the 1.21 way, as before. A Forge fluid's own {@code Tag} is not carried over: none of
     * the fluids these tanks hold (water, crude oil) ever had one.
     */
    public static void readTank(FluidTank tank, CompoundTag tag, HolderLookup.Provider registries) {
        if (!tag.contains("Fluid", Tag.TAG_COMPOUND) && tag.contains("FluidName", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("FluidName"));
            Fluid fluid = id == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(id);
            int amount = tag.getInt("Amount");
            if (fluid != Fluids.EMPTY && amount > 0) {
                tank.setFluid(new FluidStack(fluid, amount));
                return;
            }
        }
        tank.readFromNBT(registries, tag);
    }

    // ------------------------------------------------------------------ item slots

    /**
     * An item handler's saved tag with any item still in the 1.20.1 form brought up to the current one, ready for
     * {@code ItemStackHandler.deserializeNBT}. A 1.20.1 item has {@code Count} (and its extra data under {@code tag});
     * a 1.21 item has {@code count} and {@code components}, and 1.21 reads an old one as nothing. Each old entry goes
     * through the game's own upgrade, the same one an old world's chests get, and keeps its {@code Slot}. Returns the
     * tag unchanged when nothing in it is old; an entry the upgrade cannot handle is passed on as it was.
     */
    public static CompoundTag upgradeItems(CompoundTag handler) {
        if (!handler.contains("Items", Tag.TAG_LIST)) return handler;
        ListTag items = handler.getList("Items", Tag.TAG_COMPOUND);
        boolean old = false;
        for (int i = 0; i < items.size() && !old; i++) old = isOldItem(items.getCompound(i));
        if (!old) return handler;

        int now = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        ListTag upgraded = new ListTag();
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            if (!isOldItem(entry)) {
                upgraded.add(entry);
                continue;
            }
            try {
                Tag fixed = DataFixers.getDataFixer().update(References.ITEM_STACK,
                        new Dynamic<>(NbtOps.INSTANCE, entry.copy()), DATA_VERSION_1_20_1, now).getValue();
                if (fixed instanceof CompoundTag stack) {
                    // The slot number is the handler's, not the item's: put it back whatever the upgrade did with it.
                    if (entry.contains("Slot", Tag.TAG_ANY_NUMERIC)) stack.putInt("Slot", entry.getInt("Slot"));
                    upgraded.add(stack);
                } else {
                    upgraded.add(entry);
                }
            } catch (Exception e) {
                GeysersMod.LOGGER.warn("Could not upgrade a saved item from the Forge build: {}", e.toString());
                upgraded.add(entry);
            }
        }
        CompoundTag out = handler.copy();
        out.put("Items", upgraded);
        return out;
    }

    /** Whether a saved item is in the 1.20.1 form: {@code Count} with a capital, and no 1.21 {@code count}. */
    private static boolean isOldItem(CompoundTag entry) {
        return entry.contains("Count", Tag.TAG_ANY_NUMERIC) && !entry.contains("count");
    }
}
