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
    private TurnReader.Turn previous;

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
        previous = null;
        handler.removeCallbacks(poll);
    }

    @Override
    protected void onServiceConnected() {
        connected = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getPackageName() != null) foreground = event.getPackageName().toString();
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
                    if (hardware == null) return;
                    try {
                        Bitmap pixels = hardware.copy(Bitmap.Config.ARGB_8888, false);
                        if (pixels == null) return;
                        try {
                            show(reader.classify(pixels));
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
                show(TurnReader.Turn.UNCLEAR);
                handler.postDelayed(poll, 1200);
            }
        });
    }

    private void show(TurnReader.Turn turn) {
        if (turn == previous) return;
        previous = turn;
        String label = switch (turn) {
            case ROLL -> "YOUR TURN · ROLL";
            case SELECT -> "YOUR TURN · SELECT";
            case WAIT -> "WAIT";
            case FINISHED -> "MATCH COMPLETE";
            case UNCLEAR -> "SCREEN UNCLEAR";
        };
        Toast.makeText(this, "LudoSaathi · " + label, Toast.LENGTH_SHORT).show();
        if (turn == TurnReader.Turn.FINISHED) stop();
    }
}
