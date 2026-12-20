package com.haali.assistant;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_PERMS = 101;
    private static final Pattern WAKE_PATTERN = Pattern.compile(
            "(?:\\b(?:hey|hi|hello|ok|okay|suno|sun)\\s+)?\\b(?:haali|hali|haalee|holly|haley|hallie)\\b|\\b(?:hey|hi|ok|okay)\\s+ali\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final String[] HINDI_WAKE_WORDS = {
            "हे हाली", "हाय हाली", "हैलो हाली", "ओके हाली", "सुनो हाली", "हाली"
    };

    private HaaliOrbView orbView;
    private TextView statusText;
    private TextView chatLog;
    private ScrollView chatScroll;
    private Button wakeBtn;
    private Button langBtn;
    private EditText inputBox;

    private SpeechRecognizer speechRecognizer;
    private TextToSpeech tts;
    private SharedPreferences memory;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Random random = new Random();

    private boolean ttsReady = false;
    private boolean wakeMode = true;
    private boolean hindiMode = false;
    private boolean directCommandMode = false;
    private boolean isListening = false;
    private boolean isSpeaking = false;
    private boolean isResumed = false;
    private boolean greeted = false;
    private int utteranceCounter = 0;

    private final Runnable restartRunnable = this::startListening;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#040914"));
        getWindow().setNavigationBarColor(Color.parseColor("#040914"));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        memory = getSharedPreferences("haali_memory", MODE_PRIVATE);
        buildUi();
        initTts();
        requestNeededPermissions();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#040914"));
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        // Top bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("H.A.A.L.I.");
        title.setTextColor(Color.parseColor("#54E6FF"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, titleLp);

        wakeBtn = makeChipButton("WAKE: ON", "#0D3B4C", "#54E6FF");
        wakeBtn.setOnClickListener(v -> {
            wakeMode = !wakeMode;
            wakeBtn.setText(wakeMode ? "WAKE: ON" : "WAKE: OFF");
            wakeBtn.setBackground(pill(wakeMode ? "#0D3B4C" : "#1D2433", wakeMode ? "#54E6FF" : "#5D6B82"));
            if (wakeMode) {
                setStatus("Listening for 'Hey Haali'...", "#54E6FF");
                startListening();
            } else {
                stopListening();
                directCommandMode = false;
                setStatus("Tap orb to speak", "#8FA5C4");
                orbView.setState(HaaliOrbView.STATE_IDLE);
            }
        });
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        chipLp.rightMargin = dp(8);
        topBar.addView(wakeBtn, chipLp);

        langBtn = makeChipButton("EN/HI", "#102840", "#7EC8FF");
        langBtn.setOnClickListener(v -> {
            hindiMode = !hindiMode;
            langBtn.setText(hindiMode ? "HINDI" : "EN/HI");
            langBtn.setBackground(pill(hindiMode ? "#3B1E4A" : "#102840", hindiMode ? "#DF8CFF" : "#7EC8FF"));
            speak(hindiMode ? "हिंदी मोड चालू हो गया है।" : "English and Hinglish mode active.");
        });
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        topBar.addView(langBtn, langLp);
        root.addView(topBar);

        TextView subtitle = new TextView(this);
        subtitle.setText("PERSONAL AI SYSTEM  •  FREE OFFLINE CORE v1.0");
        subtitle.setTextColor(Color.parseColor("#4F7B9E"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        subtitle.setTypeface(Typeface.MONOSPACE);
        subtitle.setPadding(0, dp(2), 0, dp(8));
        root.addView(subtitle);

        // Futuristic Orb
        orbView = new HaaliOrbView(this);
        orbView.setOnClickListener(v -> {
            if (!hasMicPermission()) {
                requestNeededPermissions();
                return;
            }
            if (isSpeaking && tts != null) {
                tts.stop();
                isSpeaking = false;
            }
            directCommandMode = true;
            setStatus("Listening... speak your command", "#00FFE0");
            restartListeningNow();
        });
        LinearLayout.LayoutParams orbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(215));
        root.addView(orbView, orbLp);

        statusText = new TextView(this);
        statusText.setText("Initializing systems...");
        statusText.setTextColor(Color.parseColor("#7FE9FF"));
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusText.setTypeface(Typeface.MONOSPACE);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, dp(4), 0, dp(10));
        root.addView(statusText);

        // Conversation panel
        chatScroll = new ScrollView(this);
        chatScroll.setBackground(panel("#081326", "#183B5E"));
        chatScroll.setPadding(dp(12), dp(10), dp(12), dp(10));

        chatLog = new TextView(this);
        chatLog.setTextColor(Color.parseColor("#D8EEFF"));
        chatLog.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        chatLog.setLineSpacing(dp(3), 1f);
        chatScroll.addView(chatLog);

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(chatScroll, scrollLp);

        // Input row
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, dp(10), 0, 0);

        inputBox = new EditText(this);
        inputBox.setHint("Type command or say Hey Haali...");
        inputBox.setHintTextColor(Color.parseColor("#5C7A99"));
        inputBox.setTextColor(Color.WHITE);
        inputBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        inputBox.setInputType(InputType.TYPE_CLASS_TEXT);
        inputBox.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputBox.setSingleLine(true);
        inputBox.setBackground(panel("#0B1B33", "#1F4F7A"));
        inputBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        inputBox.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitTypedCommand();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        inputLp.rightMargin = dp(8);
        inputRow.addView(inputBox, inputLp);

        Button sendBtn = makeChipButton("SEND", "#006B8F", "#54E6FF");
        sendBtn.setOnClickListener(v -> submitTypedCommand());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(46));
        inputRow.addView(sendBtn, sendLp);
        root.addView(inputRow);

        setContentView(root);
    }

    private void submitTypedCommand() {
        String text = inputBox.getText().toString().trim();
        if (text.isEmpty()) return;
        inputBox.setText("");
        handleCommand(text);
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                int res = tts.setLanguage(new Locale("en", "IN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
                tts.setSpeechRate(1.02f);
                tts.setPitch(1.0f);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String id) {
                        mainHandler.post(() -> {
                            isSpeaking = true;
                            orbView.setState(HaaliOrbView.STATE_SPEAKING);
                            setStatus("Speaking...", "#36F5B0");
                        });
                    }

                    @Override
                    public void onDone(String id) {
                        mainHandler.post(MainActivity.this::onSpeechFinished);
                    }

                    @Override
                    public void onError(String id) {
                        mainHandler.post(MainActivity.this::onSpeechFinished);
                    }
                });
                if (!greeted) {
                    greeted = true;
                    String user = memory.getString("user_name", "");
                    String greeting = user.isEmpty()
                            ? "Haali online. Say Hey Haali anytime, or tap the orb."
                            : "Welcome back, " + user + ". Haali is online and listening.";
                    speak(greeting);
                }
            } else {
                appendLog("HAALI", "Voice engine unavailable on this device.");
            }
        });
    }

    private void onSpeechFinished() {
        isSpeaking = false;
        if (directCommandMode && isResumed) {
            setStatus("Listening for command...", "#00FFE0");
            scheduleRestart(250);
        } else if (wakeMode && isResumed) {
            setStatus("Listening for 'Hey Haali'...", "#54E6FF");
            orbView.setState(HaaliOrbView.STATE_IDLE);
            scheduleRestart(450);
        } else {
            setStatus("Tap orb to speak", "#8FA5C4");
            orbView.setState(HaaliOrbView.STATE_IDLE);
        }
    }

    private void speak(String message) {
        appendLog("HAALI", message);
        if (!ttsReady || tts == null) {
            onSpeechFinished();
            return;
        }
        stopListening();
        isSpeaking = true;
        orbView.setState(HaaliOrbView.STATE_SPEAKING);

        Locale targetLocale = containsHindi(message) ? new Locale("hi", "IN") : new Locale("en", "IN");
        int res = tts.setLanguage(targetLocale);
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US);
        }
        String uid = "haali_" + (++utteranceCounter);
        tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, uid);
    }

    private void requestNeededPermissions() {
        List<String> needed = new ArrayList<>();
        if (!hasMicPermission()) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), REQ_PERMS);
        } else if (isResumed && wakeMode && !isSpeaking) {
            startListening();
        }
    }

    private boolean hasMicPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMS && hasMicPermission() && isResumed && wakeMode && !isSpeaking) {
            startListening();
        }
    }

    private void initRecognizerIfNeeded() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            setStatus("Speech service missing. Install Google app.", "#FF7E7E");
            return;
        }
        if (speechRecognizer != null) return;
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                isListening = true;
                orbView.setState(directCommandMode ? HaaliOrbView.STATE_LISTENING : HaaliOrbView.STATE_IDLE);
                setStatus(directCommandMode ? "Listening for command..." : "Listening for 'Hey Haali'...",
                        directCommandMode ? "#00FFE0" : "#54E6FF");
            }

            @Override
            public void onBeginningOfSpeech() {}

            @Override
            public void onRmsChanged(float rmsdB) {
                float norm = Math.max(0f, Math.min(1f, (rmsdB + 2f) / 12f));
                orbView.setAmplitude(norm);
            }

            @Override
            public void onBufferReceived(byte[] buffer) {}

            @Override
            public void onEndOfSpeech() {
                orbView.setAmplitude(0f);
            }

            @Override
            public void onError(int error) {
                isListening = false;
                orbView.setAmplitude(0f);
                if (!isResumed || isSpeaking) return;

                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    wakeMode = false;
                    setStatus("Allow microphone permission.", "#FF7E7E");
                    return;
                }
                if (directCommandMode && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    directCommandMode = false;
                }
                if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                    destroyRecognizer();
                    if (wakeMode) scheduleRestart(1200);
                    return;
                }
                if (wakeMode || directCommandMode) {
                    int delay = (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_AUDIO) ? 1500 : 500;
                    scheduleRestart(delay);
                } else {
                    orbView.setState(HaaliOrbView.STATE_IDLE);
                    setStatus("Tap orb to speak", "#8FA5C4");
                }
            }

            @Override
            public void onResults(Bundle results) {
                isListening = false;
                orbView.setAmplitude(0f);
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches == null || matches.isEmpty()) {
                    directCommandMode = false;
                    if (wakeMode && isResumed && !isSpeaking) scheduleRestart(500);
                    return;
                }
                String heard = matches.get(0).trim();
                onVoiceText(heard);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {}

            @Override
            public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void onVoiceText(String heard) {
        if (directCommandMode) {
            directCommandMode = false;
            handleCommand(heard);
            return;
        }
        String afterWake = extractAfterWakeWord(heard);
        if (afterWake != null) {
            if (afterWake.isEmpty()) {
                directCommandMode = true;
                speak(hindiMode ? "जी बोलिए, मैं सुन रही हूँ।" : "Yes, I am listening.");
            } else {
                handleCommand(afterWake);
            }
        } else if (wakeMode && isResumed && !isSpeaking) {
            scheduleRestart(400);
        }
    }

    private String extractAfterWakeWord(String text) {
        Matcher m = WAKE_PATTERN.matcher(text);
        if (m.find()) {
            return cleanLeadingPunctuation(text.substring(m.end()));
        }
        for (String hw : HINDI_WAKE_WORDS) {
            int idx = text.indexOf(hw);
            if (idx >= 0) {
                return cleanLeadingPunctuation(text.substring(idx + hw.length()));
            }
        }
        return null;
    }

    private String cleanLeadingPunctuation(String s) {
        return s.replaceAll("^[\\s,.:;!?-]+", "").trim();
    }

    private void startListening() {
        mainHandler.removeCallbacks(restartRunnable);
        if (!isResumed || isSpeaking || isListening || !hasMicPermission()) return;
        initRecognizerIfNeeded();
                if (speechRecognizer == null) return;
        if (!wakeMode && !directCommandMode) return;

        Intent intent = new Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        );

        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        );

        intent.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE,
            hindiMode ? "hi-IN" : "en-IN"
        );

        intent.putExtra(
            RecognizerIntent.EXTRA_MAX_RESULTS, 3
        );

        intent.putExtra(
            RecognizerIntent.EXTRA_PARTIAL_RESULTS, false
        );

        try {
            isListening = true;
            speechRecognizer.startListening(intent);
        } catch (Exception e) {
            destroyRecognizer();
            if (wakeMode && isResumed) {
                scheduleRestart(1000);
            }
        }
    }

    private void restartListeningNow() {
        stopListening();
        scheduleRestart(300);
    }

    private void scheduleRestart(long delayMs) {
        mainHandler.removeCallbacks(restartRunnable);
        mainHandler.postDelayed(
            restartRunnable, delayMs
        );
    }

    private void stopListening() {
        mainHandler.removeCallbacks(restartRunnable);

        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {}
        }

        isListening = false;

        if (orbView != null) {
            orbView.setAmplitude(0f);
        }
    }

    private void destroyRecognizer() {
        if (speechRecognizer != null) {
            try {
                speechRecognizer.destroy();
            } catch (Exception ignored) {}

            speechRecognizer = null;
        }

        isListening = false;
    }
        private void handleCommand(String raw) {

        appendLog("YOU", raw);

        String cmd = raw.toLowerCase(Locale.ROOT)
                .trim().replaceAll("[?!.]+$", "");

        if (cmd.equals("hello") ||
            cmd.equals("hi") ||
            cmd.equals("namaste") ||
            cmd.equals("नमस्ते")) {

            speak(hindiMode ?
                "नमस्ते, मैं आपकी क्या मदद कर सकती हूँ?" :
                "Hello! How can I help you?");

            return;
        }

        if (cmd.contains("who are you") ||
            cmd.contains("your name") ||
            cmd.contains("tum kaun ho") ||
            cmd.contains("तुम कौन हो")) {

            speak(hindiMode ?
                "मैं हाली हूँ, आपकी पर्सनल असिस्टेंट।" :
                "I am Haali, your personal assistant.");

            return;
        }

        if (cmd.contains("how are you") ||
            cmd.contains("kaisi ho")) {

            speak("All systems operational. Ready to assist you.");
            return;
        }

        if (cmd.equals("what is my name") ||
            cmd.equals("mera naam kya hai") ||
            cmd.equals("मेरा नाम क्या है")) {

            String name = memory.getString("user_name", "");

            speak(name.isEmpty() ?
                "You haven't told me your name yet." :
                "Your name is " + name);

            return;
        }

        if (cmd.startsWith("my name is ") ||
            cmd.startsWith("mera naam ")) {

            String name = raw.replaceFirst(
                "(?i)^(my name is|mera naam)\\s+", ""
            ).replaceFirst("(?i)\\s+hai$", "").trim();

            memory.edit()
                .putString("user_name", name)
                .apply();

            speak("Nice to meet you, " + name +
                ". I will remember your name.");

            return;
        }

        if (cmd.startsWith("remember ") ||
            cmd.startsWith("yaad rakho ")) {

            String note = raw.replaceFirst(
                "(?i)^(remember that|remember|yaad rakho)\\s+",
                ""
            );

            memory.edit()
                .putString("note_" +
                System.currentTimeMillis(), note)
                .apply();

            speak("I will remember that.");
            return;
        }

        if (cmd.contains("show memory") ||
            cmd.contains("what do you remember")) {

            StringBuilder notes = new StringBuilder();

            for (Map.Entry<String, ?> entry :
                    memory.getAll().entrySet()) {

                notes.append(entry.getValue())
                     .append(". ");
            }

            speak(notes.length() == 0 ?
                "My memory is empty." :
                "Here is what I remember. " + notes);

            return;
        }

        if (cmd.contains("timer") ||
            cmd.contains("टाइमर")) {

            if (trySetTimer(cmd)) return;
        }

        if (cmd.contains("alarm") ||
            cmd.contains("अलार्म")) {

            if (trySetAlarm(cmd)) return;
        }

        if (cmd.contains("time") ||
            cmd.contains("samay") ||
            cmd.contains("kitne baje") ||
            cmd.contains("समय") ||
            cmd.contains("टाइम")) {

            String time = new SimpleDateFormat(
                "hh:mm a", Locale.US
            ).format(new Date());

            speak(hindiMode ?
                "अभी समय " + time + " है।" :
                "The time is " + time);

            return;
        }

                if (cmd.contains("date") ||
            cmd.contains("tarikh") ||
            cmd.contains("तारीख")) {

            String date = new SimpleDateFormat(
                "EEEE, d MMMM yyyy",
                Locale.US
            ).format(new Date());

            speak(hindiMode ?
                "आज " + date + " है।" :
                "Today is " + date);

            return;
        }

        if (cmd.contains("battery") ||
            cmd.contains("बैटरी")) {

            BatteryManager bm =
                (BatteryManager) getSystemService(
                    Context.BATTERY_SERVICE);

            if (bm == null) {
                speak("Battery unavailable.");
                return;
            }

            int level = bm.getIntProperty(
                BatteryManager.BATTERY_PROPERTY_CAPACITY);

            speak(hindiMode ?
                "बैटरी " + level + " प्रतिशत है।" :
                "Battery is at " + level + " percent.");

            return;
        }

        if (cmd.contains("flashlight") ||
            cmd.contains("torch") ||
            cmd.contains("टॉर्च")) {

            boolean off = cmd.contains("off") ||
                cmd.contains("band") ||
                cmd.contains("बंद");

            setTorch(!off);
            return;
        }

        if (cmd.equals("stop listening") ||
            cmd.equals("go to sleep") ||
            cmd.equals("so jao")) {

            wakeMode = false;
            directCommandMode = false;
            wakeBtn.setText("WAKE: OFF");
            stopListening();
            speak("Standby mode activated.");
            return;
        }

        handleMoreCommands(raw, cmd);
        }
        who are you
gpt-6.3-astra-medium
I'll generate it again in smaller parts to prevent copying errors. 😊

STEP 18 — Part 3A
Press Enter after the last } and paste this:

Java

    private int dp(int value) {
        return Math.round(value *
            getResources().getDisplayMetrics().density);
    }

    private void setStatus(String text, String color) {
        statusText.setText(text);
        statusText.setTextColor(Color.parseColor(color));
    }

    private void appendLog(String who, String text) {
        chatLog.append(who + ": " + text + "\n\n");
        chatScroll.post(() ->
            chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private boolean containsHindi(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0900' && c <= '\u097F') {
                return true;
            }
        }
        return false;
    }

    private GradientDrawable pill(String bg, String border) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(18));
        gd.setColor(Color.parseColor(bg));
        gd.setStroke(dp(1), Color.parseColor(border));
        return gd;
    }

    private GradientDrawable panel(String bg, String border) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(14));
        gd.setColor(Color.parseColor(bg));
        gd.setStroke(dp(1), Color.parseColor(border));
        return gd;
    }
### STEP 19 — Part 3B

Press Enter after last `}` and paste:

```java
    private Button makeChipButton(String text, String bg, String stroke) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setBackground(pill(bg, stroke));
        b.setPadding(dp(12), 0, dp(12), 0);
        return b;
    }

    private String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s.replace(" ", "+");
        }
    }

    private boolean matchesAny(String text, String... opts) {
        for (String o : opts) {
            if (text.equals(o)) return true;
        }
        return false;
    }
    private void handleMoreCommands(String raw, String cmd) {
        if (cmd.startsWith("play ")) {
            String q = raw.replaceFirst(
                "(?i)^play\\s+", "").trim();
            if (!q.isEmpty()) {
                openUrl("https://www.youtube.com/results?search_query=" + encode(q));
                speak("Searching YouTube for " + q);
                return;
            }
        }
        if (cmd.startsWith("search ") || cmd.startsWith("google ")) {
            String q = raw.replaceFirst(
                "(?i)^(search for|search|google)\\s+", "").trim();
            if (!q.isEmpty()) {
                openUrl("https://www.google.com/search?q=" + encode(q));
                speak("Searching Google for " + q);
                return;
            }
        }
        if (cmd.startsWith("call ") || cmd.startsWith("dial ")) {
            String num = cmd.replaceAll("[^0-9+]", "");
            if (num.length() >= 3) {
                try {
                    startActivity(new Intent(
                        Intent.ACTION_DIAL,
                        Uri.parse("tel:" + num)));
                    speak("Opening dialer for " + num);
                } catch (Exception e) {
                    speak("Unable to open dialer.");
                }
                return;
            }
        }
        handleSystemCommands(raw, cmd);
    }
    private void openUrl(String url) {
        try {
            startActivity(new Intent(
                Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            speak("Unable to open browser.");
        }
    }

    private void handleSystemCommands(String raw, String cmd) {
        try {
            if (cmd.contains("camera") ||
                cmd.contains("कैमरा")) {
                startActivity(new Intent(
                    MediaStore.ACTION_IMAGE_CAPTURE));
                return;
            }

            if (cmd.contains("wifi") ||
                cmd.contains("wi-fi")) {
                startActivity(new Intent(
                    Settings.ACTION_WIFI_SETTINGS));
                return;
            }

            if (cmd.contains("bluetooth")) {
                startActivity(new Intent(
                    Settings.ACTION_BLUETOOTH_SETTINGS));
                return;
            }

            if (cmd.contains("settings")) {
                startActivity(new Intent(
                    Settings.ACTION_SETTINGS));
                return;
            }

            if (cmd.startsWith("open ") ||
                cmd.endsWith(" kholo")) {

                String app = cmd.replaceFirst(
                    "^open ", "").replaceFirst(
                    " kholo$", "").trim();

                launchAppByName(app);
                return;
            }

            askWikipedia(raw);

        } catch (Exception e) {
            speak("Unable to perform this action.");
        }
    }
    private void launchAppByName(String name) {
        if (name.isEmpty()) {
            speak("Which app should I open?");
            return;
        }

        PackageManager pm = getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);

        for (ResolveInfo app :
                pm.queryIntentActivities(intent, 0)) {

            String label = app.loadLabel(pm)
                .toString().toLowerCase(Locale.ROOT);

            if (label.equals(name)) {
                Intent launch = pm.getLaunchIntentForPackage(
                    app.activityInfo.packageName);

                if (launch != null) {
                    startActivity(launch);
                    speak("Opening " + name);
                    return;
                }
            }
        }

        speak("I couldn't find " + name);
    }

    private void setTorch(boolean on) {
        if (checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {

            requestPermissions(new String[]{
                Manifest.permission.CAMERA}, 102);

            speak("Allow camera permission, then try again.");
            return;
        }

        try {
            CameraManager cm = (CameraManager)
                getSystemService(Context.CAMERA_SERVICE);

            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics info =
                    cm.getCameraCharacteristics(id);

                if (Boolean.TRUE.equals(info.get(
                    CameraCharacteristics.FLASH_INFO_AVAILABLE))
                    && Integer.valueOf(
                    CameraCharacteristics.LENS_FACING_BACK)
                    .equals(info.get(
                    CameraCharacteristics.LENS_FACING))) {

                    cm.setTorchMode(id, on);
                    speak(on ? "Flashlight on" :
                               "Flashlight off");
                    return;
                }
            }

            speak("Flashlight unavailable.");

        } catch (Exception e) {
            speak("Unable to control flashlight.");
        }
    }
    private boolean trySetAlarm(String cmd) {
        Matcher m = Pattern.compile(
            "(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?"
        ).matcher(cmd);

        if (!m.find()) {
            speak("Please specify the alarm time.");
            return true;
        }

        try {
            int hour = Integer.parseInt(m.group(1));
            int min = m.group(2) == null ?
                0 : Integer.parseInt(m.group(2));

            String period = m.group(3);

            if (period != null && (hour < 1 || hour > 12)) {
                speak("Invalid alarm time.");
                return true;
            }

            if ("pm".equals(period) && hour < 12)
                hour += 12;

            if ("am".equals(period) && hour == 12)
                hour = 0;

            if (hour > 23 || min > 59) {
                speak("Invalid alarm time.");
                return true;
            }

            Intent i = new Intent(
                AlarmClock.ACTION_SET_ALARM);

            i.putExtra(AlarmClock.EXTRA_HOUR, hour);
            i.putExtra(AlarmClock.EXTRA_MINUTES, min);
            i.putExtra(AlarmClock.EXTRA_MESSAGE, "HAALI");
            i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);

            startActivity(i);
            speak("Opening alarm settings.");

        } catch (Exception e) {
            speak("Unable to set alarm.");
        }

        return true;
    }

    private boolean trySetTimer(String cmd) {
        Matcher m = Pattern.compile(
            "(\\d+)\\s*(second|minute|hour|sec|min|hr)"
        ).matcher(cmd);

        if (!m.find()) {
            speak("Please specify the timer duration.");
            return true;
        }

        try {
            int value = Integer.parseInt(m.group(1));
            String unit = m.group(2);

            long seconds = unit.startsWith("h")
                ? value * 3600L :
                unit.startsWith("m")
                ? value * 60L : value;

            if (seconds < 1 || seconds > 86400) {
                speak("Please choose up to 24 hours.");
                return true;
            }

            Intent i = new Intent(
                AlarmClock.ACTION_SET_TIMER);

            i.putExtra(AlarmClock.EXTRA_LENGTH,
                (int) seconds);

            i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);

            startActivity(i);
            speak("Opening timer settings.");

        } catch (Exception e) {
            speak("Unable to set timer.");
        }

        return true;
    }
    private void askWikipedia(String question) {

        setStatus("Thinking...", "#B980FF");

        String topic = question.replaceFirst(
            "(?i)^(what is|who is|explain|tell me about)\\s+",
            "").replace("?", "").trim();

        String lang = containsHindi(question)
            || hindiMode ? "hi" : "en";

        executor.execute(() -> {

            String answer = "I couldn't find an answer.";
            HttpURLConnection conn = null;

            try {
                String address = "https://" + lang +
                    ".wikipedia.org/w/api.php" +
                    "?action=query&format=json" +
                    "&prop=extracts&exintro=1" +
                    "&explaintext=1&exsentences=3" +
                    "&redirects=1&titles=" + encode(topic);

                URL url = new URL(address);

                conn = (HttpURLConnection)
                    url.openConnection();

                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);

                conn.setRequestProperty(
                    "User-Agent", "HAALI-Assistant/1.0 (Android)");

                StringBuilder data = new StringBuilder();

                try (BufferedReader reader =
                    new BufferedReader(
                    new InputStreamReader(
                    conn.getInputStream(), "UTF-8"))) {

                    String line;

                    while ((line = reader.readLine()) != null) {
                        data.append(line);
                    }
                }

                JSONObject pages = new JSONObject(
                    data.toString())
                    .getJSONObject("query")
                    .getJSONObject("pages");

                String key = pages.keys().next();

                String result = pages.getJSONObject(key)
                    .optString("extract", "");

                if (!result.isEmpty()) {
                    answer = result;
                }

            } catch (Exception e) {
                answer = "Knowledge service unavailable.";
            } finally {
                if (conn != null) conn.disconnect();
            }

            final String reply = answer;

            mainHandler.post(() -> {
                if (!isDestroyed() && !isFinishing()) {
                    speak(reply);
                }
            });
        });
}
    private static class HaaliOrbView extends View {

        static final int STATE_IDLE = 0;
        static final int STATE_LISTENING = 1;
        static final int STATE_THINKING = 2;
        static final int STATE_SPEAKING = 3;

        private int state = STATE_IDLE;
        private float angle = 0f;
        private float amplitude = 0f;

        private final Paint paint =
            new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF ring = new RectF();
        private final ValueAnimator animator;

        HaaliOrbView(Context context) {
            super(context);

            animator = ValueAnimator.ofFloat(0f, 360f);
            animator.setDuration(5000);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(
                new LinearInterpolator());

            animator.addUpdateListener(a -> {
                angle = (float) a.getAnimatedValue();
                invalidate();
            });

            animator.start();
        }

        void setState(int s) {
            state = s;
            invalidate();
        }

        void setAmplitude(float a) {
            amplitude = a;
        }

        void stop() {
            animator.cancel();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float x = getWidth() / 2f;
            float y = getHeight() / 2f;

            float pulse = (float) Math.sin(
                Math.toRadians(angle * 3));

            float r = Math.min(getWidth(), getHeight())
                * (0.28f + pulse * 0.015f
                + amplitude * 0.05f);

            int color = Color.parseColor("#00CCFF");

            if (state == STATE_LISTENING)
                color = Color.parseColor("#00FFE5");

            if (state == STATE_SPEAKING)
                color = Color.parseColor("#00FF99");

            if (state == STATE_THINKING)
                color = Color.parseColor("#B266FF");

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);

            for (int i = 10; i > 0; i--) {
                paint.setAlpha(8);
                canvas.drawCircle(x, y,
                    r * (1 + i * 0.04f), paint);
            }

            paint.setAlpha(255);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5f);

            for (int j = 0; j < 3; j++) {
                float radius = r * (0.8f + j * 0.22f);

                ring.set(x - radius, y - radius,
                    x + radius, y + radius);

                canvas.save();

                canvas.rotate(
                    j % 2 == 0 ? angle : -angle,
                    x, y);

                for (int i = 0; i < 8; i++) {
                    canvas.drawArc(ring,
                        i * 45f, 30f, false, paint);
                }

                canvas.restore();
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawCircle(x, y, r * 0.48f, paint);

            paint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, r * 0.18f, paint);
        }
    }
    @Override
    protected void onResume() {
        super.onResume();
        isResumed = true;

        if (wakeMode && hasMicPermission()
                && !isSpeaking) {
            scheduleRestart(500);
        }
    }

    @Override
    protected void onPause() {
        isResumed = false;
        stopListening();
        super.onPause();
    }

    @Override
    protected void onDestroy() {

        isResumed = false;

        mainHandler.removeCallbacksAndMessages(null);

        destroyRecognizer();

        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }

        if (orbView != null) {
            orbView.stop();
        }

        executor.shutdownNow();

        super.onDestroy();
    }
}
