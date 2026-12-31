package io.github.duxanator.whocalls;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** One offline synthesizer connection per announcement or contact preparation job. */
final class LocalSpeech implements AutoCloseable {
    static final String GOOGLE = "com.google.android.tts";
    private final TextToSpeech tts;
    private final SpeechPcm.Source source;
    private final String key;
    private int sequence;

    private LocalSpeech(TextToSpeech tts, String provider, String voice) {
        this.tts = tts;
        this.key = provider + "/" + voice;
        this.source = GOOGLE.equals(provider) ? SpeechPcm.Source.GOOGLE : SpeechPcm.Source.SYSTEM;
    }

    private static boolean usable(Voice voice) {
        return voice != null && "ru".equals(voice.getLocale().getLanguage())
                && !voice.isNetworkConnectionRequired()
                && (voice.getFeatures() == null ||
                !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
    }

    private static Voice russianVoice(TextToSpeech tts) {
        Voice voice = tts.getVoice();
        if (usable(voice)) return voice;
        tts.setLanguage(Locale.forLanguageTag("ru-RU"));
        voice = tts.getVoice();
        if (usable(voice)) return voice;
        var voices = tts.getVoices();
        if (voices == null) return null;
        return voices.stream().filter(LocalSpeech::usable)
                .max(Comparator.comparingInt(Voice::getQuality).thenComparing(Voice::getName))
                .orElse(null);
    }

    static LocalSpeech open(Context c, Settings settings) {
        LocalSpeech local = connect(c, settings, null);
        if (local == null && !GOOGLE.equals(settings.synth)) local = connect(c, settings, GOOGLE);
        if (local != null) {
            var state = Diagnostics.state(c);
            if (!local.key.equals(state.getString("offlineVoice", ""))
                    || !java.util.Objects.equals(settings.synth, state.getString("voiceOwner", null))) {
                state.edit().putString("voiceOwner", settings.synth)
                        .putString("offlineVoice", local.key).apply();
            }
        }
        return local;
    }

    private static LocalSpeech connect(Context c, Settings settings, String engine) {
        if (Thread.currentThread().isInterrupted()) return null;
        TextToSpeech tts = null;
        boolean selected = false;
        try {
            if (engine != null) {
                var intent = new android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE);
                intent.setPackage(engine);
                if (c.getPackageManager().resolveService(intent, 0) == null) return null;
            }
            CompletableFuture<Integer> ready = new CompletableFuture<>();
            tts = new TextToSpeech(c.getApplicationContext(), ready::complete, engine);
            if (ready.get(1500, TimeUnit.MILLISECONDS) != TextToSpeech.SUCCESS) return null;
            Voice voice = russianVoice(tts);
            if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) return null;
            tts.setSpeechRate(settings.speed / 100f);
            tts.setPitch(settings.pitch / 100f);
            String provider = engine != null ? engine : tts.getDefaultEngine();
            selected = true;
            return new LocalSpeech(tts, provider, voice.getName());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RuntimeException unavailable) {
            AudioReport.add("Подключение TTS: " + unavailable.getClass().getSimpleName());
        } finally {
            if (tts != null && !selected) tts.shutdown();
        }
        return null;
    }

    SpeechPcm tryRender(Context context, String text, Settings settings) {
        try {
            return render(context, text);
        } catch (IOException | RuntimeException failed) {
            AudioReport.add("Ошибка TTS: " + failed.getClass().getSimpleName());
        }
        if (source != SpeechPcm.Source.GOOGLE) {
            try (LocalSpeech google = connect(context, settings, GOOGLE)) {
                if (google != null) return google.render(context, text);
            } catch (IOException | RuntimeException failed) {
                AudioReport.add("Ошибка Google TTS: " + failed.getClass().getSimpleName());
            }
        }
        return null;
    }

    private SpeechPcm render(Context context, String text) throws IOException {
        String request = "call-" + (++sequence);
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) { if (request.equals(id)) done.complete(true); }
            public void onError(String id) { if (request.equals(id)) done.complete(false); }
        });
        File file = File.createTempFile("speech", ".wav", context.getCacheDir());
        try {
            if (tts.synthesizeToFile(text, new Bundle(), file, request) != TextToSpeech.SUCCESS
                    || !done.get(3, TimeUnit.SECONDS)) throw new IOException("Synthesis failed");
            if (file.length() < 46 || file.length() > 8_000_000) throw new IOException("Invalid WAV size");
            return decode(Files.readAllBytes(file.toPath()), source);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException(stopped);
        } catch (ExecutionException | TimeoutException failure) {
            tts.stop();
            throw new IOException(failure);
        } finally {
            file.delete();
        }
    }

    @Override public void close() { tts.shutdown(); }

    // Preserve the engine's rate and amplitude. Android's mixer does the final device conversion.
    static SpeechPcm decode(byte[] wave, SpeechPcm.Source source) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN);
        if (data.remaining() < 12 || data.getInt(0) != 0x46464952 || data.getInt(8) != 0x45564157)
            throw new IOException("Expected WAV");
        int rate = 0, channels = 0;
        data.position(12);
        while (data.remaining() >= 8) {
            int type = data.getInt();
            int size = data.getInt();
            if (size < 0 || size > data.remaining()) break;
            int start = data.position();
            if (type == 0x20746d66 && size >= 16) {
                int format = data.getShort();
                channels = data.getShort();
                rate = data.getInt();
                if (format != 1 || data.getShort(start + 14) != 16 || channels < 1 || channels > 2
                        || rate < 8000 || rate > 96000) throw new IOException("Unsupported PCM");
            } else if (type == 0x61746164 && channels != 0 && size > 0) {
                if (size % (channels * 2) != 0) throw new IOException("Partial frame");
                short[] samples = new short[size / (channels * 2)];
                int peak = 0;
                for (int i = 0; i < samples.length; i++) {
                    int value = data.getShort();
                    if (channels == 2) value = (value + data.getShort()) / 2;
                    samples[i] = (short)value;
                    peak = Math.max(peak, Math.abs(value));
                }
                if (peak < 64) throw new IOException("Silent voice");
                return new SpeechPcm(samples, rate, source);
            }
            if (size + (size & 1) > data.limit() - start) break;
            data.position(start + size + (size & 1));
        }
        throw new IOException("Missing PCM");
    }
}
