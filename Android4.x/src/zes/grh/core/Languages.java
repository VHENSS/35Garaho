package zes.grh.core;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Language choices shown for the app and for an individual calendar widget. */
public final class Languages {
    public static final String CALENDAR_KEY = "widgets.calendar.lang";

    /** Locale.forLanguageTag is API 21 (absent on API 17-20); looked up once, reflectively. */
    private static final Method FOR_LANGUAGE_TAG = lookupForLanguageTag();

    private static Method lookupForLanguageTag() {
        try {
            return Locale.class.getMethod("forLanguageTag", String.class);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /*
     * The four Chinese choices are universal native endonyms. They are never
     * translated per UI locale; only "Follow system" (R.string.z_system) is localized.
     */
    public static final String ZH_CN_LABEL = "简体中文（中国大陆）";
    public static final String ZH_TW_LABEL = "繁體中文（中國台灣）";
    public static final String ZH_HK_LABEL = "繁體中文（中國香港）";
    public static final String ZH_MO_LABEL = "繁體中文（中國澳門）";

    public static final class Choice {
        public final String tag;
        public final String label;

        public Choice(String tag, String label) {
            this.tag = tag;
            this.label = label;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Choice)) return false;
            Choice other = (Choice) o;
            return (tag == null ? other.tag == null : tag.equals(other.tag))
                    && (label == null ? other.label == null : label.equals(other.label));
        }

        @Override
        public int hashCode() {
            int result = tag != null ? tag.hashCode() : 0;
            return 31 * result + (label != null ? label.hashCode() : 0);
        }

        @Override
        public String toString() {
            return "Choice(tag=" + tag + ", label=" + label + ")";
        }
    }

    /** Ordered so the most used choices are easy to reach; labels are endonyms. */
    public static final List<Choice> appChoices;
    public static final List<String> tags;

    static {
        ArrayList<Choice> choices = new ArrayList<Choice>(14);
        choices.add(new Choice("zh-CN", ZH_CN_LABEL));
        choices.add(new Choice("zh-TW", ZH_TW_LABEL));
        choices.add(new Choice("zh-HK", ZH_HK_LABEL));
        choices.add(new Choice("zh-MO", ZH_MO_LABEL));
        choices.add(new Choice("en", "English"));
        choices.add(new Choice("ja", "日本語"));
        choices.add(new Choice("ko", "한국어"));
        choices.add(new Choice("de", "Deutsch"));
        choices.add(new Choice("fr", "Français"));
        choices.add(new Choice("es", "Español"));
        choices.add(new Choice("ru", "Русский"));
        choices.add(new Choice("vi", "Tiếng Việt"));
        choices.add(new Choice("ug", "ئۇيغۇرچە"));
        choices.add(new Choice("mn", "Монгол"));
        appChoices = Collections.unmodifiableList(choices);

        ArrayList<String> tagList = new ArrayList<String>(choices.size());
        for (int i = 0; i < choices.size(); i++) {
            tagList.add(choices.get(i).tag);
        }
        tags = Collections.unmodifiableList(tagList);
    }

    private Languages() {}

    public static List<String> tags() {
        return tags;
    }

    public static boolean containsTag(String tag) {
        return tag != null && tags.contains(tag);
    }

    /** Endonym label for a saved tag, or null for "follow system" / unknown values. */
    public static String labelForTag(String tag) {
        if (tag == null) return null;
        for (int i = 0; i < appChoices.size(); i++) {
            if (appChoices.get(i).tag.equals(tag)) return appChoices.get(i).label;
        }
        return null;
    }

    /**
     * Picker row index for a saved language: 0 = Follow system, 1..14 = appChoices order.
     * Empty, null and unknown values all highlight Follow system, so every explicit locale
     * and the Follow system row stay reachable by the active check.
     */
    public static int activeIndex(String raw) {
        if (raw == null) return 0;
        for (int i = 0; i < appChoices.size(); i++) {
            if (appChoices.get(i).tag.equals(raw)) return i + 1;
        }
        return 0;
    }

    /**
     * BCP-47 tag that carries script + region for text rendering: zh-Hans-CN,
     * zh-Hant-TW/HK/MO, ja-JP, ko-KR, ... The four Chinese options render in their own
     * Han variant even while the UI locale is English/Japanese/etc.
     */
    public static String bcp47ForTag(String tag) {
        if ("zh-CN".equals(tag)) return "zh-Hans-CN";
        if ("zh-TW".equals(tag)) return "zh-Hant-TW";
        if ("zh-HK".equals(tag)) return "zh-Hant-HK";
        if ("zh-MO".equals(tag)) return "zh-Hant-MO";
        if ("en".equals(tag)) return "en-US";
        if ("ja".equals(tag)) return "ja-JP";
        if ("ko".equals(tag)) return "ko-KR";
        if ("de".equals(tag)) return "de-DE";
        if ("fr".equals(tag)) return "fr-FR";
        if ("es".equals(tag)) return "es-ES";
        if ("ru".equals(tag)) return "ru-RU";
        if ("vi".equals(tag)) return "vi-VN";
        if ("ug".equals(tag)) return "ug-CN";
        if ("mn".equals(tag)) return "mn-MN";
        return "";
    }

    /**
     * Locale used to pin TextView textLocale for an endonym row. Uses Locale.forLanguageTag
     * (API 21) reflectively when present and falls back to a plain language+country Locale
     * on API 17-20 (which still selects the correct Han variant from the region).
     * Returns null for "follow system" and unknown tags.
     */
    public static Locale textLocaleFor(String tag) {
        String bcp = bcp47ForTag(tag);
        if (bcp.length() == 0) return null;
        if (FOR_LANGUAGE_TAG != null) {
            try {
                Object loc = FOR_LANGUAGE_TAG.invoke(null, bcp);
                if (loc instanceof Locale) return (Locale) loc;
            } catch (Throwable ignored) {
                // fall through to the plain language+country Locale below
            }
        }
        if ("zh-CN".equals(tag)) return new Locale("zh", "CN");
        if ("zh-TW".equals(tag)) return new Locale("zh", "TW");
        if ("zh-HK".equals(tag)) return new Locale("zh", "HK");
        if ("zh-MO".equals(tag)) return new Locale("zh", "MO");
        if ("en".equals(tag)) return new Locale("en", "US");
        if ("ja".equals(tag)) return new Locale("ja", "JP");
        if ("ko".equals(tag)) return new Locale("ko", "KR");
        if ("de".equals(tag)) return new Locale("de", "DE");
        if ("fr".equals(tag)) return new Locale("fr", "FR");
        if ("es".equals(tag)) return new Locale("es", "ES");
        if ("ru".equals(tag)) return new Locale("ru", "RU");
        if ("vi".equals(tag)) return new Locale("vi", "VN");
        if ("ug".equals(tag)) return new Locale("ug", "CN");
        if ("mn".equals(tag)) return new Locale("mn", "MN");
        return null;
    }
}
