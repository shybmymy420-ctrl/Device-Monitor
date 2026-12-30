package com.example.devicemonitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/** لون الثيم المختار. */
public final class Theme {

    private static final String[] NAMES = {"أحمر", "أزرق", "أخضر", "بنفسجي", "برتقالي"};
    private static final int[] COLORS = {
            Color.rgb(240, 57, 69), Color.rgb(45, 130, 255), Color.rgb(34, 170, 90),
            Color.rgb(150, 90, 240), Color.rgb(245, 130, 30)
    };

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("theme", Context.MODE_PRIVATE);
    }

    private static int index(Context context) {
        return prefs(context).getInt("color", 0) % COLORS.length;
    }

    public static int accent(Context context) {
        return COLORS[index(context)];
    }

    public static String name(Context context) {
        return NAMES[index(context)];
    }

    public static void next(Context context) {
        prefs(context).edit().putInt("color", (index(context) + 1) % COLORS.length).apply();
    }
}
