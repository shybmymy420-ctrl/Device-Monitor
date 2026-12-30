package com.example.devicemonitor;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.ToneGenerator;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** أدوات التيربو: الحرارة، البنگ، اللقطة، التسجيل. */
public class Tools {

    private static int RED = Color.rgb(240, 57, 69);
    private static final int GREEN = Color.rgb(60, 205, 100);

    private final Context context;
    private final Runnable showHandle;
    private final Runnable hideHandle;
    private final WindowManager manager;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View window;
    private boolean recording = false;
    private boolean pinging = false;
    private long lastAlert = 0;

    public Tools(Context context, Runnable hideHandle, Runnable showHandle) {
        this.context = context;
        RED = Theme.accent(context);
        this.hideHandle = hideHandle;
        this.showHandle = showHandle;
        manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        prefs = context.getSharedPreferences("tools", Context.MODE_PRIVATE);
        handler.post(heatCheck);
    }

    public void destroy() {
        handler.removeCallbacksAndMessages(null);
        pinging = false;
        close();
        if (recording) stopRecording();
    }

    public String heatLabel() {
        int limit = prefs.getInt("heat", 0);
        return "تنبيه الحرارة: " + (limit == 0 ? "مطفي" : limit + "°");
    }

    public boolean heatOn() {
        return prefs.getInt("heat", 0) != 0;
    }

    public void nextHeat() {
        int limit = prefs.getInt("heat", 0);
        int next = limit == 0 ? 40 : limit == 40 ? 42 : limit == 42 ? 45 : 0;
        prefs.edit().putInt("heat", next).apply();
        lastAlert = 0;
    }

    public boolean isRecording() {
        return recording;
    }

    public void toggleRecording() {
        if (recording) stopRecording();
        else startRecording();
    }

    // ───────────── الحرارة ─────────────

    private final Runnable heatCheck = new Runnable() {
        @Override
        public void run() {
            int limit = prefs.getInt("heat", 0);
            Intent battery = context.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (limit > 0 && battery != null) {
                int temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10;
                long now = System.currentTimeMillis();
                if (temp >= limit && now - lastAlert > 3 * 60 * 1000) {
                    lastAlert = now;
                    toast("🔥 حرارة الجهاز " + temp + "°، ريّح الموبايل شوية");
                    ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 70);
                    tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400);
                    handler.postDelayed(tone::release, 800);
                }
            }
            handler.postDelayed(this, 20000);
        }
    };

    // ───────────── البنگ ─────────────

    public void pingTest() {
        LinearLayout box = box("فحص البنگ (20 محاولة)");
        TextView result = item("جاري الفحص...", null);
        box.addView(result);
        show(box);
        pinging = true;
        new Thread(() -> {
            List<Long> times = new ArrayList<>();
            int failed = 0;
            for (int i = 1; i <= 20 && pinging; i++) {
                long start = System.nanoTime();
                String current;
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress("1.1.1.1", 443), 1500);
                    long ms = (System.nanoTime() - start) / 1000000;
                    times.add(ms);
                    current = ms + " ms";
                } catch (Exception e) {
                    failed++;
                    current = "انقطاع";
                }
                long sum = 0, min = Long.MAX_VALUE, max = 0;
                for (long t : times) {
                    sum += t;
                    min = Math.min(min, t);
                    max = Math.max(max, t);
                }
                String text = i + "/20   الحالي: " + current
                        + (times.isEmpty() ? "" : "\nالمعدل: " + sum / times.size()
                        + " ms\nأقل: " + min + "   أعلى: " + max)
                        + "\nالفاشلة: " + failed;
                handler.post(() -> result.setText(text));
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }).start();
    }

    // ───────────── اللقطة والتسجيل ─────────────

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private static String scan(String path) {
        return "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://" + path;
    }

    public void screenshot() {
        close();
        hideHandle.run();
        handler.postDelayed(() -> new Thread(() -> {
            String path = "/sdcard/Pictures/KimTurbo/shot_" + stamp() + ".png";
            String out = GpuTest.exec("mkdir -p /sdcard/Pictures/KimTurbo && screencap -p "
                    + path + " && " + scan(path) + " >/dev/null && echo OK");
            handler.post(() -> {
                showHandle.run();
                toast(out != null && out.contains("OK")
                        ? "انحفظت اللقطة بالمعرض" : "فشلت اللقطة، تأكد من Shizuku");
            });
        }).start(), 500);
    }

    private void startRecording() {
        close();
        recording = true;
        toast("بدأ التسجيل (بدون صوت، أقصى 3 دقايق)");
        new Thread(() -> {
            String path = "/sdcard/Movies/KimTurbo/rec_" + stamp() + ".mp4";
            // ينتظر هنا لحد ما يوقف التسجيل
            String out = GpuTest.exec("mkdir -p /sdcard/Movies/KimTurbo; screenrecord "
                    + path + "; [ -s " + path + " ] && " + scan(path) + " >/dev/null && echo OK");
            handler.post(() -> {
                recording = false;
                toast(out != null && out.contains("OK")
                        ? "انحفظ التسجيل بالمعرض" : "فشل التسجيل");
            });
        }).start();
    }

    private void stopRecording() {
        new Thread(() -> GpuTest.exec("pkill -INT screenrecord")).start();
    }

    // ───────────── الواجهة ─────────────

    private LinearLayout box(String title) {
        RED = Theme.accent(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(round(Color.argb(245, 28, 28, 34), 22));
        TextView header = text(title);
        header.setTextColor(RED);
        header.setPadding(0, 0, 0, dp(8));
        box.addView(header);
        return box;
    }

    private TextView item(String label, View.OnClickListener click) {
        TextView view = text(label);
        view.setPadding(dp(14), dp(11), dp(14), dp(11));
        view.setBackground(round(Color.argb(230, 14, 14, 18), 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(6);
        view.setLayoutParams(p);
        view.setOnClickListener(click);
        return view;
    }

    private TextView text(String label) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private void show(LinearLayout content) {
        close();
        LinearLayout close = new LinearLayout(context);
        close.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(content);
        TextView exit = item("✕ إغلاق", v -> close());
        exit.setTextColor(GREEN);
        int maxHeight = context.getResources().getDisplayMetrics().heightPixels - dp(110);
        close.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        close.addView(exit);
        window = close;
        manager.addView(window, params(dp(280), Math.min(dp(430), maxHeight)));
    }

    private void close() {
        pinging = false;
        if (window != null) {
            manager.removeView(window);
            window = null;
        }
    }

    private WindowManager.LayoutParams params(int width, int height) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        return p;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show();
    }
}
