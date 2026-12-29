package io.github.duxanator.whocalls;

/** IMA ADPCM, mono. Local format: first signed sample, parity, then low nibble first. */
final class Adpcm {
    private static final int[] STEP = {
            7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,
            88,97,107,118,130,143,157,173,190,209,230,253,279,307,337,371,408,449,494,544,
            598,658,724,796,876,963,1060,1166,1282,1411,1552,1707,1878,2066,2272,2499,
            2749,3024,3327,3660,4026,4428,4871,5358,5894,6484,7132,7845,8630,9493,10442,
            11487,12635,13899,15289,16818,18500,20350,22385,24623,27086,29794,32767
    };
    private static final int[] INDEX = {-1,-1,-1,-1,2,4,6,8};
    private int sample, index;

    private Adpcm(int first) { sample = first; }

    private short advance(int code) {
        int step = STEP[index];
        int delta = (step >> 3) + ((code & 4) == 0 ? 0 : step)
                + ((code & 2) == 0 ? 0 : step >> 1) + ((code & 1) == 0 ? 0 : step >> 2);
        sample = Math.max(-32768, Math.min(32767, sample + ((code & 8) == 0 ? delta : -delta)));
        index = Math.max(0, Math.min(88, index + INDEX[code & 7]));
        return (short) sample;
    }

    static byte[] encode(short[] samples) {
        if (samples.length == 0) throw new IllegalArgumentException();
        Adpcm state = new Adpcm(samples[0]);
        byte[] out = new byte[3 + samples.length / 2];
        out[0] = (byte) samples[0];
        out[1] = (byte) (samples[0] >> 8);
        out[2] = (byte) (samples.length & 1);
        for (int i = 1; i < samples.length; i++) {
            int diff = samples[i] - state.sample;
            int code = diff < 0 ? 8 : 0;
            int step = STEP[state.index];
            diff = Math.abs(diff);
            if (diff >= step) { code |= 4; diff -= step; }
            if (diff >= (step >> 1)) { code |= 2; diff -= step >> 1; }
            if (diff >= (step >> 2)) code |= 1;
            state.advance(code);
            out[3 + (i - 1) / 2] |= (byte)(code << (((i - 1) & 1) * 4));
        }
        return out;
    }

    static short[] decode(byte[] data) {
        if (data.length < 3 || (data[2] & ~1) != 0) throw new IllegalArgumentException();
        int n = (data.length - 3) * 2 + data[2];
        if (n == 0) throw new IllegalArgumentException();
        short[] samples = new short[n];
        samples[0] = (short)((data[0] & 255) | (data[1] << 8));
        Adpcm state = new Adpcm(samples[0]);
        for (int i = 1; i < n; i++) {
            int code = (data[3 + (i - 1) / 2] >> (((i - 1) & 1) * 4)) & 15;
            samples[i] = state.advance(code);
        }
        return samples;
    }
}
