package zes.grh.core;

import android.os.Build;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * API 17+ per-row {@code TextView.textLocale} pinning for the language picker and its
 * current-value summary.
 *
 * <p>The four Chinese choices are universal native endonyms; each row must render in its
 * own Han variant even when the UI locale is English, Japanese, etc. {@code
 * TextView.setTextLocale} exists from API 17 only, so it is looked up reflectively and
 * called only when {@code Build.VERSION.SDK_INT >= 17}; the DEX therefore never contains a
 * framework reference above the tier's minSdk. On API 14-16 the endonym text is still shown
 * with the platform fallback font. {@code Languages} stays pure Java so its endonym /
 * BCP-47 / highlight contract can be covered by plain-JVM tests.</p>
 */
public final class LanguageText {
    private static final int TEXT_LOCALE_API = 17;
    private static final Method SET_TEXT_LOCALE = lookupSetTextLocale();

    private LanguageText() {}

    private static Method lookupSetTextLocale() {
        try {
            return TextView.class.getMethod("setTextLocale", Locale.class);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Pin {@code view}'s text locale to the endonym's own locale (e.g. zh-Hans-CN,
     * zh-Hant-TW). No-op and returns false on API &lt; 17, for null views, or for the
     * "follow system" empty tag / unknown tags (those keep the UI locale).
     */
    public static boolean applyTextLocale(TextView view, String tag) {
        if (view == null || tag == null || tag.length() == 0) return false;
        if (Build.VERSION.SDK_INT < TEXT_LOCALE_API) return false;
        if (SET_TEXT_LOCALE == null) return false;
        Locale locale = Languages.textLocaleFor(tag);
        if (locale == null) return false;
        try {
            SET_TEXT_LOCALE.invoke(view, locale);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
