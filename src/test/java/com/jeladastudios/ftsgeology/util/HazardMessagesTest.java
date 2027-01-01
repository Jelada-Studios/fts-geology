// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which lines the hazardMessages setting hides. */
class HazardMessagesTest {

    @Test
    void quakeAndVolcanoLinesAreHazards() {
        assertTrue(HazardMessages.isHazard("message.fts_geology.p_wave_felt"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.s_wave_felt"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.early_warning"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.earthquake_far"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.aftershock"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.pyroclastic_flow"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.lahar"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.plinian.coming"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.quake_woke"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.caldera.reach"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.caldera.cut"));
        assertTrue(HazardMessages.isHazard("message.fts_geology.sea_island.begins"));
    }

    /** A line's part as the filter reads it: its translation key (null for plain text) and the parts appended. */
    private record Part(String key, List<Part> parts) {
        Part(String key, Part... parts) {
            this(key, List.of(parts));
        }
    }

    private static boolean hidden(Part line) {
        return HazardMessages.anyHazard(line, Part::key, Part::parts, HazardMessages.DEPTH);
    }

    @Test
    void aHazardLineBehindAPrefixIsFound() {
        assertTrue(hidden(new Part("message.fts_geology.s_wave_felt")));
        // A server's prefix: plain text with the line appended.
        assertTrue(hidden(new Part(null, new Part(null), new Part("message.fts_geology.earthquake"))));
        // Deeper than DEPTH is not looked into.
        assertFalse(hidden(new Part(null, new Part(null, new Part("message.fts_geology.earthquake")))));
        // A command's answer with a hazard part appended is still an answer.
        assertFalse(hidden(new Part("command.fts_geology.volcano.status", new Part("message.fts_geology.plinian.coming"))));
        assertFalse(hidden(new Part("command.fts_geology.volcano.status", new Part("command.fts_geology.volcano.state.plinian"))));
        assertFalse(hidden(new Part(null)));
    }

    @Test
    void answersAndOtherLinesAreKept() {
        assertFalse(HazardMessages.isHazard("message.fts_geology.quake_no_sleep"));
        assertFalse(HazardMessages.isHazard("message.fts_geology.volcano_formed"));
        assertFalse(HazardMessages.isHazard("command.fts_geology.volcano.erupt"));
        assertFalse(HazardMessages.isHazard("death.attack.fts_geology.pyroclastic_flow"));
        assertFalse(HazardMessages.isHazard("p_wave_felt"));
        assertFalse(HazardMessages.isHazard(""));
        assertFalse(HazardMessages.isHazard(null));
    }
}
