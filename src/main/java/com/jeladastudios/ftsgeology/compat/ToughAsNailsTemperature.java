package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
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
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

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
    private static volatile boolean warned;

    /** One player's last look round. Server thread only. */
    private static final class Seen {
        ServerLevel level;
        long at;
        int x, y, z;
        int state;
    }

    /** Keyed by the player object: a player who respawns is a new one, and the old entry goes with the old object. */
    private static final Map<Player, Seen> SEEN = new WeakHashMap<>();
    /** For the command: looks made and blocks read since the server started. */
    private static long looks, reads;

    /** Puts the stone house among Tough As Nails' player modifiers, where it is installed. Common setup. */
    public static void register() {
        if (!ModList.get().isLoaded("toughasnails")) return;
        try {
            Class<?> helper = Class.forName("toughasnails.api.temperature.TemperatureHelper");
            Class<?> modifier = Class.forName("toughasnails.api.temperature.IPlayerTemperatureModifier");
            Class<?> levelType = Class.forName("toughasnails.api.temperature.TemperatureLevel");
            Class<?> temperature = Class.forName("toughasnails.api.temperature.ITemperature");
            Object[] levels = levelType.getEnumConstants();
            String[] names = new String[levels == null ? 0 : levels.length];
            for (int i = 0; i < names.length; i++) names[i] = ((Enum<?>) levels[i]).name();
            if (!StoneShelter.levelsAsExpected(names)) {
                GeysersMod.LOGGER.warn("Tough As Nails' temperature levels are not as expected ({}); stone houses will not ease them",
                        String.join(", ", names));
                return;
            }
            Api found = new Api(levels,
                    helper.getMethod("getTemperatureAtPos", net.minecraft.world.level.Level.class, BlockPos.class),
                    helper.getMethod("getTemperatureData", Player.class),
                    temperature.getMethod("getLevel"), temperature.getMethod("getTargetLevel"),
                    helper.getMethod("isTemperatureEnabled"));
            InvocationHandler handler = (proxy, m, args) -> switch (m.getName()) {
                case "modify" -> {
                    try {
                        yield house((Player) args[0], args[1], found.levels());
                    } catch (RuntimeException | LinkageError e) {
                        // Thrown on from here it would reach Tough As Nails' player tick and stop the server's tick.
                        if (!warned) {
                            warned = true;
                            GeysersMod.LOGGER.warn("Stone house for Tough As Nails failed; the temperature is left as it was: {}", e.toString());
                        }
                        yield args[1];
                    }
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "fts_geology stone house";
                default -> m.isDefault() ? InvocationHandler.invokeDefault(proxy, m, args) : null;
            };
            Object house = Proxy.newProxyInstance(modifier.getClassLoader(), new Class<?>[]{modifier}, handler);
            helper.getMethod("registerPlayerTemperatureModifier", modifier).invoke(null, house);
            api = found;
            GeysersMod.LOGGER.info("Tough As Nails: rooms of volcanic stone ease the temperature");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GeysersMod.LOGGER.warn("Tough As Nails is installed but its temperature was not found as expected; stone houses will not ease it: {}",
                    e.toString());
        }
    }

    /** Whether the stone house is registered with Tough As Nails. */
    public static boolean active() {
        return api != null;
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

    /** The player's shelter, looked at again when the last look is old or the player has moved. */
    private static Seen seen(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        BlockPos feet = p.blockPosition();
        long now = p.server.getTickCount();
        Seen s = SEEN.computeIfAbsent(p, k -> new Seen());
        int dx = Math.abs(feet.getX() - s.x), dy = Math.abs(feet.getY() - s.y), dz = Math.abs(feet.getZ() - s.z);
        boolean otherLevel = s.level != level;
        if (!otherLevel && now - s.at < KEEP && Math.max(dx, dz) <= MOVE && dy <= 1) return s;
        if (otherLevel || Math.max(dx, Math.max(dy, dz)) > JUMP) s.state = 0;
        int r = GeyserConfig.TAN_SHELTER_REACH.get();
        boolean ok;
        @SuppressWarnings("deprecation")
        boolean loaded = level.hasChunksAt(feet.offset(-r, 0, -r), feet.offset(r, 0, r));
        if (!loaded) ok = false;
        else ok = look(level, feet, false).eases(GeyserConfig.TAN_STONE_SHARE.get());
        s.state = StoneShelter.next(s.state, ok);
        s.level = level;
        s.at = now;
        s.x = feet.getX();
        s.y = feet.getY();
        s.z = feet.getZ();
        looks++;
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

    /**
     * Whether a block closes a room: a shut door, trapdoor or gate (an open one is a gap; Tough As Nails lets warmth
     * through doors, but a shut door keeps it in), any slab, stair, wall, pane or bars, and every other block whose
     * shape is a full block (stone, glass, leaves). Air, fluids, carpets, snow layers, torches, chests, beds, fences
     * and plants do not.
     */
    static boolean closes(BlockState s, BlockGetter level, BlockPos p) {
        if (s.isAir()) return false;
        Block b = s.getBlock();
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock) {
            return !s.hasProperty(BlockStateProperties.OPEN) || !s.getValue(BlockStateProperties.OPEN);
        }
        if (b instanceof SlabBlock || b instanceof StairBlock || b instanceof WallBlock || b instanceof IronBarsBlock) return true;
        return s.isCollisionShapeFullBlock(level, p);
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
            StoneShelter.Tally t = look(level, feet, true);
            double need = GeyserConfig.TAN_STONE_SHARE.get();
            String verdict = !GeyserConfig.TAN_STONE_HOUSE.get() ? "off" : t.eases(need) ? "eases" : !t.enclosed() ? "open" : "thin";
            String at = feet.getX() + " " + feet.getY() + " " + feet.getZ();
            String pct = String.valueOf(Math.round(t.share() * 100)), needPct = String.valueOf(Math.round(need * 100));
            src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.shelter", at,
                    t.roofClosed(), t.roofRays(), t.wallClosed(), t.wallRays(), t.stone(), t.closed(), pct, needPct,
                    Component.translatable("command.fts_geology.tan." + verdict)), false);
            Component air = levelName(a.atPos().invoke(null, level, feet));
            if (player != null) {
                Object data = a.data().invoke(null, player);
                Component now = levelName(a.level().invoke(data)), target = levelName(a.target().invoke(data));
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.levels", air,
                        player.getGameProfile().getName(), now, target), false);
            } else {
                src.sendSuccess(() -> Component.translatable("command.fts_geology.tan.air", air), false);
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
