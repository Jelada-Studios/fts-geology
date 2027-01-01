// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Locale;

/**
 * The relief world's ground as the noise router reads it: its height as the vanilla offset (for the biomes' depth and
 * the surface rules' preliminary surface), the climate's continentalness and erosion, and a final density that is
 * solid under the ground. The chunks themselves are filled straight from the tiles ({@link ReliefChunkGenerator}); the
 * router is there for what reads it the vanilla way -- the biome climate, the surface rules, the carvers' aquifer.
 */
public final class ReliefDensity implements DensityFunction.SimpleFunction {

    public enum Field { OFFSET, CONTINENTS, EROSION, FINAL, DEPTH }

    public static final MapCodec<ReliefDensity> DATA_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("field").forGetter(f -> f.field.name().toLowerCase(Locale.ROOT))
    ).apply(i, ReliefDensity::new));
    public static final KeyDispatchDataCodec<ReliefDensity> CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    private final Field field;

    public ReliefDensity(String field) {
        this.field = Field.valueOf(field.toUpperCase(Locale.ROOT));
    }

    @Override
    public double compute(FunctionContext ctx) {
        int x = ctx.blockX(), z = ctx.blockZ();
        // On the server's thread, away from any built tile: another mod's noise column or the climate's biome far off,
        // answered at the point and nothing built (see ServerThreadGround). No river is asked about there either.
        if (ServerThreadGround.atPoint(x, z)) {
            return switch (field) {
                case OFFSET -> (ServerThreadGround.ground(x, z) - 128.0) / 128.0;
                case CONTINENTS -> ServerThreadGround.continents(x, z);
                case EROSION -> ServerThreadGround.erosion(x, z);
                case FINAL -> (ServerThreadGround.ground(x, z) - ctx.blockY()) / 16.0;
                case DEPTH -> depth(ServerThreadGround.ground(x, z), ctx.blockY());
            };
        }
        // A search on the server's thread (a structure or a biome looked for) where no full tile is built: the exact
        // ground at the point and the light tile's fields, which are the full tile's.
        if (ServerThreadGround.searchPoint(x, z)) {
            return switch (field) {
                case OFFSET -> (ServerThreadGround.exactGround(x, z) - 128.0) / 128.0;
                case CONTINENTS -> ServerThreadGround.continents(x, z);
                case EROSION -> ServerThreadGround.erosion(x, z);
                case FINAL -> (ServerThreadGround.exactGround(x, z) - ctx.blockY()) / 16.0;
                case DEPTH -> depth(com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cut(x, z, ServerThreadGround.exactGround(x, z)), ctx.blockY());
            };
        }
        ReliefGround.Tile t = ReliefGround.tileAt(x, z);
        return switch (field) {
            case OFFSET -> (t.heightAt(x, z) - 128.0) / 128.0;
            case CONTINENTS -> t.continentsAt(x, z);
            case EROSION -> t.erosionAt(x, z);
            case FINAL -> (t.heightAt(x, z) - ctx.blockY()) / 16.0;
            // From the ground with the rivers cut in: read off the uncut ground, a channel's water lay "underground" for
            // the climate and its surface took a cave biome (see GeologyBiomeSource.reliefClimate).
            case DEPTH -> depth(com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cut(x, z, t.heightAt(x, z)), ctx.blockY());
        };
    }

    /** The height the deep dark keeps under. */
    private static final int DEEP_DARK_TOP = -24;

    /**
     * The biomes' depth: as vanilla's, a unit for every 128 blocks under the surface, but held under the deep dark's
     * 1.1 until the bottom of the world. Read from the surface alone, the deep dark filled every mountain from its
     * roots to 140 blocks under its slopes -- a dark, sculk-grown cavern country hundreds of blocks above where vanilla
     * keeps it, and its sculk patches most of the cost of decorating a mountain chunk. Over y -24 the cave biomes reach
     * down to the dripstone and lush caves' depth; the deep dark comes in under it, the bottom forty blocks of the
     * world. Under y 0 as vanilla has it, it lay under every range in this world, where most of the land is mountain,
     * and its sculk was a sixth of the cost of decorating a chunk.
     */
    public static double depth(double ground, int y) {
        double d = Math.max(-2.0, (ground - y) / 128.0);
        if (y >= DEEP_DARK_TOP) return Math.min(d, 0.95);
        return Math.min(d, 0.95 - (y - DEEP_DARK_TOP) / 40.0);
    }

    /** The router is wired: the relief world's ground is what the rivers are traced on, from now on. */
    @Override
    public DensityFunction mapAll(Visitor visitor) {
        com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.offerRelief();
        return visitor.apply(this);
    }

    @Override
    public double minValue() {
        return switch (field) {
            case OFFSET -> -1.5;
            case CONTINENTS -> -1.1;
            case EROSION -> -1.0;
            case FINAL -> -64.0;
            case DEPTH -> -2.0;
        };
    }

    @Override
    public double maxValue() {
        return switch (field) {
            case OFFSET -> 6.0;
            case CONTINENTS -> 1.0;
            case EROSION -> 1.0;
            case FINAL -> 64.0;
            case DEPTH -> 3.0;
        };
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
