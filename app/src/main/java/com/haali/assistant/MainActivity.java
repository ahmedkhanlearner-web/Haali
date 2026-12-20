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
        if (speechRecognizer == n
