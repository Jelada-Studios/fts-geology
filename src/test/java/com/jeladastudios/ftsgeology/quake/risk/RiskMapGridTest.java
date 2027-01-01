// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RiskMapGridTest {

    @Test
    void theGridIsCentredAndSquare() {
        RiskMapGrid.Grid g = RiskMapGrid.grid(100, -50, 1000, 10);
        assertEquals(201, g.n());
        assertEquals(10, g.step());
        assertEquals(-900, g.x0());
        assertEquals(-1050, g.z0());
        assertEquals(100, g.x(100));
        assertEquals(-50, g.z(100));
    }

    @Test
    void aStepTooFineIsRaisedToFit() {
        RiskMapGrid.Grid g = RiskMapGrid.grid(0, 0, 8192, 8);
        assertTrue(g.n() <= RiskMapGrid.MOST_CELLS, "at most the largest grid");
        assertTrue(g.step() > 8);
        assertTrue(g.x(g.n() - 1) <= 8192 && g.x(g.n() - 1) > 8192 - g.step());
        RiskMapGrid.Grid big = RiskMapGrid.grid(0, 0, 100_000, 1);
        assertTrue(big.n() <= RiskMapGrid.MOST_CELLS, "the radius is held at its most too");
    }

    @Test
    void scoresFallInBands() {
        assertEquals(-1, RiskMapGrid.band(Double.NaN));
        assertEquals(0, RiskMapGrid.band(0));
        assertEquals(0, RiskMapGrid.band(4.99));
        assertEquals(1, RiskMapGrid.band(5));
        assertEquals(RiskMapGrid.BANDS.length - 1, RiskMapGrid.band(100));
        assertEquals("10-15", RiskMapGrid.bandLabel(2));
        assertEquals("60-100", RiskMapGrid.bandLabel(RiskMapGrid.BANDS.length - 1));
        assertEquals(RiskMapGrid.BANDS.length, RiskMapGrid.BAND_RGB.length);
    }

    @Test
    void thePictureColoursEachCellByItsBand() {
        RiskMapGrid.Grid g = RiskMapGrid.grid(0, 0, 10, 10);
        RiskMapGrid.Cell[] cells = new RiskMapGrid.Cell[g.cells()];
        for (int i = 0; i < cells.length; i++) cells[i] = new RiskMapGrid.Cell(25, true, false);
        cells[0] = new RiskMapGrid.Cell(2, false, false);
        BufferedImage img = RiskMapGrid.draw(g, cells, List.of(), List.of("CENTRE 0 0"));
        int px = RiskMapGrid.pixels(g.n());
        assertTrue(img.getWidth() > g.n() * px && img.getHeight() >= g.n() * px);
        // The last cell's middle: band 20-30.
        int x = 8 + (g.n() - 1) * px + px / 2, y = 8 + (g.n() - 1) * px + px / 2;
        assertEquals(RiskMapGrid.BAND_RGB[RiskMapGrid.band(25)], img.getRGB(x, y) & 0xFFFFFF);
    }

    @Test
    void theLegendsWordsCanBeDrawn() {
        for (String s : List.of("RISK, BARE PLACE", "GROUND NOT READ, L=0", "X -1000 TO 1000", "60-100", "D=1 H=0 NO ISOLATOR")) {
            for (char c : s.toCharArray()) assertTrue(RiskMapGrid.drawable(c), "drawable: " + c);
        }
    }
}
