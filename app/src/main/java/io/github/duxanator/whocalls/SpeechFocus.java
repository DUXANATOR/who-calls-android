package io.github.duxanator.whocalls;

import android.media.AudioFocusRequest;
import android.media.AudioManager;

/** A single announcement may duck other playback, but never waits for focus. */
final class SpeechFocus implements AutoCloseable {
    private final AudioManager manager;
    private AudioFocusRequest pending;
    private boolean granted;
    private volatile boolean interrupted;

    private SpeechFocus(AudioManager manager) {
        this.manager = manager;
    }

    static SpeechFocus request(AudioManager manager, SpeechStream stream) {
        SpeechFocus focus = new SpeechFocus(manager);
        try {
            // Playback also checks that the call is still ringing before and during speech.
            int mode = manager.getMode();
            if (mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_RINGTONE) {
                AudioReport.add("Аудиофокус пропущен, режим " + mode);
                return focus;
            }
            focus.pending = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(stream.attributes())
                    .setAcceptsDelayedFocusGain(false)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(change -> {
                        // Never resume an interrupted caller name on a later gain.
                        if (change == AudioManager.AUDIOFOCUS_LOSS
                                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            focus.interrupted = true;
                        }
                    }).build();
            focus.granted = manager.requestAudioFocus(focus.pending)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (RuntimeException unavailable) {
            // Focus is optional. Android can reject a request from a background receiver.
        }
        // AudioManager can register the listener before the system decides on the request.
        if (!focus.granted) focus.close();
        AudioReport.add(focus.granted ? "Аудиофокус получен" : "Аудиофокус не предоставлен");
        return focus;
    }

    boolean lost() {
        return granted && interrupted;
    }

    @Override public void close() {
        AudioFocusRequest request = pending;
        if (request == null) return;
        pending = null;
        try {
            manager.abandonAudioFocusRequest(request);
        } catch (RuntimeException unavailable) {
            AudioReport.add("Ошибка освобождения аудиофокуса");
        }
        if (lost()) AudioReport.add("Аудиофокус потерян");
    }
}
