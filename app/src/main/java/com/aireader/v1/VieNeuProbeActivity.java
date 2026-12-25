package com.aireader.v1;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Experimental VieNeu v3 Turbo ONNX probe.
 * This first spike downloads the model artifacts and verifies that Android ONNX
 * Runtime can open each graph. It does not synthesize speech yet.
 */
public class VieNeuProbeActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView log;
    private ProgressBar progress;
    private Button runButton;
    private volatile boolean running = false;

    private static final class Asset {
        final String name;
        final String url;
        Asset(String name, String url) { this.name = name; this.url = url; }
    }

    private static final Asset[] ASSETS = new Asset[] {
        new Asset("vieneu_prefill.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_update/vieneu_prefill.onnx"),
        new Asset("vieneu_decode_step.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_update/vieneu_decode_step.onnx"),
        new Asset("vieneu_acoustic_cached.onnx",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_update/vieneu_acoustic_cached.onnx"),
        new Asset("vieneu_backbone_shared.data",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_update/vieneu_backbone_shared.data"),
        new Asset("vieneu_v3_heads.npz",
            "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/main/onnx_update/vieneu_v3_heads.npz"),
        new Asset("moss_audio_tokenizer_decode_full.onnx",
            "https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX/resolve/main/moss_audio_tokenizer_decode_full.onnx"),
        new Asset("moss_audio_tokenizer_decode_shared.data",
            "https://huggingface.co/OpenMOSS-Team/MOSS-Audio-Tokenizer-Nano-ONNX/resolve/main/moss_audio_tokenizer_decode_shared.data")
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF0F172A);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(24));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("VieNeu AI • Bản thử nghiệm");
        title.setTextSize(23);
        title.setTextColor(0xFF0F172A);
        title.setTypeface(null, 1);
        root.addView(title);

        TextView description = new TextView(this);
        description.setText("Bước 1: tải các graph ONNX và kiểm tra Android có mở được mô hình. Dung lượng tải lớn; nên dùng Wi-Fi và chừa ít nhất 700 MB bộ nhớ trống. Bản này chưa tạo giọng nói.");
        description.setTextSize(14);
        description.setTextColor(0xFF475569);
        description.setPadding(0, dp(10), 0, dp(14));
        root.addView(description);

        runButton = new Button(this);
        runButton.setText("Tải mô hình & kiểm tra ONNX");
        root.addView(runButton, new LinearLayout.LayoutParams(-1, dp(52)));
        runButton.setOnClickListener(v -> startProbe());

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(8));
        pp.topMargin = dp(12);
        root.addView(progress, pp);

        log = new TextView(this);
        log.setTextSize(13);
        log.setTextColor(0xFF1E293B);
        log.setTextIsSelectable(true);
        log.setPadding(0, dp(14), 0, 0);
        root.addView(log);
        append("Sẵn sàng. Mô hình chỉ tải một lần vào bộ nhớ riêng của AI Reader.");
    }

    private void startProbe() {
        if (running) return;
        running = true;
        runButton.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        progress.setProgress(0);
        log.setText("");
        worker.execute(() -> {
            try {
                File dir = new File(getFilesDir(), "vieneu_v3_turbo");
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("Không tạo được thư mục lưu mô hình.");
                long free = dir.getUsableSpace();
                if (free < 700L * 1024L * 1024L) {
                    throw new Exception("Bộ nhớ trống dưới 700 MB. Hãy giải phóng dung lượng rồi thử lại.");
                }
                for (int i = 0; i < ASSETS.length; i++) {
                    Asset asset = ASSETS[i];
                    File target = new File(dir, asset.name);
                    if (target.exists() && target.length() > 0) {
                        post("Đã có: " + asset.name + " (" + mb(target.length()) + " MB)");
                    } else {
                        post("Đang tải " + (i + 1) + "/" + ASSETS.length + ": " + asset.name);
                        download(asset, target, i);
                    }
                    final int pct = Math.round((i + 1) * 100f / ASSETS.length);
                    ui.post(() -> progress.setProgress(pct));
                }
                inspectGraphs(dir);
                post("HOÀN TẤT: Android ONNX Runtime đã mở được các graph. Đây mới là kiểm tra nạp mô hình, chưa phải tổng hợp tiếng nói.");
            } catch (Exception e) {
                post("LỖI: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            } finally {
                running = false;
                ui.post(() -> runButton.setEnabled(true));
            }
        });
    }

    private void download(Asset asset, File target, int index) throws Exception {
        File partial = new File(target.getAbsolutePath() + ".part");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(asset.url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(30000);
            c.setReadTimeout(120000);
            c.setRequestProperty("User-Agent", "AIReader-VieNeu-Android-Prototype");
            c.connect();
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " khi tải " + asset.name);
            long total = c.getContentLengthLong();
            long done = 0;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                byte[] buffer = new byte[1024 * 256];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    done += n;
                    if (total > 0) {
                        final int filePct = (int) Math.min(100, done * 100 / total);
                        ui.post(() -> progress.setProgress(Math.min(99, (index * 100 + filePct) / ASSETS.length)));
                    }
                }
                out.getFD().sync();
            }
            if (done == 0 || (total > 0 && done != total)) throw new Exception("File tải thiếu dữ liệu: " + asset.name);
            if (target.exists() && !target.delete()) throw new Exception("Không thay được file cũ: " + asset.name);
            if (!partial.renameTo(target)) throw new Exception("Không hoàn tất file tải: " + asset.name);
            post("Đã tải: " + asset.name + " (" + mb(done) + " MB)");
        } finally {
            if (c != null) c.disconnect();
            if (partial.exists()) partial.delete();
        }
    }

    private void inspectGraphs(File dir) throws Exception {
        post("Đang nạp ONNX Runtime Android...");
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        String[] graphs = {
            "vieneu_prefill.onnx",
            "vieneu_decode_step.onnx",
            "vieneu_acoustic_cached.onnx",
            "moss_audio_tokenizer_decode_full.onnx"
        };
        for (String graph : graphs) {
            File f = new File(dir, graph);
            post("Kiểm tra graph: " + graph);
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(2);
                try (OrtSession session = env.createSession(f.getAbsolutePath(), options)) {
                    StringBuilder line = new StringBuilder("OK • ").append(graph);
                    line.append("\n  Input: ").append(session.getInputInfo().keySet());
                    line.append("\n  Output: ").append(session.getOutputInfo().keySet());
                    post(line.toString());
                }
            }
        }
    }

    private void append(String s) {
        if (log != null) log.append(s + "\n");
    }
    private void post(String s) { ui.post(() -> append(s)); }
    private static String mb(long bytes) { return String.format(java.util.Locale.US, "%.1f", bytes / 1048576.0); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }
}
