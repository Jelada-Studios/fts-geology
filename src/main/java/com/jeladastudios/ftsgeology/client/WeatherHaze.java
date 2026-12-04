package com.jeladastudios.ftsgeology.client;

/**
 * The far eruption cloud taking the colour of the weather's air round it, under PMWeather (round 323). Plain choices
 * and numbers, apart from the game; the picture's side is ClientCalderaPreview's (keepSceneKey, the AirFit and AirTone
 * uniforms) and caldera_cloud.fsh's.
 *
 * <p>Why. Under PMWeather the whole eruption cloud is drawn in the pass after the level, and so after PMWeather's own
 * clouds, rain shafts and the grey they lay over the land, which are one screen-wide pass of its at the weather's stage
 * that writes no depth. Its air between the eye and the vent can never come in front of the column: the column stood
 * sharp and sunlit, its crowns clipped to white, on a hazy grey distance, as if pasted on. The cloud's own haze is made
 * for views of ten kilometres and more (seven parts in a hundred at 1200 blocks), and the game's fog, which PMWeather
 * pushes out of reach, adds none.</p>
 *
 * <p>Two ways, by what the target the cloud is drawn into holds ({@link Mode}). Without a shader pack it is the
 * game's own picture with PMWeather's air already on it: that picture is copied small once a frame, read round each
 * pixel widely blurred, and the far cloud is taken toward it by its distance ({@link Mode#SCENE}). Under a shader pack
 * it is the pack's own target, before its lighting, fog and grading (they run after the level's last stage): a copy of
 * it is not the finished picture, and the pack's fog is never laid on the cloud, which writes no depth, so the column
 * and its umbrella stood dark-edged and full of contrast on the pack's pale, bluish distance. There the far cloud is
 * taken toward the haze colour the shader already has (the game's fog colour, as its own far haze is), a little darker,
 * and greyed a little by the same share ({@link Mode#PACK}); the pack then grades it as it grades the land round it.
 * The Forge line's way under a pack (packFit: the ash fitted to the pack's picture, darker only) was not taken: there
 * the column is too dark and too hard against a bright haze, not too bright, and it reads the same unfinished target.
 * Both ways put the cloud through a soft shoulder first, so its crowns no longer clip to white.</p>
 *
 * <p>Only a scene the server sent (a caldera's or a Plinian eruption's, not a small volcano's own cloud), in the pass
 * after the level, with the player's switch ({@code eruptionWeatherHaze}) on and PMWeather installed. Without PMWeather
 * nothing of this runs, with or without a shader pack: no copy, the uniforms off, the picture as it was (the release's
 * look under a pack alone is left as it is until the pack's way has been seen under PMWeather). Within {@link #NEAR}
 * blocks of the vent, and from inside the ash, nothing changes either ({@link #gate}).</p>
 */
final class WeatherHaze {

    private WeatherHaze() {}

    /** What the cloud drawn now is taken toward: nothing, the picture round it, or the haze colour under a pack. */
    enum Mode {
        OFF(0, 0), SCENE(1, MOST), PACK(2, PACK_MOST);

        /** AirFit.x for the shader. */
        final float code;
        /** The most of the air the cloud ever takes this way (AirFit.z). */
        final double most;

        Mode(float code, double most) {
            this.code = code;
            this.most = most;
        }
    }

    /**
     * How far off, blocks, the cloud has taken most of the air round it: the share is {@code 1 - exp(-distance /
     * REACH)} of the way's most (times the player's strength and the view's gate). So at strength 1 the column 1200
     * blocks off takes about three tenths of the air drawn round it without a pack, a third of the haze under one.
     */
    static final double REACH = 1_000;
    /**
     * The most of the picture round it the cloud ever takes (no shader pack), at the player's strength 1: at 0.7 the far
     * column went a pale ghost of itself on the first frames (round 323), so a far column stays dark ash at this.
     */
    static final double MOST = 0.45;
    /** Without a pack, how bright the picture round it is taken: a little under it, so the ash stays darker than its air. */
    static final double SCENE_TONE = 0.85;
    /**
     * Under a shader pack, the most of the haze colour the cloud ever takes: the one number to turn after seeing the
     * pack's frames (more: the column paler and flatter in the distance; less: nearer the release's look). 0.5 makes it
     * about a third at 1200 blocks.
     */
    static final double PACK_MOST = 0.5;
    /** Under a pack, how bright the haze colour is taken, against the fog colour as the game has it; and how much of
     * the share the cloud is greyed by besides. */
    static final double PACK_TONE = 0.8, PACK_GREY = 0.15;
    /**
     * Under a pack, how much of the haze colour's hue is taken out before the cloud is taken toward it: the fog colour
     * is a clear blue, too blue for ash seen through haze, and the pack lays its own blue on far things after (round
     * 323: the column went cool blue-grey, blue over red by 25 of 255 against 7 without it). Three quarters out leaves
     * a quarter of that shift, about 11.
     */
    static final double PACK_HUE_OUT = 0.75;
    /** How much of its own colour the fire in the ash keeps against the air: as the bombs' glow keeps in the haze. */
    static final double FIRE_KEEPS = 0.6;
    /**
     * The soft shoulder's knee (a channel is left as it is up to it) and how hard it bends past it. These, FIRE_KEEPS and
     * the shader's own lines are one: caldera_cloud.fsh writes them as numbers, and ShaderSourceTest holds its lines to
     * these values, so a change in one place and not the other fails the tests.
     */
    static final double KNEE = 0.7, BEND = 0.6;

    /**
     * Which way the cloud drawn now takes the colour of the weather's air round it.
     *
     * @param small      a small volcano's own cloud (a summit's), not a scene the server sent
     * @param afterLevel the pass after the level (the only one that draws the whole cloud under PMWeather)
     * @param shaderPack a shader pack is in use
     * @param pmWeather  PMWeather is installed
     * @param strength   the player's strength (eruptionWeatherHaze): 0 off, 1 as made, up to 1.5
     */
    static Mode mode(boolean small, boolean afterLevel, boolean shaderPack, boolean pmWeather, double strength) {
        if (!(strength > 0) || !pmWeather || small || !afterLevel) return Mode.OFF;
        return shaderPack ? Mode.PACK : Mode.SCENE;
    }

    /**
     * Within how many blocks of the vent (across the ground) the eye sees the cloud exactly as it always was, and from
     * how far it is all there: the near look is left alone (round 323: from 170 to 320 blocks the umbrella overhead went
     * pale and the column flat), and the air comes in only for a cloud seen from afar.
     */
    static final double NEAR = 400, FAR = 1_000;

    /**
     * How much of the effect is let through for this view, 0 to 1, shoulder and share alike: none within {@link #NEAR}
     * blocks of the vent, all from {@link #FAR} (smoothly between), and none with the eye deep in the ash. 0 is the old
     * picture exactly: the caller then draws with the effect off.
     */
    static double gate(double blocksFromVent, double eyeInAsh) {
        double t = Math.max(0, Math.min(1, (blocksFromVent - NEAR) / (FAR - NEAR)));
        return t * t * (3 - 2 * t) * (1 - Math.max(0, Math.min(1, eyeInAsh)));
    }

    /**
     * AirTone for the shader: how bright the air the cloud is taken toward is (the picture round it, or the haze colour
     * under a pack), the greying of the cloud, and how much of the haze colour's hue is taken out: the last two only the
     * pack's way has; (1, 0, 0) when off.
     */
    static float[] tone(Mode mode) {
        return switch (mode) {
            case PACK -> new float[]{(float) PACK_TONE, (float) PACK_GREY, (float) PACK_HUE_OUT};
            case SCENE -> new float[]{(float) SCENE_TONE, 0f, 0f};
            default -> new float[]{1f, 0f, 0f};
        };
    }

    /**
     * How much of the air round it a sample of the cloud takes, as caldera_cloud.fsh works it out: the way's most times
     * the player's strength and the view's {@link #gate}, by the sample's distance from the eye, and of the fire's share
     * ({@code hot}, 0 to 1) {@link #FIRE_KEEPS} kept to itself.
     */
    static double share(Mode mode, double strength, double blocks, double gate, double hot) {
        double most = mode.most * strength * Math.max(0, Math.min(1, gate));
        return most * (1 - Math.exp(-Math.max(0, blocks) / REACH)) * (1 - FIRE_KEEPS * Math.max(0, Math.min(1, hot)));
    }

    /**
     * The soft shoulder the cloud's colour is put through first, a channel at a time: unchanged up to {@link #KNEE};
     * as much of it as the view's {@link #gate} lets through (not scaled by the player's strength, only switched off at
     * 0); the fire's share ({@code hot}) not put through it. The same either way, and none when off.
     */
    static double shoulder(double c, double gate, double hot) {
        double soft = c / (1 + BEND * Math.max(c - KNEE, 0));
        double kept = soft + (c - soft) * Math.max(0, Math.min(1, hot));
        return c + (kept - c) * Math.max(0, Math.min(1, gate));
    }
}
