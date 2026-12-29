package io.github.shougao.androidcontrol;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.OutputStream;

final class PhotoLibrarySaver {
    interface Callback {
        void onComplete(boolean ok, String message);
    }

    private static final String NAME_PREFIX = "androidcontrol_";

    private PhotoLibrarySaver() {
    }

    static void saveImageData(Context context, byte[] data, String contentType, Callback callback) {
        if (data == null || data.length == 0) {
            callback.onComplete(false, "invalid image data");
            return;
        }
        String extension = extensionFor(contentType, data);
        String mime = mimeFor(contentType, extension);
        String name = NAME_PREFIX + System.currentTimeMillis() + "." + extension;
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AndroidControl");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri uri = null;
        try {
            uri = resolver.insert(collection, values);
            if (uri == null) {
                callback.onComplete(false, "save failed: MediaStore insert returned null");
                return;
            }
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) {
                    throw new IllegalStateException("openOutputStream returned null");
                }
                out.write(data);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Images.Media.IS_PENDING, 0);
                resolver.update(uri, done, null, null);
            }
            callback.onComplete(true, "saved to Photos: " + uri);
        } catch (Exception ex) {
            if (uri != null) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Exception ignored) {
                }
            }
            callback.onComplete(false, "save failed: " + ex.getMessage());
        }
    }

    static int deleteReceivedOlderThan(Context context, long maxAgeMs) {
        long cutoffSec = (System.currentTimeMillis() - maxAgeMs) / 1000L;
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String selection = MediaStore.Images.Media.DISPLAY_NAME + " LIKE ? AND "
                + MediaStore.Images.Media.DATE_ADDED + " < ?";
        String[] args = {NAME_PREFIX + "%", String.valueOf(cutoffSec)};
        try {
            return resolver.delete(collection, selection, args);
        } catch (Exception ex) {
            return -1;
        }
    }

    private static String extensionFor(String contentType, byte[] data) {
        String ct = contentType == null ? "" : contentType.toLowerCase();
        if (ct.contains("png")) {
            return "png";
        }
        if (ct.contains("webp")) {
            return "webp";
        }
        if (ct.contains("gif")) {
            return "gif";
        }
        if (data.length >= 8 && (data[0] & 0xff) == 0x89 && data[1] == 0x50 && data[2] == 0x4e && data[3] == 0x47) {
            return "png";
        }
        return "jpg";
    }

    private static String mimeFor(String contentType, String extension) {
        String ct = contentType == null ? "" : contentType.toLowerCase();
        if (ct.startsWith("image/")) {
            return ct.split(";", 2)[0].trim();
        }
        if ("png".equals(extension)) {
            return "image/png";
        }
        if ("webp".equals(extension)) {
            return "image/webp";
        }
        if ("gif".equals(extension)) {
            return "image/gif";
        }
        return "image/jpeg";
    }
}
