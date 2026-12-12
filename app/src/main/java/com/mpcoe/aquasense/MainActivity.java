package com.mpcoe.aquasense;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int POLL_MS = 5000;
    private static final String CH_ID = "water_alerts";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<WaterAI.Reading> history = new ArrayList<>();
    private final Random rnd = new Random();

    private GaugeView gTurb, gPh, gWqi;
    private TextView txtConn, txtStatus, txtWqi, txtFc, txtAnom, txtAdvice, txtDose, txtUpd;
    private TrendChartView chart;
    private SharedPreferences prefs;
    private int lastNotified = WaterAI.NORMAL;
    private long lastNotifyTime = 0;
    private double demoPhase = 0;
    private boolean running = false;
    private float lastNtu = Float.NaN, lastPh = Float.NaN;
    private long lastChange = 0;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            fetchOnce();
            ui.postDelayed(this, POLL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("aquasense", MODE_PRIVATE);

        gTurb = findViewById(R.id.gaugeTurb);
        gPh = findViewById(R.id.gaugePh);
        gWqi = findViewById(R.id.gaugeWqi);
        txtConn = findViewById(R.id.txtConn);
        txtStatus = findViewById(R.id.txtStatus);
        txtWqi = findViewById(R.id.txtWqiClass);
        txtFc = findViewById(R.id.txtForecast);
        txtAnom = findViewById(R.id.txtAnomaly);
        txtAdvice = findViewById(R.id.txtAdvice);
        txtDose = findViewById(R.id.txtDose);
        txtUpd = findViewById(R.id.txtUpdated);
        chart = findViewById(R.id.chart);

        gTurb.setup("Turbidity", "NTU", 0, 30);
        gPh.setup("pH", "pH units", 0, 14);
        gWqi.setup("WQI", "lower = better", 0, 150);
        gPh.setColor(Color.parseColor("#22C55E"));
        gWqi.setColor(Color.parseColor("#A78BFA"));

        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettings());
        createChannel();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (prefs.getString("token", "").isEmpty() && !prefs.getBoolean("demo", false)) {
            prefs.edit().putBoolean("demo", true).apply();   // first launch: demo until a token is set
        }
    }

    @Override protected void onResume() { super.onResume(); running = true; ui.post(poll); }
    @Override protected void onPause() { super.onPause(); running = false; ui.removeCallbacks(poll); }
    @Override protected void onDestroy() { super.onDestroy(); io.shutdownNow(); }

    // ------------------------------------------------------------------ data
    private void fetchOnce() {
        final boolean demo = prefs.getBoolean("demo", true);
        final String server = prefs.getString("server", "blynk.cloud");
        final String token = prefs.getString("token", "");
        io.execute(() -> {
            try {
                float[] v = demo ? simulate() : BlynkClient.fetch(server, token);
                ui.post(() -> onReading(v[0], v[1], demo));
            } catch (Exception e) {
                ui.post(() -> {
                    txtConn.setText("● Offline – " + e.getMessage());
                    txtConn.setTextColor(Color.parseColor("#EF4444"));
                });
            }
        });
    }

    /** Demo mode: realistic drifting signal with occasional spikes, so the app can be shown without hardware. */
    private float[] simulate() {
        demoPhase += 0.08;
        float ntu = (float) (4.0 + 3.2 * Math.sin(demoPhase) + rnd.nextGaussian() * 0.35);
        if (rnd.nextInt(40) == 0) ntu += 9 + rnd.nextFloat() * 6;
        float ph = (float) (7.2 + 0.5 * Math.sin(demoPhase / 2.7) + rnd.nextGaussian() * 0.05);
        return new float[]{Math.max(0.2f, ntu), ph};
    }

    private void onReading(float ntu, float ph, boolean demo) {
        history.add(new WaterAI.Reading(System.currentTimeMillis(), ntu, ph));
        if (history.size() > 500) history.remove(0);

        long nowMs = System.currentTimeMillis();
        if (ntu != lastNtu || ph != lastPh) { lastChange = nowMs; lastNtu = ntu; lastPh = ph; }
        long quietSec = (nowMs - lastChange) / 1000;
        if (demo) {
            txtConn.setText("● DEMO MODE (simulated sensor)");
            txtConn.setTextColor(Color.parseColor("#FACC15"));
        } else if (quietSec >= 30) {
            // Blynk answers, but the device has not sent a new value: ESP32 / simulator is off
            txtConn.setText("● Blynk connected – no new data for " + (quietSec >= 120 ? (quietSec / 60) + " min" : quietSec + " s")
                    + ". Turn on the ESP32 / simulator");
            txtConn.setTextColor(Color.parseColor("#FB923C"));
        } else {
            txtConn.setText("● Live from Blynk Cloud");
            txtConn.setTextColor(Color.parseColor("#22C55E"));
        }

        int sT = WaterAI.turbidityStatus(ntu), sP = WaterAI.phStatus(ph), s = WaterAI.overall(ntu, ph);
        gTurb.setColor(colorFor(sT));
        gPh.setColor(colorFor(sP));
        gTurb.setValue(ntu, String.format(Locale.US, "%.1f", ntu));
        gPh.setValue(ph, String.format(Locale.US, "%.2f", ph));

        txtStatus.setText("Water Quality: " + WaterAI.statusName(s));
        txtStatus.setTextColor(colorFor(s));

        float w = WaterAI.wqi(ntu, ph);
        gWqi.setValue(w, String.format(Locale.US, "%.0f", w));
        txtWqi.setText("WQI: " + WaterAI.wqiClass(w));

        WaterAI.Forecast f = WaterAI.forecast(history, 30, 15f);
        if (f == null) {
            txtFc.setText("Forecast: learning (" + history.size() + "/6)");
            chart.setData(history, Float.NaN);
        } else {
            txtFc.setText(String.format(Locale.US, "15-min forecast: %.1f NTU (%s, R²=%.2f)",
                    f.predicted, f.slopePerMin > 0.02 ? "rising ↑" : f.slopePerMin < -0.02 ? "falling ↓" : "stable →", f.r2));
            chart.setData(history, f.predicted);
        }
        txtAnom.setText(WaterAI.anomaly(history));
        txtAdvice.setText(WaterAI.advice(ntu, ph, f));
        txtDose.setText(WaterAI.doseAdvice(ntu, 5f));
        txtUpd.setText("Last update: " + new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault()).format(new Date()));

        maybeNotify(s, ntu, ph);
    }

    private int colorFor(int s) {
        return Color.parseColor(s == WaterAI.NORMAL ? "#22C55E" : s == WaterAI.WARNING ? "#FACC15" : "#EF4444");
    }

    // ------------------------------------------------------------------ alerts
    private void createChannel() {
        NotificationChannel ch = new NotificationChannel(CH_ID, "Water quality alerts", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Alerts when pH or turbidity cross IS 10500 limits");
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private void maybeNotify(int s, float ntu, float ph) {
        long now = System.currentTimeMillis();
        boolean worse = s > lastNotified;
        boolean repeat = s == WaterAI.ALERT && now - lastNotifyTime > 10 * 60_000L;
        lastNotified = s;
        if (s == WaterAI.NORMAL || !(worse || repeat)) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        lastNotifyTime = now;
        Notification n = new Notification.Builder(this, CH_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("AquaSense AI: " + WaterAI.statusName(s))
                .setContentText(String.format(Locale.US, "Turbidity %.1f NTU · pH %.2f", ntu, ph))
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify(1001, n);
    }

    // ------------------------------------------------------------------ settings
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p / 2, p, 0);

        EditText server = new EditText(this);
        server.setHint("Blynk server, e.g. blynk.cloud or blr1.blynk.cloud");
        server.setText(prefs.getString("server", "blynk.cloud"));
        server.setInputType(InputType.TYPE_TEXT_VARIATION_URI);

        EditText token = new EditText(this);
        token.setHint("Blynk Device Auth Token");
        token.setText(prefs.getString("token", ""));
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);

        CheckBox demo = new CheckBox(this);
        demo.setText("Demo mode (simulated data, no hardware)");
        demo.setChecked(prefs.getBoolean("demo", true));

        box.addView(server);
        box.addView(token);
        box.addView(demo);

        new AlertDialog.Builder(this)
                .setTitle("Connect to Blynk IoT")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.edit()
                            .putString("server", server.getText().toString().trim())
                            .putString("token", token.getText().toString().trim())
                            .putBoolean("demo", demo.isChecked())
                            .apply();
                    history.clear();
                    lastNtu = Float.NaN; lastPh = Float.NaN;
                    fetchOnce();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
