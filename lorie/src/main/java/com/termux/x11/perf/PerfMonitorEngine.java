package com.termux.x11.perf;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Debug;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.StatFs;
import android.view.Display;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.providers.ConnectivitySummaryProvider;
import com.termux.x11.sysint.providers.MemoryInfoProvider;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArraySet;

public final class PerfMonitorEngine {
    public interface Listener {
        void onPerfSnapshot(@NonNull PerfSnapshot snapshot);
    }

    public static final long DEFAULT_INTERVAL_MS = 1000L;

    private final Context context;
    private final ProcStatReader procStatReader = new ProcStatReader();
    private final FrameMetricsTracker frameMetricsTracker = new FrameMetricsTracker();
    private final PerfHistoryBuffer historyBuffer = new PerfHistoryBuffer();
    private final SysfsHardwareReader.GpuProbeResult cachedGpuProbe = new SysfsHardwareReader.GpuProbeResult();
    private final CopyOnWriteArraySet<Listener> listeners = new CopyOnWriteArraySet<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private HandlerThread workerThread;
    private Handler workerHandler;
    private volatile long intervalMs = DEFAULT_INTERVAL_MS;
    private volatile boolean running;
    private volatile boolean gpuEglProbed;
    private volatile PerfSnapshot latestSnapshot;

    private long prevWallTimeMs = -1L;
    private long prevAppCpuTimeMs = -1L;
    private long prevTotalRxBytes = -1L;
    private long prevTotalTxBytes = -1L;
    private long prevUidRxBytes = -1L;
    private long prevUidTxBytes = -1L;
    private long prevNetTimeMs = -1L;

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            PerfSnapshot snap = sampleNow();
            for (Listener l : listeners) {
                mainHandler.post(() -> {
                    if (listeners.contains(l)) {
                        l.onPerfSnapshot(snap);
                    }
                });
            }
            Handler h = workerHandler;
            if (running && h != null) {
                h.postDelayed(this, intervalMs);
            }
        }
    };

    public PerfMonitorEngine(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public FrameMetricsTracker getFrameMetricsTracker() {
        return frameMetricsTracker;
    }

    @NonNull
    public PerfHistoryBuffer getHistoryBuffer() {
        return historyBuffer;
    }

    @Nullable
    public PerfSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    public long getIntervalMs() {
        return intervalMs;
    }

    public synchronized void setIntervalMs(long intervalMs) {
        this.intervalMs = Math.max(250L, Math.min(10_000L, intervalMs));
        if (running && workerHandler != null) {
            workerHandler.removeCallbacks(pollTask);
            workerHandler.postDelayed(pollTask, 50L);
        }
    }

    public synchronized void addListener(@NonNull Listener listener) {
        listeners.add(listener);
        if (!running) {
            startLoop();
        } else if (latestSnapshot != null) {
            PerfSnapshot cached = latestSnapshot;
            mainHandler.post(() -> listener.onPerfSnapshot(cached));
        }
    }

    public synchronized void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
        if (listeners.isEmpty() && running) {
            stopLoop();
        }
    }

    public synchronized void shutdown() {
        listeners.clear();
        stopLoop();
        frameMetricsTracker.detach();
    }

    private void startLoop() {
        running = true;
        workerThread = new HandlerThread("termux-x11-perf-monitor");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
        workerHandler.post(pollTask);
    }

    private void stopLoop() {
        running = false;
        if (workerHandler != null) {
            workerHandler.removeCallbacksAndMessages(null);
            workerHandler = null;
        }
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
        }
    }

    @NonNull
    public synchronized PerfSnapshot sampleNow() {
        long nowMs = System.currentTimeMillis();
        PerfSnapshot s = new PerfSnapshot();
        s.timestampMs = nowMs;

        // 1. CPU
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        s.coreCount = cores;
        long currCpuTimeMs = Process.getElapsedCpuTime();
        if (prevWallTimeMs > 0 && nowMs > prevWallTimeMs && currCpuTimeMs >= prevAppCpuTimeMs) {
            long wallDelta = nowMs - prevWallTimeMs;
            long cpuDelta = currCpuTimeMs - prevAppCpuTimeMs;
            s.appCpuPercent = Math.max(0f, Math.min(100f * cores, (cpuDelta * 100f) / wallDelta));
        }
        prevWallTimeMs = nowMs;
        prevAppCpuTimeMs = currCpuTimeMs;

        ProcStatReader.CpuSample cpuSample = procStatReader.sample(cores);
        s.systemCpuAvailable = cpuSample.readable;
        s.cpuTotalPercent = cpuSample.totalPercent;
        s.cpuPerCorePercent = cpuSample.perCorePercent;
        s.coreFreqMhz = SysfsHardwareReader.readPerCoreFreqsMhz(cores, new File("/sys/devices/system/cpu"));
        double[] loadAvg = SysfsHardwareReader.readLoadAvg(new File("/proc/loadavg"));
        s.loadAvg1m = loadAvg[0];
        s.loadAvg5m = loadAvg[1];
        s.loadAvg15m = loadAvg[2];
        s.cpuStatusNote = cpuSample.readable
                ? "System-wide /proc/stat + app CPU active"
                : "System-wide /proc/stat restricted by Android SELinux; showing Termux:X11 process CPU and accessible cpufreq";

        // 2. RAM
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.ramTotalMb = mi.totalMem / (1024.0 * 1024.0);
            s.ramAvailableMb = mi.availMem / (1024.0 * 1024.0);
            s.ramUsedMb = Math.max(0.0, s.ramTotalMb - s.ramAvailableMb);
            s.ramUsedPercent = s.ramTotalMb > 0 ? (float) ((s.ramUsedMb * 100.0) / s.ramTotalMb) : 0f;
        }
        Map<String, Long> memInfo = MemoryInfoProvider.parseProcMemInfoKb(new File("/proc/meminfo"));
        if (memInfo.containsKey("Buffers")) s.ramBuffersMb = memInfo.get("Buffers") / 1024.0;
        if (memInfo.containsKey("Cached")) s.ramCachedMb = memInfo.get("Cached") / 1024.0;
        Runtime rt = Runtime.getRuntime();
        s.appJvmUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);
        s.appNativeUsedMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0);

        // 3. GPU
        if (!gpuEglProbed) {
            gpuEglProbed = true;
            SysfsHardwareReader.queryEglRendererStrings(cachedGpuProbe);
        }
        cachedGpuProbe.utilizationPercent = -1f;
        cachedGpuProbe.freqMhz = -1f;
        cachedGpuProbe.sysfsReadable = false;
        SysfsHardwareReader.readGpuSysfs(cachedGpuProbe);
        s.gpuRenderer = cachedGpuProbe.renderer;
        s.gpuVendor = cachedGpuProbe.vendor;
        s.gpuVersion = cachedGpuProbe.version;
        s.gpuUtilizationPercent = cachedGpuProbe.utilizationPercent;
        s.gpuFreqMhz = cachedGpuProbe.freqMhz;
        s.gpuUtilizationAvailable = cachedGpuProbe.utilizationPercent >= 0f;
        s.gpuStatusNote = cachedGpuProbe.note;

        // 4. FPS & Display refresh
        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display defaultDisplay = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
        float refreshHz = defaultDisplay != null ? defaultDisplay.getRefreshRate() : frameMetricsTracker.getTargetRefreshRateHz();
        s.displayRefreshRateHz = refreshHz > 1f ? refreshHz : 60f;
        s.x11Connected = frameMetricsTracker.isX11Connected();
        s.x11SurfaceActive = frameMetricsTracker.isX11SurfaceActive();
        FrameMetricsTracker.MetricsWindowSummary fpsSum = frameMetricsTracker.consumeWindow();
        s.renderedFps = s.x11Connected ? fpsSum.fps : (fpsSum.totalFrames > 0 ? fpsSum.fps : 0f);
        s.frameTimeAvgMs = fpsSum.avgFrameTimeMs;
        s.frameTimeMaxMs = fpsSum.maxFrameTimeMs;
        s.gpuFrameTimeAvgMs = fpsSum.avgGpuTimeMs;
        s.droppedFramesCount = fpsSum.droppedFrames;
        s.totalObservedFrames = fpsSum.totalFrames;
        s.jankPercent = fpsSum.jankPercent;
        if (!s.x11Connected) {
            s.fpsStatusNote = "X11 server disconnected (X11 FPS = 0; showing UI FrameMetrics when active, distinct from " + Math.round(s.displayRefreshRateHz) + "Hz display refresh)";
        } else {
            s.fpsStatusNote = "X11 connected: measuring Window FrameMetrics delivery vs " + Math.round(s.displayRefreshRateHz) + "Hz display refresh";
        }

        // 5. Battery & Thermal
        sampleBatteryAndThermal(s);

        // 6. Network
        sampleNetwork(s, nowMs);

        // 7. Storage
        sampleStorage(s);

        // 8. Processes
        s.appPid = Process.myPid();
        SysfsHardwareReader.ProcessScanResult procRes = SysfsHardwareReader.scanVisibleProcesses(
                new File("/proc"), s.appPid, s.appCpuPercent
        );
        s.crossUidProcRestricted = procRes.crossUidRestricted;
        s.processes = procRes.entries;
        s.processStatusNote = procRes.note;
        if (!procRes.entries.isEmpty()) {
            s.appRssMb = procRes.entries.get(0).rssMb;
        }

        historyBuffer.record(s);
        latestSnapshot = s;
        return s;
    }

    private void sampleBatteryAndThermal(@NonNull PerfSnapshot s) {
        Intent batIntent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        BatteryManager bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);

        if (batIntent != null) {
            int level = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = batIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) {
                s.batteryPercent = Math.round((level * 100f) / scale);
            }
            int st = batIntent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            s.batteryCharging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            s.batteryStatus = batteryStatusString(st);
            s.batteryPlugged = pluggedString(batIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0));
            s.batteryHealth = batteryHealthString(batIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN));
            int tempTenths = batIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (tempTenths != Integer.MIN_VALUE) {
                s.batteryTempC = tempTenths / 10.0;
            }
            s.batteryVoltageMv = batIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        }
        if (bm != null) {
            try {
                if (s.batteryPercent < 0) {
                    int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                    if (cap >= 0 && cap <= 100) s.batteryPercent = cap;
                }
                int currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (currentUa != Integer.MIN_VALUE) {
                    s.batteryCurrentUa = currentUa;
                    if (s.batteryVoltageMv > 0) {
                        s.batteryPowerMw = (s.batteryVoltageMv * Math.abs((double) currentUa)) / 1_000_000.0;
                    }
                }
            } catch (Throwable ignored) {}
        }

        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                s.thermalStatusCode = pm.getCurrentThermalStatus();
                s.thermalStatus = thermalStatusString(s.thermalStatusCode);
            } catch (Throwable ignored) {
                s.thermalStatus = "unavailable";
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    s.thermalHeadroom = pm.getThermalHeadroom(5);
                } catch (Throwable ignored) {
                    s.thermalHeadroom = Float.NaN;
                }
            }
        } else {
            s.thermalStatus = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ? "unsupported_below_api29" : "unavailable";
        }

        List<PerfSnapshot.ThermalZoneSample> zones = SysfsHardwareReader.readThermalZones(new File("/sys/class/thermal"));
        s.thermalZones = zones;
        for (PerfSnapshot.ThermalZoneSample z : zones) {
            String t = z.type.toLowerCase();
            if (t.contains("cpu") || t.contains("soc") || t.contains("tsens") || t.contains("ap")) {
                s.cpuTempC = z.tempCelsius;
                break;
            }
        }
        s.thermalStatusNote = zones.isEmpty()
                ? "Kernel thermal_zone sysfs restricted; reporting PowerManager thermal status and battery sensor"
                : "PowerManager + " + zones.size() + " readable kernel thermal zones";
    }

    private void sampleNetwork(@NonNull PerfSnapshot s, long nowMs) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            try {
                Network active = cm.getActiveNetwork();
                if (active != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    if (caps != null) {
                        s.networkConnected = true;
                        s.networkType = ConnectivitySummaryProvider.classifyTransport(caps);
                    }
                }
            } catch (RuntimeException ignored) {}
        }
        long rx = TrafficStats.UNSUPPORTED;
        long tx = TrafficStats.UNSUPPORTED;
        long uRx = TrafficStats.UNSUPPORTED;
        long uTx = TrafficStats.UNSUPPORTED;
        try {
            rx = TrafficStats.getTotalRxBytes();
            tx = TrafficStats.getTotalTxBytes();
            uRx = TrafficStats.getUidRxBytes(Process.myUid());
            uTx = TrafficStats.getUidTxBytes(Process.myUid());
        } catch (Throwable ignored) {}
        s.trafficStatsSupported = rx != TrafficStats.UNSUPPORTED && tx != TrafficStats.UNSUPPORTED;
        if (s.trafficStatsSupported) {
            s.totalRxBytes = rx;
            s.totalTxBytes = tx;
            if (prevNetTimeMs > 0 && nowMs > prevNetTimeMs) {
                double sec = (nowMs - prevNetTimeMs) / 1000.0;
                if (prevTotalRxBytes >= 0 && rx >= prevTotalRxBytes) {
                    s.rxBytesPerSec = (rx - prevTotalRxBytes) / sec;
                }
                if (prevTotalTxBytes >= 0 && tx >= prevTotalTxBytes) {
                    s.txBytesPerSec = (tx - prevTotalTxBytes) / sec;
                }
                if (uRx != TrafficStats.UNSUPPORTED && prevUidRxBytes >= 0 && uRx >= prevUidRxBytes) {
                    s.uidRxBytesPerSec = (uRx - prevUidRxBytes) / sec;
                }
                if (uTx != TrafficStats.UNSUPPORTED && prevUidTxBytes >= 0 && uTx >= prevUidTxBytes) {
                    s.uidTxBytesPerSec = (uTx - prevUidTxBytes) / sec;
                }
            }
            prevTotalRxBytes = rx;
            prevTotalTxBytes = tx;
            prevUidRxBytes = uRx;
            prevUidTxBytes = uTx;
            prevNetTimeMs = nowMs;
        }
    }

    private void sampleStorage(@NonNull PerfSnapshot s) {
        double gb = 1024.0 * 1024.0 * 1024.0;
        try {
            StatFs intFs = new StatFs(Environment.getDataDirectory().getPath());
            long total = intFs.getTotalBytes();
            long free = intFs.getAvailableBytes();
            long used = Math.max(0L, total - free);
            s.internalTotalGb = total / gb;
            s.internalFreeGb = free / gb;
            s.internalUsedGb = used / gb;
            s.internalUsedPercent = total > 0 ? (float) ((used * 100.0) / total) : 0f;
        } catch (IllegalArgumentException ignored) {}

        try {
            File ext = context.getExternalFilesDir(null);
            if (ext != null) {
                StatFs extFs = new StatFs(ext.getPath());
                s.externalTotalGb = extFs.getTotalBytes() / gb;
                s.externalFreeGb = extFs.getAvailableBytes() / gb;
            }
        } catch (IllegalArgumentException ignored) {}
    }

    private static String batteryStatusString(int st) {
        switch (st) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "charging";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "discharging";
            case BatteryManager.BATTERY_STATUS_FULL: return "full";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "not_charging";
            default: return "unknown";
        }
    }

    private static String pluggedString(int plugged) {
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_AC: return "ac";
            case BatteryManager.BATTERY_PLUGGED_USB: return "usb";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "wireless";
            case BatteryManager.BATTERY_PLUGGED_DOCK: return "dock";
            default: return "none";
        }
    }

    private static String thermalStatusString(int code) {
        switch (code) {
            case PowerManager.THERMAL_STATUS_NONE: return "none";
            case PowerManager.THERMAL_STATUS_LIGHT: return "light";
            case PowerManager.THERMAL_STATUS_MODERATE: return "moderate";
            case PowerManager.THERMAL_STATUS_SEVERE: return "severe";
            case PowerManager.THERMAL_STATUS_CRITICAL: return "critical";
            case PowerManager.THERMAL_STATUS_EMERGENCY: return "emergency";
            case PowerManager.THERMAL_STATUS_SHUTDOWN: return "shutdown";
            default: return "unknown";
        }
    }

    private static String batteryHealthString(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "over_voltage";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "failure";
            case BatteryManager.BATTERY_HEALTH_COLD: return "cold";
            default: return "unknown";
        }
    }
}
