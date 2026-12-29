package io.github.shougao.androidcontrol;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;

import java.util.Locale;

final class ScreenshotObserver {
    interface Callback {
        void onScreenshotDetected(PhotoMetadata photo);

        void onLog(String message);
    }

    private static final String PREFS = "androidcontrol.screenshots";
    private static final String KEY_LAST_ID = "last_seen_id";

    private final Context context;
    private final Callback callback;
    private final HandlerThread thread;
    private final Handler handler;
    private final SharedPreferences prefs;

    private long lastSeenId;
    private ContentObserver observer;
    private boolean registered;

    ScreenshotObserver(Context ctx, Callback cb) {
        this.context = ctx.getApplicationContext();
        this.callback = cb;
        this.thread = new HandlerThread("ScreenshotObserver");
        this.thread.start();
        this.handler = new Handler(thread.getLooper());
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long stored = prefs.getLong(KEY_LAST_ID, -1);
        if (stored < 0) {
            handler.post(this::initializeLastSeenId);
        } else {
            this.lastSeenId = stored;
        }
    }

    synchronized boolean isRegistered() {
        return registered;
    }

    synchronized void register() {
        if (registered) {
            return;
        }
        observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                handler.post(ScreenshotObserver.this::scanForNewScreenshots);
            }
        };
        try {
            context.getContentResolver().registerContentObserver(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            registered = true;
            callback.onLog("screenshot observer registered (lastId=" + lastSeenId + ")");
        } catch (Exception ex) {
            callback.onLog("screenshot observer register failed: " + ex.getMessage());
        }
    }

    synchronized void unregister() {
        if (!registered) {
            return;
        }
        try {
            context.getContentResolver().unregisterContentObserver(observer);
        } catch (Exception ignored) {
        }
        registered = false;
    }

    void shutdown() {
        unregister();
        thread.quitSafely();
    }

    private void initializeLastSeenId() {
        long max = queryMaxId();
        this.lastSeenId = max;
        prefs.edit().putLong(KEY_LAST_ID, max).apply();
        callback.onLog("screenshot observer initialized at id=" + max);
    }

    private long queryMaxId() {
        Uri uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {MediaStore.Images.Media._ID};
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(uri, projection, null, null,
                MediaStore.Images.Media._ID + " DESC")) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception ex) {
            callback.onLog("query max id failed: " + ex.getMessage());
        }
        return 0;
    }

    private void scanForNewScreenshots() {
        Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        ContentResolver resolver = context.getContentResolver();
        boolean isQPlus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        String[] projection = isQPlus
                ? new String[]{
                        MediaStore.Images.Media._ID,
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.RELATIVE_PATH,
                        MediaStore.Images.Media.MIME_TYPE,
                        MediaStore.Images.Media.SIZE,
                        MediaStore.Images.Media.WIDTH,
                        MediaStore.Images.Media.HEIGHT,
                        MediaStore.Images.Media.ORIENTATION,
                        MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.DATE_MODIFIED,
                        MediaStore.Images.Media.DATE_TAKEN,
                        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                }
                : new String[]{
                        MediaStore.Images.Media._ID,
                        MediaStore.Images.Media.DISPLAY_NAME,
                        MediaStore.Images.Media.DATA,
                        MediaStore.Images.Media.MIME_TYPE,
                        MediaStore.Images.Media.SIZE,
                        MediaStore.Images.Media.WIDTH,
                        MediaStore.Images.Media.HEIGHT,
                        MediaStore.Images.Media.ORIENTATION,
                        MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.DATE_MODIFIED,
                        MediaStore.Images.Media.DATE_TAKEN,
                        MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                };
        String selection = MediaStore.Images.Media._ID + " > ?";
        String[] args = {String.valueOf(lastSeenId)};
        String order = MediaStore.Images.Media._ID + " ASC";
        try (Cursor cursor = resolver.query(base, projection, selection, args, order)) {
            if (cursor == null) {
                return;
            }
            int idIdx = cursor.getColumnIndex(MediaStore.Images.Media._ID);
            int nameIdx = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
            int pathIdx = cursor.getColumnIndex(isQPlus
                    ? MediaStore.Images.Media.RELATIVE_PATH
                    : MediaStore.Images.Media.DATA);
            int mimeIdx = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE);
            int sizeIdx = cursor.getColumnIndex(MediaStore.Images.Media.SIZE);
            int widthIdx = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH);
            int heightIdx = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT);
            int orientIdx = cursor.getColumnIndex(MediaStore.Images.Media.ORIENTATION);
            int addedIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED);
            int modIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED);
            int takenIdx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN);
            int bucketIdx = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);

            while (cursor.moveToNext()) {
                long id = cursor.getLong(idIdx);
                String name = nameIdx >= 0 ? cursor.getString(nameIdx) : null;
                String pathOrData = pathIdx >= 0 ? cursor.getString(pathIdx) : null;
                String bucket = bucketIdx >= 0 ? cursor.getString(bucketIdx) : null;

                if (id > lastSeenId) {
                    lastSeenId = id;
                    prefs.edit().putLong(KEY_LAST_ID, lastSeenId).apply();
                }
                if (!isScreenshot(name, pathOrData, bucket)) {
                    continue;
                }
                PhotoMetadata meta = new PhotoMetadata();
                meta.uri = ContentUris.withAppendedId(base, id);
                meta.id = id;
                meta.displayName = name;
                meta.relativePath = isQPlus ? pathOrData : null;
                meta.dataPath = isQPlus ? null : pathOrData;
                meta.mimeType = mimeIdx >= 0 ? cursor.getString(mimeIdx) : null;
                meta.sizeBytes = sizeIdx >= 0 ? cursor.getLong(sizeIdx) : 0;
                meta.width = widthIdx >= 0 ? cursor.getInt(widthIdx) : 0;
                meta.height = heightIdx >= 0 ? cursor.getInt(heightIdx) : 0;
                meta.orientation = orientIdx >= 0 ? cursor.getInt(orientIdx) : 0;
                meta.dateAddedSec = addedIdx >= 0 ? cursor.getLong(addedIdx) : 0;
                meta.dateModifiedSec = modIdx >= 0 ? cursor.getLong(modIdx) : 0;
                meta.dateTakenMs = takenIdx >= 0 ? cursor.getLong(takenIdx) : 0;
                meta.bucketName = bucket;
                callback.onScreenshotDetected(meta);
            }
        } catch (Exception ex) {
            callback.onLog("screenshot scan error: " + ex.getMessage());
        }
    }

    private static boolean isScreenshot(String displayName, String pathOrData, String bucket) {
        String n = displayName == null ? "" : displayName.toLowerCase(Locale.US);
        String p = pathOrData == null ? "" : pathOrData.toLowerCase(Locale.US);
        String b = bucket == null ? "" : bucket.toLowerCase(Locale.US);
        if (p.contains("/screenshots/") || p.contains("/screenshot/")) {
            return true;
        }
        if (p.startsWith("screenshots") || p.startsWith("pictures/screenshots") || p.startsWith("dcim/screenshots")) {
            return true;
        }
        if (b.contains("screenshot")) {
            return true;
        }
        if (n.startsWith("screenshot") || n.startsWith("screen_shot") || n.startsWith("screen-shot")) {
            return true;
        }
        if (displayName != null && (displayName.contains("截屏") || displayName.contains("截图"))) {
            return true;
        }
        return false;
    }
}
