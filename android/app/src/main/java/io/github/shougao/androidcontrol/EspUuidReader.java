package io.github.shougao.androidcontrol;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.util.Log;

import java.nio.charset.StandardCharsets;

final class EspUuidReader {
    static final String TAG = "EspUuidReader";
    static final int ESP_VID = 0x303A;

    private static final int REQ_TYPE_GET_REPORT = 0xA1;
    private static final int HID_GET_REPORT = 0x01;
    private static final int HID_REPORT_TYPE_FEATURE = 0x03;
    private static final int UUID_REPORT_ID = 0x20;
    private static final int UUID_REPORT_LEN = 40;

    private static final String USB_PERMISSION_ACTION = "io.github.shougao.androidcontrol.USB_PERMISSION";

    static final class Result {
        final String uuid;
        final String diag;
        Result(String uuid, String diag) {
            this.uuid = uuid;
            this.diag = diag;
        }
        boolean ok() {
            return uuid != null && !uuid.isEmpty();
        }
    }

    private EspUuidReader() {
    }

    private static UsbDeviceConnection sConn = null;
    private static UsbInterface sItf = null;
    private static String sDeviceKey = null;

    private static void releaseHeld() {
        if (sConn != null) {
            try {
                if (sItf != null) {
                    sConn.releaseInterface(sItf);
                }
            } catch (Exception ignored) {
            }
            try {
                sConn.close();
            } catch (Exception ignored) {
            }
        }
        sConn = null;
        sItf = null;
        sDeviceKey = null;
    }

    private static Result diag(String uuid, String msg) {
        Log.i(TAG, msg);
        return new Result(uuid, msg);
    }

    static Result read(Context context) {
        UsbManager um = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (um == null) {
            return diag(null, "no_usb_manager");
        }
        UsbDevice esp = null;
        for (UsbDevice dev : um.getDeviceList().values()) {
            if (dev.getVendorId() == ESP_VID) {
                esp = dev;
                break;
            }
        }
        if (esp == null) {
            releaseHeld();
            return diag(null, "no_esp32_device (vid 0x303A not in UsbManager list - OTG cable / hub?)");
        }
        if (!um.hasPermission(esp)) {
            requestPermission(context, um, esp);
            return diag(null, "no_usb_permission (dialog requested - approve, then retry)");
        }

        UsbInterface vendor = null;
        int hidCount = 0;
        for (int i = 0; i < esp.getInterfaceCount(); i++) {
            UsbInterface itf = esp.getInterface(i);
            if (itf.getInterfaceClass() == UsbConstants.USB_CLASS_HID) {
                hidCount++;
                if (vendor == null || itf.getId() > vendor.getId()) {
                    vendor = itf;
                }
            }
        }
        if (vendor == null || hidCount < 3) {
            return diag(null, "no_uuid_interface (need 3rd HID iface; hidCount=" + hidCount
                    + " ifaceCount=" + esp.getInterfaceCount() + " - old firmware?)");
        }

        String key = esp.getDeviceName();
        if (sConn == null || !key.equals(sDeviceKey)) {
            releaseHeld();
            UsbDeviceConnection c = um.openDevice(esp);
            if (c == null) {
                return diag(null, "openDevice_failed");
            }
            if (!c.claimInterface(vendor, true)) {
                c.close();
                return diag(null, "claimInterface_failed (iface=" + vendor.getId() + ")");
            }
            sConn = c;
            sItf = vendor;
            sDeviceKey = key;
        }

        byte[] buf = new byte[UUID_REPORT_LEN];
        int wValue = (HID_REPORT_TYPE_FEATURE << 8) | UUID_REPORT_ID;
        int ret = sConn.controlTransfer(REQ_TYPE_GET_REPORT, HID_GET_REPORT,
                wValue, sItf.getId(), buf, buf.length, 800);
        if (ret < 0) {
            releaseHeld();
            return diag(null, "get_report_failed (ret=" + ret + " - held conn dropped, will reopen)");
        }
        String uuid = parseReport(buf, ret);
        if (uuid == null) {
            return diag(null, "empty_report (ret=" + ret + " bytes, no uuid set?)");
        }
        return diag(uuid, "ok (uuid=" + uuid + ")");
    }

    private static void requestPermission(Context context, UsbManager um, UsbDevice dev) {
        try {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            Intent intent = new Intent(USB_PERMISSION_ACTION).setPackage(context.getPackageName());
            PendingIntent pi = PendingIntent.getBroadcast(context, 0, intent, flags);
            um.requestPermission(dev, pi);
        } catch (Exception ex) {
            Log.w(TAG, "requestPermission failed: " + ex.getMessage());
        }
    }

    private static String parseReport(byte[] buf, int len) {
        if (buf == null || len <= 0) {
            return null;
        }
        int end = 0;
        while (end < len && end < buf.length && buf[end] != 0) {
            end++;
        }
        String s = new String(buf, 0, end, StandardCharsets.US_ASCII).trim();
        return s.isEmpty() ? null : s;
    }
}
