package com.ludosaathi;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;

import java.util.EnumMap;
import java.util.Map;

final class TurnReader {
    enum Turn { ROLL, SELECT, WAIT, FINISHED, UNCLEAR }

    private static final int[][] DICE = {{184, 1270, 316, 1403}, {400, 371, 541, 511}};
    private static final int[][] RESULT = {{32, 433, 686, 1280}};
    private static final int SIZE = 24;
    private final Map<Turn, int[][]> references = new EnumMap<>(Turn.class);

    TurnReader(MediaMetadataRetriever video) {
        save(video, Turn.ROLL, 5, 49.5);
        save(video, Turn.SELECT, 8.5, 43);
        save(video, Turn.WAIT, 15, 45, 46, 47.5);
        save(video, Turn.FINISHED, 310);
    }

    private void save(MediaMetadataRetriever video, Turn turn, double... seconds) {
        int[][] samples = new int[seconds.length][];
        for (int index = 0; index < seconds.length; index++) {
            samples[index] = sample(video, seconds[index], turn == Turn.FINISHED ? RESULT : DICE);
        }
        references.put(turn, samples);
    }

    Turn classify(MediaMetadataRetriever video, double seconds) {
        Bitmap frame = frame(video, seconds);
        try {
            if (distance(signature(frame, RESULT), references.get(Turn.FINISHED)[0]) < 12) {
                return Turn.FINISHED;
            }
            int[] dice = signature(frame, DICE);
            Turn best = Turn.UNCLEAR;
            double closest = Double.POSITIVE_INFINITY;
            double second = Double.POSITIVE_INFINITY;
            for (Turn candidate : new Turn[]{Turn.ROLL, Turn.SELECT, Turn.WAIT}) {
                double weight = Double.POSITIVE_INFINITY;
                for (int[] reference : references.get(candidate)) {
                    weight = Math.min(weight, distance(dice, reference));
                }
                if (weight < closest) {
                    second = closest;
                    closest = weight;
                    best = candidate;
                } else {
                    second = Math.min(second, weight);
                }
            }
            return closest > 30 || second - closest < 3 ? Turn.UNCLEAR : best;
        } finally {
            frame.recycle();
        }
    }

    private static Bitmap frame(MediaMetadataRetriever video, double seconds) {
        Bitmap frame = video.getFrameAtTime(Math.round(seconds * 1_000_000),
                MediaMetadataRetriever.OPTION_CLOSEST);
        if (frame == null) {
            throw new IllegalArgumentException("Could not read a frame at " + seconds + " seconds.");
        }
        return frame;
    }

    private static int[] sample(MediaMetadataRetriever video, double seconds, int[][] boxes) {
        Bitmap frame = frame(video, seconds);
        try {
            return signature(frame, boxes);
        } finally {
            frame.recycle();
        }
    }

    private static int[] signature(Bitmap frame, int[][] boxes) {
        int[] pixels = new int[boxes.length * SIZE * SIZE];
        for (int index = 0; index < boxes.length; index++) {
            int[] box = boxes[index];
            int left = box[0] * frame.getWidth() / 720;
            int top = box[1] * frame.getHeight() / 1640;
            int right = box[2] * frame.getWidth() / 720;
            int bottom = box[3] * frame.getHeight() / 1640;
            Bitmap crop = Bitmap.createBitmap(frame, left, top, right - left, bottom - top);
            Bitmap thumbnail = Bitmap.createScaledBitmap(crop, SIZE, SIZE, true);
            thumbnail.getPixels(pixels, index * SIZE * SIZE, SIZE, 0, 0, SIZE, SIZE);
            if (thumbnail != crop) thumbnail.recycle();
            if (crop != frame) crop.recycle();
        }
        return pixels;
    }

    private static double distance(int[] first, int[] second) {
        long sum = 0;
        for (int index = 0; index < first.length; index++) {
            for (int shift = 0; shift <= 16; shift += 8) {
                sum += Math.abs(((first[index] >> shift) & 255) - ((second[index] >> shift) & 255));
            }
        }
        return (double) sum / (first.length * 3);
    }
}
