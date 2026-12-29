package io.github.shougao.androidcontrol;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

final class UsbEspMonitor {
    static final int ESP_VID = 0x303A;
    private static final String ACTION_USB_PERMISSION = "io.github.shougao.androidcontrol.USB_PERMISSION";

    interface Listener {
        void onEspAttached(EspInfo info);
        void onEspDetached(EspInfo info);
    }

    static final class EspInfo {
        final int vendorId;
        final int productId;
        final String productName;
        final String manufacturerName;
        final String serialNumber;
        final long observedAt;

        EspInfo(int vendorId, int productId, String productName,
                String manufacturerName, String serialNumber, long observedAt) {
            this.vendorId = vendorId;
            this.productId = productId;
            this.productName = productName;
            this.manufacturerName = manufacturerName;
            this.serialNumber = serialNumber;
            this.observedAt = observedAt;
        }
    }

    private final Context context;
    private final Listener listener;
    private final AtomicReference<EspInfo> currentEsp = new AtomicReference<>(null);
    private boolean registered = false;
    private final AtomicReference<UsbDevice> currentDevice = new AtomicReference<>(null);

    private static final long PERMISSION_RETRY_MS = 4000L;
    private volatile long lastPermissionRequestAt = 0L;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            String action = intent.getAction();
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);

            if (ACTION_USB_PERMISSION.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (granted && device != null && device.getVendorId() == ESP_VID) {
                    currentDevice.set(device);
                    publish(snapshot(device));
                }
                return;
            }

            if (device == null || device.getVendorId() != ESP_VID) {
                return;
            }
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                onDevicePresent(device);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                currentDevice.set(null);
                lastPermissionRequestAt = 0L;
                EspInfo prev = currentEsp.getAndSet(null);

                EspInfo info = prev != null ? prev : snapshot(device);
                listener.onEspDetached(info);
            }
        }
    };

    UsbEspMonitor(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    void register() {
        if (registered) return;
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(ACTION_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        registered = true;

        sweepCurrentDevices();
    }

    void unregister() {
        if (!registered) return;
        try {
            context.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        registered = false;
    }

    EspInfo currentInfo() {
        return currentEsp.get();
    }

    private void sweepCurrentDevices() {
        UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usbManager == null) {
            return;
        }
        Map<String, UsbDevice> devices = usbManager.getDeviceList();
        if (devices == null) {
            return;
        }
        for (Map.Entry<String, UsbDevice> entry : devices.entrySet()) {
            UsbDevice device = entry.getValue();
            if (device.getVendorId() == ESP_VID) {
                onDevicePresent(device);
                return;
            }
        }
    }

    private void onDevicePresent(UsbDevice device) {
        currentDevice.set(device);
        EspInfo info = snapshot(device);
        publish(info);
        if (isBlank(info.serialNumber)) {
            ensureSerialReadable(device);
        }
    }

    void retryPermissionIfNeeded() {
        EspInfo info = currentEsp.get();
        UsbDevice device = currentDevice.get();
        if (device != null && info != null && isBlank(info.serialNumber)) {
            ensureSerialReadable(device);
        }
    }

    private void ensureSerialReadable(UsbDevice device) {
        UsbManager usbManager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usbManager == null) {
            return;
        }
        if (usbManager.hasPermission(device)) {
            publish(snapshot(device));
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastPermissionRequestAt < PERMISSION_RETRY_MS) {
            return;
        }
        lastPermissionRequestAt = now;
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        Intent intent = new Intent(ACTION_USB_PERMISSION).setPackage(context.getPackageName());
        PendingIntent pi = PendingIntent.getBroadcast(context, 0, intent, flags);
        try {
            usbManager.requestPermission(device, pi);
        } catch (Exception ignored) {
        }
    }

    private void publish(EspInfo info) {
        currentEsp.set(info);
        listener.onEspAttached(info);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static EspInfo snapshot(UsbDevice device) {
        String product = null, manufacturer = null, serial = null;
        try {
            product = device.getProductName();
            manufacturer = device.getManufacturerName();

            try {
                serial = device.getSerialNumber();
            } catch (SecurityException ignored) {
                serial = null;
            }
        } catch (Exception ignored) {
        }
        return new EspInfo(
                device.getVendorId(),
                device.getProductId(),
                product,
                manufacturer,
                serial,
                System.currentTimeMillis()
        );
    }
}
