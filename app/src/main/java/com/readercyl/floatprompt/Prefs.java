package com.readercyl.floatprompt;

import android.content.Context;
import android.content.SharedPreferences;

/** 台词稿与提词参数的本机存储，Activity 与悬浮窗服务共用这一份数据。 */
public final class Prefs {

    private static final String NAME = "prompter";

    public static final String KEY_SCRIPT = "script";
    public static final String KEY_SPEED = "speed";
    public static final String KEY_FONT = "font_sp";
    public static final String KEY_ALPHA = "alpha_pct";
    public static final String KEY_HEIGHT = "height_pct";
    public static final String KEY_AUTO_LINK = "auto_link";

    public static final int SPEED_MIN = 20, SPEED_MAX = 240, SPEED_STEP = 10, SPEED_DEFAULT = 60;
    public static final int FONT_MIN = 14, FONT_MAX = 44, FONT_STEP = 2, FONT_DEFAULT = 24;
    public static final int ALPHA_MIN = 0, ALPHA_MAX = 90, ALPHA_STEP = 5, ALPHA_DEFAULT = 55;
    public static final int HEIGHT_MIN = 25, HEIGHT_MAX = 70, HEIGHT_STEP = 5, HEIGHT_DEFAULT = 40;

    private Prefs() {}

    public static SharedPreferences raw(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static String getScript(Context c) {
        return raw(c).getString(KEY_SCRIPT, "");
    }

    public static void setScript(Context c, String v) {
        raw(c).edit().putString(KEY_SCRIPT, v == null ? "" : v).apply();
    }

    public static int getSpeed(Context c) {
        return clamp(raw(c).getInt(KEY_SPEED, SPEED_DEFAULT), SPEED_MIN, SPEED_MAX);
    }

    public static void setSpeed(Context c, int v) {
        raw(c).edit().putInt(KEY_SPEED, clamp(v, SPEED_MIN, SPEED_MAX)).apply();
    }

    public static int getFont(Context c) {
        return clamp(raw(c).getInt(KEY_FONT, FONT_DEFAULT), FONT_MIN, FONT_MAX);
    }

    public static void setFont(Context c, int v) {
        raw(c).edit().putInt(KEY_FONT, clamp(v, FONT_MIN, FONT_MAX)).apply();
    }

    public static int getAlpha(Context c) {
        return clamp(raw(c).getInt(KEY_ALPHA, ALPHA_DEFAULT), ALPHA_MIN, ALPHA_MAX);
    }

    public static void setAlpha(Context c, int v) {
        raw(c).edit().putInt(KEY_ALPHA, clamp(v, ALPHA_MIN, ALPHA_MAX)).apply();
    }

    public static int getHeight(Context c) {
        return clamp(raw(c).getInt(KEY_HEIGHT, HEIGHT_DEFAULT), HEIGHT_MIN, HEIGHT_MAX);
    }

    public static void setHeight(Context c, int v) {
        raw(c).edit().putInt(KEY_HEIGHT, clamp(v, HEIGHT_MIN, HEIGHT_MAX)).apply();
    }

    public static boolean getAutoLink(Context c) {
        return raw(c).getBoolean(KEY_AUTO_LINK, true);
    }

    public static void setAutoLink(Context c, boolean v) {
        raw(c).edit().putBoolean(KEY_AUTO_LINK, v).apply();
    }
}
