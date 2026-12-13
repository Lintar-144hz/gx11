package com.termux.x11.perf;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

public final class PerfSnapshot {
    public static final class ThermalZoneSample {
        public final String name;
        public final String type;
        public final double tempCelsius;

        public ThermalZoneSample(@NonNull String name, @NonNull String type, double tempCelsius) {
            this.name = name;
            this.type = type;
            this.tempCelsius = tempCelsius;
        }
    }

    public static final class ProcessEntry {
        public final int pid;
        public final String name;
        public final String state;
        public final String scope; // "android_app", "x11_or_proot", "other_visible"
        public final double rssMb;
        public final float cpuPercent;

        public ProcessEntry(int pid, @NonNull String name, @NonNull String state,
                            @NonNull String scope, double rssMb, float cpuPercent) {
            this.pid = pid;
            this.name = name;
            this.state = state;
            this.scope = scope;
            this.rssMb = rssMb;
            this.cpuPercent = cpuPercent;
        }
    }

    public long timestampMs;

    // CPU
    public boolean systemCpuAvailable;
    public float cpuTotalPercent = -1f;
    public float appCpuPercent = 0f;
    @NonNull public float[] cpuPerCorePercent = new float[0];
    @NonNull public float[] coreFreqMhz = new float[0];
    public double loadAvg1m = -1;
    public double loadAvg5m = -1;
    public double loadAvg15m = -1;
    public int coreCount = 1;
    @NonNull public String cpuStatusNote = "";

    // RAM
    public double ramTotalMb;
    public double ramUsedMb;
    public double ramAvailableMb;
    public float ramUsedPercent;
    public double ramBuffersMb = -1;
    public double ramCachedMb = -1;
    public double appJvmUsedMb;
    public double appNativeUsedMb;

    // GPU
    public boolean gpuUtilizationAvailable;
    @Nullable public String gpuRenderer;
    @Nullable public String gpuVendor;
    @Nullable public String gpuVersion;
    public float gpuUtilizationPercent = -1f;
    public float gpuFreqMhz = -1f;
    @NonNull public String gpuStatusNote = "";

    // FPS
    public float displayRefreshRateHz = 60f;
    public boolean x11Connected;
    public boolean x11SurfaceActive;
    public float renderedFps = 0f;
    public float frameTimeAvgMs = -1f;
    public float frameTimeMaxMs = -1f;
    public float gpuFrameTimeAvgMs = -1f;
    public int droppedFramesCount;
    public int totalObservedFrames;
    public float jankPercent;
    @NonNull public String fpsStatusNote = "";

    // Thermal
    @NonNull public String thermalStatus = "unknown";
    public int thermalStatusCode = -1;
    public float thermalHeadroom = Float.NaN;
    public double batteryTempC = Double.NaN;
    public double cpuTempC = Double.NaN;
    @NonNull public List<ThermalZoneSample> thermalZones = Collections.emptyList();
    @NonNull public String thermalStatusNote = "";

    // Battery
    public int batteryPercent = -1;
    public boolean batteryCharging;
    @NonNull public String batteryStatus = "unknown";
    @NonNull public String batteryPlugged = "none";
    @NonNull public String batteryHealth = "unknown";
    public int batteryVoltageMv = -1;
    public int batteryCurrentUa = Integer.MIN_VALUE;
    public double batteryPowerMw = Double.NaN;

    // Network
    public boolean networkConnected;
    @NonNull public String networkType = "none";
    public boolean trafficStatsSupported;
    public double rxBytesPerSec;
    public double txBytesPerSec;
    public double uidRxBytesPerSec;
    public double uidTxBytesPerSec;
    public long totalRxBytes;
    public long totalTxBytes;

    // Storage
    public double internalTotalGb;
    public double internalUsedGb;
    public double internalFreeGb;
    public float internalUsedPercent;
    public double externalTotalGb = -1;
    public double externalFreeGb = -1;

    // Processes
    public int appPid;
    public double appRssMb;
    public boolean crossUidProcRestricted;
    @NonNull public List<ProcessEntry> processes = Collections.emptyList();
    @NonNull public String processStatusNote = "";

    @NonNull
    public JSONObject toJson() {
        JSONObject root = new JSONObject();
        try {
            root.put("timestampMs", timestampMs);

            JSONObject cpu = new JSONObject();
            cpu.put("systemCpuAvailable", systemCpuAvailable);
            cpu.put("totalPercent", cpuTotalPercent >= 0 ? cpuTotalPercent : JSONObject.NULL);
            cpu.put("appProcessPercent", appCpuPercent);
            cpu.put("coreCount", coreCount);
            JSONArray perCore = new JSONArray();
            for (float v : cpuPerCorePercent) perCore.put(v >= 0 ? v : JSONObject.NULL);
            cpu.put("perCorePercent", perCore);
            JSONArray freqs = new JSONArray();
            for (float f : coreFreqMhz) freqs.put(f >= 0 ? f : JSONObject.NULL);
            cpu.put("coreFreqMhz", freqs);
            cpu.put("loadAvg1m", loadAvg1m >= 0 ? loadAvg1m : JSONObject.NULL);
            cpu.put("loadAvg5m", loadAvg5m >= 0 ? loadAvg5m : JSONObject.NULL);
            cpu.put("loadAvg15m", loadAvg15m >= 0 ? loadAvg15m : JSONObject.NULL);
            cpu.put("note", cpuStatusNote);
            root.put("cpu", cpu);

            JSONObject ram = new JSONObject();
            ram.put("totalMb", ramTotalMb);
            ram.put("usedMb", ramUsedMb);
            ram.put("availableMb", ramAvailableMb);
            ram.put("usedPercent", ramUsedPercent);
            ram.put("buffersMb", ramBuffersMb >= 0 ? ramBuffersMb : JSONObject.NULL);
            ram.put("cachedMb", ramCachedMb >= 0 ? ramCachedMb : JSONObject.NULL);
            ram.put("appJvmUsedMb", appJvmUsedMb);
            ram.put("appNativeUsedMb", appNativeUsedMb);
            root.put("ram", ram);

            JSONObject gpu = new JSONObject();
            gpu.put("utilizationAvailable", gpuUtilizationAvailable);
            gpu.put("renderer", gpuRenderer != null ? gpuRenderer : JSONObject.NULL);
            gpu.put("vendor", gpuVendor != null ? gpuVendor : JSONObject.NULL);
            gpu.put("version", gpuVersion != null ? gpuVersion : JSONObject.NULL);
            gpu.put("utilizationPercent", gpuUtilizationPercent >= 0 ? gpuUtilizationPercent : JSONObject.NULL);
            gpu.put("freqMhz", gpuFreqMhz >= 0 ? gpuFreqMhz : JSONObject.NULL);
            gpu.put("note", gpuStatusNote);
            root.put("gpu", gpu);

            JSONObject fps = new JSONObject();
            fps.put("displayRefreshRateHz", displayRefreshRateHz);
            fps.put("x11Connected", x11Connected);
            fps.put("x11SurfaceActive", x11SurfaceActive);
            fps.put("renderedFps", renderedFps);
            fps.put("frameTimeAvgMs", frameTimeAvgMs >= 0 ? frameTimeAvgMs : JSONObject.NULL);
            fps.put("frameTimeMaxMs", frameTimeMaxMs >= 0 ? frameTimeMaxMs : JSONObject.NULL);
            fps.put("gpuFrameTimeAvgMs", gpuFrameTimeAvgMs >= 0 ? gpuFrameTimeAvgMs : JSONObject.NULL);
            fps.put("droppedFramesCount", droppedFramesCount);
            fps.put("totalObservedFrames", totalObservedFrames);
            fps.put("jankPercent", jankPercent);
            fps.put("note", fpsStatusNote);
            root.put("fps", fps);

            JSONObject thermal = new JSONObject();
            thermal.put("status", thermalStatus);
            thermal.put("statusCode", thermalStatusCode);
            thermal.put("headroom", !Float.isNaN(thermalHeadroom) ? thermalHeadroom : JSONObject.NULL);
            thermal.put("batteryTempC", !Double.isNaN(batteryTempC) ? batteryTempC : JSONObject.NULL);
            thermal.put("cpuTempC", !Double.isNaN(cpuTempC) ? cpuTempC : JSONObject.NULL);
            JSONArray tz = new JSONArray();
            for (ThermalZoneSample s : thermalZones) {
                JSONObject o = new JSONObject();
                o.put("name", s.name);
                o.put("type", s.type);
                o.put("tempCelsius", s.tempCelsius);
                tz.put(o);
            }
            thermal.put("zones", tz);
            thermal.put("note", thermalStatusNote);
            root.put("thermal", thermal);

            JSONObject bat = new JSONObject();
            bat.put("percent", batteryPercent);
            bat.put("charging", batteryCharging);
            bat.put("status", batteryStatus);
            bat.put("plugged", batteryPlugged);
            bat.put("health", batteryHealth);
            bat.put("voltageMv", batteryVoltageMv >= 0 ? batteryVoltageMv : JSONObject.NULL);
            bat.put("currentUa", batteryCurrentUa != Integer.MIN_VALUE ? batteryCurrentUa : JSONObject.NULL);
            bat.put("powerMw", !Double.isNaN(batteryPowerMw) ? batteryPowerMw : JSONObject.NULL);
            root.put("battery", bat);

            JSONObject net = new JSONObject();
            net.put("connected", networkConnected);
            net.put("type", networkType);
            net.put("trafficStatsSupported", trafficStatsSupported);
            net.put("rxBytesPerSec", rxBytesPerSec);
            net.put("txBytesPerSec", txBytesPerSec);
            net.put("uidRxBytesPerSec", uidRxBytesPerSec);
            net.put("uidTxBytesPerSec", uidTxBytesPerSec);
            net.put("totalRxBytes", totalRxBytes);
            net.put("totalTxBytes", totalTxBytes);
            root.put("network", net);

            JSONObject storage = new JSONObject();
            storage.put("internalTotalGb", internalTotalGb);
            storage.put("internalUsedGb", internalUsedGb);
            storage.put("internalFreeGb", internalFreeGb);
            storage.put("internalUsedPercent", internalUsedPercent);
            storage.put("externalTotalGb", externalTotalGb >= 0 ? externalTotalGb : JSONObject.NULL);
            storage.put("externalFreeGb", externalFreeGb >= 0 ? externalFreeGb : JSONObject.NULL);
            root.put("storage", storage);

            JSONObject proc = new JSONObject();
            proc.put("appPid", appPid);
            proc.put("appRssMb", appRssMb);
            proc.put("crossUidRestricted", crossUidProcRestricted);
            proc.put("note", processStatusNote);
            JSONArray procList = new JSONArray();
            for (ProcessEntry p : processes) {
                JSONObject po = new JSONObject();
                po.put("pid", p.pid);
                po.put("name", p.name);
                po.put("state", p.state);
                po.put("scope", p.scope);
                po.put("rssMb", p.rssMb);
                po.put("cpuPercent", p.cpuPercent >= 0 ? p.cpuPercent : JSONObject.NULL);
                procList.put(po);
            }
            proc.put("entries", procList);
            root.put("processes", proc);
        } catch (JSONException ignored) {}
        return root;
    }
}
