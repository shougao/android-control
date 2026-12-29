package io.github.shougao.androidcontrol;

import android.os.Build;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class EventReporter {
    interface Callback {
        void onResult(boolean ok, String message);
    }

    private static final String ENDPOINT = "/api/events";

    private EventReporter() {
    }

    static void reportUploadSuccess(
            String backendBaseUrl,
            String sn,
            String deviceId,
            String deviceName,
            JSONObject payload,
            String uuid,
            Callback callback
    ) {
        if (backendBaseUrl == null || backendBaseUrl.isEmpty()) {
            if (callback != null) callback.onResult(false, "backend_url_unset");
            return;
        }
        if (sn == null || sn.isEmpty()) {
            if (callback != null) callback.onResult(false, "no_sn");
            return;
        }

        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("sn", sn);
            body.put("event_type", "upload_success");
            body.put("event_at", System.currentTimeMillis());
            body.put("device_id", deviceId == null ? "" : deviceId);
            body.put("device_name", deviceName == null ? Build.MANUFACTURER + " " + Build.MODEL : deviceName);
            body.put("payload", payload == null ? "" : payload.toString());
            if (uuid != null && !uuid.isEmpty()) {
                body.put("uuid", uuid);
            }

            URL url = new URL(backendBaseUrl + ENDPOINT);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(2000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            conn.setDoOutput(true);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(data);
            }
            int status = conn.getResponseCode();
            boolean ok = status >= 200 && status < 300;
            if (callback != null) callback.onResult(ok, ok ? "ok http " + status : "http_" + status);
        } catch (Exception ex) {
            if (callback != null) callback.onResult(false, "report failed: " + ex.getMessage());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
