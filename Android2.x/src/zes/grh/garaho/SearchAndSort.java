package zes.grh.garaho;

import java.util.Locale;

/**
 * Pure-Java API 4+ Multilingual Reading Sort & Zero-IME T9 / Pinyin / 10-Key Kana Search.
 */
public final class SearchAndSort {
    public static final int LANG_AUTO = 0;
    public static final int LANG_EN_T9 = 1;
    public static final int LANG_ZH_PINYIN = 2;
    public static final int LANG_JA_KANA = 3;

    public static String normalizeKana(String raw) {
        if (raw == null || raw.length() == 0) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '\u30A1' && c <= '\u30F6') c = (char) (c - 0x60); // katakana -> hiragana
            if (c == '\u30FC') continue; // omit choonpu
            c = stripDakuten(c);
            c = enlargeSmallKana(c);
            sb.append(c);
        }
        return sb.toString();
    }

    private static char stripDakuten(char c) {
        switch (c) {
            case 'が': return 'か'; case 'ぎ': return 'き'; case 'ぐ': return 'く'; case 'げ': return 'け'; case 'ご': return 'こ';
            case 'ざ': return 'さ'; case 'じ': return 'し'; case 'ず': return 'す'; case 'ぜ': return 'せ'; case 'ぞ': return 'そ';
            case 'だ': return 'た'; case 'ぢ': return 'ち'; case 'づ': return 'つ'; case 'で': return 'て'; case 'ど': return 'と';
            case 'ば': case 'ぱ': return 'は'; case 'び': case 'ぴ': return 'ひ'; case 'ぶ': case 'ぷ': return 'ふ';
            case 'べ': case 'ぺ': return 'へ'; case 'ぼ': case 'ぽ': return 'ほ';
            case 'ゔ': return 'う';
            default: return c;
        }
    }

    private static char enlargeSmallKana(char c) {
        switch (c) {
            case 'ぁ': return 'あ'; case 'ぃ': return 'い'; case 'ぅ': return 'う'; case 'ぇ': return 'え'; case 'ぉ': return 'お';
            case 'っ': return 'つ'; case 'ゃ': return 'や'; case 'ゅ': return 'ゆ'; case 'ょ': return 'よ'; case 'ゎ': return 'わ';
            default: return c;
        }
    }

    public static String toT9Digits(String text) {
        if (text == null || text.length() == 0) return "";
        String lower = text.toLowerCase(Locale.US);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
            else if (c >= 'a' && c <= 'c') sb.append('2');
            else if (c >= 'd' && c <= 'f') sb.append('3');
            else if (c >= 'g' && c <= 'i') sb.append('4');
            else if (c >= 'j' && c <= 'l') sb.append('5');
            else if (c >= 'm' && c <= 'o') sb.append('6');
            else if (c >= 'p' && c <= 's') sb.append('7');
            else if (c >= 't' && c <= 'v') sb.append('8');
            else if (c >= 'w' && c <= 'z') sb.append('9');
        }
        return sb.toString();
    }

    public static String toKana10KeyDigits(String text) {
        String hira = normalizeKana(text);
        StringBuilder sb = new StringBuilder(hira.length());
        for (int i = 0; i < hira.length(); i++) {
            char c = hira.charAt(i);
            if (c >= 'あ' && c <= 'お') sb.append('1');
            else if (c >= 'か' && c <= 'こ') sb.append('2');
            else if (c >= 'さ' && c <= 'そ') sb.append('3');
            else if (c >= 'た' && c <= 'と') sb.append('4');
            else if (c >= 'な' && c <= 'の') sb.append('5');
            else if (c >= 'は' && c <= 'ほ') sb.append('6');
            else if (c >= 'ま' && c <= 'も') sb.append('7');
            else if (c >= 'や' && c <= 'よ') sb.append('8');
            else if (c >= 'ら' && c <= 'ろ') sb.append('9');
            else if (c == 'わ' || c == 'を' || c == 'ん') sb.append('0');
        }
        return sb.toString();
    }

    public static boolean matchesNumericQuery(String digits, String name, String readingKey, int langMode) {
        if (digits == null || digits.length() == 0) return true;
        String nameT9 = toT9Digits(name);
        String readT9 = toT9Digits(readingKey);
        String kana10 = toKana10KeyDigits(name + readingKey);
        if (langMode == LANG_JA_KANA) return kana10.indexOf(digits) >= 0;
        if (langMode == LANG_EN_T9) return nameT9.indexOf(digits) >= 0;
        if (langMode == LANG_ZH_PINYIN) return readT9.indexOf(digits) >= 0 || nameT9.indexOf(digits) >= 0;
        return nameT9.indexOf(digits) >= 0 || readT9.indexOf(digits) >= 0 || kana10.indexOf(digits) >= 0;
    }

    public static String sortBucketKey(String label, String readingKey, String localeLang, int cnMode, int jpMode, boolean digitsTop) {
        String src = (readingKey != null && readingKey.length() > 0) ? readingKey : (label != null ? label : "");
        if (src.length() == 0) return "9";
        char first = src.charAt(0);
        boolean isDigitSym = !Character.isLetter(first) && !(first >= '\u3040' && first <= '\u30FF');
        if (isDigitSym) return (digitsTop ? "0_" : "8_") + src.toLowerCase(Locale.US);
        boolean isKana = (first >= '\u3040' && first <= '\u30FF');
        if ("ja".equals(localeLang)) {
            if (isKana) {
                String k = normalizeKana(src);
                return (jpMode == 1 ? "3_" : "1_") + k;
            }
            return (jpMode == 1 ? "1_" : "3_") + src.toLowerCase(Locale.US);
        }
        if ("zh".equals(localeLang) && isKana) {
            return (cnMode == 0 ? "5_" : "2_") + normalizeKana(src);
        }
        return "2_" + src.toLowerCase(Locale.US);
    }
}
