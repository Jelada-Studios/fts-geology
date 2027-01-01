// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.RockOreBlocks;
import com.jeladastudios.ftsgeology.worldgen.CoalGround;
import com.jeladastudios.ftsgeology.worldgen.LoosePods;
import com.jeladastudios.ftsgeology.worldgen.OreFilter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.OreFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraftforge.common.Tags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Function;

/**
 * Vanilla's ores in the mod's rocks. The rocks are in the stone ore replaceables, so an ore vein reaching into them
 * takes them like stone, and the ore it leaves there becomes the rock's own (RockOreBlocks) where the rock has one.
 *
 * <p>A mod can narrow vanilla's ore features down to a list of its own: Spelunkery's targets are stone, deepslate and
 * its four rocks, so in a pack with it no vein ever took the mod's rocks, and a mountain of schist held no ore at all.
 * A vein that meets one of the rocks and none of its targets takes the rock as it would take stone.</p>
 *
 * <p>Coal keeps to where it forms (see {@link CoalGround}): a coal vein outside a basin takes slate only.</p>
 *
 * <p>An ore the pack has turned off ({@link OreFilter}, {@code disabledOres}) is refused as a target, so no vein of
 * vanilla's or any mod's ore features places it, in any world; a vein with a second target (deepslate) tries that one
 * as it would anyway. In one of the mod's rocks the vein does not place the ore it names but the rock's own, so there
 * what counts is whether that one is turned off: {@code minecraft:diamond_ore} named by id leaves the diamond veins of
 * peridotite as they were, while {@code diamond} turns off both. A rock ore named on its own is written back as the
 * rock.</p>
 */
@Mixin(OreFeature.class)
public abstract class OreFeatureMixin {

    /** The rock under the last block a vein asked about on this thread, null when it was not one of the mod's rocks. */
    private static final ThreadLocal<BlockState> FTS_GEOLOGY_ROCK = new ThreadLocal<>();

    /** The room the coal vein being placed on this thread has, null for any other vein or where the rule is off. */
    private static final ThreadLocal<CoalGround.Room> FTS_GEOLOGY_COAL = new ThreadLocal<>();

    @Shadow
    protected static boolean shouldSkipAirCheck(RandomSource random, float chance) {
        throw new AssertionError();
    }

    /** Vanilla's own pods of granite, diorite, andesite and tuff are not laid in the relief world (see {@link LoosePods}). */
    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void fts_geology$noLoosePods(FeaturePlaceContext<OreConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        if (LoosePods.leftOut(context)) cir.setReturnValue(false);
    }

    @Inject(method = "place", at = @At("HEAD"))
    private void fts_geology$coalRoom(FeaturePlaceContext<OreConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        CoalGround.Room room = CoalGround.isCoalVein(context.config())
                ? CoalGround.roomFor(context.level().getLevel(), context.chunkGenerator(), context.origin()) : null;
        if (room != null) FTS_GEOLOGY_COAL.set(room);
        else if (FTS_GEOLOGY_COAL.get() != null) FTS_GEOLOGY_COAL.remove();
    }

    @Inject(method = "place", at = @At("RETURN"))
    private void fts_geology$coalDone(FeaturePlaceContext<OreConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
        if (FTS_GEOLOGY_COAL.get() != null) FTS_GEOLOGY_COAL.remove();
    }

    @Inject(method = "canPlaceOre", at = @At("HEAD"), cancellable = true)
    private static void fts_geology$rockAsStone(BlockState state, Function<BlockPos, BlockState> getter, RandomSource random,
                                                OreConfiguration config, OreConfiguration.TargetBlockState target,
                                                BlockPos.MutableBlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        // An ore the pack has turned off (disabledOres) is never placed, by any vein: the rock stays. In one of the
        // mod's rocks the vein would set the rock's own ore instead, and that one is asked: where it is not turned off
        // (only the vanilla block was named, by id), the vein goes on to the rock's path below as it would have.
        if (OreFilter.disabled(target.state) && !(RockOreBlocks.holdsOres(state) && GeyserConfig.ROCK_ORES.get()
                && !OreFilter.disabled(RockOreBlocks.inRock(state, target.state)))) {
            if (FTS_GEOLOGY_ROCK.get() != null) FTS_GEOLOGY_ROCK.set(null);
            cir.setReturnValue(false);
            return;
        }
        CoalGround.Room room = FTS_GEOLOGY_COAL.get();
        if (room != null && target.state.is(BlockTags.COAL_ORES) && !CoalGround.holds(state, room)) {
            if (FTS_GEOLOGY_ROCK.get() != null) FTS_GEOLOGY_ROCK.set(null);
            cir.setReturnValue(false);
            return;
        }
        if (!RockOreBlocks.holdsOres(state) || !GeyserConfig.ROCK_ORES.get()) {
            // Cleared, so the ore a vein then sets here is not taken for one in the rock asked about before.
            if (FTS_GEOLOGY_ROCK.get() != null) FTS_GEOLOGY_ROCK.set(null);
            return;
        }
        // A target that takes the rock itself (the replaceables tag, or a pack's own rule): as it is. So is a vein of
        // anything but ore, dirt or gravel or another rock: those keep to the targets they were given.
        if (target.target.test(state, random) || !target.state.is(Tags.Blocks.ORES)) {
            FTS_GEOLOGY_ROCK.set(state);
            return;
        }
        // Vanilla's own test, asked of stone.
        boolean ok = target.target.test(Blocks.STONE.defaultBlockState(), random)
                && (shouldSkipAirCheck(random, config.discardChanceOnAirExposure) || !Feature.isAdjacentToAir(getter, pos));
        FTS_GEOLOGY_ROCK.set(state);
        cir.setReturnValue(ok);
    }

    @ModifyArg(method = "doPlace", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;"),
            index = 3)
    private BlockState fts_geology$inRock(BlockState ore) {
        BlockState rock = FTS_GEOLOGY_ROCK.get();
        if (rock == null) return ore;
        BlockState own = RockOreBlocks.inRock(rock, ore);
        // The rock's own ore turned off on its own (disabledOres names it by id): the rock is written back as it was.
        return own != ore && OreFilter.disabled(own) ? rock : own;
    }
}
