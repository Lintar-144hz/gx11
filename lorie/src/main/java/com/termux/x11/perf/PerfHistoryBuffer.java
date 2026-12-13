package com.termux.x11.perf;

import androidx.annotation.NonNull;

public final class PerfHistoryBuffer {
    public static final int DEFAULT_CAPACITY = 60;

    private final float[] cpuHistory;
    private final float[] ramHistory;
    private final float[] fpsHistory;
    private final float[] netRxKbpsHistory;
    private final float[] netTxKbpsHistory;
    private final float[] tempHistory;
    private int writeIndex;
    private int count;
    private final int capacity;

    public PerfHistoryBuffer() {
        this(DEFAULT_CAPACITY);
    }

    public PerfHistoryBuffer(int capacity) {
        this.capacity = Math.max(8, capacity);
        this.cpuHistory = new float[this.capacity];
        this.ramHistory = new float[this.capacity];
        this.fpsHistory = new float[this.capacity];
        this.netRxKbpsHistory = new float[this.capacity];
        this.netTxKbpsHistory = new float[this.capacity];
        this.tempHistory = new float[this.capacity];
    }

    public synchronized void record(@NonNull PerfSnapshot snap) {
        float cpuVal = snap.systemCpuAvailable && snap.cpuTotalPercent >= 0
                ? snap.cpuTotalPercent
                : snap.appCpuPercent;
        cpuHistory[writeIndex] = Math.max(0f, cpuVal);
        ramHistory[writeIndex] = Math.max(0f, snap.ramUsedPercent);
        fpsHistory[writeIndex] = Math.max(0f, snap.renderedFps);
        netRxKbpsHistory[writeIndex] = Math.max(0f, (float) (snap.rxBytesPerSec / 1024.0));
        netTxKbpsHistory[writeIndex] = Math.max(0f, (float) (snap.txBytesPerSec / 1024.0));
        float t = !Double.isNaN(snap.cpuTempC) ? (float) snap.cpuTempC
                : (!Double.isNaN(snap.batteryTempC) ? (float) snap.batteryTempC : 0f);
        tempHistory[writeIndex] = t;

        writeIndex = (writeIndex + 1) % capacity;
        if (count < capacity) {
            count++;
        }
    }

    @NonNull
    public synchronized float[] getCpuSeries() { return snapshotOrdered(cpuHistory); }

    @NonNull
    public synchronized float[] getRamSeries() { return snapshotOrdered(ramHistory); }

    @NonNull
    public synchronized float[] getFpsSeries() { return snapshotOrdered(fpsHistory); }

    @NonNull
    public synchronized float[] getNetRxSeries() { return snapshotOrdered(netRxKbpsHistory); }

    @NonNull
    public synchronized float[] getNetTxSeries() { return snapshotOrdered(netTxKbpsHistory); }

    @NonNull
    public synchronized float[] getTempSeries() { return snapshotOrdered(tempHistory); }

    private float[] snapshotOrdered(float[] ring) {
        float[] out = new float[count];
        int start = (writeIndex - count + capacity) % capacity;
        for (int i = 0; i < count; i++) {
            out[i] = ring[(start + i) % capacity];
        }
        return out;
    }
}
