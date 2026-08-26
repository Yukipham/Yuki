package com.aireader.v1;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds long, language-consistent TTS chunks. Punctuation stays inside a chunk,
 * so the TTS engine handles sentence pauses naturally instead of restarting after every sentence.
 */
public final class SpeechPlanner {
    public static final class Part {
        public final String text;
        public final boolean english;
        public final int startOffset;
        public final int endOffset;

        Part(String text, boolean english, int startOffset, int endOffset) {
            this.text = text;
            this.english = english;
            this.startOffset = startOffset;
            this.endOffset = endOffset;
        }
    }

    private static final Pattern TOKEN = Pattern.compile("\\S+");
    private static final int UNKNOWN = -1;
    private static final int VI = 0;
    private static final int EN = 1;

    private static final Set<String> AMBIGUOUS = new HashSet<>(Arrays.asList(
            "a","an","to","do","me","can","hi","no","so","in","on","at","or"
    ));

    private static final Set<String> EN_WORDS = new HashSet<>(Arrays.asList(
            "the","i","you","he","she","it","we","they","my","your","his","her","our","their",
            "is","am","are","was","were","be","been","being","does","did","have","has","had","could",
            "will","would","should","may","might","must","and","but","if","because","with","without","this",
            "that","these","those","what","why","when","where","who","how","hello","thanks","thank","please",
            "sorry","yes","okay","ok","good","morning","night","love","like","want","need","know","think","feel",
            "go","come","see","look","say","said","tell","told","everything","nothing","something","english","today",
            "tomorrow","yesterday","home","school","work","friend","door","open","opened","playing","play","game","games",
            "reader","file","pdf","book","chapter","read","reading","voice","beautiful","world","really","very","always",
            "never","maybe","people","person","time","day","way","back","right","left","here","there","now","then","still",
            "just","also","again","before","after","first","last","little","much","more","most","make","made","take","took",
            "give","gave","find","found","keep","kept","leave","left","start","started","stop","stopped","walk","walked",
            "run","ran","smile","smiled","laugh","laughed","whisper","whispered","ask","asked","answer","answered"
    ));

    private static final Set<String> VI_WORDS = new HashSet<>(Arrays.asList(
            "toi","ban","anh","chi","em","la","va","cua","co","khong","mot","nhung","nay","do","di","den","ve","cho",
            "voi","tai","sao","khi","neu","thi","rat","dang","da","se","muon","can","biet","thay","noi","nghe","hoc","lam",
            "trong","ngoai","tren","duoi","sau","truoc","cung","lai","roi","van","day","kia","nguoi","viec","thich","doc",
            "sach","hom","nay","ngay","dem","luc","nhin","cuoi","buon","vui","minh","chung","ta","ho","ay","nhu","the",
            "duoc","vao","ra","len","xuong","qua","phai","trai","doi","nha","phong","cua","troi","gio","chuyen","noi"
    ));

    private static final class TokenInfo {
        final int start, end, strong;
        TokenInfo(int start, int end, int strong) { this.start = start; this.end = end; this.strong = strong; }
    }

    public List<Part> build(String source, int maxChunkChars) {
        List<Part> result = new ArrayList<>();
        if (source == null || source.trim().isEmpty()) return result;

        final int max = Math.max(700, Math.min(3200, maxChunkChars));
        List<TokenInfo> tokens = tokenize(source);
        if (tokens.isEmpty()) return result;

        int[] labels = resolveLabels(source, tokens);
        int runStart = tokens.get(0).start;
        int runLang = labels[0];

        for (int i = 1; i < tokens.size(); i++) {
            if (labels[i] != runLang) {
                int runEnd = tokens.get(i).start;
                addRun(source, runStart, runEnd, runLang == EN, max, result);
                runStart = tokens.get(i).start;
                runLang = labels[i];
            }
        }
        addRun(source, runStart, source.length(), runLang == EN, max, result);
        return result;
    }

    public int findPartForOffset(List<Part> parts, int offset) {
        if (parts == null || parts.isEmpty()) return 0;
        int clamped = Math.max(0, offset);
        int lo = 0, hi = parts.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            Part p = parts.get(mid);
            if (clamped < p.startOffset) hi = mid - 1;
            else if (clamped >= p.endOffset) lo = mid + 1;
            else return mid;
        }
        return Math.max(0, Math.min(parts.size() - 1, lo));
    }

    public int snapToWordBoundary(String text, int offset) {
        if (text == null || text.isEmpty()) return 0;
        int p = Math.max(0, Math.min(text.length() - 1, offset));
        while (p > 0 && !Character.isWhitespace(text.charAt(p - 1))) p--;
        return p;
    }

    private List<TokenInfo> tokenize(String source) {
        List<TokenInfo> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(source);
        while (m.find()) out.add(new TokenInfo(m.start(), m.end(), strongLanguage(m.group())));
        return out;
    }

    private int[] resolveLabels(String source, List<TokenInfo> tokens) {
        int n = tokens.size();
        int[] labels = new int[n];

        // Resolve by local context. Vietnamese wins ties to prevent accidental English voice on Vietnamese prose.
        for (int i = 0; i < n; i++) {
            TokenInfo t = tokens.get(i);
            if (t.strong != UNKNOWN && !isAmbiguousToken(source.substring(t.start, t.end))) {
                labels[i] = t.strong;
                continue;
            }
            int vi = 0, en = 0;
            for (int j = Math.max(0, i - 4); j <= Math.min(n - 1, i + 4); j++) {
                int s = tokens.get(j).strong;
                if (s == VI) vi += (j == i ? 3 : 1);
                else if (s == EN) en += (j == i ? 3 : 1);
            }
            labels[i] = en > vi + 1 ? EN : VI;
        }

        // Smooth isolated false switches. Keep a single EN token only when it is confidently English.
        for (int i = 1; i < n - 1; i++) {
            if (labels[i - 1] == labels[i + 1] && labels[i] != labels[i - 1]) {
                String token = source.substring(tokens.get(i).start, tokens.get(i).end);
                int strong = tokens.get(i).strong;
                if (strong == UNKNOWN || isAmbiguousToken(token)) labels[i] = labels[i - 1];
            }
        }
        return labels;
    }

    private void addRun(String source, int rawStart, int rawEnd, boolean english, int max, List<Part> out) {
        int start = trimStart(source, rawStart, rawEnd);
        int end = trimEnd(source, start, rawEnd);
        while (start < end) {
            int remaining = end - start;
            int cut;
            if (remaining <= max) cut = end;
            else cut = bestCut(source, start, Math.min(end, start + max));
            if (cut <= start) cut = Math.min(end, start + max);
            int actualEnd = trimEnd(source, start, cut);
            if (actualEnd > start) {
                out.add(new Part(source.substring(start, actualEnd), english, start, actualEnd));
            }
            start = trimStart(source, cut, end);
        }
    }

    private int bestCut(String s, int start, int target) {
        int min = start + Math.max(300, (target - start) / 2);
        // Prefer sentence/paragraph boundary near the end of the chunk.
        for (int i = target - 1; i >= min; i--) {
            char c = s.charAt(i);
            if ((c == '.' || c == '!' || c == '?' || c == '…' || c == '\n') &&
                    (i + 1 >= s.length() || Character.isWhitespace(s.charAt(i + 1)))) return i + 1;
        }
        // Otherwise cut on whitespace.
        for (int i = target - 1; i >= min; i--) if (Character.isWhitespace(s.charAt(i))) return i + 1;
        return target;
    }

    private int trimStart(String s, int start, int end) {
        while (start < end && Character.isWhitespace(s.charAt(start))) start++;
        return start;
    }

    private int trimEnd(String s, int start, int end) {
        while (end > start && Character.isWhitespace(s.charAt(end - 1))) end--;
        return end;
    }

    private int strongLanguage(String token) {
        String raw = token.toLowerCase(Locale.ROOT);
        if (containsVietnameseDiacritics(raw)) return VI;
        String clean = raw.replaceAll("[^a-z']", "");
        if (clean.isEmpty()) return UNKNOWN;
        if (VI_WORDS.contains(clean)) return VI;
        if (EN_WORDS.contains(clean)) return EN;
        if (AMBIGUOUS.contains(clean)) return UNKNOWN;
        if (clean.contains("'") || clean.endsWith("ing") || clean.endsWith("tion") || clean.endsWith("sion") ||
                clean.endsWith("ness") || clean.endsWith("ment") || clean.endsWith("able") || clean.endsWith("ible") ||
                clean.endsWith("ously") || clean.endsWith("fully")) return EN;
        return UNKNOWN;
    }

    private boolean isAmbiguousToken(String token) {
        String clean = token.toLowerCase(Locale.ROOT).replaceAll("[^a-z']", "");
        return AMBIGUOUS.contains(clean);
    }

    private boolean containsVietnameseDiacritics(String s) {
        return s.matches(".*[ăâđêôơưáàảãạấầẩẫậắằẳẵặéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵ].*");
    }
}
