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

            int sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO, a2dp = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
            check(Routes.preferMedia(sco, "set", a2dp, "set"), "paired profiles");
            check(!Routes.preferMedia(sco, "", a2dp, ""), "two hidden addresses");
            check(!Routes.preferMedia(sco, "set", a2dp, "other"), "two different headsets");
            check(!Routes.preferMedia(sco, "set", AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "set"),
                    "no speaker fallback");
            check(!Routes.preferMedia(AudioDeviceInfo.TYPE_BLE_HEADSET, "le", a2dp, "le"), "LE unchanged");
            Settings.prefs(c).edit().clear().putInt("speed", 70).putInt("pitch", 103)
                    .putBoolean("clarity", true).putInt("volume", 53).putString("device", "fixed")
                    .putString("stream", SpeechStream.NOTIFICATION.name()).putInt("delay", 1)
                    .putBoolean("enabled", false).commit();
            Settings migrated = new Settings(c);
            check(!migrated.clarity && migrated.speed == 100 && migrated.pitch == 100, "neutral after upgrade");
            check(migrated.volume == 53 && migrated.stream == SpeechStream.NOTIFICATION
                    && "fixed".equals(migrated.device) && !migrated.enabled && migrated.delay == 1, "preserve settings");
            check(migrated.hasPreviousVoice() && migrated.previousSpeed == 70 && migrated.previousPitch == 103,
                    "previous tempo available");
            Settings.prefs(c).edit().putBoolean("clarity", true).putInt("pitch", 99).commit();
            Settings changed = new Settings(c);
            check(changed.clarity && changed.pitch == 99, "migration runs only once");
            check(Settings.restorePreviousVoice(c), "restore prior cadence");
            Settings restored = new Settings(c);
            check(restored.speed == 70 && restored.pitch == 103 && !restored.clarity && restored.volume == 53,
                    "restore cadence without EQ");
            check(!restored.hasPreviousVoice() && !Settings.restorePreviousVoice(c), "restore is one-shot");
            check(!restored.voiceKey().equals(migrated.voiceKey()), "do not play old tempo after migration");
            Settings.prefs(c).edit().clear().commit();
            Settings s = new Settings(c);
            check(!s.clarity && !s.hasPreviousVoice() && s.speed == 100 && s.pitch == 100
                    && s.stream == SpeechStream.CALL, "fresh defaults");
            SpeechPcm firstVoice = SpeechEngine.speak(c, "Лена", s);
            short[] one = firstVoice.samples();
            verifyVoice(c, "elena", one);
            SpeechPcm numberVoice = SpeechEngine.speak(c, full, s);
            short[] longNumber = numberVoice.samples();
            verifyVoice(c, "full", longNumber);
            verifyVoice(c, "street", numberVoice.forStreet().samples());
            SpeechPcm names = SpeechEngine.speak(c,
                    "Саша. Виктор. Максим. Ольга. Кристина. Степан. Денис. Светлана. Вера. Сергей. Наталья.", s);
            verifyVoice(c, "names", names.samples());
            verifyVoice(c, "outside", names.forStreet().samples());
            check(numberVoice.durationMs() > firstVoice.durationMs() * 3, "whole phone number");
            byte[] data = firstVoice.encode();
            check(Arrays.equals(new short[32], StreetSpeech.process(new short[32], 24000)), "silent input");
            for (int rate : new int[]{8000, 16000, 22050, 24000, 44100, 48000}) {
                verifySpeechFormat(rate);
            }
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
            Settings.prefs(c).edit().putBoolean("clarity", false).commit();
            Settings clean = new Settings(c);
            Settings.prefs(c).edit().putBoolean("clarity", true).commit();
            check(clean.voiceKey().equals(new Settings(c).voiceKey()), "EQ uses the same raw clip");
            SpeechPcm cached = SpeechPcm.decode(data);
            check(cached.rate() == firstVoice.rate() && cached.source() == firstVoice.source(), "cache format");
            short[] decoded = cached.samples();
            check(Arrays.equals(one, decoded), "lossless PCM");
            verifyVoice(c, "cached", decoded);
            if (Access.contacts(c)) {
                s = new Settings(c);
                NameAudio.load(c, "Лена", s);
                check(Arrays.equals(NameAudio.load(c, "Лена", s).samples(), decoded), "cache hit");
                SpeechPcm phrase = new SpeechPcm(new short[24000 * 10], 24000, firstVoice.source());
                File first = NameAudio.file(c, "test-0", s);
                SpeechPcm.Source other = firstVoice.source() == SpeechPcm.Source.ELENA
                        ? SpeechPcm.Source.SYSTEM : SpeechPcm.Source.ELENA;
                check(!NameAudio.store(c, first, new SpeechPcm(one, firstVoice.rate(), other), s),
                        "foreign engine cannot overwrite the selected voice");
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
            short[] fast = SpeechEngine.speak(c, "Лена", new Settings(c)).samples();
            check(fast.length < one.length, "speed");
            Settings.prefs(c).edit().putInt("pitch", 120).commit();
            check(!Arrays.equals(fast, SpeechEngine.speak(c, "Лена", new Settings(c)).samples()), "pitch");
            Settings.prefs(c).edit().clear().commit();
            report.putString("results", checks + " passed, name " + one.length + " samples, number " +
                    numberVoice.durationMs() + " ms");
            finish(Activity.RESULT_OK, report);
        } catch (Throwable problem) {
            report.putString("failure", android.util.Log.getStackTraceString(problem));
            finish(Activity.RESULT_CANCELED, report);
        }
    }

    private void verifySpeechFormat(int rate) throws Exception {
        short[] original = new short[rate / 5];
        for (int i = 0; i < original.length; i++) {
            original[i] = (short)(28000 * Math.sin(2 * Math.PI * 2300 * i / rate));
        }
        // Unknown, odd-length chunk before the format and data chunks.
        int bytes = original.length * 2;
        ByteBuffer wave = ByteBuffer.allocate(54 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        wave.putInt(0x46464952).putInt(46 + bytes).putInt(0x45564157);
        wave.putInt(0x4b4e554a).putInt(1).putShort((short)0);
        wave.putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)1);
        wave.putInt(rate).putInt(rate * 2).putShort((short)2).putShort((short)16);
        wave.putInt(0x61746164).putInt(bytes).asShortBuffer().put(original);
        SpeechPcm nativeVoice = LocalSpeech.decode(wave.array(), SpeechPcm.Source.SYSTEM);
        check(nativeVoice.rate() == rate && nativeVoice.durationMs() == 200, "native rate");
        short[] output = nativeVoice.forStreet().samples();
        check(Arrays.equals(original, nativeVoice.samples()), "original waveform preserved");
        check(output.length == original.length, "speech duration preserved");
        int peak = 0;
        for (short value : output) peak = Math.max(peak, Math.abs((int)value));
        check(peak > 1000 && peak <= 26000, "street headroom");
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
