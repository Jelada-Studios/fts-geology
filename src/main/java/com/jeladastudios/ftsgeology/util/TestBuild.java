// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import com.jeladastudios.ftsgeology.GeysersMod;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Whether this jar was built for testers, and its name: {@code gradlew build -Pftstest=439} lays the name in a file of the
 * jar, and no other build has that file. A test jar carries the version of the last release, so the update notice told its
 * testers to fetch an older mod; it says instead which test build it is ({@link JoinNotices}).
 */
public final class TestBuild {

    private TestBuild() {}

    private static final String NAME = read(TestBuild.class.getResourceAsStream("/fts_geology_test_build.txt"));

    /** The test build's name, or null in every other jar. */
    public static String name() {
        return NAME;
    }

    /** The name in the file, or null where there is no file or nothing in it. */
    static String read(InputStream file) {
        if (file == null) return null;
        try (file) {
            String name = new String(file.readAllBytes(), StandardCharsets.UTF_8).trim();
            return name.isEmpty() ? null : name;
        } catch (IOException e) {
            GeysersMod.LOGGER.warn("The test build's name could not be read: {}", e.toString());
            return null;
        }
    }
}
