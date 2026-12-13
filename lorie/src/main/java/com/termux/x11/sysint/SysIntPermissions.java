package com.termux.x11.sysint;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import org.json.JSONException;
import org.json.JSONObject;

public final class SysIntPermissions {
    private SysIntPermissions() {}

    public static boolean isGranted(@NonNull Context context, @NonNull String permission) {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasWifiSsidPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
                    || isGranted(context, Manifest.permission.NEARBY_WIFI_DEVICES);
        }
        return isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    public static boolean hasBluetoothConnectPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return isGranted(context, Manifest.permission.BLUETOOTH_CONNECT);
        }
        return isGranted(context, Manifest.permission.BLUETOOTH);
    }

    public static boolean hasPhoneStatePermission(@NonNull Context context) {
        return isGranted(context, Manifest.permission.READ_PHONE_STATE);
    }

    public static boolean hasPostNotificationsPermission(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return isGranted(context, Manifest.permission.POST_NOTIFICATIONS);
        }
        return true;
    }

    public static boolean canWriteSystemSettings(@NonNull Context context) {
        return Settings.System.canWrite(context);
    }

    public static boolean hasCameraPermission(@NonNull Context context) {
        return isGranted(context, Manifest.permission.CAMERA);
    }

    public static boolean hasRecordAudioPermission(@NonNull Context context) {
        return isGranted(context, Manifest.permission.RECORD_AUDIO);
    }

    public static boolean canDrawOverlays(@NonNull Context context) {
        return Settings.canDrawOverlays(context);
    }

    @NonNull
    public static JSONObject toJson(@NonNull Context context) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("accessWifiState", isGranted(context, Manifest.permission.ACCESS_WIFI_STATE));
            obj.put("accessNetworkState", isGranted(context, Manifest.permission.ACCESS_NETWORK_STATE));
            obj.put("wifiSsidAccess", hasWifiSsidPermission(context));
            obj.put("accessFineLocation", isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                obj.put("nearbyWifiDevices", isGranted(context, Manifest.permission.NEARBY_WIFI_DEVICES));
            }
            obj.put("bluetoothConnect", hasBluetoothConnectPermission(context));
            obj.put("readPhoneState", hasPhoneStatePermission(context));
            obj.put("postNotifications", hasPostNotificationsPermission(context));
            obj.put("writeSettings", canWriteSystemSettings(context));
            obj.put("camera", hasCameraPermission(context));
            obj.put("recordAudio", hasRecordAudioPermission(context));
            obj.put("systemAlertWindow", canDrawOverlays(context));
        } catch (JSONException ignored) {}
        return obj;
    }
}
