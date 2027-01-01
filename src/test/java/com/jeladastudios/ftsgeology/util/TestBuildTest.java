// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TestBuildTest {

    @Test
    void nameOrNone() {
        assertNull(TestBuild.read(null));
        assertNull(TestBuild.read(new ByteArrayInputStream(" \n".getBytes(StandardCharsets.UTF_8))));
        assertEquals("439", TestBuild.read(new ByteArrayInputStream("439\n".getBytes(StandardCharsets.UTF_8))));
    }
}
