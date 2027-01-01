// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.mixin.ListPoolElementAccessor;
import com.jeladastudios.ftsgeology.mixin.SinglePoolElementInvoker;
import com.jeladastudios.ftsgeology.mixin.StructureTemplateAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.FeaturePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.ListPoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * The columns of one chunk that a structure on the surface builds on or stands close to (STRUCTURE_STEPS): there the
 * slopes' half steps ({@link SurfaceSlabs}) keep away, and everywhere else in the chunk they follow the ordinary rule.
 * Before it, a chunk any structure reached into took none at all, and a village stood in squares of whole blocks.
 *
 * <ul>
 * <li>A house, a farm, a pen, a temple, a portal: every column of its box and {@link #MARGIN} round it, so nothing lies
 * before a door or beside a field's water.</li>
 * <li>A street lies on the ground as it finds it, and its box is far wider than the street: sixteen blocks square round
 * a path three wide, the houses standing in its corners. By the box, a village would be left blocky from end to end. It
 * counts for the columns its template lays a block on, and {@link #BESIDE_STREET} round them.</li>
 * <li>A piece that lays nothing (an outpost's plates, all air, which only hold its parts together) counts for nothing,
 * nor does one whole under the ground.</li>
 * </ul>
 *
 * <p>All of it comes from the structures' starts, which are settled before any ground is made, and from the templates;
 * no block is read, of this chunk or another, so the chunks come out the same in whatever order they are made. A piece
 * that is not put together from a pool (a temple, an igloo) takes its height only as it is built, so of those only the
 * box's sides are asked and never its height.</p>
 */
final class BuiltColumns {

    /** How far round a building's box no half step is laid, in blocks. */
    static final int MARGIN = 2;
    /** The same round the blocks a street is laid of, and round a village's tree or heap of hay. */
    static final int BESIDE_STREET = 1;
    /** Ground this many blocks and more over the top of a piece: it is under the ground. */
    private static final int UNDER = 2;

    /** How far from the built columns the snow and the ash of a slope come up to their full depth, in blocks. */
    static final int BANK = 3;
    private static final int SIDE = 16 + 2 * BANK;

    private final int minX, minZ;
    /** The chunk's columns and {@link #BANK} more round it. */
    private final boolean[] built = new boolean[SIDE * SIDE];
    private int count;

    BuiltColumns(int minX, int minZ) {
        this.minX = minX;
        this.minZ = minZ;
    }

    /** Whether a column of the chunk is a structure's, or too close to it for a half step. */
    boolean at(int x, int z) {
        return built[index(x, z)];
    }

    private int index(int x, int z) {
        return (x - minX + BANK) * SIDE + z - minZ + BANK;
    }

    /**
     * The most layers of snow or ash a column may be given: two more for every block from the nearest built column, any
     * depth past {@link #BANK} blocks. Made as deep as the ground's fraction right up to a street that keeps its thin
     * snow, it stood there as a wall most of a block high.
     */
    int layersAt(int x, int z) {
        for (int r = 0; r <= BANK; r++) {
            for (int ox = -r; ox <= r; ox++) {
                for (int oz = -r; oz <= r; oz++) {
                    if (Math.max(Math.abs(ox), Math.abs(oz)) == r && built[index(x + ox, z + oz)]) return 1 + 2 * r;
                }
            }
        }
        return 8;
    }

    /** How many of the chunk's own columns are built on. */
    int count() {
        return count;
    }

    /** Marks the columns of a box, both ends in it, and those within {@code margin} of it, as far as they are kept here. */
    void add(int x0, int z0, int x1, int z1, int margin) {
        for (int x = Math.max(minX - BANK, x0 - margin); x <= Math.min(minX + 15 + BANK, x1 + margin); x++) {
            for (int z = Math.max(minZ - BANK, z0 - margin); z <= Math.min(minZ + 15 + BANK, z1 + margin); z++) {
                int k = index(x, z);
                if (built[k]) continue;
                built[k] = true;
                if (x >= minX && x < minX + 16 && z >= minZ && z < minZ + 16) count++;
            }
        }
    }

    /**
     * The columns the structures on the surface have in a chunk and just over its edge.
     *
     * @param structures the level's structures, those of the region being made while a chunk is made
     * @param from       the chunks whose structure references are asked: the chunk's own, and its neighbours' for a
     *                   building that ends on their side of the edge (a temple is noted only in the chunks it stands in)
     */
    static BuiltColumns of(StructureManager structures, StructureTemplateManager templates, ChunkPos pos, List<ChunkPos> from) {
        BuiltColumns c = new BuiltColumns(pos.getMinBlockX(), pos.getMinBlockZ());
        Set<StructureStart> starts = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ChunkPos p : from) starts.addAll(structures.startsForStructure(p, s -> SurfaceSlabs.onSurface(s.step())));
        for (StructureStart start : starts) {
            for (StructurePiece piece : start.getPieces()) {
                if (!piece.isCloseToChunk(pos, MARGIN + BANK)) continue;
                BoundingBox b = piece.getBoundingBox();
                if (!(piece instanceof PoolElementStructurePiece p)) {
                    c.add(b.minX(), b.minZ(), b.maxX(), b.maxZ(), MARGIN);
                    continue;
                }
                StructurePoolElement e = p.getElement();
                if (e instanceof EmptyPoolElement) continue;
                if (e instanceof FeaturePoolElement) {
                    c.add(b.minX(), b.minZ(), b.maxX(), b.maxZ(), BESIDE_STREET);
                } else if (e.getProjection() == StructureTemplatePool.Projection.RIGID) {
                    if (!StructureGround.under(p, UNDER) && laysAny(e, templates)) {
                        c.add(b.minX(), b.minZ(), b.maxX(), b.maxZ(), MARGIN);
                    }
                } else if (!c.lay(e, templates, p.getPosition(), p.getRotation())) {
                    c.add(b.minX(), b.minZ(), b.maxX(), b.maxZ(), MARGIN);
                }
            }
        }
        return c;
    }

    /** Marks the columns a street's templates lay a block on; false where a part of it is of a kind not known here. */
    private boolean lay(StructurePoolElement e, StructureTemplateManager templates, BlockPos at, Rotation turn) {
        if (e instanceof ListPoolElement list) {
            for (StructurePoolElement part : ((ListPoolElementAccessor) list).ftsGeology$elements()) {
                if (!lay(part, templates, at, turn)) return false;
            }
            return true;
        }
        if (e instanceof EmptyPoolElement) return true;
        if (!(e instanceof SinglePoolElement)) return false;
        for (StructureTemplate.StructureBlockInfo i : blocks(e, templates)) {
            if (lays(i.state().getBlock())) paved(i.pos(), at, turn);
        }
        return true;
    }

    /**
     * Marks a street's block and the columns round it, as the piece is placed: turned about its own corner
     * ({@link StructureTemplate#calculateRelativePosition}) and set at {@code at}.
     */
    void paved(BlockPos inTemplate, BlockPos at, Rotation turn) {
        BlockPos q = StructureTemplate.transform(inTemplate, Mirror.NONE, turn, BlockPos.ZERO);
        int x = at.getX() + q.getX(), z = at.getZ() + q.getZ();
        add(x, z, x, z, BESIDE_STREET);
    }

    /** Whether a piece lays any block at all; one of a kind not known here is taken to. */
    private static boolean laysAny(StructurePoolElement e, StructureTemplateManager templates) {
        if (e instanceof ListPoolElement list) {
            for (StructurePoolElement part : ((ListPoolElementAccessor) list).ftsGeology$elements()) {
                if (laysAny(part, templates)) return true;
            }
            return false;
        }
        if (e instanceof EmptyPoolElement) return false;
        if (!(e instanceof SinglePoolElement)) return true;
        for (StructureTemplate.StructureBlockInfo i : blocks(e, templates)) {
            if (lays(i.state().getBlock())) return true;
        }
        return false;
    }

    /** The blocks of a piece's template; a template's variants differ in what they are built of, not in where. */
    private static List<StructureTemplate.StructureBlockInfo> blocks(StructurePoolElement e, StructureTemplateManager templates) {
        StructureTemplate t = ((SinglePoolElementInvoker) e).ftsGeology$template(templates);
        List<StructureTemplate.Palette> kinds = ((StructureTemplateAccessor) t).ftsGeology$palettes();
        return kinds.isEmpty() ? List.of() : kinds.get(0).blocks();
    }

    /** Whether a template's block is one that is laid: not air, and not the marks its parts are joined at. */
    static boolean lays(Block b) {
        return b != Blocks.AIR && b != Blocks.CAVE_AIR && b != Blocks.JIGSAW && b != Blocks.STRUCTURE_VOID && b != Blocks.STRUCTURE_BLOCK;
    }
}
