package com.aireader.v1;

import java.text.Normalizer;
import java.util.Locale;

public class ContextAnalyzer {
    private static final String[] SUSPENSE = {
            "im lang", "lang le", "bong toi", "bi an", "bat ngo", "dot nhien", "khong mot tieng dong",
            "canh cua", "tieng dong", "hoi hop", "lo lang", "run ray", "so hai", "nguy hiem",
            "silence", "silent", "dark", "suddenly", "mysterious", "danger", "afraid"
    };

    private static final String[] SAD = {
            "buon", "co don", "nuoc mat", "roi xa", "chia tay", "tiec nuoi", "that vong", "met moi",
            "sad", "lonely", "tears", "goodbye", "regret", "disappointed"
    };

    private static final String[] JOY = {
            "vui", "hanh phuc", "mim cuoi", "bat cuoi", "hao huc", "tuyet voi", "yeu doi",
            "happy", "smile", "laugh", "excited", "wonderful"
    };

    private static final String[] INTENSE = {
            "chay", "nhanh", "dung lai", "mau len", "cuu", "het len", "no tung", "lao toi", "tan cong",
            "run", "hurry", "stop", "help", "shout", "explode", "attack"
    };

    private static String normalize(String input) {
        String n = Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "");
    }

    private static int countMatches(String text, String[] words) {
        int score = 0;
        for (String word : words) {
            if (text.contains(word)) score++;
        }
        return score;
    }

    public EmotionProfile analyze(String sentence, float baseRate, boolean autoEmotion) {
        if (!autoEmotion) {
            long pause = sentence.endsWith(".") ? 180 : 120;
            return new EmotionProfile(baseRate, 1.0f, 1.0f, pause, "Bình thường");
        }

        String n = normalize(sentence);
        int suspense = countMatches(n, SUSPENSE);
        int sad = countMatches(n, SAD);
        int joy = countMatches(n, JOY);
        int intense = countMatches(n, INTENSE);

        float rate = baseRate;
        float pitch = 1.0f;
        float volume = 1.0f;
        long pause = 170;
        String label = "Tự nhiên";

        if (sentence.contains("...") || sentence.contains("…")) {
            rate *= 0.84f;
            pitch *= 0.94f;
            pause += 330;
            label = "Ngập ngừng";
        }

        if (suspense > 0) {
            rate *= Math.max(0.72f, 0.88f - suspense * 0.035f);
            pitch *= 0.91f;
            volume *= 0.90f;
            pause += 220;
            label = "Căng thẳng / bí ẩn";
        }

        if (sad > suspense && sad >= joy) {
            rate *= 0.86f;
            pitch *= 0.90f;
            volume *= 0.93f;
            pause += 170;
            label = "Trầm / buồn";
        }

        if (joy > sad && joy > suspense) {
            rate *= 1.06f;
            pitch *= 1.06f;
            pause = Math.max(100, pause - 40);
            label = "Tươi / vui";
        }

        if (intense > 0) {
            rate *= Math.min(1.18f, 1.04f + intense * 0.035f);
            pitch *= 1.04f;
            volume = 1.0f;
            pause = Math.max(90, pause - 60);
            label = "Cao trào";
        }

        if (sentence.trim().endsWith("!")) {
            rate *= 1.05f;
            pitch *= 1.05f;
            pause += 40;
            if (intense == 0) label = "Nhấn mạnh";
        } else if (sentence.trim().endsWith("?")) {
            pitch *= 1.07f;
            pause += 90;
            label = "Câu hỏi";
        }

        int words = sentence.trim().isEmpty() ? 0 : sentence.trim().split("\\s+").length;
        if (words <= 4 && (sentence.endsWith(".") || sentence.endsWith("!"))) {
            pause += 90;
        }

        rate = clamp(rate, 0.55f, 1.45f);
        pitch = clamp(pitch, 0.75f, 1.30f);
        volume = clamp(volume, 0.70f, 1.0f);
        return new EmotionProfile(rate, pitch, volume, pause, label);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
