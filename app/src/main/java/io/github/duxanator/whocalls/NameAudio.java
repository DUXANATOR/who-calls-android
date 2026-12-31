package io.github.duxanator.whocalls;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** A bounded, disposable, app-private name cache. No contact rows, numbers or names in filenames. */
final class NameAudio {
    private static final long MAX_ENTRY = 1_056_000;
    private static final Object LOCK = new Object();

    static File folder(Context c) { return new File(c.getCacheDir(), "names"); }

    static File file(Context c, String name, Settings s) {
        return new File(folder(c), Privacy.id(c, "pcm2/" + s.voiceKey() + "/" + name) + ".pcm");
    }

    static short[] load(Context c, String name, Settings s) throws IOException {
        File file = file(c, name, s);
        synchronized (LOCK) {
            if (file.length() >= 4 && file.length() <= MAX_ENTRY) {
                try {
                    byte[] data = Files.readAllBytes(file.toPath());
                    short[] samples = SpeechPcm.decode(data);
                    AudioReport.add("кэш PCM");
                    file.setLastModified(System.currentTimeMillis());
                    return samples;
                } catch (IOException | IllegalArgumentException ignored) {
                    file.delete();
                }
            }
        }
        short[] samples = SpeechEngine.speak(c, name, s);
        store(c, file, samples, s);
        return samples;
    }

    static boolean store(Context c, File file, short[] samples, Settings s) {
        byte[] data = SpeechPcm.encode(samples);
        if (data.length > MAX_ENTRY) return false;
        synchronized (LOCK) {
            if (!new Settings(c).voiceKey().equals(s.voiceKey()) || !Access.contacts(c)) return false;
            File dir = folder(c);
            if (!dir.exists() && !dir.mkdirs()) return false;
            File tmp = new File(dir, ".writing");
            try {
                Files.write(tmp.toPath(), data);
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
                return true;
            } catch (IOException failed) {
                tmp.delete();
                return false;
            }
        }
    }

    static File[] entries(Context c) {
        File[] files = folder(c).listFiles((dir, name) -> name.endsWith(".ima") || name.endsWith(".pcm"));
        return files == null ? new File[0] : files;
    }

    static long size(Context c) {
        long size = 0;
        for (File file : entries(c)) size += file.length();
        return size;
    }

    static void clear(Context c) {
        synchronized (LOCK) {
            for (File file : entries(c)) file.delete();
        }
    }
}
