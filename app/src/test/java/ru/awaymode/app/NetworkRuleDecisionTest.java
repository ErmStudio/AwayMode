package ru.awaymode.app;

import org.junit.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static ru.awaymode.app.NetworkRuleDecision.Transport.MOBILE;
import static ru.awaymode.app.NetworkRuleDecision.Transport.OFFLINE;
import static ru.awaymode.app.NetworkRuleDecision.Transport.OTHER;
import static ru.awaymode.app.NetworkRuleDecision.Transport.WIFI;

public class NetworkRuleDecisionTest {
    private static final String HOME = "Logistik";
    private static final Set<String> NONE = Collections.emptySet();

    @Test public void trustedWifiTurnsVpnOff() {
        NetworkRuleDecision d = NetworkRuleDecision.evaluate(WIFI, HOME, setOf(HOME), NONE, true, true);
        assertEquals(Boolean.FALSE, d.connect);
    }

    @Test public void protectedWifiTurnsVpnOn() {
        NetworkRuleDecision d = NetworkRuleDecision.evaluate(WIFI, HOME, NONE, setOf(HOME), false, false);
        assertEquals(Boolean.TRUE, d.connect);
    }

    @Test public void unknownWifiFollowsDefault() {
        assertEquals(Boolean.TRUE, NetworkRuleDecision.evaluate(WIFI, "Cafe", setOf(HOME), NONE, true, true).connect);
        assertNull(NetworkRuleDecision.evaluate(WIFI, "Cafe", setOf(HOME), NONE, false, true).connect);
    }

    @Test public void mobileFollowsSetting() {
        assertEquals(Boolean.TRUE, NetworkRuleDecision.evaluate(MOBILE, null, NONE, NONE, true, true).connect);
        assertNull(NetworkRuleDecision.evaluate(MOBILE, null, NONE, NONE, true, false).connect);
    }

    @Test public void offlineHiddenAndOtherDoNothing() {
        assertNull(NetworkRuleDecision.evaluate(OFFLINE, null, NONE, NONE, true, true).connect);
        assertNull(NetworkRuleDecision.evaluate(OTHER, null, NONE, NONE, true, true).connect);
        assertNull(NetworkRuleDecision.evaluate(WIFI, null, NONE, NONE, true, true).connect);
        assertNull(NetworkRuleDecision.evaluate(null, null, NONE, NONE, true, true).connect);
    }

    @Test public void protectedWifiAndMobileAreDifferentSituations() {
        NetworkRuleDecision wifi = NetworkRuleDecision.evaluate(WIFI, HOME, NONE, setOf(HOME), true, true);
        NetworkRuleDecision mobile = NetworkRuleDecision.evaluate(MOBILE, null, NONE, setOf(HOME), true, true);
        assertNotEquals(wifi.key, mobile.key);
    }

    @Test public void changingRuleChangesKey() {
        NetworkRuleDecision on = NetworkRuleDecision.evaluate(WIFI, HOME, NONE, setOf(HOME), false, true);
        NetworkRuleDecision off = NetworkRuleDecision.evaluate(WIFI, HOME, setOf(HOME), NONE, false, true);
        assertNotEquals(on.key, off.key);
    }

    @Test public void sameNetworkSameRuleKeepsKey() {
        NetworkRuleDecision a = NetworkRuleDecision.evaluate(WIFI, HOME, setOf(HOME), NONE, true, true);
        NetworkRuleDecision b = NetworkRuleDecision.evaluate(WIFI, HOME, setOf(HOME), NONE, true, true);
        assertEquals(a.key, b.key);
    }

    @Test public void versionComparison() {
        assertEquals(1, Integer.signum(Updater.compareVersions("0.4.0", "0.3.1")));
        assertEquals(0, Updater.compareVersions("v0.4", "0.4.0"));
        assertEquals(-1, Integer.signum(Updater.compareVersions("0.3.9", "0.3.10")));
    }

    private static Set<String> setOf(String value) {
        return Collections.singleton(value);
    }
}
