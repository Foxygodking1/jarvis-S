package com.jarvis.app;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private EditText et;
    private TextView tvStatus, tvResult, tvHint;
    private Switch sw;
    private View glow;
    private ObjectAnimator pulse;
    private boolean suppress = false;
    private final View[] setup = new View[7];
    private View btnStop;

    private static final String[][] CMDS = {
        {"🚀  Abrir apps", "abre tiktok  ·  abre whatsapp", "Abre cualquier app instalada diciendo su nombre."},
        {"📜  Scroll", "baja  ·  sube  ·  abre tiktok y baja", "Desliza varias veces con una pausa entre cada una (se cambia en Ajustes). Si lo escribes en Jarvis, tienes 4 s para pasar a la otra app; por voz empieza casi al instante."},
        {"💬  Mensaje de WhatsApp", "mensaje 573001234567 hola, ya voy", "Escribe «mensaje», el número con código de país (sin +) y el texto. Abre WhatsApp con todo listo y tú tocas Enviar."},
        {"🎮  Mover en un juego", "adelante  ·  atrás  ·  izquierda  ·  derecha", "Arrastra el joystick virtual. Tienes 5 s para cambiar al juego si lo escribes. Ajusta dónde está el joystick en Ajustes."},
        {"🔎  Buscar en Google", "busca recetas de arepa", "Abre la búsqueda en el navegador."},
        {"🔦  Linterna", "enciende la linterna  ·  apaga la linterna", "Usa el flash del celular."},
        {"🔊  Volumen", "sube el volumen  ·  baja el volumen", "Cambia el volumen multimedia."},
        {"🕒  Hora", "qué hora es", "Te la dice (y la lee en voz alta si está activado)."},
        {"📱  Botones del sistema", "inicio  ·  volver  ·  recientes  ·  notificaciones  ·  captura  ·  bloquea", "Necesitan el permiso de Accesibilidad. Captura y bloqueo requieren Android 9 o superior."},
        {"🧠  Cualquier otra cosa (con IA)", "busca un video de Vegeta en TikTok\npon música de Soda Stereo en YouTube\nentra a Instagram y abre mis mensajes", "Jarvis mira la pantalla (texto y captura, que se envían a Google Gemini), decide qué tocar y lo hace paso a paso, hasta 15 pasos. Se detiene antes de enviar, pagar, comprar, publicar o borrar, y no entra a apps de bancos. Di «para» o toca «Detener tarea» para cancelar. Necesita la clave de Gemini en Ajustes."},
        {"🎵  Música del celular", "pon Bohemian Rhapsody\npon música de Soda Stereo\npausa  ·  continúa  ·  siguiente canción", "Busca en las canciones descargadas en tu celular y las reproduce con tu app de música. Si no la tienes y hay IA, la busca en internet. Necesita el permiso de Música."},
        {"⏰  Alarmas y temporizadores", "alarma a las 6:30\ntemporizador de 10 minutos", "Los pone directo en la app de reloj."},
        {"📞  Llamadas y contactos", "llama a mamá\nllama al 3001234567\nmensaje a Juan hola, ya voy", "Abre el marcador (tú tocas el botón verde) o WhatsApp con el texto listo (tú tocas Enviar). Por nombre necesita el permiso de Contactos."},
        {"🗺️  Mapas", "llévame a la Plaza de Bolívar", "Abre la ruta en tu app de mapas."},
        {"🔋  Estado", "batería  ·  qué día es  ·  qué hora es", "Te responde en voz alta si está activado."},
        {"💬  Conversar", "gracias  ·  hola  ·  quién eres\ncuéntame un chiste\ndesactívate  ·  no hables  ·  habla", "Responde a lo básico sin IA. «Desactívate» apaga la escucha por voz (para volver a activarla enciendes el interruptor). Con la IA también responde preguntas, por ejemplo «cuánto es 15 por 12»."},
        {"✋  Parar", "para", "Cancela los deslizamientos y movimientos que estén pendientes."},
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        et = findViewById(R.id.etCmd);
        tvStatus = findViewById(R.id.tvStatus);
        tvResult = findViewById(R.id.tvResult);
        tvHint = findViewById(R.id.tvHint);
        sw = findViewById(R.id.swWake);
        glow = findViewById(R.id.orbGlow);
        btnStop = findViewById(R.id.btnStopAgent);
        btnStop.setOnClickListener(v -> { Agent.stop(); toast("Cancelando…"); });

        findViewById(R.id.btnSettings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.orb).setOnClickListener(v -> talk());
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        et.setOnEditorActionListener((v, id, e) -> { send(); return true; });
        sw.setOnCheckedChangeListener((v, on) -> {
            if (suppress) return;
            if (on) onWakeRequested(); else stopWake();
        });

        addSetup(0, "Accesibilidad", "Para tocar y deslizar la pantalla. En la lista busca «Jarvis» y enciéndelo.",
            () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        addSetup(1, "Micrófono", "Para la activación por voz.",
            () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11));
        addSetup(2, "Mostrar sobre otras apps", "Android lo exige para que Jarvis abra apps desde segundo plano. También muestra el puntito de escucha.",
            () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        addSetup(3, "Notificaciones", "Para mostrar el aviso «Jarvis está escuchando» y poder detenerlo.",
            () -> { if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 12); });

        addSetup(4, "Cerebro (IA Gemini)", "Clave gratis de Google para entender cualquier orden. Se pone en Ajustes.",
            () -> startActivity(new Intent(this, SettingsActivity.class)));

        addSetup(5, "Música del celular", "Para buscar y reproducir canciones descargadas.",
            () -> requestPermissions(new String[]{Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE}, 13));
        addSetup(6, "Contactos", "Para «llama a mamá» o «mensaje a Juan».",
            () -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, 14));

        LinearLayout list = findViewById(R.id.listCommands);
        for (String[] c : CMDS) {
            View v = getLayoutInflater().inflate(R.layout.item_command, list, false);
            ((TextView) v.findViewById(R.id.cmdTitle)).setText(c[0]);
            ((TextView) v.findViewById(R.id.cmdExample)).setText(c[1]);
            ((TextView) v.findViewById(R.id.cmdDesc)).setText(c[2]);
            list.addView(v);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        btnStop.setVisibility(Agent.running ? View.VISIBLE : View.GONE);
        Agent.ui = (msg, run) -> {
            if (msg != null) tvResult.setText(msg);
            btnStop.setVisibility(run ? View.VISIBLE : View.GONE);
        };
    }
    @Override protected void onPause() { super.onPause(); updatePulse(false); Agent.ui = null; }

    private void addSetup(int i, String title, String desc, Runnable action) {
        LinearLayout box = findViewById(R.id.setupBox);
        View v = getLayoutInflater().inflate(R.layout.item_setup, box, false);
        ((TextView) v.findViewById(R.id.tvSetupTitle)).setText(title);
        ((TextView) v.findViewById(R.id.tvSetupDesc)).setText(desc);
        v.findViewById(R.id.btnSetup).setOnClickListener(x -> action.run());
        setup[i] = v;
        box.addView(v);
    }

    private boolean micOk() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    private boolean notifOk() {
        return Build.VERSION.SDK_INT < 33
            || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private void refresh() {
        boolean on = WakeService.running;
        String w = Prefs.wakeWord(this);
        tvStatus.setText(on ? "● Escuchando «" + w + "»" : "○ En espera");
        tvStatus.setTextColor(on ? 0xFF2EE59D : 0xFF8A94B8);
        tvHint.setText(on ? "Di «" + w + "» y tu orden" : "Toca para hablar");
        suppress = true; sw.setChecked(on); suppress = false;
        updatePulse(on);
        boolean[] ok = {JarvisService.instance != null, micOk(), Settings.canDrawOverlays(this), notifOk(), Agent.hasKey(this),
            Music.hasPermission(this), Contacts.hasPermission(this)};
        for (int i = 0; i < setup.length; i++) {
            TextView st = setup[i].findViewById(R.id.tvSetupState);
            st.setText(ok[i] ? "✔" : "✖");
            st.setTextColor(ok[i] ? 0xFF2EE59D : 0xFFFF5C7A);
            setup[i].findViewById(R.id.btnSetup).setVisibility(ok[i] ? View.GONE : View.VISIBLE);
        }
    }

    private void updatePulse(boolean on) {
        if (on) {
            if (pulse == null) {
                pulse = ObjectAnimator.ofPropertyValuesHolder(glow,
                    PropertyValuesHolder.ofFloat("scaleX", 1f, 1.12f),
                    PropertyValuesHolder.ofFloat("scaleY", 1f, 1.12f));
                pulse.setDuration(1000);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.setRepeatMode(ValueAnimator.REVERSE);
            }
            if (!pulse.isStarted()) pulse.start();
        } else if (pulse != null) {
            pulse.cancel();
            glow.setScaleX(1f);
            glow.setScaleY(1f);
        }
    }

    private void onWakeRequested() {
        if (!micOk()) {
            ArrayList<String> p = new ArrayList<>();
            p.add(Manifest.permission.RECORD_AUDIO);
            if (!notifOk()) p.add(Manifest.permission.POST_NOTIFICATIONS);
            requestPermissions(p.toArray(new String[0]), 10);
            return;
        }
        startWake();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 10) {
            if (micOk()) startWake();
            else { toast("Sin micrófono no puedo escucharte"); refresh(); }
        } else refresh();
    }

    private void startWake() {
        if (!Settings.canDrawOverlays(this))
            toast("Recomendado: activa «Mostrar sobre otras apps» en Permisos, o Android puede bloquear que abra apps desde segundo plano");
        try { startForegroundService(new Intent(this, WakeService.class)); }
        catch (Exception e) { toast("Android no me dejó activar la escucha: " + e.getMessage()); }
        tvStatus.postDelayed(this::refresh, 700);
    }

    private void stopWake() {
        stopService(new Intent(this, WakeService.class));
        tvStatus.postDelayed(this::refresh, 300);
    }

    private void talk() {
        if (WakeService.running) { toast("Ya te estoy escuchando: di «" + Prefs.wakeWord(this) + "» y tu orden"); return; }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.lang(this));
        try { startActivityForResult(i, 1); }
        catch (Exception e) { toast("Tu celular no tiene reconocimiento de voz"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req == 1 && res == RESULT_OK && d != null) {
            ArrayList<String> r = d.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (r != null && !r.isEmpty()) exec(r.get(0));
        }
    }

    private void send() {
        String t = et.getText().toString();
        et.setText("");
        exec(t);
    }

    private void exec(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String r = Commands.run(this, raw, true);
        tvResult.setText("Tú: " + raw.trim() + "\nJarvis: " + r);
        Speaker.say(this, r);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
