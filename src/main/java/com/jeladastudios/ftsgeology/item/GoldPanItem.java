// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import com.jeladastudios.ftsgeology.instrument.Panning;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import javax.annotation.Nullable;
import java.util.List;

/**
 * A prospector's pan. Dipped in a stream over sand or gravel and swirled, it washes the light grains off and keeps the
 * heavy ones: the gold and the ore minerals a stream carries down from a body up it, and the black sand and garnet of
 * the rock it drains ({@link Panning}).
 */
public class GoldPanItem extends Item {

    /** How long a pan takes to swirl, in ticks. */
    private static final int SWIRL = 50;

    public GoldPanItem(Properties props) {
        super(props);
    }

    /** The water the player is looking at, and the bed under it a pan would scoop; null if there is none in reach. */
    private static BlockPos bed(Level level, Player player) {
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        return Panning.bed(level, hit.getBlockPos());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (bed(level, player) == null) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("pan.fts_geology.no_bed").withStyle(ChatFormatting.GRAY), true);
            }
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int left) {
        if (!(entity instanceof Player player) || left % 10 != 0) return;
        BlockPos bed = bed(level, player);
        if (bed == null) {
            player.releaseUsingItem();
            return;
        }
        if (level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.SPLASH, bed.getX() + 0.5, bed.getY() + 1.2, bed.getZ() + 0.5, 6, 0.25, 0.05,
                    0.25, 0.1);
            level.playSound(null, bed, SoundEvents.BUCKET_EMPTY, SoundSource.PLAYERS, 0.25f, 1.6f);
        }
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (level instanceof ServerLevel server && entity instanceof ServerPlayer player) {
            BlockPos bed = bed(level, player);
            if (bed != null) {
                Panning.pan(server, player, bed);
                stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(p.getUsedItemHand()));
                player.getCooldowns().addCooldown(this, 10);
            }
        }
        return stack;
    }

    @Override
    public int getUseDuration(ItemStack stack) {
        return SWIRL;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.BRUSH;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.fts_geology.gold_pan.tip").withStyle(ChatFormatting.GRAY));
    }
}
