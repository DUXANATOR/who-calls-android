package io.github.duxanator.whocalls;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Connection is not a guarantee of audio availability. Some HFP devices expose SCO only on demand. */
@SuppressLint("MissingPermission")
final class HandsFree implements BluetoothProfile.ServiceListener, AutoCloseable {
    record Headset(String key, String name) {}
    private final Context app;
    private final Consumer<List<Headset>> callback;
    private final BluetoothAdapter adapter;
    private BluetoothProfile service;
    private boolean closed;
    private long checkedAt;
    private String checkedKey;
    private Boolean currentAudio;

    HandsFree(Context context, Consumer<List<Headset>> callback) {
        this.app = context.getApplicationContext();
        this.callback = callback;
        BluetoothManager manager = app.getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
    }

    boolean start() {
        try {
            return adapter != null && Access.bluetooth(app) && adapter.isEnabled()
                    && adapter.getProfileProxy(app, this, BluetoothProfile.HEADSET);
        } catch (RuntimeException unavailable) { return false; }
    }

    static String key(Context c, String address) {
        if (address == null || address.isEmpty() || address.equals("02:00:00:00:00:00")
                || address.equals("00:00:00:00:00:00")) return "";
        return Privacy.id(c,"headset/" + address.toUpperCase(java.util.Locale.ROOT));
    }

    @Override public synchronized void onServiceConnected(int profile, BluetoothProfile proxy) {
        service = proxy;
        checkedKey = null;
        if (closed) { close(); return; }
        refresh();
    }
    synchronized void refresh() {
        if (service == null || closed) return;
        List<Headset> connected = new ArrayList<>();
        try {
            for (BluetoothDevice d : service.getConnectedDevices()) {
                String name = d.getName();
                connected.add(new Headset(key(app,d.getAddress()),
                        name == null ? "Bluetooth-гарнитура" : name));
            }
        } catch (RuntimeException ignored) {}
        callback.accept(connected);
    }

    // AudioTrack can report a selected SCO port while the HFP link is still starting.
    // A null result means the device/ROM does not expose a matching profile.
    synchronized Boolean audioConnected(String wanted) {
        if (!(service instanceof BluetoothHeadset headset) || closed) return null;
        long now = android.os.SystemClock.elapsedRealtime();
        if (wanted.equals(checkedKey) && now - checkedAt < 100) return currentAudio;
        checkedKey = wanted;
        checkedAt = now;
        currentAudio = null;
        try {
            for (BluetoothDevice d : headset.getConnectedDevices()) {
                if (!wanted.isEmpty() && !wanted.equals(key(app,d.getAddress()))) continue;
                currentAudio = headset.isAudioConnected(d);
                if (currentAudio) break;
            }
        } catch (RuntimeException unavailable) { currentAudio = null; }
        return currentAudio;
    }

    @Override public synchronized void onServiceDisconnected(int profile) {
        service = null;
        if (!closed) callback.accept(List.of());
    }

    @Override public synchronized void close() {
        closed = true;
        if (service != null && adapter != null) {
            try { adapter.closeProfileProxy(BluetoothProfile.HEADSET, service); }
            catch (RuntimeException ignored) {}
        }
        service = null;
    }

    // Only on a worker thread, only if AudioManager has no usable endpoint.
    static boolean connected(Context c, String wanted) {
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        CountDownLatch bound = new CountDownLatch(1);
        boolean[] found = {false};
        try (HandsFree listener = new HandsFree(c, devices -> {
            for (Headset d : devices)
                if (wanted.isEmpty() || wanted.equals(d.key())) found[0] = true;
            bound.countDown();
        })) {
            return listener.start() && bound.await(600, TimeUnit.MILLISECONDS) && found[0];
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
