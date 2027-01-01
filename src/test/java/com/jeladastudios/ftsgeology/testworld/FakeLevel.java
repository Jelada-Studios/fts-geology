// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.testworld;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntBinaryOperator;

/**
 * A small world for tests: columns of blocks in memory under the game's own level class, so that code written for a
 * {@link ServerLevel} runs on it as it is. Made without its constructor ({@link #make}), which wants a whole server:
 * whatever is not answered here is null and says so with an exception. No light, no neighbour updates, no entities, no
 * players; chunks are in memory unless put in {@link #unloaded}.
 */
public final class FakeLevel extends ServerLevel {

    /** The lowest block and the number of blocks in a column. */
    public static final int MIN_Y = 0, TALL = 160;

    /** Its dimension: not the overworld, so that no planned volcano is looked for in it. */
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION,
            new ResourceLocation(GeysersMod.MODID, "test"));

    /** The game time; the test moves it on. */
    public long time;
    /** The blocks set since the start, and the sounds played. */
    public int blocksSet, sounds;
    /** Chunks not in memory, by {@link ChunkPos#asLong}. */
    public LongOpenHashSet unloaded;
    /** Whether the chunk source hands out its chunks ({@link #getChunk}); what asks it for one finds none otherwise. */
    public boolean handsOutChunks;
    /** The distance of every chunk ticket asked for, in order. */
    public List<Integer> tickets;

    private Long2ObjectOpenHashMap<BlockState[]> cols;
    private Long2ObjectOpenHashMap<BlockEntity> entities;
    private IntBinaryOperator top;
    private BlockState ground;
    private DimensionDataStorage data;
    private GameRules rules;
    private Chunks chunks;
    private MinecraftServer host;

    private FakeLevel() {
        super(null, null, null, null, null, null, null, false, 0L, List.of(), false, null);
    }

    /**
     * A level of {@code ground} up to and with the block {@code top} gives for each column, its saved data in
     * {@code dir}.
     */
    public static FakeLevel make(File dir, BlockState ground, IntBinaryOperator top) {
        FakeLevel l = unmade(FakeLevel.class);
        l.time = 1000L;
        l.unloaded = new LongOpenHashSet();
        l.tickets = new ArrayList<>();
        l.cols = new Long2ObjectOpenHashMap<>();
        l.entities = new Long2ObjectOpenHashMap<>();
        l.top = top;
        l.ground = ground;
        l.rules = new GameRules();
        l.chunks = unmade(Chunks.class);
        l.chunks.of = l;
        l.host = unmade(DedicatedServer.class);
        put(l, Level.class, "random", RandomSource.create(42L));
        l.reopen(dir);
        // Its ground is no generator's: answered here, where it would be read off the chunk source.
        owned().put(KEY.location().toString(), false);
        return l;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Boolean> owned() {
        try {
            Field f = GeologyWorld.class.getDeclaredField("OWN");
            f.setAccessible(true);
            return (Map<String, Boolean>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** An object without its constructor run. */
    @SuppressWarnings("unchecked")
    public static <T> T unmade(Class<T> c) {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (T) ((sun.misc.Unsafe) f.get(null)).allocateInstance(c);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Sets a field the game's class keeps to itself. */
    public static void put(Object o, Class<?> of, String name, Object value) {
        try {
            Field f = of.getDeclaredField(name);
            f.setAccessible(true);
            f.set(o, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads the saved data anew from {@code dir}, as a server started again does. */
    public void reopen(File dir) {
        data = new DimensionDataStorage(dir, new DataFixer() {
            @Override
            public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int newVersion) {
                return input;
            }

            @Override
            public Schema getSchema(int key) {
                throw new UnsupportedOperationException();
            }
        });
    }

    /** Puts a block without counting it. */
    public void put(int x, int y, int z, BlockState s) {
        column(x, z)[y - MIN_Y] = s;
    }

    /** Puts a block entity and its block. */
    public void put(BlockEntity be) {
        BlockPos p = be.getBlockPos();
        put(p.getX(), p.getY(), p.getZ(), be.getBlockState());
        entities.put(p.asLong(), be);
        be.setLevel(this);
    }

    /**
     * A number for every block that is not as the level was made, by its place and state: two worlds with the same
     * number hold the same blocks.
     */
    public long print() {
        TreeMap<Long, BlockState[]> sorted = new TreeMap<>(cols);
        long h = 0xCBF29CE484222325L;
        for (Map.Entry<Long, BlockState[]> e : sorted.entrySet()) {
            int t = top.applyAsInt(ChunkPos.getX(e.getKey()), ChunkPos.getZ(e.getKey()));
            BlockState[] c = e.getValue();
            for (int i = 0; i < TALL; i++) {
                if (c[i] == (i + MIN_Y <= t ? ground : Blocks.AIR.defaultBlockState())) continue;
                h = mix(mix(mix(h, e.getKey()), i), c[i].toString().hashCode());
            }
        }
        return h;
    }

    /** One more number into a running print. */
    public static long mix(long h, long v) {
        h = (h ^ v) * 0x9E3779B97F4A7C15L;
        return h ^ h >>> 31;
    }

    /** How many blocks in the columns touched so far pass a test. */
    public int count(java.util.function.Predicate<BlockState> what) {
        int n = 0;
        for (BlockState[] c : cols.values()) for (BlockState s : c) if (what.test(s)) n++;
        return n;
    }

    private BlockState[] column(int x, int z) {
        long k = ChunkPos.asLong(x, z);
        BlockState[] c = cols.get(k);
        if (c == null) {
            c = new BlockState[TALL];
            int t = top.applyAsInt(x, z);
            for (int i = 0; i < TALL; i++) c[i] = i + MIN_Y <= t ? ground : Blocks.AIR.defaultBlockState();
            cols.put(k, c);
        }
        return c;
    }

    // ---- what the code asks of a level

    @Override
    public BlockState getBlockState(BlockPos p) {
        int i = p.getY() - MIN_Y;
        return i < 0 || i >= TALL ? Blocks.VOID_AIR.defaultBlockState() : column(p.getX(), p.getZ())[i];
    }

    @Override
    public FluidState getFluidState(BlockPos p) {
        return getBlockState(p).getFluidState();
    }

    @Override
    public boolean setBlock(BlockPos p, BlockState s, int flags, int left) {
        int i = p.getY() - MIN_Y;
        if (i < 0 || i >= TALL || column(p.getX(), p.getZ())[i] == s) return false;
        column(p.getX(), p.getZ())[i] = s;
        if (!s.hasBlockEntity()) entities.remove(p.asLong());
        blocksSet++;
        return true;
    }

    @Override
    public boolean removeBlock(BlockPos p, boolean moving) {
        return setBlock(p, Blocks.AIR.defaultBlockState(), 3, 512);
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos p) {
        return entities.get(p.asLong());
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        BlockState[] c = column(x, z);
        for (int i = TALL - 1; i >= 0; i--) if (type.isOpaque().test(c[i])) return i + MIN_Y + 1;
        return MIN_Y;
    }

    @Override
    public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos p) {
        return new BlockPos(p.getX(), getHeight(type, p.getX(), p.getZ()), p.getZ());
    }

    @Override
    public int getMinBuildHeight() {
        return MIN_Y;
    }

    @Override
    public int getHeight() {
        return TALL;
    }

    @Override
    public int getSeaLevel() {
        return 63;
    }

    @Override
    public boolean hasChunk(int cx, int cz) {
        return !unloaded.contains(ChunkPos.asLong(cx, cz));
    }

    @Override
    public boolean isLoaded(BlockPos p) {
        return hasChunk(p.getX() >> 4, p.getZ() >> 4);
    }

    @Override
    public boolean shouldTickBlocksAt(long chunk) {
        return !unloaded.contains(chunk);
    }

    /** Nothing that moves lives here: no bomb is thrown. */
    @Override
    public boolean isPositionEntityTicking(BlockPos p) {
        return false;
    }

    /** A chunk with no sections in it: what looks through a chunk's sections finds none here. */
    @Override
    public LevelChunk getChunk(int cx, int cz) {
        LevelChunk c = unmade(LevelChunk.class);
        put(c, ChunkAccess.class, "levelHeightAccessor", this);
        put(c, ChunkAccess.class, "sections", new LevelChunkSection[0]);
        put(c, ChunkAccess.class, "structuresRefences", new HashMap<>());
        return c;
    }

    @Override
    public ServerChunkCache getChunkSource() {
        return chunks;
    }

    @Override
    public MinecraftServer getServer() {
        return host;
    }

    @Override
    public DimensionDataStorage getDataStorage() {
        return data;
    }

    @Override
    public ResourceKey<Level> dimension() {
        return KEY;
    }

    @Override
    public GameRules getGameRules() {
        return rules;
    }

    @Override
    public long getGameTime() {
        return time;
    }

    @Override
    public long getDayTime() {
        return 6000L;
    }

    @Override
    public long getSeed() {
        return 12345L;
    }

    @Override
    public RandomSource getRandom() {
        return random;
    }

    @Override
    public List<ServerPlayer> players() {
        return List.of();
    }

    @Override
    public boolean isRaining() {
        return false;
    }

    @Override
    public boolean addFreshEntity(Entity e) {
        return false;
    }

    @Override
    public void blockEntityChanged(BlockPos p) {}

    @Override
    public void updateNeighbourForOutputSignal(BlockPos p, Block b) {}

    @Override
    public void playSound(Player except, BlockPos p, SoundEvent s, SoundSource from, float volume, float pitch) {
        sounds++;
    }

    @Override
    public <T extends ParticleOptions> int sendParticles(T type, double x, double y, double z, int n, double dx, double dy,
                                                         double dz, double speed) {
        return 0;
    }

    @Override
    public String toString() {
        return "FakeLevel";
    }

    /** The level's chunk source: it holds no chunk objects, and notes the tickets asked of it. */
    static final class Chunks extends ServerChunkCache {
        private FakeLevel of;

        private Chunks() {
            super(null, null, null, null, null, null, 0, 0, false, null, null, null);
        }

        @Override
        public boolean isPositionTicking(long pos) {
            return of.shouldTickBlocksAt(pos) && of.hasChunk(net.minecraft.world.level.ChunkPos.getX(pos), net.minecraft.world.level.ChunkPos.getZ(pos));
        }

        @Override
        public LevelChunk getChunkNow(int cx, int cz) {
            return of.handsOutChunks && of.hasChunk(cx, cz) ? of.getChunk(cx, cz) : null;
        }

        /** None: the ground is no generator's. */
        @Override
        public ChunkGenerator getGenerator() {
            return null;
        }

        @Override
        public boolean hasChunk(int cx, int cz) {
            return of.hasChunk(cx, cz);
        }

        @Override
        public void blockChanged(BlockPos p) {}

        @Override
        public <T> void addRegionTicket(TicketType<T> type, ChunkPos at, int distance, T key) {
            of.tickets.add(distance);
        }
    }
}
