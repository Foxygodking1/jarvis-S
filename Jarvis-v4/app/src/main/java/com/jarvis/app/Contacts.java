package com.jarvis.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract;

public class Contacts {
    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Número tal como está guardado, o null si no hay un contacto con ese nombre. */
    static String findNumber(Context c, String name) {
        String want = Commands.norm(name);
        if (want.isEmpty()) return null;
        String[] proj = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null, null)) {
            if (cur == null) return null;
            String best = null; int bestLen = Integer.MAX_VALUE;
            while (cur.moveToNext()) {
                String n = Commands.norm(cur.getString(0));
                if (n.equals(want)) return cur.getString(1);
                if (n.contains(want) && n.length() < bestLen) { best = cur.getString(1); bestLen = n.length(); }
            }
            return best;
        } catch (Exception e) { return null; }
    }

    /** Solo dígitos con código de país (si son 10 dígitos de celular colombiano, agrega 57). */
    static String forWhatsApp(String number) {
        String d = number.replaceAll("[^0-9]", "");
        if (d.length() == 10 && d.startsWith("3")) d = "57" + d;
        return d;
    }
}
