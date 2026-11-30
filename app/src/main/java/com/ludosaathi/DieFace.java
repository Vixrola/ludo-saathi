package com.ludosaathi;

import android.graphics.Bitmap;

/** Reads the settled lower-left die on the yellow-seat portrait layout. */
final class DieFace {
    private static final int[] X = {232, 250, 268};
    private static final int[] Y = {1321, 1337, 1353};

    static int read(Bitmap screen) {
        int standard = readGrid(screen, X, Y);
        if (standard != 0) return standard;
        int compact = readGrid(screen, new int[]{240, 250, 262}, new int[]{1325, 1337, 1348});
        return compact == 2 || compact == 3 ? compact : 0;
    }

    private static int readGrid(Bitmap screen, int[] columns, int[] rows) {
        int mask = 0;
        for (int y : rows) {
            for (int x : columns) {
                int dark = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int pixel = screen.getPixel((x + dx) * screen.getWidth() / 720,
                                (y + dy) * screen.getHeight() / 1640);
                        if (((pixel >> 16) & 255) < 45) dark++;
                    }
                }
                mask = (mask << 1) | (dark >= 13 ? 1 : 0);
            }
        }
        return switch (mask) {
            case 0b000010000 -> 1;
            case 0b100000001, 0b001000100 -> 2;
            case 0b100010001, 0b001010100 -> 3;
            case 0b101000101 -> 4;
            case 0b101010101 -> 5;
            case 0b101101101, 0b111000111 -> 6;
            default -> 0;
        };
    }
}
