package com.jarvis.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Cerebro: mira la pantalla, le pregunta a Gemini qué hacer y lo ejecuta paso a paso. */
public class Agent {
    interface Ui { void update(String msg, boolean running); }

    static volatile boolean running = false;
    static volatile boolean cancel = false;
    static volatile Ui ui;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final int MAX_STEPS = 15;
    private static final Pattern RISKY = Pattern.compile(
        "(?i)\\b(enviar|send|pagar|pay|comprar|buy|publicar|post|eliminar|borrar|delete|transferir|transfer|confirmar|confirm|llamar|call|marcar)\\b");
    private static final Pattern SENSITIVE_PKG = Pattern.compile(
        "(?i)(bank|banco|bancolombia|davivienda|nequi|daviplata|paypal|wallet|spay|bbva|nubank|binance|authenticator|password)");
    private static final Pattern MESSAGING_PKG = Pattern.compile(
        "(?i)(whatsapp|telegram|messaging|\\.mms|sms|messenger|thoughtcrime|gmail|\\.gm$|mail|outlook)");

    static class ApiError extends Exception { ApiError(String m) { super(m); } }

    static boolean hasKey(Context c) { return !Prefs.apiKey(c).isEmpty(); }
    static void stop() { cancel = true; }

    static boolean start(Context ctx, final String goal) {
        if (running) return false;
        final Context c = ctx.getApplicationContext();
        running = true;
        cancel = false;
        new Thread(() -> {
            try { loop(c, goal); }
            catch (Throwable t) { report(c, "Error inesperado: " + t.getMessage(), true); }
            finally { running = false; push(null, false); }
        }, "jarvis-agent").start();
        return true;
    }

    // ------------------------------------------------------------------ bucle
    private static void loop(Context c, String goal) {
        List<String> hist = new ArrayList<>();
        String apps = installedApps(c);
        for (int step = 1; step <= MAX_STEPS; step++) {
            if (cancel) { report(c, "Cancelado", true); return; }
            JarvisService s = JarvisService.instance;
            if (s == null) { report(c, "Falta el permiso de Accesibilidad", true); return; }
            AccessibilityNodeInfo root = s.getRootInActiveWindow();
            String pkg = (root != null && root.getPackageName() != null) ? root.getPackageName().toString() : "?";
            if (SENSITIVE_PKG.matcher(pkg).find()) {
                report(c, "Me detengo: esta app parece de pagos, banco o contraseñas.", true);
                return;
            }
            List<AccessibilityNodeInfo> nodes = new ArrayList<>();
            String screen = describe(c, root, nodes);
            push("Paso " + step + "/" + MAX_STEPS + ": mirando la pantalla…", true);
            String img = b64(s.screenshot(3000));
            if (cancel) { report(c, "Cancelado", true); return; }

            JSONObject a;
            try { a = ask(c, goal, pkg, screen, hist, img, apps); }
            catch (ApiError e) { report(c, e.getMessage(), true); return; }
            if (a == null) { hist.add(step + ". (respuesta inválida de la IA)"); sleep(1000); continue; }

            String act = a.optString("action", "").toLowerCase(Locale.ROOT).trim();
            String say = a.optString("say", "").trim();
            String target = a.optString("target", "").trim();
            String result = "ok";

            switch (act) {
                case "done":
                    report(c, say.isEmpty() ? "Listo" : say, true);
                    return;
                case "ask":
                    report(c, say.isEmpty() ? "Necesito más información" : say, true);
                    return;
                case "open_app": {
                    String name = a.optString("app", "");
                    Intent i = Commands.findApp(c, Commands.norm(name));
                    if (i == null) { result = "no encontré esa app en el celular"; break; }
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { c.startActivity(i); sleep(3000); } catch (Exception e) { result = "Android no me dejó abrirla"; }
                    break;
                }
                case "click": {
                    int idx = a.optInt("index", -1);
                    if (idx < 0 || idx >= nodes.size()) { result = "índice inválido"; break; }
                    AccessibilityNodeInfo n = nodes.get(idx);
                    String lab = label(n);
                    if (RISKY.matcher(target + " " + lab).find()) {
                        report(c, "Me detengo antes de «" + (lab.isEmpty() ? target : lab) + "». Tócalo tú si quieres continuar.", true);
                        return;
                    }
                    result = click(s, n) ? "ok" : "falló";
                    break;
                }
                case "tap": {
                    double x = a.optDouble("x", -1), y = a.optDouble("y", -1);
                    if (x < 0 || y < 0 || x > 1000 || y > 1000) { result = "coordenadas inválidas"; break; }
                    if (RISKY.matcher(target).find()) {
                        report(c, "Me detengo antes de «" + target + "». Tócalo tú si quieres continuar.", true);
                        return;
                    }
                    s.tap((float) (x / 1000.0), (float) (y / 1000.0));
                    break;
                }
                case "type": {
                    String text = a.optString("text", "");
                    int idx = a.optInt("index", -1);
                    AccessibilityNodeInfo f = (idx >= 0 && idx < nodes.size()) ? nodes.get(idx)
                        : (root != null ? root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) : null);
                    if (f == null) { result = "no encontré el campo de texto"; break; }
                    f.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    f.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    sleep(500);
                    Bundle b = new Bundle();
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
                    result = f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) ? "ok" : "falló (no es un campo de texto)";
                    break;
                }
                case "enter": {
                    AccessibilityNodeInfo r2 = s.getRootInActiveWindow();
                    AccessibilityNodeInfo f = r2 != null ? r2.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) : null;
                    if (MESSAGING_PKG.matcher(pkg).find()) result = "bloqueado en apps de mensajes: no pulso Enter ahí";
                    else if (f == null) result = "no hay campo enfocado: toca el botón de buscar";
                    else if (Build.VERSION.SDK_INT < 30) result = "Enter no disponible: toca el botón de buscar";
                    else result = f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())
                        ? "ok" : "falló: toca el botón de buscar";
                    break;
                }
                case "scroll": {
                    String d = a.optString("direction", "down").toLowerCase(Locale.ROOT);
                    if (d.equals("up")) s.swipe(0.5f, 0.25f, 0.5f, 0.75f, 300, 0);
                    else if (d.equals("left")) s.swipe(0.2f, 0.5f, 0.8f, 0.5f, 300, 0);
                    else if (d.equals("right")) s.swipe(0.8f, 0.5f, 0.2f, 0.5f, 300, 0);
                    else s.swipe(0.5f, 0.75f, 0.5f, 0.25f, 300, 0);
                    break;
                }
                case "back": s.back(); break;
                case "home": s.home(); break;
                case "wait": break;
                default: result = "acción desconocida";
            }

            String detail = act + (target.isEmpty() ? "" : " «" + target + "»")
                + (act.equals("type") ? " \"" + a.optString("text", "") + "\"" : "")
                + (act.equals("open_app") ? " " + a.optString("app", "") : "");
            hist.add(step + ". " + detail + " -> " + result);
            push("Paso " + step + ": " + (say.isEmpty() ? detail : say), true);
            sleep(act.equals("scroll") ? 1200 : 1800);
        }
        report(c, "Llegué al límite de pasos sin terminar. Dime qué falta.", true);
    }

    // ------------------------------------------------------------ pantalla
    private static String describe(Context c, AccessibilityNodeInfo root, List<AccessibilityNodeInfo> out) {
        if (root == null) return "(no pude leer la pantalla; usa la captura)";
        int w = c.getResources().getDisplayMetrics().widthPixels;
        int h = c.getResources().getDisplayMetrics().heightPixels;
        StringBuilder sb = new StringBuilder();
        walk(root, out, sb, w, h, 0);
        return sb.length() == 0 ? "(no hay elementos con texto; usa la captura)" : sb.toString();
    }

    private static void walk(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> out, StringBuilder sb, int w, int h, int depth) {
        if (n == null || out.size() >= 70 || depth > 30) return;
        if (n.isVisibleToUser()) {
            String lab = label(n);
            if (!lab.isEmpty() || n.isEditable()) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (!r.isEmpty()) {
                    int x = Math.max(0, Math.min(1000, r.centerX() * 1000 / Math.max(1, w)));
                    int y = Math.max(0, Math.min(1000, r.centerY() * 1000 / Math.max(1, h)));
                    sb.append(out.size()).append(": ")
                      .append(n.isEditable() ? "CAMPO" : (n.isClickable() ? "BOTON" : "TEXTO"))
                      .append(n.isScrollable() ? "(scroll)" : "")
                      .append(" \"").append(lab).append("\" @").append(x).append(',').append(y).append('\n');
                    out.add(n);
                }
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), out, sb, w, h, depth + 1);
    }

    private static String label(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if ((t == null || t.length() == 0) && Build.VERSION.SDK_INT >= 26) t = n.getHintText();
        if (t == null || t.length() == 0) return "";
        String s = t.toString().replace('\n', ' ').trim();
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private static boolean click(JarvisService s, AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = n;
        for (int up = 0; t != null && up < 5; up++) {
            if (t.isClickable() && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            t = t.getParent();
        }
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        s.tapPx(r.centerX(), r.centerY());
        return true;
    }

    private static String installedApps(Context c) {
        PackageManager pm = c.getPackageManager();
        List<ResolveInfo> l = pm.queryIntentActivities(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Set<String> names = new LinkedHashSet<>();
        for (ResolveInfo r : l) names.add(r.loadLabel(pm).toString());
        StringBuilder sb = new StringBuilder();
        int k = 0;
        for (String n : names) { if (k++ >= 150) break; sb.append(n).append(", "); }
        return sb.toString();
    }

    private static String b64(Bitmap bm) {
        if (bm == null) return null;
        int w = bm.getWidth(), h = bm.getHeight();
        float sc = 800f / Math.max(w, h);
        if (sc < 1f) bm = Bitmap.createScaledBitmap(bm, Math.max(1, (int) (w * sc)), Math.max(1, (int) (h * sc)), true);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 60, bo);
        return Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
    }

    // ---------------------------------------------------------------- Gemini
    private static final String SYSTEM =
        "You control an Android phone through accessibility actions to accomplish the user's goal. "
        + "Each turn you receive: the foreground app package, a numbered list of on-screen elements "
        + "(index, kind, label, and center position @x,y in a 0-1000 grid), the history of your previous actions, "
        + "and usually a screenshot. Reply ONLY with one JSON object, no markdown.\n"
        + "Actions:\n"
        + "{\"action\":\"open_app\",\"app\":\"<name from the installed apps list>\"}\n"
        + "{\"action\":\"click\",\"index\":N,\"target\":\"what you click\"}\n"
        + "{\"action\":\"tap\",\"x\":0-1000,\"y\":0-1000,\"target\":\"what you tap\"}  (use when the element is only visible in the screenshot)\n"
        + "{\"action\":\"type\",\"index\":N,\"text\":\"...\"}  (index of a CAMPO; omit to use the focused field)\n"
        + "{\"action\":\"enter\"}  (submit a search from the keyboard)\n"
        + "{\"action\":\"scroll\",\"direction\":\"up|down|left|right\"}\n"
        + "{\"action\":\"back\"} {\"action\":\"home\"} {\"action\":\"wait\"}\n"
        + "{\"action\":\"done\",\"say\":\"short Spanish sentence\"} when the goal is achieved\n"
        + "{\"action\":\"ask\",\"say\":\"short Spanish sentence\"} when you need information or the user must confirm something\n"
        + "Rules: one action per turn. You may add \"say\" (short Spanish) to any action. "
        + "To search inside an app: open it, click its search icon or field, type the query, then enter or click the search button. "
        + "To watch a video, open the most relevant result and then finish with done. "
        + "NEVER press buttons that send, post, publish, pay, buy, delete, confirm or place calls; use ask instead and let the user do it. "
        + "Never enter passwords or personal data. If the screen did not change after an action, try something different; "
        + "do not repeat a failing action more than twice. Finish with done as soon as the goal is visibly achieved. "
        + "If the goal is only a question or conversation that needs no phone action (math, facts, advice, translations), "
        + "do not touch the phone: reply immediately with done and put the whole answer in say (short, in Spanish).";

    private static JSONObject ask(Context c, String goal, String pkg, String screen,
                                  List<String> hist, String img, String apps) throws ApiError {
        String key = Prefs.apiKey(c);
        if (key.isEmpty()) throw new ApiError("Falta la clave de Gemini en Ajustes");
        try {
            StringBuilder p = new StringBuilder();
            p.append("GOAL: ").append(goal).append("\n\n");
            p.append("INSTALLED APPS: ").append(apps).append("\n\n");
            p.append("FOREGROUND APP PACKAGE: ").append(pkg).append("\n\n");
            p.append("ON-SCREEN ELEMENTS:\n").append(screen).append("\n");
            p.append("PREVIOUS ACTIONS:\n");
            if (hist.isEmpty()) p.append("(none yet)\n");
            for (String h : hist) p.append(h).append('\n');
            p.append("\nWhat is the next action? JSON only.");

            JSONArray parts = new JSONArray();
            parts.put(new JSONObject().put("text", p.toString()));
            if (img != null)
                parts.put(new JSONObject().put("inlineData",
                    new JSONObject().put("mimeType", "image/jpeg").put("data", img)));

            JSONObject body = new JSONObject();
            body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", SYSTEM))));
            body.put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)));
            body.put("generationConfig", new JSONObject().put("temperature", 0.2)
                .put("responseMimeType", "application/json"));

            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + Prefs.model(c) + ":generateContent");
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod("POST");
            con.setConnectTimeout(15000);
            con.setReadTimeout(60000);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("x-goog-api-key", key);
            con.setDoOutput(true);
            try (OutputStream os = con.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = con.getResponseCode();
            InputStream is = code < 400 ? con.getInputStream() : con.getErrorStream();
            String resp = read(is);
            if (code != 200) throw new ApiError(friendly(code, resp));

            String text = new JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text");
            int a = text.indexOf('{'), b = text.lastIndexOf('}');
            if (a < 0 || b <= a) return null;
            return new JSONObject(text.substring(a, b + 1));
        } catch (ApiError e) {
            throw e;
        } catch (java.io.IOException e) {
            throw new ApiError("No pude conectarme a internet o a Gemini");
        } catch (Exception e) {
            return null;
        }
    }

    private static String read(InputStream is) throws java.io.IOException {
        if (is == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    private static String friendly(int code, String resp) {
        String msg = "";
        try { msg = new JSONObject(resp).getJSONObject("error").optString("message", ""); } catch (Exception ignored) {}
        if (msg.length() > 120) msg = msg.substring(0, 120);
        switch (code) {
            case 400: return msg.toLowerCase(Locale.ROOT).contains("api key")
                ? "La clave de Gemini no es válida. Revísala en Ajustes." : "Gemini rechazó la petición: " + msg;
            case 401: case 403: return "La clave de Gemini no tiene permiso o no es válida. Revísala en Ajustes.";
            case 404: return "Ese modelo no existe. Cambia el modelo en Ajustes (ej: gemini-3.5-flash-lite).";
            case 429: return "Llegué al límite de uso de Gemini. Espera un minuto o prueba otro modelo en Ajustes.";
            default: return "Gemini respondió con error " + code + (msg.isEmpty() ? "" : ": " + msg);
        }
    }

    // ------------------------------------------------------------- utilidades
    private static void sleep(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (!cancel && System.currentTimeMillis() < end) {
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
        }
    }

    private static void push(final String msg, final boolean run) {
        main.post(() -> { Ui u = ui; if (u != null) u.update(msg, run); });
    }

    private static void report(final Context c, final String msg, boolean speak) {
        main.post(() -> {
            Toast.makeText(c, msg, Toast.LENGTH_LONG).show();
            Ui u = ui;
            if (u != null) u.update("Jarvis: " + msg, true);
        });
        if (speak) main.post(() -> Speaker.say(c, msg));
    }
}
