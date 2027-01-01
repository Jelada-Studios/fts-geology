// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * {@code /geology terrain rocks <half> <step>}: where the rock settings meet round here, read off the plates alone and
 * nothing generated. For finding the places a cross section of the rock is worth cutting: a fold belt's grades and its
 * edge against the foreland, the zones where two settings share the ground, the granite bodies under a range.
 */
final class RockCommands {

    private RockCommands() {}

    private static final String LETTERS = "PFLAMRSHO";

    static int rocks(CommandContext<CommandSourceStack> ctx, int half, int step) {
        CommandSourceStack source = ctx.getSource();
        BlockPos at = BlockPos.containing(source.getPosition());
        int n = 2 * (half / step) + 1;
        if ((long) n * n > 250_000) {
            source.sendFailure(Component.literal("Too many samples: " + (long) n * n + ", keep it under 250000"));
            return 0;
        }
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        var params = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        Lithology.Setting[] settings = Lithology.Setting.values();
        int k = settings.length;
        byte[][] set = new byte[n][n];
        double[][] grade = new double[n][n];
        boolean[][] pluton = new boolean[n][n];
        long[] count = new long[k], shared = new long[k];
        long[] sharedNear = new long[k];
        int[][] sharedAt = new int[k][2];
        java.util.Arrays.fill(sharedNear, Long.MAX_VALUE);
        long[] grades = new long[3];
        long[] gradeNear = new long[3];
        int[][] gradeAt = new int[3][2];
        java.util.Arrays.fill(gradeNear, Long.MAX_VALUE);
        long plutons = 0, plutonNear = Long.MAX_VALUE;
        int[] plutonAt = new int[2];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                Lithology.Column c = Lithology.column(seed, params, x, z);
                int s = c.setting().ordinal();
                set[i][j] = (byte) s;
                grade[i][j] = c.grade();
                count[s]++;
                long d2 = (long) (x - at.getX()) * (x - at.getX()) + (long) (z - at.getZ()) * (z - at.getZ());
                if (c.weight() < 1.0) {
                    shared[s]++;
                    if (d2 < sharedNear[s]) { sharedNear[s] = d2; sharedAt[s][0] = x; sharedAt[s][1] = z; }
                }
                if (c.setting() == Lithology.Setting.FOLD_BELT) {
                    int g = c.grade() > 0.66 ? 2 : c.grade() > 0.33 ? 1 : 0;
                    grades[g]++;
                    if (d2 < gradeNear[g]) { gradeNear[g] = d2; gradeAt[g][0] = x; gradeAt[g][1] = z; }
                    if (Lithology.hasPluton(c)) {
                        pluton[i][j] = true;
                        plutons++;
                        if (d2 < plutonNear) { plutonNear = d2; plutonAt[0] = x; plutonAt[1] = z; }
                    }
                }
            }
        }
        // Neighbouring samples of two settings: how often each pair meets, and the nearest place it does.
        long[][] meet = new long[k][k], meetNear = new long[k][k];
        int[][][] meetAt = new int[k][k][2];
        for (long[] row : meetNear) java.util.Arrays.fill(row, Long.MAX_VALUE);
        double[][] meetGrade = new double[k][k];
        long highFront = 0, highFrontNear = Long.MAX_VALUE;
        int[] highFrontAt = new int[2];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                for (int d = 0; d < 2; d++) {
                    int i2 = i + (d == 0 ? 1 : 0), j2 = j + (d == 1 ? 1 : 0);
                    if (i2 >= n || j2 >= n || set[i][j] == set[i2][j2]) continue;
                    int a = Math.min(set[i][j], set[i2][j2]), b = Math.max(set[i][j], set[i2][j2]);
                    meet[a][b]++;
                    int x = at.getX() + (i - n / 2) * step, z = at.getZ() + (j - n / 2) * step;
                    long d2 = (long) (x - at.getX()) * (x - at.getX()) + (long) (z - at.getZ()) * (z - at.getZ());
                    double g = set[i][j] == Lithology.Setting.FOLD_BELT.ordinal() ? grade[i][j] : grade[i2][j2];
                    if (d2 < meetNear[a][b]) { meetNear[a][b] = d2; meetAt[a][b][0] = x; meetAt[a][b][1] = z; meetGrade[a][b] = g; }
                    // A fold belt over a third of its grade straight against the foreland's beds: schist by shale.
                    if (a == Lithology.Setting.FOLD_BELT.ordinal() && b == Lithology.Setting.FORELAND.ordinal() && g > 0.33) {
                        highFront++;
                        if (d2 < highFrontNear) { highFrontNear = d2; highFrontAt[0] = x; highFrontAt[1] = z; }
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "rocks at %d,%d, half %d every %d:", at.getX(), at.getZ(), half, step));
        for (int s = 0; s < k; s++) {
            if (count[s] == 0) continue;
            sb.append(String.format(Locale.ROOT, " %s %.1f%% (shared %.0f%%%s)", settings[s].name().toLowerCase(Locale.ROOT),
                    100.0 * count[s] / ((long) n * n), 100.0 * shared[s] / count[s],
                    shared[s] > 0 ? " nearest " + sharedAt[s][0] + " " + sharedAt[s][1] : ""));
        }
        sb.append(String.format(Locale.ROOT, "; fold grades low %d mid %d high %d", grades[0], grades[1], grades[2]));
        for (int g = 0; g < 3; g++) if (grades[g] > 0) sb.append(" g").append(g).append(' ').append(gradeAt[g][0]).append(' ').append(gradeAt[g][1]);
        sb.append(String.format(Locale.ROOT, "; fold plutons %d", plutons));
        if (plutons > 0) sb.append(" nearest ").append(plutonAt[0]).append(' ').append(plutonAt[1]);
        sb.append("; meets:");
        for (int a = 0; a < k; a++) {
            for (int b = a + 1; b < k; b++) {
                if (meet[a][b] == 0) continue;
                sb.append(String.format(Locale.ROOT, " %c%c %d at %d %d", LETTERS.charAt(a), LETTERS.charAt(b), meet[a][b],
                        meetAt[a][b][0], meetAt[a][b][1]));
                if (a == Lithology.Setting.FOLD_BELT.ordinal() || b == Lithology.Setting.FOLD_BELT.ordinal()) {
                    sb.append(String.format(Locale.ROOT, " (g %.2f)", meetGrade[a][b]));
                }
            }
        }
        sb.append(String.format(Locale.ROOT, "; fold belt over a third of its grade against the foreland %d", highFront));
        if (highFront > 0) sb.append(" nearest ").append(highFrontAt[0]).append(' ').append(highFrontAt[1]);
        String line = sb.toString();
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", line);
        // The map itself, for the log only: a letter a setting, a fold belt's grade as 1, 2 or 3, a granite body as G.
        if (n <= 201) {
            for (int j = 0; j < n; j++) {
                StringBuilder row = new StringBuilder("rockmap ");
                for (int i = 0; i < n; i++) {
                    int s = set[i][j];
                    if (s == Lithology.Setting.FOLD_BELT.ordinal()) {
                        row.append(pluton[i][j] ? 'G' : (char) ('1' + (grade[i][j] > 0.66 ? 2 : grade[i][j] > 0.33 ? 1 : 0)));
                    } else {
                        row.append(LETTERS.charAt(s));
                    }
                }
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("{}", row);
            }
        }
        return 1;
    }
}
