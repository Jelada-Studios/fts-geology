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

    public static Object2IntMap<BlockState> alias(Object2IntMap<BlockState> ids) {
        if (ids == null) return null;
        BlockState water = Blocks.WATER.defaultBlockState();
        if (!ids.containsKey(water)) return ids;
        int id = ids.getInt(water);
        Object2IntOpenHashMap<BlockState> out = new Object2IntOpenHashMap<>(ids);
        out.defaultReturnValue(ids.defaultReturnValue());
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
        return out;
    }
}
