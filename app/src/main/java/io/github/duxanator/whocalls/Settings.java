package io.github.duxanator.whocalls;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    final boolean enabled, male, repeat;
    final int delay, volume, speed, pitch;
    final CallerText.Mode mode;
    final String device, deviceName;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    Settings(Context context) {
        SharedPreferences p = prefs(context);
        enabled = p.getBoolean("enabled", true);
        repeat = p.getBoolean("repeat", false);
        male = p.getBoolean("male", false);
        delay = bounded(p, "delay", 0, 0, 5);
        volume = bounded(p, "volume", 85, 0, 100);
        speed = bounded(p, "speed", 100, 70, 145);
        pitch = bounded(p, "pitch", 100, 70, 130);
        device = p.getString("device", "");
        deviceName = p.getString("deviceName", "");
        mode = CallerText.Mode.valueOf(p.getString("mode", CallerText.Mode.LAST.name()));
    }

    private static int bounded(SharedPreferences p, String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, p.getInt(key, fallback)));
    }

    String voiceKey() { return (male ? "A" : "E") + "-" + speed + "-" + pitch; }
    String voiceName() { return male ? "Александр" : "Елена"; }
}
