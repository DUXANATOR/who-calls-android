package io.github.duxanator.whocalls;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Diagnostics {
    // Use fixed, non-identifying messages only. The buffer must never contain a number or a name.
    static SharedPreferences state(Context c) { return c.getSharedPreferences("state", Context.MODE_PRIVATE); }

    static synchronized void log(Context c, String status) {
        SharedPreferences p = state(c);
        String time = new SimpleDateFormat("dd.MM  HH:mm:ss", Locale.ROOT).format(new Date());
        StringBuilder next = new StringBuilder(time).append("   ").append(status);
        int lines = 1;
        for (String line : p.getString("events", "").split("\n")) {
            if (line.isEmpty() || lines++ >= 15) break;
            next.append('\n').append(line);
        }
        p.edit().putString("events", next.toString()).apply();
    }

    static void cache(Context c, String result) {
        state(c).edit().putString("cache", result).apply();
    }
}
