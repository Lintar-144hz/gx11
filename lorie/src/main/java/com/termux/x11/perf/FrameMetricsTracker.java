package com.termux.x11.perf;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

public final class FrameMetricsTracker {
    public static final class MetricsWindowSummary {
        public float fps;
        public float avgFrameTimeMs = -1f;
        public float maxFrameTimeMs = -1f;
        public float avgGpuTimeMs = -1f;
        public int totalFrames;
        public int droppedFrames;
        public float jankPercent;
    }

    private final Object lock = new Object();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WeakReference<Window> attachedWindow = new WeakReference<>(null);
    private volatile boolean x11Connected;
    private volatile boolean x11SurfaceActive;
    private volatile float targetRefreshRateHz = 60f;

    private long windowStartNs = System.nanoTime();
    private int frameCount;
    private int droppedCount;
    private double totalDurationSumMs;
    private double maxDurationMs;
    private double gpuDurationSumMs;
    private int gpuSampleCount;

    private final Window.OnFrameMetricsAvailableListener listener = (window, frameMetrics, dropCountSinceLastInvocation) -> {
        long totalNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION);
        long gpuNs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? frameMetrics.getMetric(FrameMetrics.GPU_DURATION)
                : -1L;

        double totalMs = totalNs / 1_000_000.0;
        double gpuMs = gpuNs >= 0 ? gpuNs / 1_000_000.0 : -1.0;
        double budgetMs = 1000.0 / Math.max(30f, targetRefreshRateHz);

        synchronized (lock) {
            frameCount++;
            droppedCount += Math.max(0, dropCountSinceLastInvocation);
            if (totalMs > budgetMs * 1.15) {
                droppedCount++;
            }
            totalDurationSumMs += totalMs;
            if (totalMs > maxDurationMs) {
                maxDurationMs = totalMs;
            }
            if (gpuMs >= 0) {
                gpuDurationSumMs += gpuMs;
                gpuSampleCount++;
            }
        }
    };

    public void attach(@Nullable Activity activity) {
        detach();
        if (activity == null || activity.getWindow() == null) return;
        Window window = activity.getWindow();
        attachedWindow = new WeakReference<>(window);
        try {
            window.addOnFrameMetricsAvailableListener(listener, handler);
        } catch (IllegalStateException | IllegalArgumentException ignored) {}
    }

    public void detach() {
        Window prev = attachedWindow.get();
        attachedWindow.clear();
        if (prev != null) {
            try {
                prev.removeOnFrameMetricsAvailableListener(listener);
            } catch (IllegalArgumentException | IllegalStateException ignored) {}
        }
    }

    public void setX11State(boolean connected, boolean surfaceActive, float displayRefreshRateHz) {
        this.x11Connected = connected;
        this.x11SurfaceActive = surfaceActive;
        if (displayRefreshRateHz > 1f) {
            this.targetRefreshRateHz = displayRefreshRateHz;
        }
    }

    public boolean isX11Connected() {
        return x11Connected;
    }

    public boolean isX11SurfaceActive() {
        return x11SurfaceActive;
    }

    public float getTargetRefreshRateHz() {
        return targetRefreshRateHz;
    }

    @NonNull
    public MetricsWindowSummary consumeWindow() {
        long nowNs = System.nanoTime();
        MetricsWindowSummary summary = new MetricsWindowSummary();
        synchronized (lock) {
            double elapsedSec = Math.max(0.05, (nowNs - windowStartNs) / 1_000_000_000.0);
            summary.totalFrames = frameCount;
            summary.droppedFrames = droppedCount;
            if (frameCount > 0) {
                summary.fps = (float) (frameCount / elapsedSec);
                summary.avgFrameTimeMs = (float) (totalDurationSumMs / frameCount);
                summary.maxFrameTimeMs = (float) maxDurationMs;
                summary.jankPercent = Math.min(100f, (droppedCount * 100f) / frameCount);
            } else {
                summary.fps = 0f;
            }
            if (gpuSampleCount > 0) {
                summary.avgGpuTimeMs = (float) (gpuDurationSumMs / gpuSampleCount);
            }
            windowStartNs = nowNs;
            frameCount = 0;
            droppedCount = 0;
            totalDurationSumMs = 0.0;
            maxDurationMs = 0.0;
            gpuDurationSumMs = 0.0;
            gpuSampleCount = 0;
        }
        return summary;
    }
}
