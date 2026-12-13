package com.termux.x11.perf;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class ProcStatReader {
    public static final class CpuTimes {
        public final long total;
        public final long idle;

        public CpuTimes(long total, long idle) {
            this.total = total;
            this.idle = idle;
        }
    }

    public static final class CpuSample {
        public final boolean readable;
        public final float totalPercent;
        @NonNull public final float[] perCorePercent;

        public CpuSample(boolean readable, float totalPercent, @NonNull float[] perCorePercent) {
            this.readable = readable;
            this.totalPercent = totalPercent;
            this.perCorePercent = perCorePercent;
        }
    }

    private final File procStatFile;
    private CpuTimes prevTotal;
    private final Map<Integer, CpuTimes> prevCores = new HashMap<>();

    public ProcStatReader() {
        this(new File("/proc/stat"));
    }

    @VisibleForTesting
    public ProcStatReader(@NonNull File procStatFile) {
        this.procStatFile = procStatFile;
    }

    @NonNull
    public synchronized CpuSample sample(int coreCount) {
        if (!procStatFile.canRead()) {
            return new CpuSample(false, -1f, fillUnavailable(coreCount));
        }

        CpuTimes currTotal = null;
        Map<Integer, CpuTimes> currCores = new HashMap<>();

        try (BufferedReader br = new BufferedReader(new FileReader(procStatFile))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("cpu ")) {
                    currTotal = parseCpuLine(line);
                } else if (line.startsWith("cpu")) {
                    int space = line.indexOf(' ');
                    if (space > 3) {
                        try {
                            int idx = Integer.parseInt(line.substring(3, space));
                            CpuTimes t = parseCpuLine(line);
                            if (t != null) {
                                currCores.put(idx, t);
                            }
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        } catch (IOException | SecurityException e) {
            return new CpuSample(false, -1f, fillUnavailable(coreCount));
        }

        if (currTotal == null) {
            return new CpuSample(false, -1f, fillUnavailable(coreCount));
        }

        float totalPct = computeDeltaPercent(prevTotal, currTotal);
        prevTotal = currTotal;

        float[] perCore = new float[coreCount];
        for (int i = 0; i < coreCount; i++) {
            CpuTimes curr = currCores.get(i);
            CpuTimes prev = prevCores.get(i);
            perCore[i] = curr != null ? computeDeltaPercent(prev, curr) : -1f;
            if (curr != null) {
                prevCores.put(i, curr);
            }
        }

        return new CpuSample(true, totalPct, perCore);
    }

    @Nullable
    public static CpuTimes parseCpuLine(@NonNull String line) {
        String[] tokens = line.trim().split("\\s+");
        if (tokens.length < 5) return null;
        try {
            long user = Long.parseLong(tokens[1]);
            long nice = Long.parseLong(tokens[2]);
            long system = Long.parseLong(tokens[3]);
            long idle = Long.parseLong(tokens[4]);
            long iowait = tokens.length > 5 ? Long.parseLong(tokens[5]) : 0L;
            long irq = tokens.length > 6 ? Long.parseLong(tokens[6]) : 0L;
            long softirq = tokens.length > 7 ? Long.parseLong(tokens[7]) : 0L;
            long steal = tokens.length > 8 ? Long.parseLong(tokens[8]) : 0L;
            long total = user + nice + system + idle + iowait + irq + softirq + steal;
            long totalIdle = idle + iowait;
            return new CpuTimes(total, totalIdle);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static float computeDeltaPercent(@Nullable CpuTimes prev, @NonNull CpuTimes curr) {
        if (prev == null) return 0f;
        long totalDelta = curr.total - prev.total;
        long idleDelta = curr.idle - prev.idle;
        if (totalDelta <= 0) return 0f;
        float busy = Math.max(0f, totalDelta - idleDelta);
        return Math.max(0f, Math.min(100f, (busy * 100f) / totalDelta));
    }

    private static float[] fillUnavailable(int coreCount) {
        float[] arr = new float[Math.max(1, coreCount)];
        java.util.Arrays.fill(arr, -1f);
        return arr;
    }
}
