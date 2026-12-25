package dev.entrynav2.miniaa;

import android.content.Intent;
import android.net.wifi.WifiNetworkSuggestion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Android 11's system dialog that saves the car's Wi-Fi to the phone. Loaded only on Android 11 and later. */
final class WifiJoin {
    private static final String EXTRA_NETWORKS = "android.provider.extra.WIFI_NETWORK_LIST";
    private static final String EXTRA_RESULTS = "android.provider.extra.WIFI_NETWORK_RESULT_LIST";

    private WifiJoin() {}

    static Intent addNetworkIntent(CarLink link) {
        final WifiNetworkSuggestion suggestion = new WifiNetworkSuggestion.Builder()
                .setSsid(link.ssid)
                .setWpa2Passphrase(link.password)
                .build();
        final Intent intent = new Intent("android.settings.WIFI_ADD_NETWORKS");
        intent.putParcelableArrayListExtra(EXTRA_NETWORKS, new ArrayList<>(Collections.singletonList(suggestion)));
        return intent;
    }

    static boolean wasSaved(Intent data) {
        if (data == null) {
            return true;
        }
        return savedFromResults(data.getIntegerArrayListExtra(EXTRA_RESULTS));
    }

    static boolean savedFromResults(List<Integer> results) {
        if (results == null || results.isEmpty()) {
            return true;
        }
        return isSavedCode(results.get(0));
    }

    // Settings.ADD_WIFI_RESULT_SUCCESS (0) and ADD_WIFI_RESULT_ALREADY_EXISTS (2).
    static boolean isSavedCode(int code) {
        return code == 0 || code == 2;
    }
}
