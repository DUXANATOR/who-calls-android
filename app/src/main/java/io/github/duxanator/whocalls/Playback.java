package io.github.duxanator.whocalls;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.SystemClock;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One short announcement. Never change global mode, ringtone, system volume or speakerphone. */
final class Playback {
    private final Context context;
    private final AudioManager manager;
    private final Settings settings;
    private final BooleanSupplier active;
    private final long deadline;
    private boolean began;

    Playback(Context c, Settings s, BooleanSupplier active, long deadline) {
        context = c;
        manager = c.getSystemService(AudioManager.class);
        settings = s;
        this.active = active;
        this.deadline = deadline;
    }

    private boolean live() { return SystemClock.elapsedRealtime() < deadline && active.getAsBoolean(); }

    String play(short[] pcm) {
        if (settings.volume == 0) return "Громкость речи равна нулю";
        List<Routes.Endpoint> targets = Routes.available(context, settings.device);
        if (targets.isEmpty()) return Routes.missing(settings);
        for (Routes.Endpoint target : targets) {
            if (!live()) return stopped();
            try {
                String outcome = attempt(target, pcm);
                if (outcome != null) return outcome;
            } catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException
                     | SecurityException problem) {
                if (began) return "Воспроизведение прервано";
            }
        }
        return live() ? "Android не направил звук в гарнитуру" : stopped();
    }

    private String stopped() {
        return SystemClock.elapsedRealtime() >= deadline ? "Истекло время ожидания звука" : "Остановлено";
    }

    private boolean routed(AudioTrack track, Routes.Endpoint target) {
        if (Build.VERSION.SDK_INT >= 36) {
            var devices = track.getRoutedDevices();
            if (devices.isEmpty()) return false;
            for (var device : devices) if (!Routes.matches(context, target, device)) return false;
            return true;
        }
        return Routes.matches(context, target, track.getRoutedDevice());
    }

    private String attempt(Routes.Endpoint target, short[] original) {
        boolean sco = target.voice();
        int hz = sco ? 16000 : SpeechEngine.RATE;
        int minimum = AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) return null;
        int buffer = Math.max(minimum, hz / 6);
        boolean requested = false;
        HandsFree link = null;
        AudioTrack track = null;
        try {
            // HFP-only headsets have no A2DP media sink. Ask Android for the communication
            // endpoint, without forcing a global audio mode or taking over an active phone call.
            if (target.device().getType() == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                link = new HandsFree(context, devices -> {});
                link.start();
            }
            if (sco && !Routes.matches(context, target, manager.getCommunicationDevice())) {
                requested = manager.setCommunicationDevice(target.device());
            }
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(sco ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_ASSISTANT)
                    .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build();
            AudioFormat format = new AudioFormat.Builder().setSampleRate(hz)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            track = new AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buffer).build();
            track.setPreferredDevice(target.device());
            track.setVolume(0);
            track.play();

            // Preference is not evidence of actual routing. Start with silence. Android only
            // exposes the effective device(s) for a playing track.
            short[] silence = new short[buffer / 2];
            int frames = 0;
            long stableSince = 0;
            long limit = SystemClock.elapsedRealtime() + (sco ? 3000 : 1100);
            while (live()) {
                int n = track.write(silence, 0, silence.length, AudioTrack.WRITE_NON_BLOCKING);
                if (n < 0) return null;
                frames += n;
                long now = SystemClock.elapsedRealtime();
                if (routed(track, target) && (link == null || !Boolean.FALSE.equals(link.audioConnected(target.key())))) {
                    if (stableSince == 0) stableSince = now;
                    if (track.getPlaybackHeadPosition() > 0 && now - stableSince >= (sco ? 140 : 70)) break;
                } else stableSince = 0;
                if (now >= limit) return null;
                SystemClock.sleep(12);
            }
            if (!live()) return stopped();
            short[] pcm = sco ? to16k(original) : original;
            track.setVolume(settings.volume / 100f);
            int position = 0;
            while (position < pcm.length || track.getPlaybackHeadPosition() < frames) {
                if (!live()) return stopped();
                if (!routed(track, target) ||
                        (link != null && Boolean.FALSE.equals(link.audioConnected(target.key()))))
                    return "Гарнитура отключилась или сменилась";
                if (position < pcm.length) {
                    int n = track.write(pcm, position, Math.min(hz / 40, pcm.length - position),
                            AudioTrack.WRITE_NON_BLOCKING);
                    if (n < 0) return "Ошибка воспроизведения";
                    if (n > 0) began = true;
                    position += n;
                    frames += n;
                    if (n > 0) continue;
                }
                SystemClock.sleep(10);
            }
            return "Отправлено · " + target.kind();
        } finally {
            if (link != null) link.close();
            if (track != null) {
                try { track.setVolume(0); track.pause(); track.flush(); }
                catch (RuntimeException ignored) {}
                track.release();
            }
            if (requested) {
                try { manager.clearCommunicationDevice(); }
                catch (RuntimeException ignored) {}
            }
        }
    }

    // Downsample 24 kHz to 16 kHz for a wide-band SCO output.
    static short[] to16k(short[] src) {
        short[] out = new short[src.length * 2 / 3];
        for (int i = 0; i < out.length; i++) {
            int k = i * 3 / 2;
            int a = src[Math.max(0, k - 1)], b = src[k], c = src[Math.min(k + 1, src.length - 1)];
            int d = src[Math.min(k + 2, src.length - 1)];
            out[i] = (short) ((i % 2 == 0) ? (a + 2 * b + c) / 4 : (a + 3 * b + 3 * c + d) / 8);
        }
        return out;
    }
}
