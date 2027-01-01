// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.heating.RadiatorBlock;
import com.jeladastudios.ftsgeology.heating.RadiatorIndex;
import com.jeladastudios.ftsgeology.heating.RadiatorWarmth;
import com.jeladastudios.ftsgeology.hydrology.WinterGreenhouse;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.preview.VolcanicWinter;
import com.jeladastudios.ftsgeology.volcano.preview.WinterGate;
import com.jeladastudios.ftsgeology.weather.StoneShelter;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * A house of volcanic stone in Tough As Nails (its temperature, where it is installed; the owner allowed this binding
 * on 2026-11-20): a player standing in a room walled and roofed mostly with blocks of the tag
 * {@code fts_geology:insulating_stone} is kept one step nearer neutral, icy to cold, cold to neutral, hot to warm and
 * warm to neutral, as the tuff cave houses of Cappadocia and the thick basalt walls of the Hauran keep their people.
 * The look round itself, and why these stones, are in {@link StoneShelter}.
 *
 * <p>Tough As Nails is not a dependency: nothing of it is imported or copied. Its public temperature API is reached by
 * name, once in common setup, and given a proxy for its player modifier interface. Tough As Nails calls player
 * modifiers on the server thread only, every tick for every player, after the biome, the night, the rain, the season
 * and the heaters near by; this one comes among its player modifiers, before items and armour. So the HUD shows the
 * house; Tough As Nails' thermometer and gauge show the air outside, as they do with armour.</p>
 *
 * <p>Cost. A look is kept for {@link #KEEP} ticks, or until the player moves more than {@link #MOVE} blocks or to
 * another level. Under the open sky it reads about ten blocks and stops; in a closed room at reach 8 at most about 250
 * (about 650 at reach 16). Tough As Nails' own flood fill for heaters reads up to about a thousand blocks a tick per
 * player, so this adds little to its work. No threads, no saved data, no packets: Tough As Nails syncs the level
 * itself.</p>
 *
 * <p>Skipped while the player burns, is in water or a bubble column, in powder snow, or is a spectator, so that a house
 * never softens a fire or a cold bath; Tough As Nails' immersion modifier runs just before this one.</p>
 *
 * <p>The volcanic winter, felt in Tough As Nails (its own switch, {@code tanVolcanicWinter}). The mod's winter changes
 * only the biome temperature the game asks for at a block, and only inside the overworld's tick; Tough As Nails reads
 * the biome's base temperature, during the player's tick, so it would never feel it. So a positional modifier of its
 * own makes the level one step colder for every {@code tanWinterStepDegrees} of the winter's cold there, two at the
 * most ({@link StoneShelter#winterSteps}). Positional modifiers come after the biome, the night, the altitude, the rain
 * and the season, and before the heaters near by and the player modifiers, so a fire and a house of tuff still help.
 * Deep under the ground, below Tough As Nails' environmental modifier altitude, it is not felt, as its own seasons are
 * not. Tough As Nails asks on the server's thread for the player and its gauge, and on the client's for the
 * thermometer in hand, every frame it is drawn: there the client's own cold where the player stands is used. Any other
 * thread gets the level as it came. With no winter running it is one read of one field.</p>
 *
 * <p>A room heated by radiators (round 277, its own switch, {@code heatingToughAsNails}). A third modifier, a player
 * one registered after the house, so it runs after it: a player in a closed room with a hot radiator in sight within
 * {@code heatingWarmthReach} is one step warmer, two when the radiator's exchanger has heat to spare, while colder than
 * neutral and never past warm ({@link RadiatorWarmth}, which also says why the radiator is not in Tough As Nails' own
 * heater tag). Which radiators are hot near the player comes from the {@link RadiatorIndex}, with no block read; only
 * when one is near does the look round run (the house's own look, kept on the same cadence), and then a line or two
 * of sight to the radiator. So with no radiator near and the house off nothing is read at all.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ToughAsNailsTemperature {

    private ToughAsNailsTemperature() {}

    /** The blocks a house must be built mostly of: tuff, pumice, basalt, rhyolite and their cut forms. */
    public static final TagKey<Block> INSULATING_STONE =
            TagKey.create(Registries.BLOCK, new ResourceLocation(GeysersMod.MODID, "insulating_stone"));

    /** Ticks a look round is kept; a move of more than MOVE blocks across, more than one up or down, or another level looks again. */
    static final int KEEP = 40, MOVE = 2;
    /** A jump of more than this many blocks (a teleport) starts the shelter afresh, without its grace look. */
    static final int JUMP = 16;

    /** Tough As Nails' API, found once: its levels in order, and the methods the command reads. */
    private record Api(Object[] levels, Method atPos, Method data, Method level, Method target, Method enabled) {}

    private static volatile Api api;
    /** Whether the stone house, the volcanic winter and the heated room are registered with Tough As Nails. */
    private static volatile boolean houseOn, winterOn, radiatorOn;
    /** Radiators found near a player whose line of sight is tried, the ample and the nearer first. */
    static final int SIGHTED = 4;
    /** How far under and over the player's feet a radiator may be to warm the room: the floor to a high ceiling. */
    static final int RADIATOR_BELOW = 3, RADIATOR_ABOVE = 3;
    /** Tough As Nails' temperature config and its environmental modifier altitude in it; null if not found (then 50). */
    private static volatile Field altitudeConfig, altitudeValue;
    /** Tough As Nails' own default for its environmental modifier altitude. */
    static final int ALTITUDE = 50;

    /** One player's last look round. Server thread only. */
    private static final class Seen {
        ServerLevel level;
        long at;
        int x, y, z;
        /** The stone house: {@link StoneShelter#next}. */
        int state;
        /** The heated room: {@link RadiatorWarmth#next}. */
        int heat;
    }

    /** Keyed by the player object: a player who respawns is a new one, and the old entry goes with the old object. */
    private static final Map<Player, Seen> SEEN = new WeakHashMap<>();
    /** For the command: looks made and blocks read since the server started. */
    private static long looks, reads;

    /**
     * Puts the stone house and the heated room among Tough As Nails' player modifiers, and the volcanic winter among
     * its positional ones, where it is installed. Common setup. Each is registered on its own, so that one Tough As
     * Nails does not take leaves the others; all three need its levels as expected.
     */
    public static void register() {
        if (!ModList.get().isLoaded("toughasnails")) return;
        Class<?> helper, modifier;
        Api found;
        try {
            helper = Class.forName("toughasnails.api.temperature.TemperatureHelper");
            modifier = Class.forName("toughasnails.api.temperature.IPlayerTemperatureModifier");
            Class<?> levelType = Class.forName("toughasnails.api.temperature.TemperatureLevel");
            Class<?> temperature = Class.forName("toughasnails.api.temperature.ITemperature");
            Object[] levels = levelType.getEnumConstants();
            String[] names = new String[levels == null ? 0 : levels.length];
            for (int i = 0; i < names.length; i++) names[i] = ((Enum<?>) levels[i]).name();
            if (!StoneShelter.levelsAsExpected(names)) {
                GeysersMod.LOGGER.warn("Tough As Nails' temperature levels are not as expected ({}); stone houses and radiators will not ease them",
                        String.join(", ", names));
                return;
            }
            found = new Api(levels,
                    helper.getMethod("getTemperatureAtPos", net.minecraft.world.level.Level.class, BlockPos.class),
                    helper.getMethod("getTemperatureData", Player.class),
                    temperature.getMethod("getLevel"), temperature.getMethod("getTargetLevel"),
                    helper.getMethod("isTemperatureEnabled"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails is installed but its temperature was not found as expected; stone houses and radiators will not ease it: {}",
                    e.toString());
            return;
        }
        api = found;
        try {
            Object house = proxy(modifier, "fts_geology stone house", "Stone house",
                    args -> house((Player) args[0], args[1], found.levels()));
            helper.getMethod("registerPlayerTemperatureModifier", modifier).invoke(null, house);
            houseOn = true;
            GeysersMod.LOGGER.info("Tough As Nails: rooms of volcanic stone ease the temperature");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails' player temperature was not found as expected; stone houses will not ease it: {}",
                    e.toString());
        }
        registerWinter(helper, found.levels());
        registerRadiator(helper, modifier, found.levels());
        registerGeothermal(helper, modifier, found.levels());
        registerShown(helper, found.levels());
    }

    /**
     * On the client: the packed warmth the server last told its player of, where a place is the block that player
     * stands in, else 0 (client/ClientTanWarmth, set by its first packet). Null on a dedicated server.
     */
    @FunctionalInterface
    public interface ClientWarmth {
        int at(Level level, BlockPos pos);
    }

    public static volatile ClientWarmth clientWarmth;

    /**
     * Puts the thermometer's view of our warmth among Tough As Nails' positional modifiers, after the volcanic winter
     * (round 278). Tough As Nails' thermometer reads the temperature of the place, on the client, and its player
     * modifiers never reach it: so the stone house, the heated room and the geothermal ground warmed a player and the
     * thermometer in hand stood still. This modifier lays them on the place where the client's own player stands, as
     * the server told it ({@link #tell}); on the server, and anywhere else, it gives the level back as it came, so the
     * player's own temperature is warmed once, by the player modifiers, as before.
     */
    private static void registerShown(Class<?> helper, Object[] levels) {
        try {
            Class<?> positional = Class.forName("toughasnails.api.temperature.IPositionalTemperatureModifier");
            Object shown = proxy(positional, "fts_geology thermometer", "Thermometer warmth",
                    args -> shown((Level) args[0], (BlockPos) args[1], args[2], levels));
            helper.getMethod("registerPositionalTemperatureModifier", positional).invoke(null, shown);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails' positional temperature was not found as expected; its thermometer will not show our warmth: {}",
                    e.toString());
        }
    }

    /** The thermometer's positional modifier: on the client, the player's packed warmth laid on its own place. */
    static Object shown(Level level, BlockPos pos, Object in, Object[] levels) {
        if (!level.isClientSide()) return in;
        ClientWarmth f = clientWarmth;
        if (f == null) return in;
        int bits = f.at(level, pos);
        if (bits == 0) return in;
        int ord = ((Enum<?>) in).ordinal();
        int out = RadiatorWarmth.shown(ord, bits);
        return out == ord ? in : levels[out];
    }

    /** The packed warmth each player was last told of. Server thread only. */
    private static final Map<Player, Integer> TOLD = new WeakHashMap<>();

    /**
     * Tells a player's client what warms them by our hand now, when it has changed since it was last told: the stone
     * house and the heated room as their modifiers last found them (skipped as they are: burning, in water, in powder
     * snow, a spectator), and the geothermal ground. Called from the last of our player modifiers, so the first two
     * have looked this tick.
     */
    private static void tell(ServerPlayer sp, boolean geo) {
        if (sp.connection == null) return;
        Seen s = SEEN.get(sp);
        boolean dry = s != null && !sp.isSpectator() && !sp.isOnFire() && !sp.isInWaterOrBubble()
                && !sp.isInPowderSnow && !sp.wasInPowderSnow;
        boolean house = dry && houseOn && GeyserConfig.TAN_STONE_HOUSE.get() && s.state != 0;
        int heat = dry && radiatorOn && GeyserConfig.HEATING_TAN.get() ? RadiatorWarmth.heat(s.heat) : 0;
        int bits = RadiatorWarmth.pack(house, heat, geo);
        Integer had = TOLD.get(sp);
        if (had != null && had == bits) return;
        TOLD.put(sp, bits);
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> sp),
                new com.jeladastudios.ftsgeology.network.TanWarmthPacket(bits));
    }

    /**
     * Puts the geothermal ground among Tough As Nails' player modifiers, after the heated room (round 278). On its own,
     * so that the others stay if this fails.
     */
    private static void registerGeothermal(Class<?> helper, Class<?> modifier, Object[] levels) {
        try {
            Object warm = proxy(modifier, "fts_geology geothermal", "Geothermal warmth",
                    args -> geothermal((Player) args[0], args[1], levels));
            helper.getMethod("registerPlayerTemperatureModifier", modifier).invoke(null, warm);
            GeysersMod.LOGGER.info("Tough As Nails: geysers and hot springs warm those near them");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails' player temperature was not found as expected; geysers and springs will not warm players: {}",
                    e.toString());
        }
    }

    /** How far across from a geyser's vent its steam and hot ground warm a player, blocks. */
    static final int GEYSER_REACH = 12;
    /** Ticks a player's geothermal answer is kept. */
    static final int GEO_KEEP = 20;
    /** Each player's last geothermal answer: {game tick asked, 1 warm or 0}. Server thread only. */
    private static final Map<Player, long[]> GEO = new WeakHashMap<>();

    /**
     * The geothermal player modifier (round 278, {@code tanGeothermalWarmth}): one step warmer, never past warm, near a
     * loaded geyser (within {@link #GEYSER_REACH} across of its vent) or a warm hot spring's bed (its pool and round it,
     * {@link WinterGreenhouse#bedNear}), outdoors too, as Yellowstone's basins steam on a winter's day. Soaking in the
     * pool counts: a hot spring is no cold bath. Not while burning, in powder snow, or a spectator. Map lookups only,
     * once a second for each player.
     */
    static Object geothermal(Player p, Object in, Object[] levels) {
        if (!(p instanceof ServerPlayer sp) || !sp.server.isSameThread()) return in;
        boolean geo = GeyserConfig.TAN_GEOTHERMAL.get()
                && !sp.isSpectator() && !sp.isOnFire() && !sp.isInPowderSnow && !sp.wasInPowderSnow && geothermalAt(sp);
        // Asked whatever the level, so the thermometer is told of the ground on a warm day too.
        tell(sp, geo);
        int ord = ((Enum<?>) in).ordinal();
        if (!geo || ord >= StoneShelter.WARM) return in;
        return levels[ord + 1];
    }

    /** Whether the ground warms a player now, asked of {@link #geothermalNear} once in {@link #GEO_KEEP} ticks. */
    private static boolean geothermalAt(ServerPlayer sp) {
        long now = sp.server.getTickCount();
        long[] g = GEO.computeIfAbsent(sp, k -> new long[]{Long.MIN_VALUE / 2, 0});
        if (now - g[0] >= GEO_KEEP) {
            g[0] = now;
            g[1] = geothermalNear(sp.serverLevel(), sp.blockPosition()) ? 1 : 0;
        }
        return g[1] == 1;
    }

    /** How far round a player a steam vent, a mud pot or a block geyser's cone warms, blocks across (two up or down). */
    static final int VENT_REACH = 4;

    /**
     * Whether a geyser, a warm hot spring's bed, or a steam vent, mud pot or block geyser near by warms the ground at a
     * player's feet. The first two from their maps; the vents by a look over the blocks round the feet (about 400
     * reads, once a second, only where the maps found nothing and the ground is loaded). They are not put in Tough As
     * Nails' own heater tag: a tagged block with no lit state heats always, a step past warm in a hot place.
     */
    static boolean geothermalNear(ServerLevel level, BlockPos feet) {
        if (com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity.anyWithin(level, feet.getX(), feet.getZ(), GEYSER_REACH)
                || WinterGreenhouse.bedNear(level, feet)) return true;
        if (!Loaded.near(level, feet.getX(), feet.getZ(), VENT_REACH + 1)) return false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -VENT_REACH; dx <= VENT_REACH; dx++) {
                for (int dz = -VENT_REACH; dz <= VENT_REACH; dz++) {
                    BlockState s = level.getBlockState(m.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz));
                    reads++;
                    if (s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.STEAM_VENT.get())
                            || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.MUD_POT.get())
                            || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.GEYSER_NOZZLE.get())) return true;
                }
            }
        }
        return false;
    }

    /**
     * Puts the heated room among Tough As Nails' player modifiers, after the house. On its own, so that the house and
     * the winter stay if this fails.
     */
    private static void registerRadiator(Class<?> helper, Class<?> modifier, Object[] levels) {
        try {
            Object warm = proxy(modifier, "fts_geology radiator", "Radiator",
                    args -> radiator((Player) args[0], args[1], levels));
            helper.getMethod("registerPlayerTemperatureModifier", modifier).invoke(null, warm);
            radiatorOn = true;
            GeysersMod.LOGGER.info("Tough As Nails: rooms kept by hot radiators warm their people");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails' player temperature was not found as expected; radiators will not warm players: {}",
                    e.toString());
        }
    }

    /**
     * Puts the volcanic winter among Tough As Nails' positional modifiers. On its own, so that the house stays if this
     * part of its API is not as expected.
     */
    private static void registerWinter(Class<?> helper, Object[] levels) {
        try {
            Class<?> positional = Class.forName("toughasnails.api.temperature.IPositionalTemperatureModifier");
            try {
                Field config = Class.forName("toughasnails.init.ModConfig").getField("temperature");
                altitudeValue = config.getType().getField("environmentalModifierAltitude");
                altitudeConfig = config;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                GeysersMod.LOGGER.info("Tough As Nails' environmental modifier altitude not found, {} is taken: {}", ALTITUDE, e.toString());
            }
            Object cold = proxy(positional, "fts_geology volcanic winter", "Volcanic winter",
                    args -> winter((Level) args[0], (BlockPos) args[1], args[2], levels));
            helper.getMethod("registerPositionalTemperatureModifier", positional).invoke(null, cold);
            winterOn = true;
            GeysersMod.LOGGER.info("Tough As Nails: a volcanic winter makes its temperature colder");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails' positional temperature was not found as expected; it will not feel a volcanic winter: {}",
                    e.toString());
        }
    }

    /**
     * A proxy for one of Tough As Nails' modifier interfaces whose {@code modify} runs {@code body}. Whatever the body
     * throws is caught, warned of once, and the level is handed back as it came: thrown on from here it would reach
     * Tough As Nails' player tick and stop the server's tick.
     */
    private static Object proxy(Class<?> type, String name, String what, Function<Object[], Object> body) {
        AtomicBoolean warned = new AtomicBoolean();
        InvocationHandler handler = (proxy, m, args) -> switch (m.getName()) {
            case "modify" -> {
                try {
                    yield body.apply(args);
                } catch (RuntimeException | LinkageError e) {
                    if (warned.compareAndSet(false, true)) {
                        GeysersMod.LOGGER.warn("{} for Tough As Nails failed; the temperature is left as it was: {}", what, e.toString());
                    }
                    yield args[args.length - 1];
                }
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> name;
            default -> m.isDefault() ? InvocationHandler.invokeDefault(proxy, m, args) : null;
        };
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    /** Whether the stone house is registered with Tough As Nails. */
    public static boolean active() {
        return api != null && houseOn;
    }

    /** The player modifier: the level one step nearer neutral in a house of volcanic stone, else as it came. */
    static Object house(Player p, Object in, Object[] levels) {
        if (!(p instanceof ServerPlayer sp) || !sp.server.isSameThread()) return in;
        if (!GeyserConfig.TAN_STONE_HOUSE.get()) return in;
        if (sp.isSpectator() || sp.isOnFire() || sp.isInWaterOrBubble() || sp.isInPowderSnow || sp.wasInPowderSnow) return in;
        // Looked at even while the level is neutral, so that the shelter is up to date when the weather turns.
        Seen s = seen(sp);
        int ord = ((Enum<?>) in).ordinal();
        if (ord == StoneShelter.NEUTRAL || s.state == 0) return in;
        return levels[StoneShelter.towardNeutral(ord)];
    }

    /**
     * The heated room's player modifier: the level one or two steps warmer in a closed room with a hot radiator in
     * sight ({@link RadiatorWarmth#warm}), else as it came. Skipped as the house is: burning, in water or a bubble
     * column, in powder snow, a spectator.
     */
    static Object radiator(Player p, Object in, Object[] levels) {
        if (!(p instanceof ServerPlayer sp) || !sp.server.isSameThread()) return in;
        if (!GeyserConfig.HEATING_TAN.get()) return in;
        if (sp.isSpectator() || sp.isOnFire() || sp.isInWaterOrBubble() || sp.isInPowderSnow || sp.wasInPowderSnow) return in;
        // Looked at even while the level is neutral or warmer, so that the room is up to date when the weather turns.
        Seen s = seen(sp);
        int ord = ((Enum<?>) in).ordinal();
        int out = RadiatorWarmth.warm(ord, RadiatorWarmth.heat(s.heat));
        return out == ord ? in : levels[out];
    }

    /**
     * The positional modifier: the level some steps colder in a volcanic winter ({@link #winterSteps}), else as it
     * came. On the server's thread the winter's cold at the place asked; on the client's the client's own cold where
     * its player stands, which is the place a thermometer in hand is asked for.
     */
    static Object winter(Level level, BlockPos pos, Object in, Object[] levels) {
        double cold;
        if (level instanceof ServerLevel sl) {
            if (!sl.getServer().isSameThread()) return in;
            cold = VolcanicWinter.cooling(sl, pos);
        } else if (level.isClientSide() && Thread.currentThread() == WinterGate.clientThread) {
            cold = WinterGate.clientCooling;
        } else {
            return in;
        }
        if (!(cold > 0)) return in;
        int steps;
        try {
            steps = winterSteps(level, pos, cold);
        } catch (IllegalStateException e) {
            return in;  // the server config is not loaded yet (a client before it joins a world)
        }
        if (steps == 0) return in;
        return levels[StoneShelter.colder(((Enum<?>) in).ordinal(), steps)];
    }

    /**
     * How many steps colder a cold of {@code cold} degrees makes Tough As Nails' level at a place: none while
     * {@code tanVolcanicWinter} is off, and none deep under the ground ({@link StoneShelter#deep}). A place whose chunk
     * is not loaded counts as open ground, and its height is not read.
     */
    static int winterSteps(Level level, BlockPos pos, double cold) {
        if (!GeyserConfig.TAN_VOLCANIC_WINTER.get()) return 0;
        int steps = StoneShelter.winterSteps(cold, GeyserConfig.TAN_WINTER_STEP.get());
        if (steps == 0) return 0;
        int altitude = altitude();
        if (pos.getY() > altitude) return steps;
        // Loaded.at, not hasChunkAt: on the server thread a chunk with a ticket may still be on its way in, and
        // reading its height there would hold the server up.
        boolean loaded = Loaded.at(level, pos);
        if (loaded && StoneShelter.deep(pos.getY(), altitude,
                level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()))) {
            return 0;
        }
        return steps;
    }

    /** Tough As Nails' environmental modifier altitude, as its config has it now, or its default 50. */
    private static int altitude() {
        Field c = altitudeConfig, v = altitudeValue;
        if (c == null || v == null) return ALTITUDE;
        try {
            Object config = c.get(null);
            return config == null ? ALTITUDE : v.getInt(config);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return ALTITUDE;
        }
    }

    /**
     * The player's shelter and heated room, looked at again when the last look is old or the player has moved. The
     * look round runs only for the house (on) or for a hot radiator near (in the index); with neither nothing is read.
     */
    private static Seen seen(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos feet = p.blockPosition();
        long now = p.server.getTickCount();
        Seen s = SEEN.computeIfAbsent(p, k -> new Seen());
        int dx = Math.abs(feet.getX() - s.x), dy = Math.abs(feet.getY() - s.y), dz = Math.abs(feet.getZ() - s.z);
        boolean otherLevel = s.level != level;
        if (!otherLevel && now - s.at < KEEP && Math.max(dx, dz) <= MOVE && dy <= 1) return s;
        if (otherLevel || Math.max(dx, Math.max(dy, dz)) > JUMP) {
            s.state = 0;
            s.heat = 0;
        }
        boolean house = houseOn && GeyserConfig.TAN_STONE_HOUSE.get();
        List<RadiatorIndex.Hot> near = radiatorOn && GeyserConfig.HEATING_TAN.get() ? nearRadiators(level, feet) : List.of();
        int r = GeyserConfig.TAN_SHELTER_REACH.get();
        if (!near.isEmpty()) r = Math.max(r, GeyserConfig.HEATING_REACH.get());
        StoneShelter.Tally t = null;
        // Loaded.near, not hasChunksAt: that one only asks for a ticket, and a look into a chunk still on its way in
        // (a player just teleported to a chunk's edge) would hold the server up.
        if ((house || !near.isEmpty()) && Loaded.near(level, feet.getX(), feet.getZ(), r)) t = look(level, feet, false);
        boolean ok = house && t != null && t.eases(GeyserConfig.TAN_STONE_SHARE.get());
        s.state = house ? StoneShelter.next(s.state, ok) : 0;
        int found = t != null && t.enclosed() ? sight(level, feet, near) : 0;
        s.heat = RadiatorWarmth.next(s.heat, found);
        s.level = level;
        s.at = now;
        s.x = feet.getX();
        s.y = feet.getY();
        s.z = feet.getZ();
        if (t != null) looks++;
        return s;
    }

    /** The look round from a feet block in a level (see {@link StoneShelter#look}). */
    static StoneShelter.Tally look(ServerLevel level, BlockPos feet, boolean full) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int x = feet.getX(), y = feet.getY(), z = feet.getZ();
        return StoneShelter.look((dx, dy, dz) -> {
            reads++;
            BlockState s = level.getBlockState(m.set(x + dx, y + dy, z + dz));
            if (!closes(s, level, m)) return StoneShelter.OPEN;
            return s.is(INSULATING_STONE) ? StoneShelter.STONE : StoneShelter.WALL;
        }, GeyserConfig.TAN_SHELTER_REACH.get(), full);
    }

    /** The hot radiators round a player's feet that may warm the room, the ample and the nearer first. Index only. */
    static List<RadiatorIndex.Hot> nearRadiators(ServerLevel level, BlockPos feet) {
        if (RadiatorIndex.isEmpty(level)) return List.of();
        return RadiatorIndex.hot(level, feet, GeyserConfig.HEATING_REACH.get(), RADIATOR_BELOW, RADIATOR_ABOVE, SIGHTED);
    }

    /**
     * The heat of the best radiator among {@code near} the player at {@code feet} can see ({@link RadiatorWarmth#sees}),
     * 0 if none. The caller has made sure the ground within reach is loaded.
     */
    static int sight(ServerLevel level, BlockPos feet, List<RadiatorIndex.Hot> near) {
        if (near.isEmpty()) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int x = feet.getX(), y = feet.getY(), z = feet.getZ();
        RadiatorWarmth.Cells cells = (dx, dy, dz) -> {
            reads++;
            return closes(level.getBlockState(m.set(x + dx, y + dy, z + dz)), level, m);
        };
        for (RadiatorIndex.Hot h : near) {
            long p = h.pos();
            if (RadiatorWarmth.sees(cells, BlockPos.getX(p) - x, BlockPos.getY(p) - y, BlockPos.getZ(p) - z)) return h.heat();
        }
        return 0;
    }

    /**
     * Whether a block closes a room: a shut door, trapdoor or gate (an open one is a gap; Tough As Nails lets warmth
     * through doors, but a shut door keeps it in), any slab, stair, wall, pane or bars, and every other block whose
     * shape is a full block (stone, glass, leaves), a radiator among them (it is a whole block; named here so that it
     * stays a wall if its shape is ever made thinner). Air, fluids, carpets, snow layers, torches, chests, beds,
     * fences and plants do not.
     */
    static boolean closes(BlockState s, BlockGetter level, BlockPos p) {
        return com.jeladastudios.ftsgeology.heating.RoomCells.closes(s, level, p);
    }

    /**
     * {@code /geology tan}: the shelter round the player who asks (or, from the console, round the place the command
     * runs at, so {@code execute positioned ... run geology tan} reads a room with nobody in it), what Tough As Nails
     * makes of the air there, and the cost so far. {@code /geology tan <player>} reads round that player.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("tan")
                .executes(ctx -> {
                    CommandSourceStack src = ctx.getSource();
                    if (src.getEntity() instanceof ServerPlayer p) return report(src, p.serverLevel(), p.blockPosition(), p);
                    return report(src, src.getLevel(), BlockPos.containing(src.getPosition()), null);
                })
                .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> {
                    ServerPlayer p = EntityArgument.getPlayer(ctx, "player");
                    return report(ctx.getSource(), p.serverLevel(), p.blockPosition(), p);
                }));
    }

    private static int report(CommandSourceStack src, ServerLevel level, BlockPos feet, ServerPlayer player) {
        Api a = api;
        try {
            if (a == null || !(Boolean) a.enabled().invoke(null)) {
                src.sendFailure(Component.translatable("command.fts_geology.tan.none"));
                return 0;
            }
            // Not into ground still on its way in (execute positioned somewhere far), as the player's own look: the
            // look round and the radiators' sight lines would make the server wait for it.
            int reach = Math.max(GeyserConfig.TAN_SHELTER_REACH.get(), GeyserConfig.HEATING_REACH.get());
            if (!Loaded.near(level, feet.getX(), feet.getZ(), reach)) {
                src.sendFailure(Component.translatable("command.fts_geology.tan.unloaded",
                        feet.getX() + " " + feet.getY() + " " + feet.getZ()));
                return 0;
            }
            StoneShelter.Tally t = look(level, feet, true);
            double need = GeyserConfig.TAN_STONE_SHARE.get();
            String verdict = !GeyserConfig.TAN_STONE_HOUSE.get() ? "off" : t.eases(need) ? "eases" : !t.enclosed() ? "open" : "thin";
            String at = feet.getX() + " " + feet.getY() + " " + feet.getZ();
            String pct = String.valueOf(Math.round(t.share() * 100)), needPct = String.valueOf(Math.round(need * 100));
            src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.shelter", at,
                    t.roofClosed(), t.roofRays(), t.wallClosed(), t.wallRays(), t.stone(), t.closed(), pct, needPct,
                    Component.translatable("command.fts_geology.tan." + verdict)), false);
            if (radiatorOn) {
                List<RadiatorIndex.Hot> near = nearRadiators(level, feet);
                int found = t.enclosed() ? sight(level, feet, near) : 0;
                String warm = !GeyserConfig.HEATING_TAN.get() ? "off" : near.isEmpty() ? "none" : !t.enclosed() ? "open"
                        : found == 0 ? "hidden" : found >= 2 ? "ample" : "hot";
                int count = near.size(), warmReach = GeyserConfig.HEATING_REACH.get();
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.radiator", count, warmReach,
                        Component.translatable("command.fts_geology.tan.radiator." + warm)), false);
            }
            String geo = !GeyserConfig.TAN_GEOTHERMAL.get() ? "off" : geothermalNear(level, feet) ? "near" : "none";
            src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.geothermal",
                    Component.translatable("command.fts_geology.tan.geothermal." + geo)), false);
            Component air = levelName(a.atPos().invoke(null, level, feet));
            if (player != null) {
                Object data = a.data().invoke(null, player);
                Component now = levelName(a.level().invoke(data)), target = levelName(a.target().invoke(data));
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.levels", air,
                        player.getGameProfile().getName(), now, target), false);
            } else {
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.air", air), false);
            }
            double cold = VolcanicWinter.cooling(level, feet);
            if (cold > 0) {
                String deg = String.format(Locale.ROOT, "%.1f", cold);
                int steps = winterOn ? winterSteps(level, feet, cold) : 0;
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.winter", deg, steps), false);
            }
            long l = looks, r = reads;
            src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.cost", l, r), false);
            return 1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            src.sendFailure(Component.literal(e.toString()));
            return 0;
        }
    }

    private static Component levelName(Object level) {
        if (!(level instanceof Enum<?> e)) return Component.literal(String.valueOf(level));
        return Component.translatable("command.fts_geology.tan.level." + e.name().toLowerCase(Locale.ROOT));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SEEN.clear();
        looks = 0;
        reads = 0;
    }
}
