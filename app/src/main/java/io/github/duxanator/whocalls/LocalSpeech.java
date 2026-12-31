package io.github.duxanator.whocalls;

import android.content.Context;
import android.speech.tts.*;
import java.io.*;
import java.util.concurrent.*;
import java.nio.*;

final class LocalSpeech {
    static short[] render(Context context, String text, Settings settings) {
        for (String engine : new String[]{null, "com.google.android.tts"}) {
            CompletableFuture<Integer> ready = new CompletableFuture<>();
            TextToSpeech tts = new TextToSpeech(context.getApplicationContext(), ready::complete, engine);
            File file = null;
            try {
                if (ready.get(1500, TimeUnit.MILLISECONDS) != TextToSpeech.SUCCESS) continue;
                Voice preferred = tts.getVoice();
                if (preferred == null || !"ru".equals(preferred.getLocale().getLanguage())) {
                    tts.setLanguage(java.util.Locale.forLanguageTag("ru-RU"));
                    preferred = tts.getVoice();
                }
                Voice selected = preferred;
                Voice voice = tts.getVoices().stream()
                        .filter(v -> "ru".equals(v.getLocale().getLanguage()))
                        .filter(v -> !v.isNetworkConnectionRequired())
                        .filter(v -> !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                        .max(java.util.Comparator.comparing((Voice v) -> v.equals(selected))
                                .thenComparingInt(Voice::getQuality)
                                .thenComparing(Voice::getName)).orElse(null);
                if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) continue;
                tts.setSpeechRate(settings.speed / 100f);
                tts.setPitch(settings.pitch / 100f);
                CompletableFuture<Boolean> done = new CompletableFuture<>();
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    public void onStart(String id) {}
                    public void onDone(String id) { done.complete(true); }
                    public void onError(String id) { done.complete(false); }
                });
                file = File.createTempFile("speech", ".wav", context.getCacheDir());
                if (tts.synthesizeToFile(text, new android.os.Bundle(), file, "call") == TextToSpeech.SUCCESS
                        && done.get(3, TimeUnit.SECONDS)) {
                    short[] samples = decode(file);
                    boolean google = "com.google.android.tts".equals(tts.getDefaultEngine());
                    AudioReport.add(engine == null ? (google ? "Google TTS" : "Системный синтезатор")
                            : "Запрошен Google");
                    return samples;
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return null;
            } catch (IOException | ExecutionException | TimeoutException | RuntimeException unavailable) {
                AudioReport.add("Синтезатор: " + unavailable.getClass().getSimpleName());
                // Try the next local engine.
            } finally {
                tts.shutdown();
                if (file != null) file.delete();
            }
        }
        return null;
    }

    private static short[] decode(File file) throws IOException {
        if (file.length() < 46 || file.length() > 4000000) throw new IOException("Invalid WAV size");
        ByteBuffer data = ByteBuffer.wrap(java.nio.file.Files.readAllBytes(file.toPath()))
                .order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(0) != 0x46464952 || data.getInt(8) != 0x45564157 ||
                data.getShort(20) != 1 || data.getShort(22) != 1 || data.getShort(34) != 16)
            throw new IOException("Expected mono PCM");
        int rate = data.getInt(24);
        AudioReport.add("Исходный звук " + rate + " Гц");
        if (rate < 8000 || rate > 96000) throw new IOException("Invalid sample rate");
        data.position(12);
        while (data.remaining() >= 8) {
            int type = data.getInt();
            int size = data.getInt();
            if (size < 0 || size > data.remaining()) break;
            if (type == 0x61746164 && size >= 2) {
                ShortBuffer pcm = data.asShortBuffer();
                short[] out = new short[(int)((long)(size / 2) * SpeechEngine.RATE / rate)];
                int peak = 1;
                for (int i = 0; i < out.length; i++) {
                    double index = i * (double)rate / SpeechEngine.RATE;
                    int left = (int)index;
                    int a = pcm.get(left);
                    int b = pcm.get(Math.min(left + 1, size / 2 - 1));
                    out[i] = (short)(a + (b - a) * (index - left));
                    peak = Math.max(peak, Math.abs((int)out[i]));
                }
                if (peak < 64) throw new IOException("Silent voice");
                double gain = Math.min(4, 31000.0 / peak);
                if (gain > 1)
                    for (int i = 0; i < out.length; i++) out[i] = (short)(out[i] * gain);
                return out;
            }
            data.position(data.position() + size + size % 2);
        }
        throw new IOException("Missing PCM");
    }
}
