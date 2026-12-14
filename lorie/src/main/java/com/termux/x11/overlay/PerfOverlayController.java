package com.termux.x11.overlay;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.math.MathUtils;

import com.termux.x11.LorieApp;
import com.termux.x11.Prefs;
import com.termux.x11.perf.PerfMonitorEngine;
import com.termux.x11.perf.PerfSnapshot;
import com.termux.x11.perf.ui.PerformanceDashboardActivity;

public final class PerfOverlayController implements PerfMonitorEngine.Listener {
    private static final String PREF_POS_X = "perfOverlayPosX";
    private static final String PREF_POS_Y = "perfOverlayPosY";

    private final Activity activity;
    private final ViewGroup hostContainer;
    private final PerfMonitorEngine engine;
    private final Prefs prefs;

    private PerfOverlayView overlayView;
    private WindowManager windowManager;
    private WindowManager.LayoutParams windowParams;
    private boolean attachedToWindowManager;
    private boolean activeLifecycle;

    public PerfOverlayController(
            @NonNull Activity activity,
            @NonNull ViewGroup hostContainer,
            @NonNull PerfMonitorEngine engine,
            @NonNull Prefs prefs
    ) {
        this.activity = activity;
        this.hostContainer = hostContainer;
        this.engine = engine;
        this.prefs = prefs;
    }

    public void onActivityResumed() {
        activeLifecycle = true;
        syncWithPreferences();
    }

    public void onActivityPaused() {
        activeLifecycle = false;
        detach();
    }

    public void onPictureInPictureChanged(boolean inPip) {
        if (overlayView != null) {
            overlayView.setVisibility(inPip ? android.view.View.GONE : android.view.View.VISIBLE);
        }
    }

    public void syncWithPreferences() {
        boolean enabled = prefs.perfOverlayEnabled.get();
        if (!activeLifecycle || !enabled) {
            detach();
            return;
        }

        PerfOverlayView.Config cfg = readConfig(prefs);
        boolean wantSystemWindow = prefs.perfOverlaySystemWindow.get()
                && Settings.canDrawOverlays(activity);

        if (overlayView != null && attachedToWindowManager != wantSystemWindow) {
            detach();
        }

        if (overlayView == null) {
            overlayView = new PerfOverlayView(activity);
            attachView(wantSystemWindow);
        }

        overlayView.applyConfig(cfg);
        engine.addListener(this);
        PerfSnapshot latest = engine.getLatestSnapshot();
        if (latest != null) {
            overlayView.update(latest, cfg);
        }
    }

    public void detach() {
        engine.removeListener(this);
        if (overlayView != null) {
            if (attachedToWindowManager && windowManager != null) {
                try {
                    windowManager.removeViewImmediate(overlayView);
                } catch (RuntimeException ignored) {}
            } else {
                hostContainer.removeView(overlayView);
            }
            overlayView = null;
        }
        attachedToWindowManager = false;
        windowParams = null;
    }

    private void attachView(boolean useWindowManager) {
        SharedPreferences sp = prefs.get();
        float defaultOffset = 24f * activity.getResources().getDisplayMetrics().density;
        float savedX = sp != null ? sp.getFloat(PREF_POS_X, defaultOffset) : defaultOffset;
        float savedY = sp != null ? sp.getFloat(PREF_POS_Y, defaultOffset) : defaultOffset;

        if (useWindowManager) {
            windowManager = (WindowManager) activity.getSystemService(Context.WINDOW_SERVICE);
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            windowParams = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            windowParams.gravity = Gravity.TOP | Gravity.START;
            windowParams.x = Math.round(savedX);
            windowParams.y = Math.round(savedY);

            overlayView.setDragListener(new PerfOverlayView.DragListener() {
                @Override
                public void onDragged(float deltaX, float deltaY) {
                    if (windowManager == null || windowParams == null || overlayView == null) return;
                    windowParams.x = Math.max(0, windowParams.x + Math.round(deltaX));
                    windowParams.y = Math.max(0, windowParams.y + Math.round(deltaY));
                    try {
                        windowManager.updateViewLayout(overlayView, windowParams);
                    } catch (IllegalArgumentException ignored) {}
                }

                @Override
                public void onDragFinished() {
                    if (windowParams != null) {
                        savePosition(windowParams.x, windowParams.y);
                    }
                }

                @Override
                public void onTapped() {
                    try {
                        PerformanceDashboardActivity.launch(activity);
                    } catch (RuntimeException ignored) {}
                }
            });

            try {
                if (windowManager != null) {
                    if (overlayView.getParent() instanceof ViewGroup) {
                        ((ViewGroup) overlayView.getParent()).removeView(overlayView);
                    }
                    windowManager.addView(overlayView, windowParams);
                    attachedToWindowManager = true;
                    return;
                }
            } catch (Exception ignored) {
                attachedToWindowManager = false;
            }
        }

        // In-App HUD overlay inside MainActivity (zero special permissions required)
        if (overlayView.getParent() instanceof ViewGroup) {
            ((ViewGroup) overlayView.getParent()).removeView(overlayView);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START
        );
        hostContainer.addView(overlayView, lp);
        overlayView.setX(savedX);
        overlayView.setY(savedY);
        attachedToWindowManager = false;

        overlayView.setDragListener(new PerfOverlayView.DragListener() {
            @Override
            public void onDragged(float deltaX, float deltaY) {
                if (overlayView == null) return;
                float maxX = Math.max(0f, hostContainer.getWidth() - overlayView.getWidth());
                float maxY = Math.max(0f, hostContainer.getHeight() - overlayView.getHeight());
                overlayView.setX(MathUtils.clamp(overlayView.getX() + deltaX, 0f, maxX));
                overlayView.setY(MathUtils.clamp(overlayView.getY() + deltaY, 0f, maxY));
            }

            @Override
            public void onDragFinished() {
                if (overlayView != null) {
                    savePosition(overlayView.getX(), overlayView.getY());
                }
            }

            @Override
            public void onTapped() {
                try {
                    PerformanceDashboardActivity.launch(activity);
                } catch (RuntimeException ignored) {}
            }
        });
    }

    private void savePosition(float x, float y) {
        SharedPreferences sp = prefs.get();
        if (sp != null) {
            sp.edit().putFloat(PREF_POS_X, x).putFloat(PREF_POS_Y, y).apply();
        }
    }

    @Override
    public void onPerfSnapshot(@NonNull PerfSnapshot snapshot) {
        if (overlayView != null && !activity.isFinishing() && !activity.isDestroyed()) {
            overlayView.update(snapshot, readConfig(prefs));
        }
    }

    @NonNull
    public static PerfOverlayView.Config readConfig(@NonNull Prefs prefs) {
        PerfOverlayView.Config cfg = new PerfOverlayView.Config();
        cfg.compact = prefs.perfOverlayCompact.get();
        cfg.alpha = MathUtils.clamp(prefs.perfOverlayAlpha.get() / 100f, 0.2f, 1.0f);
        cfg.showCpu = prefs.perfOverlayShowCpu.get();
        cfg.showRam = prefs.perfOverlayShowRam.get();
        cfg.showFps = prefs.perfOverlayShowFps.get();
        cfg.showTemp = prefs.perfOverlayShowTemp.get();
        cfg.showBattery = prefs.perfOverlayShowBattery.get();
        return cfg;
    }

    @Nullable
    public static Intent createOverlayPermissionIntent(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName()));
        }
        return null;
    }
}
