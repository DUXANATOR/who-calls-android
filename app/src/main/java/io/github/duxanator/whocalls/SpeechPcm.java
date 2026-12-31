package io.github.duxanator.whocalls;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 24 kHz mono. Keep the cached samples identical to the preview. */
final class SpeechPcm {
    static byte[] encode(short[] samples) {
        ByteBuffer data = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        data.asShortBuffer().put(samples);
        return data.array();
    }

    static short[] decode(byte[] data) {
        if (data.length == 0 || data.length % 2 != 0) throw new IllegalArgumentException();
        short[] samples = new short[data.length / 2];
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
        return samples;
    }

    // Windowed sinc, two fractional phases for 3:2 conversion. Suppress frequencies
    // above the new Nyquist limit before reducing the sample rate.
    private static double[] kernel(double phase) {
        double[] taps = new double[40];
        double sum = 0;
        for (int i = 0; i < taps.length; i++) {
            double x = i - 19 - phase;
            double angle = Math.PI * x / 20;
            double window = 0.42 + 0.5 * Math.cos(angle) + 0.08 * Math.cos(2 * angle);
            taps[i] = window * (x == 0 ? 0.58 : Math.sin(0.58 * Math.PI * x) / (Math.PI * x));
            sum += taps[i];
        }
        for (int i = 0; i < taps.length; i++) taps[i] /= sum;
        return taps;
    }

    private static final double[][] FILTER = {kernel(0), kernel(0.5)};

    static short[] to16k(short[] source) {
        short[] output = new short[source.length * 2 / 3];
        for (int i = 0; i < output.length; i++) {
            double[] taps = FILTER[i % 2];
            int start = i * 3 / 2 - 19;
            double value = 0;
            for (int k = 0; k < taps.length; k++) {
                int index = Math.max(0, Math.min(source.length - 1, start + k));
                value += source[index] * taps[k];
            }
            output[i] = clamp(value);
        }
        return output;
    }

    private static short clamp(double value) {
        return (short)Math.max(-32768, Math.min(32767, Math.round(value)));
    }

    // Reduce low-frequency rumble and gently lift consonants. Keep headroom
    // for the Bluetooth encoder. Do not amplify silence between words.
    static short[] clear(short[] source) {
        short[] result = new short[source.length];
        double bass = 0, low = 0, peak = 1;
        double[] speech = new double[source.length];
        for (int i = 0; i < source.length; i++) {
            bass += 0.035 * (source[i] - bass);
            double high = source[i] - bass;
            low += 0.32 * (high - low);
            speech[i] = high + 0.55 * (high - low);
            peak = Math.max(peak, Math.abs(speech[i]));
        }
        double gain = Math.min(3, 30000 / peak);
        for (int i = 0; i < result.length; i++) {
            double sample = speech[i] * gain;
            double magnitude = Math.abs(sample);
            if (magnitude > 12000) magnitude = 12000 + (magnitude - 12000) * 0.70;
            result[i] = clamp(Math.copySign(magnitude, sample));
        }
        return result;
    }
}
