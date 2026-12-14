package com.termux.x11.sysint.providers;

import android.Manifest;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;

import org.json.JSONException;
import org.json.JSONObject;

public final class ConnectivitySummaryProvider {
    private final Context context;

    public ConnectivitySummaryProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getStatus(
            @NonNull WifiProvider wifiProvider,
            @NonNull BluetoothProvider bluetoothProvider,
            @NonNull MobileNetworkProvider mobileProvider
    ) {
        if (!SysIntPermissions.isGranted(context, Manifest.permission.ACCESS_NETWORK_STATE)) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.ACCESS_NETWORK_STATE,
                    "ACCESS_NETWORK_STATE permission required",
                    null
            );
        }

        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        JSONObject data = new JSONObject();
        try {
            String activeType = "none";
            boolean connected = false;
            boolean validated = false;
            boolean metered = false;
            int upKbps = -1;
            int downKbps = -1;

            if (cm != null) {
                try {
                    Network active = cm.getActiveNetwork();
                    if (active != null) {
                        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                        if (caps != null) {
                            connected = true;
                            activeType = classifyTransport(caps);
                            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                            metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                            upKbps = caps.getLinkUpstreamBandwidthKbps();
                            downKbps = caps.getLinkDownstreamBandwidthKbps();
                        }
                    }
                } catch (RuntimeException ignored) {}
            }

            data.put("connected", connected);
            data.put("connectionType", activeType);
            data.put("validated", validated);
            data.put("metered", metered);
            if (upKbps >= 0) data.put("upstreamBandwidthKbps", upKbps);
            if (downKbps >= 0) data.put("downstreamBandwidthKbps", downKbps);

            data.put("wifi", wifiProvider.getStatus().toJson());
            data.put("bluetooth", bluetoothProvider.getStatus().toJson());
            data.put("mobile", mobileProvider.getStatus().toJson());
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public static String classifyTransport(@NonNull NetworkCapabilities caps) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ethernet";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cellular";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "vpn";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) return "bluetooth";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && caps.hasTransport(NetworkCapabilities.TRANSPORT_USB)) {
            return "usb";
        }
        return "other";
    }
}
