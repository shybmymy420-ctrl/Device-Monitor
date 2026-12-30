package com.example.devicemonitor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/** فحص: هل يگدر Shizuku يقرا استخدام الـ GPU على هذا الجهاز؟ */
public final class GpuTest {

    private static final int REQUEST = 7001;

    private static final String SCRIPT =
            "for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage "
            + "/sys/class/kgsl/kgsl-3d0/gpubusy "
            + "/sys/kernel/ged/hal/gpu_utilization "
            + "/sys/class/misc/mali0/device/utilization; do "
            + "echo \"$f\"; cat \"$f\" 2>&1; echo; done";

    public static void run(Activity activity) {
        if (!Shizuku.pingBinder()) {
            toast(activity, "Shizuku ما شغال. شغله وافتح التطبيق من جديد");
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.addRequestPermissionResultListener(
                    new Shizuku.OnRequestPermissionResultListener() {
                        @Override
                        public void onRequestPermissionResult(int code, int result) {
                            Shizuku.removeRequestPermissionResultListener(this);
                            if (code == REQUEST && result == PackageManager.PERMISSION_GRANTED) {
                                read(activity);
                            }
                        }
                    });
            Shizuku.requestPermission(REQUEST);
            return;
        }
        read(activity);
    }

    /** نسبة استخدام GPU من 0 إلى 100، أو -1 إذا غير متاحة. لا تستدعيها من الواجهة مباشرة. */
    public static int readPercent() {
        try {
            if (!Shizuku.pingBinder()
                    || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return -1;
            }
            Method method = Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            method.setAccessible(true);
            Process process = (Process) method.invoke(null,
                    new String[]{"cat", "/sys/class/kgsl/kgsl-3d0/gpubusy"}, null, null);
            String line;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                line = reader.readLine();
            }
            process.waitFor();
            if (line == null) return -1;
            String[] parts = line.trim().split("\\s+");
            long first = Long.parseLong(parts[0]);
            long second = Long.parseLong(parts[1]);
            long total = Math.max(first, second);
            return total == 0 ? 0 : (int) (Math.min(first, second) * 100 / total);
        } catch (Exception e) {
            return -1;
        }
    }

    /** ينفذ أمر عبر Shizuku ويرجع الناتج، أو null. لا تستدعيها من الواجهة مباشرة. */
    public static String exec(String command) {
        try {
            if (!Shizuku.pingBinder()
                    || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return null;
            }
            Method method = Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            method.setAccessible(true);
            Process process = (Process) method.invoke(null,
                    new String[]{"sh", "-c", command}, null, null);
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            process.waitFor();
            return out.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static void read(Activity activity) {
        new Thread(() -> {
            StringBuilder out = new StringBuilder();
            try {
                Method method = Shizuku.class.getDeclaredMethod(
                        "newProcess", String[].class, String[].class, String.class);
                method.setAccessible(true);
                Process process = (Process) method.invoke(null,
                        new String[]{"sh", "-c", SCRIPT}, null, null);
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        out.append(line).append('\n');
                    }
                }
                process.waitFor();
            } catch (Exception e) {
                out.append("خطأ: ").append(e);
            }
            activity.runOnUiThread(() -> {
                if (activity.isFinishing()) return;
                new AlertDialog.Builder(activity)
                        .setTitle("نتيجة فحص GPU")
                        .setMessage(out.toString())
                        .setPositiveButton("تمام", null)
                        .show();
            });
        }).start();
    }

    private static void toast(Activity activity, String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
