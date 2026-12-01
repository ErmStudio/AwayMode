package ru.awaymode.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/** All persisted settings. Key names are kept from earlier versions so rules survive updates. */
final class Store {
    static final String PREFS = "awaymode_rules";
    static final String NO_VPN = "white_ssids";
    static final String WITH_VPN = "black_ssids";
    static final String KNOWN = "known_ssids";
    static final String AUTO = "automation_enabled";
    static final String THEME_DARK = "ui_theme_dark";
    static final String UNKNOWN_WIFI_CONNECT = "unknown_wifi_connect";
    static final String MOBILE_CONNECT = "mobile_connect";
    static final String CONNECT_URI = "vpn_connect_uri";
    static final String DISCONNECT_URI = "vpn_disconnect_uri";
    static final String CHECK_VPN_STATE = "check_vpn_state";
    static final String LAST_DECISION = "last_network_decision";
    static final String LAST_ACTION = "last_action";
    static final String LAST_ACTION_AT = "last_action_at";
    static final String LOG = "event_log";
    static final String UPDATE_TAG = "update_latest_tag";
    static final String UPDATE_CHECKED_AT = "update_checked_at";
    static final String UPDATE_NOTIFIED_TAG = "update_notified_tag";

    static final String DEFAULT_CONNECT_URI = "incy://connect";
    static final String DEFAULT_DISCONNECT_URI = "incy://disconnect";

    enum Rule { NO_VPN, WITH_VPN, UNSET }

    private Store() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static Set<String> set(SharedPreferences prefs, String key) {
        return new TreeSet<>(prefs.getStringSet(key, Collections.emptySet()));
    }

    /** Every network the user has added, sorted case-insensitively. */
    static Set<String> networks(SharedPreferences prefs) {
        Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        all.addAll(set(prefs, KNOWN));
        all.addAll(set(prefs, NO_VPN));
        all.addAll(set(prefs, WITH_VPN));
        return all;
    }

    static Rule rule(SharedPreferences prefs, String ssid) {
        if (ssid == null) return Rule.UNSET;
        if (prefs.getStringSet(NO_VPN, Collections.emptySet()).contains(ssid)) return Rule.NO_VPN;
        if (prefs.getStringSet(WITH_VPN, Collections.emptySet()).contains(ssid)) return Rule.WITH_VPN;
        return Rule.UNSET;
    }

    static void setRule(Context context, String ssid, Rule rule) {
        SharedPreferences prefs = prefs(context);
        Set<String> off = set(prefs, NO_VPN);
        Set<String> on = set(prefs, WITH_VPN);
        Set<String> known = set(prefs, KNOWN);
        known.add(ssid);
        off.remove(ssid);
        on.remove(ssid);
        if (rule == Rule.NO_VPN) off.add(ssid);
        if (rule == Rule.WITH_VPN) on.add(ssid);
        prefs.edit().putStringSet(KNOWN, known).putStringSet(NO_VPN, off).putStringSet(WITH_VPN, on)
                .remove(LAST_DECISION).apply();
        EventLog.add(context, "Правило для «" + ssid + "»: " + ruleName(rule));
    }

    static void removeNetwork(Context context, String ssid) {
        SharedPreferences prefs = prefs(context);
        Set<String> off = set(prefs, NO_VPN);
        Set<String> on = set(prefs, WITH_VPN);
        Set<String> known = set(prefs, KNOWN);
        off.remove(ssid);
        on.remove(ssid);
        known.remove(ssid);
        prefs.edit().putStringSet(KNOWN, known).putStringSet(NO_VPN, off).putStringSet(WITH_VPN, on)
                .remove(LAST_DECISION).apply();
        EventLog.add(context, "Сеть «" + ssid + "» удалена из списка");
    }

    static String ruleName(Rule rule) {
        switch (rule) {
            case NO_VPN: return "выключать VPN";
            case WITH_VPN: return "включать VPN";
            default: return "как для незнакомых сетей";
        }
    }

    static boolean unknownWifiConnects(SharedPreferences prefs) { return prefs.getBoolean(UNKNOWN_WIFI_CONNECT, true); }
    static boolean mobileConnects(SharedPreferences prefs) { return prefs.getBoolean(MOBILE_CONNECT, true); }
    static boolean checkVpnState(SharedPreferences prefs) { return prefs.getBoolean(CHECK_VPN_STATE, true); }

    static String connectUri(SharedPreferences prefs) {
        String value = prefs.getString(CONNECT_URI, "").trim();
        return value.isEmpty() ? DEFAULT_CONNECT_URI : value;
    }

    static String disconnectUri(SharedPreferences prefs) {
        String value = prefs.getString(DISCONNECT_URI, "").trim();
        return value.isEmpty() ? DEFAULT_DISCONNECT_URI : value;
    }

    static void recordAction(SharedPreferences prefs, String text) {
        prefs.edit().putString(LAST_ACTION, text).putLong(LAST_ACTION_AT, System.currentTimeMillis()).apply();
    }
}
