package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * A handful of volcanic ash on a crop or a sapling feeds it: ash brings potash and phosphate, which is why the fields
 * under a volcano are rich. A weak fertiliser, not bone meal: each handful grows the plant as bone meal would only
 * {@code ashFertiliserChance} of the time (half, out of the box), and is used up either way. Grass, flowers and
 * everything else bone meal works on are left out: ash does not make a meadow bloom. Sneaking lays the ash as ever.
 * Refused where bone meal would be: adventure mode, a spectator, a protected claim, a mod that turns bone meal down
 * (BonemealEvent).
 */
public final class AshFertiliser {

    private AshFertiliser() {}

    public static void use(PlayerInteractEvent.RightClickBlock e) {
        ItemStack stack = e.getItemStack();
        net.minecraft.world.entity.player.Player player = e.getEntity();
        if (!stack.is(ModItems.VOLCANIC_ASH.get()) || player.isShiftKeyDown() || player.isSpectator()) return;
        double chance = GeyserConfig.ASH_FERTILISER_CHANCE.get();
        if (chance <= 0) return;
        BlockPos pos = e.getPos();
        BlockState state = e.getLevel().getBlockState(pos);
        if (!feeds(state) || !(state.getBlock() instanceof BonemealableBlock grows)
                || !grows.isValidBonemealTarget(e.getLevel(), pos, state)) return;
        // Where the player may not use an item (adventure mode, a protected claim) the ash does nothing, as bone meal.
        if (e.getFace() == null || !player.mayUseItemAt(pos, e.getFace(), stack)) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        // Other mods have their say as over bone meal (BonemealEvent): cancelled refuses it, cancelled and successful
        // means one of them handled it (and took the item, as NeoForge leaves that to the one who handles it).
        net.neoforged.neoforge.event.entity.player.BonemealEvent hook =
                net.neoforged.neoforge.event.EventHooks.fireBonemealEvent(player, level, pos, state, stack);
        if (hook.isCanceled()) {
            if (hook.isSuccessful()) level.levelEvent(1505, pos, 0);
            return;
        }
        if (!player.getAbilities().instabuild) stack.shrink(1);
        if (level.getRandom().nextDouble() < chance && grows.isBonemealSuccess(level, level.getRandom(), pos, state)) {
            grows.performBonemeal(level, level.getRandom(), pos, state);
        }
        // The bone meal's own green sparks either way: the ash went into the soil.
        level.levelEvent(1505, pos, 0);
    }

    /** The plants a handful of ash feeds: crops, stems, saplings and berry bushes. */
    static boolean feeds(BlockState state) {
        return state.getBlock() instanceof CropBlock || state.getBlock() instanceof StemBlock
                || state.getBlock() instanceof SaplingBlock || state.getBlock() instanceof SweetBerryBushBlock;
    }
}
