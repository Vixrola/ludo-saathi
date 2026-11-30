package com.ludosaathi;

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

    static List<Integer> legalCells(PawnReader.Board board, int die) {
        if (die < 1 || die > 6 || board.yellow().size() > 4 || board.red().size() > 4)
            return List.of();
        return board.yellow().stream().distinct().filter(cell -> {
            int progress = index(YELLOW, cell);
            return progress >= 0 && progress + die < YELLOW.length;
        }).collect(java.util.stream.Collectors.toList());
    }

    static int choose(PawnReader.Board board, int die) {
        return choose(board.yellow(), board.red(), die);
    }

    static int choose(List<Integer> yellowCells, List<Integer> redCells, int die) {
        if (die < 1 || die > 6 || yellowCells.isEmpty()
                || yellowCells.size() > 4 || redCells.size() > 4) return -1;
        int[] yellow = yellowCells.stream().mapToInt(cell -> index(YELLOW, cell)).toArray();
        int[] red = redCells.stream().mapToInt(cell -> index(RED, cell)).toArray();
        int bestCell = -1;
        int bestScore = Integer.MIN_VALUE;

        for (int pawn = 0; pawn < yellow.length; pawn++) {
            int from = yellow[pawn];
            int to = from + die;
            if (from < 0 || to >= YELLOW.length) continue;

            int[] moved = yellow.clone();
            moved[pawn] = to;
            int[] opponent = red.clone();
            int gain = advanceScore(die, to);
            int destination = YELLOW[to];
            if (to <= 50 && !safe(destination)) {
                for (int enemy = 0; enemy < opponent.length; enemy++) {
                    int progress = opponent[enemy];
                    if (progress >= 0 && progress <= 50 && RED[progress] == destination) {
                        gain += progress;
                        opponent[enemy] = 0;
                    }
                }
            }
            int score = 6 * gain - opponentReplyTotal(moved, opponent);
            if (score > bestScore) {
                bestScore = score;
                bestCell = YELLOW[from];
            }
        }
        return bestCell;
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
