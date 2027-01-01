// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The numbers of the terrain's changes as a whole: what is written by hand in {@link WorldgenRevision} ({@code CURRENT},
 * {@code ABSENT}) is what its own constants say, so it can be worked out from them instead; and no number a world was
 * ever made with changes its meaning. The table and the stamp are checked for every revision there has been.
 */
class WorldgenNumbersTest {

    /** Up to here the numbers are out in the world and frozen; several changes may share one. */
    private static final int FROZEN = 140;
    /** Changes past it that came together from one branch and share a number on purpose. */
    private static final List<Set<String>> TOGETHER = List.of(Set.of("SEA_MOUTHS", "DRY_SALT"),
            Set.of("LEVEL_BEDS", "LOOSE_BORDERS", "WHOLE_WATERS", "EASY_WATERS", "CLIMATE_RIFTS", "ROCKS_IN_PLACE"),
            Set.of("FILL_EDGES", "JOINED_LAKES", "FITTED_SPRINGS", "HELD_SHORES", "SNOWED_BANKS", "BROAD_ISLETS", "STEP_CORNERS",
                    "RAISED_FORESTS", "STANDING_CROWNS", "MEETING_BEDS", "LEVEL_MOUTHS", "FITTING_STRUCTURES", "TIERED_LARCH", "NATURAL_BEDS", "SNOW_BELTS"));

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** Every change by its name, its number with it; not {@code CURRENT}, which is none. */
    private static Map<String, Integer> changes() {
        Map<String, Integer> out = new TreeMap<>();
        for (Field f : WorldgenRevision.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (f.getType() != int.class || !Modifier.isStatic(m) || !Modifier.isFinal(m) || f.getName().equals("CURRENT")) continue;
            try {
                f.setAccessible(true);
                out.put(f.getName(), f.getInt(null));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        return out;
    }

    private static int[] gaps(int upTo) {
        TreeSet<Integer> used = new TreeSet<>(changes().values());
        return IntStream.rangeClosed(1, upTo).filter(n -> !used.contains(n)).toArray();
    }

    @Test
    void currentIsTheLastOfItsChanges() {
        assertEquals(changes().values().stream().mapToInt(Integer::intValue).max().orElse(0), WorldgenRevision.CURRENT);
        assertEquals(1, changes().values().stream().mapToInt(Integer::intValue).min().orElse(0));
    }

    @Test
    void whatIsHeldIsWhatNoChangeHas() {
        int[] held = WorldgenRevision.ABSENT;
        assertArrayEquals(gaps(WorldgenRevision.CURRENT), Arrays.stream(held).filter(n -> n <= WorldgenRevision.CURRENT).toArray());
        assertArrayEquals(new int[]{52, 60, 99, 100, 120}, gaps(FROZEN));
        // Held ahead of the last change: no change of this jar's either.
        for (int n : held) assertFalse(changes().containsValue(n), () -> n + " is held and taken");
        assertArrayEquals(Arrays.stream(held).sorted().distinct().toArray(), held);
    }

    /** Two branches that took the same number merge without a word otherwise. */
    @Test
    void aNewNumberIsOneChangesAlone() {
        Map<Integer, String> seen = new TreeMap<>();
        changes().forEach((name, n) -> {
            if (n <= FROZEN) return;
            String other = seen.put(n, name);
            assertTrue(other == null || TOGETHER.stream().anyMatch(t -> t.contains(other) && t.contains(name)),
                    () -> n + " is taken by both " + other + " and " + name);
        });
    }

    /** {@code worldgen-revisions.txt}: a change's number, once worlds were made with it, is never another's. */
    @Test
    void theFrozenNumbersKeepTheirMeaning() throws IOException {
        StringBuilder now = new StringBuilder();
        changes().entrySet().stream().filter(e -> e.getValue() <= FROZEN)
                .sorted(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> now.append(e.getValue()).append(' ').append(e.getKey()).append('\n'));
        try (InputStream in = WorldgenNumbersTest.class.getResourceAsStream("/worldgen-revisions.txt")) {
            List<String> was = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("#")).toList();
            assertEquals(String.join("\n", was), now.toString().strip());
        }
    }

    @Test
    void everyWorldThereWasHasTheChangesUpToItsOwn() {
        int last = WorldgenRevision.CURRENT;
        for (int[] missing : new int[][]{{}, {52}, {52, 60}, {52, 60, 62}, {52, 60, 98, 99, 100}, WorldgenRevision.ABSENT}) {
            for (int r = 0; r <= last + 3; r++) {
                boolean[] table = WorldgenRevision.tableOf(r, missing);
                assertEquals(Math.min(r, last) + 1, table.length);
                WorldgenRevision.setForTests(r, missing);
                assertEquals(r, WorldgenRevision.revision());
                for (int n = 1; n <= last + 5; n++) {
                    int number = n;
                    boolean has = n <= r && Arrays.stream(missing).noneMatch(m -> m == number);
                    assertEquals(has, WorldgenRevision.has(n),
                            "number " + n + " in a world of " + r + " without " + Arrays.toString(missing));
                    if (n < table.length) assertEquals(has, table[n]);
                }
            }
        }
    }

    /** What a new world is stamped with, and what it reads as when it is opened again by a jar that has every number. */
    @Test
    void aNewWorldsStampHasTheHeldNumbersInIt() {
        WorldgenRevision.Stamp s = new WorldgenRevision.Stamp();
        s.revision = WorldgenRevision.CURRENT;
        s.without = WorldgenRevision.ABSENT.clone();
        CompoundTag tag = s.save(new CompoundTag());
        assertEquals("[revision, rivers, without]", new TreeSet<>(tag.getAllKeys()).toString());
        WorldgenRevision.Stamp back = WorldgenRevision.Stamp.load(tag);
        assertEquals(WorldgenRevision.CURRENT, back.revision);
        assertArrayEquals(WorldgenRevision.ABSENT, back.without);
        WorldgenRevision.setForTests(back.revision, back.without);
        for (int n : gaps(WorldgenRevision.CURRENT)) assertFalse(WorldgenRevision.has(n));
        for (int n : changes().values()) assertTrue(WorldgenRevision.has(n));
        assertEquals(0, WorldgenRevision.heldButMadeWith(back.revision, back.without).length);
        assertArrayEquals(gaps(FROZEN), WorldgenRevision.heldButMadeWith(FROZEN, new int[0]));
    }
}
