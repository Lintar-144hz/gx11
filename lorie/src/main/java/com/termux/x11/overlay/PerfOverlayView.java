package com.termux.x11.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.perf.PerfSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@SuppressLint("ViewConstructor")
public final class PerfOverlayView extends LinearLayout {
    public interface DragListener {
        void onDragged(float deltaX, float deltaY);
        void onDragFinished();
        void onTapped();
    }

    public static final class Config {
        public boolean compact = true;
        public float alpha = 0.8f;
        public boolean showCpu = true;
        public boolean showRam = true;
        public boolean showFps = true;
        public boolean showTemp = true;
        public boolean showBattery = true;
    }

    private final TextView contentText;
    private DragListener dragListener;

    public PerfOverlayView(@NonNull Context context) {
        super(context);
        setOrientation(VERTICAL);
        float d = context.getResources().getDisplayMetrics().density;
        int padH = Math.round(10 * d);
        int padV = Math.round(6 * d);
        setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD8111827);
        bg.setCornerRadius(8 * d);
        bg.setStroke(Math.max(1, Math.round(d)), 0x6638BDF8);
        setBackground(bg);

        contentText = new TextView(context);
        contentText.setTextColor(Color.WHITE);
        contentText.setTypeface(Typeface.MONOSPACE);
        contentText.setTextSize(11f);
        contentText.setGravity(Gravity.START);
        contentText.setText("X11 Perf: waiting...");
        addView(contentText);

        setupTouchHandling(context);
    }

    public void setDragListener(@Nullable DragListener listener) {
        this.dragListener = listener;
    }

    public void applyConfig(@NonNull Config config) {
        setAlpha(Math.max(0.2f, Math.min(1f, config.alpha)));
        contentText.setTextSize(config.compact ? 11f : 12f);
    }

    public void update(@NonNull PerfSnapshot snap, @NonNull Config config) {
        List<String> parts = new ArrayList<>();
        if (config.showCpu) {
            float cpu = snap.systemCpuAvailable && snap.cpuTotalPercent >= 0
                    ? snap.cpuTotalPercent : snap.appCpuPercent;
            String tag = snap.systemCpuAvailable ? "CPU" : "APP";
            parts.add(String.format(Locale.US, "%s %.0f%%", tag, cpu));
        }
        if (config.showRam) {
            parts.add(String.format(Locale.US, "RAM %.0f%%", snap.ramUsedPercent));
        }
        if (config.showFps) {
            parts.add(String.format(Locale.US, "FPS %.0f", snap.renderedFps));
        }
        if (config.showTemp) {
            double t = !Double.isNaN(snap.cpuTempC) ? snap.cpuTempC : snap.batteryTempC;
            parts.add(!Double.isNaN(t) ? String.format(Locale.US, "%.0f°C", t) : "T N/A");
        }
        if (config.showBattery && snap.batteryPercent >= 0) {
            parts.add(String.format(Locale.US, "BAT %d%%", snap.batteryPercent));
        }

        if (parts.isEmpty()) {
            contentText.setText("Overlay active (no metrics selected)");
            return;
        }
        String sep = config.compact ? " | " : "\n";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts.get(i));
        }
        contentText.setText(sb.toString());
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupTouchHandling(@NonNull Context context) {
        final int touchSlopSq = (int) Math.pow(ViewConfiguration.get(context).getScaledTouchSlop(), 2);
        final float[] lastRaw = new float[2];
        final float[] downRaw = new float[2];
        final boolean[] moved = new boolean[1];

        setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastRaw[0] = downRaw[0] = e.getRawX();
                    lastRaw[1] = downRaw[1] = e.getRawY();
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dxTotal = e.getRawX() - downRaw[0];
                    float dyTotal = e.getRawY() - downRaw[1];
                    if (!moved[0] && (dxTotal * dxTotal + dyTotal * dyTotal) > touchSlopSq) {
                        moved[0] = true;
                    }
                    if (moved[0] && dragListener != null) {
                        dragListener.onDragged(e.getRawX() - lastRaw[0], e.getRawY() - lastRaw[1]);
                    }
                    lastRaw[0] = e.getRawX();
                    lastRaw[1] = e.getRawY();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (dragListener != null) {
                        if (moved[0]) {
                            dragListener.onDragFinished();
                        } else {
                            dragListener.onTapped();
                        }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (moved[0] && dragListener != null) {
                        dragListener.onDragFinished();
                    }
                    return true;
            }
            return false;
        });
    }
}
