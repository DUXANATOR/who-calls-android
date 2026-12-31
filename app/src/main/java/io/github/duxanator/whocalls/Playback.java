package io.github.duxanator.whocalls;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioRouting;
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

    String play(SpeechPcm pcm) {
        if (settings.volume == 0) return "Громкость речи равна нулю";
        List<Routes.Endpoint> targets = Routes.available(context, settings.device);
        if (targets.isEmpty()) return Routes.missing(settings);
        int originalPriority = android.os.Process.getThreadPriority(android.os.Process.myTid());
        boolean boosted = false;
        try {
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
                boosted = true;
            } catch (SecurityException ignored) {
                AudioReport.add("Обычный приоритет воспроизведения");
            }
            if (!live()) return stopped();
            try (SpeechFocus focus = SpeechFocus.request(manager, settings.stream)) {
                return playOnHeadset(pcm, targets, focus);
            }
        } finally {
            if (boosted) android.os.Process.setThreadPriority(originalPriority);
        }
    }

    private String playOnHeadset(SpeechPcm pcm, List<Routes.Endpoint> targets, SpeechFocus focus) {
        boolean call = settings.stream == SpeechStream.CALL;
        Routes.orderFallbacks(targets, call);
        StringBuilder types = new StringBuilder();
        for (Routes.Endpoint e : targets) {
            if (types.length() > 0) types.append(", ");
            types.append(e.type());
        }
        AudioReport.add("Доступные выходы гарнитуры: " + types);
        // The voice-call stream alone does not require opening SCO. Let Android
        // choose first, using a silent track that we can also stop and inspect.
        for (int i = call ? -1 : 0; i < targets.size(); i++) {
            if (!live() || focus.lost()) return stopped();
            Routes.Endpoint forced = i < 0 ? null : targets.get(i);
            try {
                String outcome = attempt(forced, targets, pcm, focus);
                if (outcome != null) return outcome;
            } catch (IllegalStateException | IllegalArgumentException | UnsupportedOperationException
                     | SecurityException problem) {
                AudioReport.add(problem.getClass().getSimpleName());
            }
            if (began) return "Воспроизведение прервано";
        }
        return live() ? "Android не направил звук в гарнитуру. Попробуйте другой аудиопоток" : stopped();
    }

    private String stopped() {
        return SystemClock.elapsedRealtime() >= deadline ? "Истекло время ожидания звука" : "Остановлено";
    }

    // Reject empty and mirrored routes, even if one of the outputs is allowed.
    private AudioDeviceInfo singleOutput(AudioTrack track) {
        if (Build.VERSION.SDK_INT >= 36) {
            var devices = track.getRoutedDevices();
            return devices.size() == 1 ? devices.get(0) : null;
        }
        return track.getRoutedDevice();
    }

    private Routes.Endpoint match(List<Routes.Endpoint> allowed, AudioDeviceInfo actual) {
        for (Routes.Endpoint e : allowed) if (Routes.matches(context, e, actual)) return e;
        return null;
    }

    private static boolean sco(Routes.Endpoint endpoint) {
        return endpoint != null && endpoint.type() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO;
    }

    private boolean connected(HandsFree link, Routes.Endpoint endpoint) {
        return !sco(endpoint) || link == null || !Boolean.FALSE.equals(link.audioConnected(endpoint.key()));
    }

    private String attempt(Routes.Endpoint forced, List<Routes.Endpoint> targets,
                           SpeechPcm original, SpeechFocus focus) {
        boolean automatic = forced == null;
        List<Routes.Endpoint> allowed = automatic ? targets : List.of(forced);
        AudioReport.add(automatic ? "Канал выбирает Android" :
                "Запасной выход · " + forced.kind() + ", тип " + forced.type());
        int hz = original.rate();
        int minimum = AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minimum <= 0) {
            AudioReport.add("Android отклонил частоту " + hz + " Гц");
            return null;
        }
        // PCM16 mono: allow 150 ms of queued output to absorb scheduler jitter.
        int buffer = Math.max(minimum, hz * 2 * 150 / 1000);
        boolean requested = false;
        HandsFree link = null;
        AudioTrack track = null;
        try {
            // HFP-only headsets have no A2DP media sink. Ask Android for the communication
            // endpoint, without forcing a global audio mode or taking over an active phone call.
            if (allowed.stream().anyMatch(Playback::sco)) {
                link = new HandsFree(context, devices -> {});
                link.start();
            }
            if (!automatic && forced.voice() && !Routes.matches(context, forced, manager.getCommunicationDevice())) {
                requested = manager.setCommunicationDevice(forced.device());
            }
            AudioAttributes attributes = settings.stream.attributes();
            AudioFormat format = new AudioFormat.Builder().setSampleRate(hz)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();
            track = new AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(buffer).build();
            boolean preferred = !automatic && track.setPreferredDevice(forced.device());
            AudioReport.add("Предпочтение " + preferred + ", запрос связи " + requested
                    + ", режим Android " + manager.getMode() + ", трек " + hz + " Гц");
            track.setVolume(0);
            track.play();

            // Preference is not evidence of actual routing. Start with silence. Android only
            // exposes the effective device(s) for a playing track.
            short[] silence = new short[buffer / 2];
            int frames = 0;
            long stableSince = 0;
            long limit = SystemClock.elapsedRealtime() + (automatic ? 360 : forced.voice() ? 3000 : 650);
            Routes.Endpoint target = null;
            while (live() && !focus.lost()) {
                int n = track.write(silence, 0, silence.length, AudioTrack.WRITE_NON_BLOCKING);
                if (n < 0) return null;
                frames += n;
                long now = SystemClock.elapsedRealtime();
                AudioDeviceInfo actual = singleOutput(track);
                Routes.Endpoint next = match(allowed, actual);
                if (next != target) stableSince = 0;
                target = next;
                if (target != null && connected(link, target)) {
                    if (stableSince == 0) stableSince = now;
                    if (track.getPlaybackHeadPosition() > 0 && now - stableSince >= (target.voice() ? 140 : 70))
                        break;
                } else stableSince = 0;
                if (now >= limit) {
                    AudioReport.add("Нет устойчивого маршрута, тип " + (actual == null ? -1 : actual.getType()));
                    return null;
                }
                SystemClock.sleep(12);
            }
            if (target == null || !live() || focus.lost()) return stopped();
            short[] pcm = original.samples();
            AudioReport.add("Маршрут подтверждён, тип " + target.type() + ", " + target.kind());
            if (sco(target) && link != null) {
                Boolean connected = link.audioConnected(target.key());
                AudioReport.add(connected == null ? "HFP: статус недоступен" : "HFP: звук " + connected);
            }
            try {
                int stream = settings.stream.type;
                if (stream == AudioManager.USE_DEFAULT_STREAM_TYPE) stream = AudioManager.STREAM_MUSIC;
                AudioReport.add("Индекс громкости потока " + stream + ", уровень " + manager.getStreamVolume(stream)
                        + "/" + manager.getStreamMaxVolume(stream) + ", без звука " + manager.isStreamMute(stream));
            } catch (RuntimeException ignored) {
                AudioReport.add("Уровень потока недоступен");
            }
            int before = track.getUnderrunCount();
            int firstFrame = frames;
            // Keep the link open for the final consonants still queued by Bluetooth.
            int speechFrames = pcm.length;
            pcm = java.util.Arrays.copyOf(pcm, speechFrames + hz / 6);
            int position = 0;
            int firstUnderrun = -1;
            try (RouteGuard guard = new RouteGuard(track, target)) {
                if (!live() || focus.lost()) return stopped();
                if (!connected(link, target) || !guard.enable(settings.volume / 100f))
                    return "Гарнитура отключилась или сменилась";
                while (position < pcm.length || track.getPlaybackHeadPosition() < frames) {
                    if (!live() || focus.lost()) return stopped();
                    if (!guard.valid() || !connected(link, target))
                        return "Гарнитура отключилась или сменилась";
                    if (firstUnderrun < 0 && track.getUnderrunCount() > before) {
                        int played = track.getPlaybackHeadPosition() - firstFrame;
                        if (played >= 0 && played < speechFrames) firstUnderrun = (int)(played * 1000L / hz);
                    }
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
                return "Отправлено · " + settings.stream.label + " · " + target.kind();
            } finally {
                if (firstUnderrun >= 0) AudioReport.add("Первый разрыв буфера на " + firstUnderrun + " мс");
                int played = Math.max(0, track.getPlaybackHeadPosition() - firstFrame);
                if (played < speechFrames) {
                    var last = track.getRoutedDevice();
                    AudioReport.add("При прерывании тип " + (last == null ? -1 : last.getType())
                            + ", время вышло " + (SystemClock.elapsedRealtime() >= deadline));
                }
                AudioReport.add("Трек проиграл " + Math.min(played, speechFrames) * 1000L / hz
                        + " из " + speechFrames * 1000L / hz + " мс, опустошений буфера с учётом паузы "
                        + (track.getUnderrunCount() - before));
            }
        } finally {
            if (track != null) {
                try { track.setVolume(0); track.pause(); track.flush(); }
                catch (RuntimeException ignored) {}
                track.release();
            }
            if (link != null) link.close();
            if (requested) {
                try { manager.clearCommunicationDevice(); }
                catch (RuntimeException ignored) {}
            }
        }
    }

    // Poll each write and react to asynchronous routing changes while the writer
    // sleeps. Once a route is lost we never resume this name on any other device.
    private final class RouteGuard implements AudioRouting.OnRoutingChangedListener, AutoCloseable {
        private final AudioTrack track;
        private final Routes.Endpoint target;
        private volatile boolean muted;

        RouteGuard(AudioTrack track, Routes.Endpoint target) {
            this.track = track;
            this.target = target;
            track.addOnRoutingChangedListener(this, new android.os.Handler(android.os.Looper.getMainLooper()));
        }

        boolean valid() {
            return !muted && Routes.matches(context, target, singleOutput(track));
        }

        synchronized boolean enable(float volume) {
            return valid() && track.setVolume(volume) == AudioTrack.SUCCESS;
        }

        @Override public synchronized void onRoutingChanged(AudioRouting router) {
            if (muted) return;
            try {
                if (valid()) return;
            } catch (RuntimeException unavailable) {
                // A failed device query is not permission to keep speaking.
            }
            mute();
        }

        private void mute() {
            muted = true;
            try { track.setVolume(0); } catch (RuntimeException ignored) {}
            try { track.pause(); } catch (RuntimeException ignored) {}
        }

        @Override public void close() {
            synchronized (this) { mute(); }
            track.removeOnRoutingChangedListener(this);
        }
    }
}
