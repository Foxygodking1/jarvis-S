package com.jarvis.app;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

public class Speaker {
    private static TextToSpeech tts;
    private static boolean ready = false;
    private static String pending = null;

    static void say(Context ctx, String text) {
        if (text == null || text.isEmpty() || !Prefs.speak(ctx)) return;
        final Context app = ctx.getApplicationContext();
        if (tts == null) {
            pending = text;
            tts = new TextToSpeech(app, status -> {
                ready = (status == TextToSpeech.SUCCESS);
                if (ready && pending != null) { speak(app, pending); pending = null; }
            });
            return;
        }
        if (ready) speak(app, text);
    }

    private static void speak(Context app, String text) {
        tts.setLanguage(Locale.forLanguageTag(Prefs.lang(app)));
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
    }
}
