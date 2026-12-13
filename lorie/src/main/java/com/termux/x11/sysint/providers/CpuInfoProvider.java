package com.termux.x11.sysint.providers;

import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.termux.x11.sysint.SysIntResult;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Arrays;

public final class CpuInfoProvider {
    private final File procCpuInfo;
    private final File sysCpuDir;

    public CpuInfoProvider(@NonNull Context context) {
        this(new File("/proc/cpuinfo"), new File("/sys/devices/system/cpu"));
    }

    @VisibleForTesting
    public CpuInfoProvider(@NonNull File procCpuInfo, @NonNull File sysCpuDir) {
        this.procCpuInfo = procCpuInfo;
        this.sysCpuDir = sysCpuDir;
    }

    @NonNull
    public SysIntResult getStatus() {
        JSONObject data = new JSONObject();
        try {
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            data.put("coreCount", cores);
            data.put("supportedAbis", new JSONArray(Arrays.asList(Build.SUPPORTED_ABIS)));
            data.put("hardwareBuild", Build.HARDWARE);
            data.put("board", Build.BOARD);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                data.put("socManufacturer", Build.SOC_MANUFACTURER);
                data.put("socModel", Build.SOC_MODEL);
            }

            ParsedCpuInfo parsed = parseProcCpuInfo(procCpuInfo);
            data.put("procCpuInfoReadable", parsed.readable);
            if (parsed.modelName != null) {
                data.put("modelName", parsed.modelName);
            }
            if (parsed.hardware != null) {
                data.put("hardware", parsed.hardware);
            }
            if (parsed.features != null) {
                data.put("features", parsed.features);
            }
            if (parsed.bogoMips != null) {
                data.put("bogoMips", parsed.bogoMips);
            }

            JSONArray coreArr = new JSONArray();
            for (int i = 0; i < cores; i++) {
                JSONObject coreObj = new JSONObject();
                coreObj.put("index", i);
                File freqDir = new File(sysCpuDir, "cpu" + i + "/cpufreq");
                Long curKhz = readLongFile(new File(freqDir, "scaling_cur_freq"));
                Long minKhz = readLongFile(new File(freqDir, "cpuinfo_min_freq"));
                Long maxKhz = readLongFile(new File(freqDir, "cpuinfo_max_freq"));
                String governor = readSingleLine(new File(freqDir, "scaling_governor"));

                coreObj.put("currentFreqMhz", curKhz != null ? curKhz / 1000.0 : JSONObject.NULL);
                coreObj.put("minFreqMhz", minKhz != null ? minKhz / 1000.0 : JSONObject.NULL);
                coreObj.put("maxFreqMhz", maxKhz != null ? maxKhz / 1000.0 : JSONObject.NULL);
                coreObj.put("governor", governor != null ? governor : JSONObject.NULL);
                coreObj.put("frequencyAccessible", curKhz != null);
                coreArr.put(coreObj);
            }
            data.put("cores", coreArr);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    public static final class ParsedCpuInfo {
        public final boolean readable;
        public final String modelName;
        public final String hardware;
        public final String features;
        public final String bogoMips;

        ParsedCpuInfo(boolean readable, String modelName, String hardware, String features, String bogoMips) {
            this.readable = readable;
            this.modelName = modelName;
            this.hardware = hardware;
            this.features = features;
            this.bogoMips = bogoMips;
        }
    }

    @NonNull
    public static ParsedCpuInfo parseProcCpuInfo(@NonNull File file) {
        if (!file.canRead()) {
            return new ParsedCpuInfo(false, null, null, null, null);
        }
        String modelName = null;
        String hardware = null;
        String features = null;
        String bogoMips = null;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String key = line.substring(0, colon).trim().toLowerCase();
                String val = line.substring(colon + 1).trim();
                if (val.isEmpty()) continue;
                switch (key) {
                    case "model name":
                    case "cpu model":
                        if (modelName == null) modelName = val;
                        break;
                    case "hardware":
                        if (hardware == null) hardware = val;
                        break;
                    case "features":
                    case "flags":
                        if (features == null) features = val;
                        break;
                    case "bogomips":
                        if (bogoMips == null) bogoMips = val;
                        break;
                }
            }
            return new ParsedCpuInfo(true, modelName, hardware, features, bogoMips);
        } catch (IOException | SecurityException e) {
            return new ParsedCpuInfo(false, null, null, null, null);
        }
    }

    private static Long readLongFile(@NonNull File file) {
        String s = readSingleLine(file);
        if (s == null) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String readSingleLine(@NonNull File file) {
        if (!file.canRead()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (IOException | SecurityException e) {
            return null;
        }
    }
}
