package io.github.duxanator.whocalls;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.TelephonyManager;
import java.util.concurrent.atomic.AtomicBoolean;

/** PHONE_STATE is exempt from the manifest implicit-broadcast ban. No resident service. */
public final class PhoneEvents extends BroadcastReceiver {
    private static boolean received;

    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context context, Intent intent) {
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) return;
        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (!TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state) || TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
                received = false;
                Screening.clear();
                Announcements.cancel();
            }
            return;
        }
        Announcements.stopPreview();
        Context c = context.getApplicationContext();
        if (received || !new Settings(c).enabled) return;
        boolean supplied = intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
        // The permission pair produces two broadcasts in arbitrary order. A missing key
        // is not a hidden caller. Do not consume the first callback if it has no number.
        if (!supplied && Access.callLog(c)) return;
        received = true;
        Diagnostics.state(c).edit().putLong("lastRing", System.currentTimeMillis()).apply();
        if (!supplied && !Access.screening(c)) {
            Diagnostics.log(c, "Не настроено получение номера");
            return;
        }
        String number = supplied ? intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) : null;
        long start = SystemClock.elapsedRealtime();
        int budget = (intent.getFlags() & Intent.FLAG_RECEIVER_FOREGROUND) != 0 ? 8400 : 24000;
        PendingResult result = goAsync();
        PowerManager.WakeLock wake = c.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WhoCalls:incoming");
        wake.acquire(budget + 600L);
        AtomicBoolean finished = new AtomicBoolean();
        Handler main = new Handler(Looper.getMainLooper());
        Runnable finish = new Runnable() {
            @Override public void run() {
                if (!finished.compareAndSet(false, true)) return;
                main.removeCallbacks(this);
                if (wake.isHeld()) wake.release();
                result.finish();
            }
        };
        main.postDelayed(finish, budget + 250L);
        Announcements.ring(c, number, supplied, start, start + budget, finish);
    }
}
