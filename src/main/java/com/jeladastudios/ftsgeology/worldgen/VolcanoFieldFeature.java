// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.volcano.VolcanoBuilder;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.mojang.serialization.Codec;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Raises this chunk's share of any large volcano that reaches it, while the chunk is generated.
 *
 * <p>See {@link VolcanoField} for where they go and why this is not a structure. The body of the
 * mountain is written here, column by column, reading nothing outside the chunk; the summit, the core
 * and the plumbing need a live world and are finished once the centre chunk has loaded.</p>
 *
 * <p>Runs in the underground decoration step: after the deep geology and the ore, so those see the
 * ground as it was and not the inside of a mountain, and before trees and plants, so nothing grows
 * where the rock is about to go.</p>
 */
public class VolcanoFieldFeature extends Feature<NoneFeatureConfiguration> {

    public VolcanoFieldFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        ChunkPos cp = new ChunkPos(context.origin());
        try {
            boolean any = false, raised = false;
            // The mountain ores of an arc in dry country (LOOSE_BORDERS), before a volcano goes up. Here and not with the rest of
            // the geology, which the relief world lays as it fills a chunk and may write to that chunk alone: a vein runs over
            // its edge.
            try {
                com.jeladastudios.ftsgeology.worldgen.relief.ArcOres.generate(level, context.chunkGenerator(), cp);
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("Arc ores failed for chunk {}: {}", cp, e.toString());
            }
            if (GeyserConfig.LARGE_VOLCANOES.get()) {
                long t0 = System.nanoTime();
                java.util.List<VolcanoField.Site> touching = VolcanoField.sitesTouching(level.getLevel(), cp);
                long ta = System.nanoTime();
                // The large volcanoes' ash beds (ASH_BEDS), in the plain country rock, before any mountain goes up.
                try {
                    any |= com.jeladastudios.ftsgeology.worldgen.relief.AshBeds.layVolcanoes(level, cp) > 0;
                } catch (RuntimeException e) {
                    GeysersMod.LOGGER.warn("Ash beds failed for chunk {}: {}", cp, e.toString());
                }
                long tb = System.nanoTime();
                GenCost.add(GenCost.ASH, tb - ta);
                for (VolcanoField.Site site : touching) {
                    raised |= VolcanoBuilder.generateFieldChunk(level, context.chunkGenerator(), cp, site) > 0;
                }
                long t1 = System.nanoTime();
                if (GeyserConfig.OCEAN_VOLCANOES.get()) raised |= SeamountField.generate(level, cp) > 0;
                GenCost.add(GenCost.VOLCANO, (ta - t0) + (t1 - tb));
                GenCost.add(GenCost.SEAMOUNT, System.nanoTime() - t1);
            }
            // Old explosion craters in the geothermal basins (EXPLOSION_CRATERS): after the volcanoes, before the trees.
            long t2 = System.nanoTime();
            raised |= ExplosionCraters.generate(level, cp) > 0;
            if (raised) RaisedGround.settle(level, cp);
            any |= raised;
            long t3 = System.nanoTime();
            GenCost.add(GenCost.CRATER, t3 - t2);
            // The big trees (BIG_TREES), on ground that is done, before the grass and the game's own trees. Called from
            // here and not a feature of its own: a new one in the list would shift the dice of every one after it.
            try {
                any |= com.jeladastudios.ftsgeology.worldgen.tree.BigTrees.generate(level, cp) > 0;
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("Big trees failed for chunk {}: {}", cp, e.toString());
            }
            // The single trees and bushes standing out from the forests' edges (LOOSE_BORDERS), beside the big ones.
            try {
                any |= com.jeladastudios.ftsgeology.worldgen.tree.ForestEdge.generate(level, context.chunkGenerator(), cp) > 0;
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("Forest edges failed for chunk {}: {}", cp, e.toString());
            }
            long t4 = System.nanoTime();
            GenCost.add(GenCost.TREES, t4 - t3);
            // What lies on the woods' floor and is wider than a block (FOREST_FLOOR), before the trees grow round it.
            try {
                any |= com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.generate(level, cp) > 0;
            } catch (RuntimeException e) {
                GeysersMod.LOGGER.warn("Forest floor failed for chunk {}: {}", cp, e.toString());
            }
            GenCost.add(GenCost.FLOOR, System.nanoTime() - t4);
            return any;
        } catch (RuntimeException e) {
            // Never take world generation down with it; the chunk just goes without its slope.
            GeysersMod.LOGGER.warn("Large volcano failed for chunk {}: {}", cp, e.toString());
            return false;
        }
    }
}
