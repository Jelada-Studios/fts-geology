package com.jeladastudios.ftsgeology.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The colour of a river's water where its channel is painted with the river biome: the water colour of the land round
 * it, not the river biome's own. A river runs into a lake of the land's biome, and the two waters, one body, were drawn
 * in two colours with a line between where the channel's biome met the lake's -- under a shader pack a sharp one.
 * Worked out per four-block cell of the channel and kept; read from the chunk builders' threads, as the game's own
 * colour blending reads the level.
 */
public final class ClientRiverColour {

    private ClientRiverColour() {}

    /** How far round a river cell the land is looked for, blocks, and the step. */
    private static final int REACH = 16, STEP = 4;
    /** Cells kept before the store is emptied and filled again. */
    private static final int KEEP = 1 << 16;

    private static final ConcurrentHashMap<Long, Integer> CELLS = new ConcurrentHashMap<>();
    private static volatile ClientLevel cellsOf;

    /**
     * The water colour to draw a river's water at {@code pos} with, or -1 to keep the game's own where no land is near
     * enough to read. A lake of the network's takes it too, so the river biome's colour does not bleed into it where a
     * channel comes in.
     */
    public static int at(BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return -1;
        if (cellsOf != level) {
            CELLS.clear();
            cellsOf = level;
        }
        long key = ((long) (pos.getX() >> 2) << 32) ^ ((pos.getZ() >> 2) & 0xFFFFFFFFL);
        Integer known = CELLS.get(key);
        if (known != null) return known;
        int colour = land(level, pos);
        if (CELLS.size() > KEEP) CELLS.clear();
        CELLS.put(key, colour);
        return colour;
    }

    /** The land's water colour round a river cell, the nearer land counting more; -1 where all of it is river. */
    private static int land(ClientLevel level, BlockPos pos) {
        double r = 0, g = 0, b = 0, w = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int cx = (pos.getX() & ~3) + 2, cz = (pos.getZ() & ~3) + 2;
        for (int dx = -REACH; dx <= REACH; dx += STEP) {
            for (int dz = -REACH; dz <= REACH; dz += STEP) {
                double d2 = dx * dx + dz * dz;
                if (d2 > REACH * REACH) continue;
                Holder<Biome> biome = level.getBiome(at.set(cx + dx, pos.getY(), cz + dz));
                if (biome.is(BiomeTags.IS_RIVER)) continue;
                int c = biome.value().getWaterColor();
                double k = 1.0 / (1.0 + d2 / (STEP * STEP));
                r += k * ((c >> 16) & 255);
                g += k * ((c >> 8) & 255);
                b += k * (c & 255);
                w += k;
            }
        }
        if (w <= 0) return -1;
        return ((int) Math.round(r / w) << 16) | ((int) Math.round(g / w) << 8) | (int) Math.round(b / w);
    }
}
