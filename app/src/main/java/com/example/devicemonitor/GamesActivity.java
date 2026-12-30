package com.example.devicemonitor;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GamesActivity extends Activity {

    private static final int CARD = Color.rgb(28, 30, 38);
    private static final int RED = Color.rgb(240, 57, 69);
    private static final int MUTED = Color.rgb(145, 155, 172);

    private static class App {
        String name;
        String pkg;
        Drawable icon;
    }

    private final List<App> all = new ArrayList<>();
    private boolean managing = false;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(9, 11, 16));
        getWindow().setNavigationBarColor(Color.rgb(9, 11, 16));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!managing) showLibrary();
    }

    @Override
    public void onBackPressed() {
        if (managing) {
            managing = false;
            showLibrary();
        } else {
            super.onBackPressed();
        }
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("games", MODE_PRIVATE);
    }

    private Set<String> saved() {
        return new HashSet<>(prefs().getStringSet("list", new HashSet<String>()));
    }

    // ───────────── شاشة ألعابي ─────────────

    private void showLibrary() {
        LinearLayout page = page();
        page.addView(label("KIM TURBO", 26, RED));
        page.addView(label("ألعابي", 14, MUTED));

        PackageManager pm = getPackageManager();
        List<App> games = new ArrayList<>();
        for (String pkg : saved()) {
            try {
                App app = new App();
                app.pkg = pkg;
                app.name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                app.icon = pm.getApplicationIcon(pkg);
                games.add(app);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        sort(games);

        // آخر لعبة شغلتها تصعد فوق ببطاقة كبيرة
        String last = prefs().getString("last", "");
        for (int i = 0; i < games.size(); i++) {
            if (games.get(i).pkg.equals(last)) {
                games.add(0, games.remove(i));
                break;
            }
        }

        boolean usage = PlayTime.allowed(this);
        java.util.Map<String, Long> times = usage
                ? PlayTime.today(this) : new java.util.HashMap<String, Long>();
        if (!usage) {
            TextView allow = button("فعّل حساب وقت اللعب", CARD);
            allow.setOnClickListener(v ->
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            page.addView(allow, margin(-1, dp(46), 8));
        }

        LinearLayout list = column();
        if (games.isEmpty()) {
            TextView empty = label("ما ضايف أي لعبة بعد.\nاضغط «إدارة ألعابي»", 15, MUTED);
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, margin(-1, -2, 60));
        }

        for (int i = 0; i < games.size(); i++) {
            App app = games.get(i);
            boolean big = i == 0;

            LinearLayout card = column();
            card.setPadding(dp(16), dp(16), dp(16), dp(16));
            card.setBackground(round(CARD, 20));

            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(icon(app.icon), new LinearLayout.LayoutParams(dp(48), dp(48)));

            TextView name = label(app.name, big ? 19 : 16, Color.WHITE);
            LinearLayout titles = column();
            titles.setPadding(dp(14), 0, dp(14), 0);
            titles.addView(name);
            if (usage) titles.addView(label(PlayTime.format(times.get(app.pkg)), 12, MUTED));
            row.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(row);

            TextView play = button("تشغيل", RED);
            play.setOnClickListener(v -> play(app.pkg));
            if (big) {
                card.addView(play, margin(-1, dp(48), 14));
            } else {
                row.addView(play, new LinearLayout.LayoutParams(dp(92), dp(40)));
            }

            list.addView(card, margin(-1, -2, 12));

            card.setAlpha(0f);
            card.setTranslationY(dp(30));
            card.animate().alpha(1f).translationY(0)
                    .setStartDelay(Math.min(i, 8) * 60L).setDuration(260).start();
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView manage = button("إدارة ألعابي", CARD);
        manage.setOnClickListener(v -> showManage());
        page.addView(manage, margin(-1, dp(50), 10));

        TextView status = button("حالة الجهاز", CARD);
        status.setOnClickListener(v ->
                startActivity(new Intent(this, MainActivity.class)));
        page.addView(status, margin(-1, dp(50), 8));

        TextView gpu = button("فحص GPU (Shizuku)", CARD);
        gpu.setOnClickListener(v -> GpuTest.run(this));
        page.addView(gpu, margin(-1, dp(50), 8));

        setContentView(page);
    }

    private void play(String pkg) {
        if (!Settings.canDrawOverlays(this)) {
            toast("فعّل الظهور فوق التطبيقات ثم ارجع");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Intent game = getPackageManager().getLaunchIntentForPackage(pkg);
        if (game == null) {
            toast("تعذر فتح التطبيق");
            return;
        }
        Intent service = new Intent(this, FloatingGameService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(service);
        } else {
            startService(service);
        }
        prefs().edit().putString("last", pkg).apply();
        startActivity(game);
    }

    // ───────────── إدارة ألعابي ─────────────

    private void showManage() {
        managing = true;
        LinearLayout page = page();
        page.addView(label("إدارة ألعابي", 22, Color.WHITE));
        page.addView(label("فعّل أي لعبة أو تطبيق حتى ينضاف", 13, MUTED));

        EditText search = new EditText(this);
        search.setHint("بحث...");
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        search.setBackground(round(CARD, 24));
        page.addView(search, margin(-1, -2, 12));

        final List<App> shown = new ArrayList<>();
        final Set<String> chosen = saved();

        final BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return shown.size();
            }

            @Override
            public Object getItem(int position) {
                return shown.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View old, ViewGroup parent) {
                App app = shown.get(position);

                LinearLayout row = new LinearLayout(GamesActivity.this);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(10), dp(4), dp(10));
                row.addView(icon(app.icon), new LinearLayout.LayoutParams(dp(42), dp(42)));

                TextView name = label(app.name, 15, Color.WHITE);
                name.setPadding(dp(14), 0, dp(14), 0);
                row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));

                Switch toggle = new Switch(GamesActivity.this);
                toggle.setChecked(chosen.contains(app.pkg));
                toggle.setOnCheckedChangeListener((view, on) -> {
                    if (on) chosen.add(app.pkg);
                    else chosen.remove(app.pkg);
                    prefs().edit().putStringSet("list", new HashSet<>(chosen)).apply();
                });
                row.addView(toggle);
                return row;
            }
        };

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        final Runnable filter = () -> {
            String q = search.getText().toString().toLowerCase();
            shown.clear();
            for (App app : all) {
                if (app.name.toLowerCase().contains(q)) shown.add(app);
            }
            adapter.notifyDataSetChanged();
        };

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                filter.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        setContentView(page);

        if (all.isEmpty()) {
            toast("جاري تحميل التطبيقات...");
            new Thread(() -> {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER);
                List<App> found = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (ResolveInfo info : pm.queryIntentActivities(main, 0)) {
                    String pkg = info.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                    App app = new App();
                    app.pkg = pkg;
                    app.name = info.loadLabel(pm).toString();
                    app.icon = info.loadIcon(pm);
                    found.add(app);
                }
                sort(found);
                runOnUiThread(() -> {
                    all.clear();
                    all.addAll(found);
                    filter.run();
                });
            }).start();
        } else {
            filter.run();
        }
    }

    // ───────────── أدوات ─────────────

    private static void sort(List<App> apps) {
        Collections.sort(apps, (a, b) -> a.name.compareToIgnoreCase(b.name));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout page() {
        LinearLayout page = column();
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setBackgroundColor(Color.rgb(9, 11, 16));
        page.setPadding(dp(18), dp(18), dp(18), dp(14));
        return page;
    }

    private LinearLayout.LayoutParams margin(int width, int height, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = dp(top);
        return p;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView label(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    private TextView button(String value, int color) {
        TextView text = label(value, 14, Color.WHITE);
        text.setGravity(Gravity.CENTER);
        text.setBackground(round(color, 24));
        return text;
    }

    private ImageView icon(Drawable drawable) {
        ImageView image = new ImageView(this);
        image.setImageDrawable(drawable);
        return image;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
