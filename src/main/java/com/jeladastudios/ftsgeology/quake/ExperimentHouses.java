// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The houses of an experiment, by name, kept with the world (its {@code data/fts_geology_experiment.dat}): each a box
 * someone marked with {@code /geology built mark <name> <from> <to>}, the snapshot of what stood in it before the quake,
 * and what the house was like then -- what it is mostly built of, how tall, how deep its footing, on isolators or not,
 * what ground it stands on and how far from the nearest plate boundary. After a quake the box is looked at again and
 * the two looks compared ({@link HouseCounts}).
 *
 * <p>Also the last quake an experiment set off ({@link FixedQuake}), so a house compared later, after a restart too,
 * is written with the quake it went through.</p>
 *
 * <p>Cheap by size: a house box is at most {@link #MOST_ACROSS} blocks across and {@link #MOST_HIGH} high, and the box
 * is read only when a command or the end of a quake asks, never on a tick. The snapshot keeps one small number a block
 * (the kind of block there, by name), the box and {@link #BELOW} layers under it.</p>
 */
public final class ExperimentHouses extends SavedData {

    static final String NAME = "fts_geology_experiment";

    /** The widest and the tallest house box, blocks. */
    public static final int MOST_ACROSS = 48, MOST_HIGH = 64;
    /** Layers under the house box kept with its snapshot, where a house that sinks into its ground is found. */
    public static final int BELOW = 8;

    /** A house: its box, its snapshot and what it was like when the snapshot was taken. */
    public static final class House {
        public final String name;
        public final int minX, minY, minZ, maxX, maxY, maxZ;
        /** The kinds of block in the snapshot, by registry name; a cell holds its kind's place here plus one, 0 for air. */
        List<String> palette = new ArrayList<>();
        int[] cells = new int[0];
        long snapshotAt = -1;
        Profile profile;

        House(String name, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.name = name;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        public int sizeX() { return maxX - minX + 1; }
        public int sizeY() { return maxY - minY + 1; }
        public int sizeZ() { return maxZ - minZ + 1; }
        public int centreX() { return Math.floorDiv(minX + maxX, 2); }
        public int centreZ() { return Math.floorDiv(minZ + maxZ, 2); }
        public Profile profile() { return profile; }
        public long snapshotAt() { return snapshotAt; }

        /** The house's blocks in its snapshot. */
        public int blocks() {
            int n = 0, sx = sizeX(), sz = sizeZ();
            for (int y = BELOW; y < sizeY() + BELOW; y++) {
                for (int z = 0; z < sz; z++) {
                    for (int x = 0; x < sx; x++) {
                        int i = HouseCounts.index(sx, sz, x, y, z);
                        if (i < cells.length && cells[i] != 0) n++;
                    }
                }
            }
            return n;
        }

        /** The chunks the box and the layers under it lie in. */
        public LongSet chunks() {
            LongSet out = new LongOpenHashSet();
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) out.add(ChunkPos.asLong(cx, cz));
            }
            return out;
        }
    }

    /**
     * What a house was like when its snapshot was taken: the EMS-98 class most of its blocks belong to and their share,
     * its height, its mean footing depth (blocks of footing in the ground, as the shaking counts them), the share of its
     * columns over a seismic isolator, the soil under its middle, how much that ground adds to the shaking
     * ({@link SiteResponse#ground}) and how far its middle is from the nearest plate boundary, blocks. For the risk
     * score ({@link RiskReader}), read at the same moment, before any quake: the volcanoes known round it (each with
     * its distance, the reach of its largest eruption, its kind, magnitude and power; empty with none known), and the
     * ground under its middle in the formula's kinds ({@link com.jeladastudios.ftsgeology.quake.risk.RiskScore.Ground}'s
     * name in lower case; null for a snapshot taken before the risk was read, empty where the ground could not be read).
     * The soil, the ground kind and so s are read from {@code groundY} down: the natural ground's top under the middle
     * column, below the bottom of the house's footing ({@link RiskReader#belowFooting}); {@link Integer#MIN_VALUE}
     * where it was not found or not kept. {@code relief} is the lie of the land at its middle
     * ({@link SiteResponse#relief}): its ground over the ground round it, blocks; NaN where it could not be told or for a
     * snapshot taken before it was read.
     */
    public record Profile(String material, double materialShare, int height, double footing, double isolatorShare,
                          String ground, double siteResponse, double plateDistance, List<RiskReader.Volcano> volcanoes,
                          String soilClass, int groundY, double relief) {}

    /**
     * The last quake an experiment set off: its fault, size, depth and epicentre, the bearing and length of the line
     * its shaking came from (straight, centred on the epicentre) and of the ground it broke, its start, and a number
     * for it (the game time it was set off at). {@code strikeSource} says where the bearing came from:
     * {@link FixedQuake#STRIKE_GIVEN}, {@link FixedQuake#STRIKE_BOUNDARY}, {@link FixedQuake#STRIKE_BELT} or
     * {@link FixedQuake#STRIKE_DEFAULT}.
     * {@code file} is the name of its experiment file in {@link Experiments#folder} (empty for a quake recorded before
     * each quake had a file of its own).
     */
    public record QuakeRecord(long id, String fault, double magnitude, double depthKm, int x, int z, double strike,
                              String strikeSource, int feltLength, int brokenLength, long startAt, String file) {

        /** The line the shaking came from, as it was laid. */
        public List<QuakePlanner.TracePoint> felt() {
            return RuptureLine.straight(x, z, strike, feltLength);
        }

        /** The line of ground it broke, the visible scarp, as it was laid: shorter than the shaking's line or as long. */
        public List<QuakePlanner.TracePoint> broken() {
            return RuptureLine.straight(x, z, strike, brokenLength);
        }
    }

    private final Map<String, House> houses = new LinkedHashMap<>();
    QuakeRecord last;
    /** The chunks of every house, for the quakes to keep loaded; null when it has to be worked out again. */
    private LongSet chunks;

    /** This level's houses, made if there are none yet. */
    public static ExperimentHouses of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(ExperimentHouses::load, ExperimentHouses::new, NAME);
    }

    /** This level's houses, or null where none was ever marked: cheap, and makes nothing. */
    public static ExperimentHouses peek(ServerLevel level) {
        return level.getDataStorage().get(ExperimentHouses::load, NAME);
    }

    public House get(String name) {
        return houses.get(name.toLowerCase(Locale.ROOT));
    }

    public List<House> all() {
        return new ArrayList<>(houses.values());
    }

    public QuakeRecord last() {
        return last;
    }

    void last(QuakeRecord q) {
        last = q;
        setDirty();
    }

    /** Puts a house in, over one of the same name. */
    public House put(String name, BlockPos a, BlockPos b) {
        House h = new House(name, Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        houses.put(name.toLowerCase(Locale.ROOT), h);
        chunks = null;
        setDirty();
        return h;
    }

    public boolean remove(String name) {
        boolean had = houses.remove(name.toLowerCase(Locale.ROOT)) != null;
        if (had) {
            chunks = null;
            setDirty();
        }
        return had;
    }

    /** The chunks of every house. */
    LongSet chunks() {
        if (chunks == null) {
            LongSet c = new LongOpenHashSet();
            for (House h : houses.values()) c.addAll(h.chunks());
            chunks = c;
        }
        return chunks;
    }

    // === Reading the world ==================================================

    /** Whether every chunk of a house's box is loaded: nothing here loads one. */
    public static boolean loaded(ServerLevel level, House h) {
        return loaded(level, h.minX, h.minZ, h.maxX, h.maxZ);
    }

    /** Whether every chunk of a box is loaded. */
    public static boolean loaded(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    /** What stands in a cell, for the snapshot and the look after: air, and water or lava alone, are nothing. */
    private static boolean nothing(BlockState s) {
        return s.isAir() || s.getBlock() instanceof LiquidBlock;
    }

    /** Takes a house's snapshot and its profile. Its chunks must be loaded. Server thread. */
    public void snapshot(ServerLevel level, House h) {
        int sx = h.sizeX(), sy = h.sizeY(), sz = h.sizeZ(), layers = sy + BELOW;
        int[] cells = new int[sx * layers * sz];
        List<String> palette = new ArrayList<>();
        Map<net.minecraft.world.level.block.Block, Integer> kinds = new HashMap<>();
        int[] fabrics = new int[Structural.Fabric.values().length];
        int[] top = new int[sx * sz], base = new int[sx * sz];
        java.util.Arrays.fill(top, Integer.MIN_VALUE);
        java.util.Arrays.fill(base, Integer.MAX_VALUE);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = 0; y < layers; y++) {
            int wy = h.minY - BELOW + y;
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    BlockState s = level.getBlockState(m.set(h.minX + x, wy, h.minZ + z));
                    if (nothing(s)) continue;
                    Integer k = kinds.get(s.getBlock());
                    if (k == null) {
                        palette.add(BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString());
                        k = palette.size();
                        kinds.put(s.getBlock(), k);
                    }
                    cells[HouseCounts.index(sx, sz, x, y, z)] = k;
                    if (y >= BELOW) {
                        fabrics[Structural.fabric(s).ordinal()]++;
                        int c = z * sx + x;
                        top[c] = Math.max(top[c], wy);
                        base[c] = Math.min(base[c], wy);
                    }
                }
            }
        }
        h.palette = palette;
        h.cells = cells;
        h.snapshotAt = level.getGameTime();
        h.profile = profile(level, h, fabrics, top, base);
        setDirty();
    }

    /**
     * What a house is like now, read from its box as a snapshot reads it, the snapshot itself left as it was: for the
     * risk score of a house that may have been changed since ({@code /geology risk <name>}). Its chunks must be loaded.
     * Server thread; reads the box once, so it is for a command, not a tick.
     */
    public static Profile measure(ServerLevel level, House h) {
        int sx = h.sizeX(), sy = h.sizeY(), sz = h.sizeZ();
        int[] fabrics = new int[Structural.Fabric.values().length];
        int[] top = new int[sx * sz], base = new int[sx * sz];
        java.util.Arrays.fill(top, Integer.MIN_VALUE);
        java.util.Arrays.fill(base, Integer.MAX_VALUE);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = 0; y < sy; y++) {
            int wy = h.minY + y;
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    BlockState s = level.getBlockState(m.set(h.minX + x, wy, h.minZ + z));
                    if (nothing(s)) continue;
                    fabrics[Structural.fabric(s).ordinal()]++;
                    int c = z * sx + x;
                    top[c] = Math.max(top[c], wy);
                    base[c] = Math.min(base[c], wy);
                }
            }
        }
        return profile(level, h, fabrics, top, base);
    }

    private static Profile profile(ServerLevel level, House h, int[] fabrics, int[] top, int[] base) {
        int sx = h.sizeX(), sz = h.sizeZ();
        int total = 0, most = 0;
        Structural.Fabric main = null;
        for (Structural.Fabric f : Structural.Fabric.values()) {
            total += fabrics[f.ordinal()];
            if (fabrics[f.ordinal()] > most) {
                most = fabrics[f.ordinal()];
                main = f;
            }
        }
        int height = 0, columns = 0, isolated = 0, footed = 0;
        double footing = 0;
        Map<Long, LongSet> placed = new HashMap<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        FootingReads reads = new FootingReads(level, null, null, List.of());
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                int c = z * sx + x;
                if (top[c] == Integer.MIN_VALUE) continue;
                columns++;
                height = Math.max(height, top[c] - base[c] + 1);
                int wx = h.minX + x, wz = h.minZ + z;
                if (Isolation.coversColumn(level, wx, wz, 0)) isolated++;
                LevelChunk chunk = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
                if (chunk == null) continue;
                LongSet mine = placed.computeIfAbsent(ChunkPos.asLong(wx >> 4, wz >> 4),
                        k -> PlayerBuilt.inChunk(level, wx >> 4, wz >> 4));
                int[] ground = QuakePlanner.naturalGround(chunk, wx, wz, mine, List.of(), m);
                if (ground == null) continue;
                footing += Structural.footingDepth(chunk, wx, wz, ground[0], reads, m);
                footed++;
            }
        }
        int cx = h.centreX(), cz = h.centreZ();
        double plate = RiskReader.faultDistance(level, cx, cz);
        int groundY = RiskReader.groundY(level, cx, cz);
        // The ground is read below the bottom of the footing, never from the footing's own blocks: from the house's
        // lowest block in its middle column, or the bottom of its box where that column is empty.
        int c0 = (cz - h.minZ) * sx + (cx - h.minX);
        int houseBase = base[c0] == Integer.MAX_VALUE ? h.minY : base[c0];
        int below = RiskReader.belowFooting(level, cx, cz, houseBase);
        // The soil of the natural ground under the house's middle, below its floor: the soil water's own reading takes
        // the top of the column, which under a house is its roof, and so always told "none".
        String soil = below == Integer.MIN_VALUE ? ""
                : com.jeladastudios.ftsgeology.hydrology.SoilWater.soilOfGround(level.getBlockState(new BlockPos(cx, below, cz)))
                        .name().toLowerCase(Locale.ROOT);
        List<RiskReader.Volcano> volcanoes = RiskReader.volcanoes(level, cx, cz, groundY == Integer.MIN_VALUE ? h.minY : groundY);
        String soilClass = com.jeladastudios.ftsgeology.quake.risk.RiskScore.name(RiskReader.ground(level, cx, cz, below));
        return new Profile(main == null ? "" : main.name(), total == 0 ? 0.0 : (double) most / total, height,
                footed == 0 ? 0.0 : footing / footed, columns == 0 ? 0.0 : (double) isolated / columns, soil,
                SiteResponse.ground(level, cx, cz), plate, volcanoes, soilClass, below, SiteResponse.relief(level, cx, cz));
    }

    /** The house's box looked at again and set against its snapshot. Its chunks must be loaded. Server thread. */
    public static HouseCounts.Counts compare(ServerLevel level, House h) {
        int sx = h.sizeX(), sy = h.sizeY(), sz = h.sizeZ(), layers = sy + BELOW;
        int[] now = new int[sx * layers * sz];
        Map<String, Integer> kinds = new HashMap<>();
        for (int i = 0; i < h.palette.size(); i++) kinds.put(h.palette.get(i), i + 1);
        Map<net.minecraft.world.level.block.Block, Integer> byBlock = new HashMap<>();
        int[] next = {h.palette.size() + 1};
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = 0; y < layers; y++) {
            int wy = h.minY - BELOW + y;
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    BlockState s = level.getBlockState(m.set(h.minX + x, wy, h.minZ + z));
                    if (nothing(s)) continue;
                    now[HouseCounts.index(sx, sz, x, y, z)] = byBlock.computeIfAbsent(s.getBlock(), b -> {
                        Integer k = kinds.get(BuiltInRegistries.BLOCK.getKey(b).toString());
                        return k != null ? k : next[0]++;
                    });
                }
            }
        }
        int[] before = h.cells.length == now.length ? h.cells : new int[now.length];
        return HouseCounts.compare(sx, sy, sz, BELOW, before, now);
    }

    // === Saving =============================================================

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (House h : houses.values()) {
            CompoundTag t = new CompoundTag();
            t.putString("Name", h.name);
            t.putIntArray("Box", new int[]{h.minX, h.minY, h.minZ, h.maxX, h.maxY, h.maxZ});
            ListTag pal = new ListTag();
            for (String p : h.palette) pal.add(StringTag.valueOf(p));
            t.put("Palette", pal);
            // One byte a block while there are few kinds, as a house has; an int where there are more.
            if (h.palette.size() < 255) {
                byte[] b = new byte[h.cells.length];
                for (int i = 0; i < b.length; i++) b[i] = (byte) h.cells[i];
                t.putByteArray("Cells", b);
            } else {
                t.putIntArray("CellsWide", h.cells);
            }
            t.putLong("SnapshotAt", h.snapshotAt);
            if (h.profile != null) {
                Profile p = h.profile;
                CompoundTag pt = new CompoundTag();
                pt.putString("Material", p.material());
                pt.putDouble("MaterialShare", p.materialShare());
                pt.putInt("Height", p.height());
                pt.putDouble("Footing", p.footing());
                pt.putDouble("Isolated", p.isolatorShare());
                pt.putString("Ground", p.ground());
                pt.putDouble("Site", p.siteResponse());
                pt.putDouble("Plate", p.plateDistance());
                if (!Double.isNaN(p.relief())) pt.putDouble("Relief", p.relief());
                if (p.soilClass() != null) {
                    ListTag vs = new ListTag();
                    for (RiskReader.Volcano v : p.volcanoes()) {
                        CompoundTag vt = new CompoundTag();
                        vt.putDouble("D", v.distance());
                        vt.putDouble("R", v.reach());
                        vt.putString("Kind", v.kind());
                        vt.putInt("M", v.magnitude());
                        vt.putDouble("P", v.power());
                        vs.add(vt);
                    }
                    pt.put("Volcanoes", vs);
                    pt.putInt("GroundY", p.groundY());
                    pt.putString("SoilClass", p.soilClass());
                }
                t.put("Profile", pt);
            }
            list.add(t);
        }
        tag.put("Houses", list);
        if (last != null) {
            CompoundTag q = new CompoundTag();
            q.putLong("Id", last.id());
            q.putString("Fault", last.fault());
            q.putDouble("M", last.magnitude());
            q.putDouble("DepthKm", last.depthKm());
            q.putInt("X", last.x());
            q.putInt("Z", last.z());
            q.putDouble("Strike", last.strike());
            q.putString("StrikeSource", last.strikeSource());
            q.putInt("Felt", last.feltLength());
            q.putInt("Broken", last.brokenLength());
            q.putLong("StartAt", last.startAt());
            q.putString("File", last.file());
            tag.put("LastQuake", q);
        }
        return tag;
    }

    static ExperimentHouses load(CompoundTag tag) {
        ExperimentHouses out = new ExperimentHouses();
        ListTag list = tag.getList("Houses", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            int[] box = t.getIntArray("Box");
            if (box.length != 6) continue;
            House h = new House(t.getString("Name"), box[0], box[1], box[2], box[3], box[4], box[5]);
            ListTag pal = t.getList("Palette", Tag.TAG_STRING);
            for (int k = 0; k < pal.size(); k++) h.palette.add(pal.getString(k));
            if (t.contains("CellsWide")) {
                h.cells = t.getIntArray("CellsWide");
            } else {
                byte[] b = t.getByteArray("Cells");
                h.cells = new int[b.length];
                for (int k = 0; k < b.length; k++) h.cells[k] = b[k] & 0xFF;
            }
            h.snapshotAt = t.getLong("SnapshotAt");
            if (t.contains("Profile")) {
                CompoundTag pt = t.getCompound("Profile");
                List<RiskReader.Volcano> volcanoes = new ArrayList<>();
                if (pt.contains("Volcanoes")) {
                    ListTag vs = pt.getList("Volcanoes", Tag.TAG_COMPOUND);
                    for (int k = 0; k < vs.size(); k++) {
                        CompoundTag vt = vs.getCompound(k);
                        volcanoes.add(new RiskReader.Volcano(vt.getDouble("D"), vt.getDouble("R"), vt.getString("Kind"),
                                vt.getInt("M"), vt.getDouble("P")));
                    }
                } else if (pt.contains("VolcanoDistance") && !Double.isNaN(pt.getDouble("VolcanoDistance"))) {
                    // A snapshot from before every volcano was kept: its one volcano, of unknown power.
                    volcanoes.add(new RiskReader.Volcano(pt.getDouble("VolcanoDistance"), pt.getDouble("VolcanoReach"),
                            pt.getString("VolcanoKind"), 0, Double.NaN));
                }
                h.profile = new Profile(pt.getString("Material"), pt.getDouble("MaterialShare"), pt.getInt("Height"),
                        pt.getDouble("Footing"), pt.getDouble("Isolated"), pt.getString("Ground"), pt.getDouble("Site"),
                        pt.getDouble("Plate"), volcanoes, pt.contains("SoilClass") ? pt.getString("SoilClass") : null,
                        pt.contains("GroundY") ? pt.getInt("GroundY") : Integer.MIN_VALUE,
                        pt.contains("Relief") ? pt.getDouble("Relief") : Double.NaN);
            }
            out.houses.put(h.name.toLowerCase(Locale.ROOT), h);
        }
        if (tag.contains("LastQuake")) {
            CompoundTag q = tag.getCompound("LastQuake");
            out.last = new QuakeRecord(q.getLong("Id"), q.getString("Fault"), q.getDouble("M"), q.getDouble("DepthKm"),
                    q.getInt("X"), q.getInt("Z"), q.getDouble("Strike"),
                    q.contains("StrikeSource") ? q.getString("StrikeSource") : FixedQuake.STRIKE_GIVEN,
                    q.getInt("Felt"), q.getInt("Broken"),
                    q.getLong("StartAt"), q.getString("File"));
        }
        return out;
    }
}
