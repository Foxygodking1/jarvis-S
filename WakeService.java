package com.jarvis.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Escucha en segundo plano y solo actúa cuando oye la palabra de activación. */
public class WakeService extends Service {
    public static volatile boolean running = false;
    static final String CH = "jarvis_wake";
    static final String STOP = "com.jarvis.app.STOP";
    private static final List<String> VARIANTS = Arrays.asList(
        "jarvis", "yarvis", "charvis", "jarbis", "garvis", "jarvi", "yarbis", "harvis", "yarvi", "jarvics");

    private final Handler h = new Handler(Looper.getMainLooper());
    private SpeechRecognizer rec;
    private boolean alive = false, awake = false, paused = false;
    private BroadcastReceiver screenRx;
    private long awakeUntil = 0;
    private View dot;
    private WindowManager wm;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && STOP.equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (alive) return START_NOT_STICKY;
        try { startFg(); }
        catch (Exception e) {
            Toast.makeText(this, "Android no me dejó activar la escucha: " + e.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        alive = true;
        running = true;
        registerScreen();
        showDot();
        listen();
        return START_NOT_STICKY;
    }

    private void startFg() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Jarvis escuchando", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, WakeService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2,
            new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis está escuchando")
            .setContentText("Di «" + Prefs.wakeWord(this) + "» y una orden")
            .setContentIntent(open)
            .addAction(R.drawable.ic_stat, "Detener", stop)
            .setOngoing(true)
            .build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else
            startForeground(1, n);
    }

    private void listen() {
        if (!alive) return;
        if (Prefs.saver(this) && !((PowerManager) getSystemService(POWER_SERVICE)).isInteractive()) { paused = true; return; }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Este celular no tiene reconocimiento de voz", Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }
        if (awake && System.currentTimeMillis() > awakeUntil) { awake = false; setDot(false); }
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(this);
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float v) {}
                @Override public void onBufferReceived(byte[] b) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle b) {}
                @Override public void onEvent(int t, Bundle b) {}
                @Override public void onError(int e) {
                    if (!alive) return;
                    if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        Toast.makeText(WakeService.this, "Falta el permiso de micrófono", Toast.LENGTH_LONG).show();
                        stopSelf();
                        return;
                    }
                    boolean quiet = (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
                    if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) rec.cancel();
                    h.postDelayed(WakeService.this::listen, quiet ? 200 : 1500);
                }
                @Override public void onResults(Bundle b) {
                    if (!alive) return;
                    handle(b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    h.postDelayed(WakeService.this::listen, 200);
                }
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.lang(this));
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try { rec.startListening(i); }
        catch (Exception e) { h.postDelayed(this::listen, 1500); }
    }

    private void handle(ArrayList<String> r) {
        if (r == null || r.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (awake && now <= awakeUntil) {          // ya me llamaste: lo que sigue es la orden
            awake = false; setDot(false);
            String t = r.get(0);
            String after = afterWake(t);
            exec(after != null ? after : t);
            return;
        }
        awake = false; setDot(false);
        for (String t : r) {
            String after = afterWake(t);
            if (after == null) continue;
            if (!after.isEmpty()) exec(after);
            else {
                awake = true; awakeUntil = now + 8000; setDot(true);
                Toast.makeText(this, "Dime…", Toast.LENGTH_SHORT).show();
                Speaker.say(this, "Dime");
            }
            return;
        }
    }

    /** Devuelve lo que se dijo después de la palabra de activación, o null si no se dijo. */
    private String afterWake(String t) {
        String[] rt = t.trim().split("\\s+");
        String wake = Commands.norm(Prefs.wakeWord(this)).replaceAll("[^a-z0-9 ]", " ").trim();
        String[] wt = wake.isEmpty() ? new String[]{"jarvis"} : wake.split("\\s+");
        for (int i = 0; i + wt.length <= rt.length; i++) {
            boolean ok = true;
            for (int j = 0; j < wt.length; j++) {
                String tok = Commands.norm(rt[i + j]).replaceAll("[^a-z0-9]", "");
                boolean same = tok.equals(wt[j]) || (wt.length == 1 && wt[0].equals("jarvis") && VARIANTS.contains(tok));
                if (!same) { ok = false; break; }
            }
            if (ok) {
                StringBuilder sb = new StringBuilder();
                for (int k = i + wt.length; k < rt.length; k++) sb.append(rt[k]).append(' ');
                return sb.toString().trim();
            }
        }
        return null;
    }

    /** Ahorro de batería: no escucha con la pantalla apagada. */
    private void registerScreen() {
        screenRx = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                if (!alive) return;
                if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                    if (paused) { paused = false; h.removeCallbacksAndMessages(null); listen(); }
                } else if (Prefs.saver(WakeService.this)) {
                    paused = true;
                    h.removeCallbacksAndMessages(null);
                    if (rec != null) { try { rec.cancel(); } catch (Exception ignored) {} }
                    awake = false;
                    setDot(false);
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenRx, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenRx, f);
    }

    private void exec(String cmd) {
        String res = Commands.run(this, cmd, false);
        if (res.isEmpty()) return;
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
        Speaker.say(this, res);
    }

    private void showDot() {
        if (!Settings.canDrawOverlays(this)) return;
        try {
            float d = getResources().getDisplayMetrics().density;
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0xFF00E5FF);
            dot.setBackground(g);
            int s = (int) (10 * d);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(s, s,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.END;
            p.x = (int) (8 * d);
            p.y = (int) (4 * d);
            wm.addView(dot, p);
        } catch (Exception e) { dot = null; }
    }

    private void setDot(boolean amarillo) {
        if (dot == null) return;
        ((GradientDrawable) dot.getBackground()).setColor(amarillo ? 0xFFFFC400 : 0xFF00E5FF);
    }

    @Override public void onDestroy() {
        alive = false;
        running = false;
        h.removeCallbacksAndMessages(null);
        if (screenRx != null) { try { unregisterReceiver(screenRx); } catch (Exception ignored) {} screenRx = null; }
        if (rec != null) { try { rec.destroy(); } catch (Exception ignored) {} rec = null; }
        if (dot != null && wm != null) { try { wm.removeView(dot); } catch (Exception ignored) {} dot = null; }
        super.onDestroy();
    }
}
