package io.github.shougao.androidcontrol;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class NetworkInfo {
    private NetworkInfo() {
    }

    static List<String> localIPv4Addresses() {
        Set<String> result = new LinkedHashSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName();
                if (!(name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap") || name.startsWith("rndis"))) {
                    continue;
                }
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        result.add(address.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        List<String> out = new ArrayList<>(result);
        Collections.sort(out);
        return out;
    }

    static String preferredUploadIPv4(List<String> ips) {
        if (ips == null || ips.isEmpty()) {
            return null;
        }
        for (String ip : ips) {
            String clean = ip == null ? "" : ip.trim();
            if (!clean.isEmpty() && !clean.startsWith("169.")) {
                return clean;
            }
        }
        for (String ip : ips) {
            String clean = ip == null ? "" : ip.trim();
            if (!clean.isEmpty()) {
                return clean;
            }
        }
        return null;
    }
}
