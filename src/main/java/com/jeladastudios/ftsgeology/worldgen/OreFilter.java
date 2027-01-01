// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.RockOreBlocks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The ore kinds a pack has turned off ({@code disabledOres}): a pack that gets its iron from a quarry mod, or its
 * copper from another mod's deposits, can leave the world without them. Every place that sets an ore while the world
 * is made asks {@link #disabled(BlockState)} first and, where the answer is yes, leaves the rock that was there: the
 * mod's deposits and ore bodies (OreGenesis, OreOutcrops), its ores in its own rocks (RockOreBlocks, by way of the two
 * of them, DeepStructure and OreFeatureMixin), its sulfur round fumaroles, black smokers and calderas, the ore veins of
 * vanilla and of other mods, which all go through {@code OreFeature.canPlaceOre} (OreFeatureMixin), and vanilla's large
 * iron and copper veins of the noise (OreVeinifier, OreVeinifierMixin), raw ore blocks and all. Not reached: veins a
 * mod places with code of its own, outside the ore feature.
 *
 * <p>The question is asked block by block, so it has to cost nothing: the answer is a set of blocks worked out once
 * from the registry and the tags, and asking is one volatile read and, only when the list is not empty, one identity
 * lookup. No string is looked at per block. With the list empty (the default) the set is empty and the world is made
 * exactly as it was. The set is built on first use and again after the server config is loaded or reloaded, after the
 * tags are loaded (they decide what is an ore), and for each new server; it is published whole, never changed in place,
 * so the worldgen threads read it without a lock.</p>
 *
 * <p>Which blocks an entry turns off is worked out by {@link Rules} from names alone, so it can be tested without a
 * game.</p>
 */
public final class OreFilter {

    private OreFilter() {}

    /** The blocks turned off; null until worked out, empty when nothing is. Never changed once published. */
    private static volatile Set<Block> disabled;

    /** Whether this state's block is an ore the pack has turned off. */
    public static boolean disabled(BlockState s) {
        return disabled(s.getBlock());
    }

    /** Whether this block is an ore the pack has turned off. */
    public static boolean disabled(Block b) {
        Set<Block> set = disabled;
        if (set == null) set = build();
        return !set.isEmpty() && set.contains(b);
    }

    /** Whether any ore is turned off at all: a guard for a caller with several states to ask about. */
    public static boolean any() {
        Set<Block> set = disabled;
        if (set == null) set = build();
        return !set.isEmpty();
    }

    /** Forgets the set, to be worked out again on the next question. */
    public static synchronized void invalidate() {
        disabled = null;
    }

    private static synchronized Set<Block> build() {
        Set<Block> have = disabled;
        if (have != null) return have;
        // Asked before the server config is loaded (or after it is gone): nothing is off yet, and the answer is not
        // kept. Asked, not caught: in a built jar an unloaded value quietly gives its default instead of throwing.
        if (!GeyserConfig.SPEC.isLoaded()) return Set.of();
        List<? extends String> entries = GeyserConfig.DISABLED_ORES.get();
        Rules rules = Rules.parse(entries);
        if (rules.isEmpty()) {
            disabled = Set.of();
            return disabled;
        }
        Set<Block> out = Collections.newSetFromMap(new IdentityHashMap<>());
        List<String> names = new ArrayList<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
            if (rules.byId(id.toString())) {
                out.add(b);
            } else if (rules.hasNames()) {
                List<String> tags = oreTags(b);
                boolean ore = b.builtInRegistryHolder().is(Tags.Blocks.ORES) || !tags.isEmpty()
                        || RockOreBlocks.rockOf(b) != null || Rules.isModOre(id.getNamespace(), id.getPath())
                        || Rules.isVeinRawBlock(id.getNamespace(), id.getPath());
                if (ore && rules.byName(id.getNamespace(), id.getPath(), tags)) out.add(b);
            }
        }
        for (Block b : out) names.add(BuiltInRegistries.BLOCK.getKey(b).toString());
        Collections.sort(names);
        GeysersMod.LOGGER.info("disabledOres {}: {} blocks off {}", entries, names.size(), names);
        disabled = Collections.unmodifiableSet(out);
        return disabled;
    }

    /** The names of the ore tags a block is in: {@code tin} for {@code forge:ores/tin}. */
    private static List<String> oreTags(Block b) {
        List<String> l = new ArrayList<>(2);
        b.builtInRegistryHolder().tags().forEach(t -> {
            String ns = t.location().getNamespace(), p = t.location().getPath();
            if ((ns.equals("forge") || ns.equals("c")) && p.startsWith("ores/") && p.length() > 5) l.add(p.substring(5));
        });
        return l;
    }

    /** Server config loaded or reloaded: the list may have changed. */
    @Mod.EventBusSubscriber(modid = GeysersMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ConfigEvents {
        private ConfigEvents() {}

        @SubscribeEvent
        public static void onLoad(ModConfigEvent.Loading event) {
            if (event.getConfig().getSpec() == GeyserConfig.SPEC) invalidate();
        }

        @SubscribeEvent
        public static void onReload(ModConfigEvent.Reloading event) {
            if (event.getConfig().getSpec() == GeyserConfig.SPEC) invalidate();
        }
    }

    /** New tags (they decide what is an ore) and a server gone (the next may have another list). */
    @Mod.EventBusSubscriber(modid = GeysersMod.MODID)
    public static final class ServerEvents {
        private ServerEvents() {}

        @SubscribeEvent
        public static void onTags(TagsUpdatedEvent event) {
            if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) invalidate();
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            invalidate();
        }
    }

    /**
     * The matching rule, on names only. An entry with a ':' is a block id ({@code minecraft:diamond_ore}) and turns that
     * block off. An entry without one is an ore's name ({@code iron}, or a longer one such as {@code deepslate_iron}) and
     * turns off an ore whose registry path has its '_'-separated parts in a row among its own ({@code iron} matches
     * {@code iron_ore}, {@code deepslate_iron_ore} and {@code schist_iron_ore}, not {@code ironwood_ore}), an ore in the
     * {@code forge:ores/<name>} tag, and the mod's own minerals of that metal under their mineral names (copper:
     * chalcopyrite, malachite, azurite and the rest). Entries are trimmed and lower-cased. Whether a block is an ore at
     * all is the caller's to say; a name never matches anything else.
     *
     * <p>The mod's own mineral blocks ({@link #MOD_ORES}) are named by their metal through {@link #ALIASES}, by their
     * whole name ({@code galena}), or by an ore tag they are in, never by a part of their name: the part says what they
     * sit in or what they look like, not what they hold, so {@code quartz} leaves the gold reef's quartz alone and
     * {@code gravel}, {@code float}, {@code schist} or {@code gneiss} leave the gold and copper placers and the reef's
     * rocks alone. The rock ores ({@code schist_iron_ore}) and every other ore keep the part rule.</p>
     */
    public static final class Rules {

        /** The mod's own ore and mineral blocks besides its rock ores, by registry path: these count as ores. */
        static final Set<String> MOD_ORES = Set.of("chalcopyrite", "malachite", "malachite_rock", "azurite",
                "azurite_rock", "copper_porphyry", "copper_float", "galena", "cinnabar", "native_sulfur", "gold_quartz",
                "gold_gneiss", "gold_schist", "gold_gravel", "gold_float");

        /** An ore's name to the mod's minerals of it that do not carry the name themselves (or carry it anyway). */
        static final Map<String, Set<String>> ALIASES = Map.of(
                "copper", Set.of("chalcopyrite", "malachite", "malachite_rock", "azurite", "azurite_rock",
                        "copper_porphyry", "copper_float"),
                "lead", Set.of("galena"),
                "mercury", Set.of("cinnabar"),
                "sulfur", Set.of("native_sulfur"),
                "gold", Set.of("gold_quartz", "gold_gneiss", "gold_schist", "gold_gravel", "gold_float"));

        /**
         * The raw ore blocks vanilla's large veins of the noise (OreVeinifier) set among their ore: ores of their metal
         * here, though no ore tag has them, so {@code iron} takes the iron vein's raw iron blocks out with its ore.
         */
        static final Set<String> VEIN_RAW_BLOCKS = Set.of("raw_iron_block", "raw_copper_block", "raw_gold_block");

        static final Rules NONE = new Rules(Set.of(), List.of());

        private final Set<String> ids;
        private final List<String> names;
        private final List<String[]> parts;

        private Rules(Set<String> ids, List<String> names) {
            this.ids = ids;
            this.names = names;
            this.parts = new ArrayList<>(names.size());
            for (String n : names) parts.add(n.split("_"));
        }

        /** The rules of a config list; blank entries and entries of only '_' are skipped. */
        public static Rules parse(Collection<? extends String> entries) {
            if (entries == null || entries.isEmpty()) return NONE;
            Set<String> ids = new LinkedHashSet<>();
            Set<String> names = new LinkedHashSet<>();
            for (String e : entries) {
                if (e == null) continue;
                String s = e.trim().toLowerCase(Locale.ROOT);
                if (s.isEmpty()) continue;
                if (s.indexOf(':') >= 0) {
                    // "iron_ore:" or ":iron_ore" name no block.
                    if (s.indexOf(':') > 0 && s.indexOf(':') < s.length() - 1) ids.add(s);
                } else {
                    String n = trimUnderscores(s);
                    if (!n.isEmpty()) names.add(n);
                }
            }
            if (ids.isEmpty() && names.isEmpty()) return NONE;
            return new Rules(Set.copyOf(ids), List.copyOf(names));
        }

        private static String trimUnderscores(String s) {
            int a = 0, b = s.length();
            while (a < b && s.charAt(a) == '_') a++;
            while (b > a && s.charAt(b - 1) == '_') b--;
            return s.substring(a, b);
        }

        public boolean isEmpty() {
            return ids.isEmpty() && names.isEmpty();
        }

        public boolean hasNames() {
            return !names.isEmpty();
        }

        /** Whether a block id ({@code namespace:path}) is named outright. */
        public boolean byId(String id) {
            return !ids.isEmpty() && ids.contains(id);
        }

        /**
         * Whether an ore, by its id and the names of the ore tags it is in ({@code tin} for {@code forge:ores/tin}), is
         * named by one of the ore names.
         */
        public boolean byName(String namespace, String path, Collection<String> oreTags) {
            if (names.isEmpty()) return false;
            // One of the mod's own minerals: by its metal, its whole name or its tags only (see the class's note).
            boolean mineral = isModOre(namespace, path);
            String[] own = mineral ? null : path.split("_");
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                if (mineral ? n.equals(path) : inARow(parts.get(i), own)) return true;
                if (oreTags != null && oreTags.contains(n)) return true;
                Set<String> alias = ALIASES.get(n);
                if (alias != null && GeysersMod.MODID.equals(namespace) && alias.contains(path)) return true;
            }
            return false;
        }

        /** Whether this is one of the mod's own ore or mineral blocks other than its rock ores. */
        public static boolean isModOre(String namespace, String path) {
            return GeysersMod.MODID.equals(namespace) && MOD_ORES.contains(path);
        }

        /** Whether this is one of the raw ore blocks of vanilla's large ore veins ({@link #VEIN_RAW_BLOCKS}). */
        public static boolean isVeinRawBlock(String namespace, String path) {
            return "minecraft".equals(namespace) && VEIN_RAW_BLOCKS.contains(path);
        }

        /** Whether {@code want} appears among {@code have} as consecutive parts. */
        static boolean inARow(String[] want, String[] have) {
            if (want.length == 0 || want.length > have.length) return false;
            for (int start = 0; start + want.length <= have.length; start++) {
                int k = 0;
                while (k < want.length && want[k].equals(have[start + k])) k++;
                if (k == want.length) return true;
            }
            return false;
        }
    }
}
