// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A large volcano's own ground, set once its mountain stands in a chunk (worlds made since {@link
 * WorldgenRevision#VOLCANO_GROUND}). The biome source cannot ask where the volcanoes are -- finding one asks the
 * structures, and they ask the biomes -- so the volcano writes its biome over its own footprint, as {@code /fillbiome}
 * does, before the chunk is ever sent:
 * <ul>
 *   <li>its crater and the young lava the skin lays down a live mountain stay the bare volcanic highland, and so does the
 *       fresh tephra a live one has strewn downwind of itself (Etna's east flank, Sakurajima, St Helens' blast zone);</li>
 *   <li>the rest of the mountain is belted by height as a volcanic arc is, wherever it stands: a mountain whose foot runs
 *       out of the arc's strip, or that stands on a plain, is forest, heath, scree and snow up its flank and not the
 *       plain's grassland to its summit; a shield in a dry arc's highland, bare tuff and ash gravel to its foot, stays the
 *       volcanic highland.</li>
 * </ul>
 */
public final class VolcanoGround {

    private VolcanoGround() {}

    /** The climate's humidity under which an arc stays bare, its ash unweathered (as the biome source has it). */
    private static final double ARC_DRY = -0.35;
    /** Half the width of the downwind fan of fresh tephra, as the cosine of its angle off the wind (35 degrees). */
    private static final double FAN = 0.82;
    /** How much tephra makes a column of it, and a deep one. */
    private static final double TEPHRA = 0.35, DEEP = 0.7;

    /** Whether an arc's volcano stands in a climate wet enough for its flank to grass over, in a world made for it. */
    static boolean greenArc(ServerLevel level, int x, int z) {
        return greenArc(level.getChunkSource().randomState().sampler(), x, z);
    }

    static boolean greenArc(Climate.Sampler sampler, int x, int z) {
        // The climate reads the rivers; a guess at where a volcano may stand asks for its size alone.
        if (VolcanoField.guessing() || !WorldgenRevision.has(WorldgenRevision.VOLCANO_GROUND)) return false;
        int qx = QuartPos.fromBlock(x), qz = QuartPos.fromBlock(z);
        return com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.wetness(sampler, sampler.sample(qx, 0, qz), qx, qz) >= ARC_DRY;
    }

    /**
     * Whether a column of a mountain is bare volcanic ground: the crater and its rim of a live one, and the young lava its
     * skin lays down (a stratocone's dark tongues above its tree line, a shield's younger flows and its fresh summit).
     */
    static boolean bare(Ctx c, int gx, int gz, int surfaceY) {
        if (c.activity == VolcanoActivity.EXTINCT) return false;
        if (FlankCones.bare(c, gx, gz)) return true;
        if (SectorCollapse.bare(c, gx, gz)) return true;
        double d = Math.hypot(gx - c.x, gz - c.z);
        // Round a broad summit's lobed lake or pit, and the rest of that summit is the mountain's own (SMOOTH_FLANKS).
        if (VolcanoEdifice.broadSummit(c)) {
            if (VolcanoSummit.warmShore(c, gx, gz)) return true;
        } else if (d <= c.craterR + c.rimWidth) {
            return true;
        }
        if (d > c.coneBaseR || c.size == VolcanoSize.SMALL) return false;
        double h = (surfaceY - c.baseY) / (double) Math.max(1, c.coneHeight);
        return switch (c.type) {
            // (Since OWNER_420 old lava is cold ground like the rest of the slope, under the same snow.)
            case STRATOVOLCANO -> !OldFlows.on(c) && h > VolcanoEdifice.stratoLine(c, gx, gz) && VolcanoEdifice.oldLava(c, gx, gz) > 0.32;
            case SHIELD -> !OldFlows.on(c) && VolcanoEdifice.shieldTongue(c, gx, gz) > 0.55 || h > VolcanoEdifice.shieldLine(c, gx, gz) + 0.18;
            default -> false;
        };
    }

    /**
     * Whether a mountain's whole flank is bare: a shield in a dry arc's highland keeps the tuff, ash gravel and old basalt
     * of the country round it ({@link VolcanoEdifice#highlandSkin}); any other volcano grasses over below its tree line,
     * whatever the climate, and is belted.
     */
    static boolean bareFlank(Ctx c) {
        return c.type == VolcanoType.SHIELD && c.highland && !c.greenFlank;
    }

    /**
     * How thick the fresh tephra lies on a column, 0 to 1: only round a live mountain, in a fan downwind of it (its
     * prevailing wind, the one its eruptions drop their ash by), thick over the cone and thinning out over its apron.
     */
    static double tephra(Ctx c, int gx, int gz) {
        if (c.activity != VolcanoActivity.ACTIVE || c.size == VolcanoSize.SMALL || c.coneBaseR <= 0) return 0;
        double dx = gx - c.x, dz = gz - c.z, d = Math.hypot(dx, dz);
        if (d < 1) return 0;
        double[] wind = VolcanoEruption.wind(new BlockPos(c.x, 0, c.z));
        double along = (dx * wind[0] + dz * wind[1]) / d;
        if (along <= FAN) return 0;
        double fan = (along - FAN) / (1 - FAN);
        double out = c.clearReach > c.coneBaseR ? (d - c.coneBaseR) / (c.clearReach - c.coneBaseR) : 0;
        if (!WorldgenRevision.has(WorldgenRevision.ASH_FANS)) {
            double radial = d <= c.coneBaseR ? 1 : Math.max(0, 1 - out);
            return Math.sqrt(fan) * radial * (0.75 + 0.25 * ValueNoise.noise(gx + 913, gz - 913, 12.0));
        }
        // ASH_FANS: thick only up the cone, full from three fifths of the way in, a fifth of it at the foot, and half
        // that over the apron, thinning out; in patches a few blocks to a few tens across, not a speckle, so the
        // forest below comes up through a scatter of ash and the bare ground above is whole.
        double radial = d <= c.coneBaseR
                ? FOOT + (1 - FOOT) * Mth.clamp((1.0 - d / c.coneBaseR - 0.2) / 0.4, 0.0, 1.0)
                : APRON * Math.max(0, 1 - out);
        double patch = 0.5 + 0.5 * (0.6 * ValueNoise.noise(gx + 913, gz - 913, 20.0) + 0.4 * ValueNoise.noise(gx - 457, gz + 457, 7.0));
        return Math.sqrt(fan) * radial * patch;
    }

    /**
     * How thick the tephra lies at a live cone's foot and over its apron, as a share of the full fall up the cone: the
     * apron's never reaches the deep fall, so it is dusted under its forest and never bare.
     */
    private static final double FOOT = 0.2, APRON = 0.65;

    /** Lays the fresh tephra and writes the mountain's biomes over its footprint in this chunk, once its columns stand. */
    static void paint(WorldGenLevel level, ChunkGenerator generator, ChunkPos cp, Ctx c) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANO_GROUND_BIOME.get()
                || !WorldgenRevision.has(WorldgenRevision.VOLCANO_GROUND) || c.isle != null || c.coneHeight <= 0) return;
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        // The tephra first, column by column, so the biome below knows which columns it covers: with ASH_FANS only
        // the thick fall is the volcano's bare ground, and a thin one dusts the forest's floor and leaves it the forest's.
        boolean fans = WorldgenRevision.has(WorldgenRevision.ASH_FANS);
        boolean[] ashen = new boolean[256];
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int gx = cp.getMinBlockX() + lx, gz = cp.getMinBlockZ() + lz;
                double t = tephra(c, gx, gz);
                if (t > DEEP || (!fans && t > TEPHRA)) ashen[lx * 16 + lz] = strew(level, gx, gz, t);
                else if (fans && t > TEPHRA) dust(level, gx, gz, t);
            }
        }
        GeologyBiomeSource source = GeologyBiomeSource.of(generator.getBiomeSource());
        if (source == null) return;
        Climate.Sampler sampler = level.getLevel().getChunkSource().randomState().sampler();
        // Each quart column's mode, and from which quart up it is painted.
        int[] mode = new int[16], from = new int[16];
        boolean any = false;
        Holder<Biome> crater = craterLake(level, source, c);
        for (int i = 0; i < 4; i++) {
            for (int k = 0; k < 4; k++) {
                int lx = i * 4 + 2, lz = k * 4 + 2;
                int gx = cp.getMinBlockX() + lx, gz = cp.getMinBlockZ() + lz;
                int surface = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, lx, lz);
                int m = mode(c, crater != null, gx, gz, surface, ashen[lx * 16 + lz]);
                mode[i * 4 + k] = m;
                from[i * 4 + k] = QuartPos.fromBlock(surface - 8);
                any |= m != KEPT;
            }
        }
        if (!any) return;
        int qx0 = QuartPos.fromBlock(cp.getMinBlockX()), qz0 = QuartPos.fromBlock(cp.getMinBlockZ());
        chunk.fillBiomesFromNoise((qx, qy, qz, s) -> {
            int j = (qx - qx0) * 4 + (qz - qz0);
            int m = j >= 0 && j < 16 && qy >= from[j] ? mode[j] : KEPT;
            Holder<Biome> painted = m == KEPT ? null : m == CRATER_LAKE ? crater : source.volcanoGround(qx, qy, qz, sampler, m == BARE);
            return painted != null ? painted : chunk.getNoiseBiome(qx, qy, qz);
        }, sampler);
    }

    /** What a volcano paints a quart column with ({@link #mode}): nothing, the bare highland, a belt by height, its crater's lake. */
    private static final int KEPT = 0, BARE = 1, BELTED = 2, CRATER_LAKE = 3;

    /**
     * What a volcano paints the quart column with its middle at {@code gx, gz}, whose ground's top block is one under
     * {@code surface}: the one rule, for the chunks and for the far view's map alike. {@code lake}: its crater holds a lake
     * with a biome of its own; {@code ashen}: a deep fall of fresh tephra covers the column.
     */
    private static int mode(Ctx c, boolean lake, int gx, int gz, int surface, boolean ashen) {
        double d = Math.hypot(gx - c.x, gz - c.z);
        if (lake && d <= VolcanoEdifice.craterEdge(c, Math.atan2(gz - c.z, gx - c.x))) return CRATER_LAKE;
        if (bare(c, gx, gz, surface) || ashen || d <= c.coneBaseR && bareFlank(c)) return BARE;
        if (d > c.coneBaseR) return KEPT;
        // In the badlands and the desert the lower flank keeps its own country's biome with its cover (VOLCANO_SKIRTS).
        if (c.skirt != null && SkirtCover.on(c)) {
            SkirtCover.Zone zone = SkirtCover.zone(c, gx, surface, gz, 1.0);
            if ((zone == SkirtCover.Zone.BADLANDS || zone == SkirtCover.Zone.DESERT) && VolcanoEdifice.grassy(c, gx, gz,
                    (surface - c.baseY) / (double) Math.max(1, c.coneHeight))) return KEPT;
        }
        return BELTED;
    }

    /**
     * The biome a volcano has painted over a column whose top block is {@code top}, for the far view: what {@link #paint}
     * writes on the chunk, told from the plan alone; null where it leaves the country's own. Without it the far view read
     * the biome of the country buried under the mountain, and drew a high flank of meadow and scree as a closed forest. A
     * crater's lake is left to {@link #craterKind}, which the map asks by itself.
     */
    static Holder<Biome> mapBiome(ServerLevel level, GeologyBiomeSource source, Climate.Sampler sampler, Ctx c, int x, int z, int top) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANO_GROUND_BIOME.get()
                || !WorldgenRevision.has(WorldgenRevision.VOLCANO_GROUND) || c.isle != null || c.coneHeight <= 0) return null;
        int qx = QuartPos.fromBlock(x), qz = QuartPos.fromBlock(z), gx = QuartPos.toBlock(qx) + 2, gz = QuartPos.toBlock(qz) + 2;
        double d = Math.hypot(gx - c.x, gz - c.z);
        // Past the mountain's foot only its ash is painted, and that ends with its apron.
        if (d > Math.max(c.coneBaseR, c.clearReach) + 4) return null;
        if (c.skirt == null && SkirtCover.on(c)) c.skirt = SkirtCover.of(level);
        double t = tephra(c, gx, gz);
        int m = mode(c, craterKind(level, c) != null, gx, gz, top + 1,
                t > (WorldgenRevision.has(WorldgenRevision.ASH_FANS) ? DEEP : TEPHRA));
        return m == BARE || m == BELTED ? source.volcanoGround(qx, QuartPos.fromBlock(top + 1), qz, sampler, m == BARE) : null;
    }

    /**
     * The biome a dead cone's crater is painted with, its lake and the crater's slopes round it to the rim (LAKE_BIOMES):
     * the volcanic lake, or the frozen lake where the lake is iced over (VolcanoEdifice.craterLakeIced, the one answer for
     * the whole lake), if its water is as big as a lake biome asks ({@link
     * com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes#bigEnough}, its disc at the bowl's own shore). Null for a
     * live or sleeping cone, a small crater, or a world without the lake biomes.
     */
    private static Holder<Biome> craterLake(WorldGenLevel level, GeologyBiomeSource source, Ctx c) {
        var kind = craterKind(level, c);
        return kind == null ? null : source.craterLake(kind == com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind.FROZEN);
    }

    /** Which lake biome {@link #craterLake} paints, or null: for the chunks and for the far view's map alike. */
    static com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind craterKind(net.minecraft.world.level.LevelAccessor level, Ctx c) {
        if (c.activity != VolcanoActivity.EXTINCT || !WorldgenRevision.has(WorldgenRevision.LAKE_BIOMES)) return null;
        double r = c.craterR * CraterLake.shore(VolcanoEdifice.lakeOf(c));
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.bigEnough(Math.PI * r * r)) return null;
        return VolcanoEdifice.craterLakeIced(level, c) ? com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind.FROZEN
                : com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.Kind.VOLCANIC;
    }

    /** Fresh tephra over a column's soil, black sand, scoria and ash gravel; true if it took. */
    private static boolean strew(WorldGenLevel level, int gx, int gz, double t) {
        int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, gx, gz) - 1;
        BlockPos at = new BlockPos(gx, top, gz);
        BlockState ground = level.getBlockState(at);
        if (!ground.is(BlockTags.DIRT) || !level.getFluidState(at.above()).isEmpty()) return false;
        BlockState ash;
        boolean fans = WorldgenRevision.has(WorldgenRevision.ASH_FANS);
        if (fans) {
            // Patches of one stuff, a few blocks to a score across: black sand flats, tuff and scoria, ash gravel.
            double n = 0.65 * ValueNoise.noise(gx + 77, gz + 77, 18.0) + 0.35 * ValueNoise.noise(gx - 311, gz + 311, 6.0);
            ash = (n < 0.45 ? ModBlocks.VOLCANIC_BLACK_SAND.get() : n < 0.72 ? Blocks.TUFF : Blocks.GRAVEL).defaultBlockState();
        } else {
            int r = Math.floorMod((int) (com.jeladastudios.ftsgeology.util.SeedHash.columnSeed(0x7E9A, gx, gz) >>> 3), 8);
            ash = (r < 4 ? ModBlocks.VOLCANIC_BLACK_SAND.get() : r < 6 ? Blocks.GRAVEL : Blocks.TUFF).defaultBlockState();
        }
        level.setBlock(at, ash, Block.UPDATE_CLIENTS);
        if (t > DEEP && level.getBlockState(at.below()).is(BlockTags.DIRT)) {
            level.setBlock(at.below(), ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        // Whatever grew there is buried.
        BlockState over = level.getBlockState(at.above());
        if (!over.isAir() && over.canBeReplaced()) level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        // A dusting of ash on the gravel and tuff here and there, where the fall is deep.
        if (fans && t > DEEP && !ash.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) && level.getBlockState(at.above()).isAir()
                && ValueNoise.noise(gx + 1234, gz - 1234, 9.0) > 0.78) {
            level.setBlock(at.above(), ModBlocks.VOLCANIC_ASH.get().defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        return true;
    }

    /**
     * A thin fall of tephra (ASH_FANS): a layer or two of ash over the soil of some of the columns, more of them the
     * thicker the fall, the plants between left standing and the ground the forest's, so the trees come up through it.
     */
    private static void dust(WorldGenLevel level, int gx, int gz, double t) {
        double share = (t - TEPHRA) / (DEEP - TEPHRA);
        if (ValueNoise.noise(gx + 5, gz - 5, 5.0) >= share) return;
        int top = level.getHeight(Heightmap.Types.OCEAN_FLOOR, gx, gz) - 1;
        BlockPos at = new BlockPos(gx, top, gz);
        if (!level.getBlockState(at).is(BlockTags.DIRT) || !level.getBlockState(at.above()).isAir()) return;
        BlockState ash = ModBlocks.VOLCANIC_ASH.get().defaultBlockState();
        if (share > 0.6) ash = ash.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LAYERS, 2);
        level.setBlock(at.above(), ash, Block.UPDATE_CLIENTS);
    }
}
