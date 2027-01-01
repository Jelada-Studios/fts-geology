// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import com.jeladastudios.ftsgeology.instrument.RockTypes;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A rock hammer. Names what you hit, and reads the section underneath it.
 *
 * <h2>What a geologist actually does with one</h2>
 * The hammer is not for mining. It is for knocking a fresh face off a weathered outcrop so the rock
 * can be identified, and for working out what is stacked underneath - which beds, how thick, in
 * what order. That stack is a <b>section</b>, and reading one is most of field geology: the order
 * of the layers is the order of events, and the thicknesses are how long each one lasted.
 *
 * <p>So this reports two things. The rock you struck, with its class and how rock of that class
 * comes to exist. Then the column below it, collapsed into beds with a real thickness in metres
 * from {@link DepthScale} - not a block count, because the mod's world is a scaled crust and
 * counting blocks would give an answer that means nothing outside Minecraft.</p>
 *
 * <p>It never breaks anything. A hammer that mined would be a worse pickaxe and would also teach
 * the wrong lesson: the instrument is for reading the ground, not removing it.</p>
 */
public class GeologistsHammerItem extends Item {

    /** How far down one strike can read. Deeper than this and you need to dig and strike again. */
    private static final int SECTION_DEPTH = 24;


    public GeologistsHammerItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (ctx.getPlayer() == null) return InteractionResult.PASS;

        BlockState struck = level.getBlockState(pos);
        // Crouched, the strike is a density reading of the ground round about instead.
        if (ctx.getPlayer().isShiftKeyDown() && level instanceof net.minecraft.server.level.ServerLevel server
                && ctx.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player
                && (RockTypes.readable(struck) || com.jeladastudios.ftsgeology.instrument.SoilSampling.sampleable(struck))) {
            boolean[] found = new boolean[1];
            List<Component> lines = com.jeladastudios.ftsgeology.instrument.DensityReading.read(server, pos, found);
            for (Component line : lines) player.sendSystemMessage(line);
            if (found[0]) {
                net.minecraft.network.chat.MutableComponent note = Component.empty();
                for (int i = 1; i < lines.size(); i++) note.append(i > 1 ? "\n" : "").append(lines.get(i));
                com.jeladastudios.ftsgeology.instrument.FieldNotebook.find(player, note, pos);
                com.jeladastudios.ftsgeology.advancement.GeologyTrigger.award(player, "density");
            }
            player.getCooldowns().addCooldown(this, 40);
            level.playSound(null, pos, SoundEvents.STONE_HIT, SoundSource.PLAYERS, 0.9f, 0.8f);
            ctx.getItemInHand().hurtAndBreak(1, player, p -> p.broadcastBreakEvent(ctx.getHand()));
            return InteractionResult.CONSUME;
        }
        if (!RockTypes.readable(struck)) {
            ctx.getPlayer().sendSystemMessage(
                    Component.translatable("message.fts_geology.hammer.not_rock")
                            .withStyle(ChatFormatting.GRAY));
            return InteractionResult.CONSUME;
        }

        RockTypes.Rock rock = RockTypes.display(struck);
        ctx.getPlayer().sendSystemMessage(Component.translatable("message.fts_geology.hammer.header",
                struck.getBlock().getName(),
                Component.translatable(rock.nameKey())).withStyle(ChatFormatting.GOLD));
        ctx.getPlayer().sendSystemMessage(Component.translatable(RockTypes.originKey(struck))
                .withStyle(ChatFormatting.GRAY));

        for (Component line : section(level, pos)) ctx.getPlayer().sendSystemMessage(line);

        // A mineral is read for the deposit it belongs to, and the ground round it for the ore of it.
        if (level instanceof net.minecraft.server.level.ServerLevel server
                && ctx.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player) {
            com.jeladastudios.ftsgeology.instrument.FieldNotebook.struck(player, struck, pos);
            if (com.jeladastudios.ftsgeology.instrument.Prospecting.readable(struck)) {
                boolean[] found = new boolean[1];
                BlockPos[] target = new BlockPos[1];
                List<Component> read = com.jeladastudios.ftsgeology.instrument.Prospecting.read(server, pos, struck, found, target);
                for (Component line : read) player.sendSystemMessage(line);
                if (found[0]) {
                    com.jeladastudios.ftsgeology.advancement.GeologyTrigger.award(player, "prospect");
                    com.jeladastudios.ftsgeology.instrument.FieldNotebook.find(player,
                            Component.empty().append(read.get(0)).append("\n").append(read.get(read.size() - 1)), target[0]);
                    trail(server, pos, target[0]);
                }
                // A piece of one of the large bodies: where the body and its ore lie, worked out off the server thread.
                com.jeladastudios.ftsgeology.instrument.OreBodyReading.send(server, player, pos, struck);
                player.getCooldowns().addCooldown(this, 20);
            } else if (com.jeladastudios.ftsgeology.instrument.SoilSampling.sampleable(struck)) {
                // Soil and loose ground: an assay of the metals weathered up into it from ore below.
                for (Component line : com.jeladastudios.ftsgeology.instrument.SoilSampling.read(server, pos)) {
                    player.sendSystemMessage(line);
                }
                player.getCooldowns().addCooldown(this, 30);
            }
            // Soil: how fast crops grow on it, a volcano's ash or a floodplain's silt (VolcanicSoil).
            if (RockTypes.classify(struck) == RockTypes.Rock.SOIL) {
                Component soil = com.jeladastudios.ftsgeology.hydrology.VolcanicSoil.reading(server, pos,
                        struck.getBlock() instanceof net.minecraft.world.level.block.FarmBlock);
                if (soil != null) player.sendSystemMessage(soil);
            }
            com.jeladastudios.ftsgeology.advancement.GeologyTrigger.award(player, "hammer_rock");
        }

        level.playSound(null, pos, SoundEvents.STONE_HIT, SoundSource.PLAYERS, 0.9f, 1.4f);
        ctx.getItemInHand().hurtAndBreak(1, ctx.getPlayer(),
                p -> p.broadcastBreakEvent(ctx.getHand()));
        return InteractionResult.CONSUME;
    }

    /**
     * A prospector's sense of where the ore lies: a short trail of glints from the struck face off toward it, which way
     * and not how far.
     */
    private static void trail(net.minecraft.server.level.ServerLevel level, BlockPos from, BlockPos to) {
        double dx = to.getX() - from.getX(), dy = to.getY() - from.getY(), dz = to.getZ() - from.getZ();
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6) return;
        for (int i = 1; i <= 6; i++) {
            double t = i * 0.5 / len;
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, from.getX() + 0.5 + dx * t,
                    from.getY() + 0.5 + dy * t, from.getZ() + 0.5 + dz * t, 1, 0.02, 0.02, 0.02, 0.0);
        }
        level.playSound(null, from, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.7f, 1.6f);
    }

    /**
     * The column below the struck block, collapsed into beds.
     *
     * <p>Consecutive blocks of the same kind are one bed however many blocks they span, which is
     * what makes the output a section rather than a list. Air and fluids end the reading: you
     * cannot log a bed through a cave, and pretending otherwise would invent a contact that is not
     * there.</p>
     */
    private static List<Component> section(Level level, BlockPos top) {
        List<Component> out = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        BlockState current = null;
        int thickness = 0;
        int beds = 0;
        int floor = Math.max(level.getMinBuildHeight(), top.getY() - SECTION_DEPTH);

        for (int y = top.getY(); y >= floor; y--) {
            BlockState s = level.getBlockState(m.set(top.getX(), y, top.getZ()));
            if (s.isAir() || !s.getFluidState().isEmpty()) break;   // a void, or a cave: stop
            if (current != null && s.is(current.getBlock())) {
                thickness++;
                continue;
            }
            if (current != null) {
                beds += emit(out, current, thickness);
            }
            current = s;
            thickness = 1;
        }
        if (current != null) beds += emit(out, current, thickness);

        if (beds == 0) {
            out.add(Component.translatable("message.fts_geology.hammer.no_section")
                    .withStyle(ChatFormatting.DARK_GRAY));
        } else {
            out.add(0, Component.translatable("message.fts_geology.hammer.section",
                    String.valueOf(beds)).withStyle(ChatFormatting.YELLOW));
        }
        return out;
    }

    /** One bed of the log. */
    private static int emit(List<Component> out, BlockState s, int blocks) {
        RockTypes.Rock r = RockTypes.display(s);
        double metres = blocks * DepthScale.readingMetresPerBlock();
        out.add(Component.translatable("message.fts_geology.hammer.bed",
                        String.format(Locale.ROOT, "%-4s", DepthScale.format(metres)),
                        s.getBlock().getName(),
                        Component.translatable(r.nameKey()))
                .withStyle(ChatFormatting.WHITE));
        return 1;
    }
}
