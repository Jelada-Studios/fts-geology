// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.relief.NeckShape;
import com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.List;
import java.util.Set;

/**
 * Where {@code /geology find dike tp} sets a player down: at the foot of a dike's standing stretch, on its loose rock,
 * facing the wall. The arithmetic ({@link NeckShape#footholds}) picks the likeliest stretches, clear of the water by the
 * generator's own river distance; a valley's floor, a pond or the ground's own lie can still have worn the wall away
 * there, so each is looked at in the loaded world before anyone is set down, in turn, the first that passes taken
 * ({@link SiteTeleport.Probe}). Each look reads a few dozen columns of one loaded area, on the server thread.
 */
final class DikeLanding {

    private DikeLanding() {}

    /** How many footholds are tried at most: each loads its area (the later ones mostly the same chunks). */
    static final int TRIES = 8;
    /** How far round the foothold no water may stand at the surface, in blocks. */
    static final int DRY_REACH = 3;
    /** How far round the core's column its rock is looked for, in blocks (a line on the slant rounds either way). */
    static final int CORE_REACH = 1;
    /** How high the wall's top must stand over the foothold's ground, in blocks. */
    static final int WALL_OVER = 2;
    /** The steepest a player is set down looking up at the wall, in degrees. */
    static final float PITCH_MOST = 40f;

    /** The dike's own rock and the loose rock fallen from it, as VolcanicNecks lays them. */
    private static final Set<Block> DIKE_ROCK = Set.of(Blocks.BASALT, Blocks.POLISHED_BASALT, Blocks.SMOOTH_BASALT,
            Blocks.TUFF, Blocks.COBBLESTONE, Blocks.GRAVEL);

    /** A neck's footholds, the likeliest first. Pure arithmetic and the generator's rivers: safe off the server thread. */
    static List<NeckShape.Foothold> footholds(VolcanicNecks.Site n) {
        return NeckShape.footholds(n.shape(), VolcanicNecks::waterEdge, VolcanicNecks.FOOT_WATER, TRIES);
    }

    /**
     * Tries a neck's footholds in turn and sets the source's player down at the first that passes. Server thread. The
     * "nearest dike" line waits for the landing, so its coordinates are where the player stands, and its distance is
     * from the place the command was given at ({@code fromX}, {@code fromZ}).
     */
    static void request(CommandSourceStack source, ServerLevel level, VolcanicNecks.Site n, List<NeckShape.Foothold> holds,
                        int fromX, int fromZ) {
        SiteTeleport.request(source, level, new SiteTeleport.Probe() {
            @Override public int size() { return holds.size(); }
            @Override public int x(int i) { return holds.get(i).footX(); }
            @Override public int z(int i) { return holds.get(i).footZ(); }
            @Override public SiteTeleport.Landing check(ServerLevel l, int i) { return DikeLanding.check(l, holds.get(i), i); }
            @Override public void landed(CommandSourceStack s, int i, SiteTeleport.Landing at) {
                int away = (int) Math.round(Math.hypot(at.x() - fromX, at.z() - fromZ));
                s.sendSuccess(() -> Component.translatable("command.fts_geology.nearest_s_d_d_d_about_d_blocks_away",
                        "dike", at.x(), at.y(), at.z(), away).withStyle(ChatFormatting.GREEN), false);
                s.sendSuccess(() -> line(n, holds.get(i)), false);
            }
            @Override public void none(CommandSourceStack s) { DikeLanding.none(s, n); }
        });
    }

    /**
     * Whether a foothold passes in the loaded world, and where to stand: the foothold's own column holds no water and
     * none stands at the surface within {@link #DRY_REACH}; the dike's rock tops a column within {@link #CORE_REACH}
     * of the core's and stands {@link #WALL_OVER} or more over the foothold's ground; no tree stands on the foothold's
     * ground or over it ({@link Foot#tree}), so nobody is set down inside leaves. Null where it does not pass.
     */
    static SiteTeleport.Landing check(ServerLevel level, NeckShape.Foothold f, int index) {
        int fx = f.footX(), fz = f.footZ();
        int fy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fx, fz);
        BlockState under = level.getBlockState(new BlockPos(fx, fy - 1, fz));
        String why = null;
        if (!under.getFluidState().isEmpty()) why = "foot in water";
        if (why == null) why = Foot.tree(fy, level.getHeight(Heightmap.Types.MOTION_BLOCKING, fx, fz),
                under.is(BlockTags.LOGS) || under.is(BlockTags.LEAVES));
        for (int dx = -DRY_REACH; why == null && dx <= DRY_REACH; dx++) {
            for (int dz = -DRY_REACH; dz <= DRY_REACH; dz++) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, fx + dx, fz + dz);
                if (!level.getFluidState(new BlockPos(fx + dx, y - 1, fz + dz)).isEmpty()) {
                    why = "water at " + (fx + dx) + " " + (fz + dz);
                    break;
                }
            }
        }
        int top = Integer.MIN_VALUE;
        BlockState wall = null;
        if (why == null) {
            for (int dx = -CORE_REACH; dx <= CORE_REACH; dx++) {
                for (int dz = -CORE_REACH; dz <= CORE_REACH; dz++) {
                    int x = f.coreX() + dx, z = f.coreZ() + dz;
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    BlockState s = level.getBlockState(new BlockPos(x, y - 1, z));
                    if (DIKE_ROCK.contains(s.getBlock()) && y > top) {
                        top = y;
                        wall = s;
                    }
                }
            }
            if (wall == null) why = "no dike rock at the core";
            else if (top - fy < WALL_OVER) why = "wall only " + (top - fy) + " over the foot";
        }
        GeysersMod.LOGGER.info("Dike foothold {} at {} {} {} (core {} {}, stretch {} long at {} along): {}{}", index + 1,
                fx, fy, fz, f.coreX(), f.coreZ(), f.run(), f.along(), why == null ? "passes" : why,
                why == null ? ", wall top " + top + " " + wall.getBlock() + ", foot on " + under.getBlock() : "");
        if (why != null) return null;
        // Looking up at the wall's top from the eyes, two or three blocks off.
        double off = Math.hypot(f.coreX() - fx, f.coreZ() - fz);
        float pitch = (float) -Math.toDegrees(Math.atan2(top - (fy + 1.6), Math.max(1.0, off)));
        pitch = Math.max(-PITCH_MOST, Math.min(0f, pitch));
        return new SiteTeleport.Landing(fx, fy, fz, f.yaw(), pitch);
    }

    /** The pure part of the look at a foothold, apart so it can be tested without the game's blocks. */
    static final class Foot {
        private Foot() {}

        /**
         * Why a foothold is no place to stand because of a tree, or null: its ground ({@code groundTop}, the height
         * without leaves) is a log or leaves ({@code onTree}), or leaves hang over it ({@code blockingTop}, the height
         * with leaves, stands higher), which would put the player inside them.
         */
        static String tree(int groundTop, int blockingTop, boolean onTree) {
            if (onTree) return "foot on a tree";
            if (blockingTop > groundTop) return "leaves over the foot";
            return null;
        }
    }

    /** The dike a foothold is by: how many the neck has, how long this one runs, wall or low ridge, how high. */
    static Component line(VolcanicNecks.Site n, NeckShape.Foothold f) {
        NeckShape.Dike k = f.dike();
        return Component.translatable("command.fts_geology.find.dike",
                n.shape().dikes().length, (int) Math.round(k.length()), n.x(), n.z(),
                Component.translatable(k.wall() ? "command.fts_geology.find.dike.wall"
                        : "command.fts_geology.find.dike.ridge"),
                (int) Math.round(k.crest()), f.along()).withStyle(ChatFormatting.GREEN);
    }

    /** Says that no foothold by the neck's dikes stands clear of the water. */
    static void none(CommandSourceStack source, VolcanicNecks.Site n) {
        GeysersMod.LOGGER.info("No dry foothold by the dikes of the neck at {} {}", n.x(), n.z());
        source.sendFailure(Component.translatable("command.fts_geology.find.dike.none", n.shape().dikes().length,
                n.x(), n.z()));
    }
}
