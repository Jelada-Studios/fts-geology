// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The river's water drawn as water by a shader pack. A pack gives each block it treats specially a number in its
 * {@code block.properties} -- water is {@code block.8=minecraft:water} in most -- and the shaders pick the waves, the
 * reflections and the colour of the depths by that number. The river is a block of its own, which no pack lists, so
 * under shaders it came out as a plain see-through block. Whatever number a pack gives water, the river's states get
 * the same.
 *
 * <p>The lava flow model's molten lava (round 306) is the same case: a block of its own that no pack lists, so a pack
 * would draw it as a plain block with none of the glow it gives lava. Its open states get the number of vanilla lava and
 * its crusted ones the magma block's (plan section 4, item 5).</p>
 */
public final class ShaderWater {

    private ShaderWater() {}

    private static volatile java.lang.reflect.Method inUse;
    private static volatile Object api;
    private static volatile boolean looked;

    /**
     * Whether a shader pack is drawing the world (Oculus's API, asked by name: without Oculus, never). Under a pack the
     * river's running water came out unlike its still water -- dark and without the pack's waves and reflections, a
     * straight seam where a lake's water met the channel's -- and the pack draws water's surface its own way and none of
     * the texture's run, so the river is drawn still there.
     */
    public static boolean packInUse() {
        if (!looked) {
            synchronized (ShaderWater.class) {
                if (!looked) {
                    try {
                        Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                        api = c.getMethod("getInstance").invoke(null);
                        inUse = c.getMethod("isShaderPackInUse");
                    } catch (ReflectiveOperationException | LinkageError e) {
                        api = null;
                    }
                    looked = true;
                }
            }
        }
        if (api == null) return false;
        try {
            return (Boolean) inUse.invoke(api);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The pack's ids with the mod's own blocks given the ids of what they stand for: the river's, the sea's and a
     * puddle's states water's; molten lava's open states lava's and its crusted ones the magma block's. Each is added
     * only where the pack lists what it stands for, and never over a state the pack lists itself.
     */
    public static Object2IntMap<BlockState> alias(Object2IntMap<BlockState> ids) {
        if (ids == null) return null;
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState lava = Blocks.LAVA.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        boolean hasWater = ids.containsKey(water), hasLava = ids.containsKey(lava), hasMagma = ids.containsKey(magma);
        if (!hasWater && !hasLava && !hasMagma) return ids;
        Object2IntOpenHashMap<BlockState> out = new Object2IntOpenHashMap<>(ids);
        out.defaultReturnValue(ids.defaultReturnValue());
        if (hasWater) {
            int id = ids.getInt(water);
            int added = 0;
            for (BlockState s : ModBlocks.RIVER_WATER.get().getStateDefinition().getPossibleStates()) {
                if (out.containsKey(s)) continue;
                out.put(s, id);
                added++;
            }
            for (BlockState s : ModBlocks.SEA_WATER.get().getStateDefinition().getPossibleStates()) {
                if (out.containsKey(s)) continue;
                out.put(s, id);
                added++;
            }
            // A puddle is water too: a shader draws its surface as water's.
            for (BlockState s : ModBlocks.PUDDLE.get().getStateDefinition().getPossibleStates()) {
                if (out.containsKey(s)) continue;
                out.put(s, id);
                added++;
            }
            GeysersMod.LOGGER.info("Shader pack: the river's {} block states drawn as water (id {})", added, id);
        }
        if (hasLava || hasMagma) {
            int added = 0;
            for (BlockState s : ModBlocks.MOLTEN_LAVA.get().getStateDefinition().getPossibleStates()) {
                if (out.containsKey(s)) continue;
                boolean open = s.getValue(com.jeladastudios.ftsgeology.block.MoltenLavaBlock.STAGE)
                        == com.jeladastudios.ftsgeology.block.MoltenLavaBlock.OPEN;
                // Open lava as lava, a crust as magma; where the pack lists only one of the two, that one for both.
                BlockState like = open ? (hasLava ? lava : magma) : (hasMagma ? magma : lava);
                out.put(s, ids.getInt(like));
                added++;
            }
            GeysersMod.LOGGER.info("Shader pack: {} molten lava block states drawn as lava and magma (ids {}, {})", added,
                    hasLava ? ids.getInt(lava) : "-", hasMagma ? ids.getInt(magma) : "-");
        }
        return out;
    }
}
