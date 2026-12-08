package com.jarvis.app;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("jarvis", Context.MODE_PRIVATE);
    }
    static String wakeWord(Context c) {
        String w = sp(c).getString("wake_word", "jarvis");
        return (w == null || w.trim().isEmpty()) ? "jarvis" : w.trim();
    }
    static void setWakeWord(Context c, String w) { sp(c).edit().putString("wake_word", w).apply(); }
    static boolean speak(Context c) { return sp(c).getBoolean("speak", true); }
    static void setSpeak(Context c, boolean v) { sp(c).edit().putBoolean("speak", v).apply(); }
    static boolean saver(Context c) { return sp(c).getBoolean("saver", true); }
    static void setSaver(Context c, boolean v) { sp(c).edit().putBoolean("saver", v).apply(); }
    static String lang(Context c) { return sp(c).getString("lang", "es-CO"); }
    static void setLang(Context c, String v) { sp(c).edit().putString("lang", v).apply(); }
    static String apiKey(Context c) { String k = sp(c).getString("api_key", ""); return k == null ? "" : k.trim(); }
    static void setApiKey(Context c, String v) { sp(c).edit().putString("api_key", v == null ? "" : v.trim()).apply(); }
    static String model(Context c) {
        String m = sp(c).getString("model", "gemini-3.5-flash-lite");
        return (m == null || m.trim().isEmpty()) ? "gemini-3.5-flash-lite" : m.trim();
    }
    static void setModel(Context c, String v) { sp(c).edit().putString("model", v == null ? "" : v.trim()).apply(); }
    static int getInt(Context c, String k, int d) { return sp(c).getInt(k, d); }
    static void putInt(Context c, String k, int v) { sp(c).edit().putInt(k, v).apply(); }
}
