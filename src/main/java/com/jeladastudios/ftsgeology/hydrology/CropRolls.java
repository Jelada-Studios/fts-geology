package com.jeladastudios.ftsgeology.hydrology;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.SugarCaneBlock;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The roll a plant's own random tick grows it by, where that is not the game's crop roll.
 *
 * <p>The soil's extra chance (CropRate) makes a plant grow just the set times as often only when it is reckoned from
 * the plant's real roll. Most plants grow by the game's, one in (25 / speed) + 1 (AlluvialSoil.roll); Farmer's
 * Delight's rice and tomatoes and Farmer's Respite's tea and coffee ask the crop event with a fixed chance of their
 * own instead (read from their classes in round 276, nothing of them copied). Taken at the game's roll, a tomato on
 * moist farmland would be reckoned to grow one tick in three where it grows one in six, and would grow three and a
 * half times as fast for a soil that should double it. A plant the game's roll cannot be asked of (one that is no
 * IPlantable, which the game's reckoning takes every crop to be) is taken at its slowest, one in 26.</p>
 */
final class CropRolls {

    private CropRolls() {}

    /** The fixed rolls by block name. */
    static final Map<String, Double> FIXED = Map.ofEntries(
            Map.entry("farmersdelight:rice", 1.0 / 3),
            Map.entry("farmersdelight:tomatoes", 1.0 / 6),
            Map.entry("farmersdelight:tomatoes_on_rope", 1.0 / 6),
            Map.entry("farmersrespite:small_tea_bush", 1.0 / 20),
            Map.entry("farmersrespite:tea_bush", 1.0 / 12),
            Map.entry("farmersrespite:coffee_stem", 0.5),
            Map.entry("farmersrespite:coffee_stem_middle", 0.5),
            Map.entry("farmersrespite:coffee_stem_double", 0.5),
            Map.entry("farmersrespite:coffee_bush", 0.5),
            Map.entry("farmersrespite:coffee_bush_top", 0.5));

    /** The game's roll at its slowest, growth speed 1: one in 26. */
    static final double SLOWEST = 1.0 / 26;

    /** FIXED by block, made on first use (the registries are frozen by then); mods not there are left out. */
    private static volatile Map<Block, Double> blocks;

    /** The fixed rolls of the plants of the mods that are there, by block. */
    static Map<Block, Double> blocks() {
        Map<Block, Double> b = blocks;
        if (b == null) {
            Map<Block, Double> made = new IdentityHashMap<>();
            for (Map.Entry<String, Double> e : FIXED.entrySet()) {
                ResourceLocation id = ResourceLocation.tryParse(e.getKey());
                if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(block -> made.put(block, e.getValue()));
            }
            blocks = b = made;
        }
        return b;
    }

    /** The chance a random tick grows this plant here. */
    static double roll(BlockState state, BlockGetter level, BlockPos pos) {
        Block block = state.getBlock();
        Double p = blocks().get(block);
        if (p != null) return p;
        // NeoForge 1.21 has no IPlantable; the blocks that were it in the game (bushes and all their kinds, cactus,
        // sugar cane) stand for it, so the same plants as before are taken at the game's roll.
        return block instanceof BushBlock || block instanceof CactusBlock || block instanceof SugarCaneBlock
                ? AlluvialSoil.roll(state, level, pos) : SLOWEST;
    }
}
