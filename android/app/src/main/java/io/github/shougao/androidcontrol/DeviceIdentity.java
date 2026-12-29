package io.github.shougao.androidcontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;
import java.util.UUID;

final class DeviceIdentity {
    private static final String PREFS = "androidcontrol.device";
    private static final String KEY = "device_id";
    private static String cachedId;

    private DeviceIdentity() {
    }

    static synchronized String currentId(Context context) {
        if (cachedId != null && !cachedId.isEmpty()) {
            return cachedId;
        }
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String stored = prefs.getString(KEY, "");
        if (stored != null && !stored.isEmpty()) {
            cachedId = stored;
            return stored;
        }
        String id = makeShortRandomId();
        prefs.edit().putString(KEY, id).apply();
        cachedId = id;
        return id;
    }

    private static String makeShortRandomId() {
        try {
            byte[] bytes = new byte[16];
            new SecureRandom().nextBytes(bytes);
            return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        } catch (RuntimeException ex) {
            return UUID.randomUUID().toString().replace("-", "");
        }
    }
}
