package com.example.c2monitor.domain;

/** Counts sustained speed only from consecutive real BLE status frames, using monotonic time. */
public final class AutoStartConfirmation {
    private long firstMs = -1;
    private long lastMs = -1;

    public long observe(double speedKmh, long elapsedMs) {
        if (speedKmh < AutoRideLogic.AUTO_START_KMH) {
            reset();
            return 0;
        }
        if (lastMs < 0 || elapsedMs < lastMs || elapsedMs - lastMs > 5000) firstMs = elapsedMs;
        lastMs = elapsedMs;
        return elapsedMs - firstMs;
    }

    public boolean isPending() { return firstMs >= 0; }

    public void reset() { firstMs = -1; lastMs = -1; }
}
