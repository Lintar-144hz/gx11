package com.termux.x11.sysint.providers;

import android.app.Activity;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

public final class DisplayInfoProvider {
    private final Context context;
    private volatile WeakReference<Activity> activityRef = new WeakReference<>(null);

    public DisplayInfoProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    public void setActiveActivity(@Nullable Activity activity) {
        this.activityRef = new WeakReference<>(activity);
    }

    @NonNull
    public SysIntResult getStatus() {
        DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "DisplayManager unavailable");
        }

        Display[] displays = dm.getDisplays();
        if (displays == null || displays.length == 0) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "No active displays reported");
        }

        Display primary = dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (primary == null) {
            primary = displays[0];
        }

        JSONObject data = new JSONObject();
        try {
            data.put("displayCount", displays.length);
            data.put("primary", buildDisplayJson(primary));

            JSONArray all = new JSONArray();
            for (Display d : displays) {
                if (d != null) {
                    all.put(buildDisplayJson(d));
                }
            }
            data.put("displays", all);

            Activity act = activityRef.get();
            if (act != null && !act.isFinishing() && !act.isDestroyed()) {
                try {
                    data.put("window", buildWindowMetricsJson(act));
                } catch (RuntimeException ignored) {}
            }
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    @SuppressWarnings("deprecation")
    private JSONObject buildDisplayJson(@NonNull Display display) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("displayId", display.getDisplayId());
        obj.put("name", display.getName());
        obj.put("state", displayStateToString(display.getState()));

        DisplayMetrics realMetrics = new DisplayMetrics();
        display.getRealMetrics(realMetrics);
        obj.put("widthPx", realMetrics.widthPixels);
        obj.put("heightPx", realMetrics.heightPixels);
        obj.put("density", realMetrics.density);
        obj.put("densityDpi", realMetrics.densityDpi);
        obj.put("scaledDensity", realMetrics.scaledDensity);
        obj.put("xdpi", realMetrics.xdpi);
        obj.put("ydpi", realMetrics.ydpi);

        int rotation = display.getRotation();
        obj.put("rotationIndex", rotation);
        obj.put("rotationDegrees", rotationToDegrees(rotation));
        obj.put("refreshRateHz", display.getRefreshRate());

        Display.Mode currentMode = display.getMode();
        if (currentMode != null) {
            JSONObject modeObj = new JSONObject();
            modeObj.put("modeId", currentMode.getModeId());
            modeObj.put("physicalWidth", currentMode.getPhysicalWidth());
            modeObj.put("physicalHeight", currentMode.getPhysicalHeight());
            modeObj.put("refreshRateHz", currentMode.getRefreshRate());
            obj.put("activeMode", modeObj);
        }

        Display.Mode[] supportedModes = display.getSupportedModes();
        if (supportedModes != null) {
            JSONArray modesArr = new JSONArray();
            for (Display.Mode m : supportedModes) {
                JSONObject mObj = new JSONObject();
                mObj.put("modeId", m.getModeId());
                mObj.put("physicalWidth", m.getPhysicalWidth());
                mObj.put("physicalHeight", m.getPhysicalHeight());
                mObj.put("refreshRateHz", m.getRefreshRate());
                modesArr.put(mObj);
            }
            obj.put("supportedModes", modesArr);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            obj.put("isHdr", display.isHdr());
            obj.put("isWideColorGamut", display.isWideColorGamut());
        }

        Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();
        if (hdrCaps != null) {
            JSONObject hdr = new JSONObject();
            hdr.put("desiredMaxLuminanceNits", hdrCaps.getDesiredMaxLuminance());
            hdr.put("desiredMinLuminanceNits", hdrCaps.getDesiredMinLuminance());
            hdr.put("desiredMaxAverageLuminanceNits", hdrCaps.getDesiredMaxAverageLuminance());
            int[] types = hdrCaps.getSupportedHdrTypes();
            JSONArray typeArr = new JSONArray();
            if (types != null) {
                for (int t : types) {
                    typeArr.put(hdrTypeToString(t));
                }
            }
            hdr.put("supportedTypes", typeArr);
            obj.put("hdrCapabilities", hdr);
        }

        try {
            int rawBrightness = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            int mode = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, -1);
            obj.put("systemBrightnessRaw", rawBrightness);
            obj.put("systemBrightnessPercent", Math.round((Math.max(0, Math.min(255, rawBrightness)) * 100f) / 255f));
            obj.put("brightnessMode", mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC ? "auto"
                    : mode == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL ? "manual" : "unknown");
        } catch (Settings.SettingNotFoundException | RuntimeException ignored) {
            obj.put("brightnessAvailable", false);
        }

        return obj;
    }

    @NonNull
    @SuppressWarnings("deprecation")
    private JSONObject buildWindowMetricsJson(@NonNull Activity activity) throws JSONException {
        JSONObject win = new JSONObject();
        WindowManager wm = activity.getWindowManager();
        if (wm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowMetrics current = wm.getCurrentWindowMetrics();
                win.put("widthPx", current.getBounds().width());
                win.put("heightPx", current.getBounds().height());
                WindowInsets insets = current.getWindowInsets();
                android.graphics.Insets sys = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars());
                win.put("systemBarInsetsLeft", sys.left);
                win.put("systemBarInsetsTop", sys.top);
                win.put("systemBarInsetsRight", sys.right);
                win.put("systemBarInsetsBottom", sys.bottom);
                win.put("hasDisplayCutout", insets.getDisplayCutout() != null);
            } else {
                DisplayMetrics dm = new DisplayMetrics();
                Display defaultDisplay = wm.getDefaultDisplay();
                if (defaultDisplay != null) {
                    defaultDisplay.getMetrics(dm);
                    win.put("widthPx", dm.widthPixels);
                    win.put("heightPx", dm.heightPixels);
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            win.put("isInMultiWindowMode", activity.isInMultiWindowMode());
            win.put("isInPictureInPictureMode", activity.isInPictureInPictureMode());
        }
        return win;
    }

    public static int rotationToDegrees(int rotation) {
        switch (rotation) {
            case Surface.ROTATION_90: return 90;
            case Surface.ROTATION_180: return 180;
            case Surface.ROTATION_270: return 270;
            case Surface.ROTATION_0:
            default: return 0;
        }
    }

    @NonNull
    private static String displayStateToString(int state) {
        switch (state) {
            case Display.STATE_OFF: return "off";
            case Display.STATE_ON: return "on";
            case Display.STATE_DOZE: return "doze";
            case Display.STATE_DOZE_SUSPEND: return "doze_suspend";
            case Display.STATE_VR: return "vr";
            case Display.STATE_ON_SUSPEND: return "on_suspend";
            default: return "unknown";
        }
    }

    @NonNull
    private static String hdrTypeToString(int type) {
        switch (type) {
            case Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION: return "dolby_vision";
            case Display.HdrCapabilities.HDR_TYPE_HDR10: return "hdr10";
            case Display.HdrCapabilities.HDR_TYPE_HLG: return "hlg";
            case Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS: return "hdr10_plus";
            default: return "type_" + type;
        }
    }
}
