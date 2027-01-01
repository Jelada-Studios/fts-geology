// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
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
