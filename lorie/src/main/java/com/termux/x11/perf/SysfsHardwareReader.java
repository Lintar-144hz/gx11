package com.termux.x11.perf;

import android.opengl.GLES20;
import android.os.Debug;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;

public final class SysfsHardwareReader {
    public static final class GpuProbeResult {
        @Nullable public String renderer;
        @Nullable public String vendor;
        @Nullable public String version;
        public float utilizationPercent = -1f;
        public float freqMhz = -1f;
        public boolean sysfsReadable;
        @NonNull public String note = "";
    }

    public static final class ProcessScanResult {
        public final boolean crossUidRestricted;
        @NonNull public final List<PerfSnapshot.ProcessEntry> entries;
        @NonNull public final String note;

        public ProcessScanResult(boolean crossUidRestricted,
                                 @NonNull List<PerfSnapshot.ProcessEntry> entries,
                                 @NonNull String note) {
            this.crossUidRestricted = crossUidRestricted;
            this.entries = entries;
            this.note = note;
        }
    }

    private SysfsHardwareReader() {}

    @NonNull
    public static float[] readPerCoreFreqsMhz(int coreCount, @NonNull File sysCpuDir) {
        float[] freqs = new float[Math.max(1, coreCount)];
        for (int i = 0; i < coreCount; i++) {
            File f = new File(sysCpuDir, "cpu" + i + "/cpufreq/scaling_cur_freq");
            Long khz = readLong(f);
            freqs[i] = khz != null && khz > 0 ? khz / 1000f : -1f;
        }
        return freqs;
    }

    @NonNull
    public static double[] readLoadAvg(@NonNull File procLoadAvg) {
        String line = readSingleLine(procLoadAvg);
        if (line == null) return new double[]{-1, -1, -1};
        String[] parts = line.split("\\s+");
        if (parts.length < 3) return new double[]{-1, -1, -1};
        try {
            return new double[]{
                    Double.parseDouble(parts[0]),
                    Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2])
            };
        } catch (NumberFormatException e) {
            return new double[]{-1, -1, -1};
        }
    }

    @NonNull
    public static List<PerfSnapshot.ThermalZoneSample> readThermalZones(@NonNull File thermalDir) {
        if (!thermalDir.isDirectory() || !thermalDir.canRead()) {
            return Collections.emptyList();
        }
        File[] children = thermalDir.listFiles((dir, name) -> name.startsWith("thermal_zone"));
        if (children == null || children.length == 0) {
            return Collections.emptyList();
        }
        List<PerfSnapshot.ThermalZoneSample> list = new ArrayList<>();
        for (File zone : children) {
            Long rawTemp = readLong(new File(zone, "temp"));
            if (rawTemp == null) continue;
            String type = readSingleLine(new File(zone, "type"));
            if (type == null || type.isEmpty()) type = zone.getName();
            double celsius = rawTemp > 1000 || rawTemp < -1000 ? rawTemp / 1000.0 : rawTemp.doubleValue();
            if (celsius > -40.0 && celsius < 160.0) {
                list.add(new PerfSnapshot.ThermalZoneSample(zone.getName(), type, celsius));
            }
        }
        list.sort(Comparator.comparing(z -> z.name));
        return list;
    }

    public static void queryEglRendererStrings(@NonNull GpuProbeResult out) {
        try {
            EglHelper.query(out);
        } catch (Throwable ignored) {
            // EGL10 / GLES20 may be unavailable in headless JVM unit tests or restricted contexts
        }
    }

    private static final class EglHelper {
        static void query(@NonNull GpuProbeResult out) {
            EGL10 egl = null;
            EGLDisplay display = EGL10.EGL_NO_DISPLAY;
            EGLSurface surface = EGL10.EGL_NO_SURFACE;
            EGLContext context = EGL10.EGL_NO_CONTEXT;
            try {
                egl = (EGL10) EGLContext.getEGL();
                display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
                if (display == null || display == EGL10.EGL_NO_DISPLAY) return;
                int[] version = new int[2];
                if (!egl.eglInitialize(display, version)) return;

                int[] configAttribs = {
                        EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                        EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
                        EGL10.EGL_RED_SIZE, 8,
                        EGL10.EGL_GREEN_SIZE, 8,
                        EGL10.EGL_BLUE_SIZE, 8,
                        EGL10.EGL_NONE
                };
                EGLConfig[] configs = new EGLConfig[1];
                int[] numConfig = new int[1];
                if (!egl.eglChooseConfig(display, configAttribs, configs, 1, numConfig) || numConfig[0] == 0) {
                    return;
                }
                int[] surfAttribs = {EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE};
                surface = egl.eglCreatePbufferSurface(display, configs[0], surfAttribs);
                int[] ctxAttribs = {0x3098 /* EGL_CONTEXT_CLIENT_VERSION */, 2, EGL10.EGL_NONE};
                context = egl.eglCreateContext(display, configs[0], EGL10.EGL_NO_CONTEXT, ctxAttribs);
                if (surface != null && surface != EGL10.EGL_NO_SURFACE
                        && context != null && context != EGL10.EGL_NO_CONTEXT
                        && egl.eglMakeCurrent(display, surface, surface, context)) {
                    out.renderer = GLES20.glGetString(GLES20.GL_RENDERER);
                    out.vendor = GLES20.glGetString(GLES20.GL_VENDOR);
                    out.version = GLES20.glGetString(GLES20.GL_VERSION);
                }
            } catch (Throwable ignored) {
            } finally {
                if (egl != null && display != null && display != EGL10.EGL_NO_DISPLAY) {
                    try {
                        egl.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
                        if (surface != null && surface != EGL10.EGL_NO_SURFACE) egl.eglDestroySurface(display, surface);
                        if (context != null && context != EGL10.EGL_NO_CONTEXT) egl.eglDestroyContext(display, context);
                        egl.eglTerminate(display);
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static void readGpuSysfs(@NonNull GpuProbeResult out) {
        // Check Adreno KGSL sysfs
        String gpuBusy = readSingleLine(new File("/sys/class/kgsl/kgsl-3d0/gpubusy"));
        if (gpuBusy != null) {
            String[] parts = gpuBusy.split("\\s+");
            if (parts.length >= 2) {
                try {
                    double busy = Double.parseDouble(parts[0]);
                    double total = Double.parseDouble(parts[1]);
                    if (total > 0) {
                        out.utilizationPercent = (float) Math.max(0.0, Math.min(100.0, (busy * 100.0) / total));
                        out.sysfsReadable = true;
                    }
                } catch (NumberFormatException ignored) {}
            }
        }
        Long gpuClkHz = readLong(new File("/sys/class/kgsl/kgsl-3d0/gpuclk"));
        if (gpuClkHz != null && gpuClkHz > 0) {
            out.freqMhz = gpuClkHz / 1_000_000f;
            out.sysfsReadable = true;
        }
        if (out.freqMhz < 0) {
            Long maxDevFreq = findDevfreqGpuCurFreqMhz(new File("/sys/class/devfreq"));
            if (maxDevFreq != null) {
                out.freqMhz = maxDevFreq;
                out.sysfsReadable = true;
            }
        }
        if (!out.sysfsReadable) {
            out.note = "GPU utilization/frequency unavailable (restricted by Android SELinux or kernel sysfs)";
        } else {
            out.note = "Sysfs GPU telemetry active";
        }
    }

    @Nullable
    private static Long findDevfreqGpuCurFreqMhz(@NonNull File devfreqDir) {
        if (!devfreqDir.isDirectory() || !devfreqDir.canRead()) return null;
        File[] dirs = devfreqDir.listFiles();
        if (dirs == null) return null;
        for (File d : dirs) {
            String name = d.getName().toLowerCase();
            if (name.contains("gpu") || name.contains("kgsl") || name.contains("mali")) {
                Long hz = readLong(new File(d, "cur_freq"));
                if (hz != null && hz > 0) {
                    return hz > 1_000_000 ? hz / 1_000_000L : hz / 1000L;
                }
            }
        }
        return null;
    }

    @NonNull
    public static ProcessScanResult scanVisibleProcesses(@NonNull File procDir, int selfPid, float selfCpuPct) {
        List<PerfSnapshot.ProcessEntry> list = new ArrayList<>();
        double selfRssMb = Debug.getPss() / 1024.0;
        if (selfRssMb <= 0) {
            selfRssMb = readVmRssMb(new File(procDir, selfPid + "/status"));
        }

        int visibleOtherPids = 0;
        File[] files = procDir.canRead() ? procDir.listFiles() : null;
        if (files != null) {
            for (File f : files) {
                if (!f.isDirectory()) continue;
                int pid;
                try {
                    pid = Integer.parseInt(f.getName());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (pid == selfPid) continue;
                File status = new File(f, "status");
                if (!status.canRead()) continue;
                visibleOtherPids++;
                if (list.size() >= 30) continue;

                String name = readStatusField(status, "Name:");
                String state = readStatusField(status, "State:");
                double rssMb = readVmRssMb(status);
                String cmdline = readCmdline(new File(f, "cmdline"));
                String displayName = (cmdline != null && !cmdline.isEmpty()) ? cmdline : (name != null ? name : ("pid-" + pid));

                String lower = displayName.toLowerCase();
                String scope = (lower.contains("x11") || lower.contains("lorie") || lower.contains("proot")
                        || lower.contains("xenus") || lower.contains("termux") || lower.contains("xfce")
                        || lower.contains("xorg")) ? "x11_or_proot" : "other_visible";

                list.add(new PerfSnapshot.ProcessEntry(pid, displayName, state != null ? state : "?", scope, rssMb, -1f));
            }
        }

        list.add(0, new PerfSnapshot.ProcessEntry(
                selfPid,
                "com.termux.x11 (Android App)",
                "R",
                "android_app",
                selfRssMb,
                selfCpuPct
        ));

        boolean restricted = visibleOtherPids <= 2;
        String note = restricted
                ? "Android hidepid/SELinux limits cross-UID /proc visibility; showing Termux:X11 Android process and same-UID accessible processes"
                : "Showing Android process + " + visibleOtherPids + " accessible /proc entries (Linux/PRoot processes visible when running under same UID)";

        return new ProcessScanResult(restricted, list, note);
    }

    @VisibleForTesting
    static double readVmRssMb(@NonNull File statusFile) {
        String val = readStatusField(statusFile, "VmRSS:");
        if (val == null) return 0.0;
        String[] parts = val.trim().split("\\s+");
        if (parts.length == 0) return 0.0;
        try {
            return Long.parseLong(parts[0]) / 1024.0;
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    @Nullable
    private static String readStatusField(@NonNull File statusFile, @NonNull String prefix) {
        if (!statusFile.canRead()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(statusFile))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith(prefix)) {
                    return line.substring(prefix.length()).trim();
                }
            }
        } catch (IOException | SecurityException ignored) {}
        return null;
    }

    @Nullable
    private static String readCmdline(@NonNull File cmdlineFile) {
        if (!cmdlineFile.canRead()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(cmdlineFile))) {
            String line = br.readLine();
            if (line == null) return null;
            return line.replace('\0', ' ').trim();
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    @Nullable
    private static Long readLong(@NonNull File file) {
        String s = readSingleLine(file);
        if (s == null) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Nullable
    private static String readSingleLine(@NonNull File file) {
        if (!file.canRead()) return null;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }
}
