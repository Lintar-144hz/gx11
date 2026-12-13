package com.termux.x11.sysint.providers;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Debug;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public final class MemoryInfoProvider {
    private static final long BYTES_PER_MIB = 1024L * 1024L;

    private final Context context;
    private final File procMemInfo;

    public MemoryInfoProvider(@NonNull Context context) {
        this(context, new File("/proc/meminfo"));
    }

    @VisibleForTesting
    public MemoryInfoProvider(@NonNull Context context, @NonNull File procMemInfo) {
        this.context = context.getApplicationContext();
        this.procMemInfo = procMemInfo;
    }

    @NonNull
    public SysIntResult getStatus() {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "ActivityManager unavailable");
        }

        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);

        long totalBytes = Math.max(0L, mi.totalMem);
        long availBytes = Math.max(0L, mi.availMem);
        long usedBytes = Math.max(0L, totalBytes - availBytes);

        JSONObject data = new JSONObject();
        try {
            data.put("totalBytes", totalBytes);
            data.put("availableBytes", availBytes);
            data.put("usedBytes", usedBytes);
            data.put("totalMb", totalBytes / (double) BYTES_PER_MIB);
            data.put("availableMb", availBytes / (double) BYTES_PER_MIB);
            data.put("usedMb", usedBytes / (double) BYTES_PER_MIB);
            data.put("usedPercent", totalBytes > 0 ? Math.round((usedBytes * 1000.0) / totalBytes) / 10.0 : 0.0);
            data.put("lowMemory", mi.lowMemory);
            data.put("lowMemoryThresholdMb", mi.threshold / (double) BYTES_PER_MIB);

            Map<String, Long> memInfoKb = parseProcMemInfoKb(procMemInfo);
            data.put("procMemInfoReadable", !memInfoKb.isEmpty());
            if (!memInfoKb.isEmpty()) {
                putKbField(data, memInfoKb, "Buffers", "buffersMb");
                putKbField(data, memInfoKb, "Cached", "cachedMb");
                putKbField(data, memInfoKb, "SwapTotal", "swapTotalMb");
                putKbField(data, memInfoKb, "SwapFree", "swapFreeMb");
                putKbField(data, memInfoKb, "Active", "activeMb");
                putKbField(data, memInfoKb, "Inactive", "inactiveMb");
            }

            Runtime rt = Runtime.getRuntime();
            long jvmUsed = rt.totalMemory() - rt.freeMemory();
            data.put("appJvmHeapUsedMb", jvmUsed / (double) BYTES_PER_MIB);
            data.put("appJvmHeapMaxMb", rt.maxMemory() / (double) BYTES_PER_MIB);
            data.put("appNativeHeapAllocatedMb", Debug.getNativeHeapAllocatedSize() / (double) BYTES_PER_MIB);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    private static void putKbField(@NonNull JSONObject out, @NonNull Map<String, Long> map,
                                   @NonNull String memKey, @NonNull String jsonKey) throws JSONException {
        Long kb = map.get(memKey);
        if (kb != null) {
            out.put(jsonKey, kb / 1024.0);
        }
    }

    @NonNull
    public static Map<String, Long> parseProcMemInfoKb(@NonNull File file) {
        Map<String, Long> result = new HashMap<>();
        if (!file.canRead()) return result;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String key = line.substring(0, colon).trim();
                String rest = line.substring(colon + 1).trim();
                String[] parts = rest.split("\\s+");
                if (parts.length > 0) {
                    try {
                        result.put(key, Long.parseLong(parts[0]));
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (IOException | SecurityException ignored) {}
        return result;
    }
}
