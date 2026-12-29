package io.github.duxanator.whocalls;

import android.net.Uri;
import android.os.SystemClock;
import android.telecom.Call;
import android.telecom.CallScreeningService;

/** Optional alternative when Android refuses the incoming-number permission. Never block or silence a call. */
public final class Screening extends CallScreeningService {
    private static volatile String recent;
    private static volatile long at;

    @Override public void onScreenCall(Call.Details details) {
        if (details.getCallDirection() != Call.Details.DIRECTION_INCOMING) return;
        Uri handle = details.getHandle();
        recent = handle != null && "tel".equals(handle.getScheme()) ? handle.getSchemeSpecificPart() : null;
        at = SystemClock.elapsedRealtime();
        respondToCall(details, new CallResponse.Builder().build());
        long stamp = at;
        getMainExecutor().execute(() -> new android.os.Handler(getMainLooper()).postDelayed(() -> {
            if (at == stamp) clear();
        }, 12_000));
    }

    static String pending() {
        return SystemClock.elapsedRealtime() - at < 12_000 ? recent : null;
    }

    static void clear() { recent = null; at = 0; }
}
