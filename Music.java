package com.jarvis.app;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Busca canciones descargadas en el celular y las reproduce. */
public class Music {
    private static MediaPlayer mp;
    private static final Set<String> FILLER = new HashSet<>(Arrays.asList(
        "de", "del", "la", "el", "los", "las", "un", "una", "por", "favor", "cancion", "canciones",
        "musica", "tema", "que", "se", "llama", "mi", "me", "algo"));

    static boolean hasPermission(Context c) {
        String p = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    static String cleanQuery(String q) {
        StringBuilder sb = new StringBuilder();
        for (String t : Commands.norm(q).split("\\s+")) if (!t.isEmpty() && !FILLER.contains(t)) sb.append(t).append(' ');
        return sb.toString().trim();
    }

    /** Devuelve el mensaje de lo que reproduce, o null si no encontró la canción. */
    static String playLocal(Context c, String query) {
        String cq = cleanQuery(query);
        if (cq.isEmpty()) return "¿Qué canción quieres?";
        List<String> tok = new ArrayList<>(Arrays.asList(cq.split("\\s+")));
        Uri col = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DISPLAY_NAME};
        long bestId = -1; int bestHits = -1; int bestLen = Integer.MAX_VALUE; String bestName = "";
        try (Cursor cur = c.getContentResolver().query(col, proj, MediaStore.Audio.Media.IS_MUSIC + " != 0", null, null)) {
            if (cur == null) return null;
            while (cur.moveToNext()) {
                String title = cur.getString(1), artist = cur.getString(2), file = cur.getString(3);
                String text = Commands.norm((title == null ? "" : title) + " " + (artist == null ? "" : artist) + " " + (file == null ? "" : file));
                int hits = 0;
                for (String t : tok) if (text.contains(t)) hits++;
                boolean ok = hits == tok.size() || (tok.size() >= 3 && hits >= tok.size() - 1);
                if (!ok) continue;
                int len = title == null ? 999 : title.length();
                if (hits > bestHits || (hits == bestHits && len < bestLen)) {
                    bestHits = hits; bestLen = len; bestId = cur.getLong(0);
                    bestName = (title != null ? title : file)
                        + (artist != null && !artist.contains("unknown") ? " – " + artist : "");
                }
            }
        } catch (Exception e) { return null; }
        if (bestId < 0) return null;
        return start(c, ContentUris.withAppendedId(col, bestId), bestName);
    }

    private static String start(Context c, Uri uri, String name) {
        stopLocal();
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { c.startActivity(i); return "Reproduciendo " + name; } catch (Exception ignored) {}
        try {
            mp = new MediaPlayer();
            mp.setDataSource(c, uri);
            mp.prepare();
            mp.start();
            return "Reproduciendo " + name;
        } catch (Exception e) {
            stopLocal();
            return "Encontré «" + name + "» pero no pude reproducirla";
        }
    }

    private static void stopLocal() {
        if (mp != null) { try { mp.release(); } catch (Exception ignored) {} mp = null; }
    }

    /** what: pause | play | next | prev */
    static String control(Context c, String what) {
        if (mp != null && (what.equals("pause") || what.equals("play"))) {
            try {
                if (what.equals("pause")) { if (mp.isPlaying()) mp.pause(); return "Pausado"; }
                mp.start();
                return "Continuando";
            } catch (Exception ignored) {}
        }
        int code;
        String msg;
        switch (what) {
            case "pause": code = KeyEvent.KEYCODE_MEDIA_PAUSE; msg = "Pausado"; break;
            case "play": code = KeyEvent.KEYCODE_MEDIA_PLAY; msg = "Continuando"; break;
            case "next": code = KeyEvent.KEYCODE_MEDIA_NEXT; msg = "Siguiente"; break;
            default: code = KeyEvent.KEYCODE_MEDIA_PREVIOUS; msg = "Anterior"; break;
        }
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        return msg;
    }
}
