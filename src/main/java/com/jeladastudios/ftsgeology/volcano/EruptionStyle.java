// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.util.RandomSource;

/**
 * How a volcano with a core erupts. Every one of them used to give the same minute: forty bombs thrown evenly, a little
 * lava, an ash column. Real volcanoes differ by their magma, and three ways cover the mod's mountains:
 * <ul>
 *   <li>{@link #HAWAIIAN}, a shield or a fissure: runny basalt. A fountain of lava that stands over the vent for the
 *   whole eruption (ten to five hundred metres at Kilauea), a great deal of lava poured, clots of spatter falling round
 *   the vent and next to no ash or bombs; long and not violent.</li>
 *   <li>{@link #STROMBOLIAN}, a small stratovolcano: gas slugs bursting at the top of the conduit. A bang every ten or
 *   twenty seconds, each throwing five to twenty glowing bombs a few tens of blocks, a little ash, some lava
 *   (Stromboli has done it for two thousand years).</li>
 *   <li>{@link #VULCANIAN}, a large stratovolcano or a caldera's vent: stiff magma plugging the vent and going off like
 *   a cannon. Fewer, far bigger blasts, half a minute and more apart, each a dark column of ash and a few bombs thrown
 *   hundreds of blocks; heavy ash, pyroclastic flows, little lava.</li>
 * </ul>
 * The Plinian eruption of a large stratovolcano and Yellowstone's are scenes of their own and not among these.
 *
 * <p>Pure numbers: the core and the client read their eruption off the style.</p>
 */
public enum EruptionStyle {
    HAWAIIAN(2.0, 3.0, 0, 0, 0, 0, 0.25, false, 0.08, 0.25, 2.4, 0.4, 0.4),
    STROMBOLIAN(1.5, 1.0, 160, 400, 5, 20, 0.35, false, 0.3, 0.4, 1.0, 0.7, 2.0),
    // Round 258: a Vulcanian eruption of one configured length (a minute) with a shot every 25 to 45 seconds went off
    // twice and threw four to a dozen bombs: watched from a few hundred blocks it seemed not to erupt at all.
    VULCANIAN(2.5, 0.5, 420, 700, 4, 10, 2.0, true, 1.0, 1.0, 0.6, 1.0, 1.0);

    /** A stratovolcano under this magnitude bursts as Stromboli does; from it up it goes off as Vulcano does. */
    public static final int VULCANIAN_FROM = 16;
    /** The bombs a burst's numbers are written for: the default of volcanoBombsPerEruption. */
    static final int BOMBS_WRITTEN_FOR = 40;
    /** Ticks into an eruption its first burst comes. */
    public static final int FIRST_BURST = 40;
    /** The most bombs one burst throws, whatever is configured: they are all thrown in one tick. */
    public static final int BURST_MOST = 25;

    /** How long it erupts, and how much lava it pours, as multiples of the configured eruption. */
    public final double duration, lava;
    /** Ticks between two bursts, least and most; both 0 for a style that does not burst. */
    public final int burstLeast, burstMost;
    /** Bombs a burst throws, least and most, at the default bomb count. */
    public final int bombsLeast, bombsMost;
    /** How far its bombs reach, as a multiple of the reach a bomb had. */
    public final double reach;
    /** Whether part of its column falls back as pyroclastic flows. */
    public final boolean flows;
    /** How much ash it lays and hangs in the air, how high its column climbs, how high its lava fountain plays and how hard it shakes, 1 the old eruption's. */
    public final double ash, column, fountain, shake;
    /** The bombs of a whole eruption, as a multiple of the configured count: near bombs are many, far ones few. */
    public final double bombShare;

    EruptionStyle(double duration, double lava, int burstLeast, int burstMost, int bombsLeast, int bombsMost, double reach,
                  boolean flows, double ash, double column, double fountain, double shake, double bombShare) {
        this.bombShare = bombShare;
        this.duration = duration;
        this.lava = lava;
        this.burstLeast = burstLeast;
        this.burstMost = burstMost;
        this.bombsLeast = bombsLeast;
        this.bombsMost = bombsMost;
        this.reach = reach;
        this.flows = flows;
        this.ash = ash;
        this.column = column;
        this.fountain = fountain;
        this.shake = shake;
    }

    /**
     * The style of a volcano of this type and size; for a core saved before it kept its type, by whether its cone was
     * steep ({@code explosive}).
     */
    public static EruptionStyle of(VolcanoType type, int magnitude, boolean explosive) {
        if (type == null) return explosive ? VULCANIAN : HAWAIIAN;
        return switch (type) {
            case SHIELD, FISSURE -> HAWAIIAN;
            case CALDERA -> VULCANIAN;
            case STRATOVOLCANO -> magnitude >= VULCANIAN_FROM ? VULCANIAN : STROMBOLIAN;
        };
    }

    /**
     * The chance a tick of its eruption lays ash: {@link #ash}, over the length a Vulcanian eruption's ash was written
     * for (one configured eruption; round 258 made it two and a half), so its longer eruption lays as much as it did.
     */
    public double ashChance() {
        return this == VULCANIAN ? ash / duration : ash;
    }

    /** Whether it throws its bombs in bursts. */
    public boolean bursts() {
        return burstMost > 0;
    }

    /** Ticks from one burst to the next. */
    public int nextBurst(RandomSource rng) {
        return burstLeast + rng.nextInt(Math.max(1, burstMost - burstLeast + 1));
    }

    /** The bombs one burst throws, with {@code configured} bombs an eruption set (volcanoBombsPerEruption); none at 0. */
    public int bombs(RandomSource rng, int configured) {
        if (configured <= 0 || bombsMost <= 0) return 0;
        int n = bombsLeast + rng.nextInt(bombsMost - bombsLeast + 1);
        return Math.min(BURST_MOST, Math.max(1, (int) Math.round(n * configured / (double) BOMBS_WRITTEN_FOR)));
    }

    /** The most bombs a whole eruption throws, with {@code configured} set: however long it is made to last. */
    public int budget(int configured) {
        return (int) Math.ceil(Math.max(0, configured) * bombShare);
    }

    /** The style a packet's byte names; the old eruption's nearest for a byte not known. */
    public static EruptionStyle byId(int id) {
        EruptionStyle[] all = values();
        return id >= 0 && id < all.length ? all[id] : VULCANIAN;
    }
}
