package com.ludosaathi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.List;
import android.content.Intent;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_VIDEO = 1;
    private final ExecutorService readerThread = Executors.newSingleThreadExecutor();
    private Uri recording;
    private TurnReader reader;
    private Button inspect;
    private TextView status;
    private TextView lastMove;
    private EditText timestamp;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText("LudoSaathi");
        title.setTextSize(26);
        layout.addView(title);

        Button pick = new Button(this);
        pick.setText("Choose reference recording");
        pick.setOnClickListener(view -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("video/*");
            startActivityForResult(intent, PICK_VIDEO);
        });
        layout.addView(pick);

        timestamp = new EditText(this);
        timestamp.setHint("Seconds from video start");
        timestamp.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        timestamp.setText("6");
        layout.addView(timestamp);

        inspect = new Button(this);
        inspect.setText("Read match state");
        inspect.setEnabled(false);
        inspect.setOnClickListener(view -> inspect());
        layout.addView(inspect);

        Button permission = new Button(this);
        permission.setText("Enable live screen reader");
        permission.setOnClickListener(view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        layout.addView(permission);

        Button live = new Button(this);
        live.setText("Read live game screen");
        live.setOnClickListener(view -> chooseLiveApp(false));
        layout.addView(live);

        Button voice = new Button(this);
        voice.setText("बोलें · खेलो / रुको");
        voice.setOnClickListener(view -> {
            Intent intent = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, "free_form");
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            try {
                startActivityForResult(intent, 2);
            } catch (android.content.ActivityNotFoundException exception) {
                status.setText("Voice recognition unavailable on this device.");
            }
        });
        layout.addView(voice);
        Button play = new Button(this);
        play.setText("Start auto-play");
        play.setOnClickListener(view -> chooseLiveApp(true));
        layout.addView(play);
        Button gemini = new Button(this);
        gemini.setText("Start Gemini auto-play");
        gemini.setOnClickListener(view -> {
            EditText key = new EditText(this);
            key.setHint("Gemini API key");
            key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            new AlertDialog.Builder(this)
                    .setTitle("Gemini auto-play")
                    .setMessage("Sends cropped board, clock or dice images and legal move choices to Google. "
                            + "API usage may incur charges. The key is kept for this session.")
                    .setView(key)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue", (dialog, which) -> {
                        String entered = key.getText().toString().trim();
                        if (entered.isEmpty()) status.setText("Enter a Gemini API key.");
                        else chooseLiveApp(true, entered);
                    }).show();
        });
        layout.addView(gemini);
        Button stop = new Button(this);
        stop.setText("Stop live session");
        stop.setOnClickListener(view -> {
            LiveScreenService.end();
            status.setText("Live session stopped.");
        });
        layout.addView(stop);

        status = new TextView(this);
        status.setText("Choose the original yellow-seat test recording.");
        layout.addView(status);
        lastMove = new TextView(this);
        layout.addView(lastMove);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        String move = getSharedPreferences("diagnostics", MODE_PRIVATE).getString("last_move", "");
        lastMove.setText(move.isEmpty() ? "" : "Last move status · " + move);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 2 && result == RESULT_OK && data != null) {
            List<String> words = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
            if (words == null || words.isEmpty()) return;
            String command = words.get(0).trim().toLowerCase(java.util.Locale.ROOT);
            if (command.matches("रुको|रुक जाओ|बंद करो|stop")) {
                LiveScreenService.end();
                status.setText("Live session stopped.");
            } else if (command.matches("अब तुम खेलो|तुम खेलो|खेलो|play")) {
                chooseLiveApp(true);
            } else {
                status.setText("कहें: अब तुम खेलो या रुको");
            }
        }
        if (request == PICK_VIDEO && result == RESULT_OK && data != null && data.getData() != null) {
            recording = data.getData();
            reader = null;
            status.setText("Recording selected.");
            inspect.setEnabled(true);
        }
    }

    private void inspect() {
        final double seconds;
        try {
            seconds = Double.parseDouble(timestamp.getText().toString());
        } catch (NumberFormatException exception) {
            status.setText("Enter the time in seconds.");
            return;
        }
        Uri selected = recording;
        TurnReader previous = reader;
        inspect.setEnabled(false);
        status.setText("Reading recording…");
        readerThread.execute(() -> {
            TurnReader calibrated = previous;
            String message;
            try (MediaMetadataRetriever video = new MediaMetadataRetriever()) {
                video.setDataSource(this, selected);
                String duration = video.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (duration == null || Long.parseLong(duration) <= 310_000) {
                    throw new IllegalArgumentException("Choose the original reference recording.");
                }
                if (!Double.isFinite(seconds) || seconds < 0 || seconds * 1000 >= Long.parseLong(duration)) {
                    throw new IllegalArgumentException("Enter a time inside the recording.");
                }
                if (calibrated == null) calibrated = new TurnReader(video);
                message = switch (calibrated.classify(video, seconds)) {
                    case ROLL -> "Your turn · Roll the dice";
                    case SELECT -> "Your turn · Choose a piece";
                    case WAIT -> "Opponent's turn · Wait";
                    case FINISHED -> "Result screen · Match complete";
                    case UNCLEAR -> "Unclear · Wait for a clear screen";
                };
            } catch (Exception exception) {
                message = exception.getMessage() == null ? "Could not read this recording." : exception.getMessage();
            }
            TurnReader ready = calibrated;
            String output = message;
            runOnUiThread(() -> {
                if (isDestroyed() || !selected.equals(recording)) return;
                reader = ready;
                status.setText(output);
                inspect.setEnabled(true);
            });
        });
    }

    private void chooseLiveApp(boolean play) {
        chooseLiveApp(play, null);
    }

    private void chooseLiveApp(boolean play, String geminiKey) {
        if (reader == null) {
            status.setText("Choose the reference recording and tap Read match state first.");
            return;
        }
        if (!LiveScreenService.isConnected()) {
            status.setText("Enable LudoSaathi in Android Accessibility settings first.");
            return;
        }

        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = new ArrayList<>(
                getPackageManager().queryIntentActivities(launcher, 0));
        apps.removeIf(app -> getPackageName().equals(app.activityInfo.packageName));
        apps.sort(new ResolveInfo.DisplayNameComparator(getPackageManager()));
        CharSequence[] labels = apps.stream()
                .map(app -> app.loadLabel(getPackageManager()))
                .toArray(CharSequence[]::new);
        new AlertDialog.Builder(this)
                .setTitle("Choose the game app to read")
                .setItems(labels, (dialog, index) -> {
                    ResolveInfo app = apps.get(index);
                    Intent launch = new Intent(launcher)
                            .setClassName(app.activityInfo.packageName, app.activityInfo.name)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    LiveScreenService.start(reader, app.activityInfo.packageName, play, geminiKey);
                    try {
                        startActivity(launch);
                    } catch (RuntimeException exception) {
                        LiveScreenService.end();
                        status.setText("Could not open the selected app.");
                    }
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        readerThread.shutdownNow();
        super.onDestroy();
    }
}
