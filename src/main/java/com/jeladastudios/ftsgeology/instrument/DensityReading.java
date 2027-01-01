// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.worldgen.OreOutcrops;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * The hammer's density reading, struck with the player crouched: not one mineral's system but how thick the ore lies in
 * the ground round about, a count of ore blocks against solid ones and no weighing, kind by kind -- precious metal, base
 * metal, iron, coal -- each as a grade from a trace to very rich, with where most of it lies and how deep. Coarser than
 * prospecting a mineral and wider: a survey for where to dig before anyone looks for the vein. The large bodies are read
 * farther.
 */
public final class DensityReading {

    private DensityReading() {}

    /** How far round and down the ground is read, and how thickly: every second block each way. */
    private static final int ACROSS = 40, UP = 8, DOWN = 64, STEP = 2;
    /** How far a large body is felt. */
    private static final int BODY_REACH = 160;

    /** The kinds of ore told apart. */
    private enum Group { PRECIOUS, BASE, IRON, COAL, OTHER }

    private static Group group(BlockState s) {
        String path = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        if (path.contains("gold") || path.contains("diamond") || path.contains("emerald") || path.contains("silver")
                || path.contains("platinum")) return Group.PRECIOUS;
        if (path.contains("copper") || path.contains("chalcopyrite") || path.contains("galena") || path.contains("cinnabar")
                || path.contains("malachite") || path.contains("azurite") || path.contains("lead") || path.contains("zinc")
                || ("_" + path + "_").contains("_tin_") || path.contains("nickel") || path.contains("porphyry")) return Group.BASE;
        if (path.contains("iron") || path.contains("magnetite") || path.contains("gossan")) return Group.IRON;
        if (path.contains("coal")) return Group.COAL;
        return Group.OTHER;
    }

    /** Reads the ground round a strike; whether anything heavy was found is handed back in {@code found[0]}. */
    public static List<Component> read(ServerLevel level, BlockPos at, boolean[] found) {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("density.fts_geology.header", ACROSS, DOWN).withStyle(ChatFormatting.GOLD));
        Group[] groups = Group.values();
        long[] count = new long[groups.length], sx = new long[groups.length], sy = new long[groups.length],
                sz = new long[groups.length];
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int floor = Math.max(level.getMinBuildHeight(), at.getY() - DOWN);
        int ceil = Math.min(level.getMaxBuildHeight() - 1, at.getY() + UP);
        long solid = 0;
        for (int dx = -ACROSS; dx <= ACROSS; dx += STEP) {
            for (int dz = -ACROSS; dz <= ACROSS; dz += STEP) {
                m.set(at.getX() + dx, at.getY(), at.getZ() + dz);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                for (int y = ceil; y >= floor; y -= STEP) {
                    BlockState s = level.getBlockState(m.setY(y));
                    if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                    solid++;
                    // A quartz vein is light: the gangue round the ore, not ore by weight.
                    if (RockTypes.display(s) != RockTypes.Rock.ORE || s.is(ModBlocks.QUARTZ_VEIN.get())) continue;
                    int g = group(s).ordinal();
                    count[g]++;
                    sx[g] += dx;
                    sy[g] += y - at.getY();
                    sz[g] += dz;
                }
            }
        }
        found[0] = false;
        for (int g = 0; g < groups.length; g++) {
            if (count[g] == 0) continue;
            found[0] = true;
            int dx = (int) Math.round(sx[g] / (double) count[g]), dy = (int) Math.round(sy[g] / (double) count[g]),
                    dz = (int) Math.round(sz[g] / (double) count[g]);
            double share = count[g] / (double) Math.max(1, solid);
            out.add(Component.translatable("density.fts_geology.group",
                    Component.translatable("density.fts_geology.group." + groups[g].name().toLowerCase(java.util.Locale.ROOT)),
                    Component.translatable("density.fts_geology.grade." + grade(share)),
                    String.format(java.util.Locale.ROOT, share < 0.01 ? "%.2f" : "%.1f", 100 * share), where(dx, dz), depth(dy))
                    .withStyle(ChatFormatting.YELLOW));
        }
        // The large bodies, by their mass, from farther off.
        if (OreOutcrops.active(level)) {
            for (OreOutcrops.Body b : OreOutcrops.near(level, at.getX(), at.getZ(), BODY_REACH)) {
                found[0] = true;
                int dx = b.x() - at.getX(), dz = b.z() - at.getZ();
                int top = b.kind() == OreOutcrops.Kind.PORPHYRY ? b.cy() : b.ground();
                out.add(Component.translatable("density.fts_geology.body",
                        Component.translatable("prospect.fts_geology.body.kind." + (b.kind() == OreOutcrops.Kind.PORPHYRY
                                ? "porphyry" : "reef")), where(dx, dz), depth(top - at.getY()))
                        .withStyle(ChatFormatting.YELLOW));
                break;
            }
        }
        if (!found[0]) out.add(Component.translatable("density.fts_geology.nothing").withStyle(ChatFormatting.GRAY));
        return out;
    }

    /** A grade from the share of the ground read that is of it: ore over most of the world is a fraction of a percent. */
    private static String grade(double share) {
        if (share < 0.001) return "trace";
        if (share < 0.005) return "poor";
        if (share < 0.015) return "moderate";
        if (share < 0.04) return "rich";
        return "very_rich";
    }

    private static Component where(int dx, int dz) {
        int across = (int) Math.round(Math.hypot(dx, dz));
        return across <= 3 ? Component.translatable("prospect.fts_geology.straight")
                : Component.translatable("prospect.fts_geology.across", across,
                        Component.translatable("prospect.fts_geology.dir." + Prospecting.bearing(dx, dz)));
    }

    private static Component depth(int dy) {
        return dy < 0 ? Component.translatable("prospect.fts_geology.below", DepthScale.format(-dy * DepthScale.readingMetresPerBlock()), -dy)
                : dy > 0 ? Component.translatable("prospect.fts_geology.above", dy)
                : Component.translatable("prospect.fts_geology.level");
    }
}
