package zes.grh.ui.drawer;

import zes.grh.compat.Compat;
import zes.grh.compat.TextNormalizer;

import android.content.Context;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Construct on the app-list worker. Group and key derive from the same reading so
 * every visible index segment is contiguous, including labels containing mixed scripts.
 * Loads offline assets/readings/*.bin/.tsv lazily and safely (OOM/missing-asset safe).
 */
public final class ReadingIndex {

    /** Gojuon rows shown as a complete Japanese index, including rows with no app yet. */
    public static final List<String> japaneseRows = Collections.unmodifiableList(Arrays.asList(
        "\u3042", "\u304b", "\u3055", "\u305f", "\u306a",
        "\u306f", "\u307e", "\u3084", "\u3089", "\u308f"
    ));
    public static final String SMALL = "\u3041\u3043\u3045\u3047\u3049\u3063\u3083\u3085\u3087\u308e\u3095\u3096";
    public static final String FULL = "\u3042\u3044\u3046\u3048\u304a\u3064\u3084\u3086\u3088\u308f\u304b\u3051";
    public static final String KOREAN_INITIALS =
        "\u3131\u3131\u3134\u3137\u3137\u3139\u3141\u3142\u3142\u3145\u3145\u3147\u3148\u3148\u314a\u314b\u314c\u314d\u314e";

    private static final String VOWEL_A = "\u3042\u304b\u3055\u305f\u306a\u306f\u307e\u3084\u3089\u308f";
    private static final String VOWEL_I = "\u3044\u304d\u3057\u3061\u306b\u3072\u307f\u308a\u3090";
    private static final String VOWEL_U = "\u3046\u304f\u3059\u3064\u306c\u3075\u3080\u3086\u308b";
    private static final String VOWEL_E = "\u3048\u3051\u305b\u3066\u306d\u3078\u3081\u308c\u3091";
    private static final String VOWEL_O = "\u304a\u3053\u305d\u3068\u306e\u307b\u3082\u3088\u308d\u3092";

    private static final class Token {
        final String key;
        final String group;

        Token(String key, String group) {
            this.key = key;
            this.group = group;
        }
    }

    private static final class WordEntry {
        final String spelling;
        final String reading;

        WordEntry(String spelling, String reading) {
            this.spelling = spelling;
            this.reading = reading;
        }
    }

    /** One sorted integer per code point plus a shared syllable table. */
    private static final class Dictionary {
        private final String[] sounds;
        private final int[] records;
        private final Map<Character, List<WordEntry>> words;

        Dictionary(Context context, String language) throws Exception {
            String path = "readings/" + language;
            DataInputStream data = null;
            try {
                data = new DataInputStream(new BufferedInputStream(context.getAssets().open(path + ".bin")));
                int soundCount = data.readUnsignedShort();
                sounds = new String[soundCount];
                for (int i = 0; i < soundCount; i++) {
                    sounds[i] = data.readUTF();
                }
                int recordCount = data.readInt();
                records = new int[recordCount];
                for (int i = 0; i < recordCount; i++) {
                    records[i] = data.readInt();
                }
            } finally {
                if (data != null) {
                    try { data.close(); } catch (Throwable ignored) {}
                }
            }

            if ("ko".equals(language)) {
                words = Collections.emptyMap();
            } else {
                Map<Character, List<WordEntry>> grouped = new HashMap<Character, List<WordEntry>>();
                BufferedReader reader = null;
                try {
                    reader = new BufferedReader(
                        new InputStreamReader(context.getAssets().open(path + ".tsv"), "UTF-8")
                    );
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if ((line.trim().length() == 0)) continue;
                        int tab = line.indexOf('\t');
                        String spelling = tab >= 0 ? line.substring(0, tab) : line;
                        String reading = tab >= 0 ? line.substring(tab + 1) : "";
                        if ((spelling.length() == 0)) continue;
                        Character first = Character.valueOf(spelling.charAt(0));
                        List<WordEntry> bucket = grouped.get(first);
                        if (bucket == null) {
                            bucket = new ArrayList<WordEntry>();
                            grouped.put(first, bucket);
                        }
                        bucket.add(new WordEntry(spelling, reading));
                    }
                } finally {
                    if (reader != null) {
                        try { reader.close(); } catch (Throwable ignored) {}
                    }
                }
                Comparator<WordEntry> byLenDesc = new Comparator<WordEntry>() {
                    @Override
                    public int compare(WordEntry a, WordEntry b) {
                        return b.spelling.length() - a.spelling.length();
                    }
                };
                for (List<WordEntry> bucket : grouped.values()) {
                    if (bucket.size() > 1) Collections.sort(bucket, byLenDesc);
                }
                words = grouped;
            }
        }

        private String lookup(int code) {
            if (code < 0x3400 || code > 0x3ffff) return null;
            int low = 0;
            int high = records.length - 1;
            while (low <= high) {
                int mid = (low + high) >>> 1;
                int entry = records[mid];
                int current = entry >>> 12;
                if (current < code) {
                    low = mid + 1;
                } else if (current > code) {
                    high = mid - 1;
                } else {
                    return sounds[entry & 0xfff];
                }
            }
            return null;
        }

        String convert(String label) {
            StringBuilder out = new StringBuilder(label.length());
            int index = 0;
            int len = label.length();
            while (index < len) {
                int cp = Character.codePointAt(label, index);
                int after = index + Character.charCount(cp);
                WordEntry matched = null;
                List<WordEntry> bucket = words.get(Character.valueOf(label.charAt(index)));
                if (bucket != null) {
                    for (int i = 0; i < bucket.size(); i++) {
                        WordEntry candidate = bucket.get(i);
                        String spelling = candidate.spelling;
                        boolean ok;
                        if (spelling.length() > 1) {
                            ok = true;
                        } else {
                            // Single-character native readings apply to standalone words.
                            boolean afterNotCjk = after == len;
                            if (!afterNotCjk) {
                                int nextCp = Character.codePointAt(label, after);
                                afterNotCjk = nextCp < 0x3400 || nextCp > 0x9fff;
                            }
                            ok = index == 0 && afterNotCjk;
                        }
                        if (ok && label.startsWith(spelling, index)) {
                            matched = candidate;
                            break;
                        }
                    }
                }
                if (matched != null) {
                    out.append(matched.reading);
                    index += matched.spelling.length();
                } else {
                    String sound = lookup(cp);
                    if (sound == null) out.appendCodePoint(cp);
                    else out.append(sound);
                    index = after;
                }
            }
            return out.toString();
        }
    }

    private final Context appContext;
    private final String language;
    private final boolean hasDictionary;
    private boolean tableLoaded;
    private Dictionary table;
    private final HashMap<String, Token> cache = new HashMap<String, Token>();

    public ReadingIndex(Context context, Locale locale) {
        this.appContext = context != null ? context.getApplicationContext() : null;
        this.language = locale != null ? locale.getLanguage() : "";
        this.hasDictionary = "ja".equals(language) || "ko".equals(language) || "zh".equals(language);
    }

    private Dictionary dictionary() {
        if (!hasDictionary || appContext == null) return null;
        if (!tableLoaded) {
            tableLoaded = true;
            try {
                table = new Dictionary(appContext, language);
            } catch (Throwable ignored) {
                table = null;
            }
        }
        return table;
    }

    public String key(String label) {
        return token(label).key;
    }

    public String group(String label) {
        return token(label).group;
    }

    private Token token(String rawLabel) {
        String label = rawLabel != null ? rawLabel : "";
        Token existing = cache.get(label);
        if (existing != null) return existing;

        String normalized = TextNormalizer.nfkc(label).trim().toLowerCase(Compat.ROOT);
        Dictionary dict = dictionary();
        String spoken = dict != null ? dict.convert(normalized) : normalized;
        String folded = "ja".equals(language) ? japanese(spoken) : spoken;

        // Decompose Latin diacritics without breaking modern Hangul syllables.
        StringBuilder sb = new StringBuilder(folded.length());
        for (int i = 0; i < folded.length(); i++) {
            char ch = folded.charAt(i);
            if ((ch >= '\u00C0' && ch <= '\u024F') || (ch >= '\u1E00' && ch <= '\u1EFF')) {
                switch (ch) {
                    case '\u00e6': sb.append("ae"); break; // æ
                    case '\u00f8': // ø
                    case '\u0153': sb.append('o'); break; // œ
                    case '\u0142': sb.append('l'); break; // ł
                    case '\u00df': sb.append("ss"); break; // ß
                    case '\u0111': // đ
                    case '\u00f0': sb.append('d'); break; // ð
                    default:
                        String dec = TextNormalizer.nfd(String.valueOf(ch));
                        if (!(dec.length() == 0)) sb.append(dec.charAt(0));
                        break;
                }
            } else if (ch < '\u0300' || ch > '\u036F') {
                sb.append(ch);
            }
        }
        String text = sb.toString();
        char first = (text.length() == 0) ? '\u0000' : text.charAt(0);
        char initial;
        if ("ja".equals(language) && first >= '\u3042' && first <= '\u3093') {
            initial = kanaRow(first);
        } else if ("ko".equals(language) && first >= '\uac00' && first <= '\ud7a3') {
            initial = KOREAN_INITIALS.charAt((first - '\uac00') / 588);
        } else if ("ko".equals(language) && first >= '\u1100' && first <= '\u1112') {
            initial = KOREAN_INITIALS.charAt(first - '\u1100');
        } else if (first >= 'a' && first <= 'z') {
            initial = Character.toUpperCase(first);
        } else {
            initial = '#';
        }
        char bucket;
        if (initial == '#') {
            bucket = '2';
        } else if (initial >= 'A' && initial <= 'Z') {
            bucket = '1';
        } else {
            bucket = '0';
        }
        Token result = new Token(
            "" + bucket + initial + text + '\u0000' + spoken + '\u0000' + normalized,
            String.valueOf(initial)
        );
        cache.put(label, result);
        return result;
    }

    private static char kanaRow(char ch) {
        if (ch < '\u304b') return '\u3042'; // か -> あ
        if (ch < '\u3055') return '\u304b'; // さ -> か
        if (ch < '\u305f') return '\u3055'; // た -> さ
        if (ch < '\u306a') return '\u305f'; // な -> た
        if (ch < '\u306f') return '\u306a'; // は -> な
        if (ch < '\u307e') return '\u306f'; // ま -> は
        if (ch < '\u3084') return '\u307e'; // や -> ま
        if (ch < '\u3089') return '\u3084'; // ら -> や
        if (ch < '\u308f') return '\u3089'; // わ -> ら
        return '\u308f'; // わ
    }

    private static String japanese(String input) {
        String raw = TextNormalizer.nfd(input);
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '\u3099' || ch == '\u309a') continue;
            char kana = (ch >= '\u30a1' && ch <= '\u30f6') ? (char) (ch - 0x60) : ch;
            int small = SMALL.indexOf(kana);
            if (small >= 0) {
                out.append(FULL.charAt(small));
            } else if (kana == '\u30fc' && out.length() > 0) {
                out.append(vowel(out.charAt(out.length() - 1)));
            } else if (kana == '\u309d' || kana == '\u30fd') {
                out.append(out.length() > 0 ? out.charAt(out.length() - 1) : kana);
            } else {
                out.append(kana);
            }
        }
        return out.toString();
    }

    private static char vowel(char previous) {
        if (VOWEL_A.indexOf(previous) >= 0) return '\u3042';
        if (VOWEL_I.indexOf(previous) >= 0) return '\u3044';
        if (VOWEL_U.indexOf(previous) >= 0) return '\u3046';
        if (VOWEL_E.indexOf(previous) >= 0) return '\u3048';
        if (VOWEL_O.indexOf(previous) >= 0) return '\u304a';
        return '\u30fc';
    }
}
