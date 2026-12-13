package com.termux.x11.bench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.LorieView;
import com.termux.x11.MainActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class PerfBenchmarkRunner {
    public interface ProgressCallback {
        void onProgress(@NonNull String stage, int percent);
        void onComplete(@NonNull BenchmarkReport report);
    }

    public static final class Stats {
        public final int count;
        public final double min;
        public final double avg;
        public final double p95;
        public final double max;
        public final double stddev;

        public Stats(int count, double min, double avg, double p95, double max, double stddev) {
            this.count = count;
            this.min = min;
            this.avg = avg;
            this.p95 = p95;
            this.max = max;
            this.stddev = stddev;
        }

        @NonNull
        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("count", count);
            obj.put("min", min);
            obj.put("avg", avg);
            obj.put("p95", p95);
            obj.put("max", max);
            obj.put("stddev", stddev);
            return obj;
        }
    }

    public static final class BenchmarkReport {
        public long timestampMs;
        public float reportedDisplayRefreshHz;
        public float measuredVsyncFps;
        public int framePacingDroppedFrames;
        public Stats frameIntervalMs;
        public Stats renderSubmissionMs;
        public Stats inputDispatchUs;
        public boolean x11SyncExecuted;
        @NonNull public String x11SyncStatus = "skipped";
        @Nullable public Stats x11SyncRttMs;

        @NonNull
        public JSONObject toJson() {
            JSONObject root = new JSONObject();
            try {
                root.put("timestampMs", timestampMs);
                root.put("reportedDisplayRefreshHz", reportedDisplayRefreshHz);
                root.put("measuredVsyncFps", measuredVsyncFps);
                root.put("framePacingDroppedFrames", framePacingDroppedFrames);
                if (frameIntervalMs != null) root.put("frameIntervalMs", frameIntervalMs.toJson());
                if (renderSubmissionMs != null) root.put("renderSubmissionMs", renderSubmissionMs.toJson());
                if (inputDispatchUs != null) root.put("inputDispatchUs", inputDispatchUs.toJson());
                JSONObject x11 = new JSONObject();
                x11.put("executed", x11SyncExecuted);
                x11.put("status", x11SyncStatus);
                if (x11SyncRttMs != null) x11.put("rttMs", x11SyncRttMs.toJson());
                root.put("x11SyncLatency", x11);
            } catch (JSONException ignored) {}
            return root;
        }

        @NonNull
        public String formatReadable() {
            StringBuilder sb = new StringBuilder();
            sb.append("== Frame Pacing & Display Refresh ==\n");
            sb.append(String.format(Locale.US, "Reported Display Refresh: %.1f Hz\n", reportedDisplayRefreshHz));
            sb.append(String.format(Locale.US, "Measured Choreographer FPS: %.1f fps\n", measuredVsyncFps));
            if (frameIntervalMs != null) {
                sb.append(String.format(Locale.US, "Frame Interval avg/p95/jitter: %.2f / %.2f / %.2f ms\n",
                        frameIntervalMs.avg, frameIntervalMs.p95, frameIntervalMs.stddev));
            }
            sb.append(String.format(Locale.US, "Dropped/Janked Frames: %d\n\n", framePacingDroppedFrames));

            sb.append("== Canvas Frame Submission Latency ==\n");
            if (renderSubmissionMs != null) {
                sb.append(String.format(Locale.US, "Avg/P95/Max (%d frames): %.3f / %.3f / %.3f ms\n\n",
                        renderSubmissionMs.count, renderSubmissionMs.avg, renderSubmissionMs.p95, renderSubmissionMs.max));
            }

            sb.append("== Input Dispatch Pipeline Latency ==\n");
            if (inputDispatchUs != null) {
                sb.append(String.format(Locale.US, "Avg/P95/Max (%d events): %.1f / %.1f / %.1f us\n\n",
                        inputDispatchUs.count, inputDispatchUs.avg, inputDispatchUs.p95, inputDispatchUs.max));
            }

            sb.append("== X11 Server Sync Round-Trip ==\n");
            if (x11SyncExecuted && x11SyncRttMs != null) {
                sb.append(String.format(Locale.US, "Min/Avg/P95/Max (%d syncs): %.2f / %.2f / %.2f / %.2f ms\n",
                        x11SyncRttMs.count, x11SyncRttMs.min, x11SyncRttMs.avg, x11SyncRttMs.p95, x11SyncRttMs.max));
            } else {
                sb.append("Status: ").append(x11SyncStatus).append('\n');
            }
            return sb.toString();
        }
    }

    private volatile boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public void runAll(@NonNull Activity activity, @NonNull ProgressCallback callback) {
        cancelled = false;
        Handler mainHandler = new Handler(Looper.getMainLooper());
        BenchmarkReport report = new BenchmarkReport();
        report.timestampMs = System.currentTimeMillis();

        DisplayManager dm = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
        Display d = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
        report.reportedDisplayRefreshHz = d != null && d.getRefreshRate() > 1f ? d.getRefreshRate() : 60f;

        mainHandler.post(() -> callback.onProgress("Measuring display frame pacing (2.5s)...", 10));

        measureFramePacing(mainHandler, 2500L, report.reportedDisplayRefreshHz, (stats, dropped, measuredFps) -> {
            if (cancelled) return;
            report.frameIntervalMs = stats;
            report.framePacingDroppedFrames = dropped;
            report.measuredVsyncFps = measuredFps;

            mainHandler.post(() -> callback.onProgress("Measuring UI/Canvas frame submission...", 50));
            new Thread(() -> {
                if (cancelled) return;
                report.renderSubmissionMs = measureCanvasSubmission(60);

                mainHandler.post(() -> callback.onProgress("Measuring input dispatch latency...", 75));
                measureInputDispatchOnMain(activity, mainHandler, inputStats -> {
                    if (cancelled) return;
                    report.inputDispatchUs = inputStats;

                    mainHandler.post(() -> callback.onProgress("Measuring X11 server sync latency...", 90));
                    new Thread(() -> {
                        if (cancelled) return;
                        measureX11Sync(report);
                        mainHandler.post(() -> {
                            callback.onProgress("Benchmark complete", 100);
                            callback.onComplete(report);
                        });
                    }, "bench-x11-sync").start();
                });
            }, "bench-render-submit").start();
        });
    }

    private interface FramePacingDone {
        void onDone(@NonNull Stats intervalStats, int droppedFrames, float measuredFps);
    }

    private void measureFramePacing(
            @NonNull Handler mainHandler,
            long durationMs,
            float targetHz,
            @NonNull FramePacingDone done
    ) {
        mainHandler.post(() -> {
            List<Double> deltasMs = new ArrayList<>(240);
            AtomicLong prevNs = new AtomicLong(-1L);
            long endUptimeMs = SystemClock.uptimeMillis() + durationMs;
            double budgetMs = 1000.0 / Math.max(30f, targetHz);

            Choreographer.FrameCallback cb = new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (cancelled) return;
                    long prev = prevNs.getAndSet(frameTimeNanos);
                    if (prev > 0 && frameTimeNanos > prev) {
                        deltasMs.add((frameTimeNanos - prev) / 1_000_000.0);
                    }
                    if (SystemClock.uptimeMillis() < endUptimeMs) {
                        Choreographer.getInstance().postFrameCallback(this);
                    } else {
                        double[] arr = new double[deltasMs.size()];
                        int dropped = 0;
                        for (int i = 0; i < deltasMs.size(); i++) {
                            double v = deltasMs.get(i);
                            arr[i] = v;
                            if (v > budgetMs * 1.35) dropped++;
                        }
                        Stats stats = computeStats(arr);
                        float measuredFps = stats.avg > 0 ? (float) (1000.0 / stats.avg) : 0f;
                        done.onDone(stats, dropped, measuredFps);
                    }
                }
            };
            Choreographer.getInstance().postFrameCallback(cb);
        });
    }

    @NonNull
    private static Stats measureCanvasSubmission(int iterations) {
        Bitmap bmp = Bitmap.createBitmap(720, 480, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        double[] samples = new double[iterations];
        try {
            for (int i = 0; i < iterations; i++) {
                long t0 = System.nanoTime();
                canvas.drawColor(0xFF101820);
                paint.setColor(0xFF38BDF8);
                for (int r = 0; r < 12; r++) {
                    float left = (i * 7 + r * 30) % 500;
                    float top = (r * 35) % 400;
                    canvas.drawRect(left, top, left + 140, top + 40, paint);
                }
                long t1 = System.nanoTime();
                samples[i] = (t1 - t0) / 1_000_000.0;
            }
        } finally {
            bmp.recycle();
        }
        return computeStats(samples);
    }

    private interface InputDone {
        void onDone(@NonNull Stats inputUs);
    }

    private static void measureInputDispatchOnMain(
            @NonNull Context context,
            @NonNull Handler mainHandler,
            @NonNull InputDone done
    ) {
        mainHandler.post(() -> {
            View probe = new View(context);
            probe.layout(0, 0, 200, 200);
            probe.setOnTouchListener((v, event) -> true);
            int count = 40;
            double[] samplesUs = new double[count];
            long now = SystemClock.uptimeMillis();
            for (int i = 0; i < count; i++) {
                MotionEvent ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 50f + i, 50f + i, 0);
                long t0 = System.nanoTime();
                probe.dispatchTouchEvent(ev);
                long t1 = System.nanoTime();
                ev.recycle();
                samplesUs[i] = (t1 - t0) / 1_000.0;
            }
            done.onDone(computeStats(samplesUs));
        });
    }

    private static void measureX11Sync(@NonNull BenchmarkReport report) {
        MainActivity main = MainActivity.getFocusedOrAnyInstance();
        if (main == null) {
            report.x11SyncExecuted = false;
            report.x11SyncStatus = "Skipped: X11 MainActivity is not open";
            return;
        }
        LorieView lv = main.getLorieView();
        if (lv == null || !lv.connected() || !LorieView.isNativeLoaded()) {
            report.x11SyncExecuted = false;
            report.x11SyncStatus = !LorieView.isNativeLoaded()
                    ? "Skipped: Native libXlorie not loaded in this build"
                    : "Skipped: No active X11 server connection";
            return;
        }

        int rounds = 15;
        double[] rtts = new double[rounds];
        AtomicInteger expectedSerial = new AtomicInteger(-1);
        final CountDownLatch[] latchHolder = new CountDownLatch[1];

        lv.setSyncListener(serial -> {
            if (serial == expectedSerial.get() && latchHolder[0] != null) {
                latchHolder[0].countDown();
            }
        });

        try {
            int completed = 0;
            for (int i = 0; i < rounds; i++) {
                int serial = 9000 + i;
                expectedSerial.set(serial);
                latchHolder[0] = new CountDownLatch(1);
                long t0 = System.nanoTime();
                lv.sendSync(serial);
                boolean ok = latchHolder[0].await(1000L, TimeUnit.MILLISECONDS);
                long t1 = System.nanoTime();
                if (ok) {
                    rtts[completed++] = (t1 - t0) / 1_000_000.0;
                }
            }
            if (completed == 0) {
                report.x11SyncExecuted = false;
                report.x11SyncStatus = "Timed out waiting for X11 sync replies";
            } else {
                report.x11SyncExecuted = true;
                report.x11SyncStatus = "Completed (" + completed + "/" + rounds + " replies)";
                report.x11SyncRttMs = computeStats(Arrays.copyOf(rtts, completed));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            report.x11SyncExecuted = false;
            report.x11SyncStatus = "Interrupted";
        } finally {
            lv.setSyncListener(null);
        }
    }

    @NonNull
    public static Stats computeStats(@NonNull double[] raw) {
        if (raw.length == 0) {
            return new Stats(0, 0, 0, 0, 0, 0);
        }
        double[] sorted = raw.clone();
        Arrays.sort(sorted);
        double min = sorted[0];
        double max = sorted[sorted.length - 1];
        double sum = 0.0;
        for (double v : sorted) sum += v;
        double avg = sum / sorted.length;
        int p95Idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(sorted.length * 0.95) - 1));
        double p95 = sorted[p95Idx];
        double sq = 0.0;
        for (double v : sorted) {
            double d = v - avg;
            sq += d * d;
        }
        double stddev = Math.sqrt(sq / sorted.length);
        return new Stats(sorted.length, min, avg, p95, max, stddev);
    }
}
