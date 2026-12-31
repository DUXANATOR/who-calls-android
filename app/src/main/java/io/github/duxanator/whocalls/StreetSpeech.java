package io.github.duxanator.whocalls;

/** Offline speech processing. Gain is interpolated across frames, never applied as a waveshaper. */
final class StreetSpeech {
    private static final double PEAK = 24000;

    static short[] process(short[] input, int rate) {
        double[] speech = new double[input.length];
        for (int i = 0; i < input.length; i++) speech[i] = input[i];

        // Apply half the EQ in each direction so the filters do not shift consonants in time.
        equalize(speech, rate);
        reverse(speech);
        equalize(speech, rate);
        reverse(speech);
        return limit(speech, rate);
    }

    private static void reverse(double[] data) {
        for (int i = 0, j = data.length - 1; i < j; i++, j--) {
            double sample = data[i];
            data[i] = data[j];
            data[j] = sample;
        }
    }

    private static void equalize(double[] speech, int rate) {
        // Butterworth high pass, then a broad 3.25 dB presence boost.
        double angle = 2 * Math.PI * 120 / rate;
        double alpha = Math.sin(angle) / Math.sqrt(2);
        double b0 = (1 + Math.cos(angle)) / 2;
        filter(speech, b0, -2 * b0, b0, 1 + alpha, -2 * Math.cos(angle), 1 - alpha);

        angle = 2 * Math.PI * 3150 / rate;
        alpha = Math.sin(angle) / (2 * 0.8);
        double amplitude = Math.pow(10, 3.25 / 40);
        double middle = -2 * Math.cos(angle);
        filter(speech, 1 + alpha * amplitude, middle, 1 - alpha * amplitude,
                1 + alpha / amplitude, middle, 1 - alpha / amplitude);
    }

    private static short[] limit(double[] speech, int rate) {
        int frame = rate / 100;
        int count = (speech.length + frame - 1) / frame;
        double[] gains = new double[count];
        for (int i = 0; i < count; i++) {
            double peak = 1;
            int start = frame * i, end = Math.min(speech.length, start + frame);
            for (int k = start; k < end; k++) {
                peak = Math.max(peak, Math.abs(speech[k]));
            }
            gains[i] = Math.min(1.65, PEAK / peak);
        }
        // Anticipate peaks, then recover slowly enough to avoid pumping between syllables.
        for (int i = count - 2; i >= 0; i--) gains[i] = Math.min(gains[i], gains[i + 1] * 1.14);
        for (int i = 1; i < count; i++) gains[i] = Math.min(gains[i], gains[i - 1] * 1.06);

        short[] output = new short[speech.length];
        for (int i = 0; i < count; i++) {
            // Both ends of the ramp obey this frame's peak ceiling.
            double from = Math.min(gains[i], gains[Math.max(0, i - 1)]);
            double to = Math.min(gains[i], gains[Math.min(count - 1, i + 1)]);
            int start = i * frame, end = Math.min(speech.length, start + frame);
            for (int k = start; k < end; k++) {
                double gain = from + (to - from) * (k - start) / frame;
                output[k] = (short)Math.round(speech[k] * gain);
            }
        }
        return output;
    }

    private static void filter(double[] data, double b0, double b1, double b2,
                               double a0, double a1, double a2) {
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < data.length; i++) {
            double x = data[i];
            double y = (b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            data[i] = y;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
        }
    }
}
