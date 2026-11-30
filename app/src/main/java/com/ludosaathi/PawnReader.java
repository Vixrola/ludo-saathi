package com.ludosaathi;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.List;

/** Calibrated to the yellow-seat layout. Repeated cell IDs represent a pair. */
final class PawnReader {
    record Board(List<Integer> yellow, List<Integer> red) {}
    private static final int[] SINGLE_X = {-4, 0, 4};
    private static final int[] SINGLE_Y = {-29, -25, -20, -13, -6, 0, 5};
    private static final int[] PAIR_X = {-10, -7, -4, 0, 4, 7, 10};
    private static final int[] PAIR_Y = {-22, -19, -15, -11, -5, 0, 4};
    private final int[][] singlesYellow;
    private final int[][] singlesRed;
    private final int[][] pairs;

    PawnReader(Bitmap normal, Bitmap highlighted) {
        singlesYellow = new int[][]{patch(normal, 8, 2, false), patch(highlighted, 1, 6, false)};
        singlesRed = new int[][]{patch(normal, 6, 10, false), patch(highlighted, 14, 6, false)};
        pairs = new int[][]{patch(normal, 13, 6, true), patch(highlighted, 13, 6, true)};
    }

    private int[] openingYellow, openingRed, threeYellow;

    void learnOpening(Bitmap frame) {
        openingYellow = patch(frame, 13, 6, true);
        openingRed = patch(frame, 1, 8, true);
    }

    void learnThreeYellow(Bitmap frame) {
        threeYellow = patch(frame, 13, 6, true);
    }

    Board locate(Bitmap frame) {
        List<Integer> yellow = new ArrayList<>();
        List<Integer> red = new ArrayList<>();
        for (int row = 0; row < 15; row++) {
            for (int col = 0; col < 15; col++) {
                if ((row >= 6 && row <= 8) == (col >= 6 && col <= 8)) continue;
                int cell = row * 15 + col;
                int[] group = patch(frame, row, col, true);
                if (cell == 201 || cell == 23) {
                    boolean yellowStart = cell == 201;
                    int[] opening = yellowStart ? openingYellow : openingRed;
                    int count = matches(group, new int[][]{opening}, 9) ? 4 : 0;
                    if (count == 0 && yellowStart && matches(group, new int[][]{threeYellow}, 9)) count = 3;
                    if (count > 0) {
                        for (int i = 0; i < count; i++) (yellowStart ? yellow : red).add(cell);
                        continue;
                    }
                }
                if (matches(group, pairs, 17)) {
                    yellow.add(cell);
                    yellow.add(cell);
                    continue;
                }
                int[] sample = patch(frame, row, col, false);
                if (matches(sample, singlesYellow, 22)) yellow.add(cell);
                else if (matches(sample, singlesRed, 22)) red.add(cell);
            }
        }
        return new Board(yellow, red);
    }

    private static int[] patch(Bitmap frame, int row, int col, boolean pair) {
        int x = (int) Math.rint(50 + 44.25 * col);
        int y = (int) Math.rint(577 + 44.25 * row);
        int[] xs = pair ? PAIR_X : SINGLE_X;
        int[] ys = pair ? PAIR_Y : SINGLE_Y;
        int[] sample = new int[xs.length * ys.length];
        int i = 0;
        for (int dy : ys) {
            for (int dx : xs) {
                sample[i++] = frame.getPixel((x + dx) * frame.getWidth() / 720,
                        (y + dy) * frame.getHeight() / 1640);
            }
        }
        return sample;
    }

    private static boolean matches(int[] sample, int[][] references, int limit) {
        for (int[] ref : references) {
            int difference = 0;
            for (int i = 0; i < sample.length; i++) {
                for (int shift = 0; shift <= 16; shift += 8) {
                    difference += Math.abs(((sample[i] >> shift) & 255) - ((ref[i] >> shift) & 255));
                }
            }
            if (difference < limit * sample.length * 3) return true;
        }
        return false;
    }
}
