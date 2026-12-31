package io.github.duxanator.whocalls;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    final boolean enabled, repeat;
    final int delay, volume, speed, pitch;
    final boolean clarity;
    final SpeechStream stream;
    final CallerText.Mode mode;
    final String device, deviceName, synth;
    private final String offlineVoice;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    Settings(Context context) {
        SharedPreferences p = prefs(context);
        synth = android.provider.Settings.Secure.getString(context.getContentResolver(),
                android.provider.Settings.Secure.TTS_DEFAULT_SYNTH);
        var state = Diagnostics.state(context);
        offlineVoice = java.util.Objects.equals(synth, state.getString("voiceOwner", null))
                ? state.getString("offlineVoice", "") : "";
        enabled = p.getBoolean("enabled", true);
        repeat = p.getBoolean("repeat", false);
        delay = bounded(p, "delay", 0, 0, 5);
        stream = SpeechStream.valueOf(p.getString("stream", SpeechStream.CALL.name()));
        clarity = p.getBoolean("clarity", true);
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
