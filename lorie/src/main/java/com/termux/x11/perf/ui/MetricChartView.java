package com.termux.x11.perf.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.termux.x11.R;

public final class MetricChartView extends View {
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secondaryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final Path secondaryPath = new Path();

    private float[] primarySeries = new float[0];
    private float[] secondarySeries = new float[0];
    private float fixedMax = -1f;
    private String unitSuffix = "";

    public MetricChartView(@NonNull Context context) {
        this(context, null);
    }

    public MetricChartView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public MetricChartView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = context.getResources().getDisplayMetrics().density;

        int primaryColor = ContextCompat.getColor(context, R.color.perf_accent_primary);
        int secondaryColor = ContextCompat.getColor(context, R.color.perf_accent_secondary);
        int gridColor = ContextCompat.getColor(context, R.color.perf_chart_grid);
        int textColor = ContextCompat.getColor(context, R.color.perf_text_secondary);

        gridPaint.setColor(gridColor);
        gridPaint.setStrokeWidth(1f * density);

        linePaint.setColor(primaryColor);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(2f * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setColor((primaryColor & 0x00FFFFFF) | 0x26000000);
        fillPaint.setStyle(Paint.Style.FILL);

        secondaryPaint.setColor(secondaryColor);
        secondaryPaint.setStyle(Paint.Style.STROKE);
        secondaryPaint.setStrokeWidth(1.6f * density);
        secondaryPaint.setStrokeCap(Paint.Cap.ROUND);

        labelPaint.setColor(textColor);
        labelPaint.setTextSize(10f * density);
    }

    public void setFixedMax(float fixedMax) {
        this.fixedMax = fixedMax;
        invalidate();
    }

    public void setUnitSuffix(@NonNull String unitSuffix) {
        this.unitSuffix = unitSuffix;
        invalidate();
    }

    public void setAccentColor(int color) {
        linePaint.setColor(color);
        fillPaint.setColor((color & 0x00FFFFFF) | 0x26000000);
        invalidate();
    }

    public void setSeries(@Nullable float[] primary, @Nullable float[] secondary) {
        this.primarySeries = primary != null ? primary : new float[0];
        this.secondarySeries = secondary != null ? secondary : new float[0];
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padLeft = getPaddingLeft() + 4f;
        float padTop = getPaddingTop() + 14f;
        float padRight = getPaddingRight() + 4f;
        float padBottom = getPaddingBottom() + 6f;
        float plotW = Math.max(1f, w - padLeft - padRight);
        float plotH = Math.max(1f, h - padTop - padBottom);

        for (int i = 0; i <= 2; i++) {
            float y = padTop + (plotH * i) / 2f;
            canvas.drawLine(padLeft, y, padLeft + plotW, y, gridPaint);
        }

        float maxVal = fixedMax > 0 ? fixedMax : computeMax(primarySeries, secondarySeries);
        if (maxVal <= 0f) maxVal = 1f;

        String maxLabel = (maxVal >= 100f ? String.valueOf(Math.round(maxVal)) : String.format(java.util.Locale.US, "%.1f", maxVal)) + unitSuffix;
        canvas.drawText(maxLabel, padLeft + 2f, padTop - 3f, labelPaint);

        if (primarySeries.length >= 2) {
            buildPaths(primarySeries, padLeft, padTop, plotW, plotH, maxVal, linePath, fillPath);
            canvas.drawPath(fillPath, fillPaint);
            canvas.drawPath(linePath, linePaint);
        }
        if (secondarySeries.length >= 2) {
            buildPaths(secondarySeries, padLeft, padTop, plotW, plotH, maxVal, secondaryPath, null);
            canvas.drawPath(secondaryPath, secondaryPaint);
        }
    }

    private static float computeMax(float[] a, float[] b) {
        float m = 0f;
        for (float v : a) if (v > m) m = v;
        for (float v : b) if (v > m) m = v;
        return m > 0f ? m * 1.15f : 10f;
    }

    private static void buildPaths(float[] values, float left, float top, float w, float h,
                                   float maxVal, Path lineOut, @Nullable Path fillOut) {
        lineOut.reset();
        if (fillOut != null) fillOut.reset();
        int n = values.length;
        float stepX = w / Math.max(1, n - 1);
        for (int i = 0; i < n; i++) {
            float x = left + i * stepX;
            float norm = Math.max(0f, Math.min(1f, values[i] / maxVal));
            float y = top + h * (1f - norm);
            if (i == 0) {
                lineOut.moveTo(x, y);
                if (fillOut != null) {
                    fillOut.moveTo(x, top + h);
                    fillOut.lineTo(x, y);
                }
            } else {
                lineOut.lineTo(x, y);
                if (fillOut != null) {
                    fillOut.lineTo(x, y);
                }
            }
        }
        if (fillOut != null) {
            fillOut.lineTo(left + (n - 1) * stepX, top + h);
            fillOut.close();
        }
    }
}
