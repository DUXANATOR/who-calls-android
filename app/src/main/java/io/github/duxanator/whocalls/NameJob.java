package io.github.duxanator.whocalls;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Process;
import android.provider.ContactsContract;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** Event-driven preparation; no periodic service or polling. */
public final class NameJob extends JobService {
    private static final int BUILD = 12, WATCH = 13;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final AtomicInteger generation = new AtomicInteger();
    private Future<?> running;

    static void clear(Context c) {
        generation.incrementAndGet();
        c.getSystemService(JobScheduler.class).cancel(BUILD);
        Context app = c.getApplicationContext();
        Diagnostics.cache(app, "Очищаю имена…");
        Diagnostics.state(app).edit().putString("preparedAllNames", new Settings(app).voiceKey()).apply();
        WORK.execute(() -> {
            NameAudio.clear(app);
            Diagnostics.cache(app, "Кэш очищен");
        });
    }

    static boolean pending(Context c) {
        return c.getSystemService(JobScheduler.class).getPendingJob(BUILD) != null;
    }

    static void schedule(Context c, boolean force) {
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        ComponentName service = new ComponentName(c, NameJob.class);
        Settings s = new Settings(c);
        if (!Access.contacts(c) || !s.enabled) {
            generation.incrementAndGet();
            scheduler.cancel(BUILD);
            scheduler.cancel(WATCH);
            if (!Access.contacts(c)) {
                WORK.execute(() -> NameAudio.clear(c.getApplicationContext()));
                Diagnostics.state(c).edit().remove("preparedAllNames").remove("cache").apply();
            }
            return;
        }
        if (scheduler.getPendingJob(WATCH) == null) {
            watch(scheduler, service);
            force = true; // First opening after reboot: check for contact changes missed while off.
        }
        if (!force && s.voiceKey().equals(Diagnostics.state(c).getString("preparedAllNames", ""))) return;
        if (!force && scheduler.getPendingJob(BUILD) != null) return;
        generation.incrementAndGet();
        Diagnostics.cache(c, "Подготовка запланирована");
        scheduler.schedule(new JobInfo.Builder(BUILD, service)
                .setMinimumLatency(force ? 1700 : 300).setRequiresBatteryNotLow(true).build());
    }

    private static void watch(JobScheduler scheduler, ComponentName service) {
        scheduler.schedule(new JobInfo.Builder(WATCH, service)
                .addTriggerContentUri(new JobInfo.TriggerContentUri(ContactsContract.AUTHORITY_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(10000).setTriggerContentMaxDelay(60000).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (params.getJobId() == WATCH) {
            watch(getSystemService(JobScheduler.class), new ComponentName(this, NameJob.class));
            schedule(this, true);
            return false;
        }
        int id = generation.incrementAndGet();
        running = WORK.submit(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            try {
                build(id);
            } catch (RuntimeException | IOException problem) {
                Diagnostics.cache(this, "Подготовить имена не удалось. Попробуйте ещё раз.");
            } finally {
                if (id == generation.get() && !Thread.currentThread().isInterrupted()) jobFinished(params, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (params.getJobId() == BUILD && running != null) running.cancel(true);
        return true;
    }

    private boolean stopped(int id) {
        return Thread.currentThread().isInterrupted() || generation.get() != id || !Access.contacts(this);
    }

    private void build(int id) throws IOException {
        Settings voice = new Settings(this);
        if (!voice.enabled || stopped(id)) return;
        Diagnostics.cache(this, "Читаю контакты…");
        Set<String> names = Contacts.names(this);
        try (LocalSpeech local = names.isEmpty() ? null : LocalSpeech.open(this, voice)) {
            Settings selected = new Settings(this);
            if (stopped(id) || voice.speed != selected.speed || voice.pitch != selected.pitch
                    || !java.util.Objects.equals(voice.synth, selected.synth)) return;
            if (!names.isEmpty() && local == null && !selected.canCache(SpeechPcm.Source.ELENA)) {
                Diagnostics.cache(this, "Голос телефона временно недоступен. Попробуйте обновить имена позже.");
                return;
            }
            prepareNames(id, selected, names, local);
        }
    }

    private void prepareNames(int id, Settings voice, Set<String> names, LocalSpeech local) {
        Set<File> keep = new HashSet<>();
        for (String name : names) keep.add(NameAudio.file(this, name, voice));
        for (File file : NameAudio.entries(this)) {
            if (stopped(id)) return;
            if (!keep.contains(file)) file.delete();
        }
        int count = 0;
        for (String name : names) {
            if (stopped(id)) return;
            File file = NameAudio.file(this, name, voice);
            if (!file.isFile()) {
                if (count % 10 == 0) Diagnostics.cache(this, "Подготовлено " + count + " из " + names.size());
                SpeechPcm samples;
                try { samples = SpeechEngine.speak(this, name, voice, local); }
                catch (IOException badName) { continue; }
                if (stopped(id)) return;
                NameAudio.store(this, file, samples, voice);
            }
            if (file.isFile()) count++;
        }
        if (stopped(id)) return;
        Diagnostics.cache(this, names.isEmpty() ? "Нет контактов с номером" :
                "Подготовлено " + count + " из " + names.size() +
                (count == names.size() ? "" : ". Остальные имена прозвучат при звонке."));
        if (count == names.size()) {
            Diagnostics.state(this).edit().putString("preparedAllNames", voice.voiceKey()).apply();
        }
    }
}
