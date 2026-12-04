package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The mod's shader sources keep to what Veil's GLSL processor prints back whole. Where PMWeather is installed Veil
 * parses every core shader and writes it out again, and a conditional held in grouping parentheses loses them on the
 * way: {@code t + (c ? a : b)} came back as {@code (t + c ? a : b)}, which marched the eruption cloud's rays back to the
 * eye. So no grouping parenthesis may hold a conditional directly; it is given a name of its own first.
 */
class ShaderSourceTest {

    private static final Path SHADERS = Path.of("src/main/resources/assets/fts_geology/shaders");

    @Test void noConditionalIsHeldInGroupingParentheses() throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SHADERS)) {
            for (Path file : (Iterable<Path>) files.filter(ShaderSourceTest::glsl)::iterator) {
                for (int line : grouped(Files.readString(file, StandardCharsets.US_ASCII))) {
                    found.add(file.getFileName() + ":" + line);
                }
            }
        }
        assertTrue(found.isEmpty(), "conditionals held in grouping parentheses: " + found);
    }

    @Test void theRuleTellsGroupingFromCalls() {
        assertEquals(List.of(1), grouped("float on = t + (a > b ? a : b);"));
        assertEquals(List.of(2), grouped("float a = 1.0;\nfloat p = (o == 1 ? f : 1.0 - f) * 2.0;"));
        assertEquals(List.of(1), grouped("return (a > b ? a : b) * 2.0;"));
        assertEquals(List.of(), grouped("float ahead = a > b ? a : b;\nfloat on = t + ahead;"));
        assertEquals(List.of(), grouped("vec4 c = vec4(a > 0.0 ? x : y, max(a, b > 1.0 ? 2.0 : 3.0));"));
        assertEquals(List.of(), grouped("if (w > 0.5 ? d <= 0.1 : d >= 0.9) discard;"));
        assertEquals(List.of(), grouped("float x = 1.0; // was t + (a ? b : c)\n/* (a ? b : c) */"));
    }

    /**
     * Every uniform and sampler a core shader's sources name is declared in its JSON: Veil, where PMWeather is installed,
     * sets every uniform the JSON does not declare back to nothing each time the shader is applied (round 318), so one
     * set from the code but left out of the JSON is lost (the eruption cloud's SceneKey and AirFit, round 323). The two
     * noise cubes are bound to their units by hand (ClientCalderaPreview.bindNoise) and are not in it.
     */
    @Test void everyUniformIsDeclaredInItsJson() throws IOException {
        Path core = SHADERS.resolve("core");
        List<String> found = new ArrayList<>();
        Pattern named = Pattern.compile("\"name\"\\s*:\\s*\"(\\w+)\"");
        Pattern source = Pattern.compile("\"(vertex|fragment)\"\\s*:\\s*\"fts_geology:(\\w+)\"");
        Pattern uniform = Pattern.compile("(?m)^\\s*uniform\\s+\\w+\\s+(\\w+)");
        try (Stream<Path> files = Files.list(core)) {
            for (Path json : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".json"))::iterator) {
                String text = Files.readString(json, StandardCharsets.UTF_8);
                Set<String> declared = new HashSet<>(Set.of("Noise", "DetailNoise"));
                for (Matcher m = named.matcher(text); m.find(); ) declared.add(m.group(1));
                for (Matcher m = source.matcher(text); m.find(); ) {
                    Path glsl = core.resolve(m.group(2) + (m.group(1).equals("vertex") ? ".vsh" : ".fsh"));
                    if (!Files.exists(glsl)) continue;
                    for (Matcher u = uniform.matcher(keepLines(Files.readString(glsl, StandardCharsets.US_ASCII)));
                         u.find(); ) {
                        if (!declared.contains(u.group(1))) found.add(json.getFileName() + ": " + u.group(1));
                    }
                }
            }
        }
        assertTrue(found.isEmpty(), "uniforms the JSON does not declare: " + found);
    }

    /** The eruption cloud's weather haze, declared and read as the code sets it (WeatherHaze). */
    @Test void theCloudDeclaresItsWeatherHaze() throws IOException {
        Path core = SHADERS.resolve("core");
        String json = Files.readString(core.resolve("caldera_cloud.json"), StandardCharsets.UTF_8);
        String fsh = keepLines(Files.readString(core.resolve("caldera_cloud.fsh"), StandardCharsets.US_ASCII));
        assertTrue(json.contains("\"name\": \"SceneKey\""), "SceneKey sampler");
        assertTrue(Pattern.compile("\"name\": \"AirFit\",\\s*\"type\": \"float\",\\s*\"count\": 4").matcher(json).find(),
                "AirFit as four floats");
        assertTrue(Pattern.compile("\"name\": \"AirTone\",\\s*\"type\": \"float\",\\s*\"count\": 3").matcher(json).find(),
                "AirTone as three floats");
        assertTrue(fsh.contains("uniform sampler2D SceneKey;") && fsh.contains("uniform vec4 AirFit;")
                && fsh.contains("uniform vec3 AirTone;"));
        // Read once a pixel, before the march: not at every sample.
        assertEquals(1, count(fsh, "textureLod(SceneKey"));
        assertTrue(fsh.indexOf("textureLod(SceneKey") < fsh.indexOf("for (int i = 0; i < steps && t < leave; i++)"));
    }

    /**
     * The numbers the haze's lines are written with are WeatherHaze's (whose tests check what they come to): the
     * shoulder's knee and bend, the fire's kept share; and both the shoulder and the air's share are gated by the eye in
     * the ash. A tuning of one and not the other fails here.
     */
    @Test void theCloudsHazeLinesHoldWeatherHazesNumbers() throws IOException {
        String fsh = keepLines(Files.readString(SHADERS.resolve("core/caldera_cloud.fsh"), StandardCharsets.US_ASCII));
        List<String> lines = List.of(
                // The way (WeatherHaze.Mode.code): 1 the picture round it, 2 the haze colour under a pack.
                "float airPack = step(1.5, AirFit.x);",
                "vec3 hazeAsh = mix(haze, vec3(dot(haze, vec3(0.2126, 0.7152, 0.0722))), AirTone.z);",
                "vec3 air = mix(seen, hazeAsh, airPack) * AirTone.x;",
                "float airOn = step(0.5, AirFit.x);",
                "float airShoulder = airOn * (1.0 - clamp(AirFit.w, 0.0, 1.0));",
                "c = mix(c, vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), AirTone.y * airShare * (1.0 - hot));",
                "float airMost = airShoulder * AirFit.z;",
                "vec3 soft = c / (1.0 + " + WeatherHaze.BEND + " * max(c - " + WeatherHaze.KNEE + ", vec3(0.0)));",
                "c = mix(c, mix(soft, c, hot), airShoulder);",
                "float airShare = airMost * (1.0 - exp(-at * UnitBlocks / airReach));",
                "c = mix(c, air, airShare * (1.0 - " + WeatherHaze.FIRE_KEEPS + " * hot));");
        for (String line : lines) assertEquals(1, count(fsh, line), line);
    }

    private static int count(String s, String part) {
        int n = 0;
        for (int i = s.indexOf(part); i >= 0; i = s.indexOf(part, i + 1)) n++;
        return n;
    }

    private static boolean glsl(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".fsh") || name.endsWith(".vsh") || name.endsWith(".glsl");
    }

    /** The lines on which a grouping parenthesis (not a call's, not a statement's) directly holds a conditional. */
    static List<Integer> grouped(String source) {
        String s = keepLines(source);
        List<Integer> lines = new ArrayList<>();
        Deque<boolean[]> open = new ArrayDeque<>();
        int line = 1;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\n') line++;
            else if (c == '(') {
                int j = i - 1;
                while (j >= 0 && Character.isWhitespace(s.charAt(j))) j--;
                boolean call = j >= 0 && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_'
                        || s.charAt(j) == ']' || s.charAt(j) == ')') && !wordBefore(s, j).equals("return");
                open.push(new boolean[]{!call, false});
            } else if (c == ')') {
                if (!open.isEmpty()) open.pop();
            } else if (c == '?' && !open.isEmpty() && open.peek()[0] && !open.peek()[1]) {
                open.peek()[1] = true;
                lines.add(line);
            }
        }
        return lines;
    }

    private static String wordBefore(String s, int end) {
        int start = end;
        while (start >= 0 && (Character.isLetterOrDigit(s.charAt(start)) || s.charAt(start) == '_')) start--;
        return s.substring(start + 1, end + 1);
    }

    /** The source without its comments, every line end kept. */
    private static String keepLines(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean block = false, rest = false;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (c == '\n') {
                rest = false;
                out.append(c);
            } else if (block) {
                if (c == '*' && next == '/') {
                    block = false;
                    i++;
                }
            } else if (rest) {
                continue;
            } else if (c == '/' && next == '*') {
                block = true;
                i++;
            } else if (c == '/' && next == '/') {
                rest = true;
                i++;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
