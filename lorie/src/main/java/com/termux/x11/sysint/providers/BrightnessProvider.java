package com.termux.x11.sysint.providers;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class BrightnessProvider {
    private final Context context;
    private volatile WeakReference<Activity> activeActivityRef = new WeakReference<>(null);

    public BrightnessProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    public void setActiveActivity(@Nullable Activity activity) {
        this.activeActivityRef = new WeakReference<>(activity);
    }

    @NonNull
    public SysIntResult getStatus() {
        JSONObject data = new JSONObject();
        try {
            boolean canWrite = SysIntPermissions.canWriteSystemSettings(context);
            data.put("canWriteSystemSettings", canWrite);

            int rawBrightness = -1;
            int mode = -1;
            try {
                rawBrightness = Settings.System.getInt(
                        context.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS,
                        -1
                );
                mode = Settings.System.getInt(
                        context.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE,
                        -1
                );
            } catch (RuntimeException ignored) {}

            if (rawBrightness >= 0) {
                int clamped = Math.max(0, Math.min(255, rawBrightness));
                data.put("systemBrightness255", clamped);
                data.put("systemBrightnessPercent", Math.round((clamped * 100f) / 255f));
            } else {
                data.put("systemBrightness255", JSONObject.NULL);
                data.put("systemBrightnessPercent", JSONObject.NULL);
            }
            data.put("mode", modeToString(mode));

            Activity activity = activeActivityRef.get();
            if (activity != null && !activity.isFinishing() && activity.getWindow() != null) {
                float winBrightness = activity.getWindow().getAttributes().screenBrightness;
                data.put("windowAttached", true);
                if (winBrightness >= 0f) {
                    data.put("windowBrightnessPercent", Math.round(winBrightness * 100f));
                } else {
                    data.put("windowBrightnessPercent", JSONObject.NULL);
                }
            } else {
                data.put("windowAttached", false);
                data.put("windowBrightnessPercent", JSONObject.NULL);
            }
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult setBrightness(
            @Nullable Integer percent,
            @Nullable Integer value255,
            @Nullable String mode,
            @Nullable String scope
    ) {
        int target255 = -1;
        if (value255 != null) {
            if (value255 < 0 || value255 > 255) {
                return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "value255 must be between 0 and 255");
            }
            target255 = value255;
        } else if (percent != null) {
            if (percent < 0 || percent > 100) {
                return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "percent must be between 0 and 100");
            }
            target255 = Math.round((percent * 255f) / 100f);
        }

        if (target255 == -1 && mode == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Provide percent (0..100), value255 (0..255), or mode (manual|automatic)");
        }

        String requestedScope = scope == null || scope.isEmpty() ? "auto" : scope.toLowerCase();
        boolean canWrite = SysIntPermissions.canWriteSystemSettings(context);

        if ("system".equals(requestedScope) || ("auto".equals(requestedScope) && canWrite)) {
            if (!canWrite) {
                return SysIntResult.permissionRequired(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        "WRITE_SETTINGS permission is required to modify system screen brightness",
                        getStatus().data
                );
            }
            try {
                if (mode != null) {
                    int modeInt;
                    if ("manual".equalsIgnoreCase(mode)) {
                        modeInt = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL;
                    } else if ("automatic".equalsIgnoreCase(mode) || "auto".equalsIgnoreCase(mode)) {
                        modeInt = Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
                    } else {
                        return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Unsupported brightness mode: " + mode);
                    }
                    Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, modeInt);
                }
                if (target255 >= 0) {
                    // Ensure manual mode if setting an explicit brightness level without specifying automatic
                    if (mode == null) {
                        Settings.System.putInt(
                                context.getContentResolver(),
                                Settings.System.SCREEN_BRIGHTNESS_MODE,
                                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        );
                    }
                    Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, target255);
                }
                JSONObject updated = getStatus().data;
                try {
                    updated.put("appliedScope", "system");
                } catch (JSONException ignored) {}
                return SysIntResult.ok(updated, "Updated system screen brightness");
            } catch (SecurityException se) {
                return SysIntResult.permissionRequired(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        "System brightness write denied: " + se.getMessage(),
                        getStatus().data
                );
            }
        }

        if ("window".equals(requestedScope) || "auto".equals(requestedScope)) {
            if (target255 < 0) {
                return SysIntResult.permissionRequired(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        "Changing brightness mode requires WRITE_SETTINGS permission",
                        getStatus().data
                );
            }
            Activity activity = activeActivityRef.get();
            if (activity == null || activity.isFinishing()) {
                return SysIntResult.permissionRequired(
                        Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        "WRITE_SETTINGS is not granted and no active Termux:X11 window is attached for window-level brightness",
                        getStatus().data
                );
            }
            float normalized = Math.max(0.01f, Math.min(1.0f, target255 / 255.0f));
            boolean applied = applyWindowBrightness(activity, normalized);
            if (!applied) {
                return SysIntResult.error(SysIntStatus.ERROR, "Failed to update active window brightness");
            }
            JSONObject updated = getStatus().data;
            try {
                updated.put("appliedScope", "window");
            } catch (JSONException ignored) {}
            return SysIntResult.ok(updated, "Updated Termux:X11 window brightness (WRITE_SETTINGS not granted)");
        }

        return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Unknown scope: " + scope + " (expected auto, system, or window)");
    }

    @NonNull
    public SysIntResult openWriteSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS);
        intent.setData(Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            JSONObject data = new JSONObject();
            try {
                data.put("launchedAction", intent.getAction());
            } catch (JSONException ignored) {}
            return SysIntResult.ok(data, "Opened Android Modify System Settings screen");
        } catch (Exception e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Failed to open Write Settings screen: " + e.getMessage());
        }
    }

    private boolean applyWindowBrightness(@NonNull Activity activity, float brightness) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Window window = activity.getWindow();
            if (window == null) return false;
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.screenBrightness = brightness;
            window.setAttributes(lp);
            return true;
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Boolean> ok = new AtomicReference<>(false);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Window window = activity.getWindow();
                if (window != null) {
                    WindowManager.LayoutParams lp = window.getAttributes();
                    lp.screenBrightness = brightness;
                    window.setAttributes(lp);
                    ok.set(true);
                }
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return Boolean.TRUE.equals(ok.get());
    }

    @NonNull
    private static String modeToString(int mode) {
        switch (mode) {
            case Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL: return "manual";
            case Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC: return "automatic";
            default: return "unknown";
        }
    }
}
