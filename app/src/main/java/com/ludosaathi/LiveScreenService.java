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
    private String foreground;
    private long expiresAt;
    private long session;
    private TurnReader.Turn candidate;
    private TurnReader.Turn confirmed;
    private Toast message;
    private int candidateDie;
    private PawnReader.Board previousBoard;

    static boolean isConnected() {
        return connected != null;
    }

    static void start(TurnReader reader, String packageName) {
        if (connected == null) return;
        connected.stop();
        connected.reader = reader;
        connected.target = packageName;
        connected.expiresAt = SystemClock.elapsedRealtime() + SESSION_LENGTH_MS;
        connected.handler.post(connected.poll);
    }

    static void end() {
        if (connected != null) connected.stop();
    }

    private void stop() {
        session++;
        reader = null;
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

    private void readScreen() {
        if (reader == null) return;
        if (SystemClock.elapsedRealtime() >= expiresAt) {
            stop();
            return;
        }
        if (!target.equals(foreground)) {
            handler.postDelayed(poll, 650);
            return;
        }
        long request = session;
        takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
            @Override
            public void onSuccess(ScreenshotResult result) {
                try (HardwareBuffer buffer = result.getHardwareBuffer()) {
                    if (request != session || !target.equals(foreground)) return;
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
                    if (request == session) handler.postDelayed(poll, 850);
                }
            }

            @Override
            public void onFailure(int errorCode) {
                if (request != session) return;
                show(TurnReader.Turn.UNCLEAR, 0, null);
                handler.postDelayed(poll, 1200);
            }
        });
    }

    private void clearObservation() {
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
            return;
        }
        if (turn == confirmed) return;
        if (turn == TurnReader.Turn.SELECT && !stableBoard) return;
        confirmed = turn;
        if (turn == TurnReader.Turn.FINISHED) {
            stop();
            Toast.makeText(this, "LudoSaathi · MATCH COMPLETE", Toast.LENGTH_SHORT).show();
            return;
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
        message = Toast.makeText(this, "LudoSaathi · " + label, Toast.LENGTH_SHORT);
        message.show();
    }
}
