package com.example.devicemonitor;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** يتابع جلسة اللعب ويعرض تقرير بعد الخروج من اللعبة. */
public class Session {

    private static final long STEP = 5000;

    private final Context context;
    private final WindowManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private String game;
    private String foreground;
    private boolean seen;
    private volatile boolean busy;
    private long queriedAt, startedAt, played, lastFrames, lastFrameTime, frames, frameTime;
    private int away, startLevel, endLevel, maxTemp;
    private View report;

    public Session(Context context) {
        this.context = context;
        manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    public void start(String pkg) {
        handler.removeCallbacks(tick);
        closeReport();
        if (!PlayTime.allowed(context)) {
            Toast.makeText(context, "فعّل حساب وقت اللعب حتى يطلع التقرير",
                    Toast.LENGTH_LONG).show();
            return;
        }
        game = pkg;
        foreground = null;
        seen = false;
        startedAt = System.currentTimeMillis();
        queriedAt = startedAt - 2000;
        played = frames = frameTime = 0;
        lastFrames = -1;
        away = maxTemp = 0;
        startLevel = endLevel = -1;
        handler.post(tick);
    }

    public void destroy() {
        handler.removeCallbacksAndMessages(null);
        game = null;
        closeReport();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (game == null) return;
            updateForeground();
            PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (game.equals(foreground) && power.isInteractive()) {
                seen = true;
                away = 0;
                played += STEP;
                sample();
            } else if (seen) {
                lastFrames = -1;
                if (++away >= 4) {          // 20 ثانية برا اللعبة
                    finish();
                    return;
                }
            } else if (System.currentTimeMillis() - startedAt > 60000) {
                game = null;
                return;
            }
            handler.postDelayed(this, STEP);
        }
    };

    private void updateForeground() {
        UsageStatsManager usage =
                (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        long now = System.currentTimeMillis();
        UsageEvents events = usage.queryEvents(queriedAt, now);
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                foreground = event.getPackageName();
            }
        }
        queriedAt = now - 1000;
    }

    private void sample() {
        Intent battery = context.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            if (startLevel < 0) startLevel = level;
            endLevel = level;
            maxTemp = Math.max(maxTemp,
                    battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10);
        }
        if (busy) return;
        busy = true;
        new Thread(() -> {
            String out = GpuTest.exec("dumpsys SurfaceFlinger --timestats -enable; "
                    + "dumpsys SurfaceFlinger --timestats -dump -maxlayers 0 "
                    + "| grep -m 1 totalFrames");
            long time = System.nanoTime();
            handler.post(() -> {
                busy = false;
                try {
                    long count = Long.parseLong(out.split("=")[1].trim());
                    if (lastFrames >= 0 && count >= lastFrames) {
                        frames += count - lastFrames;
                        frameTime += time - lastFrameTime;
                    }
                    lastFrames = count;
                    lastFrameTime = time;
                } catch (Exception ignored) {
                }
            });
        }).start();
    }

    private void finish() {
        String pkg = game;
        game = null;
        if (played < 60000) return;     // أقل من دقيقة ما تستاهل تقرير

        String name = pkg;
        try {
            PackageManager pm = context.getPackageManager();
            name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        String fps = frameTime > 0
                ? String.valueOf(Math.round(frames * 1e9 / frameTime)) : "غير متاح";
        int drop = Math.max(0, startLevel - endLevel);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(20), dp(18), dp(20), dp(14));
        box.setBackground(round(Color.argb(248, 28, 28, 34), 24));
        box.addView(line("تقرير اللعب", 13, Theme.accent(context)));
        box.addView(line(name, 20, Color.WHITE));
        box.addView(line("⏱ مدة اللعب: " + (played / 60000) + " دقيقة", 14, Color.WHITE));
        box.addView(line("🔥 أعلى حرارة: " + maxTemp + "°", 14, Color.WHITE));
        box.addView(line("🎞 معدل إطارات الشاشة: " + fps, 14, Color.WHITE));
        box.addView(line("🔋 نزلت البطارية: " + drop + "%", 14, Color.WHITE));

        TextView ok = line("تمام", 15, Color.WHITE);
        ok.setBackground(round(Theme.accent(context), 18));
        ok.setOnClickListener(v -> closeReport());
        box.addView(ok);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(dp(280), -2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER;
        closeReport();
        report = box;
        manager.addView(report, params);
    }

    private void closeReport() {
        if (report != null) {
            manager.removeView(report);
            report = null;
        }
    }

    private TextView line(String value, int size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setPadding(0, dp(7), 0, dp(7));
        return view;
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
}
