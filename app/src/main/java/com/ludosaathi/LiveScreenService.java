package com.ludosaathi;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

public final class LiveScreenService extends AccessibilityService {
    private static final long SESSION_LENGTH_MS = 6 * 60 * 1000L;
    private static LiveScreenService connected;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::readScreen;
    private TurnReader reader;
    private String target;
    private boolean play;
    private String geminiKey;
    private final java.util.concurrent.ExecutorService geminiThread =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean geminiBusy;
    private long lastGeminiRequestMs = -10_000;
    private GeminiTurn geminiTurn;
    private GeminiMoves.Decision geminiDecision;
    private long candidateSinceMs;
    private long leadHoldUntilMs;
    private boolean leadHoldUsed;
    private static final long GEMINI_BUDGET_MS = 1400;
    private static final long LEAD_HOLD_MS = 600;
    private String geminiStatus;
    private record GeminiTurn(PawnReader.Board board, int die) {}
    private TurnReader.Turn lastTap;
    private int frameWidth, frameHeight;
    private boolean gameBoard;

    private static boolean boardVisible(Bitmap frame) {
        int blue = frame.getPixel(90 * frame.getWidth() / 720, 750 * frame.getHeight() / 1640);
        int green = frame.getPixel(600 * frame.getWidth() / 720, 1100 * frame.getHeight() / 1640);
        return android.graphics.Color.blue(blue) > android.graphics.Color.red(blue) + 55
                && android.graphics.Color.green(green) > android.graphics.Color.red(green) + 45;
    }
    private String foreground;
    private long expiresAt;
    private long session;
    private TurnReader.Turn candidate;
    private TurnReader.Turn confirmed;
    private Toast message;
    private String lastLabel;
    private int lastCaptureError = -1;
    private long captureGapMs = 850;
    private long lastCaptureRequest = -10_000;
    private int candidateDie;
    private PawnReader.Board previousBoard;
    private int previousLocalCell = -1;

    static boolean isConnected() {
        return connected != null;
    }

    static void start(TurnReader reader, String packageName, boolean play, String geminiKey) {
        if (connected == null) return;
        connected.stop();
        connected.reader = reader;
        connected.play = play;
        connected.getSharedPreferences("diagnostics", MODE_PRIVATE).edit()
                .remove("last_move").apply();
        connected.geminiKey = geminiKey;
        connected.target = packageName;
        connected.expiresAt = SystemClock.elapsedRealtime() + SESSION_LENGTH_MS;
        Toast.makeText(connected, "LudoSaathi · looking for game screen", Toast.LENGTH_SHORT).show();
        connected.handler.post(connected.poll);
    }

    static void end() {
        if (connected != null) connected.stop();
    }

    private void stop() {
        session++;
        lastCaptureError = -1;
        reader = null;
        play = false;
        geminiKey = null;
        clearGemini();
        lastTap = null;
        target = null;
        clearObservation();
        handler.removeCallbacks(poll);
    }

    @Override
    protected void onServiceConnected() {
        connected = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getPackageName() == null) return;
        foreground = event.getPackageName().toString();
        if (target != null && !target.equals(foreground)) clearObservation();
    }

    @Override
    public void onInterrupt() {
        stop();
    }

    @Override
    public void onDestroy() {
        stop();
        if (connected == this) connected = null;
        geminiThread.shutdownNow();
        super.onDestroy();
    }

    private boolean gameInForeground() {
        android.view.accessibility.AccessibilityNodeInfo root = getRootInActiveWindow();
        return root != null ? target.contentEquals(
                root.getPackageName() == null ? "" : root.getPackageName())
                : target.equals(foreground);
    }

    private void readScreen() {
        if (reader == null) return;
        if (SystemClock.elapsedRealtime() >= expiresAt) {
            stop();
            return;
        }
        if (!gameInForeground()) {
            handler.postDelayed(poll, 650);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long untilCapture = lastCaptureRequest + captureGapMs - now;
        if (untilCapture > 0) {
            handler.postDelayed(poll, untilCapture);
            return;
        }
        lastCaptureRequest = now;
        long request = session;
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                    if (request != session || !gameInForeground()) return;
                    Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, result.getColorSpace());
                    if (hardware == null) {
                        clearObservation();
                        return;
                    }
                    try {
                        Bitmap pixels = hardware.copy(Bitmap.Config.ARGB_8888, false);
                        if (pixels == null) {
                            clearObservation();
                            return;
                        }
                        try {
                            lastCaptureError = -1;
                            frameWidth = pixels.getWidth();
                            frameHeight = pixels.getHeight();
                            gameBoard = boardVisible(pixels);
                            TurnReader.Turn turn = reader.classify(pixels);
                            PawnReader.Board board = turn == TurnReader.Turn.SELECT
                                    ? reader.pawns.locate(pixels) : null;
                            show(turn, turn == TurnReader.Turn.SELECT ? DieFace.read(pixels) : 0, board, pixels);
                        } finally {
                            pixels.recycle();
                        }
                    } finally {
                        hardware.recycle();
                    }
                } finally {
                    if (request == session) handler.postDelayed(poll, captureGapMs);
                }
            }

            @Override
            public void onFailure(int errorCode) {
                if (request != session) return;
                clearObservation();
                if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                    captureGapMs = Math.min(10_000L, captureGapMs * 2);
                    if (lastCaptureError != errorCode) {
                        lastCaptureError = errorCode;
                        Toast.makeText(LiveScreenService.this,
                                "LudoSaathi · adjusting screenshot interval", Toast.LENGTH_SHORT).show();
                    }
                    handler.postDelayed(poll, captureGapMs);
                    return;
                }
                if (lastCaptureError != errorCode) {
                    lastCaptureError = errorCode;
                    Toast.makeText(LiveScreenService.this,
                            "LudoSaathi · screen capture error " + errorCode, Toast.LENGTH_SHORT).show();
                }
                handler.postDelayed(poll, 1200);
            }
        });
    }

    private void clearObservation() {
        clearGemini();
        lastLabel = null;
        previousBoard = null;
        previousLocalCell = -1;
        candidate = null;
        confirmed = null;
        cancelMessage();
    }

    private void cancelMessage() {
        if (message == null) return;
        message.cancel();
        message = null;
    }

    private void show(TurnReader.Turn turn, int die, PawnReader.Board board, Bitmap pixels) {
        boolean stableBoard = board != null && board.equals(previousBoard);
        previousBoard = board;
        int localCell = turn == TurnReader.Turn.SELECT && board != null
                ? MovePicker.choose(board, die) : -1;
        boolean stableLocalCell = localCell >= 0 && localCell == previousLocalCell;
        previousLocalCell = localCell;
        if (turn != candidate || die != candidateDie) {
            if (turn != TurnReader.Turn.UNCLEAR) clearGemini();
            candidateSinceMs = SystemClock.elapsedRealtime();
            leadHoldUntilMs = 0;
            leadHoldUsed = false;
            candidateDie = die;
            cancelMessage();
            candidate = turn;
            confirmed = null;
            lastLabel = null;
            return;
        }


        confirmed = turn;
        if (turn == TurnReader.Turn.FINISHED) {
            stop();
            Toast.makeText(this, "LudoSaathi · MATCH COMPLETE", Toast.LENGTH_SHORT).show();
            return;
        }
        if (turn == TurnReader.Turn.WAIT) lastTap = null;
        int selectedCell = stableLocalCell ? localCell : -1;
        boolean shouldRoll = turn == TurnReader.Turn.ROLL;
        if (geminiKey != null && gameBoard && gameInForeground() && turn != lastTap
                && (shouldRoll || turn == TurnReader.Turn.SELECT)) {
            int localAction = shouldRoll ? GeminiMoves.ROLL_ACTION : selectedCell;
            int action = resolveGemini(board, die, pixels, localAction, shouldRoll || stableBoard);
            shouldRoll = turn == TurnReader.Turn.ROLL && action == GeminiMoves.ROLL_ACTION;
            selectedCell = turn == TurnReader.Turn.SELECT ? action : -1;
        }
        if (play && gameBoard && gameInForeground() && turn != lastTap) {
            if (shouldRoll) tap(250, 1337, turn);
            if (selectedCell >= 0) {
                tap(50 + (selectedCell % 15) * 44.25, 577 + (selectedCell / 15) * 44.25 - 8, turn);
            }
        }
        String label = switch (turn) {
            case ROLL -> "YOUR TURN · ROLL";
            case SELECT -> die == 0 ? "YOUR TURN · SELECT" : "DIE " + die + " · SELECT";
            case WAIT -> "WAIT";
            case FINISHED -> "MATCH COMPLETE";
            case UNCLEAR -> "SCREEN UNCLEAR";
        };
        if (turn == TurnReader.Turn.SELECT && stableBoard) {
            label += " · visible Y " + board.yellow().size() + " / R " + board.red().size();
        }
        if (play && (turn == TurnReader.Turn.ROLL || turn == TurnReader.Turn.SELECT)) {
            if (!gameBoard) label += " · board layout unclear";
            else if (turn == lastTap) {
                label += " · tap sent";
                if ("using local move".equals(geminiStatus)) label += " · local choice";
            }
            else if (turn == TurnReader.Turn.SELECT && die == 0) label += " · reading die";
            else if (turn == TurnReader.Turn.SELECT && !stableBoard && !stableLocalCell)
                label += " · waiting for stable yellow piece";
            else if (geminiKey != null && geminiStatus != null)
                label += " · " + geminiStatus;
            else if (turn == TurnReader.Turn.ROLL && geminiKey != null && !shouldRoll)
                label += " · waiting for Gemini";
            else if (turn == TurnReader.Turn.SELECT && selectedCell < 0)
                label += " · no visible playable yellow piece";
            else label += " · Android declined tap";
        }
        if (label.equals(lastLabel)) return;
        if (turn == TurnReader.Turn.SELECT) {
            getSharedPreferences("diagnostics", MODE_PRIVATE).edit()
                    .putString("last_move", label).apply();
        }
        cancelMessage();
        lastLabel = label;
        message = Toast.makeText(this, "LudoSaathi · " + label, Toast.LENGTH_SHORT);
        message.show();
    }

    private void clearGemini() {
        geminiTurn = null;
        geminiDecision = null;
        geminiStatus = null;
    }

    private int resolveGemini(PawnReader.Board board, int die, Bitmap pixels, int localAction,
                              boolean stableBoard) {
        long now = SystemClock.elapsedRealtime();
        GeminiTurn current = new GeminiTurn(board, die);
        if (stableBoard && current.equals(geminiTurn) && geminiDecision != null
                && geminiDecision.action() >= 0) {
            if (!geminiDecision.protectLead() || !turnHasTime(pixels)) return geminiDecision.action();
            if (!leadHoldUsed) {
                leadHoldUsed = true;
                leadHoldUntilMs = now + LEAD_HOLD_MS;
            }
            if (now < leadHoldUntilMs) {
                geminiStatus = "protecting lead · brief wait";
                return -1;
            }
            return geminiDecision.action();
        }
        if (now - candidateSinceMs >= GEMINI_BUDGET_MS) {
            if (localAction >= 0) geminiStatus = "using local move";
            else geminiStatus = "no confirmed local move";
            return localAction;
        }
        if (stableBoard && localAction >= 0) requestGemini(board, die, pixels);
        return -1;
    }

    private boolean turnHasTime(Bitmap pixels) {
        if (captureGapMs > 1000) return false;
        // A broad green outline indicates the early part of the local dice countdown.
        int green = 0;
        int sampled = 0;
        for (int y = 1274; y < 1400; y += 4) {
            for (int x = 188; x < 313; x += 4) {
                if (x > 199 && x < 303 && y > 1286 && y < 1390) continue;
                int color = pixels.getPixel(x * pixels.getWidth() / 720, y * pixels.getHeight() / 1640);
                int r = android.graphics.Color.red(color);
                int g = android.graphics.Color.green(color);
                int b = android.graphics.Color.blue(color);
                if (g > 110 && g - r > 30 && g - b > 15) green++;
                sampled++;
            }
        }
        return green * 100 >= 18 * sampled;
    }

    private void requestGemini(PawnReader.Board board, int die, Bitmap pixels) {
        GeminiTurn current = new GeminiTurn(board, die);
        if (current.equals(geminiTurn)) return;
        if (geminiBusy || SystemClock.elapsedRealtime() - lastGeminiRequestMs < 600) return;
        clearGemini();
        boolean roll = board == null;
        java.util.List<MovePicker.Move> moves = roll ? java.util.List.of()
                : MovePicker.assess(board.yellow(), board.red(), die);
        java.util.List<Integer> legal = roll ? java.util.List.of(GeminiMoves.ROLL_ACTION)
                : moves.stream().map(MovePicker.Move::source)
                        .collect(java.util.stream.Collectors.toList());
        if (legal.isEmpty()) return;

        byte[] image;
        byte[] clock;
        try {
            image = GeminiMoves.boardImage(pixels, roll);
            clock = roll ? null : GeminiMoves.clockImage(pixels);
        } catch (RuntimeException error) {
            geminiStatus = "could not prepare board for Gemini";
            geminiTurn = current;
            return;
        }
        String key = geminiKey;
        long requestSession = session;
        geminiBusy = true;
        lastGeminiRequestMs = SystemClock.elapsedRealtime();
        geminiTurn = current;
        geminiStatus = "asking Gemini";
        geminiThread.execute(() -> {
            GeminiMoves.Decision decision = null;
            String error = roll ? "Gemini did not confirm roll" : "Gemini returned no legal move";
            try {
                decision = GeminiMoves.choose(key, image, clock, die, legal, moves);
            } catch (java.io.IOException failure) {
                String message = failure.getMessage();
                error = message != null && message.matches("Gemini HTTP [0-9]{3}")
                        ? message : "Gemini connection failed";
            } catch (Exception failure) {
                error = "Gemini response unreadable";
            }
            final GeminiMoves.Decision answer = decision;
            final String status = answer == null ? error
                    : answer.action() < 0 ? "Gemini chose to wait" : "Gemini chose a move";
            handler.post(() -> {
                geminiBusy = false;
                if (session != requestSession || geminiTurn != current) return;
                geminiDecision = answer;
                geminiStatus = status;
            });
        });
    }

    private void tap(double x, double y, TurnReader.Turn turn) {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo((float) (x * frameWidth / 720), (float) (y * frameHeight / 1640));
        android.accessibilityservice.GestureDescription gesture =
                new android.accessibilityservice.GestureDescription.Builder()
                        .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60))
                        .build();
        if (dispatchGesture(gesture, null, null)) lastTap = turn;
    }
}
