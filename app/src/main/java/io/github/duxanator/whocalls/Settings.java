package io.github.duxanator.whocalls;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    final boolean enabled, repeat;
    final int delay, volume, speed, pitch;
    final int previousSpeed, previousPitch;
    final boolean clarity;
    final SpeechStream stream;
    final CallerText.Mode mode;
    final String device, deviceName, synth;
    private final String offlineVoice;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    // The first reader after an update may be a phone broadcast or a cache job.
    private static synchronized void migrateVoice(SharedPreferences p) {
        if (p.getBoolean("voiceDefaults160", false)) return;
        int speed = bounded(p, "speed", 100, 70, 145);
        int pitch = bounded(p, "pitch", 100, 70, 130);
        var edit = p.edit().putBoolean("voiceDefaults160", true)
                .putInt("speed", 100).putInt("pitch", 100).putBoolean("clarity", false);
        if (speed != 100 || pitch != 100) {
            edit.putInt("previousSpeed160", speed).putInt("previousPitch160", pitch);
        }
        edit.apply();
    }

    boolean hasPreviousVoice() {
        return previousSpeed != 100 || previousPitch != 100;
    }

    static synchronized boolean restorePreviousVoice(Context context) {
        var p = prefs(context);
        if (!p.contains("previousSpeed160") || !p.contains("previousPitch160")) return false;
        p.edit().putInt("speed", p.getInt("previousSpeed160", 100))
                .putInt("pitch", p.getInt("previousPitch160", 100))
                .putBoolean("clarity", false)
                .remove("previousSpeed160").remove("previousPitch160").apply();
        return true;
    }

    Settings(Context context) {
        SharedPreferences p = prefs(context);
        migrateVoice(p);
        synth = android.provider.Settings.Secure.getString(context.getContentResolver(),
                android.provider.Settings.Secure.TTS_DEFAULT_SYNTH);
        var state = Diagnostics.state(context);
        offlineVoice = java.util.Objects.equals(synth, state.getString("voiceOwner", null))
                ? state.getString("offlineVoice", "") : "";
        enabled = p.getBoolean("enabled", true);
        repeat = p.getBoolean("repeat", false);
        delay = bounded(p, "delay", 0, 0, 5);
        stream = SpeechStream.valueOf(p.getString("stream", SpeechStream.CALL.name()));
        clarity = p.getBoolean("clarity", false);
        volume = bounded(p, "volume", 85, 0, 100);
        speed = bounded(p, "speed", 100, 70, 145);
        pitch = bounded(p, "pitch", 100, 70, 130);
        previousSpeed = p.getInt("previousSpeed160", 100);
        previousPitch = p.getInt("previousPitch160", 100);
        device = p.getString("device", "");
        deviceName = p.getString("deviceName", "");
        mode = CallerText.Mode.valueOf(p.getString("mode", CallerText.Mode.LAST.name()));
    }

    private static int bounded(SharedPreferences p, String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, p.getInt(key, fallback)));
    }

    boolean canCache(SpeechPcm.Source source) {
        return switch (source) {
            case ELENA -> offlineVoice.isEmpty();
            case GOOGLE -> offlineVoice.startsWith(LocalSpeech.GOOGLE + "/");
            case SYSTEM -> !offlineVoice.isEmpty() && !offlineVoice.startsWith(LocalSpeech.GOOGLE + "/");
        };
    }

    String voiceKey() {
        return "native1/" + synth + "/" + offlineVoice + "/" + speed + "/" + pitch;
    }
    String voiceName() { return "Русский"; }
}
