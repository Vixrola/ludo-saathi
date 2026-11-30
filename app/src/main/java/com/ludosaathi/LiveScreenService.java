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

    static boolean isConnected() {
        return connected != null;
    }

    static void start(TurnReader reader, String packageName, boolean play) {
        if (connected == null) return;
        connected.stop();
        connected.reader = reader;
        connected.play = play;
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
                            show(turn, turn == TurnReader.Turn.SELECT ? DieFace.read(pixels) : 0, board);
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
        lastLabel = null;
        previousBoard = null;
        candidate = null;
        confirmed = null;
        cancelMessage();
    }

    private void cancelMessage() {
        if (message == null) return;
        message.cancel();
        message = null;
    }

    private void show(TurnReader.Turn turn, int die, PawnReader.Board board) {
        boolean stableBoard = board != null && board.equals(previousBoard);
        previousBoard = board;
        if (turn != candidate || die != candidateDie) {
            candidateDie = die;
            cancelMessage();
            candidate = turn;
            confirmed = null;
            lastLabel = null;
            return;
        }

        if (turn == TurnReader.Turn.SELECT && !stableBoard) return;
        confirmed = turn;
        if (turn == TurnReader.Turn.FINISHED) {
            stop();
            Toast.makeText(this, "LudoSaathi · MATCH COMPLETE", Toast.LENGTH_SHORT).show();
            return;
        }
        if (turn == TurnReader.Turn.WAIT) lastTap = null;
        int selectedCell = turn == TurnReader.Turn.SELECT && board != null
                ? MovePicker.choose(board, die) : -1;
        if (play && gameBoard && gameInForeground() && turn != lastTap) {
            if (turn == TurnReader.Turn.ROLL) tap(250, 1337, turn);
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
            else if (turn == lastTap) label += " · tap sent";
            else if (turn == TurnReader.Turn.SELECT && die == 0) label += " · reading die";
            else if (turn == TurnReader.Turn.SELECT && selectedCell < 0)
                label += " · no visible playable yellow piece";
            else label += " · Android declined tap";
        }
        if (label.equals(lastLabel)) return;
        cancelMessage();
        lastLabel = label;
        message = Toast.makeText(this, "LudoSaathi · " + label, Toast.LENGTH_SHORT);
        message.show();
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
