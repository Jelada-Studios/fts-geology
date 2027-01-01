// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.util.Mth;

/**
 * What the ground is made of under a column, from the plates alone: the rock sequence a geologist would expect of the
 * setting. A platform keeps flat-lying limestone, sandstone and shale over a granite and gneiss basement; a fold belt
 * stands its gneiss, quartzite and marble in steep bands round granite cores; a foreland's beds tilt up towards the
 * mountains; an arc lays ash and lava over its plutons, with the scraped-off melange of the trench along the coast; a rift
 * fills its floor with basalt and sediment between basement shoulders; a hotspot stacks basalt; the sea floor is pillow
 * basalt over gabbro over mantle.
 *
 * <p>Nothing of the world generator here: {@link LithologyRule} lays this into the world, and a tool can read it
 * without one. Settings meet in a zone where their rocks interfinger in pods, and every contact wanders a block or two,
 * so no border is a line. In worlds made since ROCK_CONTACTS they meet at a contact a geologist would draw instead: a
 * lava pile or a basin's fill lying over what is beyond it, a steep fault, a range's frontal thrust with the grade
 * climbing inwards from it, and a shell of higher grade round a granite body.</p>
 */
public final class Lithology {

    private Lithology() {}

    /** The rocks the sequences use. {@link #KEEP} leaves whatever the generator put there. */
    public enum Rock {
        KEEP, STONE, SANDSTONE, SHALE, CALCITE, RED_BEDS, GRANITE, DIORITE, ANDESITE, TUFF, RHYOLITE, BASALT,
        SMOOTH_BASALT, BLACKSTONE, GABBRO, PERIDOTITE, SERPENTINITE, CHERT, GNEISS, SCHIST, SLATE, MARBLE, QUARTZITE,
        ALTERED_RHYOLITE
    }

    public enum Setting { PLATFORM, FOLD_BELT, FORELAND, ARC, PRISM, RIFT, SHEAR_ZONE, HOTSPOT, OCEAN_FLOOR }

    /**
     * One column, worked out once: its setting and how fully it holds, what the column falls back to at the setting's
     * edge, and the numbers its sequence needs.
     *
     * @param across       fault widths from the boundary
     * @param folded       blocks from the boundary, wandering, for bands that run along it
     * @param cover        how deep a platform's or foreland's sediment goes
     * @param riftBasin    how deep the sediment on a rift valley's floor goes, out of the lavas on its axis
     * @param plutonTop    how far down a granite body starts, or a large number where there is none
     * @param bedShift     how far flat beds are lifted or lowered here
     * @param basement     the old rock under the sediment
     * @param pluton       the rock of this column's pluton
     * @param dike         whether a dike swarm runs through here
     * @param layers       the config's scales on layer thickness, dip, dikes and wandering contacts
     * @param foldOffset   how far up or down the folds carry a layer here, in blocks (worlds since FOLDED_BELTS)
     * @param grade        a fold belt's metamorphic grade here, 0 at its outer edge to 1 in its core
     * @param rhyolite     whether this is Yellowstone's swell: a continental hot spot's rhyolite and tuff over granite
     * @param altered      whether its rhyolite near the surface is rotted yellow by hot water: the canyon's walls, the
     *                     geyser basins
     * @param front        how far a fold belt beats the foreland here, 0 at its front (worlds since ROCK_CONTACTS; 1
     *                     elsewhere)
     * @param cut          the weight at which a steep contact (a shear zone's, a rift's border) stands here
     *                     (ROCK_CONTACTS)
     * @param wobble       how far every depth-laid contact is moved here, a block or two, by a field rather than a die a
     *                     block (ROCK_CONTACTS)
     * @param footOffset   how far the folds carry the foreland's beds under a fold belt's frontal thrust (ROCK_CONTACTS)
     * @param bentOffset   how far the folds carry a fold belt's own beds, their axes bent and their height uneven along
     *                     the range (NATURAL_BEDS)
     */
    public record Column(Setting setting, double weight, Setting fallback, double across, double folded, int cover,
                         int plutonTop, int bedShift, Rock basement, Rock pluton, boolean dike, double highFrom,
                         double highOver, GeologyParams.Layers layers, double foldOffset, double grade, int ragged, int riftBasin,
                         boolean rhyolite, boolean altered, double front, double cut, int wobble, double footOffset,
                         double bentOffset) {

        /**
         * How far up a mountain a column stands, 0 at the foot and 1 at the top.
         *
         * <p>Soft cover does not survive on a summit. Rain, frost and gravity take the sandstone and the red beds
         * off a mountain long before they touch what is under them, which is why a peak is bare rock and a plain
         * is not, and why the rock a summit shows is the hard part of the sequence.</p>
         */
        public double high(int surface) {
            return Math.max(0.0, Math.min(1.0, (surface - highFrom) / highOver));
        }
    }

    /** A pluton this deep or deeper is none at all. */
    private static final int NO_PLUTON = 10_000;
    /** How fast a granite body's roof falls away towards its edge (worlds since FOLDED_BELTS). */
    private static final double PLUTON_DOME = 3.0;

    /**
     * The distance to the plates' boundary at the block itself. The samples are kept for cells of four blocks, and beds
     * standing on end, laid by them, had edges in steps of four along the range (NATURAL_BEDS).
     */
    private static double faultDistance(long seed, GeologyParams p, int x, int z, PlateSample here) {
        int cx = Math.floorDiv(x - 2, 4) * 4 + 2, cz = Math.floorDiv(z - 2, 4) * 4 + 2;
        double a = TerrainFields.sampleAt(seed, p, cx, cz).faultDistance(), b = TerrainFields.sampleAt(seed, p, cx + 4, cz).faultDistance();
        double c = TerrainFields.sampleAt(seed, p, cx, cz + 4).faultDistance(), d = TerrainFields.sampleAt(seed, p, cx + 4, cz + 4).faultDistance();
        double least = Math.min(Math.min(a, b), Math.min(c, d)), most = Math.max(Math.max(a, b), Math.max(c, d));
        // Where the nearest boundary changes to another one there is nothing between them.
        if (!(most - least < 16.0)) return here.faultDistance();
        double tx = (x - cx) / 4.0, tz = (z - cz) / 4.0;
        return (a + (b - a) * tx) * (1.0 - tz) + (c + (d - c) * tx) * tz;
    }

    public static Column column(long seed, GeologyParams p, int x, int z) {
        PlateSample s = TerrainFields.sampleAt(seed, p, x, z);
        double a = TerrainFields.across(s, p);
        double belt = TerrainFields.belt(s, p);
        boolean oceanic = s.plateKind().isOceanic();
        FaultType k = s.boundaryType();
        // The foreland's claim here, which a fold belt has to beat: how far it does is how far in from the front it is.
        double apronHere = 0.0;

        Setting fallback = oceanic ? Setting.OCEAN_FLOOR : Setting.PLATFORM;
        Setting setting = fallback;
        double weight = 1.0;
        double plume = HotspotMap.plumeStrength(seed, x, z, p);
        // The relief world made since RELIEF_ARCS lays its arcs by its own kernel, far back from the trench: the arc's
        // rocks go there, not on the fore-arc the tall world's fault zone covers (Relief.ownBelts).
        boolean ownBelts = com.jeladastudios.ftsgeology.worldgen.relief.Relief.ownBelts();
        double ownArc = ownBelts ? smooth(com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z) / 0.5) : 0.0;
        if (plume >= 0.25) {
            setting = Setting.HOTSPOT;
            weight = smooth((plume - 0.25) / 0.25);
        } else if (oceanic) {
            // An island arc is an arc on an ocean plate.
            if (ownBelts ? ownArc > 0.0 : s.overridingSide()) {
                setting = Setting.ARC;
                weight = ownBelts ? ownArc : smooth(belt / 0.5);
            }
        } else {
            // The plain's border wanders as the biome's does, so the rock and the ground above it change together.
            double apron = TerrainFields.apronAt(seed, p, x, z)
                    - TerrainFields.APRON_WANDER * TerrainFields.jitterWide(seed, p, x, z);
            apronHere = apron;
            switch (k) {
                case CONVERGENT_COLLISION -> {
                    setting = Setting.FOLD_BELT;
                    weight = smooth(belt / 0.55);
                }
                case CONVERGENT_SUBDUCTION -> {
                    double prism = 1.0 - smooth((a - 0.1) / 0.15);
                    double arc = ownBelts ? ownArc : smooth(belt / 0.5);
                    setting = prism >= arc ? Setting.PRISM : Setting.ARC;
                    weight = Math.max(prism, arc);
                }
                case DIVERGENT -> {
                    // A continent pulled off an ocean is a coast in the relief world, on its platform.
                    if (!ownBelts || !s.neighbourKind().isOceanic()) {
                        setting = Setting.RIFT;
                        weight = smooth(belt / 0.45);
                    }
                }
                case TRANSFORM -> {
                    setting = Setting.SHEAR_ZONE;
                    weight = 1.0 - smooth(a / 0.3);
                }
                case INTERIOR -> { }
            }
            // Past the tall world's fault zone (an interior there) the arc's own kernel stands over the platform.
            if (k != FaultType.CONVERGENT_SUBDUCTION && ownArc > (setting == fallback ? 0.0 : weight)) {
                setting = Setting.ARC;
                weight = ownArc;
            }
            // From BELT_ROCKS on, a collision belt's folded rock across the whole belt this world raises, ninety
            // kilometres of it, and not only in the tall world's fault zone down its middle: out of that zone the
            // belt's high country was the platform's basement, gneiss and granite bodies in plain stone. An old worn
            // belt's grade comes out lower.
            if (ownBelts && WorldgenRevision.has(WorldgenRevision.BELT_ROCKS)) {
                double fold = Math.max(com.jeladastudios.ftsgeology.worldgen.relief.Relief.belt(x, z),
                        WORN_GRADE * com.jeladastudios.ftsgeology.worldgen.relief.Relief.wornBelt(x, z));
                if (fold > (setting == fallback ? 0.0 : weight)) {
                    setting = Setting.FOLD_BELT;
                    weight = fold;
                }
            }
            if (apron > weight) {
                setting = Setting.FORELAND;
                weight = apron;
            }
        }
        if (weight <= 0.0) {
            setting = fallback;
            weight = 1.0;
        }
        // Yellowstone's swell: a hot spot under a continent, whose lavas and ash are rhyolite, not basalt.
        boolean rhyolite = false, altered = false;
        double swell = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.swellAt(x, z);
        if (swell > 0.0 && !oceanic) {
            setting = Setting.HOTSPOT;
            weight = swell;
            rhyolite = true;
            altered = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.altered(x, z);
            // And over an upflow zone (CALDERA_CAVES): the rotted rock that climbs from the magma comes up to the soil.
            if (!altered && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CALDERA_CAVES)) {
                altered = com.jeladastudios.ftsgeology.worldgen.relief.CalderaRock.upflowAt(x, z)
                        >= com.jeladastudios.ftsgeology.worldgen.relief.CalderaRock.SURFACE_FROM;
            }
        }

        GeologyParams.Layers layers = p.layers();
        double granite = noise(seed, x, z, 90.0 * p.horizontal(), 0x7A11L);
        // A pluton where the noise clears a cut: 0.1 at the default, nothing at all with plutons 0, most of a belt at 2.
        double plutonCut = layers.plutons() == 1.0 ? 0.1 : 1.0 - 0.9 * layers.plutons();
        int plutonTop = layers.plutons() > 0.0 && granite > plutonCut
                ? 14 + (int) Math.round(46.0 * (1.0 - granite)) : NO_PLUTON;
        // A granite body's roof curves down at its edge, a dome rather than a box: stopped at a set depth, its side stood
        // as a vertical wall through every section of the range.
        if (plutonTop != NO_PLUTON && WorldgenRevision.has(WorldgenRevision.FOLDED_BELTS)) {
            plutonTop += (int) Math.round(PLUTON_DOME / (granite - plutonCut + 0.03));
        }
        double highFrom = 63.0 + 60.0 * p.horizontal(), highOver = 110.0 * p.horizontal();
        // Only where a bed or a dike is laid by it: elsewhere the four samples round the block went unread.
        boolean banded = setting == Setting.FOLD_BELT || setting == Setting.FORELAND || setting == Setting.SHEAR_ZONE
                || setting == Setting.RIFT;
        double folded = (banded && WorldgenRevision.has(WorldgenRevision.NATURAL_BEDS) ? faultDistance(seed, p, x, z, s) : s.faultDistance()) + 14.0 * layers.wander() * noise(seed, x, z, 120.0 * p.horizontal(), 0x2C3DL);

        // Folds. Squeezed between two plates the layers buckle into upright folds whose axes run along the boundary:
        // tight and steep in the range's core, opener out to its edge, and dying away across the foreland in front of
        // it. A layer is lifted or lowered by the fold's height here, so its outcrop on a slope runs in arcs and
        // zigzags, and the axes plunge and swing as the noise moves them along the range.
        double squeeze;
        if (setting == Setting.FOLD_BELT) {
            squeeze = 0.35 + 0.65 * weight;
        } else if (setting == Setting.FORELAND) {
            double edge = p.beltFactor();
            squeeze = 0.35 * (1.0 - smooth((a - edge) / (0.8 * edge)));
        } else {
            squeeze = 0.0;
        }
        double foldOffset = 0.0;
        if (squeeze > 0.0) {
            double wave = FOLD_WAVE * p.horizontal();
            double theta = 2.0 * Math.PI * folded / wave + Math.PI * noise(seed, x, z, 420.0 * p.horizontal(), 0x5F01L);
            // A little of the second harmonic leans the folds one way: one limb steeper than the other.
            foldOffset = 0.6 * squeeze * wave * layers.tilt() * (Math.sin(theta) + 0.25 * Math.sin(2.0 * theta));
        }
        // On a steep limb a bed's edge lies where the fold puts it, however ragged its level is: three blocks of level are
        // less than one across the ground, and the edges ran along the range as ruled lines. So the folds themselves are
        // pushed to and fro across the range, by broad bends down to a block or two, and stand higher here and lower
        // there, and the edges of their beds with them (NATURAL_BEDS).
        double bentOffset = foldOffset;
        if (setting == Setting.FOLD_BELT && WorldgenRevision.has(WorldgenRevision.NATURAL_BEDS)) {
            double wave = FOLD_WAVE * p.horizontal();
            double bend = BEND_BROAD * noise(seed, x, z, 83.0, 0x7E21L) + BEND_MID * noise(seed, x, z, 31.0, 0x7E22L)
                    + BEND_FINE * noise(seed, x, z, 11.0, 0x7E23L) + BEND_LEAST * noise(seed, x, z, 4.0, 0x7E24L);
            double theta = 2.0 * Math.PI * (folded + bend) / wave + Math.PI * noise(seed, x, z, 420.0 * p.horizontal(), 0x5F01L);
            double height = 1.0 + 0.45 * noise(seed, x, z, 130.0, 0x7E25L);
            bentOffset = 0.6 * squeeze * height * wave * layers.tilt() * (Math.sin(theta) + 0.25 * Math.sin(2.0 * theta));
            // The axes of the folds plunge: along a range they dip under the ground here and rise out of it there, and
            // other beds come up with them. A mountain a few hundred blocks high over level folds showed the same dozen
            // beds the whole world over, so in one world the ranges had no marble at all and in the next no quartzite.
            bentOffset += PLUNGE * layers.tilt() * noise(seed, x, z, PLUNGE_WIDE * p.horizontal(), 0x7E26L);
        }
        // Under a fold belt's frontal thrust the foreland's beds go on (ROCK_CONTACTS), folded as the foreland's own are
        // just past the front, so a bed runs on across the line where the thrust comes up.
        double footOffset = 0.0;
        if (setting == Setting.FOLD_BELT && WorldgenRevision.has(WorldgenRevision.ROCK_CONTACTS)) {
            double edge = p.beltFactor();
            double foot = 0.35 * (1.0 - smooth((a - edge) / (0.8 * edge)));
            if (foot > 0.0) {
                double wave = FOLD_WAVE * p.horizontal();
                double theta = 2.0 * Math.PI * folded / wave + Math.PI * noise(seed, x, z, 420.0 * p.horizontal(), 0x5F01L);
                footOffset = 0.6 * foot * wave * layers.tilt() * (Math.sin(theta) + 0.25 * Math.sin(2.0 * theta));
            }
        }
        // The beds' levels ragged at four scales (SMOOTH_BENDS): where a bed meets the surface its edge followed the
        // ground's own facets, straight runs of forty-five degrees and sawteeth every four blocks, and on a planar
        // slope a flat bed's outcrop is a contour, a line; the look of a thing drawn. A real bed's edge is broken by
        // joints and weathering at every scale, and a bed is never quite flat.
        int ragged = 0;
        if (WorldgenRevision.has(WorldgenRevision.SMOOTH_BENDS)) {
            ragged = (int) Math.round(RAGGED_FINE * noise(seed, x, z, 4.0, 0x7E11L) + RAGGED_MID * noise(seed, x, z, 13.0, 0x7E12L)
                    + RAGGED_COARSE * noise(seed, x, z, 40.0, 0x7E13L) + RAGGED_BROAD * noise(seed, x, z, 90.0, 0x7E14L));
        }
        // Metamorphic grade: highest in the core, falling outwards; the line between two grades wanders.
        double grade = setting == Setting.FOLD_BELT
                ? Mth.clamp(weight + 0.12 * noise(seed, x, z, 60.0 * p.horizontal(), 0x6A3BL), 0.0, 1.0) : 0.0;
        // The fill was laid out on the tall world's ruler, a hundred blocks across at most, under a valley floor a
        // thousand wide: the floor was bare basement, with no coal in a basin the deposits count as one (RIFT_BASINS).
        int riftBasin = 0;
        if (setting == Setting.RIFT && ownBelts && WorldgenRevision.has(WorldgenRevision.RIFT_BASINS)) {
            double sunk = com.jeladastudios.ftsgeology.worldgen.relief.Relief.graben(x, z);
            riftBasin = (int) Math.round(RIFT_BASIN_DEPTH * smooth((sunk - RIFT_BASIN_EDGE) / RIFT_BASIN_OVER));
        }
        // Where two settings meet (ROCK_CONTACTS): how far in from its front a fold belt is, where a steep contact stands,
        // and the wander of the depth-laid contacts, from fields of the place rather than a die a block.
        double front = 1.0, cut = 0.5;
        int wobble = 0;
        if (WorldgenRevision.has(WorldgenRevision.ROCK_CONTACTS)) {
            if (setting == Setting.FOLD_BELT) front = Math.max(0.0, weight - Math.max(0.0, apronHere));
            cut = CUT + CUT_WANDER * noise(seed, x, z, 140.0 * p.horizontal(), 0x5C17L);
            wobble = (int) Math.round(1.4 * noise(seed, x, z, 9.0, 0x5C19L));
        }
        return new Column(setting, weight, fallback, a,
                folded,
                18 + (int) Math.round(26.0 * (0.5 + 0.5 * noise(seed, x, z, 700.0 * p.horizontal(), 0x5E71L))),
                plutonTop,
                (int) Math.round(5.0 * noise(seed, x, z, 220.0 * p.horizontal(), 0x3B1FL)),
                noise(seed, x, z, 160.0 * p.horizontal(), 0x6D0BL) > 0.0 ? Rock.GRANITE : Rock.GNEISS,
                noise(seed, x, z, 200.0 * p.horizontal(), 0x1E5AL) > 0.0 ? Rock.GRANITE : Rock.DIORITE,
                noise(seed, x, z, 60.0 * p.horizontal(), 0x44D1L) > 0.2,
                highFrom, highOver, layers, foldOffset, grade, ragged, riftBasin, rhyolite, altered, front, cut, wobble, footOffset,
                bentOffset);
    }

    /** How far the folds are bent across the range at four scales, blocks (NATURAL_BEDS). */
    private static final double BEND_BROAD = 17.0, BEND_MID = 10.0, BEND_FINE = 5.0, BEND_LEAST = 2.0;
    /** How far the plunge of the folds lifts and lowers their beds, blocks, and over what distance (NATURAL_BEDS). */
    private static final double PLUNGE = 420.0, PLUNGE_WIDE = 1300.0;

    /** The weight a steep contact stands at, and how far either way it wanders along the boundary (ROCK_CONTACTS). */
    private static final double CUT = 0.5, CUT_WANDER = 0.08;

    /** A thickness in blocks, scaled by the config and never under one. */
    private static int thick(Column c, int blocks) {
        return c.layers().thickness() == 1.0 ? blocks : Math.max(1, (int) Math.round(blocks * c.layers().thickness()));
    }

    /**
     * What a setting gives way to at its edge.
     *
     * <p>Everything on land fell back to the platform cover, and three fifths of that cover's bands are sandstone.
     * A fold belt's weight is one only in its core, so the whole outer half of every range was interfingered with
     * platform cover: sandstone in the middle of a mountain, which is not where sandstone is. What a range gives
     * way to is its own apron -- the shale, chert and marble of a foreland basin, with sandstone only in the bands
     * that belong there -- and a molasse basin against a range is exactly that.</p>
     */
    private static Setting give(Setting setting, Setting fallback) {
        return setting == Setting.FOLD_BELT ? Setting.FORELAND : fallback;
    }

    /**
     * The rock at one block of a column whose ground stands at {@code surface}. Only called for blocks the generator
     * left as plain stone, so soil, water and air are never asked about.
     */
    public static Rock rockAt(long seed, Column c, int x, int y, int z, int surface) {
        return rockAt(seed, c, x, y, z, surface, null);
    }

    /**
     * The noises a column's rock reads, kept down the column while it is laid block by block, from the bottom up:
     * the same rock, a fraction of the work. One to a thread.
     */
    public static final class Cursor {
        final ValueNoise.Column[] noises = new ValueNoise.Column[5];

        public Cursor() {
            for (int i = 0; i < noises.length; i++) noises[i] = new ValueNoise.Column();
        }
    }

    private static final int POD = 0, BODY = 1, LUMP_X = 2, LUMP_Z = 3, LUMP_Y = 4;

    private static double noise3D(Cursor cur, int which, int x, int y, int z, double scale) {
        return cur == null ? ValueNoise.noise3D(x, y, z, scale, scale) : cur.noises[which].at(x, y, z, scale, scale);
    }

    /** {@link #rockAt(long, Column, int, int, int, int)}, its noises read through {@code cur} (which may be null). */
    public static Rock rockAt(long seed, Column c, int x, int y, int z, int surface, Cursor cur) {
        return rockAt(seed, c, x, y, z, surface, cur, WorldgenRevision.has(WorldgenRevision.ROCK_CONTACTS));
    }

    /**
     * The rock as worlds made before ROCK_CONTACTS have it, whatever the world: for the rivers, whose falls are set on
     * hard rock while their courses are planned. A river's plan stays the one it had, whatever the rock rule.
     */
    public static Rock rockBeforeContacts(long seed, Column c, int x, int y, int z, int surface) {
        return rockAt(seed, c, x, y, z, surface, null, false);
    }

    private static Rock rockAt(long seed, Column c, int x, int y, int z, int surface, Cursor cur, boolean contacts) {
        long h = SeedHash.hash(seed, x, z, y);
        // Vanilla's deepslate fades in over the bottom eight blocks, so the sequences stop there raggedly too.
        if (y < (int) (h & 7)) return Rock.KEEP;
        // Every contact wanders a block or two: by a die a block before ROCK_CONTACTS, which made every contact a fringe
        // of single blocks of the one rock in the other; since, by a field, so a contact is sharp and still not a line.
        int step = contacts ? c.wobble() : (int) ((h >>> 3) & 3) - 1;
        double wander = c.layers().wander();
        int depth = surface - y + (wander == 1.0 ? step : (int) Math.round(step * wander));
        Setting setting = c.setting();
        boolean folds = WorldgenRevision.has(WorldgenRevision.FOLDED_BELTS);
        // Fewer and wider beds in a range and its foreland (PALE_BELTS).
        boolean pale = WorldgenRevision.has(WorldgenRevision.PALE_BELTS);
        int cover = c.cover();
        double grade = c.grade();
        if (contacts) {
            if (c.weight() < 1.0 && setting != Setting.FOLD_BELT) {
                // Where one setting gives way to the next they meet at a contact. A shear zone and a rift's border are
                // steep faults, standing where the setting's weight passes the cut; a rift's shoulder, lifted, has shed
                // the platform's cover towards the fault. Anything else lies over the rock beyond it, as a lava pile, a
                // basin's fill or a thrust sheet does, thinning outwards to nothing at its edge.
                if (setting == Setting.SHEAR_ZONE || setting == Setting.RIFT) {
                    if (c.weight() < c.cut()) {
                        if (setting == Setting.RIFT) cover = (int) Math.round(cover * (1.0 - c.weight() / c.cut()));
                        setting = give(setting, c.fallback());
                    }
                } else if (depth >= c.weight() * pile(c)) {
                    setting = give(setting, c.fallback());
                }
            } else if (setting == Setting.FOLD_BELT && c.front() < FRONT) {
                // A range's front is a thrust: the belt's rock over the foreland's beds, the thrust under the ground
                // deepening inwards from the line where it comes up; over it the grade climbs from the front inwards.
                double in = c.front() / FRONT;
                grade *= smooth(in);
                if (depth >= THRUST_DEPTH * in) setting = Setting.FORELAND;
            }
        } else if (c.weight() < 1.0 && !(folds && setting == Setting.FOLD_BELT)) {
            // Where one setting gives way to the next, their rocks interfinger in blobs rather than meet at a line. Not a
            // fold belt's in worlds with folds: its grade falls off outwards instead, and pods of flat foreland beds stood
            // as level stripes of shale and marble high on the mountains.
            double pick = 0.5 + 0.5 * noise3D(cur, POD, x + shiftX(seed) + 4096, y, z + shiftZ(seed), POD_SCALE);
            if (pick >= c.weight()) setting = give(setting, c.fallback());
        }
        // A granite body bakes the rock round it (ROCK_CONTACTS): a shell of higher grade, highest at its roof.
        if (contacts && setting == Setting.FOLD_BELT && depth <= c.plutonTop()) {
            grade = Math.max(grade, 1.0 - (c.plutonTop() - depth) / AUREOLE);
        }
        // The pods of foreland in a belt had beds of their own; the foreland under a thrust has the foreland's.
        long salt = SeedHash.mix(setting == Setting.FORELAND && c.setting() == Setting.FOLD_BELT && !contacts
                ? seed ^ 0x117E6L : seed ^ 0x117E5L);
        double tilt = c.layers().tilt();
        return weathered(c, surface, h, switch (setting) {
            case PLATFORM -> depth < cover ? bed(c, salt, y + c.bedShift() + c.ragged(), PLATFORM_BEDS, PLATFORM_BANDS)
                    : basement(seed, c, x, y, z, depth - cover, cur);
            case FOLD_BELT -> depth > c.plutonTop() ? (ownBelts() ? c.pluton() : Rock.GRANITE)
                    : contacts && WorldgenRevision.has(WorldgenRevision.NATURAL_BEDS)
                    ? foldBed(foldBands(grade), seed, salt ^ 0x41L, c, x, y, z, thick(c, pale ? PALE_FOLD_BED : 16))
                    : folds ? pick(foldBands(grade), salt ^ 0x41L,
                            Math.floorDiv((int) Math.floor(uneven(y + c.foldOffset() + c.ragged())), thick(c, pale ? PALE_FOLD_BED : 16)))
                    : pick(FOLD_BANDS, salt ^ 0x40L, Math.floorDiv((int) Math.floor(c.folded() + 0.5 * tilt * y),
                            thick(c, 12)));
            case FORELAND -> depth < c.cover() + 12
                    ? bedOf(pale, c, salt ^ 0x50L, y + c.bedShift() + c.ragged() + (int) Math.round(0.35 * tilt * c.folded() / 8.0
                                    + (folds ? (contacts && c.setting() == Setting.FOLD_BELT ? c.footOffset() : c.foldOffset()) : 0.0)),
                            FORELAND_BEDS, FORELAND_BANDS)
                    : basement(seed, c, x, y, z, depth - c.cover() - 12, cur);
            // An arc's lavas and ash lie over everything to a good depth; under them, older flows and dikes, and
            // the plutons that fed them.
            case ARC -> depth > c.plutonTop() ? c.pluton()
                    : depth < 22 + c.bedShift() * 2
                    ? pick(ARC_BEDS, salt ^ 0x60L, Math.floorDiv(depth + c.bedShift(), thick(c, 4)))
                    : pick(ARC_ROOT, salt ^ 0x68L, lump(seed, 0x68L, x, y, z, 3, cur));
            case PRISM -> body(seed, x, y, z, pick(PRISM_ROCKS, salt ^ 0x70L, lump(seed, 0x70L, x, y, z, 2, cur)), cur);
            case RIFT -> rift(seed, salt, c, x, y, z, depth, h, cur);
            case SHEAR_ZONE -> depth > 40 ? basement(seed, c, x, y, z, depth - 40, cur)
                    : pick(SHEAR_BANDS, salt ^ 0x90L, Math.floorDiv((int) Math.floor(c.folded()), thick(c, 3)));
            case HOTSPOT -> c.rhyolite()
                    ? c.altered() && depth < 32 ? pick(ALTERED_BEDS, salt ^ 0xA2L, Math.floorDiv(depth + c.bedShift(), thick(c, 3)))
                    : depth < 60 ? pick(RHYOLITE_BEDS, salt ^ 0xA1L, Math.floorDiv(depth + c.bedShift(), thick(c, 6)))
                    : body(seed, x, y, z, Rock.GRANITE, cur)
                    : depth < 50 ? pick(HOTSPOT_BEDS, salt ^ 0xA0L, Math.floorDiv(depth + c.bedShift(), thick(c, 5)))
                    : body(seed, x, y, z, Rock.GABBRO, cur);
            case OCEAN_FLOOR -> depth < 8 ? ((h >>> 5) & 3) == 0 ? Rock.SMOOTH_BASALT : Rock.BASALT
                    : depth < 30 ? body(seed, x, y, z, Rock.GABBRO, cur)
                    : body(seed, x, y, z, pick(MANTLE, salt ^ 0xB0L, lump(seed, 0xB0L, x, y, z, 3, cur)), cur);
        });
    }

    /**
     * How deep, at its full weight, a setting that lies over the next one reaches (ROCK_CONTACTS): an arc's lavas and a
     * hot spot's, a prism's thrust sheets, a foreland's beds over the platform's. At half the weight half as deep, so its
     * base is a sharp contact that comes up to the ground at the setting's edge.
     */
    private static double pile(Column c) {
        return switch (c.setting()) {
            case FORELAND -> c.cover() + 12;
            case HOTSPOT -> c.rhyolite() ? 60 : 50;
            default -> PILE;
        };
    }

    /** {@link #pile} for an arc, a prism and the rest. */
    private static final double PILE = 64.0;
    /**
     * How far in from a fold belt's front, in the belt's own weight over the foreland's, the thrust under it and the
     * climb of the grade go on, and how deep the thrust lies under the ground where they end (ROCK_CONTACTS).
     */
    private static final double FRONT = 0.25, THRUST_DEPTH = 96.0;
    /** How far out from a granite body's roof, blocks, its heat raised the grade of the rock round it (ROCK_CONTACTS). */
    private static final double AUREOLE = 12.0;

    /** What a summit shows in place of soft cover: stone, and the two carbonates that stand as well as it does. */
    private static final Rock[] HARD = {Rock.STONE, Rock.STONE, Rock.STONE, Rock.CALCITE, Rock.CHERT, Rock.MARBLE};

    /**
     * Sandstone and red beds give way to hard rock as a column climbs.
     *
     * <p>Asked for more rock and less sand towards the tops, and that is what a mountain is: the soft members of a
     * sequence are the ones that go. Calcite and marble count as rock here -- a bare karst summit is limestone and
     * travertine -- so a top stays pale rather than turning uniformly grey.</p>
     *
     * <p>A bed survives with the square of what is left of the climb, not with the climb itself: half way up a range
     * one sandstone bed in four is still sandstone rather than one in two. Asked for half as much sand on the
     * mountains, and the foot of a range and its summit stay what they were.</p>
     */
    private static Rock weathered(Column c, int surface, long h, Rock r) {
        if (r != Rock.SANDSTONE && r != Rock.RED_BEDS) return r;
        double high = c.high(surface);
        if (high <= 0.0) return r;
        double kept = (1.0 - high) * (1.0 - high);
        // Drawn from the block's own hash, so a bed goes over as a bed rather than as grit through one.
        return SeedHash.rand01(SeedHash.mix(h ^ 0x51D7L)) >= kept
                ? HARD[(int) Math.floorMod(h >>> 9, (long) HARD.length)] : r;
    }

    /**
     * How deep under the ground a dike's rock is coarse, blocks, and how much of the beds' own raggedness and of a die a
     * block moves that line (ROCKS_IN_PLACE).
     */
    static final int DIKE_FINE = 40;
    private static final double DIKE_RAGGED = 0.5;

    /**
     * What a dike is made of at a depth under the ground. The magma in a crack near the ground gives its heat away in days
     * and its crystals never grow: the rock is basalt. Only deep down, where the walls are hot themselves, does the same
     * magma cool slowly enough to come out as gabbro. The one passes into the other over some blocks, further down in one
     * column than in the next, and the last blocks of the one lie among the first of the other.
     */
    static Rock dikeRock(int depth, int ragged, long h) {
        return depth < DIKE_FINE + (int) Math.round(DIKE_RAGGED * ragged) + (int) ((h >>> 11) & 7) - 3 ? Rock.BASALT : Rock.GABBRO;
    }

    /** A rift's floor holds basalt flows and sediment, deepest on the axis; its shoulders are basement, cut by dikes. */
    private static Rock rift(long seed, long salt, Column c, int x, int y, int z, int depth, long h, Cursor cur) {
        int fill = riftFill(c);
        if (depth < fill) return bed(c, salt ^ 0x80L, y + c.bedShift() + c.ragged(), RIFT_FILL, RIFT_BANDS);
        if (depth < c.riftBasin()) return bed(c, salt ^ 0x84L, y + c.bedShift() + c.ragged(), RIFT_BASIN_BEDS, RIFT_BANDS);
        fill = Math.max(fill, c.riftBasin());
        double dikes = c.layers().dikes();
        int spacing = dikes == 1.0 ? 41 : dikes <= 0.0 ? 0 : Math.max(4, (int) Math.round(41 / dikes));
        if (c.dike() && spacing > 0 && Math.floorMod((int) Math.floor(c.folded()), spacing) < 2) {
            return WorldgenRevision.has(WorldgenRevision.ROCKS_IN_PLACE) ? dikeRock(depth, c.ragged(), h) : Rock.GABBRO;
        }
        return basement(seed, c, x, y, z, depth - fill, cur);
    }

    /**
     * How deep a rift's fill goes: forty blocks on the axis, thinning to nothing at the shoulders -- measured on the
     * rift's own narrower ruler, so the fill lies in the valley and not out on its flanks.
     */
    public static int riftFill(Column c) {
        double a = c.across() / com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.RIFT_NARROW;
        return (int) Math.round(40.0 * (1.0 - smooth((a - 0.1) / 0.45)));
    }

    // === For the deposits =====================================================

    /** Whether a granite body lies under this column at all. */
    public static boolean hasPluton(Column c) {
        return c.plutonTop() != NO_PLUTON;
    }

    /**
     * How deep under the ground a column's sediment or fill reaches before its basement: a platform's beds, a
     * foreland's thicker ones, a rift's floor. Zero where the setting has no cover, so a coal seam or a sulfide lens
     * that belongs in the cover has nowhere to go.
     */
    public static int coverDepth(Column c) {
        return switch (c.setting()) {
            case PLATFORM -> c.cover();
            case FORELAND -> c.cover() + 12;
            case RIFT -> Math.max(riftFill(c), c.riftBasin());
            default -> 0;
        };
    }

    /** Whether a column stands on a rift valley's sediment, out of the lavas down its axis: where the swamps were (RIFT_BASINS). */
    public static boolean riftFloor(Column c) {
        return c != null && c.setting() == Setting.RIFT && c.riftBasin() > 0 && riftFill(c) < RIFT_AXIS_LAVAS;
    }

    /** How deep the fill of the axis's lavas has to be for a column to count as on the axis. */
    private static final int RIFT_AXIS_LAVAS = 12;

    /** How deep a rift valley's sediment goes, and how far up the graben's field it starts and comes to its full depth. */
    private static final double RIFT_BASIN_DEPTH = 40.0, RIFT_BASIN_EDGE = 0.15, RIFT_BASIN_OVER = 0.25;

    /** How deep under its cover the basement is laid whole, and the share of it laid below that, in bodies. */
    private static final int BASEMENT_TOP = 12;
    private static final double BASEMENT_BODIES = 0.45;

    /**
     * The old rock under a cover of sediment, {@code below} blocks under the cover's base. Its top is laid whole, where
     * a valley or a cave cuts through the cover; deeper down it comes in bodies eight blocks across, and between them
     * the generator's stone stays, which reads as the same crystalline country rock. Every block laid is a write to the
     * chunk, and this is most of a column's volume.
     */
    private static Rock basement(long seed, Column c, int x, int y, int z, int below, Cursor cur) {
        if (below < BASEMENT_TOP) return c.basement();
        return body(seed, x, y, z, c.basement(), cur);
    }

    /**
     * The size of a body and of an interfingering pod, and the noise value a body starts at: a little over the noise's
     * middle, for {@link #BASEMENT_BODIES} of the volume. Value noise, not a die per eight-block cell: the cells stood
     * out of every cliff as cubes of diorite and granite.
     */
    private static final double BODY_SCALE = 9.0, BODY_CUT = 0.08, POD_SCALE = 8.0;

    /**
     * A rock laid in bodies, {@link #BASEMENT_BODIES} of the volume, with the generator's own stone between them.
     * The sea floor's gabbro and mantle, the prism and a hotspot's roots come this way as the basement does: laid
     * whole, every cave wall was the mod's rock and read as painted rather than as ground.
     */
    private static Rock body(long seed, int x, int y, int z, Rock rock, Cursor cur) {
        return noise3D(cur, BODY, x + shiftX(seed), y, z + shiftZ(seed), BODY_SCALE) > BODY_CUT ? rock : Rock.KEEP;
    }

    /** How far, blocks, and over what distance the walls of the deep rock bodies wander. */
    private static final double LUMP = 6.0, LUMP_SCALE = 10.0;

    /**
     * The body of deep rock a block is in: cells of eight blocks across ({@code 1 << yShift} down), each its own rock.
     * Laid on the grid as it stands the cells were cubes, and a cave wall showed squares of granite and diorite side by
     * side. Looked up at a point the noise pushes a few blocks about, the walls wander and the bodies come out as
     * rounded lumps of different sizes, as dikes and pods are. Worlds made before round 142 keep the cubes.
     */
    private static long lump(long seed, long salt, int x, int y, int z, int yShift, Cursor cur) {
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.ROUND_BODIES)) {
            int sx = shiftX(seed), sz = shiftZ(seed);
            int wx = x + (int) Math.round(LUMP * noise3D(cur, LUMP_X, x + sx + 1777, y, z + sz, LUMP_SCALE));
            int wz = z + (int) Math.round(LUMP * noise3D(cur, LUMP_Z, x + sx, y + 913, z + sz + 2333, LUMP_SCALE));
            int wy = y + (int) Math.round(0.6 * LUMP * noise3D(cur, LUMP_Y, x + sx + 4111, y, z + sz + 811, LUMP_SCALE));
            return SeedHash.hash(seed ^ salt, wx >> 3, wz >> 3, wy >> yShift);
        }
        return SeedHash.hash(seed ^ salt, x >> 3, z >> 3, y >> yShift);
    }

    /** The noise is a function of position alone; the seed moves it. */
    private static int shiftX(long seed) {
        return (int) (seed & 0xFFFF);
    }

    private static int shiftZ(long seed) {
        return (int) ((seed >>> 16) & 0xFFFF);
    }

    /**
     * A bed of a flat-lying sequence: beds of eight, with a thin band here and there. The beds themselves are rock an
     * ore can sit in ({@code #stone_ore_replaceables}); sandstone, calcite and the red beds come only as the thin
     * bands, which is where a cliff face shows them anyway. Laid down eight thick they stood out as white and yellow
     * stripes and, because no vanilla ore may replace them, they took better than half the coal out of the ground.
     */
    private static Rock bed(Column c, long salt, int level, Rock[] beds, Rock[] bands) {
        long thin = SeedHash.mix(salt ^ (Math.floorDiv(level, thick(c, 3)) * 0x9E3779B97F4A7C15L));
        if ((thin & 7) == 1) return bands[(int) Math.floorMod(thin >>> 4, (long) bands.length)];
        return pick(beds, salt, Math.floorDiv(level, thick(c, 5)));
    }

    /** {@link #bed} or {@link #paleBed}, as a world lays its foreland. */
    private static Rock bedOf(boolean pale, Column c, long salt, int level, Rock[] beds, Rock[] bands) {
        return pale ? paleBed(c, salt, level, beds, bands) : bed(c, salt, level, beds, bands);
    }

    /**
     * A foreland's beds in worlds since PALE_BELTS: beds of eight rather than five, and a thin band of sandstone, red
     * beds or calcite in one slice of sixteen four-block slices rather than one in eight of three. On a range's flank
     * the old count drew a red or yellow stripe every few blocks up the slope, and the flank read as painted.
     */
    static Rock paleBed(Column c, long salt, int level, Rock[] beds, Rock[] bands) {
        long thin = paleSlice(salt, Math.floorDiv(level, thick(c, PALE_BAND)));
        if ((thin & 15) == 1) return bands[(int) Math.floorMod(thin >>> 4, (long) bands.length)];
        return pick(beds, salt, Math.floorDiv(level, thick(c, PALE_BED)));
    }

    /** The hash of a foreland's band slice; the slice is a band where its low four bits are one. */
    static long paleSlice(long salt, int slice) {
        return SeedHash.mix(salt ^ (slice * 0x9E3779B97F4A7C15L));
    }

    /** A foreland's bed and band slice, and a fold belt's bed, in blocks, in worlds since PALE_BELTS. */
    static final int PALE_BED = 8, PALE_BAND = 4, PALE_FOLD_BED = 24;

    private static Rock pick(Rock[] table, long salt, long index) {
        return table[(int) Math.floorMod(SeedHash.mix(salt ^ (index * 0xD1B54A32D192ED03L)), (long) table.length)];
    }

    // Tables: a rock appears as often as it is common in the sequence. The beds of a flat-lying sequence hold only
    // rock a vanilla ore may replace; the blocks that cannot hold one are in the BANDS tables, laid as thin bands.
    // Half of every sequence is the generator's own stone (KEEP): a section laid wholly in the mod's rock read as
    // painted, not as ground, in every cave. The named rock stands in beds and bands through a vanilla matrix.
    private static final Rock[] PLATFORM_BEDS = {
            Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.MARBLE, Rock.CHERT,
            Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] PLATFORM_BANDS = {
            Rock.SANDSTONE, Rock.SANDSTONE, Rock.SANDSTONE, Rock.CALCITE, Rock.RED_BEDS};
    private static final Rock[] FOLD_BANDS = {
            Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.QUARTZITE, Rock.QUARTZITE,
            Rock.MARBLE, Rock.MARBLE, Rock.SCHIST, Rock.SLATE,
            Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    // A fold belt by metamorphic grade (worlds since FOLDED_BELTS): gneiss and schist in the hot core, schist with the
    // quartzite and marble the sandstone and limestone became further out, slate at the edge where the mud was only
    // just cooked. Shale, unmetamorphosed, belongs to the foreland in front of it, not between schist and gneiss.
    private static final Rock[] FOLD_HIGH = {
            Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.SCHIST, Rock.SCHIST, Rock.MARBLE,
            Rock.QUARTZITE, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] FOLD_MID = {
            Rock.SCHIST, Rock.SCHIST, Rock.SCHIST, Rock.SCHIST, Rock.GNEISS, Rock.QUARTZITE, Rock.QUARTZITE,
            Rock.MARBLE, Rock.SCHIST, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] FOLD_LOW = {
            Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.QUARTZITE, Rock.MARBLE, Rock.CHERT,
            Rock.SCHIST, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    // From BELT_ROCKS on, less of the plain stone between: seven bands in sixteen of the hot core were stone, and a
    // range's high country read as two greys. A real core is banded gneiss and schist cut by pale granite sills -- the
    // white bands across Nuptse and Lhotse are leucogranite -- with marble and quartzite between.
    private static final Rock[] FOLD_HIGH_RICH = {
            Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.GNEISS, Rock.SCHIST, Rock.SCHIST, Rock.SCHIST,
            Rock.DIORITE, Rock.DIORITE, Rock.MARBLE, Rock.QUARTZITE, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.GNEISS};
    private static final Rock[] FOLD_MID_RICH = {
            Rock.SCHIST, Rock.SCHIST, Rock.SCHIST, Rock.SCHIST, Rock.SCHIST, Rock.GNEISS, Rock.GNEISS, Rock.QUARTZITE,
            Rock.QUARTZITE, Rock.MARBLE, Rock.MARBLE, Rock.SLATE, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] FOLD_LOW_RICH = {
            Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.SLATE, Rock.SCHIST, Rock.SCHIST, Rock.QUARTZITE,
            Rock.QUARTZITE, Rock.MARBLE, Rock.CHERT, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    /** How high a worn old belt's grade goes, against a young belt's core. */
    private static final double WORN_GRADE = 0.75;

    /** Whether the relief world running lays its belts' rock its own way (BELT_ROCKS). */
    private static boolean ownBelts() {
        return WorldgenRevision.has(WorldgenRevision.BELT_ROCKS) && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
    }

    /** A fold belt's bands for its metamorphic grade here. */
    /** Each thread's working place for the folded beds: the last column asked for, its edges kept down the column. */
    private static final ThreadLocal<FoldBeds.Place> BEDS = ThreadLocal.withInitial(FoldBeds.Place::new);

    /** The rock of the folded bed at a block (NATURAL_BEDS), out of the bands its grade has. */
    private static Rock foldBed(Rock[] bands, long seed, long salt, Column c, int x, int y, int z, int thick) {
        FoldBeds.Place p = BEDS.get();
        double up = c.bentOffset() + c.ragged();
        if (!p.is(seed, x, z, up)) FoldBeds.at(seed, x, z, up, c.folded(), p);
        return bands[(int) Math.floorMod(SeedHash.mix(FoldBeds.bed(salt, p, y, thick)), (long) bands.length)];
    }

    private static Rock[] foldBands(double grade) {
        boolean rich = ownBelts();
        if (grade > 0.66) return rich ? FOLD_HIGH_RICH : FOLD_HIGH;
        if (grade > 0.33) return rich ? FOLD_MID_RICH : FOLD_MID;
        return rich ? FOLD_LOW_RICH : FOLD_LOW;
    }
    /** A fold's wavelength across its axes, blocks at the normal scale: a ridge of folds every hundred blocks. */
    private static final double FOLD_WAVE = 96.0;
    /**
     * How far a bed's level is thrown up or down by the raggedness at three scales, blocks (SMOOTH_BENDS): a jitter
     * over four blocks, a wobble over thirteen and a swell over forty. Two blocks and three were not seen: on a slope
     * of one in two the edge moved five blocks and the stripe still read as drawn with a ruler.
     */
    private static final double RAGGED_FINE = 2.0, RAGGED_MID = 5.0, RAGGED_COARSE = 6.0;
    /** And a swing over ninety blocks that bends the stripe itself: on a planar slope a bed's outcrop is a contour, a line. */
    private static final double RAGGED_BROAD = 8.0;

    /** A layer's level stretched and squeezed in turn, so a fold belt's beds come from eleven to near thirty thick. */
    private static double uneven(double level) {
        return level + 5.0 * Math.sin(level * 0.09);
    }
    private static final Rock[] FORELAND_BEDS = {
            Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.CHERT, Rock.MARBLE,
            Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] FORELAND_BANDS = {
            Rock.SANDSTONE, Rock.SANDSTONE, Rock.SANDSTONE, Rock.RED_BEDS, Rock.CALCITE};
    private static final Rock[] ARC_BEDS = {
            Rock.ANDESITE, Rock.ANDESITE, Rock.ANDESITE, Rock.ANDESITE, Rock.TUFF, Rock.TUFF, Rock.TUFF, Rock.TUFF,
            Rock.RHYOLITE, Rock.BASALT, Rock.BLACKSTONE};
    private static final Rock[] ARC_ROOT = {
            Rock.ANDESITE, Rock.ANDESITE, Rock.ANDESITE, Rock.ANDESITE, Rock.ANDESITE, Rock.DIORITE, Rock.DIORITE,
            Rock.TUFF, Rock.BASALT, Rock.GRANITE};
    private static final Rock[] PRISM_ROCKS = {
            Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.CHERT, Rock.CHERT, Rock.CHERT,
            Rock.SERPENTINITE, Rock.SERPENTINITE, Rock.SLATE, Rock.BASALT};
    private static final Rock[] RIFT_FILL = {
            Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.STONE, Rock.STONE,
            Rock.BASALT, Rock.BASALT, Rock.BASALT, Rock.BASALT};
    private static final Rock[] RIFT_BASIN_BEDS = {
            Rock.SHALE, Rock.SHALE, Rock.SHALE, Rock.SHALE,
            Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    private static final Rock[] RIFT_BANDS = {
            Rock.SANDSTONE, Rock.SANDSTONE, Rock.SMOOTH_BASALT, Rock.CALCITE};
    private static final Rock[] SHEAR_BANDS = {
            Rock.SLATE, Rock.SLATE, Rock.SCHIST, Rock.SCHIST, Rock.GNEISS,
            Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP, Rock.KEEP};
    // Smooth basalt is the one volcanic block no vanilla ore may replace, so a hotspot's stack keeps only a little.
    private static final Rock[] HOTSPOT_BEDS = {
            Rock.BASALT, Rock.BASALT, Rock.BASALT, Rock.BASALT, Rock.BASALT, Rock.BASALT, Rock.BLACKSTONE,
            Rock.BLACKSTONE, Rock.TUFF, Rock.SMOOTH_BASALT};
    /** A continental hot spot's stack: rhyolite flows and the welded tuffs of its great eruptions, a basalt or two. */
    private static final Rock[] RHYOLITE_BEDS = {
            Rock.RHYOLITE, Rock.RHYOLITE, Rock.RHYOLITE, Rock.RHYOLITE, Rock.RHYOLITE, Rock.TUFF, Rock.TUFF, Rock.TUFF,
            Rock.BASALT};
    /** The same rotted by hot water near the surface: mostly the yellow, a sound bed of rhyolite here and there. */
    private static final Rock[] ALTERED_BEDS = {
            Rock.ALTERED_RHYOLITE, Rock.ALTERED_RHYOLITE, Rock.ALTERED_RHYOLITE, Rock.ALTERED_RHYOLITE, Rock.RHYOLITE};
    private static final Rock[] MANTLE = {Rock.PERIDOTITE, Rock.PERIDOTITE, Rock.PERIDOTITE, Rock.SERPENTINITE};

    // === Noise ==============================================================

    private static double noise(long seed, int x, int z, double scale, long salt) {
        double fx = x / scale, fz = z / scale;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = smooth(fx - ix), tz = smooth(fz - iz);
        double a = lattice(seed, ix, iz, salt), b = lattice(seed, ix + 1, iz, salt);
        double c = lattice(seed, ix, iz + 1, salt), d = lattice(seed, ix + 1, iz + 1, salt);
        double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
        return top + (bottom - top) * tz;
    }

    private static double lattice(long seed, int ix, int iz, long salt) {
        return SeedHash.rand01(SeedHash.hash(seed, ix, iz, salt)) * 2.0 - 1.0;
    }

    /** 0 below 0, 1 above 1, smooth between. */
    private static double smooth(double t) {
        if (t <= 0.0) return 0.0;
        if (t >= 1.0) return 1.0;
        return t * t * (3.0 - 2.0 * t);
    }
}
