package com.aireader.v1;

import java.text.Normalizer;
import java.util.Locale;

/** Subtle context-aware prosody tuned for long TTS chunks. */
public class ContextAnalyzer {
    private static final String[] SUSPENSE = {
            "im lang","lang le","bong toi","bi an","bat ngo","dot nhien","khong mot tieng dong","hoi hop","lo lang","run ray","so hai","nguy hiem",
            "silence","silent","dark","suddenly","mysterious","danger","afraid","fear","shadow","whisper","crept","slowly"
    };
    private static final String[] SAD = {
            "buon","co don","nuoc mat","roi xa","chia tay","tiec nuoi","that vong","met moi","dau long","khoc",
            "sad","lonely","tears","goodbye","regret","disappointed","cry","cried","missed","heartbroken"
    };
    private static final String[] JOY = {
            "vui","hanh phuc","mim cuoi","bat cuoi","hao huc","tuyet voi","yeu doi","am ap",
            "happy","smile","smiled","laugh","laughed","excited","wonderful","great","joy","delighted"
    };
    private static final String[] INTENSE = {
            "chay","nhanh","dung lai","mau len","cuu","het len","no tung","lao toi","tan cong","giam manh",
            "run","hurry","stop","help","shout","shouted","explode","attack","fight","scream","screamed","quickly"
    };

    private static String normalize(String input) {
        String n = Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "");
    }

    private static int countMatches(String text, String[] words) {
        int score = 0;
        for (String word : words) {
            int from = 0;
            while ((from = text.indexOf(word, from)) >= 0) { score++; from += word.length(); }
        }
        return score;
    }

    public EmotionProfile analyze(String chunk, float baseRate, boolean autoEmotion) {
        if (!autoEmotion || chunk == null || chunk.isEmpty()) return new EmotionProfile(baseRate, 1f, 1f, 0, "Tự nhiên");

        String n = normalize(chunk);
        int suspense = countMatches(n, SUSPENSE);
        int sad = countMatches(n, SAD);
        int joy = countMatches(n, JOY);
        int intense = countMatches(n, INTENSE);
        int exclamations = countChar(chunk, '!');
        int questions = countChar(chunk, '?');
        int ellipsis = countEllipsis(chunk);
        int wordCount = Math.max(1, chunk.trim().split("\\s+").length);

        // Long chunks should receive subtler global changes than a single sentence.
        float lengthDamping = wordCount > 180 ? .55f : (wordCount > 90 ? .70f : .90f);
        float rate = baseRate;
        float pitch = 1f;
        float volume = 1f;
        String label = "Tự nhiên";

        float suspenseScore = suspense + ellipsis * .35f;
        float sadScore = sad;
        float joyScore = joy;
        float intenseScore = intense + exclamations * .35f;

        float max = Math.max(Math.max(suspenseScore, sadScore), Math.max(joyScore, intenseScore));
        if (max > 0f) {
            if (max == intenseScore) {
                rate *= 1f + .085f * lengthDamping;
                pitch *= 1f + .035f * lengthDamping;
                label = "Cao trào";
            } else if (max == suspenseScore) {
                rate *= 1f - .085f * lengthDamping;
                pitch *= 1f - .035f * lengthDamping;
                volume *= .97f;
                label = "Căng thẳng / bí ẩn";
            } else if (max == sadScore) {
                rate *= 1f - .075f * lengthDamping;
                pitch *= 1f - .040f * lengthDamping;
                volume *= .98f;
                label = "Trầm / buồn";
            } else {
                rate *= 1f + .050f * lengthDamping;
                pitch *= 1f + .035f * lengthDamping;
                label = "Tươi / vui";
            }
        }

        // Dialogue/question-heavy chunks get a tiny lift without cartoonish pitch changes.
        if (questions > 0 && questions >= exclamations) pitch *= 1.015f;
        if (ellipsis > 0 && suspenseScore >= joyScore) rate *= .985f;

        rate = clamp(rate, .68f, 1.42f);
        pitch = clamp(pitch, .88f, 1.14f);
        volume = clamp(volume, .86f, 1f);
        return new EmotionProfile(rate, pitch, volume, 0, label);
    }

    private static int countChar(String s, char c) { int n = 0; for (int i = 0; i < s.length(); i++) if (s.charAt(i) == c) n++; return n; }
    private static int countEllipsis(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '…') n++;
            else if (i + 2 < s.length() && s.charAt(i) == '.' && s.charAt(i + 1) == '.' && s.charAt(i + 2) == '.') { n++; i += 2; }
        }
        return n;
    }
    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
}
