// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.config.ClientConfig;

/**
 * The three ready settings of the eruptions' page (ClientConfigScreen): what each writes into the player's settings.
 * PERFORMANCE for a slow machine: small eruptions in particles, the great eruptions' cloud at its lowest quality and
 * held to two milliseconds a frame, particles thinned at half the usual distance. BALANCED is what a new install has.
 * QUALITY: small eruptions with the shaded cloud, the cloud sharper and allowed twice the time, particles kept in full
 * half as far again. All three draw the steam and ash that rise before a great eruption (eruptionPrecursor);
 * PERFORMANCE with half the puffs, by its detail distance (PrecursorPlume.share).
 */
public enum EruptionPreset {
    PERFORMANCE(false, ClientConfig.CloudQuality.LOW, 2, 0.5, true),
    BALANCED(false, ClientConfig.CloudQuality.MEDIUM, 4, 1.0, true),
    QUALITY(true, ClientConfig.CloudQuality.HIGH, 8, 1.5, true);

    /** Whether the two nearest small eruptions are drawn with the shaded cloud (smallEruptionClouds). */
    public final boolean smallClouds;
    public final ClientConfig.CloudQuality quality;
    /** Milliseconds of the graphics card a frame the cloud may take (eruptionCloudBudget). */
    public final int budget;
    /** eruptionDetailDistance. */
    public final double detail;
    /** Whether the steam and ash before a great eruption are drawn (eruptionPrecursor). */
    public final boolean precursor;

    EruptionPreset(boolean smallClouds, ClientConfig.CloudQuality quality, int budget, double detail, boolean precursor) {
        this.smallClouds = smallClouds;
        this.quality = quality;
        this.budget = budget;
        this.detail = detail;
        this.precursor = precursor;
    }

    /** The detail distance a slider's percent stands for: never under a quarter or over twice the usual. */
    public static double detail(int percent) {
        return Math.max(0.25, Math.min(2.0, percent / 100.0));
    }
}
