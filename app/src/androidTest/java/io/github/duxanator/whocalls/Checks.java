package io.github.duxanator.whocalls;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Dependency-free device checks. Run only on a disposable emulator, see README. */
public final class Checks extends Instrumentation {
    private int checks;
    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            Context c = getTargetContext();
            check(Updates.newer("1.10.0","1.9.9"), "numeric versions");
            check(!Updates.newer("1.1.0","1.1.0"), "no duplicate update");
            check(!Updates.newer("1.0.0","1.1.0"), "no rollback");
            check(!Updates.newer("2.0.0-beta","1.1.0"), "no beta");
            var asset = new org.json.JSONObject().put("name","KtoZvonit.apk").put("size",500)
                    .put("digest","sha256:" + "a".repeat(64));
            var metadata = new org.json.JSONObject().put("tag_name","v1.2.0")
                    .put("assets",new org.json.JSONArray().put(asset));
            check(Updates.parse(metadata,"1.1.0").version().equals("1.2.0"),"release asset");
            check(Updates.parse(metadata.put("prerelease",true),"1.1.0")==null,"skip preview");
            check(!Routes.supported(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), "speaker");
            check(!Routes.supported(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE), "earpiece");
            check(!Routes.supported(AudioDeviceInfo.TYPE_BLE_SPEAKER), "LE speaker");
            check(Routes.supported(AudioDeviceInfo.TYPE_BLUETOOTH_SCO), "hands-free");
            check(Routes.supported(AudioDeviceInfo.TYPE_WIRED_HEADSET), "wired");
            check(Routes.supported(AudioDeviceInfo.TYPE_BLE_HEADSET), "LE");
            check(Routes.supported(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP), "A2DP");
            check(Routes.supported(AudioDeviceInfo.TYPE_USB_HEADSET), "usb");
            check(CallerText.phrase("Лена", null, false, CallerText.Mode.QUIET).equals("Лена"), "contact");
            check(CallerText.phrase(null, "", true, CallerText.Mode.QUIET).equals("Номер скрыт"), "hidden");
            String num = "+7 (962) 123-57-57";
            String full = CallerText.phrase(null, num, false, CallerText.Mode.FULL);
            check(full.equals("плюс семь, девятьсот шестьдесят два, сто двадцать три, пятьдесят семь, пятьдесят семь"), "full");
            check(CallerText.phrase(null, num, false, CallerText.Mode.LAST).equals("пятьдесят семь, пятьдесят семь"), "tail");
            check(CallerText.phrase(null, "1230507", false, CallerText.Mode.LAST).equals("ноль пять, ноль семь"), "zeros");
            check(CallerText.phrase(null, "112", false, CallerText.Mode.BOTH).equals("Неизвестный, один, двенадцать"), "combined");
            check(CallerText.phrase(null, num, false, CallerText.Mode.NOTICE).equals("Неизвестный номер"), "notice");
            check(CallerText.phrase(null, num, false, CallerText.Mode.QUIET).isEmpty(), "silence");
            check(CallerText.phrase(null, null, false, CallerText.Mode.NOTICE).isEmpty(), "missing number");
            Privacy.clearHistory(c);
            check(!Privacy.recordUnknown(c, num, 1000000), "first");
            check(Privacy.recordUnknown(c, "89621235757", 1010000), "repeat");
            check(!Privacy.recordUnknown(c, num, 1610001), "expired");
            Privacy.clearHistory(c);

            Settings.prefs(c).edit().clear().commit();
            Settings s = new Settings(c);
            short[] one = SpeechEngine.speak(c, "Лена", s);
            verifyVoice(c, "elena", one);
            short[] longNumber = SpeechEngine.speak(c, full, s);
            verifyVoice(c, "full", longNumber);
            check(longNumber.length > one.length * 3, "whole phone number");
            byte[] data = SpeechPcm.encode(one);
            check(data.length == one.length * 2, "PCM size");
            short[] high = new short[2400];
            for (int i = 0; i < high.length; i++)
                high[i] = (short)(20000 * Math.sin(2 * Math.PI * 10000 * i / 24000));
            short[] filtered = SpeechPcm.to16k(high);
            int alias = 0;
            for (int i = 24; i < filtered.length - 24; i++)
                alias = Math.max(alias, Math.abs((int)filtered[i]));
            check(alias < 150, "SCO anti-aliasing");
            check(Arrays.equals(new short[32], SpeechPcm.clear(new short[32])), "silent input");
            for (int i = 0; i < 10; i++) {
                AudioReport.begin(android.os.SystemClock.elapsedRealtime(), true);
                AudioReport.add("sample-" + i);
                AudioReport.finish(c, "ok");
            }
            var issue = AudioReport.issue(c);
            String body = issue.getQueryParameter("body");
            check("github.com".equals(issue.getHost()) && issue.getPath().equals("/DUXANATOR/who-calls-android/issues/new"), "issue target");
            check(body.contains("sample-9") && body.contains("sample-8") && !body.contains("sample-7"), "two reports");
            check(!AudioReport.read(c).contains("sample-1") && AudioReport.read(c).contains("sample-2"), "report limit");
            Diagnostics.state(c).edit().remove("audioReports").commit();
            short[] decoded = SpeechPcm.decode(data);
            check(Arrays.equals(one, decoded), "lossless PCM");
            verifyVoice(c, "cached", decoded);
            if (Access.contacts(c)) {
                NameAudio.load(c, "Лена", s);
                check(Arrays.equals(NameAudio.load(c, "Лена", s), decoded), "cache hit");
                short[] phrase = new short[24000 * 10];
                File first = NameAudio.file(c, "test-0", s);
                try {
                    for (int i = 0; i < 27; i++) {
                        File entry = NameAudio.file(c, "test-" + i, s);
                        check(NameAudio.store(c, entry, phrase, s), "prepare beyond 12 MiB");
                    }
                    check(NameAudio.size(c) > 12L * 1024 * 1024 && first.isFile(), "keep earlier names");
                    check(NameAudio.store(c, NameAudio.file(c, "test-27", s), phrase, s)
                            && first.isFile(), "keep names during call");
                } finally {
                    for (int i = 0; i < 28; i++) NameAudio.file(c, "test-" + i, s).delete();
                }
            }

            Settings.prefs(c).edit().putInt("speed", 140).commit();
            short[] fast = SpeechEngine.speak(c, "Лена", new Settings(c));
            check(fast.length < one.length, "speed");
            Settings.prefs(c).edit().putInt("pitch", 120).commit();
            check(!Arrays.equals(fast, SpeechEngine.speak(c, "Лена", new Settings(c))), "pitch");
            Settings.prefs(c).edit().clear().commit();
            check(Playback.to16k(one).length == one.length * 2 / 3, "resampling");
            report.putString("results", checks + " passed, name " + one.length + " samples, number " +
                    longNumber.length / 24 + " ms");
            finish(Activity.RESULT_OK, report);
        } catch (Throwable problem) {
            report.putString("failure", android.util.Log.getStackTraceString(problem));
            finish(Activity.RESULT_CANCELED, report);
        }
    }

    private void verifyVoice(Context c, String name, short[] samples) throws Exception {
        int peak = 0;
        for (short n : samples) peak = Math.max(peak, Math.abs((int)n));
        check(peak > 1000 && samples.length > 2000, name);
        ByteBuffer b = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.asShortBuffer().put(samples);
        try (FileOutputStream stream = new FileOutputStream(new File(c.getCacheDir(), name + ".pcm"))) {
            stream.write(b.array());
        }
    }
}
