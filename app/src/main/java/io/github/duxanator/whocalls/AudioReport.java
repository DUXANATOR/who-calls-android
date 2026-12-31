package io.github.duxanator.whocalls;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Never include the utterance, contact, number, device name or exception message. */
final class AudioReport {
    private static final ThreadLocal<AudioReport> current = new ThreadLocal<>();
    private final StringBuilder trace = new StringBuilder();
    private final long start;

    private AudioReport(long start, boolean test) {
        this.start = start;
        trace.append(new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(new Date()))
                .append(test ? " · Проверка" : " · Входящий звонок");
    }

    static void begin(long start, boolean test) {
        current.set(new AudioReport(start, test));
    }

    static void add(String event) {
        AudioReport report = current.get();
        if (report != null) report.trace.append("\n+")
                .append(SystemClock.elapsedRealtime() - report.start).append(" мс · ").append(event);
    }

    static void levels(SpeechPcm speech) {
        short[] samples = speech.samples();
        if (current.get() == null || samples.length == 0) return;
        long energy = 0;
        int peak = 0, clipped = 0;
        for (short sample : samples) {
            int value = Math.abs((int)sample);
            peak = Math.max(peak, value);
            if (value >= 32767) clipped++;
            energy += (long)value * value;
        }
        add(speech.source().label + ", " + speech.rate() + " Гц, " + speech.durationMs() + " мс, пик " + peak + "/32768, RMS "
                + Math.round(Math.sqrt((double)energy / samples.length)) + ", перегрузок " + clipped);
    }

    static synchronized String finish(Context c, String result) {
        AudioReport report = current.get();
        if (report == null) return result;
        add(result);
        current.remove();
        var prefs = Diagnostics.state(c);
        String previous = prefs.getString("audioReports", "");
        StringBuilder next = new StringBuilder(report.trace);
        int count = 1;
        for (String entry : previous.split("\n\n")) {
            if (entry.isEmpty() || count++ >= 8) break;
            next.append("\n\n").append(entry);
        }
        prefs.edit().putString("audioReports", next.toString()).apply();
        return result;
    }

    static android.net.Uri issue(Context c) {
        String[] parts = read(c).split("\n\n", 4);
        StringBuilder body = new StringBuilder("Что было слышно в гарнитуре: ").append("\n\n");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            body.append(parts[i]).append("\n\n");
        }
        return android.net.Uri.parse("https://github.com/DUXANATOR/who-calls-android/issues/new")
                .buildUpon().appendQueryParameter("title", "Проблема со звуком · " + BuildConfig.VERSION_NAME)
                .appendQueryParameter("body", body.toString()).build();
    }

    static String read(Context c) {
        return "Кто звонит? " + BuildConfig.VERSION_NAME + " · " + Build.MANUFACTURER + " "
                + Build.MODEL + " · Android " + Build.VERSION.RELEASE + "\n\n"
                + Diagnostics.state(c).getString("audioReports", "");
    }
}
