package com.termux.x11.sysint.providers;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Set;

public final class BluetoothProvider {
    private final Context context;

    public BluetoothProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @SuppressLint("MissingPermission")
    @NonNull
    public SysIntResult getStatus() {
        PackageManager pm = context.getPackageManager();
        if (pm != null && !pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Bluetooth hardware is not supported on this device");
        }

        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "BluetoothAdapter unavailable");
        }

        JSONObject data = new JSONObject();
        boolean hasConnectPerm = SysIntPermissions.hasBluetoothConnectPermission(context);
        try {
            data.put("supported", true);
            data.put("bleSupported", pm != null && pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE));
            data.put("bluetoothConnectGranted", hasConnectPerm);
            data.put("enabled", adapter.isEnabled());
            data.put("state", adapterStateToString(adapter.getState()));

            if (!hasConnectPerm) {
                String missingPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? Manifest.permission.BLUETOOTH_CONNECT
                        : Manifest.permission.BLUETOOTH;
                return SysIntResult.permissionRequired(
                        missingPerm,
                        "Bluetooth connect permission is required to read adapter name, profiles, and bonded devices",
                        data
                );
            }

            data.put("name", adapter.getName());
            data.put("scanMode", scanModeToString(adapter.getScanMode()));

            JSONObject profiles = new JSONObject();
            profiles.put("a2dp", profileStateToString(adapter.getProfileConnectionState(BluetoothProfile.A2DP)));
            profiles.put("headset", profileStateToString(adapter.getProfileConnectionState(BluetoothProfile.HEADSET)));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                profiles.put("hidDevice", profileStateToString(adapter.getProfileConnectionState(BluetoothProfile.HID_DEVICE)));
            }
            data.put("profiles", profiles);

            JSONArray bonded = new JSONArray();
            Set<BluetoothDevice> devices = adapter.getBondedDevices();
            if (devices != null) {
                for (BluetoothDevice device : devices) {
                    JSONObject devObj = new JSONObject();
                    devObj.put("name", device.getName());
                    devObj.put("address", device.getAddress());
                    devObj.put("type", deviceTypeToString(device.getType()));
                    devObj.put("bondState", bondStateToString(device.getBondState()));
                    if (device.getBluetoothClass() != null) {
                        devObj.put("majorDeviceClass", device.getBluetoothClass().getMajorDeviceClass());
                    }
                    bonded.put(devObj);
                }
            }
            data.put("bondedDevices", bonded);
            data.put("bondedCount", bonded.length());
        } catch (SecurityException se) {
            String missingPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? Manifest.permission.BLUETOOTH_CONNECT
                    : Manifest.permission.BLUETOOTH;
            return SysIntResult.permissionRequired(
                    missingPerm,
                    "Bluetooth access denied by OS: " + se.getMessage(),
                    data
            );
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult openBluetoothSettings() {
        Intent intent = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            JSONObject data = new JSONObject();
            try {
                data.put("launchedAction", intent.getAction());
            } catch (JSONException ignored) {}
            return SysIntResult.ok(data, "Opened Android Bluetooth settings");
        } catch (Exception e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Failed to open Bluetooth settings: " + e.getMessage());
        }
    }

    @NonNull
    private static String adapterStateToString(int state) {
        switch (state) {
            case BluetoothAdapter.STATE_OFF: return "off";
            case BluetoothAdapter.STATE_TURNING_ON: return "turning_on";
            case BluetoothAdapter.STATE_ON: return "on";
            case BluetoothAdapter.STATE_TURNING_OFF: return "turning_off";
            default: return "unknown";
        }
    }

    @NonNull
    private static String scanModeToString(int mode) {
        switch (mode) {
            case BluetoothAdapter.SCAN_MODE_NONE: return "none";
            case BluetoothAdapter.SCAN_MODE_CONNECTABLE: return "connectable";
            case BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE: return "connectable_discoverable";
            default: return "unknown";
        }
    }

    @NonNull
    private static String profileStateToString(int state) {
        switch (state) {
            case BluetoothProfile.STATE_CONNECTED: return "connected";
            case BluetoothProfile.STATE_CONNECTING: return "connecting";
            case BluetoothProfile.STATE_DISCONNECTED: return "disconnected";
            case BluetoothProfile.STATE_DISCONNECTING: return "disconnecting";
            default: return "unknown";
        }
    }

    @NonNull
    private static String deviceTypeToString(int type) {
        switch (type) {
            case BluetoothDevice.DEVICE_TYPE_CLASSIC: return "classic";
            case BluetoothDevice.DEVICE_TYPE_LE: return "le";
            case BluetoothDevice.DEVICE_TYPE_DUAL: return "dual";
            default: return "unknown";
        }
    }

    @NonNull
    private static String bondStateToString(int bondState) {
        switch (bondState) {
            case BluetoothDevice.BOND_BONDED: return "bonded";
            case BluetoothDevice.BOND_BONDING: return "bonding";
            case BluetoothDevice.BOND_NONE: return "none";
            default: return "unknown";
        }
    }
}
