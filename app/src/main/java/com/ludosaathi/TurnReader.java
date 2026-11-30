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

    final PawnReader pawns;

    TurnReader(MediaMetadataRetriever video) {
        save(video, Turn.ROLL, 5, 49.5);
        save(video, Turn.SELECT, 8.5, 43);
        save(video, Turn.WAIT, 15, 45, 46, 47.5);
        save(video, Turn.FINISHED, 310);
        Bitmap normal = frame(video, 60);
        try {
            Bitmap highlighted = frame(video, 62);
            try {
                pawns = new PawnReader(normal, highlighted);
            } finally {
                highlighted.recycle();
            }
        } finally {
            normal.recycle();
        }
        Bitmap opening = frame(video, 1);
        try {
            pawns.learnOpening(opening);
        } finally {
            opening.recycle();
        }
        Bitmap three = frame(video, 15);
        try {
            pawns.learnThreeYellow(three);
        } finally {
            three.recycle();
        }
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
            return classify(frame);
        } finally {
            frame.recycle();
        }
    }

    Turn classify(Bitmap frame) {
        if (distance(signature(frame, RESULT), references.get(Turn.FINISHED)[0]) < 12) {
            return Turn.FINISHED;
        }
        int[] dice = signature(frame, DICE);
        boolean ownBright = brightFace(dice, 0);
        boolean opponentBright = brightFace(dice, SIZE * SIZE);
        boolean ownOutline = activeOutline(dice, 0);
        boolean opponentOutline = activeOutline(dice, SIZE * SIZE);
        if (opponentBright || opponentOutline) {
            return ownBright || ownOutline ? Turn.UNCLEAR : Turn.WAIT;
        }
        if (ownBright) return Turn.ROLL;
        if (ownOutline) return Turn.SELECT;

        TurnModel.State predicted = TurnModel.predict(dice);
        if (predicted == TurnModel.State.WAIT) return Turn.WAIT;
        if (predicted == TurnModel.State.SELECT) return Turn.SELECT;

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
        return best == Turn.WAIT && closest <= 30 && second - closest >= 3
                ? Turn.WAIT : Turn.UNCLEAR;
    }

    private static boolean brightFace(int[] pixels, int offset) {
        int bright = 0;
        for (int index = offset; index < offset + SIZE * SIZE; index++) {
            int color = pixels[index];
            if (((color >> 16) & 255) >= 160 && ((color >> 8) & 255) >= 160
                    && (color & 255) >= 160) bright++;
        }
        return bright >= 100;
    }

    private static boolean activeOutline(int[] pixels, int offset) {
        int colored = 0;
        int redOutline = 0;
        for (int index = offset; index < offset + SIZE * SIZE; index++) {
            int color = pixels[index];
            int red = (color >> 16) & 255;
            int green = (color >> 8) & 255;
            int blue = color & 255;
            boolean greenOrGold = green >= 100 && green - blue >= 30
                    && 2 * green - red - blue >= 35;
            if (greenOrGold) colored++;
            if (red >= 140 && red - green >= 60 && red - blue >= 55) redOutline++;
        }
        return colored >= 20 || redOutline >= 7;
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
