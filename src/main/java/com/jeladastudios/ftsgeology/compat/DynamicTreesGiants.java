// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dynamictrees.DynamicTreesPack;
import com.jeladastudios.ftsgeology.worldgen.BareSummits;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import com.jeladastudios.ftsgeology.worldgen.tree.BigTrees;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeCode;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeStands.Stand;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The big trees ({@link BigTrees}) grown as trees of Dynamic Trees: they stand where they would have stood, on the same
 * skeleton, but as one living tree that grows on, falls over when its trunk is cut and drops its logs where it lands.
 *
 * <p>What a larch or a cedar is to Dynamic Trees -- how thick its trunk gets, how its leaves lie round a twig, its seed
 * -- is data, and it is in this mod's tree pack for Dynamic Trees ({@link DynamicTreesPack}). A species the pack does not
 * carry is not grown here, and {@link BigTrees} lays it as blocks; so without Dynamic Trees, or with the support for it
 * switched off, nothing here plants and no tree is ever there twice.</p>
 *
 * <p>Dynamic Trees is not a dependency (MIT): its species, its tree codes and its growing of one are looked up by name
 * once.</p>
 */
public final class DynamicTreesGiants implements BigTrees.Planter {

    /** Whose species are asked for: this mod's own. */
    private static final String PACK = GeysersMod.MODID;

    /** The cells from the foot a tree of the pack may be long; its families say the same to Dynamic Trees. */
    static final int LONGEST = 48;

    private final Method find, valid, code, careful, generate, context;
    private final Constructor<?> generation;
    private final Object anywhere, making;
    /** The species found, once per species; a species that is not there is kept as {@link #NONE}. */
    private final Object[] species = new Object[Species.values().length];
    private static final Object NONE = new Object();

    private DynamicTreesGiants() throws ReflectiveOperationException {
        String dt = "com.ferreusveritas.dynamictrees.";
        Class<?> kind = Class.forName(dt + "tree.species.Species"), level = Class.forName(dt + "util.LevelContext"),
                bounds = Class.forName(dt + "util.SafeChunkBounds"), jo = Class.forName(dt + "worldgen.JoCode"),
                where = Class.forName(dt + "worldgen.GenerationContext");
        find = Class.forName(dt + "api.TreeRegistry").getMethod("findSpecies", ResourceLocation.class);
        valid = kind.getMethod("isValid");
        code = kind.getMethod("getJoCode", String.class);
        careful = jo.getMethod("setCareful", boolean.class);
        generate = jo.getMethod("generate", where);
        context = level.getMethod("create", LevelAccessor.class);
        generation = where.getConstructor(level, kind, BlockPos.class, BlockPos.MutableBlockPos.class, Holder.class,
                Direction.class, int.class, bounds);
        anywhere = bounds.getField("ANY").get(null);
        making = bounds.getField("ANY_WG").get(null);
    }

    /** Takes over the planting of the big trees where Dynamic Trees is installed. */
    public static void register() {
        if (!ModList.get().isLoaded("dynamictrees")) return;
        try {
            keepOff();
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Dynamic Trees may crowd the big trees: {}", e.toString());
        }
        try {
            BigTrees.planter(new DynamicTreesGiants());
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Dynamic Trees could not take the big trees; they stay as blocks: {}", e.toString());
        }
    }

    /**
     * Keeps the forest of Dynamic Trees off the big trees. It strews its trees as discs over each chunk, after ours stand;
     * a disc that reaches into the boughs of a big tree is left out. Two trees whose wood touches are one tree with two
     * roots to Dynamic Trees, and it tore both down: every fifth larch was lost to a spruce.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void keepOff() throws ReflectiveOperationException {
        String dt = "com.ferreusveritas.dynamictrees.";
        Class<?> event = Class.forName(dt + "event.PoissonDiscProviderCreateEvent"),
                provider = Class.forName(dt + "api.worldgen.PoissonDiscProvider"), disc = Class.forName(dt + "systems.poissondisc.PoissonDisc");
        Method get = event.getMethod("getPoissonDiscProvider"), set = event.getMethod("setPoissonDiscProvider", provider),
                level = event.getMethod("getLevel");
        Field x = disc.getField("x"), z = disc.getField("z"), radius = disc.getField("radius");
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, (Class<Event>) event.asSubclass(Event.class), made -> {
            try {
                if (!(level.invoke(made) instanceof ServerLevelAccessor at)) return;
                ServerLevel world = at.getLevel();
                Object dense = asDense(at, world), own = dense == null ? get.invoke(made) : dense;
                set.invoke(made, Proxy.newProxyInstance(provider.getClassLoader(), new Class<?>[] {provider}, (self, asked, args) -> {
                    Object answer;
                    try {
                        answer = asked.invoke(own, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (!asked.getName().equals("getPoissonDiscs") || !(answer instanceof List discs) || discs.isEmpty()) return answer;
                    int x0 = (int) args[0] << 4, z0 = (int) args[2] << 4;
                    List<BigTrees.Spot> spots = BigTrees.reaching(world, x0 - CROWN, z0 - CROWN, x0 + 15 + CROWN, z0 + 15 + CROWN);
                    List kept = new ArrayList(discs.size());
                    for (Object d : discs) {
                        if (clear(spots, x.getInt(d), z.getInt(d), radius.getInt(d)) && !onSummit(world, x.getInt(d), z.getInt(d))) kept.add(d);
                    }
                    return kept;
                }));
            } catch (ReflectiveOperationException e) {
                GeysersMod.LOGGER.warn("Dynamic Trees may crowd the big trees: {}", e.toString());
            }
        });
    }

    /** The widest disc a tree of a mountain forest stands on: its spruces stand as close as the fixed ones did. */
    private static final int CLOSE = 3;

    /**
     * Dynamic Trees' own strewing of trees for this world, asked how dense a forest is by the biome its ground is in; null
     * where its own way is kept. It asks for the biome at the very top of the world, and there every one of this mod's
     * forests, which lie by height, was the snow over them: two trunks a chunk stood where the list says a full forest. In
     * the mountain forests a tree is given no more room than {@link #CLOSE}. Only in worlds with the big trees' revision:
     * the forest of an older one goes on as it began.
     */
    private static Object asDense(ServerLevelAccessor at, ServerLevel world) {
        if (!WorldgenRevision.has(WorldgenRevision.BIG_TREES) || !Relief.active() || world.dimension() != Level.OVERWORLD
                || !GeologyWorld.isOwn(world)) return null;
        try {
            String dt = "com.ferreusveritas.dynamictrees.";
            Class<?> asks = Class.forName(dt + "api.worldgen.RadiusCoordinator"), strews = Class.forName(dt + "systems.poissondisc.LevelPoissonDiscProvider");
            LevelAccessor grounded = (LevelAccessor) Proxy.newProxyInstance(LevelAccessor.class.getClassLoader(), new Class<?>[] {LevelAccessor.class}, (self, asked, args) -> {
                // The only answers of three whole numbers that are a biome: which one is in a cell of four blocks.
                if (args != null && args.length == 3 && asked.getReturnType() == Holder.class && args[0] instanceof Integer qx && args[2] instanceof Integer qz) {
                    return onGround(world, qx, qz);
                }
                try {
                    return asked.invoke(at, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
            Object own = Class.forName(dt + "worldgen.BiomeRadiusCoordinator").getConstructor(ResourceLocation.class, LevelAccessor.class)
                    .newInstance(world.dimension().location(), grounded);
            Object close = Proxy.newProxyInstance(asks.getClassLoader(), new Class<?>[] {asks}, (self, asked, args) -> {
                Object answer;
                try {
                    answer = asked.invoke(own, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
                if (!(answer instanceof Integer radius) || radius <= CLOSE || args == null || args.length != 2) return answer;
                Holder<Biome> b = onGround(world, (int) args[0] >> 2, (int) args[1] >> 2);
                return b.is(MONTANE) || b.is(SUBALPINE) ? (Object) CLOSE : answer;
            });
            return strews.getMethod("setSeed", Long.class).invoke(strews.getConstructor(asks).newInstance(close), world.getSeed());
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Dynamic Trees' mountain forests stay thin: {}", e.toString());
            return null;
        }
    }

    private static final ResourceKey<Biome> MONTANE = ResourceKey.create(Registries.BIOME, new ResourceLocation(PACK, "montane_forest")),
            SUBALPINE = ResourceKey.create(Registries.BIOME, new ResourceLocation(PACK, "subalpine_forest"));

    /** The biome the ground of a cell of four blocks lies in, from the terrain's functions. */
    private static Holder<Biome> onGround(ServerLevel level, int qx, int qz) {
        return level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(qx,
                ReliefChunkGenerator.top((qx << 2) + 2, (qz << 2) + 2) + 1 >> 2, qz, level.getChunkSource().randomState().sampler());
    }

    /**
     * Whether a place lies on a named mountain's snow, where no tree is ({@link BareSummits}). Dynamic Trees lays all its
     * trees of a chunk as one feature with no biome asked at each, so that rule never met them. Answered from the terrain's
     * functions, never from a chunk: Dynamic Trees makes one provider for a whole dimension, and the chunks at hand when
     * it was made are not those of a later call.
     */
    private static boolean onSummit(ServerLevel level, int x, int z) {
        if (!Relief.active() || level.dimension() != Level.OVERWORLD || !GeologyWorld.isOwn(level)) return false;
        return BareSummits.bare(level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2,
                ReliefChunkGenerator.top(x, z) + 1 >> 2, z >> 2, level.getChunkSource().randomState().sampler()));
    }

    /** The widest disc of Dynamic Trees, and how far a tree's leaves hang out past its last wood. */
    private static final int CROWN = 8, FRINGE = 2;

    /** Whether a tree of a radius may stand at a place with its wood clear of every big tree's. */
    static boolean clear(List<BigTrees.Spot> spots, int x, int z, int radius) {
        for (BigTrees.Spot s : spots) {
            double dx = s.stand().x() - x, dz = s.stand().z() - z, off = Math.max(3, s.stand().shape().reach + radius - FRINGE);
            if (dx * dx + dz * dz < off * off) return false;
        }
        return true;
    }

    private Object species(Species s) {
        Object o = species[s.ordinal()];
        if (o != null) return o == NONE ? null : o;
        try {
            o = find.invoke(null, new ResourceLocation(PACK, s.name().toLowerCase(Locale.ROOT)));
            if (o == null || !(boolean) valid.invoke(o)) o = NONE;
        } catch (ReflectiveOperationException | LinkageError e) {
            o = NONE;
        }
        if (o == NONE) GeysersMod.LOGGER.info("Big trees: {} is not in the Dynamic Trees pack, it stays as blocks", s);
        species[s.ordinal()] = o;
        return o == NONE ? null : o;
    }

    @Override
    public boolean grows(Species s) {
        return DynamicTreesPack.on() && species(s) != null;
    }

    @Override
    public boolean plant(WorldGenLevel level, Stand stand, BlockPos foot) {
        Object kind = species(stand.species());
        if (kind == null) return false;
        BlockPos root = foot.below();
        BlockState ground = level.getBlockState(root), at = level.getBlockState(foot);
        if (!at.isAir() && !(at.canBeReplaced() && at.getFluidState().isEmpty())) return false;
        // A tree of Dynamic Trees grows out of earth: bare rock and gravel under the trunk become it.
        if (!ground.is(net.minecraft.tags.BlockTags.DIRT) && !ground.is(net.minecraft.tags.BlockTags.SAND)) {
            level.setBlock(root, Blocks.DIRT.defaultBlockState(), 2);
        }
        try {
            // How far out the leaves are worked: the crown's own reach, and never past the chunks at hand.
            int radius = Math.max(2, Math.min(8, stand.shape().reach));
            Object where = generation.newInstance(context.invoke(null, level), kind, root, root.mutable(), level.getBiome(foot),
                    Direction.NORTH, radius, level instanceof ServerLevel ? anywhere : making);
            // Carefully: a bough that would touch another tree's is left off. Two trees of a family that touch are one tree
            // to Dynamic Trees: it followed the second into chunks that were not at hand, and tore both down for a loop.
            Object tree = code.invoke(kind, TreeCode.of(stand.shape(), stand.turn(), LONGEST));
            careful.invoke(tree, true);
            generate.invoke(tree, where);
        } catch (InvocationTargetException e) {
            GeysersMod.LOGGER.debug("Dynamic Trees did not grow {} at {}", stand.species(), foot, e.getCause());
        } catch (ReflectiveOperationException e) {
            return false;
        }
        boolean stands = DynamicTreesFelling.isBranch(level.getBlockState(foot));
        if (!stands) level.setBlock(root, ground, 2);
        return stands;
    }
}
