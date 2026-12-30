package com.example.devicemonitor;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.Socket;

public class FloatingGameService extends Service {

    private static final int PANEL = Color.argb(242, 20, 22, 29);
    private static final int TILE = Color.argb(235, 16, 19, 26);
    private static final int TILE_ACTIVE = Color.argb(240, 18, 42, 30);
    private static final int TILE_DANGER = Color.argb(240, 48, 18, 24);
    private static final int STROKE_DEFAULT = Color.argb(140, 58, 66, 84);
    private static int RED = Color.rgb(240, 57, 69);
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.rgb(160, 166, 178);
    private static final int GREEN = Color.rgb(60, 205, 100);

    // تطبيقات الشريط الجانبي (يظهر المثبت منها فقط)
    private static final String[] APPS = {
            "com.facebook.orca", "com.discord", "com.android.chrome",
            "com.google.android.gm", "org.telegram.messenger",
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"
    };

    private WindowManager windowManager;
    private WindowManager.LayoutParams handleParams;
    private TextView handle;
    private Crosshair crosshair;
    private Tools tools;
    private Session session;
    private final SessionLog sessionLog = new SessionLog();
    private int lastPingMs = -1;
    private int lastCpuPercent = -1;
    private int lastGpuPercent = -1;
    private int lastFpsValue = -1;
    private View panel;

    private TextView tempText, pingText, batteryText, ramPercent, ramDetail, gpuText, playText;
    private volatile boolean readingGpu = false;
    private GraphView graph;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean rightSide = false;
    private int ticks = 0;

    private final Runnable fadeHandle = () -> {
        if (handle != null) handle.animate().alpha(0.45f).setDuration(400).start();
    };

    private final Runnable updater = new Runnable() {
        @Override
        public void run() {
            if (panel == null) return;
            updateStats();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        RED = Theme.accent(this);
        createNotificationChannel();
        startForeground(101, createNotification());
        if (Settings.canDrawOverlays(this)) {
            createHandle();
            session = new Session(this);
            sessionLog.start("Game Turbo");
            tools = new Tools(this,
                    () -> { if (handle != null) handle.setVisibility(View.GONE); },
                    () -> { if (handle != null) handle.setVisibility(View.VISIBLE); });
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Settings.canDrawOverlays(this)) {
            toast("يجب السماح بالظهور فوق التطبيقات");
            stopSelf();
            return START_NOT_STICKY;
        }
        RED = Theme.accent(this);
        if (handle != null) handle.setBackground(tileDrawable(RED, 10, Color.argb(120, 255, 255, 255)));
        String game = intent == null ? null : intent.getStringExtra("game");
        if (game != null) {
            if (session != null) session.start(game);
            sessionLog.start(game);
        } else if (!sessionLog.isActive()) {
            sessionLog.start("Game Turbo");
        }
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        removePanel();
    }

    @Override
    public void onDestroy() {
        SessionLog.Summary summary = sessionLog.finishAndSave(this);
        handler.removeCallbacksAndMessages(null);
        removePanel();
        removeHud();
        if (crosshair != null) crosshair.hide();
        if (tools != null) tools.destroy();
        if (session != null) session.destroy();
        removeHandle();
        if (summary != null) {
            showEndSummaryToast(summary);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    "device_monitor_channel", "Kim Turbo",
                    NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, "device_monitor_channel")
                : new Notification.Builder(this);
        return builder.setContentTitle("Kim Turbo")
                .setContentText("وضع الألعاب يعمل")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build();
    }

    // ───────────── المقبض ─────────────

    private void createHandle() {
        handle = text("ϟ", 16, WHITE);
        handle.setGravity(Gravity.CENTER);
        handle.setBackground(tileDrawable(RED, 10, Color.argb(110, 255, 255, 255)));

        handleParams = window(dp(22), dp(72));
        handleParams.gravity = Gravity.TOP | (rightSide ? Gravity.RIGHT : Gravity.LEFT);
        handleParams.y = dp(120);

        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int initialY;
            private boolean moved;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        initialY = handleParams.y;
                        moved = false;
                        handler.removeCallbacks(fadeHandle);
                        view.animate().alpha(1f).scaleX(1.08f).scaleY(1.08f).setDuration(120).start();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dy = event.getRawY() - startY;
                        if (Math.abs(dy) > dp(8) || Math.abs(event.getRawX() - startX) > dp(8)) {
                            moved = true;
                        }
                        if (moved) {
                            handleParams.y = Math.max(0, initialY + (int) dy);
                            windowManager.updateViewLayout(handle, handleParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                        int screen = getResources().getDisplayMetrics().widthPixels;
                        boolean toRight = event.getRawX() > screen / 2f;
                        if (!moved) {
                            showPanel();
                        } else if (toRight != rightSide) {
                            rightSide = toRight;
                            handleParams.gravity = Gravity.TOP
                                    | (rightSide ? Gravity.RIGHT : Gravity.LEFT);
                            windowManager.updateViewLayout(handle, handleParams);
                        }
                        handler.postDelayed(fadeHandle, 2500);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                        handler.postDelayed(fadeHandle, 2500);
                        return true;
                }
                return false;
            }
        });

        windowManager.addView(handle, handleParams);
        handler.postDelayed(fadeHandle, 2500);
    }

    private void removeHandle() {
        if (handle != null) {
            windowManager.removeView(handle);
            handle = null;
        }
    }

    // ───────────── اللوحة ─────────────

    private void showPanel() {
        if (panel != null) return;
        RED = Theme.accent(this);
        handle.setBackground(tileDrawable(RED, 10, Color.argb(110, 255, 255, 255)));

        LinearLayout root = new LinearLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setPadding(dp(12), dp(12), dp(8), dp(12));
        root.setBackground(tileDrawable(PANEL, 28, STROKE_DEFAULT));

        LinearLayout main = column();

        // المعلومات
        LinearLayout info = column();
        info.setBackground(tileDrawable(TILE, 18, STROKE_DEFAULT));
        info.setPadding(dp(14), dp(10), dp(14), dp(10));

        LinearLayout top = new LinearLayout(this);
        tempText = text("--", 12, MUTED);
        pingText = text("-- ms", 12, MUTED);
        batteryText = text("--", 12, MUTED);
        TextView brand = text("KIM TURBO", 12, RED);
        brand.setGravity(Gravity.RIGHT);
        top.addView(tempText);
        top.addView(pingText, spaced());
        top.addView(batteryText, spaced());
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        info.addView(top);

        ramPercent = text("--%", 40, RED);
        ramPercent.setGravity(Gravity.CENTER);
        info.addView(ramPercent);
        ramDetail = text("RAM", 11, MUTED);
        ramDetail.setGravity(Gravity.CENTER);
        info.addView(ramDetail);
        gpuText = text("GPU  --", 14, WHITE);
        gpuText.setGravity(Gravity.CENTER);
        info.addView(gpuText, topMargin(4));
        playText = text("", 12, MUTED);
        playText.setGravity(Gravity.CENTER);
        info.addView(playText);
        graph = new GraphView(this);
        info.addView(graph, new LinearLayout.LayoutParams(-1, dp(26)));
        main.addView(info);

        main.addView(brightnessRow(), topMargin(6));

        // الأزرار
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean dnd = nm.getCurrentInterruptionFilter()
                != NotificationManager.INTERRUPTION_FILTER_ALL;

        main.addView(row(
                tile("منع الإشعارات", dnd, false, v -> toggleDnd((TextView) v)),
                tile("حالة النظام", hud != null, false, v -> toggleHud((TextView) v))
        ), topMargin(6));

        main.addView(row(
                tile("إعدادات الشاشة", false, false,
                        v -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS))),
                tile("إيقاف التيربو", false, true, v -> stopSelf())
        ), topMargin(6));

        main.addView(row(
                tile("مؤشر التصويب", crosshair != null, false, v -> {
                    removePanel();
                    if (crosshair == null) crosshair = new Crosshair(this);
                    crosshair.openControls();
                }),
                tile("إخفاء المؤشر", false, false, v -> {
                    if (crosshair != null) crosshair.hide();
                    setTileState((TextView) v, false, false);
                })
        ), topMargin(6));

        main.addView(row(
                tile(tools.heatLabel(), tools.heatOn(), false, v -> {
                    tools.nextHeat();
                    TextView tv = (TextView) v;
                    tv.setText(tools.heatLabel());
                    setTileState(tv, tools.heatOn(), false);
                }),
                tile("فحص البنگ", false, false, v -> { removePanel(); tools.pingTest(); })
        ), topMargin(6));

        main.addView(row(
                tile("لقطة شاشة", false, false, v -> { removePanel(); tools.screenshot(); }),
                tile(tools.isRecording() ? "إيقاف التسجيل" : "تسجيل الشاشة",
                        false, tools.isRecording(),
                        v -> { removePanel(); tools.toggleRecording(); })
        ), topMargin(6));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(main);
        root.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));

        // الشريط الجانبي
        LinearLayout apps = column();
        PackageManager pm = getPackageManager();
        java.util.Set<String> mine = getSharedPreferences("games", MODE_PRIVATE)
                .getStringSet("list", new java.util.HashSet<String>());
        for (String name : mine.isEmpty() ? java.util.Arrays.asList(APPS)
                : new java.util.ArrayList<>(mine)) {
            Intent launch = pm.getLaunchIntentForPackage(name);
            if (launch == null) continue;
            try {
                Drawable icon = pm.getApplicationIcon(name);
                RoundedIconView image = new RoundedIconView(this, dp(12), STROKE_DEFAULT);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setImageDrawable(icon);
                image.setOnClickListener(v -> {
                    pulseView(v);
                    open(launch);
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(44), dp(44));
                p.bottomMargin = dp(12);
                apps.addView(image, p);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        ScrollView side = new ScrollView(this);
        side.setVerticalScrollBarEnabled(false);
        side.addView(apps);
        LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(dp(44), -1);
        sideParams.leftMargin = dp(10);
        sideParams.rightMargin = dp(4);
        root.addView(side, sideParams);

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        WindowManager.LayoutParams params = window(
                Math.min(dp(340), screenW - dp(24)),
                Math.min(dp(390), screenH - dp(48)));
        params.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        params.gravity = Gravity.TOP | (rightSide ? Gravity.RIGHT : Gravity.LEFT);
        params.x = dp(10);
        params.y = dp(40);

        root.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_OUTSIDE) closePanel();
            return false;
        });

        panel = root;
        windowManager.addView(panel, params);
        handle.setVisibility(View.GONE);

        // أنيميشن الدخول
        panel.setTranslationX(rightSide ? dp(360) : -dp(360));
        panel.setAlpha(0f);
        panel.animate().translationX(0).alpha(1f).setDuration(280)
                .setInterpolator(new DecelerateInterpolator()).start();

        for (int i = 0; i < main.getChildCount(); i++) {
            View child = main.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(24));
            child.animate().alpha(1f).translationY(0)
                    .setStartDelay(100 + i * 60L).setDuration(250).start();
        }

        ticks = 0;
        handler.post(updater);
    }

    private void closePanel() {
        if (panel == null) return;
        View closing = panel;
        closing.animate().translationX(rightSide ? dp(360) : -dp(360)).alpha(0f)
                .setDuration(200)
                .withEndAction(() -> {
                    if (panel == closing) removePanel();
                }).start();
    }

    private void removePanel() {
        handler.removeCallbacks(updater);
        if (panel != null) {
            windowManager.removeView(panel);
            panel = null;
        }
        if (handle != null) handle.setVisibility(View.VISIBLE);
    }

    private View brightnessRow() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), dp(8), dp(8), dp(8));
        box.setBackground(tileDrawable(TILE, 18, STROKE_DEFAULT));
        box.addView(text("☀", 18, WHITE));

        SeekBar bar = new SeekBar(this);
        bar.setMax(255);
        bar.setProgress(Settings.System.getInt(
                getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128));
        bar.setProgressTintList(ColorStateList.valueOf(RED));
        bar.setThumbTintList(ColorStateList.valueOf(WHITE));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                if (!fromUser || !Settings.System.canWrite(FloatingGameService.this)) return;
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS, Math.max(5, value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                if (!Settings.System.canWrite(FloatingGameService.this)) {
                    toast("اسمح للتطبيق بتعديل إعدادات النظام");
                    open(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:" + getPackageName())));
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        box.addView(bar, new LinearLayout.LayoutParams(0, dp(32), 1));
        return box;
    }

    private void toggleDnd(TextView tile) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (!nm.isNotificationPolicyAccessGranted()) {
            toast("اسمح للتطبيق بالتحكم بعدم الإزعاج");
            open(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            return;
        }
        boolean on = nm.getCurrentInterruptionFilter()
                != NotificationManager.INTERRUPTION_FILTER_ALL;
        boolean next = !on;
        nm.setInterruptionFilter(next
                ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                : NotificationManager.INTERRUPTION_FILTER_ALL);
        setTileState(tile, next, false);
    }

    private void open(Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        removePanel();
        try {
            startActivity(intent);
        } catch (Exception e) {
            toast("تعذر الفتح");
        }
    }

    // ───────────── شريط حالة النظام ─────────────

    private LinearLayout hud;
    private WindowManager.LayoutParams hudParams;
    private TextView hudRam, hudCpu, hudGpu, hudFps;
    private volatile boolean hudBusy = false;
    private long lastTotal, lastIdle, lastFrames = -1, lastTime;

    private final Runnable hudUpdater = new Runnable() {
        @Override
        public void run() {
            if (hud == null) return;
            updateHud();
            handler.postDelayed(this, 1000);
        }
    };

    private void toggleHud(TextView tile) {
        if (hud != null) {
            removeHud();
            setTileState(tile, false, false);
            return;
        }
        showHud();
        setTileState(tile, true, false);
        closePanel();
    }

    private void showHud() {
        hud = new LinearLayout(this);
        hud.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        hud.setPadding(dp(14), dp(7), dp(14), dp(7));
        hud.setBackground(tileDrawable(Color.argb(215, 22, 25, 33), 20, STROKE_DEFAULT));
        hudRam = hudItem("RAM");
        hudCpu = hudItem("CPU");
        hudGpu = hudItem("GPU");
        hudFps = hudItem("FPS");

        hudParams = window(-2, -2);
        hudParams.gravity = Gravity.TOP | Gravity.LEFT;
        hudParams.x = dp(40);
        hudParams.y = dp(40);

        hud.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int x, y;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    startX = e.getRawX();
                    startY = e.getRawY();
                    x = hudParams.x;
                    y = hudParams.y;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    hudParams.x = x + (int) (e.getRawX() - startX);
                    hudParams.y = y + (int) (e.getRawY() - startY);
                    windowManager.updateViewLayout(v, hudParams);
                }
                return true;
            }
        });

        windowManager.addView(hud, hudParams);
        lastTotal = 0;
        lastFrames = -1;
        new Thread(() -> GpuTest.exec("dumpsys SurfaceFlinger --timestats -enable")).start();
        handler.post(hudUpdater);
    }

    private TextView hudItem(String name) {
        TextView value = text("--", 12, GREEN);
        TextView label = text(" " + name, 12, MUTED);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = hud.getChildCount() == 0 ? 0 : dp(12);
        hud.addView(value, p);
        hud.addView(label);
        return value;
    }

    private void removeHud() {
        handler.removeCallbacks(hudUpdater);
        if (hud != null) {
            windowManager.removeView(hud);
            hud = null;
            new Thread(() -> GpuTest.exec("dumpsys SurfaceFlinger --timestats -disable")).start();
        }
    }

    private void updateHud() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mem);
        hudRam.setText((mem.totalMem - mem.availMem) * 100 / mem.totalMem + "%");

        if (hudBusy) return;
        hudBusy = true;
        new Thread(() -> {
            String stat = GpuTest.exec("head -n 1 /proc/stat");
            int gpu = GpuTest.readPercent();
            String frames = GpuTest.exec(
                    "dumpsys SurfaceFlinger --timestats -dump -maxlayers 0 | grep -m 1 totalFrames");
            long now = System.nanoTime();
            String cpu = "--";
            String fps = "--";
            try {
                String[] v = stat.trim().split("\\s+");
                long total = 0;
                for (int i = 1; i <= 8; i++) total += Long.parseLong(v[i]);
                long idle = Long.parseLong(v[4]) + Long.parseLong(v[5]);
                if (lastTotal != 0 && total > lastTotal) {
                    cpu = (100 - (idle - lastIdle) * 100 / (total - lastTotal)) + "%";
                }
                lastTotal = total;
                lastIdle = idle;
            } catch (Exception ignored) {
            }
            try {
                long count = Long.parseLong(frames.split("=")[1].trim());
                if (lastFrames >= 0 && count >= lastFrames) {
                    fps = String.valueOf(
                            Math.round((count - lastFrames) * 1e9 / (now - lastTime)));
                }
                lastFrames = count;
                lastTime = now;
            } catch (Exception ignored) {
            }
            String cpuValue = cpu;
            String fpsValue = fps;
            handler.post(() -> {
                hudBusy = false;
                if (hud == null) return;
                hudCpu.setText(cpuValue);
                hudGpu.setText(gpu < 0 ? "--" : gpu + "%");
                hudFps.setText(fpsValue);
                try {
                    if (cpuValue.endsWith("%")) {
                        lastCpuPercent = Integer.parseInt(cpuValue.replace("%", "").trim());
                    }
                } catch (Exception ignored) {
                }
                if (gpu >= 0) lastGpuPercent = gpu;
                try {
                    lastFpsValue = Integer.parseInt(fpsValue.trim());
                } catch (Exception ignored) {
                }
            });
        }).start();
    }

    // ───────────── القراءات ─────────────

    private void updateStats() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mem);
        long used = mem.totalMem - mem.availMem;
        int percent = (int) (used * 100 / mem.totalMem);
        ramPercent.setText(percent + "%");
        ramDetail.setText(String.format(java.util.Locale.US, "RAM  %.2f / %.2f GB",
                used / 1073741824.0, mem.totalMem / 1073741824.0));
        graph.add(percent);

        int tempC = -1;
        int batteryPercent = -1;
        Intent battery = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int temp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            tempC = temp / 10;
            tempText.setText(tempC + "°C");
            if (level >= 0 && scale > 0) {
                batteryPercent = level * 100 / scale;
                batteryText.setText(batteryPercent + "%");
            }
        }

        sessionLog.recordSample(percent, tempC, batteryPercent,
                lastCpuPercent, lastGpuPercent, lastFpsValue, lastPingMs);

        if (ticks++ % 3 == 0) measurePing(pingText);
        readGpu(gpuText);
        if (ticks % 10 == 1) updatePlayTime();
    }

    private void updatePlayTime() {
        String last = getSharedPreferences("games", MODE_PRIVATE).getString("last", "");
        if (last.isEmpty() || !PlayTime.allowed(this)) {
            playText.setText("");
            return;
        }
        playText.setText("وقت اللعب: " + PlayTime.format(PlayTime.today(this).get(last)));
    }

    private void readGpu(TextView target) {
        if (readingGpu) return;
        readingGpu = true;
        new Thread(() -> {
            int value = GpuTest.readPercent();
            readingGpu = false;
            handler.post(() -> target.setText(value < 0 ? "GPU  --" : "GPU  " + value + "%"));
        }).start();
    }

    private void measurePing(TextView target) {
        new Thread(() -> {
            String result;
            long start = System.nanoTime();
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("1.1.1.1", 443), 2000);
                int ms = (int) ((System.nanoTime() - start) / 1000000);
                lastPingMs = ms;
                result = ms + " ms";
            } catch (Exception e) {
                result = "-- ms";
            }
            String value = result;
            handler.post(() -> target.setText(value));
        }).start();
    }

    private void showEndSummaryToast(SessionLog.Summary summary) {
        Toast.makeText(getApplicationContext(),
                "ملخص الجلسة\n" + summary.toSummaryText(),
                Toast.LENGTH_LONG).show();
    }

    // ───────────── أدوات ─────────────

    private WindowManager.LayoutParams window(int width, int height) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable tileDrawable(int color, int radius, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), strokeColor);
        return d;
    }

    private void setTileState(TextView t, boolean active, boolean danger) {
        if (danger) {
            t.setTextColor(RED);
            t.setBackground(tileDrawable(TILE_DANGER, 16, Color.argb(190, 240, 57, 69)));
        } else if (active) {
            t.setTextColor(GREEN);
            t.setBackground(tileDrawable(TILE_ACTIVE, 16, Color.argb(190, 60, 205, 100)));
        } else {
            t.setTextColor(WHITE);
            t.setBackground(tileDrawable(TILE, 16, STROKE_DEFAULT));
        }
        pulseView(t);
    }

    private void pulseView(View v) {
        v.animate().cancel();
        v.animate()
                .scaleX(0.92f).scaleY(0.92f)
                .setDuration(85)
                .withEndAction(() -> v.animate()
                        .scaleX(1.03f).scaleY(1.03f)
                        .setDuration(95)
                        .withEndAction(() -> v.animate()
                                .scaleX(1f).scaleY(1f)
                                .setDuration(110)
                                .start())
                        .start())
                .start();
    }

    private TextView text(String value, int size, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(12);
        return p;
    }

    private LinearLayout.LayoutParams topMargin(int value) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(value);
        return p;
    }

    private LinearLayout row(View first, View second) {
        LinearLayout r = new LinearLayout(this);
        r.addView(first, new LinearLayout.LayoutParams(0, dp(56), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(56), 1);
        p.leftMargin = dp(6);
        r.addView(second, p);
        return r;
    }

    private TextView tile(String label, boolean active, boolean danger, View.OnClickListener click) {
        TextView t = text(label, 13, danger ? RED : (active ? GREEN : WHITE));
        t.setGravity(Gravity.CENTER);
        t.setBackground(tileDrawable(
                danger ? TILE_DANGER : (active ? TILE_ACTIVE : TILE),
                16,
                danger ? Color.argb(190, 240, 57, 69)
                        : (active ? Color.argb(190, 60, 205, 100) : STROKE_DEFAULT)));
        t.setOnClickListener(v -> {
            pulseView(v);
            click.onClick(v);
        });
        t.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(75).start();
            } else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
            return false;
        });
        return t;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private static class RoundedIconView extends ImageView {
        private final float radius;
        private final int strokeColor;
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RoundedIconView(Context context, float radius, int strokeColor) {
            super(context);
            this.radius = radius;
            this.strokeColor = strokeColor;
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(2f);
            borderPaint.setColor(strokeColor);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rect.set(1f, 1f, w - 1f, h - 1f);
            clipPath.reset();
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            canvas.clipPath(clipPath);
            super.onDraw(canvas);
            canvas.restoreToCount(save);
            canvas.drawRoundRect(rect, radius, radius, borderPaint);
        }
    }

    private static class GraphView extends View {
        private final float[] values = new float[40];
        private int count = 0;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        GraphView(Context context) {
            super(context);
            paint.setColor(RED);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
        }

        void add(float value) {
            System.arraycopy(values, 1, values, 0, values.length - 1);
            values[values.length - 1] = value;
            count = Math.min(count + 1, values.length);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            path.reset();
            int first = values.length - count;
            for (int i = first; i < values.length; i++) {
                float x = getWidth() * i / (values.length - 1f);
                float y = getHeight() - 3 - (getHeight() - 6) * values[i] / 100f;
                if (i == first) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            canvas.drawPath(path, paint);
        }
    }
}
