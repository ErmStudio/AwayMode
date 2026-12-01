package ru.awaymode.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Listens for Wi-Fi, mobile and VPN changes and reports them on the main thread.
 * On Android 12+ it asks for location info so the Wi-Fi name is not redacted.
 */
final class NetworkWatcher {
    interface Listener { void onNetworkChanged(); }

    private final ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final Map<Network, String> wifiNames = new ConcurrentHashMap<>();
    private final List<ConnectivityManager.NetworkCallback> callbacks = new ArrayList<>();

    NetworkWatcher(Context context, Listener listener) {
        this.connectivity = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.listener = listener;
    }

    /** Returns false when the system refused to register callbacks. */
    boolean start() {
        if (connectivity == null) return false;
        boolean ok = true;
        ok &= register(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), true);
        ok &= register(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), false);
        ok &= register(new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), false);
        return ok;
    }

    void stop() {
        if (connectivity == null) return;
        for (ConnectivityManager.NetworkCallback callback : callbacks) {
            try { connectivity.unregisterNetworkCallback(callback); } catch (RuntimeException ignored) {}
        }
        callbacks.clear();
        wifiNames.clear();
        main.removeCallbacksAndMessages(null);
    }

    /** Wi-Fi name learned from callbacks, or null. */
    String knownSsid() {
        for (String name : wifiNames.values()) if (name != null) return name;
        return null;
    }

    private boolean register(NetworkRequest request, boolean wifi) {
        Callback callback = wifi && Build.VERSION.SDK_INT >= 31
                ? new Callback(true, ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO)
                : new Callback(wifi);
        try {
            connectivity.registerNetworkCallback(request, callback);
            callbacks.add(callback);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void changed() {
        main.post(listener::onNetworkChanged);
    }

    private final class Callback extends ConnectivityManager.NetworkCallback {
        private final boolean wifi;

        Callback(boolean wifi) {
            super();
            this.wifi = wifi;
        }

        @android.annotation.TargetApi(31)
        Callback(boolean wifi, int flags) {
            super(flags);
            this.wifi = wifi;
        }

        @Override public void onAvailable(Network network) { changed(); }

        @Override public void onLost(Network network) {
            if (wifi) wifiNames.remove(network);
            changed();
        }

        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (!wifi) return; // mobile/VPN capability updates are mostly signal strength noise
            if (Build.VERSION.SDK_INT >= 29 && caps.getTransportInfo() instanceof WifiInfo) {
                String name = NetworkProbe.cleanSsid(((WifiInfo) caps.getTransportInfo()).getSSID());
                String old = name == null ? wifiNames.remove(network) : wifiNames.put(network, name);
                if (name == null ? old == null : name.equals(old)) return; // nothing new
            }
            changed();
        }
    }
}
