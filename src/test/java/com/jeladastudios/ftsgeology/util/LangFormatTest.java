// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The lang files as the game reads them: a translated message takes only %s, %n$s and %%, and a value with any other
 * specifier (a %d, say) is shown as its bare template with nothing filled in, the whole message lost. Both languages
 * have the same keys.
 */
class LangFormatTest {

    private static final Path LANG = Path.of("src/main/resources/assets/fts_geology/lang");
    /** As TranslatableContents reads a template. */
    private static final Pattern FORMAT = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%]|$)");

    private static JsonObject read(String file) throws IOException {
        return JsonParser.parseString(Files.readString(LANG.resolve(file), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void everyArgumentIsAnS() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String file : new String[]{"en_us.json", "tr_tr.json"}) {
            for (Map.Entry<String, JsonElement> e : read(file).entrySet()) {
                Matcher m = FORMAT.matcher(e.getValue().getAsString());
                while (m.find()) {
                    String kind = m.group(2);
                    if (!kind.equals("s") && !kind.equals("%")) bad.add(file + " " + e.getKey() + " " + m.group());
                }
            }
        }
        assertTrue(bad.isEmpty(), "specifiers the game cannot fill: " + bad);
    }

    @Test
    void bothLanguagesHaveTheSameKeys() throws IOException {
        JsonObject en = read("en_us.json"), tr = read("tr_tr.json");
        List<String> missing = new ArrayList<>();
        for (String k : en.keySet()) if (!tr.has(k)) missing.add("tr_tr " + k);
        for (String k : tr.keySet()) if (!en.has(k)) missing.add("en_us " + k);
        assertEquals(List.of(), missing);
    }
}
