package io.github.duxanator.whocalls;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class Announcements {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService AUDIO = Executors.newSingleThreadExecutor();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile boolean inPreview;

    static void cancel() {
        inPreview = false;
        SEQUENCE.incrementAndGet();
    }

    static void stopPreview() {
        if (inPreview) cancel();
    }

    @SuppressWarnings("deprecation")
    static int callState(Context c) {
        try {
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            return tm == null ? -1 : tm.getCallState();
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    static void preview(Context c, String name, String number, boolean hidden, Consumer<String> callback) {
        if (callState(c) > TelephonyManager.CALL_STATE_IDLE) {
            callback.accept("Проверка доступна после звонка");
            return;
        }
        long sequence = SEQUENCE.incrementAndGet();
        Context app = c.getApplicationContext();
        inPreview = true;
        AUDIO.execute(() -> {
            long now = SystemClock.elapsedRealtime();
            String result = report(app, name, number, hidden, true, now, now + 30_000,
                    () -> SEQUENCE.get() == sequence && callState(app) <= TelephonyManager.CALL_STATE_IDLE);
            if (SEQUENCE.get() == sequence) {
                inPreview = false;
                Diagnostics.log(app, "Проверка · " + result);
            }
            MAIN.post(() -> callback.accept(SEQUENCE.get() == sequence ? result : "Проверка остановлена"));
        });
    }

    static void ring(Context c, String raw, boolean supplied, long start, long deadline, Runnable finish) {
        inPreview = false;
        long sequence = SEQUENCE.incrementAndGet();
        AUDIO.execute(() -> {
            try {
                String number = raw;
                if (!supplied) {
                    long end = start + 1400;
                    while ((number = Screening.pending()) == null && SystemClock.elapsedRealtime() < end
                            && SEQUENCE.get() == sequence) SystemClock.sleep(35);
                }
                boolean hidden = supplied && (number == null || number.trim().isEmpty() || "-2".equals(number));
                if (!hidden && (CallerText.digits(number).isEmpty() || number.startsWith("-"))) {
                    AudioReport.begin(start, false);
                    Diagnostics.log(c, AudioReport.finish(c, "Android не передал номер"));
                    return;
                }
                long waitUntil = start + 850;
                while (callState(c) == TelephonyManager.CALL_STATE_IDLE
                        && SystemClock.elapsedRealtime() < waitUntil && sequence == SEQUENCE.get())
                    SystemClock.sleep(35);
                BooleanSupplier active = () -> SEQUENCE.get() == sequence &&
                        callState(c) == TelephonyManager.CALL_STATE_RINGING;
                String result = report(c, null, number, hidden, false, start, deadline, active);
                Diagnostics.log(c, result);
            } finally {
                finish.run();
            }
        });
    }

    private static String report(Context c, String name, String number, boolean hidden, boolean test,
                                 long start, long deadline, BooleanSupplier active) {
        AudioReport.begin(start, test);
        return AudioReport.finish(c, guarded(c, name, number, hidden, test, start, deadline, active));
    }

    private static String guarded(Context c, String name, String number, boolean hidden, boolean test,
                                  long start, long deadline, BooleanSupplier active) {
        try {
            Settings s = new Settings(c);
            AudioReport.add(s.stream.label + ", громкость " + s.volume + "%, скорость " + s.speed
                    + "%, высота " + s.pitch + "%, задержка " + s.delay + " с, чёткость " + (s.clarity ? "вкл" : "выкл"));
            if (!test && !s.enabled) return "Озвучивание выключено";
            if (!active.getAsBoolean()) return "Звонок уже завершён";
            if (!test && !Access.contacts(c)) return "Нет доступа к контактам";
            if (name == null && !hidden) name = Contacts.lookup(c, number);
            boolean known = name != null && !name.trim().isEmpty();
            String text = CallerText.phrase(name, number, hidden, s.mode);
            if (text.isEmpty()) return "Для незнакомых номеров выбрана тишина";
            if (!known && !test && !hidden && s.repeat &&
                    Privacy.recordUnknown(c, number, System.currentTimeMillis())) {
                text = "Повторный звонок. " + text;
            }
            if (Routes.available(c, s.device).isEmpty()) {
                if (!HandsFree.connected(c, s.device)) return Routes.missing(s);
                // Telecom can publish its SCO port after the first RINGING intent.
                long waitUntil = Math.min(deadline, start + Math.max(2000L,s.delay * 1000L));
                while (Routes.available(c, s.device).isEmpty()) {
                    if (!active.getAsBoolean()) return "Остановлено";
                    if (SystemClock.elapsedRealtime() >= waitUntil) return Routes.NO_CHANNEL;
                    SystemClock.sleep(90);
                }
            }
            if (s.volume == 0) return "Громкость речи равна нулю";
            short[] samples = known && !test ? NameAudio.load(c, text, s) : SpeechEngine.speak(c, text, s);
            AudioReport.levels(samples);
            if (s.clarity) {
                samples = SpeechPcm.clear(samples);
                AudioReport.add("После обработки");
                AudioReport.levels(samples);
            }
            long due = start + s.delay * 1000L;
            while (SystemClock.elapsedRealtime() < due) {
                if (!active.getAsBoolean() || SystemClock.elapsedRealtime() >= deadline) return "Остановлено";
                SystemClock.sleep(30);
            }
            return new Playback(c, s, active, deadline).play(samples);
        } catch (SecurityException denied) {
            return "Проверьте разрешения Android";
        } catch (IOException speech) {
            return "Не удалось озвучить текст";
        } catch (RuntimeException failed) {
            AudioReport.add(failed.getClass().getSimpleName());
            return "Ошибка чтения контакта или звука";
        }
    }
}
