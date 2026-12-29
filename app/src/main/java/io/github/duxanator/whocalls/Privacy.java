package io.github.duxanator.whocalls;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Privacy {
    private static final long TEN_MINUTES = 600_000L;
    private static byte[] key;

    static synchronized String id(Context c, String text) {
        if (key == null) {
            SharedPreferences p = c.getSharedPreferences("salt", Context.MODE_PRIVATE);
            String stored = p.getString("key", null);
            if (stored != null) key = Base64.decode(stored, Base64.NO_WRAP);
            else {
                key = new byte[32];
                new SecureRandom().nextBytes(key);
                p.edit().putString("key", Base64.encodeToString(key, Base64.NO_WRAP)).apply();
            }
        }
        try {
            Mac hmac = Mac.getInstance("HmacSHA256");
            hmac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.encodeToString(hmac.doFinal(text.getBytes(StandardCharsets.UTF_8)),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (java.security.GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static synchronized boolean recordUnknown(Context c, String number, long now) {
        String digest = id(c, "unknown/" + CallerText.identity(number));
        SharedPreferences p = c.getSharedPreferences("repeats", Context.MODE_PRIVATE);
        long prev = p.getLong(digest, 0);
        SharedPreferences.Editor change = p.edit();
        for (Map.Entry<String, ?> item : p.getAll().entrySet()) {
            long age = now - (long) item.getValue();
            if (age < 0 || age > TEN_MINUTES) change.remove(item.getKey());
        }
        change.putLong(digest, now).apply();
        return prev > 0 && now >= prev && now - prev <= TEN_MINUTES;
    }

    static void clearHistory(Context c) {
        c.getSharedPreferences("repeats", Context.MODE_PRIVATE).edit().clear().apply();
    }
}
