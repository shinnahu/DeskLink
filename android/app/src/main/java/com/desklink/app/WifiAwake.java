package com.desklink.app;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;

/**
 * Wi-Fi without its power saving while a session is on screen: with it, the radio sleeps between beacons and the
 * picture and the sound come in clumps. Android 10 and later call it low latency (kept only while the app is in front,
 * screen on); before that, high performance.
 */
final class WifiAwake {
    private WifiManager.WifiLock lock;

    @SuppressWarnings("deprecation") // WIFI_MODE_FULL_HIGH_PERF, before Android 10
    void hold(Context c) {
        if (lock != null) return;
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return;
            int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            lock = wm.createWifiLock(mode, "DeskLink:screen");
            lock.setReferenceCounted(false);
            lock.acquire();
        } catch (RuntimeException | LinkageError e) {
            lock = null; // the session goes on without it (Robolectric: no Wi-Fi)
        }
    }

    void release() {
        try {
            if (lock != null && lock.isHeld()) lock.release();
        } catch (RuntimeException ignored) {
            // already gone
        }
        lock = null;
    }
}
