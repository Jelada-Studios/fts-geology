// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GroundReading;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A field compass for structure: which way the nearest plate boundary runs, and what it is doing.
 *
 * <h2>What it is modelled on</h2>
 * A geologist's field compass measures the <b>strike</b> of a plane - the compass bearing of the
 * horizontal line lying in it. Strike is the first number written in any field notebook, because
 * everything else about a fault is described relative to it: a rupture runs along the strike, a
 * rift opens across it, a mountain belt grows parallel to it. This instrument reports the strike of
 * the nearest boundary, plus what the two plates on either side of it are actually doing to each
 * other - which a field compass cannot tell you and a GPS network can.
 *
 * <p>Unlike the seismograph, giving a direction here is not cheating. A seismograph genuinely
 * cannot know which way an earthquake was; a geologist standing on a fault scarp can see which way
 * it runs. The instrument reads the ground it is standing on, so deep inside a plate it honestly
 * reports that there is nothing to measure; in a rift, an arc or a mountain belt, far as that may be
 * from the line, it says so.</p>
 *
 * <p>The boundary activity it gives is the plate sample's stress: position and motion, the same between
 * quakes as after one. A fault's cycle is read only in a trench.</p>
 */
public class FaultCompassItem extends Item {

    public FaultCompassItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide || !(level instanceof ServerLevel server)) {
            return InteractionResultHolder.success(stack);
        }

        int x = player.blockPosition().getX();
        int z = player.blockPosition().getZ();
        GroundReading r = GroundReading.at(server, x, z);
        for (Component line : lines(server, r, x, player.getBlockY(), z)) player.sendSystemMessage(line);

        if (r.here().onFault() && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            com.jeladastudios.ftsgeology.advancement.GeologyTrigger.award(sp, "fault_near");
        }
        ping(server, player, r.nothingNear() ? 0.6f : 1.0f + (float) r.boundary().stress());
        return InteractionResultHolder.consume(stack);
    }

    /** What the compass says at a column, line by line. */
    public static List<Component> lines(ServerLevel server, GroundReading r, int x, int y, int z) {
        List<Component> out = new ArrayList<>();
        PlateSample here = r.here(), s = r.boundary();
        out.add(Component.translatable("message.fts_geology.compass.plate",
                TectonicMap.plateCode(here.plateId()),
                Component.translatable(kindKey(here.plateKind())),
                String.format(Locale.ROOT, "%.1f", here.plateSpeed() * PlateSample.CM_PER_YEAR),
                bearing(here.plateBearing())).withStyle(ChatFormatting.GOLD));

        if (r.nothingNear()) {
            // Plate interior. Saying "no fault found" would be wrong - there is one, it is just
            // further away than this instrument can resolve, which is exactly the situation most
            // of the world's surface is in.
            out.add(Component.translatable("message.fts_geology.compass.interior").withStyle(ChatFormatting.GRAY));
            return out;
        }

        // Strike: the bearing of the boundary LINE. The normal points across it at the neighbour,
        // so the strike is the normal turned ninety degrees - which is what faultStrike* returns.
        double strike = compass(s.faultStrikeX(), s.faultStrikeZ());
        // A line has two ends and no preferred one, so strike is conventionally quoted in the
        // half-circle 000-180. Reporting 250 degrees where a geologist would write 070 would be a
        // small lie about what the instrument does; the word names the same end as the number.
        double quoted = strike % 180.0;

        out.add(Component.translatable(r.setting() == GroundReading.Setting.RIFT
                        ? "message.fts_geology.compass.rift" : "message.fts_geology.compass.fault",
                Component.translatable(typeKey(s.boundaryType())),
                String.format(Locale.ROOT, "%03.0f", quoted),
                bearing(quoted),
                String.valueOf(Math.round(s.faultDistance())),
                bearing(compass(s.faultNormalX(), s.faultNormalZ()))).withStyle(ChatFormatting.YELLOW));

        out.add(Component.translatable("message.fts_geology.compass.motion",
                String.format(Locale.ROOT, "%.2f", Math.abs(s.convergence()) * PlateSample.CM_PER_YEAR),
                Component.translatable(s.convergence() >= 0
                        ? "message.fts_geology.compass.closing"
                        : "message.fts_geology.compass.opening"),
                String.format(Locale.ROOT, "%.2f", s.shear() * PlateSample.CM_PER_YEAR)).withStyle(ChatFormatting.WHITE));

        if (r.setting().key() != null) {
            out.add(Component.translatable(r.setting().key()).withStyle(ChatFormatting.YELLOW));
        }

        // Past the fault zone the boundary has no activity to read here.
        if (s.onFault()) {
            out.add(Component.translatable("message.fts_geology.compass.activity",
                    String.valueOf(Math.round(s.stress() * 100)),
                    Component.translatable(activityKey(s.stress()))).withStyle(ChatFormatting.WHITE));
        }

        // A rift named where boundaries meet need not be the line the clocks go by: near either, say which one they do.
        if (!r.clocksOnBoundary() && Math.min(here.faultDistance(), s.faultDistance()) <= TRENCH_REACH) {
            out.add(Component.translatable("message.fts_geology.compass.past_elsewhere",
                    Component.translatable(typeKey(here.boundaryType())),
                    String.valueOf(Math.round(here.faultDistance())),
                    bearing(compass(here.faultNormalX(), here.faultNormalZ()))).withStyle(ChatFormatting.GRAY));
        }

        // The fault's past, read off the layers it broke: only in a trench dug across it, where they show.
        if (here.faultDistance() <= TRENCH_REACH) {
            // The ground's top round the trench, its rim: an open trench's own floor is the top of its column.
            int surface = Integer.MIN_VALUE;
            for (int dx = -3; dx <= 3; dx += 3) {
                for (int dz = -3; dz <= 3; dz += 3) {
                    surface = Math.max(surface, server.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz));
                }
            }
            if (y <= surface - TRENCH_DEPTH) {
                double[] c = com.jeladastudios.ftsgeology.quake.FaultClocks.cycle(server, x, z);
                if (c != null) {
                    out.add(Component.translatable("message.fts_geology.compass.cycle",
                            String.format(Locale.ROOT, "%.1f", c[0]), String.format(Locale.ROOT, "%.1f", c[1]),
                            String.valueOf(Math.round(100 * c[0] / c[1]))).withStyle(c[0] >= c[1] ? ChatFormatting.RED : ChatFormatting.AQUA));
                }
            } else {
                out.add(Component.translatable("message.fts_geology.compass.trench", TRENCH_DEPTH, TRENCH_REACH)
                        .withStyle(ChatFormatting.GRAY));
            }
        }
        return out;
    }

    /** How close to the line, and how deep under the ground's top, a trench reads the fault's past quakes. */
    private static final int TRENCH_REACH = 16, TRENCH_DEPTH = 3;

    /** A needle settling. Pitch rises with how live the ground is, so the tool has a feel to it. */
    private static void ping(ServerLevel level, Player player, float pitch) {
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 0.7f, Math.min(2.0f, pitch));
    }

    /** Compass bearing of a vector, degrees clockwise from north. Minecraft's north is -Z. */
    private static double compass(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        return deg < 0 ? deg + 360.0 : deg;
    }

    /** The sixteen-point rose, as a translatable component so it survives into other languages. */
    private static Component bearing(double degrees) {
        String[] points = {"n", "nne", "ne", "ene", "e", "ese", "se", "sse",
                           "s", "ssw", "sw", "wsw", "w", "wnw", "nw", "nnw"};
        int i = (int) Math.floor(((degrees % 360.0) + 360.0) % 360.0 / 22.5 + 0.5) % 16;
        return Component.translatable("direction.fts_geology." + points[i]);
    }

    private static String kindKey(com.jeladastudios.ftsgeology.tectonics.PlateKind kind) {
        return "plate.fts_geology." + kind.name().toLowerCase(Locale.ROOT);
    }

    private static String typeKey(FaultType type) {
        return "fault.fts_geology." + type.name().toLowerCase(Locale.ROOT);
    }

    /** How strongly the boundary works here, in words. It says nothing of when the fault last broke. */
    private static String activityKey(double stress) {
        if (stress >= 0.75) return "message.fts_geology.compass.activity_strong";
        if (stress >= 0.4) return "message.fts_geology.compass.activity_moderate";
        if (stress >= 0.15) return "message.fts_geology.compass.activity_weak";
        return "message.fts_geology.compass.activity_quiet";
    }
}
