// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes;
import com.jeladastudios.ftsgeology.mixin.SurfaceContextInvoker;
import com.jeladastudios.ftsgeology.worldgen.terrain.OverworldSurfaceRule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.minecraft.world.level.levelgen.WorldGenerationContext;

import java.util.concurrent.atomic.LongAdder;

/**
 * Alex's Caves' own ground in its cave biomes, in the relief world (MOD_CAVE_BIOMES, round 352). That mod dresses its
 * caves with surface rules: the magnetic caves' galena, the primordial caves' limestone with sandstone bands and grass
 * on the floors, the toxic caves' radrock, the abyssal chasm's abyssmarine, the forlorn hollows' guanostone and
 * coprolith, the candy cavity's cake with chocolate bands and floors. In vanilla's world the surface pass walks every
 * column to the bottom of the world while every block under the ground is still stone, and those rules, asked first,
 * turn the whole of each such biome into that mod's rock. The relief world's pass is not the same: it asks for one
 * biome a column, the one at the top (ReliefChunkGenerator.ColumnBiomes), and stops a band under the ground, where the
 * fill has already laid the deep rock; and its caves are the carvers', cut after it. So none of those rules ever fired,
 * and a cave biome found by its name was the relief world's own stone with that mod's features in it.
 *
 * <p>Here, after the carvers, the chunks that hold one of those biomes are walked again, from the top of the highest
 * quart of them down to the bottom of the lowest: each column as vanilla's pass walks it (the stone over each block, the
 * water over it, the stone under it to the next cave), each block of rock where a cave biome may lie asked of the
 * pack's own overworld rule (OverworldSurfaceRule, which carries that mod's rules: merged by Citadel, or registered with
 * TerraBlender) with the biome at that very block, as the game blurs it from the chunk's quarts, and only where that biome is
 * one of that mod's. The rock the fill lays deep is what is taken (the overworld's base stone, the mod's rocks and basalt); ores
 * and the rest come later, with the features, on that rock as on vanilla's. The carvers' caves being cut by then, the
 * floors and ceilings the rules lay go on the caves' own floors and ceilings. Every other chunk is asked only whether a
 * section's biomes hold one, and in a world without that mod, or made before, nothing here runs.</p>
 */
final class CaveBiomeGround {

    private CaveBiomeGround() {}

    private static final LongAdder CHUNKS = new LongAdder(), NANOS = new LongAdder();

    /** The rule laid, for the biomes it was made for: Alex's Caves' biomes, the pack's overworld rule on them. */
    private static volatile Object[] rule;

    /**
     * How many blocks of stone over a block are counted when the walk starts under the top of its column: the rules ask
     * after a few at most (a floor is the first, the band under it as deep as the surface's depth), so a run of stone
     * longer than this is as good as any longer one.
     */
    static final int STONE_OVER = 64;

    /** Lays the ground of Alex's Caves' biomes in a chunk of the relief world just carved. See the class. */
    static void lay(net.minecraft.world.level.chunk.ChunkGenerator generator, ChunkAccess chunk, RandomState random) {
        ResourceKey<Biome>[] caves = AlexsCavesBiomes.caves();
        if (caves == null) return;
        long t0 = System.nanoTime();
        // Which quarts of the chunk, by height, hold one of the biomes: nearly always none, read off each section's
        // palette first.
        LevelChunkSection[] sections = chunk.getSections();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = 0; i < sections.length; i++) {
            if (!sections[i].getBiomes().maybeHas(AlexsCavesBiomes::isCave)) continue;
            int base = QuartPos.fromSection(chunk.getMinSection() + i);
            for (int qy = 0; qy < 4; qy++) {
                for (int qx = 0; qx < 4; qx++) {
                    for (int qz = 0; qz < 4; qz++) {
                        if (!AlexsCavesBiomes.isCave(sections[i].getNoiseBiome(qx, qy, qz))) continue;
                        lo = Math.min(lo, base + qy);
                        hi = Math.max(hi, base + qy);
                    }
                }
            }
        }
        if (lo > hi) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        Registry<Biome> registry = server.registryAccess().registryOrThrow(Registries.BIOME);
        Quarts quarts = new Quarts(chunk, lo - 1, hi + 1);
        BiomeManager biomes = new BiomeManager(quarts, BiomeManager.obfuscateSeed(Relief.seed()));
        NoiseChunk noise = chunk.getOrCreateNoiseChunk(c -> {
            throw new IllegalStateException("the surface makes the noise chunk");
        });
        SurfaceRules.Context context = SurfaceContextInvoker.fts_geology$create(random.surfaceSystem(), random, chunk, noise,
                biomes::getBiome, registry, new WorldGenerationContext(generator, chunk));
        SurfaceRules.SurfaceRule rules = ruleFor(caves).apply(context);
        SurfaceContextInvoker moved = (SurfaceContextInvoker) (Object) context;

        int bottom = chunk.getMinBuildHeight();
        int[] span = blocks(lo, hi);
        int yLow = Math.max(bottom, span[0]);
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = minX + dx, z = minZ + dz;
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, dx, dz) + 1;
                int start = Math.min(top, span[1]);
                if (start < yLow) continue;
                // Where the walk from the top would be on reaching the start: the stone over it, and the water over
                // that stone.
                int stone = 0, water = Integer.MIN_VALUE, y = start + 1;
                while (y <= top && stone < STONE_OVER && solid(state(chunk, sections, dx, y, dz))) {
                    stone++;
                    y++;
                }
                if (stone < STONE_OVER && y <= top && fluid(state(chunk, sections, dx, y, dz))) {
                    while (y <= top && fluid(state(chunk, sections, dx, y, dz))) y++;
                    water = y;
                }
                moved.fts_geology$updateXZ(x, z);
                int ceiling = Integer.MAX_VALUE;
                for (y = start; y >= yLow; y--) {
                    BlockState old = state(chunk, sections, dx, y, dz);
                    if (old.isAir()) {
                        stone = 0;
                        water = Integer.MIN_VALUE;
                        continue;
                    }
                    if (!old.getFluidState().isEmpty()) {
                        if (water == Integer.MIN_VALUE) water = y + 1;
                        continue;
                    }
                    if (ceiling >= y) {
                        ceiling = bottom;
                        for (int y2 = y - 1; y2 >= bottom; y2--) {
                            if (!solid(state(chunk, sections, dx, y2, dz))) {
                                ceiling = y2 + 1;
                                break;
                            }
                        }
                    }
                    stone++;
                    if (!rock(old) || !quarts.mayBeCave(x, y, z)) continue;
                    moved.fts_geology$updateY(stone, y - ceiling + 1, water, x, y, z);
                    BlockState now = rules.tryApply(x, y, z);
                    if (now != null && now != old) chunk.setBlockState(at.set(x, y, z), now, false);
                }
            }
        }
        CHUNKS.increment();
        NANOS.add(System.nanoTime() - t0);
    }

    /**
     * The blocks whose biome may be one of a run of quarts, lowest and highest, by height: the game's biome at a block is
     * one of the eight quarts round the point two blocks under and west and north of it (BiomeManager), so a quart's
     * biome reaches two blocks under its own and five over.
     */
    static int[] blocks(int lowQuart, int highQuart) {
        return new int[] {QuartPos.toBlock(lowQuart) - 2, QuartPos.toBlock(highQuart) + 5};
    }

    /** The lower of the two quarts, along one axis, whose biome the game may give a block (see {@link #blocks}). */
    static int nearQuart(int block) {
        return (block - 2) >> 2;
    }

    /** The rule for these biomes, made once a world. */
    private static SurfaceRules.RuleSource ruleFor(ResourceKey<Biome>[] caves) {
        Object[] held = rule;
        if (held != null && held[0] == caves) return (SurfaceRules.RuleSource) held[1];
        SurfaceRules.RuleSource made = SurfaceRules.ifTrue(SurfaceRules.isBiome(caves), new OverworldSurfaceRule());
        rule = new Object[] {caves, made};
        return made;
    }

    /** Rock the fill lays deep, which the rules may take: vanilla's base stone and the mod's rocks, and basalt's kind. */
    private static boolean rock(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT)
                || s.is(Blocks.BLACKSTONE) || s.is(Blocks.SANDSTONE) || s.is(Blocks.CALCITE);
    }

    /** What vanilla's surface pass counts as stone: anything not air and holding no fluid. */
    private static boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty();
    }

    private static boolean fluid(BlockState s) {
        return !s.isAir() && !s.getFluidState().isEmpty();
    }

    private static BlockState state(ChunkAccess chunk, LevelChunkSection[] sections, int dx, int y, int dz) {
        int i = chunk.getSectionIndex(y);
        if (i < 0 || i >= sections.length) return Blocks.VOID_AIR.defaultBlockState();
        return sections[i].getBlockState(dx, y & 15, dz);
    }

    /**
     * The quarts round the chunk, a quart beyond its sides and over and under the run of cave quarts, read once each
     * from the chunk (see {@link #ask}).
     */
    private static final class Quarts implements BiomeManager.NoiseBiomeSource {
        private final ChunkAccess chunk;
        private final int qx0, qz0, qy0, height;
        private final Holder<Biome>[] held;
        /** 0 not asked, 1 one of the cave biomes, 2 another. */
        private final byte[] cave;

        @SuppressWarnings("unchecked")
        Quarts(ChunkAccess chunk, int lowQuart, int highQuart) {
            this.chunk = chunk;
            this.qx0 = QuartPos.fromSection(chunk.getPos().x) - 1;
            this.qz0 = QuartPos.fromSection(chunk.getPos().z) - 1;
            this.qy0 = lowQuart;
            this.height = highQuart - lowQuart + 1;
            this.held = new Holder[6 * 6 * height];
            this.cave = new byte[6 * 6 * height];
        }

        private int index(int qx, int qy, int qz) {
            int i = qx - qx0, j = qz - qz0, k = qy - qy0;
            return i < 0 || i > 5 || j < 0 || j > 5 || k < 0 || k >= height ? -1 : (k * 6 + i) * 6 + j;
        }

        /**
         * A quart's biome off the chunk's own: one beyond its side is taken as the chunk's quart beside it. Asked of the
         * biome source, as the surface asks the few it needs, the quarts beside a chunk all the way down its caves
         * were a few thousand a chunk, nearly a second's work; at the chunk's sides the ground follows the chunk's own
         * quart, a block or two off where the game names the next biome.
         */
        private Holder<Biome> ask(int qx, int qy, int qz) {
            return chunk.getNoiseBiome(Math.max(qx0 + 1, Math.min(qx0 + 4, qx)), qy, Math.max(qz0 + 1, Math.min(qz0 + 4, qz)));
        }

        @Override
        public Holder<Biome> getNoiseBiome(int qx, int qy, int qz) {
            int i = index(qx, qy, qz);
            if (i < 0) return ask(qx, qy, qz);
            Holder<Biome> b = held[i];
            if (b == null) held[i] = b = ask(qx, qy, qz);
            return b;
        }

        private boolean caveAt(int qx, int qy, int qz) {
            int i = index(qx, qy, qz);
            if (i < 0) return AlexsCavesBiomes.isCave(ask(qx, qy, qz));
            if (cave[i] == 0) cave[i] = (byte) (AlexsCavesBiomes.isCave(getNoiseBiome(qx, qy, qz)) ? 1 : 2);
            return cave[i] == 1;
        }

        /** Whether the game's biome at the block may be one of the cave biomes: one of its eight quarts is. */
        boolean mayBeCave(int x, int y, int z) {
            int qx = nearQuart(x), qy = nearQuart(y), qz = nearQuart(z);
            for (int a = 0; a < 2; a++) {
                for (int b = 0; b < 2; b++) {
                    for (int c = 0; c < 2; c++) {
                        if (caveAt(qx + a, qy + b, qz + c)) return true;
                    }
                }
            }
            return false;
        }
    }

    /** Chunks whose cave biomes were laid since the last asking, and the time it took, ms each; empty when none. */
    static String summaryAndReset() {
        long n = CHUNKS.sumThenReset(), t = NANOS.sumThenReset();
        return n == 0 ? "" : String.format(java.util.Locale.ROOT, "; cave biome ground %d chunks, %.2f ms each", n, t / 1e6 / n);
    }
}
