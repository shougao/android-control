package io.github.shougao.androidcontrol;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import java.io.ByteArrayOutputStream;

import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends android.app.Activity {
    private TextView serverStatus;
    private TextView uploadUrls;
    private TextView photoStatus;
    private TextView reportStatus;
    private TextView lastResult;
    private TextView screenshotStatusView;
    private TextView logsView;
    private EditText backendInput;
    private final ArrayList<String> logs = new ArrayList<>();

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyStatus(intent);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        requestNotificationPermissionIfNeeded();
        requestPhotoPermissionIfNeeded();
        startReceiverService(ControlService.ACTION_START);
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(ControlService.STATUS_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter);
        }
        refreshPermissionStatus();
        startReceiverService(ControlService.ACTION_START);
    }

    @Override
    protected void onPause() {
        try {
            unregisterReceiver(statusReceiver);
        } catch (Exception ignored) {
        }
        super.onPause();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(root);

        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            root.setPadding(dp(16), dp(16) + top, dp(16), dp(24) + bottom);
            return insets;
        });

        TextView title = text(getString(R.string.app_name), 22, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(title);

        TextView version = text("v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE
                + ") · built " + BuildConfig.BUILD_TIME, 12, false);
        version.setTextColor(0xFF888888);
        root.addView(version);

        LinearLayout serverBox = section(root, getString(R.string.section_receiver));
        serverStatus = text("", 16, false);
        uploadUrls = text(getString(R.string.no_wifi), 14, false);
        serverBox.addView(serverStatus);
        serverBox.addView(uploadUrls);

        LinearLayout photoBox = section(root, getString(R.string.section_photos));
        LinearLayout photoRow = row();
        photoStatus = text("", 16, false);
        Button requestPhotos = button(getString(R.string.request_permission));
        requestPhotos.setOnClickListener(v -> requestPhotoPermission());
        Button screenshot = button(getString(R.string.capture));
        screenshot.setOnClickListener(v -> captureAndSaveScreenshot());
        photoRow.addView(photoStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        photoRow.addView(requestPhotos);
        photoRow.addView(screenshot);
        photoBox.addView(photoRow);

        LinearLayout reportBox = section(root, getString(R.string.section_backend));
        backendInput = new EditText(this);
        backendInput.setSingleLine(true);
        backendInput.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        backendInput.setHint("http://192.168.1.10:8080");
        backendInput.setText(getSharedPreferences(ControlService.PREFS, MODE_PRIVATE)
                .getString(ControlService.KEY_BACKEND, ""));
        reportBox.addView(backendInput, matchWrap());
        LinearLayout reportRow = row();
        Button saveBackend = button(getString(R.string.save));
        saveBackend.setOnClickListener(v -> {
            Intent intent = new Intent(this, ControlService.class);
            intent.setAction(ControlService.ACTION_SET_BACKEND);
            intent.putExtra(ControlService.EXTRA_BACKEND, backendInput.getText().toString());
            startServiceCompat(intent);
        });
        reportStatus = text("", 14, false);
        reportRow.addView(saveBackend);
        reportRow.addView(reportStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        reportBox.addView(reportRow);

        LinearLayout screenshotBox = section(root, getString(R.string.section_screenshots));
        screenshotStatusView = text("", 14, false);
        screenshotBox.addView(screenshotStatusView);

        LinearLayout resultBox = section(root, getString(R.string.section_last_result));
        lastResult = text(getString(R.string.waiting), 15, false);
        resultBox.addView(lastResult);

        LinearLayout controls = row();
        Button start = button(getString(R.string.start));
        start.setOnClickListener(v -> startReceiverService(ControlService.ACTION_START_SERVER));
        Button stop = button(getString(R.string.stop));
        stop.setOnClickListener(v -> startReceiverService(ControlService.ACTION_STOP_SERVER));
        Button clear = button(getString(R.string.clear_logs));
        clear.setOnClickListener(v -> {
            logs.clear();
            logsView.setText("");
            startReceiverService(ControlService.ACTION_CLEAR_LOGS);
        });
        Button copy = button(getString(R.string.copy_logs));
        copy.setOnClickListener(v -> {
            String all = android.text.TextUtils.join("\n", logs);
            android.content.ClipboardManager cb =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cb != null) {
                cb.setPrimaryClip(android.content.ClipData.newPlainText("android-control logs", all));
            }
            android.widget.Toast.makeText(this, getString(R.string.logs_copied, logs.size()),
                    android.widget.Toast.LENGTH_SHORT).show();
        });
        controls.addView(start);
        controls.addView(stop);
        controls.addView(clear);
        controls.addView(copy);
        root.addView(controls);

        LinearLayout logsBox = section(root, getString(R.string.section_logs));
        logsView = text("", 12, false);
        logsView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logsBox.addView(logsView);

        return scroll;
    }

    private LinearLayout section(LinearLayout root, String title) {
        TextView label = text(title, 17, true);
        label.setPadding(0, dp(14), 0, dp(4));
        root.addView(label);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xfff8fafc);
        bg.setStroke(1, 0xffcbd5e1);
        bg.setCornerRadius(dp(6));
        box.setBackground(bg);
        root.addView(box, matchWrap());
        return box;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));
        return row;
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(sp);
        tv.setTextColor(0xff0f172a);
        tv.setTextIsSelectable(true);
        if (bold) {
            tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        return tv;
    }

    private Button button(String value) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(value);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        return lp;
    }

    private void applyStatus(Intent intent) {
        boolean running = intent.getBooleanExtra("is_server_running", false);
        int port = intent.getIntExtra("listen_port", ControlService.LISTEN_PORT);
        serverStatus.setText(getString(running ? R.string.running : R.string.stopped, port));
        ArrayList<String> ips = intent.getStringArrayListExtra("device_ips");
        if (ips == null || ips.isEmpty()) {
            ips = new ArrayList<>();
        }
        StringBuilder urlText = new StringBuilder();
        for (String ip : ips) {
            urlText.append("http://").append(ip).append(":").append(port).append("/upload\n");
        }
        uploadUrls.setText(ips.isEmpty() ? getString(R.string.no_wifi) : urlText.toString().trim());
        refreshPermissionStatus();
        String backend = intent.getStringExtra("server_base_url");
        if (backend != null && !backendInput.hasFocus() && !backend.equals(backendInput.getText().toString())) {
            backendInput.setText(backend);
        }
        reportStatus.setText(getString(R.string.report_status, intent.getStringExtra("report_status")));
        String result = intent.getStringExtra("last_result");
        lastResult.setText(result == null || result.isEmpty() ? getString(R.string.waiting) : result);
        String watcher = intent.getStringExtra("screenshot_watcher");
        String shotStatus = intent.getStringExtra("screenshot_status");
        screenshotStatusView.setText(getString("watching".equals(watcher) ? R.string.watching : R.string.not_watching) + "\n" + (shotStatus == null ? "" : shotStatus));
        ArrayList<String> nextLogs = intent.getStringArrayListExtra("logs");
        if (nextLogs != null) {
            logs.clear();
            logs.addAll(nextLogs);
            logsView.setText(join(logs));
        }
    }

    private void refreshPermissionStatus() {
        String perm;
        if (Build.VERSION.SDK_INT >= 33) {
            perm = Manifest.permission.READ_MEDIA_IMAGES;
        } else if (Build.VERSION.SDK_INT >= 29) {
            perm = Manifest.permission.READ_EXTERNAL_STORAGE;
        } else {
            perm = Manifest.permission.WRITE_EXTERNAL_STORAGE;
        }
        boolean ok = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
        photoStatus.setText(getString(ok ? R.string.granted : R.string.not_granted));
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1002);
        }
    }

    private void requestPhotoPermissionIfNeeded() {
        String perm;
        if (Build.VERSION.SDK_INT >= 33) {
            perm = Manifest.permission.READ_MEDIA_IMAGES;
        } else if (Build.VERSION.SDK_INT >= 29) {
            perm = Manifest.permission.READ_EXTERNAL_STORAGE;
        } else {
            perm = Manifest.permission.WRITE_EXTERNAL_STORAGE;
        }
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, 1001);
        }
    }

    private void captureAndSaveScreenshot() {
        View root = getWindow().getDecorView().getRootView();
        if (root.getWidth() <= 0 || root.getHeight() <= 0) {
            Toast.makeText(this, getString(R.string.capture_not_ready), Toast.LENGTH_SHORT).show();
            return;
        }
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        root.draw(canvas);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos);
        bitmap.recycle();
        byte[] png = baos.toByteArray();
        new Thread(() -> PhotoLibrarySaver.saveImageData(this, png, "image/png", (ok, message) ->
            runOnUiThread(() -> Toast.makeText(this, ok ? getString(R.string.saved) : getString(R.string.save_failed, message), Toast.LENGTH_SHORT).show())
        )).start();
    }

    private void requestPhotoPermission() {
        String perm;
        if (Build.VERSION.SDK_INT >= 33) {
            perm = Manifest.permission.READ_MEDIA_IMAGES;
        } else if (Build.VERSION.SDK_INT >= 29) {
            perm = Manifest.permission.READ_EXTERNAL_STORAGE;
        } else {
            perm = Manifest.permission.WRITE_EXTERNAL_STORAGE;
        }
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{perm}, 1001);
        } else {
            refreshPermissionStatus();
        }
    }

    private void startReceiverService(String action) {
        Intent intent = new Intent(this, ControlService.class);
        intent.setAction(action);
        startServiceCompat(intent);
    }

    private void startServiceCompat(Intent intent) {
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(value);
        }
        return sb.toString();
    }
}
