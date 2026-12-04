package com.komyo.ble_eink;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/**
 * 应用内中英文切换 / In-app Chinese–English locale switch.
 */
public final class LocaleHelper {

    private static final String PREF = "geotag_locale";
    private static final String KEY_TAG = "tag";

    /** 简体中文 Simplified Chinese */
    public static final String ZH = "zh-CN";
    /** 英语 English */
    public static final String EN = "en";

    private LocaleHelper() {
    }

    public static void applySaved(Context context) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(getTag(context)));
    }

    public static String getTag(Context context) {
        return prefs(context).getString(KEY_TAG, ZH);
    }

    public static boolean isEnglish(Context context) {
        return EN.equals(getTag(context));
    }

    /** 在中/英之间切换并立即生效 Toggle zh/en and apply now */
    public static void toggle(Context context) {
        setTag(context, isEnglish(context) ? ZH : EN);
    }

    public static void setTag(Context context, String tag) {
        prefs(context).edit().putString(KEY_TAG, tag).apply();
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
}
