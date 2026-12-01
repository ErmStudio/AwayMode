package ru.awaymode.app;

import java.util.Collections;
import java.util.Set;

/** Pure rule engine: given the current network and the user's rules, decides what to do with the VPN. */
final class NetworkRuleDecision {
    enum Transport { WIFI, MOBILE, OTHER, OFFLINE }

    /** Stable identifier of the situation; the same key means the same command was already handled. */
    final String key;
    /** Human-readable explanation for the status screen and the event log. */
    final String reason;
    /** TRUE = turn VPN on, FALSE = turn VPN off, null = leave VPN alone. */
    final Boolean connect;

    private NetworkRuleDecision(String key, String reason, Boolean connect) {
        this.key = key;
        this.reason = reason;
        this.connect = connect;
    }

    static NetworkRuleDecision evaluate(Transport transport, String ssid,
                                        Set<String> noVpn, Set<String> withVpn,
                                        boolean unknownWifiConnects, boolean mobileConnects) {
        Set<String> off = noVpn == null ? Collections.emptySet() : noVpn;
        Set<String> on = withVpn == null ? Collections.emptySet() : withVpn;
        if (transport == null) transport = Transport.OFFLINE;

        switch (transport) {
            case OFFLINE:
                return new NetworkRuleDecision("offline", "Нет подключения — ждём сеть", null);
            case OTHER:
                return new NetworkRuleDecision("other", "Подключение не Wi-Fi и не мобильное — VPN не трогаем", null);
            case MOBILE:
                return mobileConnects
                        ? new NetworkRuleDecision("mobile|connect", "Мобильный интернет → включить VPN", true)
                        : new NetworkRuleDecision("mobile|none", "Мобильный интернет → VPN не трогаем", null);
            case WIFI:
            default:
                if (ssid == null || ssid.isEmpty()) {
                    return new NetworkRuleDecision("wifi|hidden",
                            "Wi-Fi подключён, но Android не сообщает имя сети", null);
                }
                if (off.contains(ssid)) {
                    return new NetworkRuleDecision("wifi|" + ssid + "|disconnect",
                            "Сеть «" + ssid + "» → выключить VPN", false);
                }
                if (on.contains(ssid)) {
                    return new NetworkRuleDecision("wifi|" + ssid + "|connect",
                            "Сеть «" + ssid + "» → включить VPN", true);
                }
                return unknownWifiConnects
                        ? new NetworkRuleDecision("wifi|" + ssid + "|connect",
                                "Незнакомая сеть «" + ssid + "» → включить VPN", true)
                        : new NetworkRuleDecision("wifi|" + ssid + "|none",
                                "Незнакомая сеть «" + ssid + "» → VPN не трогаем", null);
        }
    }
}
