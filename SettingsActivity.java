package com.jarvis.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.function.Consumer;

public class SettingsActivity extends Activity {
    private static final String[] LABELS = {"Español (Colombia)", "Español (España)", "Español (México)", "English (US)"};
    private static final String[] CODES = {"es-CO", "es-ES", "es-MX", "en-US"};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        watch((EditText) findViewById(R.id.etKey), Prefs.apiKey(this), v -> Prefs.setApiKey(this, v));
        watch((EditText) findViewById(R.id.etModel), Prefs.model(this), v -> Prefs.setModel(this, v));

        Switch speak = findViewById(R.id.swSpeak);
        speak.setChecked(Prefs.speak(this));
        speak.setOnCheckedChangeListener((v, on) -> Prefs.setSpeak(this, on));

        Switch saver = findViewById(R.id.swSaver);
        saver.setChecked(Prefs.saver(this));
        saver.setOnCheckedChangeListener((v, on) -> Prefs.setSaver(this, on));

        Spinner sp = findViewById(R.id.spLang);
        sp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, LABELS));
        String cur = Prefs.lang(this);
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(cur)) sp.setSelection(i);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { Prefs.setLang(SettingsActivity.this, CODES[pos]); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        EditText wake = findViewById(R.id.etWake);
        wake.setText(Prefs.wakeWord(this));
        wake.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable e) { Prefs.setWakeWord(SettingsActivity.this, e.toString()); }
        });

        bind(R.id.sbScrollCount, R.id.tvScrollCount, "scroll_count", 1, 20, 5, "Desliza %d veces");
        bind(R.id.sbScrollSecs, R.id.tvScrollSecs, "scroll_secs", 2, 15, 5, "Pausa de %d s entre deslizamientos");
        bind(R.id.sbJoyX, R.id.tvJoyX, "joy_x", 5, 60, 18, "Joystick horizontal: %d %%");
        bind(R.id.sbJoyY, R.id.tvJoyY, "joy_y", 40, 95, 72, "Joystick vertical: %d %%");

        findViewById(R.id.btnTestJoy).setOnClickListener(v -> {
            JarvisService s = JarvisService.instance;
            if (s == null) { Toast.makeText(this, "Activa primero el permiso de Accesibilidad", Toast.LENGTH_LONG).show(); return; }
            Toast.makeText(this, "Cambia al juego: me muevo en 5 s", Toast.LENGTH_LONG).show();
            s.move("adelante", 5000);
        });
    }

    private void watch(EditText et, String initial, final Consumer<String> save) {
        et.setText(initial);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable e) { save.accept(e.toString()); }
        });
    }

    private void bind(int sbId, int tvId, final String key, final int min, int max, int def, final String fmt) {
        SeekBar sb = findViewById(sbId);
        final TextView tv = findViewById(tvId);
        int v0 = Prefs.getInt(this, key, def);
        sb.setMax(max - min);
        sb.setProgress(v0 - min);
        tv.setText(String.format(Locale.getDefault(), fmt, v0));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                int v = p + min;
                Prefs.putInt(SettingsActivity.this, key, v);
                tv.setText(String.format(Locale.getDefault(), fmt, v));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
    }
}
