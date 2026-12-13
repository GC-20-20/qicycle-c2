package com.example.c2monitor.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 自动开始确认前的有界内存缓存；不伪造定位，不把待机或断连空档回填到行程。 */
public final class RideStartBuffer {
    public static final long MAX_AGE_MS = 30_000L;
    private final ArrayDeque<Sample> rows = new ArrayDeque<>();
    private long lastMovingElapsed = -1;

    public static final class Sample {
        public final long timeMs, elapsedMs;
        public final double speedKmh;
        public final Double lat, lng;
        public final Float accuracyM, gpsSpeedMps;
        public final int battery, pulse;

        public Sample(long timeMs, long elapsedMs, double speedKmh, Double lat, Double lng,
                      Float accuracyM, Float gpsSpeedMps, int battery, int pulse) {
            this.timeMs = timeMs;
            this.elapsedMs = elapsedMs;
            this.speedKmh = speedKmh;
            this.lat = lat;
            this.lng = lng;
            this.accuracyM = accuracyM;
            this.gpsSpeedMps = gpsSpeedMps;
            this.battery = battery;
            this.pulse = pulse;
        }
        public boolean moving() { return speedKmh > RideMath.PAUSE_KMH; }
    }

    public static final class Batch {
        public final List<Sample> samples;
        public final long movingMs;
        public final double distanceKm, maxSpeed, speedSum;
        public final int speedSamples;

        private Batch(List<Sample> samples) {
            this.samples = Collections.unmodifiableList(samples);
            long moving = 0;
            double distance = 0, max = 0, sum = 0;
            int count = 0;
            Sample previous = null;
            for (Sample row : samples) {
                long dt = previous == null ? 0 : row.timeMs - previous.timeMs;
                distance += RideMath.distanceDeltaKm(row.speedKmh, dt);
                max = Math.max(max, row.speedKmh);
                if (row.moving()) {
                    if (dt > 0 && dt <= 5000) moving += dt; // 无实测数据的空档不计入移动时长
                    sum += row.speedKmh;
                    count++;
                }
                previous = row;
            }
            movingMs = moving;
            distanceKm = distance;
            maxSpeed = max;
            speedSum = sum;
            speedSamples = count;
        }
    }

    public void add(Sample row) {
        Sample last = rows.peekLast();
        if (last != null) {
            if (row.elapsedMs < last.elapsedMs || row.timeMs <= last.timeMs
                    || row.elapsedMs - last.elapsedMs >= RideMath.PAUSE_MS
                    || Math.abs((row.timeMs - last.timeMs) - (row.elapsedMs - last.elapsedMs)) > 1000) clear();
            else if (row.elapsedMs - last.elapsedMs < 1000) return; // 最多 1Hz
        }
        if (row.moving()) lastMovingElapsed = row.elapsedMs;
        else if (rows.isEmpty()) return;
        else if (row.elapsedMs - lastMovingElapsed >= RideMath.PAUSE_MS) { clear(); return; }
        rows.addLast(row);
        trim(row.elapsedMs);
    }

    private void trim(long now) {
        while (!rows.isEmpty() && now - rows.peekFirst().elapsedMs > MAX_AGE_MS) rows.removeFirst();
        // 窗口截断后，停着等待的部分也不能成为新行程的开头。
        while (!rows.isEmpty() && !rows.peekFirst().moving()) rows.removeFirst();
    }

    public Batch drain(long nowElapsed) {
        trim(nowElapsed);
        Sample last = rows.peekLast();
        if (last != null && (nowElapsed < last.elapsedMs || nowElapsed - last.elapsedMs > 5000)) clear();
        Batch result = new Batch(new ArrayList<>(rows));
        clear();
        return result;
    }

    public void clear() { rows.clear(); lastMovingElapsed = -1; }
}
