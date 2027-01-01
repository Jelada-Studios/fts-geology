// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.SurfaceSystem;
import net.minecraftforge.common.Tags;

/**
 * What the skirt and the lower flank of a large stratovolcano or shield wear, by the country they stand in
 * ({@link WorldgenRevision#VOLCANO_SKIRTS}), and what becomes of the ground they bury.
 *
 * <p>A large volcano grassed over below its tree line whatever stood round it: one at the edge of the badlands turned a
 * kilometre of banded clay to lawn, with its soil a step over the clay. Here each column asks the climate it stands in,
 * from the generator's own biomes and never from a painted chunk: banded terracotta and red sand in the badlands, sand
 * and sandstone in the desert, podzol, gravel and coarse earth among the grass where it snows; anywhere else the cone's
 * own rules stand. Where two climates meet the line between them is asked at a place pushed about by three sizes of
 * noise, so the one runs into the other in bays and islands over some tens of blocks. Towards the skirt's outer edge the
 * push dies away, and the skirt's cover meets the ground's own.</p>
 *
 * <p>The old surface under the mountain (its grass, soil, sand, clay, snow) becomes the rock the country is made of, with
 * a baked contact of tuff and burnt clay on top, one to three blocks thick. Under the thin rim only the sod goes, to
 * earth; from there in the turned rock goes down in one slanting face, gently uneven ({@link #turned}).</p>
 */
final class SkirtCover {
    private SkirtCover() {}

    /** The climates the cover tells apart; {@link #PLAIN} leaves the cone's own rules. */
    enum Zone { PLAIN, BADLANDS, DESERT, COLD }

    /** Which countries a volcano's skirt lies in, sixteen bearings asked half way out on it, for the cone survey. */
    static String summary(Ctx c) {
        if (c.skirt == null) return "";
        int[] n = new int[Zone.values().length];
        double r = c.coneBaseR + 0.4 * c.apronLen;
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * i / 8.0;
            n[zone(c, c.x + (int) Math.round(r * Math.cos(a)), c.baseY, c.z + (int) Math.round(r * Math.sin(a)), 0.0).ordinal()]++;
        }
        return String.format(java.util.Locale.ROOT, ", skirt %d to %d blocks out: %d badlands, %d desert, %d cold, %d plain",
                (int) c.coneBaseR, (int) (c.coneBaseR + c.apronLen), n[1], n[2], n[3], n[0]);
    }

    /** What lies on top, before it is a block. {@link #BANDS} is the badlands' banded clay, its colour by the height. */
    enum Cover { GRASS, PODZOL, COARSE_DIRT, GRAVEL, SAND, SANDSTONE, RED_SAND, CLAY, BANDS, TUFF }

    /** How far the lines between climates are pushed about, in blocks, by noises of 52, 13 and 5 blocks. */
    private static final double PUSH = 26.0, PUSH_FINE = 10.0, PUSH_GRAIN = 4.0;
    /** The height over the old ground up to which, about, only its sod is turned: the thin rim. */
    static final double RIM = 2.0;
    /** How deep the old surface is followed down: the badlands are clay from their tops to the sea. */
    private static final int DEEPEST = 220;

    /** How much deeper it is followed for every block of mountain over the thin rim. */
    private static final double WEDGE = 9.0;
    /** How far the face it ends on wanders up and down, in blocks, by noises of 15 and 5 blocks. */
    private static final double FACE = 4.0, FACE_FINE = 1.5;

    /** The height of mountain over which the old surface is followed to the bottom whatever the fraction of a block. */
    static final double WHOLLY = RIM + (DEEPEST + FACE + FACE_FINE) / WEDGE;

    /** Whether a plan's volcano wears a skirt of its country: a large stratovolcano or shield of the world's own, on land. */
    static boolean on(Ctx c) {
        return c.natural && c.isle == null && c.size == VolcanoSize.LARGE
                && (c.type == VolcanoType.STRATOVOLCANO || c.type == VolcanoType.SHIELD)
                && WorldgenRevision.has(WorldgenRevision.VOLCANO_SKIRTS);
    }

    /** The world's own biomes and clay bands, asked anywhere without a chunk. */
    static final class Ground {
        private final BiomeSource biomes;
        private final Climate.Sampler sampler;
        private final SurfaceSystem surface;
        /** The answers last given a thread, by quart: a chunk asks for a few dozen of them, column by column. */
        private final ThreadLocal<Memo> memo = ThreadLocal.withInitial(Memo::new);

        private static final class Memo {
            final long[] keys = new long[256];
            final Zone[] zones = new Zone[256];
        }

        private Ground(ServerLevel level) {
            biomes = level.getChunkSource().getGenerator().getBiomeSource();
            sampler = level.getChunkSource().randomState().sampler();
            surface = level.getChunkSource().randomState().surfaceSystem();
        }

        /** The badlands' banded clay at a block. */
        BlockState band(int x, int y, int z) {
            return surface.getBand(x, y, z);
        }

        private Zone zone(int x, int y, int z) {
            int qx = QuartPos.fromBlock(x), qy = QuartPos.fromBlock(y), qz = QuartPos.fromBlock(z);
            long key = BlockPos.asLong(qx, qy, qz);
            Memo m = memo.get();
            int k = (int) (com.jeladastudios.ftsgeology.util.SeedHash.hash(key, qx, qz, 0x5C17L) & 255);
            Zone known = m.zones[k];
            if (known != null && m.keys[k] == key) return known;
            Holder<Biome> b = biomes.getNoiseBiome(qx, qy, qz, sampler);
            Zone zone = b.is(BiomeTags.IS_BADLANDS) ? Zone.BADLANDS : b.is(Tags.Biomes.IS_DESERT) ? Zone.DESERT
                    : b.value().coldEnoughToSnow(new BlockPos(x, y + 1, z)) ? Zone.COLD : Zone.PLAIN;
            m.keys[k] = key;
            m.zones[k] = zone;
            return zone;
        }
    }

    private record Kept(java.lang.ref.WeakReference<ServerLevel> level, Ground ground) {}

    private static volatile Kept kept;

    /** The world's ground, made once a world. */
    static Ground of(ServerLevel level) {
        Kept k = kept;
        if (k == null || k.level.get() != level) kept = k = new Kept(new java.lang.ref.WeakReference<>(level), new Ground(level));
        return k.ground;
    }

    /**
     * The climate a column's cover follows, its top block at {@code y}. {@code loose} 0 to 1: how far the lines between
     * climates are pushed about here, nothing at the skirt's outer edge.
     */
    static Zone zone(Ctx c, int gx, int y, int gz, double loose) {
        Ground g = c.skirt;
        if (g == null) return Zone.PLAIN;
        if (loose <= 0.0) return g.zone(gx, y, gz);
        double px = PUSH * ValueNoise.noise(gx + 5501, gz - 1207, 52.0) + PUSH_FINE * ValueNoise.noise(gx - 733, gz + 3907, 13.0)
                + PUSH_GRAIN * ValueNoise.noise(gx + 2203, gz + 151, 5.0);
        double pz = PUSH * ValueNoise.noise(gx - 4159, gz + 2311, 52.0) + PUSH_FINE * ValueNoise.noise(gx + 3067, gz - 509, 13.0)
                + PUSH_GRAIN * ValueNoise.noise(gx - 1801, gz - 2707, 5.0);
        double w = Math.min(1.0, loose);
        return g.zone(gx + (int) Math.round(w * px), y, gz + (int) Math.round(w * pz));
    }

    /**
     * The cover of a climate, by two noises of the column in -1..1 (so the shares come in patches) and how much of the
     * mountain's own ash and sand lies in it, {@code up}: 0 at the skirt's outer edge, 1 on the flank. Green country
     * is grass with patches of podzol and bare earth: picked column by column, as the cones' own skin had it, the ground
     * was speckled all over.
     */
    static Cover cover(Zone zone, double broad, double fine, double up) {
        return switch (zone) {
            case PLAIN -> fine > 0.70 - 0.10 * up ? Cover.COARSE_DIRT
                    : broad > 0.58 - 0.16 * up ? Cover.PODZOL : Cover.GRASS;
            case BADLANDS -> fine < -0.80 + 0.22 * up ? Cover.TUFF
                    : fine > 0.76 - 0.16 * up ? Cover.COARSE_DIRT
                    : broad > 0.34 - 0.30 * up ? Cover.RED_SAND
                    : broad < -0.40 + 0.22 * up ? Cover.CLAY : Cover.BANDS;
            case DESERT -> fine < -0.80 + 0.22 * up ? Cover.TUFF
                    : fine > 0.78 - 0.16 * up ? Cover.COARSE_DIRT
                    : broad < -0.46 + 0.18 * up ? Cover.SANDSTONE : Cover.SAND;
            case COLD -> fine > 0.64 - 0.10 * up ? Cover.GRAVEL
                    : fine < -0.62 + 0.10 * up ? Cover.COARSE_DIRT
                    : broad > 0.22 ? Cover.PODZOL : Cover.GRASS;
        };
    }

    /** A column's cover at {@code y} as a block; null where the country is not known. {@code up} as in {@link #cover}. */
    static BlockState at(Ctx c, int gx, int y, int gz, double loose, double up) {
        return c.skirt == null ? null : block(c, coverAt(c, gx, y, gz, loose, up), gx, y, gz);
    }

    /**
     * The same cover as the far view keeps it, a block's name; the banded clay by a name of its own ({@link #BANDED}), since
     * its colour is the height's and the far view reads heights between the columns it asks. Null where {@link #at} is.
     */
    static String shownAt(Ctx c, int gx, int y, int gz, double loose, double up) {
        if (c.skirt == null) return null;
        Cover cover = coverAt(c, gx, y, gz, loose, up);
        return cover == Cover.BANDS ? BANDED
                : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block(c, cover, gx, y, gz).getBlock()).toString();
    }

    /** What the far view calls the badlands' banded clay before its height is known: no block's name. */
    public static final String BANDED = com.jeladastudios.ftsgeology.worldgen.map.ClayBands.NAME;

    private static Cover coverAt(Ctx c, int gx, int y, int gz, double loose, double up) {
        Zone zone = zone(c, gx, y, gz, loose);
        // Asked along lines turned off the world's own, with a finer noise in it: the patches had the grid's square corners.
        int u = Mth.floor(gx * 0.813 + gz * 0.582), v = Mth.floor(gz * 0.813 - gx * 0.582);
        int p = Mth.floor(gx * 0.423 - gz * 0.906), q = Mth.floor(gz * 0.423 + gx * 0.906);
        double broad = 0.64 * ValueNoise.noise(u + 2711, v - 911, 19.0) + 0.24 * ValueNoise.noise(p - 1093, q + 677, 7.0)
                + 0.12 * ValueNoise.noise(gx + 419, gz - 1511, 2.6);
        double fine = 0.74 * ValueNoise.noise(p - 3301, q + 1409, 9.0) + 0.38 * ValueNoise.noise(u + 191, v + 4001, 4.0)
                + 0.14 * ValueNoise.noise(gx - 2017, gz + 83, 2.2);
        return cover(zone, broad, fine, up);
    }

    private static BlockState block(Ctx c, Cover cover, int gx, int y, int gz) {
        return switch (cover) {
            case GRASS -> Blocks.GRASS_BLOCK.defaultBlockState();
            case PODZOL -> Blocks.PODZOL.defaultBlockState();
            case COARSE_DIRT -> Blocks.COARSE_DIRT.defaultBlockState();
            case GRAVEL -> Blocks.GRAVEL.defaultBlockState();
            case SAND -> Blocks.SAND.defaultBlockState();
            case SANDSTONE -> Blocks.SANDSTONE.defaultBlockState();
            case RED_SAND -> Blocks.RED_SAND.defaultBlockState();
            case CLAY -> Blocks.TERRACOTTA.defaultBlockState();
            case BANDS -> c.skirt.surface.getBand(gx, y, gz);
            case TUFF -> Blocks.TUFF.defaultBlockState();
        };
    }

    /**
     * The soil {@code under} blocks under a cover at the top: the banded clay under the badlands' sand and clay, sand on
     * sandstone in the desert, earth under grass and the rest; null under the soil, where the mountain's rock begins.
     */
    static BlockState soil(Ctx c, BlockState cover, int gx, int y, int gz, int under) {
        int deep = 2 + (ValueNoise.noise(gx + 907, gz + 2089, 9.0) > 0.1 ? 1 : 0);
        if (cover.is(Blocks.RED_SAND) || cover.is(BlockTags.TERRACOTTA)) {
            return under > deep + 1 ? null : c.skirt == null ? Blocks.TERRACOTTA.defaultBlockState() : c.skirt.surface.getBand(gx, y, gz);
        }
        if (cover.is(Blocks.SAND) || cover.is(Blocks.SANDSTONE)) {
            return under > deep + 1 ? null : (under == 1 && cover.is(Blocks.SAND) ? Blocks.SAND : Blocks.SANDSTONE).defaultBlockState();
        }
        return under <= deep && cover.is(BlockTags.DIRT) ? Blocks.DIRT.defaultBlockState() : null;
    }

    /** What the far view draws under a cover: the soil of {@link #soil}. */
    static String soilUnder(String surface) {
        if (surface.equals("minecraft:red_sand") || surface.endsWith("terracotta")) return "minecraft:terracotta";
        if (surface.equals("minecraft:sand") || surface.equals("minecraft:sandstone")) return "minecraft:sandstone";
        return surface.equals("minecraft:grass_block") || surface.equals("minecraft:podzol") || surface.equals("minecraft:coarse_dirt")
                ? "minecraft:dirt" : "minecraft:tuff";
    }

    /** Lays the soil under a column's cover down to {@code above}, exclusive. */
    static void lay(LevelAccessor level, Ctx c, int gx, int top, int gz, BlockState cover, int above) {
        for (int y = top - 1; y > above; y--) {
            BlockState s = soil(c, cover, gx, y, gz, top - y);
            if (s == null) return;
            VolcanoSummit.setRock(level, new BlockPos(gx, y, gz), s);
        }
    }

    /** Whether a block is a surface's: what lies on the country's rock, and in the badlands and deserts what it is made of. */
    static boolean oldSurface(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA) || s.is(Tags.Blocks.SANDSTONE)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)
                || s.is(BlockTags.ICE);
    }

    /** How thick the baked contact under the mountain is at a column: one to three blocks. */
    static int contact(int gx, int gz) {
        return 1 + Mth.clamp((int) Math.floor(1.5 + 1.9 * ValueNoise.noise(gx + 401, gz - 3109, 11.0)), 0, 2);
    }

    /** The contact's block: tuff with the clay the mountain's heat baked in it, in lumps. */
    static BlockState baked(int gx, int y, int gz) {
        double n = ValueNoise.noise3D(gx + 77, y, gz - 77, 4.0, 2.5);
        return (n > 0.22 ? Blocks.TERRACOTTA : n < -0.55 ? Blocks.BROWN_TERRACOTTA : Blocks.TUFF).defaultBlockState();
    }

    /**
     * How deep under the old ground the turned rock goes at a column with {@code over} blocks of the mountain on it, both
     * to a fraction of a block; under one, only the sod is turned. Worked out from whole blocks, it jumped by nine at
     * every block the mountain or the ground rose, and the face stood in stripes.
     */
    static double turned(int gx, int gz, double over) {
        if (over <= 0.0) return 0.0;
        return WEDGE * (over - RIM) + FACE * ValueNoise.noise(gx - 2203, gz + 1747, 15.0) + FACE_FINE * ValueNoise.noise(gx + 1303, gz + 577, 5.0);
    }

    /**
     * Turns the old surface under a column to the country's rock, from its top block down, the old ground at {@code at}
     * to a fraction of a block, with {@code over} blocks of the mountain on it, as finely. Under the rim ({@link #RIM})
     * only sod and snow go, to earth.
     */
    static void bury(LevelAccessor level, int gx, double at, int gz, double over) {
        if (over <= 0.0) return;
        int ground = (int) Math.floor(at);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(gx, ground, gz);
        double deep = turned(gx, gz, over);
        if (deep < 1.0) {
            BlockState s = level.getBlockState(m);
            if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.SNOW_BLOCK)) {
                VolcanoSummit.setRock(level, m, Blocks.DIRT.defaultBlockState());
            }
            return;
        }
        int baked = Math.min(contact(gx, gz), (int) deep);
        // Deeper with every block of mountain over it: the edge of the turned rock goes down at a slant, no wall of stripes.
        int least = Math.max(level.getMinBuildHeight() + 6, (int) Math.ceil(at - Math.min(DEEPEST, deep)));
        boolean rocks = com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get();
        long seed = TerrainContext.seed();
        Lithology.Column rock = null;
        Lithology.Cursor cursor = null;
        for (int y = ground; y >= least; y--) {
            BlockState s = level.getBlockState(m.set(gx, y, gz));
            boolean surface = oldSurface(s);
            if (y > ground - baked) {
                if (!surface && !s.is(BlockTags.BASE_STONE_OVERWORLD)) return;
                VolcanoSummit.setRock(level, m, baked(gx, y, gz));
                continue;
            }
            if (!surface) return;
            BlockState host = null;
            if (rocks) {
                if (rock == null) {
                    rock = Lithology.column(seed, TerrainContext.params(), gx, gz);
                    cursor = new Lithology.Cursor();
                }
                host = LithologyRule.deep(seed, rock, gx, y, gz, ground, cursor);
            }
            if (host == null) host = Blocks.STONE.defaultBlockState();
            // The country's own rock already, a sandstone or a red bed: nothing of the surface is left under it.
            if (host.is(s.getBlock())) return;
            VolcanoSummit.setRock(level, m, host);
        }
    }
}
