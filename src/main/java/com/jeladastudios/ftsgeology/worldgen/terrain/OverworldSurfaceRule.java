// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.SurfaceRuleData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.SurfaceRules;

/**
 * The overworld's own surface, where a mod has made it its own. A terrain pack that adds biomes brings the ground
 * they are meant to have in the {@code minecraft:overworld} noise settings' surface rule, and the mod's world types
 * read their own rule instead, so those biomes came out as plain grass and stone. This rule stands after the mod's
 * own (its biomes, bare rock) and hands the columns left to the overworld's rule when that rule is not vanilla's; with
 * vanilla's it does nothing, and the mod's copy of it carries on as before. The biomes a mod adds through TerraBlender
 * take that mod's own rule here first (see {@code compat.TerraBlenderRegions}).
 *
 * <p>In a world made since {@link WorldgenRevision#FOREIGN_GROUND_OWN} the pack's rule is laid only on the biomes that
 * are neither vanilla's nor the mod's, the pack's own, as TerraBlender's rules are laid each on its own mod's biomes.
 * Handed every column, William Wythers' Expanded Ecosphere's rule emptied a river's dry banks down to the rock, two
 * and three dozen blocks deep (round 340); vanilla's biomes and the mod's keep the mod's copy of vanilla's rule.</p>
 */
public record OverworldSurfaceRule() implements SurfaceRules.RuleSource {

    public static final KeyDispatchDataCodec<OverworldSurfaceRule> CODEC =
            KeyDispatchDataCodec.of(MapCodec.unit(new OverworldSurfaceRule()));

    /** The overworld's rule when a mod changed it, else null. Set as a server starts. */
    private static volatile SurfaceRules.RuleSource foreign;
    /**
     * The same rule behind a test for the biomes that are neither vanilla's nor the mod's (FOREIGN_GROUND_OWN); null
     * where there is no such rule or no such biome. Set as a server starts.
     */
    private static volatile SurfaceRules.RuleSource scoped;

    /** Reads the overworld's surface rule from the server's registries and keeps it if it is not vanilla's. */
    public static void open(MinecraftServer server) {
        NoiseGeneratorSettings overworld = server.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
                .get(NoiseGeneratorSettings.OVERWORLD);
        SurfaceRules.RuleSource rule = overworld == null ? null : overworld.surfaceRule();
        foreign = rule == null || rule.equals(SurfaceRuleData.overworld()) ? null : rule;
        scoped = null;
        if (foreign != null) {
            java.util.List<ResourceKey<Biome>> theirs = server.registryAccess().registryOrThrow(Registries.BIOME)
                    .registryKeySet().stream().filter(k -> takesForeignGround(k.location().getNamespace())).toList();
            if (!theirs.isEmpty()) {
                @SuppressWarnings("unchecked")
                ResourceKey<Biome>[] keys = theirs.toArray(new ResourceKey[0]);
                scoped = SurfaceRules.ifTrue(SurfaceRules.isBiome(keys), foreign);
            }
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                    "The overworld's surface rule is a mod's; FT's Geology's world types paint its biomes with it "
                            + "({} biomes outside vanilla's and the mod's)", theirs.size());
        }
    }

    public static void clear() {
        foreign = null;
        scoped = null;
    }

    /**
     * Whether a biome of this namespace takes a pack's own overworld ground in a world made since FOREIGN_GROUND_OWN:
     * any but vanilla's and the mod's own, whose ground is the mod's.
     */
    static boolean takesForeignGround(String namespace) {
        return !"minecraft".equals(namespace) && !com.jeladastudios.ftsgeology.GeysersMod.MODID.equals(namespace);
    }

    /** The pack's rule the running world lays: on every column left, or (FOREIGN_GROUND_OWN) on the pack's biomes only. */
    static <T> T chosen(T everywhere, T own) {
        return WorldgenRevision.has(WorldgenRevision.FOREIGN_GROUND_OWN) ? own : everywhere;
    }

    @Override
    public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
        return CODEC;
    }

    @Override
    public SurfaceRules.SurfaceRule apply(SurfaceRules.Context context) {
        // The ground of the biomes mods add through TerraBlender, from each of those mods' own rule, first.
        SurfaceRules.SurfaceRule regions = com.jeladastudios.ftsgeology.compat.TerraBlenderRegions.surface(context);
        SurfaceRules.RuleSource rule = foreign == null ? null : chosen(foreign, scoped);
        SurfaceRules.SurfaceRule over = rule == null ? null : rule.apply(context);
        if (regions == null) return over == null ? (x, y, z) -> null : over;
        if (over == null) return regions;
        return (x, y, z) -> {
            net.minecraft.world.level.block.state.BlockState s = regions.tryApply(x, y, z);
            return s != null ? s : over.tryApply(x, y, z);
        };
    }
}
