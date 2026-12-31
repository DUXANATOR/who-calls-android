package io.github.duxanator.whocalls;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Routes {
    record Endpoint(AudioDeviceInfo device, String key, String name, boolean voice, boolean wired) {
        String kind() { return voice ? "Bluetooth · разговоры" : wired ? "Проводная" : "Bluetooth · медиа"; }
        int type() { return device.getType(); }
    }

    // Keep distinct headsets in their current order. Swap profiles only when
    // their identity is known: two hidden Bluetooth addresses prove nothing.
    static boolean preferMedia(int firstType, String firstKey, int otherType, String otherKey) {
        return firstType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                && otherType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                && !firstKey.isEmpty() && firstKey.equals(otherKey);
    }

    static void orderFallbacks(List<Endpoint> targets, boolean call) {
        targets.sort(java.util.Comparator.comparingInt(e -> {
            if (e.wired()) return 1;
            return e.voice() == call ? 0 : 2;
        }));
        if (!call) return;
        for (int i = 0; i < targets.size(); i++) {
            Endpoint first = targets.get(i);
            if (first.type() != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) continue;
            for (int j = i + 1; j < targets.size(); j++) {
                Endpoint other = targets.get(j);
                if (preferMedia(first.type(), first.key(), other.type(), other.key())) {
                    targets.add(i++, targets.remove(j));
                    break;
                }
            }
        }
    }

    static boolean supported(int type) {
        return switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_HEARING_AID -> true;
            default -> false;
        };
    }

    private static Endpoint describe(Context c, AudioDeviceInfo d) {
        int type = d.getType();
        boolean voice = type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
        boolean wired = type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_USB_HEADSET;
        String name = d.getProductName() == null ? "" : d.getProductName().toString().trim();
        if (name.isEmpty() || name.equals(Build.MODEL)) name = wired ? "Проводные наушники" : "Bluetooth-гарнитура";
        String key = wired ? "" : HandsFree.key(c,d.getAddress());
        return new Endpoint(d, key, name, voice, wired);
    }

    static List<Endpoint> available(Context c, String filter) {
        Map<Integer, Endpoint> items = new LinkedHashMap<>();
        AudioManager audio = c.getSystemService(AudioManager.class);
        if (audio == null) return List.of();
        try {
            for (AudioDeviceInfo d : audio.getAvailableCommunicationDevices()) include(c, items, d, filter);
            for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) include(c, items, d, filter);
        } catch (SecurityException ignored) {
            return List.of();
        }
        List<Endpoint> result = new ArrayList<>(items.values());
        return result;
    }

    private static void include(Context c, Map<Integer, Endpoint> items, AudioDeviceInfo d, String filter) {
        if (!d.isSink() || !supported(d.getType())) return;
        if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && isSpeaker(c, d)) return;
        Endpoint endpoint = describe(c, d);
        if (filter.isEmpty() || filter.equals(endpoint.key())) items.put(d.getId(), endpoint);
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static boolean isSpeaker(Context c, AudioDeviceInfo d) {
        if (!Access.bluetooth(c) || !android.bluetooth.BluetoothAdapter.checkBluetoothAddress(d.getAddress()))
            return false;
        try {
            var manager = c.getSystemService(android.bluetooth.BluetoothManager.class);
            if (manager == null || manager.getAdapter() == null) return false;
            var info = manager.getAdapter().getRemoteDevice(d.getAddress()).getBluetoothClass();
            if (info == null) return false;
            return switch (info.getDeviceClass()) {
                case android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
                        android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
                        android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER -> true;
                default -> false;
            };
        } catch (IllegalArgumentException | SecurityException unavailable) { return false; }
    }

    static boolean matches(Context c, Endpoint target, AudioDeviceInfo actual) {
        if (actual == null || !actual.isSink() || !supported(actual.getType())) return false;
        // A2DP and SCO can expose the same Bluetooth address with different audio paths.
        if (target.device().getType() != actual.getType()) return false;
        if (target.device().getId() == actual.getId() &&
                java.util.Objects.equals(target.device().getAddress(), actual.getAddress())) return true;
        return !target.key().isEmpty() && target.key().equals(describe(c, actual).key());
    }

    static String missing(Settings s) {
        return s.device.isEmpty() ? "Гарнитура не подключена" : "Выбранная гарнитура не подключена";
    }

    static final String NO_CHANNEL = "Гарнитура подключена, но Android не открыл разговорный канал";
}
