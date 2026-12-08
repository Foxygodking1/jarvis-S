package com.jarvis.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.AlarmClock;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Commands {
    private static final String NEED_ACCESS = "Falta activar el permiso de Accesibilidad (mira la sección Permisos)";

    static String norm(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }
    static String squash(String s) { return norm(s).replaceAll("[^a-z0-9]", ""); }
    static boolean has(String o, String w) { return Pattern.compile("\\b" + w + "\\b").matcher(o).find(); }

    /** typed=true: la persona está en Jarvis y necesita unos segundos para cambiar de app. */
    static String run(Context ctx, String raw, boolean typed) {
        Context c = ctx.getApplicationContext();
        String o0 = norm(raw);
        if (o0.isEmpty()) return "";
        String o = o0.replaceAll("[¿?¡!.,;:]", " ").replaceAll("\\s+", " ").trim();
        JarvisService s = JarvisService.instance;
        long d1 = typed ? 4000 : 600;
        long d2 = typed ? 5000 : 800;
        int count = Prefs.getInt(c, "scroll_count", 5);
        long gap = Prefs.getInt(c, "scroll_secs", 5) * 1000L;

        boolean ai = Agent.hasKey(c);
        if (o.equals("para") || o.equals("stop") || has(o, "detente") || has(o, "cancela")) {
            Agent.stop();
            if (s != null) s.cancelAll();
            return "Cancelado";
        }
        if (o.split(" ").length <= 4) {
            String st = smallTalk(c, o);
            if (st != null) return st;
        }
        if (o0.startsWith("mensaje")) return mensaje(c, o0, raw);

        if (o.startsWith("busca ") || o.startsWith("buscar ")) {
            String t = raw.trim();
            String q = t.substring(t.indexOf(' ') + 1).trim();
            if (q.isEmpty()) return "¿Qué busco?";
            if (ai && o.contains(" en ")) return agent(c, raw);
            return open(c, new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))), "Buscando «" + q + "»");
        }
        if (has(o, "linterna") || has(o, "flash")) {
            boolean off = has(o, "apaga") || has(o, "apagar") || has(o, "desactiva");
            return torch(c, !off);
        }
        if (has(o, "volumen")) {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            boolean down = has(o, "baja") || has(o, "bajar") || has(o, "menos") || has(o, "disminuye");
            int dir = down ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_RAISE;
            for (int i = 0; i < 3; i++)
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, i == 2 ? AudioManager.FLAG_SHOW_UI : 0);
            return down ? "Volumen abajo" : "Volumen arriba";
        }
        // --- Extras que no necesitan IA ---
        if (has(o, "bateria")) {
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            return "Tienes " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "% de batería";
        }
        if (has(o, "fecha") || o.contains("que dia es")) {
            return "Hoy es " + new SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy", new Locale("es", "CO")).format(new Date());
        }
        if (has(o, "temporizador")) return timer(c, o);
        if (has(o, "alarma") || has(o, "despiertame")) return alarm(c, o);
        for (String p : new String[]{"llevame a ", "navega a ", "como llego a ", "ruta a "}) {
            if (o.startsWith(p)) {
                String q = o.substring(p.length()).trim();
                if (q.isEmpty()) return "¿A dónde?";
                Intent nav = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(q)));
                nav.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { c.startActivity(nav); return "Abriendo la ruta a " + q; }
                catch (Exception e) {
                    return open(c, new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))), "Buscando «" + q + "» en el mapa");
                }
            }
        }
        if (o.startsWith("llama a ") || o.startsWith("llama al ") || o.startsWith("llamar a ") || o.startsWith("llamar al ")) {
            return call(c, o.replaceFirst("^llama(r)? al? ", "").trim());
        }
        boolean musicWord = has(o, "cancion") || has(o, "tema") || has(o, "musica");
        if (has(o, "pausa") || has(o, "pausar") || (has(o, "deten") && musicWord)) return Music.control(c, "pause");
        if (has(o, "reanuda") || has(o, "continua") || has(o, "continuar") || o.equals("play") || (has(o, "sigue") && musicWord))
            return Music.control(c, "play");
        if ((has(o, "siguiente") || has(o, "proxima") || has(o, "otra")) && musicWord) return Music.control(c, "next");
        if (has(o, "anterior") && musicWord) return Music.control(c, "prev");
        Matcher pm = Pattern.compile("^(pon|poner|ponme|reproduce|reproducir|toca|tocame|escuchar|quiero escuchar|quiero oir|play)\\s+(.+)$").matcher(o);
        if (pm.find()) {
            String q = pm.group(2).trim();
            boolean explicitApp = Pattern.compile(" en (youtube|you tube|spotify|tiktok|tik tok|deezer|soundcloud)").matcher(q).find();
            if (explicitApp || has(q, "video")) {
                if (ai) return agent(c, raw);
                String yq = Music.cleanQuery(q.replaceAll(" en (youtube|you tube|spotify|tiktok|tik tok|deezer|soundcloud)", ""));
                return open(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(yq))),
                    "Buscando «" + yq + "» en YouTube");
            }
            if (!Music.hasPermission(c)) {
                if (ai) return agent(c, "Reproduce la canción «" + q + "» en la app de música instalada (YouTube Music, Spotify o YouTube)",
                    "No tengo permiso para ver tu música; la busco en internet…");
                return "Falta el permiso de Música (mira Permisos) para buscar tus canciones";
            }
            String res = Music.playLocal(c, q);
            if (res != null) return res;
            if (ai) return agent(c, "Reproduce la canción «" + q + "» en la app de música instalada (YouTube Music, Spotify o YouTube)",
                "No la tengo descargada; la busco en internet…");
            String yq = Music.cleanQuery(q);
            return open(c, new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(yq))),
                "No la tengo descargada; la busco en YouTube");
        }

        if (has(o, "hora")) {
            return "Son las " + new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date());
        }
        if (o.startsWith("abre ") || o.startsWith("abrir ") || o.startsWith("abreme ")) {
            String rest = o.substring(o.indexOf(' ') + 1).trim();
            String name = rest.split(" y ")[0].trim();
            if (name.startsWith("la ") || name.startsWith("el ")) name = name.substring(3);
            boolean scroll = rest.contains(" y baja") || rest.contains(" y scroll") || rest.contains(" y pasa");
            if (ai && rest.contains(" y ") && !scroll) return agent(c, raw);
            Intent i = findApp(c, name);
            if (i == null) return "No encontré la app «" + name + "»";
            String r = open(c, i, "Abriendo " + name);
            if (scroll) {
                if (s == null) return r + ", pero para bajar falta el permiso de Accesibilidad";
                s.scroll(count, 6000, gap, true);
                return "Abriendo " + name + " y bajando";
            }
            return r;
        }

        // Frases largas: las entiende la IA
        if (ai && o.split(" ").length > 4) return agent(c, raw);

        // --- Lo que necesita el servicio de Accesibilidad ---
        boolean up = has(o, "sube") || has(o, "subir");
        boolean down = has(o, "baja") || has(o, "bajar") || has(o, "scroll") || has(o, "desliza") || has(o, "pasa");
        boolean home = has(o, "inicio") || has(o, "home");
        boolean back = has(o, "volver") || has(o, "vuelve") || has(o, "regresa");
        boolean recents = has(o, "recientes");
        boolean notif = has(o, "notificaciones");
        boolean shot = has(o, "captura") || has(o, "pantallazo");
        boolean lock = has(o, "bloquea") || has(o, "bloquear");
        String dir = null;
        for (String d : new String[]{"adelante", "atras", "izquierda", "derecha"})
            if (has(o, d)) { dir = d; break; }

        if (up || down || home || back || recents || notif || shot || lock || dir != null) {
            if (s == null) return NEED_ACCESS;
            if (home) { s.home(); return "Inicio"; }
            if (back) { s.back(); return "Atrás"; }
            if (recents) { s.recents(); return "Apps recientes"; }
            if (notif) { s.notifications(); return "Notificaciones"; }
            if (shot) {
                if (Build.VERSION.SDK_INT < 28) return "Tu Android no permite capturas desde Jarvis";
                return s.screenshot() ? "Captura hecha" : "No pude hacer la captura";
            }
            if (lock) {
                if (Build.VERSION.SDK_INT < 28) return "Tu Android no permite bloquear desde Jarvis";
                return s.lock() ? "Pantalla bloqueada" : "No pude bloquear";
            }
            if (up) { s.scroll(count, d1, gap, false); return typed ? "Subiendo en 4 s: cambia a la app" : "Subiendo"; }
            if (down) { s.scroll(count, d1, gap, true); return typed ? "Bajando en 4 s: cambia a la app" : "Bajando"; }
            s.move(dir, d2);
            return typed ? "Moviéndome " + dir + " en 5 s: cambia al juego" : "Moviéndome " + dir;
        }
        if (ai) return agent(c, raw);
        return "No entendí «" + raw.trim() + "». Mira la lista de comandos, o pon tu clave de Gemini en Ajustes para que entienda cualquier orden.";
    }

    private static final Random RND = new Random();
    private static String pick(String... a) { return a[RND.nextInt(a.length)]; }

    /** Charla básica sin IA. Devuelve null si no es charla. */
    private static String smallTalk(Context c, String o) {
        if (o.equals("desactivate") || o.equals("desactiva") || has(o, "apagate") || has(o, "duermete")
            || has(o, "deja de escuchar") || has(o, "no me escuches")) {
            c.stopService(new Intent(c, WakeService.class));
            return "Listo, me desactivo. Para volver a activarme, enciende el interruptor en la app";
        }
        if (has(o, "no hables") || has(o, "callate") || o.equals("silencio")) {
            Prefs.setSpeak(c, false);
            return "Está bien, me callo. Escribe «habla» o actívalo en Ajustes para que vuelva a hablar";
        }
        if (o.equals("habla") || has(o, "hablame") || has(o, "puedes hablar")) {
            Prefs.setSpeak(c, true);
            return "Aquí estoy, ya puedo hablar";
        }
        if (has(o, "gracias") || has(o, "thanks")) return pick("De nada", "Con gusto", "Para eso estoy", "Un placer");
        if (has(o, "buenos dias")) return "Buenos días, ¿en qué te ayudo?";
        if (has(o, "buenas tardes")) return "Buenas tardes, ¿en qué te ayudo?";
        if (has(o, "buenas noches")) return "Buenas noches, ¿en qué te ayudo?";
        if (has(o, "hola") || has(o, "buenas") || has(o, "hey") || has(o, "hello")) return pick("Hola, ¿en qué te ayudo?", "Hola, dime", "Aquí estoy, dime");
        if (has(o, "como estas") || has(o, "que tal") || has(o, "como andas")) return "Todo en orden y listo para ayudarte";
        if (has(o, "quien eres") || has(o, "como te llamas") || has(o, "que eres")) return "Soy Jarvis, tu asistente en el celular";
        if (has(o, "que puedes hacer") || o.equals("ayuda") || has(o, "ayudame")) {
            return "Puedo abrir apps, buscar, poner música, alarmas, llamadas, mapas y, con la IA, casi cualquier cosa. En la pantalla principal tienes la lista de comandos";
        }
        if (has(o, "adios") || has(o, "chao") || has(o, "hasta luego") || has(o, "nos vemos")) return pick("Hasta luego", "Nos vemos", "Chao, aquí estaré");
        if (has(o, "buen trabajo") || has(o, "bien hecho") || has(o, "genial") || has(o, "excelente")) return pick("Gracias", "Me alegra servirte", "Para eso estoy");
        if (has(o, "chiste")) {
            return pick("¿Qué le dice un zero a un ocho? Bonito cinturón.",
                "¿Por qué los programadores confunden Halloween con Navidad? Porque 31 de octubre es igual a 25 de diciembre.",
                "¿Qué hace una abeja en el gimnasio? Zumba.",
                "Mi celular y yo tenemos mucho en común: los dos nos quedamos sin batería a la mitad del día.");
        }
        return null;
    }

    private static String agent(Context c, String raw) { return agent(c, raw, "Entendido, voy a encargarme…"); }

    private static String agent(Context c, String goal, String msg) {
        if (JarvisService.instance == null) return NEED_ACCESS;
        if (Agent.running) return "Ya estoy haciendo una tarea. Di «para» para cancelarla.";
        Agent.start(c, goal.trim());
        return msg;
    }

    private static String timer(Context c, String o) {
        int secs = 0;
        Matcher m = Pattern.compile("(\\d+)\\s*(segundos?|seg|minutos?|min|horas?)").matcher(o);
        while (m.find()) {
            int n = Integer.parseInt(m.group(1));
            String u = m.group(2);
            secs += u.startsWith("h") ? n * 3600 : (u.startsWith("m") ? n * 60 : n);
        }
        if (o.contains("media hora")) secs += 1800;
        if (secs <= 0) return "¿De cuánto? Di por ejemplo: temporizador de 10 minutos";
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, secs)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true).putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis");
        String t = (secs >= 3600 ? (secs / 3600) + " h " : "") + ((secs % 3600) / 60 > 0 ? ((secs % 3600) / 60) + " min " : "")
            + (secs % 60 > 0 ? (secs % 60) + " s" : "");
        return open(c, i, "Temporizador de " + t.trim());
    }

    private static String alarm(Context c, String o) {
        Matcher m = Pattern.compile("(?:a las|a la|para las|para la)\\s*(\\d{1,2})(?:[:.\\s]?(\\d{2}))?").matcher(o);
        if (!m.find()) return "¿A qué hora? Di por ejemplo: alarma a las 6:30";
        int h = Integer.parseInt(m.group(1));
        int min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        String after = o.substring(m.end());
        if (m.group(2) == null) {
            if (after.startsWith(" y media")) min = 30;
            else if (after.startsWith(" y cuarto")) min = 15;
            else if (after.startsWith(" menos cuarto")) { h -= 1; min = 45; }
        }
        boolean pm = o.contains("tarde") || o.contains("noche") || o.contains(" pm") || o.contains("p m");
        if (pm && h < 12) h += 12;
        if (h < 0 || h > 23 || min > 59) return "Esa hora no es válida";
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, min).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis");
        return open(c, i, "Alarma puesta a las " + h + ":" + (min < 10 ? "0" : "") + min);
    }

    private static String call(Context c, String rest) {
        String digits = rest.replaceAll("[^0-9]", "");
        String number;
        String who;
        if (digits.length() >= 7 && rest.replaceAll("[0-9 .\\-]", "").isEmpty()) { number = digits; who = digits; }
        else {
            if (!Contacts.hasPermission(c)) return "Falta el permiso de Contactos (mira Permisos) para llamar por nombre";
            number = Contacts.findNumber(c, rest);
            who = rest;
            if (number == null) return "No encontré a «" + rest + "» en tus contactos";
        }
        return open(c, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))),
            "Abriendo el marcador para llamar a " + who + ". Toca el botón verde");
    }

    private static String mensajeContacto(Context c, String[] ot, String[] rt) {
        if (!Contacts.hasPermission(c)) return "Falta el permiso de Contactos (mira Permisos) para escribir por nombre";
        for (int k = 1; k <= 3 && 1 + k < ot.length; k++) {
            StringBuilder name = new StringBuilder();
            for (int j = 2; j < 2 + k; j++) name.append(ot[j]).append(' ');
            String number = Contacts.findNumber(c, name.toString().trim());
            if (number == null) continue;
            StringBuilder txt = new StringBuilder();
            for (int j = 2 + k; j < rt.length; j++) txt.append(rt[j]).append(' ');
            Uri u = Uri.parse("https://wa.me/" + Contacts.forWhatsApp(number) + "?text=" + Uri.encode(txt.toString().trim()));
            return open(c, new Intent(Intent.ACTION_VIEW, u), "Mensaje listo para " + name.toString().trim() + ": revisa y toca Enviar");
        }
        return "No encontré ese contacto. Di: mensaje a, el nombre y el texto";
    }

    private static String mensaje(Context c, String o0, String raw) {
        String[] ot = o0.split("\\s+");
        String[] rt = raw.trim().split("\\s+");
        if (ot.length > 2 && ot[1].equals("a") && rt.length == ot.length) return mensajeContacto(c, ot, rt);
        StringBuilder num = new StringBuilder();
        int i = 1;
        while (i < ot.length) {
            String t = ot[i].replaceAll("[.,\\-]", "");
            if (!t.matches("\\d+")) break;
            num.append(t);
            i++;
        }
        if (num.length() < 8 || rt.length != ot.length)
            return "Di: mensaje, el número con código de país (sin +) y el texto";
        StringBuilder txt = new StringBuilder();
        for (int k = i; k < rt.length; k++) txt.append(rt[k]).append(' ');
        Uri u = Uri.parse("https://wa.me/" + num + "?text=" + Uri.encode(txt.toString().trim()));
        return open(c, new Intent(Intent.ACTION_VIEW, u), "Mensaje listo: revisa y toca Enviar");
    }

    private static String open(Context c, Intent i, String ok) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); return ok; }
        catch (Exception e) { return "Android no me dejó abrirlo. Activa «Mostrar sobre otras apps» en Permisos."; }
    }

    static Intent findApp(Context c, String name) {
        PackageManager pm = c.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = pm.queryIntentActivities(q, 0);
        String want = squash(name);
        if (want.length() < 2) return null;
        ResolveInfo best = null;
        for (ResolveInfo r : l) {
            String label = squash(r.loadLabel(pm).toString());
            if (label.equals(want)) { best = r; break; }
            if (best == null && label.length() > 2 && (label.contains(want) || want.contains(label))) best = r;
        }
        if (best == null) return null;
        return pm.getLaunchIntentForPackage(best.activityInfo.packageName);
    }

    private static String torch(Context c, boolean on) {
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) { cm.setTorchMode(id, on); return on ? "Linterna encendida" : "Linterna apagada"; }
            }
            return "Este celular no tiene linterna";
        } catch (Exception e) { return "No pude usar la linterna"; }
    }
}
