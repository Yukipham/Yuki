package com.aireader.v1;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private EditText input;
    private TextView status;
    private TextView speedLabel;
    private Button playPauseButton;
    private Switch emotionSwitch;
    private SeekBar speedSeek;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean isReading = false;
    private boolean isPaused = false;
    private int currentIndex = 0;
    private List<String> sentences = new ArrayList<>();
    private final ContextAnalyzer analyzer = new ContextAnalyzer();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float baseRate = 0.95f;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        tts = new TextToSpeech(this, this);
    }

    private View buildUi() {
        int pad = dp(16);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("AI Reader V1");
        title.setTextSize(28);
        title.setTextColor(Color.BLACK);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Đọc văn bản có nhịp điệu theo ngữ cảnh • chạy offline");
        subtitle.setTextSize(15);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        root.addView(subtitle);

        input = new EditText(this);
        input.setHint("Dán văn bản hoặc truyện vào đây...");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(12);
        input.setTextSize(17);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText("Anh bước tới gần cánh cửa. Phía sau hoàn toàn im lặng... Không có một tiếng động nào. Rồi đột nhiên, cánh cửa bật tung! Anh hét lên: Dừng lại! Nhưng mọi thứ lại im lặng. Sau cùng, anh mỉm cười vì nhận ra đó chỉ là một cơn gió.");
        root.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300)));

        emotionSwitch = new Switch(this);
        emotionSwitch.setText("Tự động cảm xúc theo ngữ cảnh");
        emotionSwitch.setChecked(true);
        emotionSwitch.setPadding(0, dp(12), 0, dp(6));
        root.addView(emotionSwitch);

        speedLabel = new TextView(this);
        speedLabel.setText("Tốc độ nền: 0.95×");
        speedLabel.setTextSize(15);
        root.addView(speedLabel);

        speedSeek = new SeekBar(this);
        speedSeek.setMax(100);
        speedSeek.setProgress(45);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                baseRate = 0.50f + progress / 100f;
                speedLabel.setText(String.format(Locale.US, "Tốc độ nền: %.2f×", baseRate));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        root.addView(speedSeek);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);

        playPauseButton = button("▶ Đọc");
        Button stopButton = button("■ Dừng");
        Button voiceButton = button("🎙 Giọng");

        row.addView(playPauseButton, weightParams());
        row.addView(stopButton, weightParams());
        row.addView(voiceButton, weightParams());
        root.addView(row);

        playPauseButton.setOnClickListener(v -> toggleReadPause());
        stopButton.setOnClickListener(v -> stopReading(true));
        voiceButton.setOnClickListener(v -> chooseVoice());

        status = new TextView(this);
        status.setText("Đang khởi tạo giọng đọc...");
        status.setTextSize(15);
        status.setPadding(0, dp(18), 0, dp(8));
        root.addView(status);

        TextView note = new TextView(this);
        note.setText("V1 dùng bộ phân tích ngữ cảnh cục bộ để thay đổi tốc độ, cao độ, âm lượng và khoảng nghỉ theo từng câu. Chất lượng giọng phụ thuộc engine TTS đang cài trên điện thoại.");
        note.setTextSize(13);
        note.setTextColor(Color.DKGRAY);
        root.addView(note);

        return scroll;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(dp(2), 0, dp(2), 0);
        return p;
    }

    @Override
    public void onInit(int result) {
        if (result != TextToSpeech.SUCCESS) {
            status.setText("Không khởi tạo được TTS. Hãy cài/bật công cụ chuyển văn bản thành giọng nói trên Android.");
            return;
        }

        Locale vi = new Locale("vi", "VN");
        int langResult = tts.setLanguage(vi);
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.getDefault());
            status.setText("Không tìm thấy giọng Việt; đang dùng ngôn ngữ mặc định của máy.");
        } else {
            status.setText("Sẵn sàng • tiếng Việt");
        }

        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) {}
            @Override public void onError(String utteranceId) {
                runOnUiThread(() -> {
                    status.setText("Có lỗi khi đọc câu hiện tại.");
                    isReading = false;
                    playPauseButton.setText("▶ Đọc");
                });
            }
            @Override public void onDone(String utteranceId) {
                runOnUiThread(() -> {
                    if (!isReading || isPaused) return;
                    currentIndex++;
                    if (currentIndex >= sentences.size()) {
                        isReading = false;
                        isPaused = false;
                        currentIndex = 0;
                        playPauseButton.setText("▶ Đọc");
                        status.setText("Đã đọc xong.");
                        return;
                    }
                    EmotionProfile next = analyzer.analyze(sentences.get(currentIndex), baseRate, emotionSwitch.isChecked());
                    handler.postDelayed(MainActivity.this::speakCurrentSentence, next.pauseMs);
                });
            }
        });
        ttsReady = true;
    }

    private void toggleReadPause() {
        if (!ttsReady) {
            Toast.makeText(this, "TTS chưa sẵn sàng", Toast.LENGTH_SHORT).show();
            return;
        }

        if (isReading && !isPaused) {
            isPaused = true;
            tts.stop();
            playPauseButton.setText("▶ Tiếp tục");
            status.setText("Đã tạm dừng ở câu " + (currentIndex + 1));
            return;
        }

        if (isPaused) {
            isPaused = false;
            isReading = true;
            playPauseButton.setText("⏸ Tạm dừng");
            speakCurrentSentence();
            return;
        }

        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, "Hãy nhập văn bản trước", Toast.LENGTH_SHORT).show();
            return;
        }

        sentences = splitIntoSentences(text);
        currentIndex = 0;
        isReading = true;
        isPaused = false;
        playPauseButton.setText("⏸ Tạm dừng");
        speakCurrentSentence();
    }

    private List<String> splitIntoSentences(String text) {
        List<String> out = new ArrayList<>();
        String cleaned = text.replace("\r", "").trim();
        String[] parts = cleaned.split("(?<=[.!?…])\\s+|\\n+");
        for (String part : parts) {
            String s = part.trim();
            if (!s.isEmpty()) out.add(s);
        }
        if (out.isEmpty()) out.add(cleaned);
        return out;
    }

    private void speakCurrentSentence() {
        if (!isReading || isPaused || currentIndex >= sentences.size()) return;

        String sentence = sentences.get(currentIndex);
        EmotionProfile profile = analyzer.analyze(sentence, baseRate, emotionSwitch.isChecked());
        tts.setSpeechRate(profile.rate);
        tts.setPitch(profile.pitch);

        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, profile.volume);
        String id = "sentence_" + currentIndex + "_" + System.nanoTime();

        status.setText("Câu " + (currentIndex + 1) + "/" + sentences.size()
                + " • " + profile.label
                + String.format(Locale.US, " • %.2f×", profile.rate));
        tts.speak(sentence, TextToSpeech.QUEUE_FLUSH, params, id);
    }

    private void stopReading(boolean reset) {
        handler.removeCallbacksAndMessages(null);
        if (tts != null) tts.stop();
        isReading = false;
        isPaused = false;
        if (reset) currentIndex = 0;
        playPauseButton.setText("▶ Đọc");
        status.setText("Đã dừng.");
    }

    private void chooseVoice() {
        if (!ttsReady) return;
        Set<android.speech.tts.Voice> all = tts.getVoices();
        if (all == null || all.isEmpty()) {
            Toast.makeText(this, "Không có danh sách giọng trên máy", Toast.LENGTH_SHORT).show();
            return;
        }

        List<android.speech.tts.Voice> voices = new ArrayList<>();
        for (android.speech.tts.Voice voice : all) {
            Locale l = voice.getLocale();
            if (l != null && "vi".equalsIgnoreCase(l.getLanguage())) voices.add(voice);
        }
        if (voices.isEmpty()) voices.addAll(all);
        voices.sort(Comparator.comparing(android.speech.tts.Voice::getName));

        int max = Math.min(voices.size(), 20);
        String[] names = new String[max];
        for (int i = 0; i < max; i++) {
            android.speech.tts.Voice v = voices.get(i);
            names[i] = v.getName() + " • " + v.getLocale().toLanguageTag();
        }

        new AlertDialog.Builder(this)
                .setTitle("Chọn giọng đọc")
                .setItems(names, (dialog, which) -> {
                    tts.setVoice(voices.get(which));
                    status.setText("Giọng: " + voices.get(which).getName());
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
