package com.example.devicemonitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** مؤشر تصويب عائم لا يعترض اللمس، مع نافذة صغيرة لضبطه. */
public class Crosshair {

    private static final int[] COLORS = {Color.GREEN, Color.RED, Color.CYAN,
            Color.YELLOW, Color.WHITE};

    private final Context context;
    private final WindowManager manager;
    private final SharedPreferences prefs;
    private View mark;
    private View controls;
    private WindowManager.LayoutParams markParams;

    public Crosshair(Context context) {
        this.context = context;
        manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        prefs = context.getSharedPreferences("crosshair", Context.MODE_PRIVATE);
    }

    public void openControls() {
        showMark();
        if (controls != null) return;

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        box.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(235, 28, 28, 34));
        background.setCornerRadius(dp(18));
        box.setBackground(background);

        LinearLayout moves = new LinearLayout(context);
        moves.addView(key("◀", v -> move(-2, 0)));
        moves.addView(key("▲", v -> move(0, -2)));
        moves.addView(key("▼", v -> move(0, 2)));
        moves.addView(key("▶", v -> move(2, 0)));
        moves.addView(key("◎", v -> {
            prefs.edit().putInt("x", 0).putInt("y", 0).apply();
            move(0, 0);
        }));
        box.addView(moves);

        SeekBar size = new SeekBar(context);
        size.setMax(80);
        size.setProgress(prefs.getInt("size", 28) - 10);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                prefs.edit().putInt("size", value + 10).apply();
                update();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        box.addView(size, new LinearLayout.LayoutParams(dp(220), dp(36)));

        LinearLayout options = new LinearLayout(context);
        options.addView(key("الشكل", v -> {
            prefs.edit().putInt("shape", (prefs.getInt("shape", 0) + 1) % 3).apply();
            update();
        }));
        options.addView(key("اللون", v -> {
            prefs.edit().putInt("color",
                    (prefs.getInt("color", 0) + 1) % COLORS.length).apply();
            update();
        }));
        options.addView(key("إخفاء", v -> hide()));
        options.addView(key("✓", v -> closeControls()));
        box.addView(options);

        WindowManager.LayoutParams params = params(-2, -2, 0);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = dp(20);
        controls = box;
        manager.addView(controls, params);
    }

    public void hide() {
        closeControls();
        if (mark != null) {
            manager.removeView(mark);
            mark = null;
        }
    }

    private void closeControls() {
        if (controls != null) {
            manager.removeView(controls);
            controls = null;
        }
    }

    private void showMark() {
        if (mark != null) return;
        mark = new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas canvas) {
                float c = getWidth() / 2f;
                float r = c - dp(1);
                int shape = prefs.getInt("shape", 0);
                paint.setColor(COLORS[prefs.getInt("color", 0)]);
                paint.setStrokeWidth(Math.max(2, getWidth() / 14f));
                if (shape == 0) {          // صليب
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawLine(c - r, c, c - r * 0.3f, c, paint);
                    canvas.drawLine(c + r * 0.3f, c, c + r, c, paint);
                    canvas.drawLine(c, c - r, c, c - r * 0.3f, paint);
                    canvas.drawLine(c, c + r * 0.3f, c, c + r, paint);
                } else if (shape == 1) {   // دائرة ونقطة
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawCircle(c, c, r * 0.85f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(c, c, r * 0.12f, paint);
                } else {                   // نقطة
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(c, c, r * 0.3f, paint);
                }
            }
        };
        int size = dp(prefs.getInt("size", 28));
        markParams = params(size, size,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        markParams.gravity = Gravity.CENTER;
        markParams.x = prefs.getInt("x", 0);
        markParams.y = prefs.getInt("y", 0);
        markParams.alpha = 0.8f; // أندرويد 12+ يمنع مرور اللمس إذا كانت أعلى
        markParams.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        manager.addView(mark, markParams);
    }

    private void move(int dx, int dy) {
        prefs.edit().putInt("x", prefs.getInt("x", 0) + dx)
                .putInt("y", prefs.getInt("y", 0) + dy).apply();
        update();
    }

    private void update() {
        if (mark == null) return;
        int size = dp(prefs.getInt("size", 28));
        markParams.width = size;
        markParams.height = size;
        markParams.x = prefs.getInt("x", 0);
        markParams.y = prefs.getInt("y", 0);
        manager.updateViewLayout(mark, markParams);
        mark.invalidate();
    }

    private TextView key(String label, View.OnClickListener click) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(15);
        view.setGravity(Gravity.CENTER);
        view.setMinWidth(dp(44));
        view.setMinHeight(dp(40));
        view.setPadding(dp(8), 0, dp(8), 0);
        view.setOnClickListener(click);
        return view;
    }

    private WindowManager.LayoutParams params(int width, int height, int extra) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | extra,
                PixelFormat.TRANSLUCENT);
    }

    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
