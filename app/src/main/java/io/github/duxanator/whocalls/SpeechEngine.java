package io.github.duxanator.whocalls;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class SpeechEngine {
    static final int RATE = 24000;
    private static volatile boolean ready;
    private static native boolean open(String directory);
    private static native short[] render(byte[] text,  int speed, int pitch);

    static synchronized void prepare(Context c) throws IOException {
        if (ready) return;
        File root = new File(c.getNoBackupFilesDir(), "speech-1");
        File done = new File(root, ".ready");
        if (!done.exists()) {
            String prefix = root.getCanonicalPath() + File.separator;
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(c.getAssets().open("speech.zip")))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    if (entry.isDirectory()) continue;
                    File file = new File(root, entry.getName());
                    if (!file.getCanonicalPath().startsWith(prefix)) throw new IOException("Unexpected asset");
                    File folder = file.getParentFile();
                    if (folder == null || (!folder.isDirectory() && !folder.mkdirs())) throw new IOException("Storage full");
                    try (FileOutputStream stream = new FileOutputStream(file)) {
                        byte[] bytes = new byte[32768];
                        int n;
                        while ((n = zip.read(bytes)) > 0) stream.write(bytes, 0, n);
                    }
                }
            }
            if (!done.createNewFile()) throw new IOException("Cannot unpack speech");
        }
        try {
            System.loadLibrary("whocalls");
            if (!open(root.getAbsolutePath())) throw new IOException("Cannot load voices");
            ready = true;
        } catch (LinkageError err) {
            throw new IOException("Unsupported CPU", err);
        }
    }

    static synchronized short[] speak(Context c, String text, Settings voice) throws IOException {
        if (text.isEmpty()) throw new IOException("Empty phrase");
        short[] local = LocalSpeech.render(c, text, voice);
        if (local != null) return local;
        AudioReport.add("Встроенная Елена, 24000 Гц");
        prepare(c);
        // Keep contact text as plain UTF-8. Never hand it to the SSML parser.
        short[] samples = render(text.getBytes(StandardCharsets.UTF_8), voice.speed, voice.pitch);
        if (samples == null || samples.length == 0) throw new IOException("Synthesis failed");
        return samples;
    }
}
