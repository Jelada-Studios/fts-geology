// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraftforge.common.Tags;

/**
 * The colours of the start place's map (round 416): the biome's own grass, darker under trees, sand, red rock or snow
 * where those lie; bare grey on what is steep; the sea bluer the deeper it is; lit from the north-west as printed maps
 * are. Colours in and out are 0xRRGGBB, but for {@link #dot}, which gives the order a picture keeps them in.
 */
final class StartMapColours {

    private StartMapColours() {}

    private static final int SAND = 0xDCCB91, RED_SAND = 0xC0703A, SNOW = 0xDDE6EC, ROCK = 0x8C8A85, ASH = 0x6B625C;
    private static final int SHALLOW = 0x6FB3D2, DEEP = 0x1E4577, RIVER = 0x2F7FC4;
    /** The mod's two woods that turn, as their crowns are and not as the grass under them. */
    private static final int LARCH = 0xC98A35, AUTUMN = 0xB8603A;
    /** The same two where the player has the leaves green ({@link ClientLeafHues#summer}). */
    private static final int LARCH_GREEN = 0x6A9150, AUTUMN_GREEN = 0x5C8A42;
    /** Land of no biome of its own. */
    static final int PLAIN = 0x8FB573;
    /** How deep the sea has to be for its darkest blue, blocks. */
    private static final double DEEPEST = 110;

    private static final ResourceKey<Biome> LARCH_FOREST = own("larch_forest"), AUTUMN_FOREST = own("autumn_forest");

    private static ResourceKey<Biome> own(String name) {
        return ResourceKey.create(Registries.BIOME, new ResourceLocation(GeysersMod.MODID, name));
    }

    /**
     * The colour of level ground with this biome; 0 for a river's or a sea's biome, which the climate gives to thin lines
     * on dry land and the world's own rivers and shores take back.
     */
    static int of(Holder<Biome> biome, int x, int y, int z) {
        if (biome.is(BiomeTags.IS_RIVER) || biome.is(BiomeTags.IS_OCEAN)) return 0;
        Biome b = biome.value();
        if (b.coldEnoughToSnow(new BlockPos(x, y, z)) || biome.is(Biomes.ICE_SPIKES)) return SNOW;
        if (biome.is(BiomeTags.IS_BADLANDS)) return RED_SAND;
        if (biome.is(BiomeTags.IS_BEACH) || biome.is(Biomes.DESERT) || biome.is(Tags.Biomes.IS_DESERT)) return SAND;
        if (biome.is(LARCH_FOREST)) return ClientLeafHues.summer() ? LARCH_GREEN : LARCH;
        if (biome.is(AUTUMN_FOREST)) return ClientLeafHues.summer() ? AUTUMN_GREEN : AUTUMN;
        int grass = b.getGrassColor(x, z) & 0xFFFFFF;
        if (biome.is(BiomeTags.IS_JUNGLE)) return shade(grass, 0.62);
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA)) return shade(grass, 0.72);
        if (biome.is(Tags.Biomes.IS_SWAMP)) return shade(grass, 0.8);
        return Math.max(1, grass);
    }

    /** Land by its height alone, for the sketch drawn before the biomes can be asked: green low, brown high, then white. */
    static int height(double ground) {
        double h = ground - ReliefGround.SEA;
        if (h < 120) return mix(0x9DBB7C, 0xC9BE8C, Math.max(0, h) / 120);
        if (h < 320) return mix(0xC9BE8C, 0xA08A74, (h - 120) / 200);
        return mix(0xA08A74, SNOW, Math.min(1, (h - 320) / 200));
    }

    /**
     * One finished dot, in a picture's own order (0xAABBGGRR).
     *
     * @param base  the level ground's colour, 0 where none was asked for (the sea)
     * @param fall  how much the ground rises to the south-east, blocks a block: a slope that faces the light
     * @param steep how steep it is, whichever way
     * @param line  a plate border's kind and one, 0 off the borders
     * @param dot   blocks a dot covers: the wider, the flatter every slope reads, and the more it is brought out
     */
    static int dot(double ground, int base, double fall, double steep, boolean water, boolean cone, byte line, int dot) {
        int c;
        double bring = Math.min(3.2, 0.9 + 0.35 * Math.log(Math.max(1, dot / 4.0)) / Math.log(2));
        if (ground < ReliefGround.SEA) {
            c = mix(SHALLOW, DEEP, Math.sqrt(Math.min(1, (ReliefGround.SEA - ground) / DEEPEST)));
            c = shade(c, 1 + clamp(fall * bring * 0.35, 0.18));
        } else if (water) {
            c = RIVER;
        } else {
            c = base == 0 ? PLAIN : base;
            if (cone) c = mix(c, ASH, 0.45);
            c = mix(c, ROCK, Math.max(0, Math.min(0.75, (steep * Math.sqrt(bring) - 0.9) * 0.9)));
            // Ever less for each step steeper, so that a steep country keeps its forms and does not fall into two tones.
            double light = fall * bring * 0.8 / (0.6 + Math.abs(fall * bring * 0.8));
            c = shade(c, 1 + light * (light > 0 ? 0.24 : 0.5));
        }
        if (line > 0) c = mix(c, border(FaultType.values()[line - 1]), 0.8);
        return 0xFF000000 | (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF;
    }

    /** The colour a plate border of this kind is drawn in. */
    static int border(FaultType type) {
        return switch (type) {
            case DIVERGENT -> 0xF2A33A;
            case CONVERGENT_SUBDUCTION -> 0xD6362B;
            case CONVERGENT_COLLISION -> 0x9A4FD0;
            case TRANSFORM -> 0xF4EB49;
            case INTERIOR -> 0xC8C8C8;
        };
    }

    private static double clamp(double v, double most) {
        return Math.max(-most, Math.min(most, v));
    }

    static int shade(int c, double by) {
        int r = (int) Math.min(255, (c >> 16 & 0xFF) * by), g = (int) Math.min(255, (c >> 8 & 0xFF) * by), b = (int) Math.min(255, (c & 0xFF) * by);
        return Math.max(1, r << 16 | g << 8 | b);
    }

    static int mix(int a, int b, double t) {
        int r = (int) ((a >> 16 & 0xFF) * (1 - t) + (b >> 16 & 0xFF) * t);
        int g = (int) ((a >> 8 & 0xFF) * (1 - t) + (b >> 8 & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return r << 16 | g << 8 | bl;
    }
}
