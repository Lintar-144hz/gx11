package com.termux.x11.sysint.providers;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONException;
import org.json.JSONObject;

public final class BatteryProvider {
    private final Context context;

    public BatteryProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getStatus() {
        Intent batteryIntent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        BatteryManager bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);

        if (batteryIntent == null && bm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Battery information unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            int level = batteryIntent != null ? batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
            int scale = batteryIntent != null ? batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
            int pct = -1;
            if (level >= 0 && scale > 0) {
                pct = Math.round((level * 100f) / scale);
            } else if (bm != null) {
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (cap != Integer.MIN_VALUE && cap >= 0) {
                    pct = cap;
                }
            }

            int status = batteryIntent != null
                    ? batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
                    : BatteryManager.BATTERY_STATUS_UNKNOWN;
            int plugged = batteryIntent != null
                    ? batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    : 0;
            int health = batteryIntent != null
                    ? batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
                    : BatteryManager.BATTERY_HEALTH_UNKNOWN;
            int tempTenths = batteryIntent != null
                    ? batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE)
                    : Integer.MIN_VALUE;
            int voltageMv = batteryIntent != null
                    ? batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                    : -1;
            String technology = batteryIntent != null
                    ? batteryIntent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
                    : null;
            boolean present = batteryIntent == null || batteryIntent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true);

            data.put("present", present);
            data.put("percentage", pct);
            data.put("level", level);
            data.put("scale", scale);
            data.put("status", statusToString(status));
            data.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);
            data.put("plugged", pluggedToString(plugged));
            data.put("health", healthToString(health));
            if (tempTenths != Integer.MIN_VALUE) {
                data.put("temperatureCelsius", tempTenths / 10.0);
            }
            if (voltageMv >= 0) {
                data.put("voltageMv", voltageMv);
            }
            if (technology != null && !technology.isEmpty()) {
                data.put("technology", technology);
            }

            if (bm != null) {
                int chargeCounter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                if (chargeCounter != Integer.MIN_VALUE && chargeCounter != 0) {
                    data.put("chargeCounterUah", chargeCounter);
                }
                int currentNow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (currentNow != Integer.MIN_VALUE) {
                    data.put("currentNowUa", currentNow);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    long timeRemainingMs = bm.computeChargeTimeRemaining();
                    if (timeRemainingMs >= 0) {
                        data.put("chargeTimeRemainingMs", timeRemainingMs);
                    }
                }
            }

            if (pm != null) {
                data.put("powerSaveMode", pm.isPowerSaveMode());
                data.put("isDeviceIdleMode", pm.isDeviceIdleMode());
            }
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    private static String statusToString(int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "charging";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "discharging";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "not_charging";
            case BatteryManager.BATTERY_STATUS_FULL: return "full";
            default: return "unknown";
        }
    }

    @NonNull
    private static String pluggedToString(int plugged) {
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_AC: return "ac";
            case BatteryManager.BATTERY_PLUGGED_USB: return "usb";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "wireless";
            case BatteryManager.BATTERY_PLUGGED_DOCK: return "dock";
            default: return "none";
        }
    }

    @NonNull
    private static String healthToString(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "good";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "over_voltage";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "failure";
            case BatteryManager.BATTERY_HEALTH_COLD: return "cold";
            default: return "unknown";
        }
    }
}
