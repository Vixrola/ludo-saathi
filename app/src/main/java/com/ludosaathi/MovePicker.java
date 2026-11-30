package com.ludosaathi;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Scores a move on the timed yellow/red board. Cell IDs are row * 15 + column. */
final class MovePicker {
    private static final int[] YELLOW = path(0);
    private static final int[] RED = path(2);

    private static int rotate(int cell, int turns) {
        for (int i = 0; i < turns; i++) cell = (cell % 15) * 15 + 14 - cell / 15;
        return cell;
    }

    private static int[] path(int turns) {
        int[] quadrant = {201,186,171,156,141,125,124,123,122,121,120,105,90};
        int[] cells = new int[57];
        for (int i = 0; i <= 50; i++) {
            cells[i] = rotate(quadrant[i % 13], (turns + i / 13) % 4);
        }
        for (int i = 51; i <= 56; i++) cells[i] = rotate((64 - i) * 15 + 7, turns);
        return cells;
    }

    private static int index(int[] path, int cell) {
        for (int i = 0; i < path.length; i++) if (path[i] == cell) return i;
        return -1;
    }

    private static boolean safe(int cell) {
        for (int i = 0; i < 4; i++) {
            if (cell == rotate(201, i) || cell == rotate(36, i)) return true;
        }
        return false;
    }

    record Move(int source, int destination, int homeBonus, int capturePoints,
                int opponentReplyTotal, int expectedSwingTimesSix) {}

    static int choose(PawnReader.Board board, int die) {
        List<Move> moves = assess(board.yellow(), board.red(), die);
        return moves.isEmpty() ? -1 : moves.get(0).source();
    }

    static List<Move> assess(List<Integer> yellowCells, List<Integer> redCells, int die) {
        if (die < 1 || die > 6 || yellowCells.isEmpty()
                || yellowCells.size() > 4 || redCells.size() > 4) return List.of();
        int[] yellow = yellowCells.stream().mapToInt(cell -> index(YELLOW, cell)).toArray();
        int[] red = redCells.stream().mapToInt(cell -> index(RED, cell)).toArray();
        List<Move> moves = new ArrayList<>();
        boolean[] evaluated = new boolean[YELLOW.length];

        for (int pawn = 0; pawn < yellow.length; pawn++) {
            int from = yellow[pawn];
            int to = from + die;
            if (from < 0 || to >= YELLOW.length || evaluated[from]) continue;
            evaluated[from] = true;

            int[] moved = yellow.clone();
            moved[pawn] = to;
            int[] opponent = red.clone();
            int capturePoints = 0;
            int destination = YELLOW[to];
            if (to <= 50 && !safe(destination)) {
                for (int enemy = 0; enemy < opponent.length; enemy++) {
                    int progress = opponent[enemy];
                    if (progress >= 0 && progress <= 50 && RED[progress] == destination) {
                        capturePoints += progress;
                        opponent[enemy] = 0;
                    }
                }
            }
            int reply = opponentReplyTotal(moved, opponent);
            int score = 6 * (advanceScore(die, to) + capturePoints) - reply;
            moves.add(new Move(YELLOW[from], destination, to == 56 ? 56 : 0,
                    capturePoints, reply, score));
        }
        moves.sort(Comparator.comparingInt(Move::expectedSwingTimesSix).reversed());
        return moves;
    }

    private static int advanceScore(int roll, int to) {
        return roll + (to == 56 ? 56 : 0);
    }

    private static int opponentReplyTotal(int[] yellow, int[] red) {
        int total = 0;
        // Evaluate the best visible reply for each equally likely die result.
        for (int roll = 1; roll <= 6; roll++) {
            int best = 0;
            for (int from : red) {
                int to = from + roll;
                if (from < 0 || to >= RED.length) continue;

                int reward = advanceScore(roll, to);
                int destination = RED[to];
                if (to <= 50 && !safe(destination)) {
                    for (int progress : yellow) {
                        if (progress >= 0 && progress <= 50 && YELLOW[progress] == destination) {
                            reward += progress;
                        }
                    }
                }
                best = Math.max(best, reward);
            }
            total += best;
        }
        return total;
    }
}
