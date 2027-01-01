// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.command.FindCommands;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * The search behind a new relief world's start place ({@link StartPlace}, round 402). Chosen before the world is made --
 * on the world creation screen in single player (ClimateButtons), else from the server config (reliefStartPlace) -- and
 * asked once, when the world's first spawn is set ({@link ReliefSpawn}). The ground is not changed: only where the spawn
 * goes.
 *
 * <p>Two steps, as /geology find and field look: outward from the world's normal spawn point the nearest ground of the
 * kind asked for (a mountain belt's core, a rift's graben, a large land volcano, a shore, a river, Yellowstone), the
 * same tests those commands use; then round it, nearest first, a dry, level column a safe way off (out of the sea,
 * a river or a lake, off a cliff, out of a large volcano's reach). A few places of the kind are tried in turn. The whole
 * search has a few seconds; past them, or with nothing found, the spawn goes where the world puts it anyway, one line
 * goes to the log and the first player to join is told.</p>
 *
 * <p>What was chosen and how it went is kept in the world's data (fts_geology_start), so the player is told once.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ReliefStartPlace {

    private ReliefStartPlace() {}

    private static final String DATA = "fts_geology_start";
    /**
     * The time the whole search has, ms: world creation should not wait long for it. A river plain has more: the
     * rivers are worked out square by square as the search reaches them, which is slow the first time.
     */
    static final long BUDGET_MS = 4000, RIVER_BUDGET_MS = 8000;
    /**
     * A volcano's: past the first the nearest found so far will do. The second is for a slow or busy computer, where none
     * is worked out by then though the land holds one: the chunks round the spawn need that volcano's cell anyhow, so the
     * wait for it is not time lost. The rest of the time is for the ground round it.
     */
    private static final long VOLCANO_ENOUGH_MS = 7500, VOLCANO_LAST_MS = 20_000, VOLCANO_GROUND_MS = 2500;
    /** The outward look for the kind of ground: as /geology find, a point every so many blocks, out to about 20 km. */
    private static final int STEP = 96, RINGS = 208;
    /** How many places of the kind are tried before giving up, and how far apart two tried ones lie at least. */
    private static final int PLACES = 8;
    /** Rings of volcano cells looked through, round the cell of the normal spawn point. */
    private static final int VOLCANO_RINGS = 2, VOLCANO_RINGS_MOST = 4;
    /** The spacing of the points tried round a place, blocks. */
    private static final int AROUND_STEP = 80, WATER_STEP = 40;
    /** How far apart, and out to how far, columns are tried round a point picked on the map that is not fit after all. */
    private static final int PICKED_STEP = 32, PICKED_FAR = 1_600;
    /** A mountain belt's core, and the belt's reading the foot must lie under. */
    private static final double BELT_CORE = 0.6, BELT_FOOT = 0.3;
    /** How far a river or a lake stays from the spawn, blocks past its channel, and how wide a river must be. */
    private static final int RIVER_CLEAR = 16;
    private static final double RIVER_HALF = 3.0;
    /** How high over the sea a coast or river plain spawn may stand. */
    private static final int LOW = 30;

    /** What the world creation screen chose for the next world; null when it did not ask. */
    private static volatile StartPlace chosen;
    /** The column picked on the map, x and z; null unless {@link #chosen} is {@link StartPlace#MAP}. */
    private static volatile int[] point;
    /** How the last search went, for the log line when it found nothing. */
    static volatile String note = "";

    /** From the world creation screen: the start place of the next world this game makes (null: the config's). */
    public static void choose(StartPlace p) {
        chosen = p;
        point = null;
    }

    /** From the map on the world creation screen (round 416): the next world's spawn is at this very column. */
    public static void choosePoint(int x, int z) {
        chosen = StartPlace.MAP;
        point = new int[] {x, z};
    }

    /** The point picked on the map for the world being made now, or null. Asked once, after {@link #take}. */
    static int[] takePoint() {
        int[] p = point;
        point = null;
        return p;
    }

    /** The start place for the world being made now: the screen's, else the server config's. Asked once. */
    static StartPlace take() {
        StartPlace p = chosen;
        chosen = null;
        return p != null ? p : GeyserConfig.RELIEF_START_PLACE.get();
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        chosen = null;
        point = null;
    }

    /** A spawn found: the column and the ground it was found near. */
    record Found(BlockPos at, int fx, int fz, String what) {}

    /**
     * A column for the spawn near the ground asked for, or null where none was found in time. On the server thread,
     * with the exact ground ({@link ServerThreadGround#enterExact}) and the rivers allowed to be worked out.
     */
    static Found find(ServerLevel level, StartPlace kind, int sx, int sz) {
        long ms = kind == StartPlace.RIVER_PLAIN ? RIVER_BUDGET_MS : BUDGET_MS;
        long deadline = System.nanoTime() + ms * 1_000_000L;
        note = "";
        Found[] out = new Found[1];
        RiverNetwork.mayWait(() -> out[0] = search(level, kind, sx, sz, deadline));
        return out[0];
    }

    /**
     * The point picked on the map, or the nearest column to it as dry and safe where the map had no time to ask about the
     * rivers and volcanoes there ({@link ReliefPreview#fit}): the new world works both out round its spawn anyhow. The
     * point itself where the time runs out.
     */
    static Found picked(ServerLevel level, int x, int z) {
        int sea = level.getSeaLevel();
        long deadline = System.nanoTime() + BUDGET_MS * 1_000_000L;
        int[] at = {x, z};
        RiverNetwork.mayWait(() -> {
            if (!wet(x, z) && !nearVolcano(level, x, z)) return;
            for (int r = PICKED_STEP; r <= PICKED_FAR && !late(deadline); r += PICKED_STEP) {
                int n = Math.max(8, (int) Math.round(2 * Math.PI * r / PICKED_STEP));
                for (int k = 0; k < n && !late(deadline); k++) {
                    double a = 2 * Math.PI * k / n;
                    int px = x + (int) Math.round(Math.cos(a) * r), pz = z + (int) Math.round(Math.sin(a) * r);
                    if (!ReliefSpawn.dry(px, pz, sea, Integer.MAX_VALUE) || wet(px, pz) || nearVolcano(level, px, pz)) continue;
                    at[0] = px;
                    at[1] = pz;
                    return;
                }
            }
        });
        return new Found(new BlockPos(at[0], ReliefChunkGenerator.top(at[0], at[1]) + 1, at[1]), x, z, "point picked on the map");
    }

    private static boolean late(long deadline) {
        return System.nanoTime() > deadline;
    }

    private static Found search(ServerLevel level, StartPlace kind, int sx, int sz, long deadline) {
        int sea = level.getSeaLevel();
        if (kind == StartPlace.YELLOWSTONE) {
            ReliefYellowstone.Site y = ReliefYellowstone.site();
            return y == null ? null : around(level, kind, y.x(), y.z(), 0, sx, sz, sea, deadline, "Yellowstone");
        }
        if (kind == StartPlace.VOLCANO) {
            // The cells round the spawn point worked out side by side: nothing else is being made yet, and one after
            // another the first three took the whole time where the nearest volcano stood in the third (round 416).
            long now = System.nanoTime();
            VolcanoField.Site s = null;
            int rings = 0;
            // Farther out only where the cells near by hold none: those with nothing to try cost nothing.
            while (s == null && rings < VOLCANO_RINGS_MOST && !late(now + VOLCANO_ENOUGH_MS * 1_000_000L)) {
                rings += VOLCANO_RINGS;
                s = VolcanoField.nearestOnLand(com.jeladastudios.ftsgeology.worldgen.terrain.SiteWorld.of(level), sx, sz, rings,
                        now + VOLCANO_ENOUGH_MS * 1_000_000L, now + VOLCANO_LAST_MS * 1_000_000L);
            }
            note = s == null ? "no large land volcano within " + rings + " cells" : "no fit ground round the volcano at " + s.x() + ", " + s.z();
            if (late(now + VOLCANO_LAST_MS * 1_000_000L)) note += ", out of time";
            return s == null ? null : around(level, kind, s.x(), s.z(), s.reach(), sx, sz, sea,
                    System.nanoTime() + VOLCANO_GROUND_MS * 1_000_000L,
                    s.type().name().toLowerCase(java.util.Locale.ROOT));
        }
        int apart = kind == StartPlace.COAST || kind == StartPlace.RIVER_PLAIN ? StartPlace.WATER_FAR : StartPlace.FAR;
        List<int[]> tried = new ArrayList<>();
        java.util.Set<Long> ponds = new java.util.HashSet<>();
        for (int ring = 1; ring <= RINGS; ring++) {
            int r = ring * STEP;
            for (int i = 0; i < ring * 8; i++) {
                if (late(deadline) || tried.size() >= PLACES) {
                    note = tried.size() + " places tried, looked out to " + r + " blocks";
                    return null;
                }
                double ang = (Math.PI * 2 * i) / (ring * 8);
                int x = sx + (int) Math.round(Math.cos(ang) * r), z = sz + (int) Math.round(Math.sin(ang) * r);
                if (StartPlace.nearAny(tried, x, z, apart) || !kindAt(level, kind, x, z, sea)) continue;
                // A closed hollow under the sea's level fills with water as the sea does: a pond inland, not the coast. One
                // does not count as a place tried.
                if (kind == StartPlace.COAST && !StartPlace.openSea(x, z, (px, pz) -> ReliefGround.coarseAt(px, pz) < sea - 1,
                        ponds, () -> late(deadline))) continue;
                tried.add(new int[]{x, z});
                Found f = around(level, kind, x, z, 0, sx, sz, sea, deadline, kind.id());
                if (f != null) return f;
            }
        }
        note = tried.size() + " places tried, looked out to " + RINGS * STEP + " blocks";
        return null;
    }

    /** Whether a point is the ground asked for, by the tests /geology find uses where it has one. */
    private static boolean kindAt(ServerLevel level, StartPlace kind, int x, int z, int sea) {
        return switch (kind) {
            case MOUNTAIN_FOOT -> Relief.belt(x, z) >= BELT_CORE;
            case RIFT -> FindCommands.matches(level, x, z, "rift");
            // The sea's edge: sea here, broad land a step inland.
            case COAST -> ReliefGround.coarseAt(x, z) < sea - 3 && (ReliefGround.coarseAt(x + STEP, z) > sea + 1
                    || ReliefGround.coarseAt(x - STEP, z) > sea + 1 || ReliefGround.coarseAt(x, z + STEP) > sea + 1
                    || ReliefGround.coarseAt(x, z - STEP) > sea + 1);
            // A real river in the lowland, not a rill nor a lake.
            case RIVER_PLAIN -> {
                double c = ReliefGround.coarseAt(x, z);
                if (c > sea + LOW || c <= sea + 1) yield false;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                yield a.distance() != Double.MAX_VALUE && !a.lake() && !a.sunk() && a.trendHalf() >= RIVER_HALF;
            }
            default -> false;
        };
    }

    /** Round a place of the kind, nearest first: the first column fit to start on, or null. */
    private static Found around(ServerLevel level, StartPlace kind, int fx, int fz, int reach, int sx, int sz, int sea,
                                long deadline, String what) {
        int[] band = StartPlace.band(kind, reach);
        int step = kind == StartPlace.COAST || kind == StartPlace.RIVER_PLAIN ? WATER_STEP : AROUND_STEP;
        double facing = sx == fx && sz == fz ? 0.0 : Math.atan2(sz - fz, sx - fx);
        for (int[] p : StartPlace.around(fx, fz, band[0], band[1], step, facing)) {
            if (late(deadline)) return null;
            if (!fits(kind, p[0], p[1], fx, fz, reach, sea) || !ReliefSpawn.dry(p[0], p[1], sea)) continue;
            if (wet(p[0], p[1]) || nearVolcano(level, p[0], p[1])) continue;
            return new Found(new BlockPos(p[0], ReliefChunkGenerator.top(p[0], p[1]) + 1, p[1]), fx, fz, what);
        }
        return null;
    }

    /** The kind's own test of a column round its place. */
    private static boolean fits(StartPlace kind, int x, int z, int fx, int fz, int reach, int sea) {
        return switch (kind) {
            case MOUNTAIN_FOOT -> Relief.belt(x, z) < BELT_FOOT;
            case COAST, RIVER_PLAIN -> ReliefGround.groundAt(x, z) <= sea + LOW;
            case YELLOWSTONE -> {
                double[] l = ReliefYellowstone.local(x, z);
                if (l == null) yield false;
                double rim = StartPlace.rimDistance(Math.hypot(x - fx, z - fz), l[2]);
                yield rim >= StartPlace.NEAR && rim <= StartPlace.FAR && !ReliefYellowstone.altered(x, z);
            }
            default -> true;
        };
    }

    /** Whether a river or a lake comes near a column. */
    static boolean wet(int x, int z) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() != Double.MAX_VALUE && a.within(RIVER_CLEAR)) return true;
        return RiverNetwork.lakeNear(x, z, RIVER_CLEAR);
    }

    /** Whether a column lies inside a large volcano's reach, or near it. */
    private static boolean nearVolcano(ServerLevel level, int x, int z) {
        for (VolcanoField.Site s : VolcanoField.largeWithin(level, x, z, StartPlace.PAST_REACH)) {
            if (Math.hypot(x - s.x(), z - s.z()) < s.reach() + StartPlace.PAST_REACH) return true;
        }
        return false;
    }

    // === The world's record, and the one word to the player ================

    static final class Record extends SavedData {
        String place = StartPlace.RANDOM.id();
        boolean found, told = true;
        int x, z, distance;
        String what = "";

        static Record load(CompoundTag tag) {
            Record r = new Record();
            r.place = tag.getString("place");
            r.found = tag.getBoolean("found");
            r.told = tag.getBoolean("told");
            r.x = tag.getInt("x");
            r.z = tag.getInt("z");
            r.distance = tag.getInt("distance");
            r.what = tag.getString("what");
            return r;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putString("place", place);
            tag.putBoolean("found", found);
            tag.putBoolean("told", told);
            tag.putInt("x", x);
            tag.putInt("z", z);
            tag.putInt("distance", distance);
            tag.putString("what", what);
            return tag;
        }
    }

    private static Record record(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Record::load, Record::new, DATA);
    }

    /** Keeps what was chosen and how the search went; a place other than RANDOM is told to the first player to join. */
    static void keep(ServerLevel level, StartPlace kind, Found f, BlockPos spawn) {
        Record r = record(level);
        r.place = kind.id();
        r.found = f != null;
        r.told = kind == StartPlace.RANDOM;
        if (f != null) {
            r.x = f.fx();
            r.z = f.fz();
            r.distance = (int) Math.round(Math.hypot(spawn.getX() - f.fx(), spawn.getZ() - f.fz()));
            r.what = f.what();
        }
        r.setDirty();
    }

    @SubscribeEvent
    public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.getServer() == null) return;
        ServerLevel level = player.getServer().overworld();
        if (level == null || !Relief.active()) return;
        Record r = level.getDataStorage().get(Record::load, DATA);
        if (r == null || r.told) return;
        Component place = Component.translatable("fts_geology.start." + r.place);
        if (StartPlace.MAP.id().equals(r.place)) {
            player.sendSystemMessage(Component.translatable("message.fts_geology.start.map", r.x, r.z).withStyle(ChatFormatting.GRAY));
            r.told = true;
            r.setDirty();
            return;
        }
        player.sendSystemMessage((r.found
                ? Component.translatable("message.fts_geology.start.found", place, r.distance)
                : Component.translatable("message.fts_geology.start.none", place)).withStyle(ChatFormatting.GRAY));
        r.told = true;
        r.setDirty();
    }
}
