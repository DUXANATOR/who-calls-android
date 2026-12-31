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
        boolean call = settings.stream == SpeechStream.CALL;
        targets.sort(java.util.Comparator.comparingInt(e -> {
            if (e.wired()) return 1;
            return e.voice() == call ? 0 : 2;
        }));
        for (Routes.Endpoint target : targets) {
            if (!live()) return stopped();
            try {
                String outcome = attempt(target, pcm);
                if (outcome != null) return outcome;
            } catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException
                     | SecurityException problem) {
                AudioReport.add(problem.getClass().getSimpleName());
                if (began) return "Воспроизведение прервано";
            }
        }
        return live() ? "Android не направил звук в гарнитуру. Попробуйте другой аудиопоток" : stopped();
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
        AudioReport.add("Пробуем " + target.kind() + ", тип " + target.device().getType());
        int hz = sco ? 16000 : SpeechEngine.RATE;
        int minimum = AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) return null;
        // PCM16 mono: allow 150 ms of queued output to absorb scheduler jitter.
        int buffer = Math.max(minimum, hz * 2 * 150 / 1000);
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
            AudioAttributes attributes = settings.stream.attributes();
            AudioFormat format = new AudioFormat.Builder().setSampleRate(hz)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            track = new AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buffer).build();
            boolean preferred = track.setPreferredDevice(target.device());
            AudioReport.add("Предпочтение " + preferred + ", запрос связи " + requested
                    + ", режим Android " + manager.getMode() + ", трек " + hz + " Гц");
            try {
                int stream = settings.stream.type;
                if (stream == AudioManager.USE_DEFAULT_STREAM_TYPE) stream = AudioManager.STREAM_MUSIC;
                AudioReport.add("Индекс громкости потока " + stream + ", уровень " + manager.getStreamVolume(stream)
                        + "/" + manager.getStreamMaxVolume(stream) + ", без звука " + manager.isStreamMute(stream));
            } catch (RuntimeException ignored) {
                AudioReport.add("Уровень потока недоступен");
            }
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
                if (now >= limit) {
                    var route = track.getRoutedDevice();
                    AudioReport.add("Нет устойчивого маршрута, тип " + (route == null ? -1 : route.getType()));
                    return null;
                }
                SystemClock.sleep(12);
            }
            if (!live()) return stopped();
            short[] pcm = sco ? to16k(original) : original;
            var route = track.getRoutedDevice();
            AudioReport.add("Маршрут подтверждён, тип " + (route == null ? -1 : route.getType()));
            int before = track.getUnderrunCount();
            int firstFrame = frames;
            // Keep the link open for the final consonants still queued by Bluetooth.
            int speechFrames = pcm.length;
            pcm = java.util.Arrays.copyOf(pcm, speechFrames + hz / 6);
            track.setVolume(settings.volume / 100f);
            int position = 0;
            int firstUnderrun = -1;
            try {
                while (position < pcm.length || track.getPlaybackHeadPosition() < frames) {
                    if (!live()) return stopped();
                    if (!routed(track, target) ||
                            (link != null && Boolean.FALSE.equals(link.audioConnected(target.key()))))
                        return "Гарнитура отключилась или сменилась";
                    if (position < speechFrames && firstUnderrun < 0 && track.getUnderrunCount() > before)
                        firstUnderrun = Math.max(0, track.getPlaybackHeadPosition() - firstFrame) * 1000 / hz;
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
                return settings.stream.label + " · " + target.kind();
            } finally {
                if (firstUnderrun >= 0) AudioReport.add("Первый разрыв буфера на " + firstUnderrun + " мс");
                int played = Math.max(0, track.getPlaybackHeadPosition() - firstFrame);
                if (played < speechFrames) {
                    var last = track.getRoutedDevice();
                    AudioReport.add("При прерывании тип " + (last == null ? -1 : last.getType())
                            + ", время вышло " + (SystemClock.elapsedRealtime() >= deadline));
                }
                AudioReport.add("Трек проиграл " + Math.min(played, speechFrames) * 1000 / hz
                        + " из " + speechFrames * 1000 / hz + " мс, опустошений буфера с учётом паузы "
                        + (track.getUnderrunCount() - before));
            }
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

    static short[] to16k(short[] src) {
        return SpeechPcm.to16k(src);
    }
}
