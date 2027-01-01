// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource;
import com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraftforge.common.Tags;

/**
 * Where a playa crusts over with salt, by the country it lies in (DRY_SALT).
 *
 * <p>A closed basin is found by the climate's own dryness ({@link Relief#aridity}), which calls the whole of its hottest
 * band a desert whatever its humidity, as the game's deserts are. But the game's mangrove swamps grow in that band too,
 * on its flattest ground, which is where the closed basins are, and a crust of salt lay over a swamp's mud and among its
 * trees (a player's report, round 407). Salt stays only where more water dries than falls: so the biome that is there
 * has to be a dry one, a desert, badlands or a savanna. In any other the basin's floor is left as that biome has it.</p>
 *
 * <p>The question is asked of the biome a column has already, in the chunk or on the far view's map, so nothing is
 * searched for and no other chunk is read.</p>
 */
public final class SaltPans {

    private SaltPans() {}

    /** Whether the running world lays its salt by the biome: one made since DRY_SALT. TerraFirmaCraft's land has biomes and a climate of its own. */
    public static boolean byBiome() {
        return WorldgenRevision.has(WorldgenRevision.DRY_SALT) && !TfcCompat.active();
    }

    /** Whether a biome is a dry country's: a desert, badlands or a savanna, the game's or another mod's, and never a wet, wooded or snowy one. */
    public static boolean dry(Holder<Biome> b) {
        if (b.is(Biomes.DESERT)) return true;
        boolean dry = b.is(Tags.Biomes.IS_DESERT) || b.is(BiomeTags.IS_BADLANDS) || b.is(BiomeTags.IS_SAVANNA)
                || b.is(Tags.Biomes.IS_DRY_OVERWORLD);
        return dry && !(b.is(Tags.Biomes.IS_SWAMP) || b.is(BiomeTags.IS_JUNGLE) || b.is(BiomeTags.IS_FOREST)
                || b.is(BiomeTags.IS_TAIGA) || b.is(Tags.Biomes.IS_WET_OVERWORLD) || b.is(Tags.Biomes.IS_SNOWY)
                || b.is(BiomeTags.IS_BEACH) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_OCEAN));
    }

    /**
     * Whether a playa's column of this biome may have salt. A salt lake's shore, and a river's that crosses the pan, are
     * judged by the land they lie in ({@link GeologyBiomeSource#dryCountry}), so its banks are as white as the pan
     * beside them, and no white rim runs along the side of a lake where a swamp comes down to it. {@code y} is the
     * ground's height.
     */
    static boolean allowed(Holder<Biome> b, BiomeSource biomes, Climate.Sampler sampler, int x, int y, int z) {
        if (dry(b)) return true;
        boolean lake = b.unwrapKey().filter(k -> k.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)
                && LakeBiomes.ofPath(k.location().getPath()) == LakeBiomes.Kind.SALT).isPresent();
        if (!lake && !TfcCompat.river(b)) return false;
        GeologyBiomeSource source = GeologyBiomeSource.of(biomes);
        return source == null ? lake : source.dryCountry(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), sampler);
    }

    /**
     * Whether the far view draws a column's ground as salt, as the chunks lay it: only in a world made since DRY_SALT.
     * The biome is asked first, which leaves all but the driest country out before the basins are looked at.
     */
    public static boolean shown(Holder<Biome> b, BiomeSource biomes, Climate.Sampler sampler, int x, int top, int z) {
        return byBiome() && allowed(b, biomes, sampler, x, top, z) && Relief.salty(x, z, top);
    }
}
