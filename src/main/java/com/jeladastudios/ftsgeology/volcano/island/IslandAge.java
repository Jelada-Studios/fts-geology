// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.block.CoolingCrustBlock;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * An island after its birth (round 409): the waves work their way into its coast a few blocks here and there each day
 * ({@link WaveField}, round 434) and leave a shelf before it, the slope over it settles back, part of what they take is laid down as a black spit in its lee, its warm middle sets to yellow-brown
 * palagonite within a year or two, and the first plants come up on the shore the sea brought them to; later a meadow spreads
 * from where the gulls nest ({@link IslandMeadow}, round 436). On a headland or two the coast stands as a cliff ({@link SeaCliff}).
 *
 * <p>Once a game day, while someone is near enough for its chunks to be held; days nobody saw are made up at the next. A
 * bearing on whose coast a player has built is left alone from then on.</p>
 */
final class IslandAge {

    /** Columns looked at and columns changed in a tick at the most. */
    private static final int LOOK = 700, CHANGE = 40;
    /** The year after which its lava is cold through, and the one from which it is no longer looked for. */
    private static final double COLD = 0.3, SETTLED = 2;

    private final SeaIsland island;
    /** The coast at its birth by bearing, blocks from the vent; how high the land behind it stood; hard rock on it. */
    private float[] coast, tall;
    private boolean[] hard, kept;
    /** The year each bearing's coast is reckoned from: 0, the birth's, or a later eruption's that built it out (round 423). */
    private float[] from;
    /** The coast of the lee side the birth left, which the ness hangs on, and how high it stood; below nothing: as it stands. */
    private double leeCoast = -1, leeTall;
    /** How far from the vent the ness has its root, once and for all; below nothing: not known yet. */
    private double root = -1;
    /** The day each column goes on, null until the coast has been looked at; and the most columns that ever stood. */
    private WaveField field;
    /** The year each column greens in, null until the ground has been looked at; the gulls' colonies, null before the first look. */
    private IslandMeadow meadow;
    private IslandMeadow.Colony[] colonies;
    /** The year from which an island greened by the old rule follows this one; below nothing for all others. */
    private double meadowSince = -1;
    private int full;
    /** Kept by an earlier version, whose waves have done with it what they had to up to today. */
    private boolean older;
    /** The year the last lava came, for what still glows. */
    private double hot;
    /** The years worked up to, the years being worked now and how far that has got; -1 with nothing to do. */
    double years;
    private double to;
    private int at = -1;
    private long cut;
    /** How far the ness reaches in this round, and what was cut when that was worked out. */
    private double length;
    private long cutThen;
    int lowered, planted;

    IslandAge(SeaIsland island) {
        this.island = island;
    }

    void save(CompoundTag c) {
        c.putDouble("years", years);
        if (coast == null) return;
        int[] a = new int[IslandWaves.WAYS];
        for (int i = 0; i < a.length; i++) {
            a[i] = Math.round(coast[i] * 8) | Math.round(tall[i] * 4) << 16 | (hard[i] ? 1 << 30 : 0);
        }
        c.putIntArray("coast", a);
        byte[] k = new byte[kept.length];
        for (int i = 0; i < k.length; i++) k[i] = (byte) (kept[i] ? 1 : 0);
        c.putByteArray("kept", k);
        c.putLong("cut", cut);
        int[] f = new int[from.length];
        for (int i = 0; i < f.length; i++) f[i] = Float.floatToIntBits(from[i]);
        c.putIntArray("coastFrom", f);
        c.putDouble("leeCoast", leeCoast);
        c.putDouble("leeTall", leeTall);
        c.putDouble("hot", hot);
        c.putDouble("root", root);
        c.putInt("full", full);
        // Kept until its coast has been looked at, or a restart before that would make up the weeks after all.
        c.putBoolean("older", older);
        if (colonies != null) {
            int[] g = new int[2 * colonies.length];
            for (int i = 0; i < colonies.length; i++) {
                g[2 * i] = colonies[i].dx();
                g[2 * i + 1] = colonies[i].dz();
            }
            CompoundTag g0 = new CompoundTag();
            g0.putIntArray("colonies", g);
            g0.putDouble("since", meadowSince);
            if (meadow != null) {
                g0.putInt("half", meadow.half);
                g0.putByteArray("years", meadow.pack());
                g0.putLongArray("stood", meadow.packStood());
            }
            c.put("meadow", g0);
        }
        if (field == null) return;
        CompoundTag w = new CompoundTag();
        w.putInt("half", field.half);
        w.putDouble("since", field.since);
        w.putDouble("strength", field.strength);
        w.putByteArray("falls", field.pack());
        c.put("waves", w);
    }

    void load(CompoundTag c) {
        years = c.getDouble("years");
        cut = c.getLong("cut");
        int[] a = c.getIntArray("coast");
        byte[] k = c.getByteArray("kept");
        if (a.length != IslandWaves.WAYS || k.length != a.length) return;
        make();
        for (int i = 0; i < a.length; i++) {
            coast[i] = (a[i] & 0xFFFF) / 8f;
            tall[i] = (a[i] >> 16 & 0x3FFF) / 4f;
            hard[i] = (a[i] & 1 << 30) != 0;
            kept[i] = k[i] != 0;
        }
        int[] f = c.getIntArray("coastFrom");
        if (f.length == from.length) for (int i = 0; i < f.length; i++) from[i] = Float.intBitsToFloat(f[i]);
        if (c.contains("leeCoast")) leeCoast = c.getDouble("leeCoast");
        leeTall = c.getDouble("leeTall");
        hot = c.getDouble("hot");
        root = c.contains("root") ? c.getDouble("root") : -1;
        full = c.getInt("full");
        // One of an earlier version has none: its coast is looked at as it stands, and goes on from there at its age.
        older = !c.contains("root") || c.getBoolean("older");
        if (c.contains("meadow")) {
            CompoundTag g0 = c.getCompound("meadow");
            int[] g = g0.getIntArray("colonies");
            colonies = new IslandMeadow.Colony[g.length / 2];
            for (int i = 0; i < colonies.length; i++) colonies[i] = new IslandMeadow.Colony(g[2 * i], g[2 * i + 1]);
            meadowSince = g0.getDouble("since");
            int half = g0.getInt("half");
            byte[] by = g0.getByteArray("years");
            // Without it the ground is looked at once more.
            if (by.length > 0 && by.length == (2 * half + 1) * (2 * half + 1)) {
                meadow = new IslandMeadow(half, colonies, meadowSince, by);
                meadow.loadStood(g0.getLongArray("stood"));
            }
        }
        if (!c.contains("waves")) return;
        CompoundTag w = c.getCompound("waves");
        field = WaveField.unpack(w.getInt("half"), w.getDouble("since"), w.getDouble("strength"), w.getByteArray("falls"));
    }

    private void make() {
        coast = new float[IslandWaves.WAYS];
        tall = new float[IslandWaves.WAYS];
        hard = new boolean[IslandWaves.WAYS];
        kept = new boolean[IslandWaves.WAYS];
        from = new float[IslandWaves.WAYS];
    }

    /** One tick; {@code now}: the years since it fell quiet. */
    void tick(ServerLevel level, double now) {
        if (at < 0) {
            // A day's worth at the least: less moves no block.
            // The first look comes a minute after the lava ended: it goes back down its vent then.
            if (now - years < (years == 0 ? 0.05 : 1) / IslandWaves.YEAR) return;
            if (coast == null && !measure(level)) return;
            double strength = GeyserConfig.SEA_ISLAND_EROSION.get();
            if (root < 0) root = root(strength);
            // Another strength from today on: what has gone has gone.
            if (field != null && field.strength != strength) {
                field = null;
                meadow = null;
            }
            if ((field == null && strength > 0 || meadow == null) && !look(level, now, strength)) return;
            // Years made up are gone through in steps: the ness grows out of what the step before has cut.
            to = Math.min(now, years + Math.max(0.25, (now - years) / 4));
            length = whole() ? 0 : IslandWaves.reach(island.plan, cut);
            day = to * IslandWaves.YEAR;
            gone = field == null ? 0 : field.gone(day);
            near = field == null ? null : field.near(day);
            off = field == null ? null : field.off(gone);
            // Of the floor out there half a block a day at the most, whatever the days ask for that nobody saw.
            deepest = (int) Math.max(1, (to - years) * IslandWaves.YEAR / 2);
            cliffs = SeaCliff.heads(island.plan, coast, tall);
            keepers(level);
            holds = holds(level);
            floor = floor(level);
            at = 0;
        }
        int half = half(), n = 2 * half + 1, all = n * n, sea = level.getSeaLevel(), changed = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        IslandRocks rocks = island.rocks();
        rocks.at(island.state.crest, false);
        for (int k = 0; k < LOOK && changed < CHANGE; k++) {
            if (at >= all) {
                years = to;
                at = -1;
                // Much was cut since: once more with the longer ness, or it lies there half laid.
                if (cut > cutThen + 1500) years = Math.max(0, to - 1.01 / IslandWaves.YEAR);
                cutThen = cut;
                return;
            }
            // In rows of chunks would show as they come; a step prime to the count scatters them.
            int c = (int) ((long) at++ * 7919 % all), dx = c / n - half, dz = c % n - half;
            double d = Math.hypot(dx, dz);
            if (d > half) continue;
            int x = island.plan.x() + dx, z = island.plan.z() + dz;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            changed += column(level, chunk, m, x, z, dx, dz, d, sea, rocks);
        }
    }

    private int column(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int dx, int dz, double d, int sea,
                       IslandRocks rocks) {
        double th = Math.atan2(dz, dx);
        int way = (int) IslandWaves.way(th) % IslandWaves.WAYS;
        int has = SeaColumn.height(level, chunk, m, x, z, sea);
        if (has == SeaColumn.NONE) return 0;
        double h = has / (double) SeaColumn.WHOLE;
        if (to - hot > COLD && years - hot < SETTLED && h > -8 && cool(level, chunk, m, x, z, sea)) return 1;
        if (island.pours > 0 && h > 3 && d < IslandShape.crater(island.plan, island.plan.end()) && fell(level, chunk, m, x, z, sea, h, rocks)) return 1;
        double cone = IslandWaves.cone(island.plan, x, z, d);
        // A later eruption's heap stands there by right (round 423); what the lava left over it goes.
        double heap = island.again.inCrater(x, z);
        if (floor > 0 && heap > 0 && d <= IslandWaves.CONE) cone = Math.max(cone, heap + 0.5 - floor);
        if (floor > 0 && h > floor + cone + 1.5) {
            rocks.rubble(true);
            int n = SeaColumn.lower(level, chunk, m, x, z, sea, (int) Math.round(floor + cone), PlayerBuilt.anyIn(level, x >> 4, z >> 4), rocks);
            rocks.rubble(false);
            if (n > 0) meadow.stood(dx, dz, false);
            return n > 0 ? 1 : 0;
        }
        double spit = IslandWaves.spit(island.plan, dx, dz, root, length);
        int code = field == null || kept[way] ? 0 : field.at(dx, dz);
        if (code > 0) {
            boolean taken = code <= gone;
            float by = near[(dx + field.half) * field.n + dz + field.half];
            double want = 99, cliff = IslandWaves.along(cliffs, th);
            boolean foot = false;
            if (taken) {
                want = IslandWaves.shelf(field.workedSince(code, day));
                double lies = cliff > 0 ? foot(x, z, dx, dz, cliff) : -99;
                foot = lies > -50;
                want = Math.max(want, lies);
            } else if (by < SLOPE && h > WaveField.least(by)) {
                // By the land it is, not by its top block: a dark block here and there in the ash stood up as a post.
                want = SeaCliff.top(island.plan, x, z, by, WaveField.bluff(island.plan, x, z, by, island.delta.has(x, z)), cliff);
            }
            want = Math.max(want, spit);
            // The ground a build stands on goes down from it as a slope: it was left on a pillar of its own.
            if (holds != null) want = Math.max(want, holds[(dx + half()) * (2 * half() + 1) + dz + half()]);
            // Dry ground in half steps, the sea's floor in whole ones.
            int low = want >= 0.25 ? 4 * (int) Math.round(2 * want) : SeaColumn.WHOLE * (int) Math.round(want);
            if (has >= low + (taken ? 1 : 4)) {
                rocks.rubble(foot || !taken && hard(chunk.getBlockState(m.set(x, sea - 1 + (int) Math.ceil(h), z))));
                rocks.slope(0);
                rocks.bed(taken && !foot);
                int n = SeaColumn.lower(level, chunk, m, x, z, sea, Math.floorDiv(low, SeaColumn.WHOLE), PlayerBuilt.anyIn(level, x >> 4, z >> 4), rocks);
                rocks.rubble(false);
                rocks.bed(false);
                if (n <= 0) return 0;
                meadow.stood(dx, dz, false);
                if (low % SeaColumn.WHOLE != 0) SeaColumn.raise(level, chunk, m, x, z, sea, low, true, rocks);
                cut += Math.round(h - low / (double) SeaColumn.WHOLE);
                lowered++;
                com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markChunk(level, x >> 4, z >> 4);
                return 1;
            }
        }
        if (off != null && h <= 0 && !kept[way] && off[(dx + field.half) * field.n + dz + field.half] > 3
                && deepen(level, chunk, m, x, z, dx, dz, h, spit, sea, rocks)) return 1;
        if (spit > h + 0.6 && spit > -50 && island.free(level, x, z, has)) {
            rocks.slope(0);
            int n = SeaColumn.raise(level, chunk, m, x, z, sea, (int) Math.round(spit) * SeaColumn.WHOLE, true, rocks.sand(true));
            rocks.sand(false);
            if (n > 0) meadow.stood(dx, dz, false);
            return n > 0 ? 1 : 0;
        }
        if (h < 1) return 0;
        double laid = island.again.laidIn(x, z, h);
        return laid < 0 || to - laid >= 1 ? ground(level, chunk, m, x, z, dx, dz, d, h, sea) : 0;
    }

    /**
     * Wears the sea floor before the coast down towards {@link IslandWaves#deep}, a block a day here and there, and strews
     * what the island is made of there with dark sand and gravel. Nothing of it counts for the ness: it goes to the deep.
     * The sea's own floor, as it lay before the island, is left alone: only what the island heaped on it is worn.
     */
    private boolean deepen(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int dx, int dz, double h, double spit,
                           int sea, IslandRocks rocks) {
        double bed = island.bed == null ? h : island.bed.at(x, z);
        // Read on every fourth block: between them the floor may lie a little otherwise.
        if (h <= bed + 1.5) return false;
        double want = Math.max(Math.max(spit, bed + 0.5), IslandWaves.deep(island.plan, x, z, off[(dx + field.half) * field.n + dz + field.half], day));
        if (holds != null) want = Math.max(want, holds[(dx + half()) * (2 * half() + 1) + dz + half()]);
        // Near anything a player placed, however deep, the floor stays: a room dug out under it has a roof of bare rock.
        if (near(dx, dz)) return false;
        int is = (int) Math.floor(h), low = Math.max((int) Math.round(want), is - deepest);
        boolean down = low < is && (deepest > 1 || (SeedHash.hash(island.plan.seed(), x, z, (long) day) & 1) == 0);
        if (!down) {
            // Bare rock of the island's own on the shelf and the slope: strewn over once.
            if (h < -20) return false;
            BlockState top = chunk.getBlockState(m.set(x, sea - 1 + is, z));
            if (!top.is(Blocks.TUFF) && !top.is(Blocks.BASALT) && !top.is(Blocks.SMOOTH_BASALT) && !top.is(Blocks.BLACKSTONE)
                    && !top.is(Blocks.DRIPSTONE_BLOCK) && !top.is(Blocks.OBSIDIAN)) return false;
            low = is;
        }
        // A wreck or a ruin that lies on the slope keeps the ground it lies on.
        if (down && !worn(level, chunk, m, x, z, sea, is, low)) return false;
        boolean built = PlayerBuilt.anyIn(level, x >> 4, z >> 4);
        rocks.bed(true);
        int n;
        if (down) {
            n = SeaColumn.lower(level, chunk, m, x, z, sea, low, built, rocks);
        } else {
            BlockState over = rocks.at(x, low, z, true);
            BlockPos p = new BlockPos(x, sea - 1 + low, z);
            boolean strew = (over.is(Blocks.GRAVEL) || over.is(ModBlocks.VOLCANIC_BLACK_SAND.get())) && !(built && PlayerBuilt.contains(level, p));
            if (strew) level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, over), 2);
            n = strew ? 1 : 0;
        }
        rocks.bed(false);
        if (n > 0 && h > -8) com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markChunk(level, x >> 4, z >> 4);
        return n > 0;
    }

    private boolean near(int dx, int dz) {
        return guarded != null && guarded[(dx + half()) * (2 * half() + 1) + dz + half()];
    }

    /**
     * Whether a column and those two blocks round it have ground of the island's or the sea's own on top, and the column
     * nothing else from height {@code is} down to {@code low}: a wreck may lie buried under a skin of ash.
     */
    private boolean worn(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea, int is, int low) {
        boolean tfc = com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active();
        for (int h = is; h >= low; h--) {
            BlockState s = chunk.getBlockState(m.set(x, sea - 1 + h, z));
            if (tfc ? wood(s) : !s.isAir() && !s.is(Blocks.WATER) && !own(s)) return false;
        }
        if (tfc) return true;
        for (int dx = -2; dx <= 2; dx += 2) {
            for (int dz = -2; dz <= 2; dz += 2) {
                LevelChunk c = level.getChunkSource().getChunkNow((x + dx) >> 4, (z + dz) >> 4);
                if (c == null) return false;
                int h = SeaColumn.height(level, c, m, x + dx, z + dz, sea);
                if (h == SeaColumn.NONE) return false;
                BlockState s = c.getBlockState(m.set(x + dx, sea - 1 + (int) Math.ceil(h / (double) SeaColumn.WHOLE), z + dz));
                if (!own(s)) return false;
            }
        }
        return true;
    }

    /** Rock and loose ground of the island's or the sea's. */
    private static boolean own(BlockState s) {
        return s.is(Blocks.GRAVEL) || s.is(Blocks.SAND) || s.is(Blocks.CLAY) || s.is(Blocks.MUD) || s.is(Blocks.TUFF)
                || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.OBSIDIAN)
                || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.MAGMA_BLOCK) || s.is(ModBlocks.VOLCANIC_BLACK_SAND.get())
                || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(ModBlocks.BASALT_LAYER.get()) || s.is(ModBlocks.VOLCANIC_ASH.get())
                || s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || s.is(net.minecraft.tags.BlockTags.DIRT);
    }

    /** What a wreck is made of. */
    private static boolean wood(BlockState s) {
        return s.is(net.minecraft.tags.BlockTags.PLANKS) || s.is(net.minecraft.tags.BlockTags.LOGS)
                || s.is(net.minecraft.tags.BlockTags.WOODEN_STAIRS) || s.is(net.minecraft.tags.BlockTags.WOODEN_SLABS)
                || s.is(net.minecraft.tags.BlockTags.WOODEN_FENCES) || s.is(net.minecraft.tags.BlockTags.WOODEN_DOORS)
                || s.is(net.minecraft.tags.BlockTags.WOODEN_TRAPDOORS);
    }

    /** The rubble at a cliff's foot in a column the sea has taken ({@link SeaCliff#rubble}), by the land that stands round it. */
    private double foot(int x, int z, int dx, int dz, double cliff) {
        int beside = 0, about = 0;
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                int far = a * a + b * b;
                if (far == 0 || far > 4 || !field.stands(dx + a, dz + b, gone)) continue;
                if (far == 1) beside++;
                else about++;
            }
        }
        return SeaCliff.rubble(island.plan, x, z, beside, about, cliff);
    }

    private final double[] round = new double[8];

    /**
     * Takes down a post the sunk lake left standing in the crater ({@link IslandWaves#post}), to the ground round it.
     * Only rock the island or its lava laid goes, never a block a player set nor anything it does not know.
     */
    private boolean fell(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea, double h, IslandRocks rocks) {
        int n = 0;
        for (int i = 0; i < 9; i++) {
            if (i == 4) continue;
            int ax = x + i % 3 - 1, az = z + i / 3 - 1;
            LevelChunk c = level.getChunkSource().getChunkNow(ax >> 4, az >> 4);
            int v = c == null ? SeaColumn.NONE : SeaColumn.height(level, c, m, ax, az, sea);
            // One that cannot be told is taken to stand as high: the post then stays.
            round[n++] = v == SeaColumn.NONE ? h : v / (double) SeaColumn.WHOLE;
        }
        double down = IslandWaves.post(h, round);
        if (down >= h) return false;
        int to = (int) Math.round(down);
        for (int y = sea - 1 + (int) Math.ceil(h); y > sea - 1 + to; y--) if (!laid(chunk.getBlockState(m.set(x, y, z)))) return false;
        rocks.rubble(true);
        int gone = SeaColumn.lower(level, chunk, m, x, z, sea, to, PlayerBuilt.anyIn(level, x >> 4, z >> 4), rocks);
        rocks.rubble(false);
        if (gone > 0) com.jeladastudios.ftsgeology.compat.dh.QuakeFarView.markChunk(level, x >> 4, z >> 4);
        return gone > 0;
    }

    /** Whether a block is one the island or its lava sets. */
    private static boolean laid(BlockState s) {
        return glows(s) || loose(s) || ash(s) || s.is(ModBlocks.BASALT_LAYER.get()) || s.is(ModBlocks.VOLCANIC_ASH.get())
                || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.OBSIDIAN)
                || com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.isRock(s);
    }

    /** How far in from the sea a slope settles back, blocks. */
    private static final float SLOPE = 40;

    /** The day being worked up to, the code of what has gone by then, and how far each column lies from that. */
    private double day;
    private int gone;
    private float[] near;
    /** How far each column of the open sea lies from the land, and the most blocks one goes down in this round. */
    private float[] off;
    private int deepest;
    /** By bearing how much of a cliff the coast is. */
    private float[] cliffs;
    /** How high the ground stays by column for what players built on it or beside it; null where nobody built. */
    private float[] holds;
    /** The columns within {@link #ROOM} blocks of anything a player placed, at any depth; null where nobody built. */
    private boolean[] guarded;
    /** How far from its last torch a room may go on. */
    private static final int ROOM = 12;

    // The look at the coast: the columns read so far, and the sum over them, made off the server thread.
    private short[] top;
    private byte[] rock;
    private float[] age, laid;
    private int read;
    private double looked;
    private java.util.concurrent.CompletableFuture<Seen> sum;

    /** What a look at the island gives: the day the sea takes each column on and the year it greens in. */
    private record Seen(WaveField waves, IslandMeadow meadow) {}

    /** Reads the coast as it stands, some columns a tick, and has each one's day worked out. Returns whether that is done. */
    private boolean look(ServerLevel level, double now, double strength) {
        int half = half(), n = 2 * half + 1;
        if (sum != null) {
            if (!sum.isDone()) return false;
            Seen seen = sum.isCompletedExceptionally() ? null : sum.join();
            if (seen == null) GeysersMod.LOGGER.warn("Island {}: the waves' work could not be summed", island.id);
            letGo();
            WaveField f = seen == null ? null : seen.waves;
            if (seen == null || (f == null ? strength > 0 : f.strength != strength)) return false;
            meadow = seen.meadow;
            colonies = meadow.colonies;
            meadowSince = meadow.since;
            if (f == null || f == field) return true;
            field = f;
            older = false;
            full = Math.max(full, f.land);
            GeysersMod.LOGGER.info("SEA_ISLAND {} coast looked at on day {}: {} columns, {} the most it had", island.id, Math.round(f.since), f.land, full);
            return true;
        }
        if (top == null || top.length != n * n) {
            letGo();
            top = new short[n * n];
            rock = new byte[n * n];
            age = new float[n * n];
            laid = new float[n * n];
            java.util.Arrays.fill(top, (short) -999);
            // From the day the waves had come to: what they were behind by is made up like any day nobody saw.
            // Not so in an island of an earlier version: weeks of the new law at once would be a leap.
            looked = older ? now : years;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel();
        for (int k = 0; k < LOOK && read < top.length; k++, read++) {
            int dx = read / n - half, dz = read % n - half, x = island.plan.x() + dx, z = island.plan.z() + dz;
            if (Math.hypot(dx, dz) > half) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) return false;
            int h = SeaColumn.height(level, chunk, m, x, z, sea);
            if (h == SeaColumn.NONE) continue;
            top[read] = (short) Math.max(-999, Math.min(h, 8 * 200));
            if (h <= 0) continue;
            int y = sea - 1 + (int) Math.ceil(h / (double) SeaColumn.WHOLE);
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            // A thin sheet on top says nothing of what the waves meet: the rock under it does.
            if (sheet(s)) s = chunk.getBlockState(m.set(x, y - 1, z));
            rock[read] = island.delta.has(x, z) || hard(s) ? WaveField.LAVA : s.is(Blocks.PACKED_MUD) ? WaveField.SET : WaveField.LOOSE;
            boolean young = island.delta.young(x, z) || island.again.fresh(x, z, looked, Math.max(0, looked - hot) + 0.05);
            double from = young ? hot : IslandWaves.along(this.from, Math.atan2(dz, dx));
            age[read] = (float) (IslandWaves.YEAR * Math.max(0, looked - from));
            laid[read] = (float) Math.max(island.again.laidIn(x, z, h / (double) SeaColumn.WHOLE), hot > 0.3 && island.delta.young(x, z) ? hot : -1);
        }
        if (read < top.length) return false;
        WaveField.Coast c = new WaveField.Coast(half, top, rock, age);
        double day = looked * IslandWaves.YEAR;
        boolean whole = whole();
        int most = full;
        WaveField has = field;
        IslandMeadow.Colony[] at = colonies;
        IslandMeadow.Ground g = new IslandMeadow.Ground(half, top, rock, laid);
        // Plants came by the old rule after half a year.
        double since = at != null ? meadowSince : looked > 0.5 ? looked : -1;
        sum = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            WaveField f = has != null || strength <= 0 ? has : WaveField.solve(island.plan, c, day, strength, whole, most);
            return new Seen(f, IslandMeadow.solve(island.plan, g, f, at, since));
        }, net.minecraft.Util.backgroundExecutor());
        return false;
    }

    private void letGo() {
        top = null;
        rock = null;
        age = null;
        laid = null;
        sum = null;
        read = 0;
    }

    private static boolean sheet(BlockState s) {
        return s.is(ModBlocks.BASALT_LAYER.get()) || s.is(ModBlocks.VOLCANIC_ASH.get());
    }

    /** Lava and what else stands up to the waves. */
    private static boolean hard(BlockState s) {
        return !loose(s) && !ash(s) && !sheet(s) && !s.is(Blocks.PACKED_MUD) && !s.is(Blocks.COARSE_DIRT) && !s.is(Blocks.GRASS_BLOCK);
    }

    /** Turns what still glows in a column to the rock it sets to: the lava of an island is cold within months. */
    private boolean cool(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea) {
        boolean any = false;
        for (int y0 = sea - 16 & ~15; y0 < sea + 64; y0 += 16) {
            int s = chunk.getSectionIndex(y0);
            if (s < 0 || s >= chunk.getSectionsCount() || !chunk.getSection(s).maybeHas(IslandAge::glows)) continue;
            for (int y = y0; y < y0 + 16; y++) {
                BlockState b = chunk.getBlockState(m.set(x, y, z));
                if (!glows(b)) continue;
                BlockPos p = m.immutable();
                BlockState cold = b.is(ModBlocks.MOLTEN_LAVA.get()) ? MoltenLavaBlock.orphanRock(level, p, b) : b;
                level.setBlock(p, cold.getBlock() instanceof CoolingCrustBlock ? island.rocks().skin(x, y - sea + 1, z) : cold, 2);
                any = true;
            }
        }
        return any;
    }

    private static boolean glows(BlockState s) {
        return s.is(ModBlocks.MOLTEN_LAVA.get()) || s.getBlock() instanceof CoolingCrustBlock;
    }

    /** What the years do to dry ground: warm tephra sets to rock, and plants come up from where the sea left their seeds. */
    private int ground(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int dx, int dz, double d, double h, int sea) {
        IslandShape.Plan p = island.plan;
        int y = sea - 1 + (int) Math.ceil(h);
        BlockState top = chunk.getBlockState(m.set(x, y, z));
        // A thin sheet of grit on top is washed off or worked in before anything takes hold under it.
        boolean sheet = top.is(ModBlocks.BASALT_LAYER.get()) || top.is(ModBlocks.VOLCANIC_ASH.get());
        if (sheet) top = chunk.getBlockState(m.set(x, --y, z));
        double dice = SeedHash.rand01(SeedHash.hash(p.seed(), x, z, 0xA6E));
        if (to > 1 && d < 0.55 * p.r()) {
            double warm = 1 - d / (0.55 * p.r()) + 0.7 * ValueNoise.noise(x + p.noise(), z - p.noise(), 13);
            // Yellow brown palagonite: first where the lava keeps it hot, and further out as the years go by.
            if (warm > 0.55 - Math.min(0.35, 0.03 * to) && (to - 1) > dice * 1.5 && (loose(top) || ash(top))) {
                int n = 0;
                for (int i = 0; i < 4; i++) {
                    BlockState s = chunk.getBlockState(m.set(x, y - i, z));
                    if (!loose(s) && !ash(s) || PlayerBuilt.contains(level, m)) break;
                    double q = ValueNoise.noise3D(x, (y - i) * 3 / 2, z, 4, 3);
                    level.setBlock(m.immutable(), (q > 0.15 ? Blocks.PACKED_MUD : Blocks.TUFF).defaultBlockState(), 2);
                    n++;
                }
                if (n > 0 && sheet) level.setBlock(new BlockPos(x, y + 1, z), Blocks.AIR.defaultBlockState(), 2);
                return n > 0 ? 1 : 0;
            }
        }
        // The first plants on the shore, the meadow round the gulls, a tuft here and there: each column has its year.
        double due = meadow.year(dx, dz);
        if (to < due && meadow.since >= 0 && withers(due, d, dice) && (top.is(Blocks.COARSE_DIRT) || top.is(Blocks.GRASS_BLOCK))) return wither(level, chunk, x, y, z, sea);
        if (to < due || h < 3 || near != null && near[(dx + field.half) * field.n + dz + field.half] < IslandMeadow.BEACH) return 0;
        boolean tuft = meadow.tuft(dx, dz), old = to > due + 3;
        BlockPos g = new BlockPos(x, y, z), over = g.above();
        BlockState on = chunk.getBlockState(over);
        if (top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.COARSE_DIRT)) meadow.stood(dx, dz, true);
        else if (meadow.stood(dx, dz)) return 0;
        if (sheet && (top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.COARSE_DIRT))) {
            // Grass a later eruption only dusted comes up through it within half a year.
            if (to - hot < 0.5 || PlayerBuilt.contains(level, g) || PlayerBuilt.contains(level, over)) return 0;
            plant(level, over, IslandMeadow.Plant.SHORT);
            return 1;
        }
        if (top.is(Blocks.GRASS_BLOCK)) {
            // Tall grass and flowers come into a meadow that has stood some years.
            if (tuft || !old || !on.is(Blocks.GRASS)) return 0;
            IslandMeadow.Plant kind = IslandMeadow.plant(p, x, z);
            if (kind == IslandMeadow.Plant.NONE || kind == IslandMeadow.Plant.SHORT || PlayerBuilt.contains(level, over)) return 0;
            plant(level, over, kind);
            return 1;
        }
        // Where a plant has stood a few years there is soil, and grass closes over it.
        if (top.is(Blocks.COARSE_DIRT)) {
            if (tuft && !old || PlayerBuilt.contains(level, g)) return 0;
            level.setBlock(g, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            return 1;
        }
        boolean takes = loose(top) || ash(top) || top.is(Blocks.PACKED_MUD) || laid(top) && !glows(top);
        if (!takes || !sheet && !on.isAir() || PlayerBuilt.contains(level, g) || PlayerBuilt.contains(level, over)) return 0;
        level.setBlock(g, (tuft && !old ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
        IslandMeadow.Plant kind = tuft ? IslandMeadow.Plant.SHORT : IslandMeadow.plant(p, x, z);
        plant(level, over, kind == IslandMeadow.Plant.NONE || old ? kind : IslandMeadow.Plant.SHORT);
        planted++;
        meadow.stood(dx, dz, true);
        return 1;
    }

    /** Whether a plant the old rule scattered there has had its time: over five years, and not where a meadow soon comes to. */
    private boolean withers(double due, double d, double dice) {
        // Only on the island itself, never on some other shore within its reach.
        return to > meadow.since + 1 + 4 * dice && due > to + 3 && d < 1.35 * island.plan.r();
    }

    /** Takes such a plant away and leaves the island's own ground; nothing of a player's, and nothing that is more than grass. */
    private int wither(ServerLevel level, LevelChunk chunk, int x, int y, int z, int sea) {
        BlockPos g = new BlockPos(x, y, z), over = g.above();
        BlockState on = chunk.getBlockState(over);
        if (!on.isAir() && !on.is(Blocks.GRASS) || PlayerBuilt.contains(level, g) || PlayerBuilt.contains(level, over)) return 0;
        if (!on.isAir()) level.setBlock(over, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(g, island.rocks().at(x, y - sea + 1, z, true), 2);
        return 1;
    }

    private static void plant(ServerLevel level, BlockPos p, IslandMeadow.Plant kind) {
        if (kind == IslandMeadow.Plant.TALL) {
            if (level.getBlockState(p.above()).isAir()) net.minecraft.world.level.block.DoublePlantBlock.placeAt(level, Blocks.TALL_GRASS.defaultBlockState(), p, 2);
            return;
        }
        level.setBlock(p, (switch (kind) {
            case SHORT -> Blocks.GRASS;
            case WHITE -> Blocks.OXEYE_DAISY;
            case YELLOW -> Blocks.DANDELION;
            case BLUE -> Blocks.AZURE_BLUET;
            default -> Blocks.AIR;
        }).defaultBlockState(), 2);
    }

    private static boolean loose(BlockState s) {
        return s.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) || s.is(Blocks.GRAVEL) || s.is(Blocks.MUD);
    }

    private static boolean ash(BlockState s) {
        return s.is(Blocks.TUFF) || s.is(Blocks.DRIPSTONE_BLOCK);
    }

    /** Whether the waves are to take all of it. */
    private boolean whole() {
        return island.fate != IslandClock.Fate.ISLE;
    }

    private int half() {
        return (int) Math.min(island.foot(), 2.1 * island.plan.r());
    }

    /**
     * Where the ness has its root: the coast in the island's lee as it stands. In an island of an earlier version that is
     * where the waves of then have it, or the ness it has would be laid again beside the old one.
     */
    private double root(double strength) {
        double th = island.plan.notch() + Math.PI, shore = leeCoast >= 0 ? leeCoast : IslandWaves.along(coast, th);
        return shore - IslandWaves.back(island.plan, th, shore, leeCoast >= 0 ? leeTall : IslandWaves.along(tall, th), 0, years, strength,
                whole() ? IslandWaves.ALL : IslandWaves.MOST);
    }

    /** How high the lava lies round its vent, blocks over the sea; 0 where no lava came or not all of it is in memory. */
    private double floor;

    private double floor(ServerLevel level) {
        if (island.pours <= 0) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double[] all = new double[48];
        for (int i = 0; i < all.length; i++) {
            double th = i * 2 * Math.PI / all.length, d = IslandWaves.CONE + 1 + i % 3;
            int x = island.plan.x() + (int) Math.round(Math.cos(th) * d), z = island.plan.z() + (int) Math.round(Math.sin(th) * d);
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            int h = chunk == null ? SeaColumn.NONE : SeaColumn.height(level, chunk, m, x, z, level.getSeaLevel());
            if (h == SeaColumn.NONE) return 0;
            all[i] = h / (double) SeaColumn.WHOLE;
        }
        java.util.Arrays.sort(all);
        // The middle of it, and never the sea the waves have let in on one side.
        return Math.max(5, all[all.length / 2]);
    }

    /** Looks once at the coast it was born with. */
    private boolean measure(ServerLevel level) {
        make();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel(), hards = 0;
        for (int i = 0; i < IslandWaves.WAYS; i++) {
            double th = i * 2 * Math.PI / IslandWaves.WAYS, best = 0;
            for (int d = half(); d > 0 && best == 0; d--) {
                int x = island.plan.x() + (int) Math.round(Math.cos(th) * d), z = island.plan.z() + (int) Math.round(Math.sin(th) * d);
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) {
                    coast = null;
                    return false;
                }
                int h = SeaColumn.height(level, chunk, m, x, z, sea);
                if (h == SeaColumn.NONE || h < SeaColumn.WHOLE) continue;
                best = d;
                BlockState s = chunk.getBlockState(m.set(x, sea - 1 + (h + 7) / 8, z));
                // A thin sheet on top says nothing of what the waves meet: the rock under it does.
                if (s.is(ModBlocks.BASALT_LAYER.get()) || s.is(ModBlocks.VOLCANIC_ASH.get())) s = chunk.getBlockState(m.set(x, sea - 2 + (h + 7) / 8, z));
                hard[i] = island.delta.has(x, z) || !loose(s) && !ash(s) && !s.is(ModBlocks.BASALT_LAYER.get()) && !s.is(ModBlocks.VOLCANIC_ASH.get());
                if (hard[i]) hards++;
                for (int b = 0; b < 26 && d - b > 0; b += 2) {
                    int bx = island.plan.x() + (int) Math.round(Math.cos(th) * (d - b)), bz = island.plan.z() + (int) Math.round(Math.sin(th) * (d - b));
                    LevelChunk c = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
                    int v = c == null ? 0 : SeaColumn.height(level, c, m, bx, bz, sea);
                    if (v != SeaColumn.NONE) tall[i] = Math.max(tall[i], v / 8f);
                }
            }
            coast[i] = (float) best;
        }
        // One gully or one knob is not the height of a cliff: the bearings beside it count too.
        tall = IslandWaves.smooth(tall, 5);
        GeysersMod.LOGGER.info("SEA_ISLAND {} coast taken: lava on {} of {} bearings", island.id, hards, IslandWaves.WAYS);
        return true;
    }

    /**
     * A later eruption is over (round 423), {@code now} years after the birth: where it built the coast out, that coast is
     * the one the waves work on, from today. Without this they went on where they were and took all of it at the next look.
     * The rest of the coast keeps its own age. Returns whether every chunk of it was in memory.
     */
    boolean grown(ServerLevel level, double now) {
        hot = now;
        double was = years * IslandWaves.YEAR;
        // What the waves were behind by when it woke is let go.
        years = now;
        // Not looked at yet since the birth: the first look takes it all in.
        if (coast == null) return true;
        if (leeCoast < 0) {
            double lee = island.plan.notch() + Math.PI;
            leeCoast = IslandWaves.along(coast, lee);
            leeTall = IslandWaves.along(tall, lee);
        }
        // A round broken off is begun again from the years it had come to.
        at = -1;
        float[] edges = edges(was);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel(), built = 0;
        float[] far = new float[IslandWaves.WAYS], high = tall.clone();
        boolean[] rock = hard.clone();
        for (int i = 0; i < far.length; i++) {
            double th = i * 2 * Math.PI / far.length;
            for (int d = half(); d > edges[i] + 1.5; d--) {
                int x = island.plan.x() + (int) Math.round(Math.cos(th) * d), z = island.plan.z() + (int) Math.round(Math.sin(th) * d);
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) return false;
                boolean lava = island.delta.young(x, z);
                if (!lava && !island.again.fresh(x, z, now, 0.5)) continue;
                int h = SeaColumn.height(level, chunk, m, x, z, sea);
                if (h == SeaColumn.NONE || h < SeaColumn.WHOLE) continue;
                far[i] = d;
                rock[i] = lava;
                high[i] = h / 8f;
                for (int b = 2; b < 26 && d - b > 0; b += 2) {
                    int bx = island.plan.x() + (int) Math.round(Math.cos(th) * (d - b)), bz = island.plan.z() + (int) Math.round(Math.sin(th) * (d - b));
                    LevelChunk c = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
                    int v = c == null ? SeaColumn.NONE : SeaColumn.height(level, c, m, bx, bz, sea);
                    if (v != SeaColumn.NONE) high[i] = Math.max(high[i], v / 8f);
                }
                break;
            }
        }
        for (int i = 0; i < far.length; i++) {
            if (far[i] <= 0) continue;
            coast[i] = far[i];
            hard[i] = rock[i];
            tall[i] = high[i];
            from[i] = (float) now;
            built++;
        }
        // The waves begin anew on the coast as it stands now, and what was buried greens from the meadow that is left.
        field = null;
        meadow = null;
        letGo();
        GeysersMod.LOGGER.info("SEA_ISLAND {} coast built out on {} of {} bearings", island.id, built, IslandWaves.WAYS);
        return true;
    }

    /** Columns that stand dry as the waves have left them; from the island's shape before the first look at it. */
    double dry() {
        return field == null ? Math.PI * 1.1 * island.plan.r() * island.plan.r() : field.stands(years * IslandWaves.YEAR);
    }

    /** Columns the waves have taken since the coast was last looked at: since the last eruption, or the birth. */
    int taken() {
        return field == null ? 0 : field.land - field.stands(years * IslandWaves.YEAR);
    }

    /** By bearing, how far out the land goes on a day, blocks from the vent. */
    private float[] edges(double day) {
        if (field == null) return coast.clone();
        float[] out = new float[IslandWaves.WAYS];
        int g = field.gone(day);
        for (int i = 0; i < out.length; i++) {
            double th = i * 2 * Math.PI / out.length, cos = Math.cos(th), sin = Math.sin(th);
            for (int d = field.half; d > 0 && out[i] == 0; d--) {
                if (field.stands((int) Math.round(cos * d), (int) Math.round(sin * d), g)) out[i] = d;
            }
        }
        return out;
    }

    /**
     * The years an eruption took do not count for the coast: its grit and lava feed the beaches faster than the waves take
     * them, so it stands where it stood when the island woke. {@code began}, {@code now}: the island's years.
     */
    void spared(double began, double now) {
        double by = now - began;
        for (int i = 0; i < from.length; i++) from[i] = (float) Math.min(now, from[i] + by);
    }

    /** Bearings with a player's block near their coast: these the sea leaves alone from now on. */
    private void keepers(ServerLevel level) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel();
        float[] edges = edges(to * IslandWaves.YEAR);
        for (int i = 0; i < kept.length; i++) {
            if (kept[i] || coast[i] <= 0) continue;
            double th = i * 2 * Math.PI / IslandWaves.WAYS;
            double edge = edges[i];
            int x0 = island.plan.x() + (int) (Math.cos(th) * edge), z0 = island.plan.z() + (int) (Math.sin(th) * edge);
            if (!PlayerBuilt.anyIn(level, x0 >> 4, z0 >> 4) && !PlayerBuilt.anyIn(level, (x0 + 5) >> 4, (z0 + 5) >> 4)
                    && !PlayerBuilt.anyIn(level, (x0 - 5) >> 4, (z0 - 5) >> 4)) continue;
            for (int a = -6; a <= 6 && !kept[i]; a++) {
                for (int b = -6; b <= 6 && !kept[i]; b++) {
                    for (int y = sea - 6; y < sea + 34; y++) {
                        if (PlayerBuilt.contains(level, m.set(x0 + a, y, z0 + b))) {
                            kept[i] = true;
                            break;
                        }
                    }
                }
            }
        }
    }

    /** What players have built on the island, as the height its ground keeps round it ({@link WaveField#slopes}). */
    private float[] holds(ServerLevel level) {
        int half = half(), n = 2 * half + 1, sea = level.getSeaLevel(), x0 = island.plan.x() - half, z0 = island.plan.z() - half;
        float[] out = null;
        boolean[] at = null;
        for (int cx = x0 >> 4; cx <= x0 + n - 1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z0 + n - 1 >> 4; cz++) {
                if (!PlayerBuilt.anyIn(level, cx, cz)) continue;
                for (long p : PlayerBuilt.inChunk(level, cx, cz)) {
                    int dx = BlockPos.getX(p) - x0, dz = BlockPos.getZ(p) - z0, h = BlockPos.getY(p) - sea;
                    if (dx < 0 || dz < 0 || dx >= n || dz >= n) continue;
                    if (at == null) at = new boolean[n * n];
                    at[dx * n + dz] = true;
                    if (h < -6 || h > 60) continue;
                    if (out == null) {
                        out = new float[n * n];
                        java.util.Arrays.fill(out, WaveField.NO_HOLD);
                    }
                    // The lowest of a column's blocks: what is under it is the ground it stands on.
                    float was = out[dx * n + dz];
                    out[dx * n + dz] = was == WaveField.NO_HOLD ? h : Math.min(was, h);
                }
            }
        }
        if (out != null) WaveField.slopes(out, n);
        guarded = at == null ? null : WaveField.about(at, n, ROOM);
        return out;
    }
}
