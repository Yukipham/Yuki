package com.aireader.v1;

import java.text.Normalizer;
import java.util.Locale;

public class ContextAnalyzer {
    private static final String[] SUSPENSE = {"im lang","lang le","bong toi","bi an","bat ngo","dot nhien","khong mot tieng dong","canh cua","tieng dong","hoi hop","lo lang","run ray","so hai","nguy hiem","silence","silent","dark","suddenly","mysterious","danger","afraid"};
    private static final String[] SAD = {"buon","co don","nuoc mat","roi xa","chia tay","tiec nuoi","that vong","met moi","sad","lonely","tears","goodbye","regret","disappointed"};
    private static final String[] JOY = {"vui","hanh phuc","mim cuoi","bat cuoi","hao huc","tuyet voi","yeu doi","happy","smile","laugh","excited","wonderful"};
    private static final String[] INTENSE = {"chay","nhanh","dung lai","mau len","cuu","het len","no tung","lao toi","tan cong","run","hurry","stop","help","shout","explode","attack"};

    private static String normalize(String input) {
        String n = Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "");
    }

    private static int countMatches(String text, String[] words) {
        int s = 0;
        for (String w : words) if (text.contains(w)) s++;
        return s;
    }

    public EmotionProfile analyze(String sentence, float baseRate, boolean autoEmotion) {
        if (!autoEmotion) return new EmotionProfile(baseRate, 1f, 1f, 20, "Bình thường");

        String n = normalize(sentence);
        int suspense = countMatches(n, SUSPENSE);
        int sad = countMatches(n, SAD);
        int joy = countMatches(n, JOY);
        int intense = countMatches(n, INTENSE);

        float rate = baseRate, pitch = 1f, volume = 1f;
        long pause = 20;
        String label = "Tự nhiên";

        if (sentence.contains("...") || sentence.contains("…")) {
            rate *= .90f;
            pitch *= .96f;
            pause = 75;
            label = "Ngập ngừng";
        }
        if (suspense > 0) {
            rate *= Math.max(.78f, .92f - suspense * .025f);
            pitch *= .94f;
            volume *= .94f;
            pause = Math.max(pause, 50);
            label = "Căng thẳng / bí ẩn";
        }
        if (sad > suspense && sad >= joy) {
            rate *= .90f;
            pitch *= .93f;
            volume *= .96f;
            pause = Math.max(pause, 45);
            label = "Trầm / buồn";
        }
        if (joy > sad && joy > suspense) {
            rate *= 1.05f;
            pitch *= 1.05f;
            pause = 18;
            label = "Tươi / vui";
        }
        if (intense > 0) {
            rate *= Math.min(1.16f, 1.04f + intense * .03f);
            pitch *= 1.04f;
            volume = 1f;
            pause = 12;
            label = "Cao trào";
        }

        String t = sentence.trim();
        if (t.endsWith("!")) {
            rate *= 1.04f;
            pitch *= 1.04f;
            pause = Math.max(pause, 25);
            if (intense == 0) label = "Nhấn mạnh";
        } else if (t.endsWith("?")) {
            pitch *= 1.06f;
            pause = Math.max(pause, 30);
            label = "Câu hỏi";
        }

        rate = clamp(rate, .60f, 1.45f);
        pitch = clamp(pitch, .80f, 1.25f);
        volume = clamp(volume, .75f, 1f);
        return new EmotionProfile(rate, pitch, volume, pause, label);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
