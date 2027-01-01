// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Locale;

/**
 * The rivers, as the offset sees them. The function is given the raw ground - the offset with no river cut into it -
 * and hands it to {@link RiverNetwork}, which traces the rivers down it. Two things come back:
 *
 * <ul>
 *   <li>{@code floor}: the channel's floor, for the offset to take the lower of;</li>
 *   <li>{@code near}: 1 over a channel and its banks, for the caves to keep away from it.</li>
 * </ul>
 */
public final class RiverDensity implements DensityFunction {

    public enum Mode { FLOOR, NEAR }

    /**
     * Offset units for "no river here": beyond anything the terrain reaches.
     *
     * <p>Four was beyond the normal world, whose tallest crop lands at 1,23, and nowhere near beyond the tall one,
     * whose Manaslu crop reaches 4,72. The offset is {@code min(raw, river_floor)}, so four capped the tall world's
     * ground at y 640: a dead flat table with ninety blocks of summit sliced off it, and a knife edge round it
     * because {@code factor} takes a full ten wherever the cap bites. Eight is y 1152, over either ceiling.</p>
     */
    private static final double NONE_HIGH = 8.0;
    /** How far under the terrain a channel floor may ever lie, for the function to declare its range. */
    private static final double FLOOR_LOW = -4.0;

    /**
     * How far under its own raw ground a channel may cut, in blocks.
     *
     * <p>Without it the cut ended in a cliff. {@code floorAt} shaves the hillside down to a couple of blocks over
     * the water and then stops dead, so the face left standing at the edge of the shave is as tall as whatever
     * happened to be there -- fifty-eight blocks where it was measured, running the whole length of the river,
     * and picked out in bare rock because the wall is a cliff by construction. The same subtraction is behind
     * the jump between two traces at a confluence and the quarter-wide stair down the wall, so one clamp binds
     * all three to the same number.</p>
     *
     * <p>It cannot close a channel: {@code cut} holds the water a block under the lower of the two banks, so at
     * least one side always stands about a block over the water and is cut to its full depth. The high side is
     * pinched instead, which is what a river against a hillside looks like.</p>
     */
    private static final double MAX_SHAVE = 12.0;

    /**
     * How far under its raw ground a lake may cut, in blocks. A lake fills the hollow it stands in; given a channel's
     * twelve blocks, every disc of it dug a round basin into the hillside beside the hollow and the lake came out as
     * a string of blobs.
     */
    private static final double LAKE_SHAVE = 2.0;

    /** Raw ground under this lies under the sea's water; a channel cuts no more than a block into it. */
    private static final double SEA_FLOOR = 62.0, SEA_SCOUR = 1.0;

    public static final MapCodec<RiverDensity> DATA_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(f -> f.raw),
            Codec.STRING.fieldOf("mode").forGetter(f -> f.mode.name().toLowerCase(Locale.ROOT))
    ).apply(i, RiverDensity::new));
    public static final KeyDispatchDataCodec<RiverDensity> CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    private final DensityFunction raw;
    private final Mode mode;

    /**
     * Set on a thread while it builds a column for the network to read ({@link RawGround#wet}): asking the network for its
     * rivers there would be asking it for itself.
     */
    private static final ThreadLocal<boolean[]> BARE = ThreadLocal.withInitial(() -> new boolean[1]);

    static void bare(boolean on) {
        BARE.get()[0] = on;
    }

    /**
     * In a world whose streams are Streams Reflowing's (RIVER_LEVELS): a channel over the sea is cut only down to its
     * water's top here, and the river's water fill digs the rest when it lays the water (RiverWater). Streams plans its
     * streams off this ground before the water is in, so it found every channel empty and brought its streams down to
     * the floors, many blocks under the river's water, which stood over them as a wall where they met; now it finds
     * the floor where the water's top will be. Lakes and mouths are cut as before.
     */
    private static double surfaceCut(int x, int z, double floor) {
        if (!WorldgenRevision.has(WorldgenRevision.RIVER_LEVELS) || !RiverSystem.trunksOnly()) return floor;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.lake() || a.water() <= SEA_FLOOR + 1.0 || floor >= Math.floor(a.water())) return floor;
        return Math.floor(a.water());
    }

    /** Whether {@link #cut} cuts anything on this thread now: the network is there and is not left out of what is asked. */
    static boolean cutting() {
        return RiverNetwork.ready() && !BARE.get()[0];
    }

    /**
     * The ground at a column with its river cut into it, in blocks, by the same rule the floor mode cuts the offset
     * with; the ground as it is where no river reaches. For the relief world, which fills its chunks from a map.
     */
    public static double cut(int x, int z, double ground) {
        if (!RiverNetwork.ready() || BARE.get()[0]) return ground;
        double cut = cutUnshelved(x, z, ground);
        // A lake's shore shelves under its water (LAKE_SHELVES): where the floor would lie deeper than the shelf allows
        // this far in from the shore, it is the shelf. The shelf's top stands a block under the water's top block at
        // the highest, so only ground under the water is raised and the water covers the columns it covered.
        RiverNetwork.At a = RiverNetwork.at(x, z);
        double shelf = a.shelf(), mouth = a.mouth();
        // A river's mouth is dug through a lake's floor to its own bed (MEETING_BEDS). A lake's floor is taken down no more
        // than LAKE_SHAVE, so in a shallow lake the river's bed ended at the shore in a wall. Only ground already under
        // the water's top: what stands out of it is the shore, and stays so.
        // Told in blocks as the river's water fill tells its bed (RiverWater), so the two run on in one floor.
        double dug = Math.round(mouth) - 0.5;
        if (mouth == mouth && Math.floor(cut) < Math.floor(a.water()) && cut > dug) cut = dug;
        if (shelf == shelf && Math.floor(cut) < shelf) cut = shelf + 0.5;
        return cut;
    }

    /**
     * The ground with its river or its lake's hollow cut into it and no shelf laid along a lake's shore: what
     * {@link #cut} gave in every world made before LAKE_SHELVES, and what a volcano's foot standing in a lake still
     * reckons from.
     */
    public static double cutUnshelved(int x, int z, double ground) {
        if (!RiverNetwork.ready() || BARE.get()[0]) return ground;
        // A gap in a lake's rim is closed by a dam before any channel is cut (relief world, the only caller).
        double dam = RiverNetwork.damAt(x, z);
        // Nor does the land lie under a lake's water right behind its shore (HELD_SHORES).
        double bank = RiverNetwork.shoreBankAt(x, z, dam > ground ? dam : ground);
        if (bank == bank) dam = bank;
        boolean dammed = dam > ground;
        if (dammed) ground = dam;
        double y = RiverNetwork.floorAt(x, z);
        // RIVER_BANKS: past the channel's wall the dry bank lies back to the valley floor, never over a dam.
        if (y == Double.MAX_VALUE) return dammed ? ground : RiverNetwork.bankAt(x, z, ground);
        y = surfaceCut(x, z, y);
        double shave = RiverNetwork.shaveAt(x, z, MAX_SHAVE, LAKE_SHAVE);
        if (ground < SEA_FLOOR) shave = Math.min(shave, SEA_SCOUR);
        double cut = Math.min(ground, Math.max(y, ground - shave));
        return dammed ? cut : Math.min(cut, RiverNetwork.bankAt(x, z, ground));
    }

    /** Whether this thread is reading the ground with no channel cut ({@link #bare}). */
    static boolean isBare() {
        return BARE.get()[0];
    }

    public RiverDensity(DensityFunction raw, String mode) {
        this(raw, Mode.valueOf(mode.toUpperCase(Locale.ROOT)));
    }

    private RiverDensity(DensityFunction raw, Mode mode) {
        this.raw = raw;
        this.mode = mode;
    }

    @Override
    public double compute(FunctionContext ctx) {
        if (!RiverNetwork.ready()) return mode == Mode.FLOOR ? NONE_HIGH : 0.0;
        // The column the network reads the sea off: the ground beside a river -- no channel cut, but held as flat as a
        // river's banks are, since a river ending there is what the answer is for.
        if (BARE.get()[0]) return mode == Mode.FLOOR ? NONE_HIGH : 1.0;
        int x = ctx.blockX(), z = ctx.blockZ();
        return switch (mode) {
            case FLOOR -> {
                double y = RiverNetwork.floorAt(x, z);
                if (y == Double.MAX_VALUE) yield NONE_HIGH;
                y = surfaceCut(x, z, y);
                // The raw ground is a flat cache the chunk filled when it was built, and the router hands the same
                // function to both this and the offset's min, so reading it here is an array lookup.
                double ground = 128.0 + 128.0 * raw.compute(ctx);
                // Where the trace runs through a hill it is allowed a gorge: the full cut down the middle, stepping
                // back to the ordinary shave up its walls, so the hill is cut through instead of left standing.
                double shave = RiverNetwork.shaveAt(x, z, MAX_SHAVE, LAKE_SHAVE);
                // Under the sea the water is there already: the channel only scours the floor, where a full cut left
                // a trench under the waves whose walls stood up out of the bed in steps.
                if (ground < SEA_FLOOR) shave = Math.min(shave, SEA_SCOUR);
                yield (Math.max(y, ground - shave) - 128.0) / 128.0;
            }
            case NEAR -> RiverNetwork.near(x, z);
        };
    }

    @Override
    public void fillArray(double[] out, ContextProvider ctx) {
        ctx.fillAllDirectly(out, this);
    }

    /**
     * The router is wired here. The first wiring of a server hands the raw ground over, so that a trace reads the
     * ground the chunks will be built from; every later one, a chunk binding its caches, only binds this copy's.
     */
    @Override
    public DensityFunction mapAll(Visitor visitor) {
        // Only the floor carries the ground: the near field reads nothing but the finished network, so walking the
        // whole raw offset tree for it would be a second copy of the same work on every chunk the generator builds.
        if (mode != Mode.FLOOR) return visitor.apply(this);
        DensityFunction wired = raw.mapAll(visitor);
        RawGround.offer(wired);
        return visitor.apply(new RiverDensity(wired, mode));
    }

    @Override
    public double minValue() {
        // The clamp can answer a shave under the raw ground, so the declared range has to reach there.
        return mode == Mode.NEAR ? 0.0 : Math.min(FLOOR_LOW, raw.minValue() - MAX_SHAVE / 128.0);
    }

    @Override
    public double maxValue() {
        return mode == Mode.NEAR ? 1.0 : NONE_HIGH;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
