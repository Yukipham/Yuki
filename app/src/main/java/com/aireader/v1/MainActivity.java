package com.aireader.v1;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.*;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private EditText input;
    private TextView status, speedLabel;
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
    private float baseRate = .95f;

    private Voice selectedViVoice;
    private Voice selectedEnVoice;

    private static final Set<String> EN_WORDS = new HashSet<>(Arrays.asList(
            "a","an","the","i","you","he","she","it","we","they","me","my","your","his","her","our","their",
            "is","am","are","was","were","be","been","being","do","does","did","have","has","had","can","could",
            "will","would","should","may","might","must","and","or","but","if","because","so","to","of","in","on",
            "at","for","from","with","without","this","that","these","those","what","why","when","where","who","how",
            "hello","hi","thanks","thank","please","sorry","yes","no","okay","ok","good","morning","night","love",
            "like","want","need","know","think","feel","go","come","see","look","say","said","tell","told","everything",
            "nothing","something","english","today","tomorrow","yesterday","home","school","work","friend","door","open","opened"
    ));

    private static final Set<String> VI_WORDS = new HashSet<>(Arrays.asList(
            "toi","ban","anh","chi","em","la","va","cua","co","khong","mot","nhung","nay","do","di","den","ve","cho",
            "voi","tai","sao","khi","neu","thi","rat","dang","da","se","muon","can","biet","thay","noi","nghe","hoc","lam"
    ));

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(buildUi());
        tts = new TextToSpeech(this, this);
    }

    private View buildUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setText("AI Reader V2");
        title.setTextSize(28);
        title.setTextColor(Color.BLACK);
        title.setTypeface(null, 1);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Việt + English tự động • nối câu mượt hơn");
        sub.setTextSize(15);
        sub.setPadding(0, dp(4), 0, dp(16));
        root.addView(sub);

        input = new EditText(this);
        input.setHint("Dán văn bản hoặc truyện vào đây...");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(12);
        input.setTextSize(17);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText("Hôm nay trời khá yên tĩnh. Tôi bước đến gần cánh cửa.\n\nShe opened the door and whispered, \"Hello, are you there?\" Everything is going to be okay.");
        root.addView(input, new LinearLayout.LayoutParams(-1, dp(300)));

        emotionSwitch = new Switch(this);
        emotionSwitch.setText("Tự động cảm xúc theo ngữ cảnh");
        emotionSwitch.setChecked(true);
        emotionSwitch.setPadding(0, dp(12), 0, dp(6));
        root.addView(emotionSwitch);

        speedLabel = new TextView(this);
        speedLabel.setText("Tốc độ nền: 0.95×");
        root.addView(speedLabel);

        speedSeek = new SeekBar(this);
        speedSeek.setMax(100);
        speedSeek.setProgress(45);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean f) {
                baseRate = .50f + p / 100f;
                speedLabel.setText(String.format(Locale.US, "Tốc độ nền: %.2f×", baseRate));
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        root.addView(speedSeek);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        playPauseButton = button("▶ Đọc");
        Button stop = button("■ Dừng");
        Button voice = button("🎙 Giọng");
        row.addView(playPauseButton, weight());
        row.addView(stop, weight());
        row.addView(voice, weight());
        root.addView(row);

        playPauseButton.setOnClickListener(v -> toggleReadPause());
        stop.setOnClickListener(v -> stopReading(true));
        voice.setOnClickListener(v -> chooseVoice());

        status = new TextView(this);
        status.setText("Đang khởi tạo giọng đọc...");
        status.setTextSize(15);
        status.setPadding(0, dp(18), 0, dp(8));
        root.addView(status);

        TextView note = new TextView(this);
        note.setText("V2 ưu tiên voice English chất lượng cao (en-US trước), tự chuyển ngôn ngữ theo từng câu và xếp sẵn câu kế tiếp để giảm khoảng ngưng sau dấu chấm.");
        note.setTextSize(13);
        note.setTextColor(Color.DKGRAY);
        root.addView(note);
        return scroll;
    }

    private Button button(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(2), 0, dp(2), 0);
        return p;
    }

    @Override
    public void onInit(int result) {
        if (result != TextToSpeech.SUCCESS) {
            status.setText("Không khởi tạo được TTS.");
            return;
        }

        chooseBestVoices();
        if (selectedViVoice != null) tts.setVoice(selectedViVoice);
        else tts.setLanguage(new Locale("vi", "VN"));

        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {
                int idx = parseIndex(id);
                if (idx >= 0) {
                    currentIndex = idx;
                    runOnUiThread(() -> updateReadingStatus(idx));
                }
            }

            @Override public void onError(String id) {
                runOnUiThread(() -> {
                    status.setText("Có lỗi khi đọc câu hiện tại.");
                    isReading = false;
                    isPaused = false;
                    playPauseButton.setText("▶ Đọc");
                });
            }

            @Override public void onDone(String id) {
                int idx = parseIndex(id);
                if (idx == sentences.size() - 1 && isReading && !isPaused) {
                    runOnUiThread(() -> {
                        isReading = false;
                        isPaused = false;
                        currentIndex = 0;
                        playPauseButton.setText("▶ Đọc");
                        status.setText("Đã đọc xong.");
                    });
                }
            }
        });

        ttsReady = true;
        status.setText("Sẵn sàng • tự động Việt / English");
    }

    private void chooseBestVoices() {
        Set<Voice> voices = tts.getVoices();
        if (voices == null) return;

        int bestVi = Integer.MIN_VALUE;
        int bestEn = Integer.MIN_VALUE;
        for (Voice v : voices) {
            Locale l = v.getLocale();
            if (l == null) continue;
            int score = v.getQuality();
            if (!v.isNetworkConnectionRequired()) score += 60;

            if ("vi".equals(l.getLanguage())) {
                int s = score + ("VN".equalsIgnoreCase(l.getCountry()) ? 300 : 0);
                if (s > bestVi) { bestVi = s; selectedViVoice = v; }
            }

            if ("en".equals(l.getLanguage())) {
                int s = score;
                if ("US".equalsIgnoreCase(l.getCountry())) s += 500;
                else if ("GB".equalsIgnoreCase(l.getCountry())) s += 350;
                if (s > bestEn) { bestEn = s; selectedEnVoice = v; }
            }
        }
    }

    private boolean containsVietnameseDiacritics(String s) {
        return s.toLowerCase(Locale.ROOT).matches(".*[ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ].*");
    }

    private boolean isMostlyEnglish(String sentence) {
        String lower = sentence.toLowerCase(Locale.ROOT);
        String cleaned = lower.replaceAll("[^a-z']+", " ").trim();
        if (cleaned.isEmpty()) return false;

        String[] words = cleaned.split("\\s+");
        int en = 0, vi = 0;
        for (String w : words) {
            if (EN_WORDS.contains(w)) en++;
            if (VI_WORDS.contains(w)) vi++;
        }

        if (containsVietnameseDiacritics(sentence) && en < 3) return false;
        if (words.length <= 3 && en >= 1 && vi == 0) return true;
        return en >= 2 && en > vi;
    }

    private void applyLanguage(String sentence) {
        if (isMostlyEnglish(sentence)) {
            if (selectedEnVoice != null) tts.setVoice(selectedEnVoice);
            else tts.setLanguage(Locale.US);
        } else {
            if (selectedViVoice != null) tts.setVoice(selectedViVoice);
            else tts.setLanguage(new Locale("vi", "VN"));
        }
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
            queueFromCurrentSentence();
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
        queueFromCurrentSentence();
    }

    private List<String> splitIntoSentences(String text) {
        List<String> out = new ArrayList<>();
        String[] parts = text.replace("\r", "").trim().split("(?<=[.!?…])\\s+|\\n+");
        for (String p : parts) {
            String s = p.trim();
            if (!s.isEmpty()) out.add(s);
        }
        if (out.isEmpty()) out.add(text.trim());
        return out;
    }

    private void queueFromCurrentSentence() {
        if (!isReading || isPaused || currentIndex >= sentences.size()) return;

        tts.stop();
        for (int i = currentIndex; i < sentences.size(); i++) {
            String sentence = sentences.get(i);
            applyLanguage(sentence);
            EmotionProfile profile = analyzer.analyze(sentence, baseRate, emotionSwitch.isChecked());
            tts.setSpeechRate(profile.rate);
            tts.setPitch(profile.pitch);

            Bundle params = new Bundle();
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, profile.volume);
            int queueMode = (i == currentIndex) ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
            tts.speak(sentence, queueMode, params, "s_" + i + "_" + System.nanoTime());
        }
    }

    private int parseIndex(String id) {
        try {
            if (id == null || !id.startsWith("s_")) return -1;
            int second = id.indexOf('_', 2);
            return Integer.parseInt(id.substring(2, second));
        } catch (Exception e) {
            return -1;
        }
    }

    private void updateReadingStatus(int idx) {
        if (idx < 0 || idx >= sentences.size()) return;
        String sentence = sentences.get(idx);
        EmotionProfile p = analyzer.analyze(sentence, baseRate, emotionSwitch.isChecked());
        String lang = isMostlyEnglish(sentence) ? "EN" : "VI";
        status.setText("Câu " + (idx + 1) + "/" + sentences.size() + " • " + lang + " • " + p.label);
    }

    private void stopReading(boolean reset) {
        if (tts != null) tts.stop();
        isReading = false;
        isPaused = false;
        if (reset) currentIndex = 0;
        playPauseButton.setText("▶ Đọc");
        status.setText("Đã dừng.");
    }

    private void chooseVoice() {
        if (!ttsReady) return;
        Set<Voice> all = tts.getVoices();
        if (all == null || all.isEmpty()) return;

        List<Voice> voices = new ArrayList<>();
        for (Voice v : all) {
            String lang = v.getLocale() == null ? "" : v.getLocale().getLanguage();
            if ("vi".equals(lang) || "en".equals(lang)) voices.add(v);
        }

        voices.sort((a, b) -> {
            int q = Integer.compare(b.getQuality(), a.getQuality());
            if (q != 0) return q;
            return a.getName().compareTo(b.getName());
        });

        int max = Math.min(voices.size(), 40);
        String[] names = new String[max];
        for (int i = 0; i < max; i++) {
            Voice v = voices.get(i);
            names[i] = v.getName() + " • " + v.getLocale().toLanguageTag() + (v.isNetworkConnectionRequired() ? " • online" : " • offline");
        }

        new AlertDialog.Builder(this)
                .setTitle("Chọn giọng Việt / English")
                .setItems(names, (d, which) -> {
                    Voice v = voices.get(which);
                    if ("en".equals(v.getLocale().getLanguage())) selectedEnVoice = v;
                    else if ("vi".equals(v.getLocale().getLanguage())) selectedViVoice = v;
                    tts.setVoice(v);
                    status.setText("Đã chọn: " + v.getName() + " • " + v.getLocale().toLanguageTag());
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + .5f);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
