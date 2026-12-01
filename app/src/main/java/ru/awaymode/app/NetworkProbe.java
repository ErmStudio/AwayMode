package ru.awaymode.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import ru.awaymode.app.NetworkRuleDecision.Transport;

/** Reads the current connection: Wi-Fi name, mobile data, and whether a VPN is up. */
final class NetworkProbe {
    static final class Snapshot {
        final Transport transport;
        final String ssid;
        final boolean vpnActive;

        Snapshot(Transport transport, String ssid, boolean vpnActive) {
            this.transport = transport;
            this.ssid = ssid;
            this.vpnActive = vpnActive;
        }

        String describe() {
            switch (transport) {
                case WIFI: return ssid == null ? "Wi-Fi (имя скрыто)" : "Wi-Fi «" + ssid + "»";
                case MOBILE: return "Мобильный интернет";
                case OTHER: return "Другое подключение";
                default: return "Нет сети";
            }
        }
    }

    private NetworkProbe() {}

    /**
     * @param hintSsid SSID received from a location-aware network callback, if any. On Android 12+
     *                 it is the most reliable source, because getNetworkCapabilities() redacts it.
     */
    @SuppressWarnings("deprecation")
    static Snapshot read(Context context, String hintSsid) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean wifi = false, cellular = false, other = false, vpn = false;
        String ssid = null;
        if (cm != null) {
            try {
                for (Network network : cm.getAllNetworks()) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                    if (caps == null) continue;
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) { vpn = true; continue; }
                    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        wifi = true;
                        if (ssid == null && Build.VERSION.SDK_INT >= 29 && caps.getTransportInfo() instanceof WifiInfo) {
                            ssid = cleanSsid(((WifiInfo) caps.getTransportInfo()).getSSID());
                        }
                    } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        cellular = true;
                    } else {
                        other = true;
                    }
                }
            } catch (RuntimeException ignored) {
                // Connectivity service can throw while the network stack restarts; treat as offline.
            }
        }

        if (wifi) {
            if (ssid == null) ssid = hintSsid;
            if (ssid == null) ssid = ssidFromWifiManager(context);
            return new Snapshot(Transport.WIFI, ssid, vpn);
        }
        if (cellular) return new Snapshot(Transport.MOBILE, null, vpn);
        if (other) return new Snapshot(Transport.OTHER, null, vpn);
        return new Snapshot(Transport.OFFLINE, null, vpn);
    }

    @SuppressWarnings("deprecation")
    private static String ssidFromWifiManager(Context context) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            return info == null ? null : cleanSsid(info.getSSID());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String cleanSsid(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.isEmpty() || value.equals("<unknown ssid>") || value.equals(WifiManager.UNKNOWN_SSID)) return null;
        return value;
    }
}
