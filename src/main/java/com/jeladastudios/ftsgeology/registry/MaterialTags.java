// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.registry;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * The block tags the building rules read, so a pack can add its own blocks to them:
 * <ul>
 *   <li>{@code fts_geology:quake_resistant}: built to stand shaking, a class past ordinary concrete -- Roman concrete,
 *   and whatever reinforced concrete a pack's other mods have;</li>
 *   <li>{@code fts_geology:light_stone}: tuff and its cut forms, about six tenths of a stone's weight;</li>
 *   <li>{@code fts_geology:lightest_stone}: pumice, about a third.</li>
 * </ul>
 * The stone a Tough As Nails house is built of is {@code fts_geology:insulating_stone}, kept with that binding.
 */
public final class MaterialTags {

    private MaterialTags() {}

    public static final TagKey<Block> QUAKE_RESISTANT = block("quake_resistant");
    public static final TagKey<Block> LIGHT_STONE = block("light_stone");
    public static final TagKey<Block> LIGHTEST_STONE = block("lightest_stone");

    private static TagKey<Block> block(String path) {
        return TagKey.create(Registries.BLOCK, new ResourceLocation(GeysersMod.MODID, path));
    }
}
