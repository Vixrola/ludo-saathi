package com.ludosaathi;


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

    static int choose(PawnReader.Board board, int die) {
        if (die < 1 || die > 6 || board.yellow().isEmpty()
                || board.yellow().size() > 4 || board.red().size() > 4)
            return -1;
        int bestCell = -1;
        int bestScore = Integer.MIN_VALUE;
        for (int cell : board.yellow()) {
            int from = index(YELLOW, cell);
            int to = from + die;
            if (from < 0 || to > 56) continue;
            int destination = YELLOW[to];
            int reward = die + (to == 56 ? 56 : 0);
            boolean[] risks = new boolean[7];
            if (!safe(destination) && to <= 50) {
                for (int enemy : board.red()) {
                    int position = index(RED, enemy);
                    if (position < 0) continue;
                    if (enemy == destination) reward += position;
                    for (int roll = 1; roll <= 6 && position + roll <= 50; roll++) {
                        if (RED[position + roll] == destination) risks[roll] = true;
                    }
                }
            }
            int score = 6 * reward;
            for (boolean risk : risks) if (risk) score -= to;
            if (score > bestScore) {
                bestScore = score;
                bestCell = cell;
            }
        }
        return bestCell;
    }
}
