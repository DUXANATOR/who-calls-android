package io.github.duxanator.whocalls;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Native-rate mono audio. The private cache stores the original samples before any EQ. */
record SpeechPcm(short[] samples, int rate, Source source) {
    enum Source {
        SYSTEM("Системный синтезатор"), GOOGLE("Google TTS"), ELENA("Встроенная Елена");
        final String label;
        Source(String label) { this.label = label; }
    }

    private static final int MAGIC = 0x314d4350;
    private static final int HEADER = 12;

    SpeechPcm {
        if (rate < 8000 || rate > 96000 || samples.length == 0) throw new IllegalArgumentException();
    }

    byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(HEADER + samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(MAGIC).putInt(rate).putInt(source.ordinal());
        b.asShortBuffer().put(samples);
        return b.array();
    }

    static SpeechPcm decode(byte[] data) {
        if (data.length <= HEADER || data.length % 2 != 0) throw new IllegalArgumentException();
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt() != MAGIC) throw new IllegalArgumentException();
        int rate = b.getInt();
        int source = b.getInt();
        if (source < 0 || source >= Source.values().length) throw new IllegalArgumentException();
        short[] samples = new short[b.remaining() / 2];
        b.asShortBuffer().get(samples);
        return new SpeechPcm(samples, rate, Source.values()[source]);
    }

    int durationMs() { return (int)(samples.length * 1000L / rate); }

    SpeechPcm forStreet() {
        return new SpeechPcm(StreetSpeech.process(samples, rate), rate, source);
    }
}
