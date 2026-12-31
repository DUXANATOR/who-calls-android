package io.github.duxanator.whocalls;

import android.media.AudioAttributes;
import android.media.AudioManager;

enum SpeechStream {
    CALL("Голосовой вызов", AudioManager.STREAM_VOICE_CALL),
    MEDIA("Мультимедиа", AudioManager.STREAM_MUSIC),
    RING("Мелодия звонка", AudioManager.STREAM_RING),
    NOTIFICATION("Уведомления", AudioManager.STREAM_NOTIFICATION),
    ALARM("Будильник", AudioManager.STREAM_ALARM),
    SYSTEM("Системные звуки", AudioManager.STREAM_SYSTEM),
    DTMF("Тональный набор (DTMF)", AudioManager.STREAM_DTMF),
    ACCESSIBILITY("Специальные возможности", AudioManager.STREAM_ACCESSIBILITY),
    ASSISTANT("Голосовой помощник", AudioManager.USE_DEFAULT_STREAM_TYPE);

    final String label;
    final int type;

    SpeechStream(String label, int type) {
        this.label = label;
        this.type = type;
    }

    AudioAttributes attributes() {
        AudioAttributes.Builder builder = new AudioAttributes.Builder();
        if (this == ASSISTANT) builder.setUsage(AudioAttributes.USAGE_ASSISTANT);
        else builder.setLegacyStreamType(type);
        return builder.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE).build();
    }
}
