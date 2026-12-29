package io.github.shougao.androidcontrol;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ControlService extends Service implements UploadHttpServer.Listener,
        ScreenshotObserver.Callback, UsbEspMonitor.Listener {
    static final String ACTION_START = "io.github.shougao.androidcontrol.START";
    static final String ACTION_STOP_SERVER = "io.github.shougao.androidcontrol.STOP_SERVER";
    static final String ACTION_START_SERVER = "io.github.shougao.androidcontrol.START_SERVER";
    static final String ACTION_SET_BACKEND = "io.github.shougao.androidcontrol.SET_BACKEND";
    static final String ACTION_CLEAR_LOGS = "io.github.shougao.androidcontrol.CLEAR_LOGS";
    static final String EXTRA_BACKEND = "backend";
    static final String STATUS_ACTION = "io.github.shougao.androidcontrol.STATUS";
    static final String PREFS = "androidcontrol.settings";
    static final String KEY_BACKEND = "backend_base_url";
    static final String DEFAULT_BACKEND_BASE_URL = "";
    static final int LISTEN_PORT = 9010;

    private static final String CHANNEL_ID = "android_control";
    private static final int NOTIFICATION_ID = 9010;

    private static final long RECEIVED_IMAGE_TTL_MS = 60L * 60L * 1000L;
    private static final long RECEIVED_IMAGE_SWEEP_INTERVAL_MS = 20L * 60L * 1000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<String> logs = new ArrayList<>();
    private UploadHttpServer server;
    private PowerManager.WakeLock wakeLock;
    private ScreenshotObserver screenshotObserver;
    private UsbEspMonitor espMonitor;
    private android.net.ConnectivityManager connectivityManager;
    private android.net.ConnectivityManager.NetworkCallback wifiCallback;
    private volatile UsbEspMonitor.EspInfo currentEspInfo;
    private volatile String espLastEvent = "none";
    private volatile long espLastEventAt = 0L;

    private volatile String currentUuid;
    private volatile long lastUuidReadAt = 0L;

    private volatile String lastConsumedUuid = null;
    private String backendBaseUrl = DEFAULT_BACKEND_BASE_URL;
    private String reportStatus = "idle";
    private String lastResult = "";
    private String photoAuthStatus = "unknown";
    private String screenshotStatus = "idle";
    private String lastNotificationText = "";
    private long lastReceivedSweepAt = 0L;

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            reportHeartbeat();
            sweepOldReceivedImages();
            mainHandler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(KEY_BACKEND, "");
        backendBaseUrl = normalizeBaseUrl(saved);
        server = new UploadHttpServer(this, this);
        screenshotObserver = new ScreenshotObserver(this, this);
        espMonitor = new UsbEspMonitor(this, this);
        createNotificationChannel();
        acquireWakeLock();
        refreshPhotoStatus();

        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Exception ex) {
            appendLog("startForeground denied: " + ex.getMessage());
            stopSelf();
            return;
        }
        startServerIfNeeded();
        registerScreenshotObserverIfPermitted();
        espMonitor.register();
        registerWifiCallback();
        mainHandler.post(heartbeatRunnable);
    }

    private void registerWifiCallback() {
        try {
            connectivityManager = (android.net.ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connectivityManager == null) {
                return;
            }
            android.net.NetworkRequest request = new android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            wifiCallback = new android.net.ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(android.net.Network network) {
                    appendLog("wifi connected, refreshing ip + reporting");
                    reportHeartbeatImmediate();
                }
            };
            connectivityManager.registerNetworkCallback(request, wifiCallback);
        } catch (Exception ex) {
            appendLog("wifi callback register failed: " + ex.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP_SERVER.equals(action)) {
            stopServer();
        } else if (ACTION_START_SERVER.equals(action) || ACTION_START.equals(action)) {
            startServerIfNeeded();
        } else if (ACTION_SET_BACKEND.equals(action)) {
            String value = intent.getStringExtra(EXTRA_BACKEND);
            saveServerBaseUrl(value);
        } else if (ACTION_CLEAR_LOGS.equals(action)) {
            logs.clear();
        }
        publishStatus();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(heartbeatRunnable);
        stopServer();
        if (screenshotObserver != null) {
            screenshotObserver.shutdown();
        }
        if (espMonitor != null) {
            espMonitor.unregister();
        }
        if (connectivityManager != null && wifiCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiCallback);
            } catch (Exception ignored) {
            }
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        io.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onLog(String message) {
        appendLog(message);
    }

    @Override
    public void onImageSaved(boolean ok, String message) {
        lastResult = ok ? message : getString(R.string.save_failed, message);
        refreshPhotoStatus();
        publishStatus();
    }

    @Override
    public void onEspAttached(UsbEspMonitor.EspInfo info) {
        currentEspInfo = info;
        espLastEvent = "attached";
        espLastEventAt = info.observedAt;
        appendLog("esp32 attached: vid=0x" + Integer.toHexString(info.vendorId)
                + " pid=0x" + Integer.toHexString(info.productId)
                + " name=" + info.productName
                + " serial=" + info.serialNumber);
        reportHeartbeatImmediate();
    }

    @Override
    public void onEspDetached(UsbEspMonitor.EspInfo info) {
        currentEspInfo = null;
        espLastEvent = "detached";
        espLastEventAt = System.currentTimeMillis();
        appendLog("esp32 detached: vid=0x" + Integer.toHexString(info.vendorId)
                + " pid=0x" + Integer.toHexString(info.productId)
                + " name=" + info.productName);
        reportHeartbeatImmediate();
    }

    private void reportHeartbeatImmediate() {
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.post(heartbeatRunnable);
    }

    @Override
    public void onScreenshotDetected(PhotoMetadata photo) {
        appendLog("screenshot detected: " + photo.displayName + " (" + photo.width + "x" + photo.height + ", " + photo.sizeBytes + "B)");
        publishStatus();
        String base = normalizeBaseUrl(backendBaseUrl);

        io.execute(() -> {
            EspUuidReader.Result r = EspUuidReader.read(this);
            appendLog("esp-uuid: " + r.diag);
            String uuid = r.ok() ? r.uuid : null;
            boolean commanded = uuid != null && !uuid.equals(lastConsumedUuid);
            if (!commanded) {
                screenshotStatus = "manual, kept " + currentTimeText();
                publishStatus();
                return;
            }
            lastConsumedUuid = uuid;
            currentUuid = uuid;
            lastUuidReadAt = System.currentTimeMillis();
            screenshotStatus = "uploading " + photo.displayName;
            publishStatus();

            ScreenshotUploader.upload(this, base, uuid, photo, (ok, message) -> {
                screenshotStatus = (ok ? "ok " : "fail ") + currentTimeText() + " " + message;
                appendLog("screenshot " + (ok ? "ok: " : "failed: ") + message + " (uuid=" + uuid + ")");
                if (ok) {
                    reportUploadSuccess(base, photo, message);
                }
            });
        });
    }

    private void reportUploadSuccess(String base, PhotoMetadata photo, String uploadMessage) {
        UsbEspMonitor.EspInfo esp = currentEspInfo;
        if (esp == null || esp.serialNumber == null || esp.serialNumber.isEmpty()) {
            return;
        }
        final String sn = esp.serialNumber;
        final String deviceId = DeviceIdentity.currentId(this);
        final String deviceName = Build.MANUFACTURER + " " + Build.MODEL;
        final String uuid = currentUuid;
        JSONObject payload = new JSONObject();
        try {
            payload.put("display_name", photo.displayName == null ? "" : photo.displayName);
            payload.put("size_bytes", photo.sizeBytes);
            payload.put("width", photo.width);
            payload.put("height", photo.height);
            payload.put("upload_message", uploadMessage == null ? "" : uploadMessage);
        } catch (Exception ignored) {
        }
        io.execute(() -> EventReporter.reportUploadSuccess(
                base, sn, deviceId, deviceName, payload, uuid,
                (ok, message) -> appendLog("event " + (ok ? "ok: " : "failed: ") + message)
        ));
    }

    private void startServerIfNeeded() {
        if (server.isRunning()) {
            return;
        }
        try {
            server.start(LISTEN_PORT);
            appendLog("server started on port " + LISTEN_PORT);
        } catch (Exception ex) {
            appendLog("server start failed: " + ex.getMessage());
            lastResult = getString(R.string.start_failed, ex.getMessage());
        }
    }

    private void registerScreenshotObserverIfPermitted() {
        if (screenshotObserver == null || screenshotObserver.isRegistered()) {
            return;
        }
        String perm = Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.READ_MEDIA_IMAGES
                : android.Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            screenshotObserver.register();
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            appendLog("server stopped");
        }
    }

    private void reportHeartbeat() {
        if (!server.isRunning()) {
            startServerIfNeeded();
        }
        refreshPhotoStatus();
        registerScreenshotObserverIfPermitted();

        if (espMonitor != null) {
            espMonitor.retryPermissionIfNeeded();
        }
        List<String> ips = NetworkInfo.localIPv4Addresses();
        String ip = NetworkInfo.preferredUploadIPv4(ips);
        if (ip == null) {
            reportStatus = "no_wifi_ipv4";
            publishStatus();
            return;
        }
        String base = normalizeBaseUrl(backendBaseUrl);
        if (base.isEmpty()) {
            reportStatus = "backend_url_unset";
            publishStatus();
            return;
        }
        io.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("ip", ip);
                payload.put("port", LISTEN_PORT);
                payload.put("health_path", "/health");
                payload.put("upload_url", "http://" + ip + ":" + LISTEN_PORT + "/upload");
                payload.put("source", "android-control-app");
                payload.put("app_status", server.isRunning() ? "running" : "stopped");
                payload.put("photo_auth_status", photoAuthStatus);
                payload.put("device_name", Build.MANUFACTURER + " " + Build.MODEL);
                payload.put("device_id", DeviceIdentity.currentId(this));
                payload.put("is_server_running", server.isRunning());
                payload.put("last_result", lastResult);
                payload.put("screenshot_watcher", screenshotObserver != null && screenshotObserver.isRegistered() ? "watching" : "off");
                payload.put("screenshot_status", screenshotStatus);

                UsbEspMonitor.EspInfo esp = currentEspInfo;
                payload.put("esp32_connected", esp != null);
                if (esp != null) {
                    payload.put("esp32_vendor_id", String.format(Locale.US, "0x%04X", esp.vendorId));
                    payload.put("esp32_product_id", String.format(Locale.US, "0x%04X", esp.productId));
                    payload.put("esp32_product_name", esp.productName == null ? "" : esp.productName);
                    payload.put("esp32_manufacturer_name", esp.manufacturerName == null ? "" : esp.manufacturerName);
                    payload.put("sn", esp.serialNumber == null ? "" : esp.serialNumber);
                }
                payload.put("esp32_last_event", espLastEvent);
                payload.put("esp32_last_event_at", espLastEventAt);
                String uuid = currentUuid;
                if (uuid != null && !uuid.isEmpty()) {
                    payload.put("uuid", uuid);
                }
                URL url = new URL(base + "/api/devices/heartbeat");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(900);
                conn.setReadTimeout(900);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Accept", "application/json");
                conn.setDoOutput(true);
                byte[] data = payload.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(data.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(data);
                }
                int status = conn.getResponseCode();
                reportStatus = status >= 200 && status < 300 ? "ok " + currentTimeText() : "http_" + status;
                conn.disconnect();
            } catch (Exception ex) {
                reportStatus = "report_failed: " + ex.getMessage();
            }
            publishStatus();
        });
        publishStatus();
    }

    private void saveServerBaseUrl(String value) {
        backendBaseUrl = normalizeBaseUrl(value);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_BACKEND, backendBaseUrl).apply();
        appendLog("saved backend url: " + backendBaseUrl);
    }

    private void refreshPhotoStatus() {
        String perm;
        if (Build.VERSION.SDK_INT >= 33) {
            perm = android.Manifest.permission.READ_MEDIA_IMAGES;
        } else if (Build.VERSION.SDK_INT >= 29) {
            perm = android.Manifest.permission.READ_EXTERNAL_STORAGE;
        } else {
            perm = android.Manifest.permission.WRITE_EXTERNAL_STORAGE;
        }
        photoAuthStatus = checkSelfPermission(perm)
                == android.content.pm.PackageManager.PERMISSION_GRANTED ? "authorized" : "not_determined_or_denied";
    }

    private void publishStatus() {
        ArrayList<String> ips = new ArrayList<>(NetworkInfo.localIPv4Addresses());
        Intent status = new Intent(STATUS_ACTION);
        status.setPackage(getPackageName());
        status.putExtra("is_server_running", server != null && server.isRunning());
        status.putExtra("listen_port", LISTEN_PORT);
        status.putExtra("photo_auth_status", photoAuthStatus);
        status.putStringArrayListExtra("device_ips", ips);
        status.putExtra("last_result", lastResult);
        status.putExtra("server_base_url", backendBaseUrl);
        status.putExtra("report_status", reportStatus);
        status.putExtra("screenshot_watcher", screenshotObserver != null && screenshotObserver.isRegistered() ? "watching" : "off");
        status.putExtra("screenshot_status", screenshotStatus);
        status.putStringArrayListExtra("logs", new ArrayList<>(logs));
        sendBroadcast(status);
        updateNotificationIfNeeded();
    }

    private void updateNotificationIfNeeded() {
        String text = notificationText();
        if (text.equals(lastNotificationText)) {
            return;
        }
        lastNotificationText = text;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private void sweepOldReceivedImages() {
        long now = System.currentTimeMillis();
        if (now - lastReceivedSweepAt < RECEIVED_IMAGE_SWEEP_INTERVAL_MS) {
            return;
        }
        lastReceivedSweepAt = now;
        io.execute(() -> {
            int r = PhotoLibrarySaver.deleteReceivedOlderThan(this, RECEIVED_IMAGE_TTL_MS);
            if (r > 0) {
                mainHandler.post(() -> appendLog("deleted " + r + " received images older than 1h"));
            }
        });
    }

    private void appendLog(String message) {
        String line = "[" + new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(new Date()) + "] " + message;
        logs.add(0, line);
        while (logs.size() > 50) {
            logs.remove(logs.size() - 1);
        }
        publishStatus();
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AndroidControl:keepalive");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception ex) {
            appendLog("wakelock failed: " + ex.getMessage());
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_stat_control)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(notificationText())
                .setContentIntent(pi)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    private String notificationText() {
        String watcher = screenshotObserver != null && screenshotObserver.isRegistered() ? "screenshot:on" : "screenshot:off";
        return "HTTP :" + LISTEN_PORT + " " + (server != null && server.isRunning() ? "running" : "stopped")
                + ", " + watcher;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.channel_description));
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private static String normalizeBaseUrl(String value) {
        String text = value == null ? "" : value.trim();
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private static String currentTimeText() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }
}
