package com.example.devicemonitor;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Process;

import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** وقت استخدام كل تطبيق من بداية اليوم. */
public final class PlayTime {

    public static boolean allowed(Context context) {
        AppOpsManager ops = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), context.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    public static Map<String, Long> today(Context context) {
        Calendar midnight = Calendar.getInstance();
        midnight.set(Calendar.HOUR_OF_DAY, 0);
        midnight.set(Calendar.MINUTE, 0);
        midnight.set(Calendar.SECOND, 0);
        midnight.set(Calendar.MILLISECOND, 0);
        long from = midnight.getTimeInMillis();
        long now = System.currentTimeMillis();

        Map<String, Long> total = new HashMap<>();
        Map<String, Long> open = new HashMap<>();
        Set<String> seen = new HashSet<>();
        UsageStatsManager manager =
                (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        UsageEvents events = manager.queryEvents(from, now);
        UsageEvents.Event event = new UsageEvents.Event();

        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            String pkg = event.getPackageName();
            int type = event.getEventType();
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                seen.add(pkg);
                if (!open.containsKey(pkg)) open.put(pkg, event.getTimeStamp());
            } else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                Long start = open.remove(pkg);
                // جلسة بدأت قبل منتصف الليل
                if (start == null && seen.add(pkg)) start = from;
                if (start != null) add(total, pkg, event.getTimeStamp() - start);
            }
        }
        for (Map.Entry<String, Long> entry : open.entrySet()) {
            add(total, entry.getKey(), now - entry.getValue());
        }
        return total;
    }

    private static void add(Map<String, Long> map, String key, long value) {
        Long old = map.get(key);
        map.put(key, (old == null ? 0 : old) + value);
    }

    public static String format(Long millis) {
        long minutes = millis == null ? 0 : millis / 60000;
        if (minutes < 60) return minutes + " د اليوم";
        return (minutes / 60) + " س " + (minutes % 60) + " د اليوم";
    }
}
