package com.aireader.v1;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {
    private static final int OPEN_FILE = 41;
    private static final int MAX_TTS_CHUNK = 3600;
    private static final int QUEUE_LOOKAHEAD = 12;

    private static final int BG = Color.rgb(248, 250, 252);
    private static final int CARD = Color.WHITE;
    private static final int TEXT = Color.rgb(15, 23, 42);
    private static final int MUTED = Color.rgb(100, 116, 139);
    private static final int PRIMARY = Color.rgb(37, 99, 235);
    private static final int PRIMARY_SOFT = Color.rgb(219, 234, 254);
    private static final int BORDER = Color.rgb(226, 232, 240);

    private EditText input;
    private TextView status, speedLabel, fileLabel, progressLabel, timerLabel;
    private Button playPauseButton, timerButton;
    private Switch emotionSwitch, keepAwakeSwitch;
    private SeekBar speedSeek, progressSeek;

    private TextToSpeech tts;
    private SharedPreferences prefs;
    private final SpeechPlanner planner = new SpeechPlanner();
    private final ContextAnalyzer analyzer = new ContextAnalyzer();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean ttsReady = false;
    private boolean isReading = false;
    private boolean isPaused = false;
    private boolean userSeeking = false;
    private boolean suppressCallbacks = false;

    private String sourceText = "";
    private List<SpeechPlanner.Part> parts = new ArrayList<>();
    private int currentPartIndex = 0;
    private int currentCharOffset = 0;
    private int queuedThroughIndex = -1;
    private int generation = 0;
    private long lastProgressSaveAt = 0;
    private int lastSavedChar = -1;

    private float baseRate = .96f;
    private Voice selectedViVoice, selectedEnVoice;

    private Uri currentFileUri;
    private String currentFileName = "";
    private int loadedTextHash = 0;

    private Runnable sleepRunnable;
    private long sleepEndsAt = 0L;

    private static final class UtteranceMeta {
        final int generation, partIndex, baseOffset;
        UtteranceMeta(int generation, int partIndex, int baseOffset) {
            this.generation = generation; this.partIndex = partIndex; this.baseOffset = baseOffset;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("ai_reader_final", MODE_PRIVATE);
        PDFBoxResourceLoader.init(getApplicationContext());
        getWindow().setStatusBarColor(Color.rgb(15, 23, 42));
        getWindow().setNavigationBarColor(BG);
        setContentView(buildUi());
        restoreUiSettings();
        tts = new TextToSpeech(this, this);
        showLastDocumentHint();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(28));
        root.setBackgroundColor(BG);
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(com.aireader.v1.R.drawable.ic_ai_reader);
        header.addView(icon, new LinearLayout.LayoutParams(dp(58), dp(58)));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(12), 0, 0, 0);
        TextView title = text("AI Reader", 27, TEXT, true);
        TextView sub = text("Final • Việt + English • TXT / PDF", 14, MUTED, false);
        titleBox.addView(title); titleBox.addView(sub);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        LinearLayout fileCard = card();
        root.addView(fileCard, cardLp(dp(14)));
        TextView docTitle = section("Tài liệu"); fileCard.addView(docTitle);
        LinearLayout fileRow = horizontal();
        Button open = secondaryButton("📂 Mở file");
        Button recent = secondaryButton("🕘 Gần đây");
        Button restart = secondaryButton("↺ Từ đầu");
        fileRow.addView(open, weight()); fileRow.addView(recent, weight()); fileRow.addView(restart, weight());
        fileCard.addView(fileRow);
        fileLabel = text("Chưa mở file • có thể dán văn bản trực tiếp", 13, MUTED, false);
        fileLabel.setPadding(0, dp(10), 0, 0); fileCard.addView(fileLabel);
        open.setOnClickListener(v -> openFilePicker());
        recent.setOnClickListener(v -> showRecentDocuments());
        restart.setOnClickListener(v -> restartFromBeginning());

        LinearLayout textCard = card();
        root.addView(textCard, cardLp(dp(12)));
        input = new EditText(this);
        input.setHint("Dán văn bản hoặc mở TXT/PDF...");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setTextSize(17);
        input.setTextColor(TEXT);
        input.setHintTextColor(Color.rgb(148, 163, 184));
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(0, 0, 0, 0);
        input.setMinLines(11);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText("Tôi đang thử AI Reader Final. This English sentence should use an English voice. Sau dấu chấm, câu tiếng Việt tiếp theo phải được đọc liền mạch và tự nhiên.");
        textCard.addView(input, new LinearLayout.LayoutParams(-1, dp(270)));

        LinearLayout progressCard = card();
        root.addView(progressCard, cardLp(dp(12)));
        LinearLayout progressTop = horizontal();
        progressLabel = text("Tiến độ • 0%", 14, TEXT, true);
        TextView dragHint = text("Kéo để nhảy vị trí", 12, MUTED, false);
        progressTop.addView(progressLabel, new LinearLayout.LayoutParams(0, -2, 1));
        progressTop.addView(dragHint);
        progressCard.addView(progressTop);
        progressSeek = new SeekBar(this); progressSeek.setMax(1000); progressCard.addView(progressSeek);
        progressSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && sourceText.length() > 0) {
                    int pct = Math.round(progress / 10f);
                    progressLabel.setText("Đi tới • " + pct + "%");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { userSeeking = true; }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                userSeeking = false;
                seekToFraction(seekBar.getProgress() / 1000f);
            }
        });

        LinearLayout controls = horizontal(); controls.setPadding(0, dp(4), 0, 0);
        Button prev = secondaryButton("◀ Câu");
        playPauseButton = primaryButton("▶ Đọc");
        Button next = secondaryButton("Câu ▶");
        controls.addView(prev, weight()); controls.addView(playPauseButton, weight()); controls.addView(next, weight());
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        prev.setOnClickListener(v -> jumpSentence(false));
        next.setOnClickListener(v -> jumpSentence(true));
        playPauseButton.setOnClickListener(v -> toggleReadPause());

        LinearLayout settings = card();
        root.addView(settings, cardLp(dp(12)));
        settings.addView(section("Giọng đọc & tiện ích"));
        speedLabel = text("Tốc độ: 0.96×", 14, TEXT, false); settings.addView(speedLabel);
        speedSeek = new SeekBar(this); speedSeek.setMax(100); settings.addView(speedSeek);
        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                baseRate = .60f + p / 100f;
                speedLabel.setText(String.format(Locale.US, "Tốc độ: %.2f×", baseRate));
                if (fromUser) prefs.edit().putFloat("speed", baseRate).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        emotionSwitch = new Switch(this); emotionSwitch.setText("Tự động biểu cảm theo ngữ cảnh"); emotionSwitch.setTextColor(TEXT);
        emotionSwitch.setPadding(0, dp(6), 0, 0); settings.addView(emotionSwitch);
        emotionSwitch.setOnCheckedChangeListener((b, checked) -> { if (!suppressCallbacks) prefs.edit().putBoolean("emotion", checked).apply(); });

        keepAwakeSwitch = new Switch(this); keepAwakeSwitch.setText("Giữ màn hình sáng khi đang đọc"); keepAwakeSwitch.setTextColor(TEXT);
        settings.addView(keepAwakeSwitch);
        keepAwakeSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (!suppressCallbacks) prefs.edit().putBoolean("awake", checked).apply();
        });

        LinearLayout utilRow = horizontal(); utilRow.setPadding(0, dp(8), 0, 0);
        Button voices = secondaryButton("🎙 Giọng VI / EN");
        timerButton = secondaryButton("⏱ Hẹn giờ");
        utilRow.addView(voices, weight()); utilRow.addView(timerButton, weight()); settings.addView(utilRow);
        voices.setOnClickListener(v -> showVoiceMenu());
        timerButton.setOnClickListener(v -> showSleepTimer());
        timerLabel = text("Sleep timer: tắt", 12, MUTED, false); timerLabel.setPadding(0, dp(8), 0, 0); settings.addView(timerLabel);

        LinearLayout statusCard = card(); root.addView(statusCard, cardLp(dp(12)));
        status = text("Đang khởi tạo giọng đọc...", 14, TEXT, false); statusCard.addView(status);
        TextView note = text("PDF có lớp chữ sẽ đọc được. PDF scan chỉ có ảnh chưa hỗ trợ OCR. Tiến độ file được lưu tự động theo vị trí ký tự.", 12, MUTED, false);
        note.setPadding(0, dp(8), 0, 0); statusCard.addView(note);

        Button stop = secondaryButton("■ Dừng & lưu vị trí"); stop.setOnClickListener(v -> stopReading("Đã dừng • vị trí đã được ghi nhớ."));
        root.addView(stop, new LinearLayout.LayoutParams(-1, dp(48)));

        Button vieneuTest = secondaryButton("🧪 Thử nghiệm VieNeu AI");
        vieneuTest.setOnClickListener(v -> startActivity(new Intent(this, VieNeuProbeActivity.class)));
        LinearLayout.LayoutParams vieneuLp = new LinearLayout.LayoutParams(-1, dp(48));
        vieneuLp.topMargin = dp(10);
        root.addView(vieneuTest, vieneuLp);
        return scroll;
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(CARD); bg.setCornerRadius(dp(16)); bg.setStroke(dp(1), BORDER); box.setBackground(bg); return box;
    }
    private LinearLayout.LayoutParams cardLp(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(0, top, 0, 0); return p; }
    private LinearLayout horizontal() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL); return r; }
    private LinearLayout.LayoutParams weight() { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1); p.setMargins(dp(3), 0, dp(3), 0); return p; }
    private TextView section(String s) { TextView t = text(s, 15, TEXT, true); t.setPadding(0, 0, 0, dp(10)); return t; }
    private TextView text(String s, float sp, int color, boolean bold) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color); if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t; }
    private Button primaryButton(String s) { Button b = baseButton(s); b.setTextColor(Color.WHITE); GradientDrawable g = new GradientDrawable(); g.setColor(PRIMARY); g.setCornerRadius(dp(13)); b.setBackground(g); return b; }
    private Button secondaryButton(String s) { Button b = baseButton(s); b.setTextColor(TEXT); GradientDrawable g = new GradientDrawable(); g.setColor(PRIMARY_SOFT); g.setCornerRadius(dp(13)); b.setBackground(g); return b; }
    private Button baseButton(String s) { Button b = new Button(this); b.setText(s); b.setTextSize(13); b.setAllCaps(false); b.setPadding(dp(8), 0, dp(8), 0); b.setGravity(Gravity.CENTER); return b; }

    private void restoreUiSettings() {
        suppressCallbacks = true;
        baseRate = prefs.getFloat("speed", .96f);
        int speedProgress = Math.round((baseRate - .60f) * 100f);
        speedSeek.setProgress(Math.max(0, Math.min(100, speedProgress)));
        speedLabel.setText(String.format(Locale.US, "Tốc độ: %.2f×", baseRate));
        emotionSwitch.setChecked(prefs.getBoolean("emotion", true));
        keepAwakeSwitch.setChecked(prefs.getBoolean("awake", false));
        suppressCallbacks = false;
    }

    private void showLastDocumentHint() {
        String name = prefs.getString("recent_name_0", "");
        if (!name.isEmpty()) fileLabel.setText("Gần đây: " + name + " • bấm “Gần đây” để mở lại");
    }

    private void openFilePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/*", "application/pdf"});
        startActivityForResult(i, OPEN_FILE);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != OPEN_FILE || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try { getContentResolver().takePersistableUriPermission(uri, data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
        loadFile(uri, getDisplayName(uri));
    }

    private void loadFile(Uri uri, String knownName) {
        stopTtsOnly();
        currentFileUri = uri;
        currentFileName = knownName == null || knownName.isEmpty() ? getDisplayName(uri) : knownName;
        fileLabel.setText("Đang mở: " + currentFileName + "..."); status.setText("Đang xử lý tài liệu...");
        new Thread(() -> {
            try {
                String mime = getContentResolver().getType(uri);
                boolean pdf = "application/pdf".equals(mime) || currentFileName.toLowerCase(Locale.ROOT).endsWith(".pdf");
                String raw = pdf ? extractPdf(uri) : readTextFile(uri);
                String normalized = normalizeDocumentText(raw);
                runOnUiThread(() -> setLoadedDocument(normalized, uri, currentFileName, pdf));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Không mở được file: " + e.getClass().getSimpleName()));
            }
        }).start();
    }

    private void setLoadedDocument(String text, Uri uri, String name, boolean pdf) {
        if (text == null || text.trim().isEmpty()) {
            status.setText(pdf ? "PDF này không có lớp chữ để đọc (có thể là PDF scan)." : "Không tìm thấy văn bản trong file."); return;
        }
        sourceText = text;
        input.setText(text);
        loadedTextHash = text.hashCode();
        parts = planner.build(text, MAX_TTS_CHUNK);
        currentFileUri = uri; currentFileName = name;

        String key = docKey();
        int savedHash = prefs.getInt("hash_" + key, 0);
        int savedChar = savedHash == loadedTextHash ? prefs.getInt("char_" + key, 0) : 0;
        currentCharOffset = planner.snapToWordBoundary(text, Math.max(0, Math.min(text.length(), savedChar)));
        currentPartIndex = planner.findPartForOffset(parts, currentCharOffset);
        addRecent(uri, name);
        prefs.edit().putInt("hash_" + key, loadedTextHash).apply();
        fileLabel.setText((pdf ? "📕 " : "📄 ") + name + " • " + formatChars(text.length()));
        status.setText(currentCharOffset > 0 ? "Đã khôi phục vị trí đọc trước đó." : "Tài liệu đã sẵn sàng.");
        updateProgressUi();
    }

    private String readTextFile(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int n; while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            byte[] data = out.toByteArray();
            if (data.length >= 2 && data[0] == (byte)0xFF && data[1] == (byte)0xFE) return new String(data, 2, data.length - 2, Charset.forName("UTF-16LE"));
            if (data.length >= 2 && data[0] == (byte)0xFE && data[1] == (byte)0xFF) return new String(data, 2, data.length - 2, Charset.forName("UTF-16BE"));
            int off = data.length >= 3 && data[0] == (byte)0xEF && data[1] == (byte)0xBB && data[2] == (byte)0xBF ? 3 : 0;
            return new String(data, off, data.length - off, StandardCharsets.UTF_8);
        }
    }

    private String extractPdf(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri); PDDocument doc = PDDocument.load(in)) {
            PDFTextStripper stripper = new PDFTextStripper(); stripper.setSortByPosition(true); return stripper.getText(doc);
        }
    }

    private String normalizeDocumentText(String raw) {
        if (raw == null) return "";
        String s = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\u00AD", "");
        s = s.replaceAll("(?is)<script\\b[^>]*>.*?</script>|<style\\b[^>]*>.*?</style>", " ");
        s = s.replaceAll("(?s)<!--.*?-->", " ");
        s = s.replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>|</h[1-6]>", "\n");
        s = s.replaceAll("<[^>]+>", " ");
        s = s.replaceAll("([\\p{L}])-\\n([\\p{L}])", "$1$2");
        s = s.replaceAll("(?m)^\\s*(?:[-_*#=+|]{2,})\\s*$", " ");
        s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");
        s = s.replaceAll("(?m)^\\s*(?:[-+*•▪◦]|>)\\s+", "");
        s = s.replaceAll("(?i)\\b(?:https?://|ftp://|www\\.)\\S+|\\b[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}\\b", " ");
        s = s.replaceAll("(?i)\\b(?:[a-z0-9-]+\\.)+(?:com|net|org|vn|io|ai|app|info|biz|co|uk|us|me|tv|gg|edu|gov)(?:/\\S*)?\\b", " ");
        s = s.replaceAll("(?i)\\b(?:home|homepage|about us|contact us|privacy policy|terms of use|cookie policy|sign in|log in|subscribe|advertisement|related articles|read more|share this|follow us)\\b", " ");
        s = s.replaceAll("(?m)^\\s*(?:source|nguồn|website|trang chủ)\\s*:?\\s*$", " ");
        s = s.replaceAll("(?<!\\n)\\n(?!\\n)", " ");
        s = s.replaceAll("[ \\t]+", " ");
        s = s.replaceAll(" *\\n *", "\n").replaceAll("\\n{3,}", "\n\n");
        s = s.replaceAll("(?<![\\p{L}\\p{N}])[-+*#_=|~]{1,}(?![\\p{L}\\p{N}])", " ");
        s = s.replaceAll("[-_*~]{2,}", " ").replaceAll("[ \\t]{2,}", " ");
        return s.trim();
    }
    private String getDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) { int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) return c.getString(i); }
        } catch (Exception ignored) {}
        return "Tài liệu";
    }

    private void addRecent(Uri uri, String name) {
        String u = uri.toString();
        List<String> uris = new ArrayList<>(), names = new ArrayList<>();
        uris.add(u); names.add(name);
        for (int i = 0; i < 5; i++) {
            String oldU = prefs.getString("recent_uri_" + i, "");
            String oldN = prefs.getString("recent_name_" + i, "");
            if (!oldU.isEmpty() && !oldU.equals(u)) { uris.add(oldU); names.add(oldN); }
            if (uris.size() >= 5) break;
        }
        SharedPreferences.Editor e = prefs.edit();
        for (int i = 0; i < 5; i++) {
            if (i < uris.size()) { e.putString("recent_uri_" + i, uris.get(i)); e.putString("recent_name_" + i, names.get(i)); }
            else { e.remove("recent_uri_" + i); e.remove("recent_name_" + i); }
        }
        e.apply();
    }

    private void showRecentDocuments() {
        List<String> uris = new ArrayList<>(), names = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String u = prefs.getString("recent_uri_" + i, ""); String n = prefs.getString("recent_name_" + i, "");
            if (!u.isEmpty()) { uris.add(u); names.add(n.isEmpty() ? "Tài liệu" : n); }
        }
        if (uris.isEmpty()) { Toast.makeText(this, "Chưa có tài liệu gần đây", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this).setTitle("Tài liệu gần đây").setItems(names.toArray(new String[0]), (d, which) -> {
            try { loadFile(Uri.parse(uris.get(which)), names.get(which)); }
            catch (Exception e) { Toast.makeText(this, "Không còn quyền truy cập file này", Toast.LENGTH_SHORT).show(); }
        }).setNegativeButton("Đóng", null).show();
    }

    @Override public void onInit(int result) {
        if (result != TextToSpeech.SUCCESS) { status.setText("Không khởi tạo được TTS trên thiết bị."); return; }
        chooseBestVoices(); restoreSavedVoices(); applyVoice(false);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {
                UtteranceMeta m = parseMeta(id); if (!valid(m)) return;
                currentPartIndex = m.partIndex; currentCharOffset = m.baseOffset;
                runOnUiThread(() -> { updateProgressUi(); updateReadingStatus(); });
            }
            @Override public void onRangeStart(String id, int start, int end, int frame) {
                UtteranceMeta m = parseMeta(id); if (!valid(m)) return;
                currentPartIndex = m.partIndex;
                currentCharOffset = Math.min(parts.get(m.partIndex).endOffset, m.baseOffset + Math.max(0, start));
                saveProgressThrottled();
                runOnUiThread(() -> { updateProgressUi(); updateReadingStatus(); });
            }
            @Override public void onDone(String id) {
                UtteranceMeta m = parseMeta(id); if (!valid(m)) return;
                SpeechPlanner.Part p = parts.get(m.partIndex);
                currentCharOffset = p.endOffset; currentPartIndex = m.partIndex;
                saveProgress(true);
                runOnUiThread(() -> {
                    updateProgressUi();
                    if (!isReading || isPaused) return;
                    if (m.partIndex >= parts.size() - 1) { finishReading(); return; }
                    if (m.partIndex >= queuedThroughIndex) {
                        currentPartIndex = m.partIndex + 1;
                        currentCharOffset = parts.get(currentPartIndex).startOffset;
                        queueBatchFromCurrent();
                    }
                });
            }
            @Override public void onError(String id) { runOnUiThread(() -> stopReading("TTS gặp lỗi khi đọc đoạn hiện tại.")); }
            @Override public void onStop(String id, boolean interrupted) {}
        });
        ttsReady = true; status.setText("Sẵn sàng • chế độ đọc liền mạch đã bật.");
    }

    private void chooseBestVoices() {
        Set<Voice> voices = tts.getVoices(); if (voices == null) return;
        int bestVi = Integer.MIN_VALUE, bestEn = Integer.MIN_VALUE;
        for (Voice v : voices) {
            Locale l = v.getLocale(); if (l == null) continue;
            int quality = v.getQuality() + (v.isNetworkConnectionRequired() ? 120 : 0);
            if ("vi".equals(l.getLanguage())) {
                int s = quality + ("VN".equalsIgnoreCase(l.getCountry()) ? 500 : 0);
                if (s > bestVi) { bestVi = s; selectedViVoice = v; }
            } else if ("en".equals(l.getLanguage())) {
                int s = quality + ("US".equalsIgnoreCase(l.getCountry()) ? 650 : ("GB".equalsIgnoreCase(l.getCountry()) ? 450 : 0));
                if (s > bestEn) { bestEn = s; selectedEnVoice = v; }
            }
        }
    }

    private void restoreSavedVoices() {
        Set<Voice> voices = tts.getVoices(); if (voices == null) return;
        String vi = prefs.getString("voice_vi", ""), en = prefs.getString("voice_en", "");
        for (Voice v : voices) { if (v.getName().equals(vi)) selectedViVoice = v; if (v.getName().equals(en)) selectedEnVoice = v; }
    }

    private void applyVoice(boolean english) {
        if (english) { if (selectedEnVoice != null) tts.setVoice(selectedEnVoice); else tts.setLanguage(Locale.US); }
        else { if (selectedViVoice != null) tts.setVoice(selectedViVoice); else tts.setLanguage(new Locale("vi", "VN")); }
    }

    private void toggleReadPause() {
        if (!ttsReady) { Toast.makeText(this, "TTS chưa sẵn sàng", Toast.LENGTH_SHORT).show(); return; }
        if (isReading && !isPaused) {
            isPaused = true; generation++; tts.stop(); saveProgress(true);
            playPauseButton.setText("▶ Tiếp tục"); status.setText("Đã tạm dừng • " + progressPercent() + "%"); return;
        }
        if (isPaused) {
            isPaused = false; isReading = true; playPauseButton.setText("⏸ Tạm dừng"); queueBatchFromCurrent(); return;
        }
        if (!prepareTextForReading()) return;
        isReading = true; isPaused = false; playPauseButton.setText("⏸ Tạm dừng"); queueBatchFromCurrent();
    }

    private boolean prepareTextForReading() {
        String rawText = input.getText().toString().trim();
        String text = normalizeDocumentText(rawText);
        if (text.isEmpty()) { Toast.makeText(this, "Không còn nội dung để đọc sau khi lọc ký tự và liên kết.", Toast.LENGTH_SHORT).show(); return false; }
        if (!text.equals(rawText)) { input.setText(text); Toast.makeText(this, "Đã lọc ký tự định dạng và liên kết web khỏi nội dung đọc.", Toast.LENGTH_SHORT).show(); }
        if (currentFileUri != null && text.hashCode() != loadedTextHash) {
            saveProgress(true); currentFileUri = null; currentFileName = ""; currentCharOffset = 0; fileLabel.setText("Văn bản đã chỉnh sửa • tách khỏi file gốc");
        }
        if (!text.equals(sourceText)) {
            sourceText = text; parts = planner.build(text, MAX_TTS_CHUNK); currentCharOffset = Math.min(currentCharOffset, text.length()); currentPartIndex = planner.findPartForOffset(parts, currentCharOffset);
        }
        return !parts.isEmpty();
    }

    private void queueBatchFromCurrent() {
        if (!isReading || isPaused || parts.isEmpty()) return;
        currentCharOffset = Math.max(0, Math.min(sourceText.length(), currentCharOffset));
        currentPartIndex = planner.findPartForOffset(parts, currentCharOffset);
        SpeechPlanner.Part firstPart = parts.get(currentPartIndex);
        boolean language = firstPart.english;

        generation++;
        int gen = generation;
        tts.stop();
        applyVoice(language);
        queuedThroughIndex = currentPartIndex;
        int added = 0;

        for (int i = currentPartIndex; i < parts.size() && added < QUEUE_LOOKAHEAD; i++) {
            SpeechPlanner.Part part = parts.get(i);
            if (part.english != language) break;
            int baseOffset = i == currentPartIndex ? Math.max(part.startOffset, currentCharOffset) : part.startOffset;
            int localStart = Math.max(0, Math.min(part.text.length(), baseOffset - part.startOffset));
            String speakText = part.text.substring(localStart).trim();
            if (speakText.isEmpty()) continue;
            EmotionProfile profile = analyzer.analyze(speakText, baseRate, emotionSwitch.isChecked());
            tts.setSpeechRate(profile.rate); tts.setPitch(profile.pitch);
            Bundle params = new Bundle(); params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, profile.volume);
            int mode = added == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
            String id = "u_" + gen + "_" + i + "_" + baseOffset + "_" + System.nanoTime();
            tts.speak(speakText, mode, params, id);
            queuedThroughIndex = i; added++;
        }
        updateReadingStatus();
    }

    private UtteranceMeta parseMeta(String id) {
        try {
            if (id == null || !id.startsWith("u_")) return null;
            String[] p = id.split("_");
            return new UtteranceMeta(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        } catch (Exception e) { return null; }
    }
    private boolean valid(UtteranceMeta m) { return m != null && m.generation == generation && m.partIndex >= 0 && m.partIndex < parts.size(); }

    private void finishReading() {
        isReading = false; isPaused = false; playPauseButton.setText("▶ Đọc lại");
        currentCharOffset = sourceText.length(); saveProgress(true); updateProgressUi(); status.setText("Đã đọc xong • 100%.");
    }

    private void stopTtsOnly() {
        generation++; if (tts != null) tts.stop(); isReading = false; isPaused = false; if (playPauseButton != null) playPauseButton.setText("▶ Đọc"); saveProgress(true);
    }
    private void stopReading(String message) { stopTtsOnly(); if (status != null) status.setText(message); }

    private void seekToFraction(float fraction) {
        if (sourceText.isEmpty()) sourceText = input.getText().toString();
        if (sourceText.isEmpty()) return;
        boolean continueReading = isReading && !isPaused;
        generation++; if (tts != null) tts.stop();
        int target = planner.snapToWordBoundary(sourceText, Math.round(sourceText.length() * Math.max(0f, Math.min(1f, fraction))));
        currentCharOffset = target;
        if (parts.isEmpty()) parts = planner.build(sourceText, MAX_TTS_CHUNK);
        currentPartIndex = planner.findPartForOffset(parts, target); saveProgress(true); updateProgressUi();
        if (continueReading) queueBatchFromCurrent(); else status.setText("Đã chuyển tới " + progressPercent() + "%.");
    }

    private void jumpSentence(boolean forward) {
        if (!prepareTextForReading()) return;
        boolean continueReading = isReading && !isPaused;
        generation++; if (tts != null) tts.stop();
        int pos = currentCharOffset;
        if (forward) {
            int found = -1; for (int i = Math.min(sourceText.length() - 1, pos + 1); i < sourceText.length(); i++) { char c = sourceText.charAt(i); if (c == '.' || c == '!' || c == '?' || c == '…' || c == '\n') { found = i + 1; break; } }
            pos = found < 0 ? sourceText.length() : found;
        } else {
            int first = -1, second = -1;
            for (int i = Math.max(0, pos - 2); i >= 0; i--) { char c = sourceText.charAt(i); if (c == '.' || c == '!' || c == '?' || c == '…' || c == '\n') { if (first < 0) first = i; else { second = i; break; } } }
            pos = second >= 0 ? second + 1 : 0;
        }
        currentCharOffset = planner.snapToWordBoundary(sourceText, pos); currentPartIndex = planner.findPartForOffset(parts, currentCharOffset); saveProgress(true); updateProgressUi();
        if (continueReading) queueBatchFromCurrent(); else status.setText("Đã nhảy tới câu " + (forward ? "sau" : "trước") + ".");
    }

    private void restartFromBeginning() {
        generation++; if (tts != null) tts.stop(); isReading = false; isPaused = false; currentCharOffset = 0; currentPartIndex = 0; saveProgress(true); updateProgressUi(); playPauseButton.setText("▶ Đọc"); status.setText("Đã đưa vị trí về đầu tài liệu.");
    }

    private void updateProgressUi() {
        if (sourceText == null || sourceText.isEmpty()) { if (!userSeeking) progressSeek.setProgress(0); progressLabel.setText("Tiến độ • 0%"); return; }
        int pct = progressPercent();
        if (!userSeeking) progressSeek.setProgress(Math.max(0, Math.min(1000, Math.round(currentCharOffset * 1000f / sourceText.length()))));
        progressLabel.setText("Tiến độ • " + pct + "% • " + formatChars(currentCharOffset) + " / " + formatChars(sourceText.length()));
    }
    private int progressPercent() { return sourceText == null || sourceText.isEmpty() ? 0 : Math.max(0, Math.min(100, Math.round(currentCharOffset * 100f / sourceText.length()))); }

    private void updateReadingStatus() {
        if (parts.isEmpty() || currentPartIndex >= parts.size()) return;
        SpeechPlanner.Part p = parts.get(currentPartIndex);
        EmotionProfile e = analyzer.analyze(p.text, baseRate, emotionSwitch.isChecked());
        status.setText("Đang đọc • " + (p.english ? "English" : "Tiếng Việt") + " • " + e.label + " • " + progressPercent() + "%");
    }

    private String docKey() { return currentFileUri == null ? "" : Integer.toHexString(currentFileUri.toString().hashCode()); }
    private void saveProgressThrottled() {
        long now = SystemClock.elapsedRealtime();
        if (Math.abs(currentCharOffset - lastSavedChar) >= 120 || now - lastProgressSaveAt >= 1500) saveProgress(false);
    }
    private void saveProgress(boolean force) {
        if (currentFileUri == null || sourceText == null || sourceText.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && Math.abs(currentCharOffset - lastSavedChar) < 80 && now - lastProgressSaveAt < 1200) return;
        String k = docKey(); prefs.edit().putInt("char_" + k, currentCharOffset).putInt("hash_" + k, sourceText.hashCode()).apply();
        lastSavedChar = currentCharOffset; lastProgressSaveAt = now;
    }

    private void showVoiceMenu() {
        if (!ttsReady) return;
        String viName = selectedViVoice == null ? "mặc định" : selectedViVoice.getName();
        String enName = selectedEnVoice == null ? "mặc định" : selectedEnVoice.getName();
        String[] options = {"Tiếng Việt • " + viName, "English • " + enName, "Tự chọn giọng tốt nhất"};
        new AlertDialog.Builder(this).setTitle("Giọng đọc").setItems(options, (d, which) -> {
            if (which == 0) chooseVoiceForLanguage(false); else if (which == 1) chooseVoiceForLanguage(true); else { chooseBestVoices(); prefs.edit().remove("voice_vi").remove("voice_en").apply(); status.setText("Đã dùng lại giọng tốt nhất tự động."); }
        }).setNegativeButton("Đóng", null).show();
    }

    private void chooseVoiceForLanguage(boolean english) {
        Set<Voice> all = tts.getVoices(); if (all == null) return;
        List<Voice> list = new ArrayList<>();
        for (Voice v : all) { Locale l = v.getLocale(); if (l != null && (english ? "en".equals(l.getLanguage()) : "vi".equals(l.getLanguage()))) list.add(v); }
        list.sort((a, b) -> { int q = Integer.compare(b.getQuality(), a.getQuality()); if (q != 0) return q; if (a.isNetworkConnectionRequired() != b.isNetworkConnectionRequired()) return a.isNetworkConnectionRequired() ? 1 : -1; return a.getName().compareTo(b.getName()); });
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) { Voice v = list.get(i); names[i] = v.getLocale().toLanguageTag() + " • " + v.getName() + (v.isNetworkConnectionRequired() ? " • online" : " • offline"); }
        new AlertDialog.Builder(this).setTitle(english ? "Chọn giọng English" : "Chọn giọng Tiếng Việt").setItems(names, (d, which) -> {
            Voice v = list.get(which); if (english) { selectedEnVoice = v; prefs.edit().putString("voice_en", v.getName()).apply(); } else { selectedViVoice = v; prefs.edit().putString("voice_vi", v.getName()).apply(); }
            status.setText("Đã chọn " + v.getLocale().toLanguageTag() + " • " + v.getName());
        }).setNegativeButton("Hủy", null).show();
    }

    private void showSleepTimer() {
        String[] items = {"Tắt hẹn giờ", "15 phút", "30 phút", "45 phút", "60 phút", "90 phút"};
        int[] mins = {0, 15, 30, 45, 60, 90};
        new AlertDialog.Builder(this).setTitle("Sleep timer").setItems(items, (d, which) -> setSleepTimer(mins[which])).setNegativeButton("Đóng", null).show();
    }

    private void setSleepTimer(int minutes) {
        if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        sleepEndsAt = 0;
        if (minutes <= 0) { timerLabel.setText("Sleep timer: tắt"); timerButton.setText("⏱ Hẹn giờ"); return; }
        sleepEndsAt = System.currentTimeMillis() + minutes * 60_000L;
        sleepRunnable = () -> { sleepEndsAt = 0; stopReading("Sleep timer đã dừng đọc • vị trí đã được lưu."); timerLabel.setText("Sleep timer: tắt"); timerButton.setText("⏱ Hẹn giờ"); };
        handler.postDelayed(sleepRunnable, minutes * 60_000L);
        timerLabel.setText("Sleep timer: " + minutes + " phút"); timerButton.setText("⏱ " + minutes + " phút");
    }

    private String formatChars(int n) { if (n >= 1_000_000) return String.format(Locale.US, "%.1fM ký tự", n / 1_000_000f); if (n >= 1000) return String.format(Locale.US, "%.1fk", n / 1000f); return n + " ký tự"; }
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }

    @Override protected void onPause() { saveProgress(true); super.onPause(); }
    @Override protected void onDestroy() {
        saveProgress(true); if (sleepRunnable != null) handler.removeCallbacks(sleepRunnable);
        if (tts != null) { generation++; tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
