package io.github.shougao.androidcontrol;

import android.content.ContentResolver;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class ScreenshotUploader {
    interface Callback {
        void onResult(boolean ok, String message);
    }

    private static final String PATH = "/api/screenshots";

    private ScreenshotUploader() {
    }

    static void upload(Context context, String backendBaseUrl, String uuid,
                       PhotoMetadata photo, Callback callback) {
        if (backendBaseUrl == null || backendBaseUrl.isEmpty()) {
            callback.onResult(false, "backend_url_unset");
            return;
        }
        if (uuid == null || uuid.isEmpty()) {
            callback.onResult(false, "no_uuid");
            return;
        }
        if (photo == null || photo.uri == null) {
            callback.onResult(false, "missing photo");
            return;
        }
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        byte[] bytes;
        try (InputStream in = resolver.openInputStream(photo.uri)) {
            if (in == null) {
                callback.onResult(false, "openInputStream null");
                return;
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                baos.write(buf, 0, n);
            }
            bytes = baos.toByteArray();
        } catch (Exception ex) {
            callback.onResult(false, "read failed: " + ex.getMessage());
            return;
        }

        String mime = (photo.mimeType != null && !photo.mimeType.isEmpty()) ? photo.mimeType : "image/png";

        String ext = mime.contains("png") ? ".png" : (mime.contains("webp") ? ".webp" : ".jpg");
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                .format(new java.util.Date());
        String filename = stamp + "-" + uuid + ext;
        String boundary = "----androidcontrol" + System.nanoTime();
        String crlf = "\r\n";

        HttpURLConnection conn = null;
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();

            body.write(("--" + boundary + crlf).getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"uuid\"" + crlf + crlf)
                    .getBytes(StandardCharsets.UTF_8));
            body.write(uuid.getBytes(StandardCharsets.UTF_8));
            body.write(crlf.getBytes(StandardCharsets.UTF_8));

            body.write(("--" + boundary + crlf).getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"filename\"" + crlf + crlf)
                    .getBytes(StandardCharsets.UTF_8));
            body.write(filename.getBytes(StandardCharsets.UTF_8));
            body.write(crlf.getBytes(StandardCharsets.UTF_8));

            body.write(("--" + boundary + crlf).getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"" + crlf)
                    .getBytes(StandardCharsets.UTF_8));
            body.write(("Content-Type: " + mime + crlf + crlf).getBytes(StandardCharsets.UTF_8));
            body.write(bytes);
            body.write(crlf.getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "--" + crlf).getBytes(StandardCharsets.UTF_8));
            byte[] payload = body.toByteArray();

            URL url = new URL(backendBaseUrl + PATH);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            boolean ok = code >= 200 && code < 300;
            callback.onResult(ok, "HTTP " + code);
        } catch (Exception ex) {
            callback.onResult(false, "upload failed: " + ex.getMessage());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
