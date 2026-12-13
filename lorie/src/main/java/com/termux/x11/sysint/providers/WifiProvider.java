package com.termux.x11.sysint.providers;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;

public final class WifiProvider {
    private final Context context;

    public WifiProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getStatus() {
        PackageManager pm = context.getPackageManager();
        if (pm != null && !pm.hasSystemFeature(PackageManager.FEATURE_WIFI)) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Wi-Fi hardware is not supported on this device");
        }

        if (!SysIntPermissions.isGranted(context, Manifest.permission.ACCESS_WIFI_STATE)
                || !SysIntPermissions.isGranted(context, Manifest.permission.ACCESS_NETWORK_STATE)) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.ACCESS_WIFI_STATE,
                    "ACCESS_WIFI_STATE and ACCESS_NETWORK_STATE permissions are required",
                    null
            );
        }

        WifiManager wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (wifiManager == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "WifiManager service unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            int wifiState = wifiManager.getWifiState();
            data.put("supported", true);
            data.put("enabled", wifiManager.isWifiEnabled());
            data.put("state", wifiStateToString(wifiState));

            boolean ssidPermitted = SysIntPermissions.hasWifiSsidPermission(context);
            data.put("ssidPermissionGranted", ssidPermitted);

            Network wifiNetwork = findWifiNetwork(cm);
            boolean connected = wifiNetwork != null;
            data.put("connected", connected);

            WifiInfo wifiInfo = extractWifiInfo(cm, wifiNetwork, wifiManager);
            if (wifiInfo != null && (connected || wifiInfo.getNetworkId() != -1 || wifiInfo.getFrequency() > 0)) {
                data.put("rssiDbm", wifiInfo.getRssi());
                data.put("signalLevel", WifiManager.calculateSignalLevel(wifiInfo.getRssi(), 5));
                data.put("linkSpeedMbps", wifiInfo.getLinkSpeed());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    data.put("txLinkSpeedMbps", wifiInfo.getTxLinkSpeedMbps());
                    data.put("rxLinkSpeedMbps", wifiInfo.getRxLinkSpeedMbps());
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    data.put("wifiStandard", wifiStandardToString(wifiInfo.getWifiStandard()));
                }
                data.put("frequencyMhz", wifiInfo.getFrequency());
                data.put("band", frequencyToBand(wifiInfo.getFrequency()));

                String rawSsid = wifiInfo.getSSID();
                String cleanSsid = sanitizeSsid(rawSsid);
                if (ssidPermitted && cleanSsid != null) {
                    data.put("ssid", cleanSsid);
                } else {
                    data.put("ssid", JSONObject.NULL);
                    if (!ssidPermitted) {
                        data.put("ssidPermissionRequired", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                ? Manifest.permission.NEARBY_WIFI_DEVICES
                                : Manifest.permission.ACCESS_FINE_LOCATION);
                    }
                }

                String bssid = wifiInfo.getBSSID();
                if (ssidPermitted && bssid != null && !"02:00:00:00:00:00".equals(bssid)) {
                    data.put("bssid", bssid);
                } else {
                    data.put("bssid", JSONObject.NULL);
                }
            }

            if (cm != null && wifiNetwork != null) {
                LinkProperties lp = cm.getLinkProperties(wifiNetwork);
                if (lp != null) {
                    data.put("interfaceName", lp.getInterfaceName());
                    JSONArray addresses = new JSONArray();
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress addr = la.getAddress();
                        if (addr != null) {
                            addresses.put(addr.getHostAddress());
                            if (addr instanceof Inet4Address && !data.has("ipv4")) {
                                data.put("ipv4", addr.getHostAddress());
                            }
                        }
                    }
                    data.put("ipAddresses", addresses);

                    JSONArray dnsServers = new JSONArray();
                    for (InetAddress dns : lp.getDnsServers()) {
                        if (dns != null) {
                            dnsServers.put(dns.getHostAddress());
                        }
                    }
                    data.put("dnsServers", dnsServers);
                }

                NetworkCapabilities caps = cm.getNetworkCapabilities(wifiNetwork);
                if (caps != null) {
                    data.put("validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                    data.put("metered", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
                    data.put("upstreamBandwidthKbps", caps.getLinkUpstreamBandwidthKbps());
                    data.put("downstreamBandwidthKbps", caps.getLinkDownstreamBandwidthKbps());
                }
            }
        } catch (SecurityException se) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.ACCESS_WIFI_STATE,
                    "Wi-Fi query rejected by OS: " + se.getMessage(),
                    data
            );
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult openWifiSettings() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            intent = new Intent(Settings.Panel.ACTION_WIFI);
        } else {
            intent = new Intent(Settings.ACTION_WIFI_SETTINGS);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            JSONObject data = new JSONObject();
            try {
                data.put("launchedAction", intent.getAction());
            } catch (JSONException ignored) {}
            return SysIntResult.ok(data, "Opened Android Wi-Fi settings");
        } catch (Exception e) {
            // Fallback to ACTION_WIFI_SETTINGS if panel isn't supported on device/emulator
            try {
                Intent fallback = new Intent(Settings.ACTION_WIFI_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(fallback);
                JSONObject data = new JSONObject();
                try {
                    data.put("launchedAction", fallback.getAction());
                } catch (JSONException ignored) {}
                return SysIntResult.ok(data, "Opened Android Wi-Fi settings");
            } catch (Exception ex) {
                return SysIntResult.error(SysIntStatus.ERROR, "Failed to open Wi-Fi settings: " + ex.getMessage());
            }
        }
    }

    @Nullable
    private Network findWifiNetwork(@Nullable ConnectivityManager cm) {
        if (cm == null) return null;
        Network active = cm.getActiveNetwork();
        if (active != null) {
            NetworkCapabilities activeCaps = cm.getNetworkCapabilities(active);
            if (activeCaps != null && activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return active;
            }
        }
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return network;
            }
        }
        return null;
    }

    @Nullable
    @SuppressWarnings("deprecation")
    private WifiInfo extractWifiInfo(
            @Nullable ConnectivityManager cm,
            @Nullable Network wifiNetwork,
            @NonNull WifiManager wifiManager
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cm != null && wifiNetwork != null) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(wifiNetwork);
            if (caps != null && caps.getTransportInfo() instanceof WifiInfo) {
                return (WifiInfo) caps.getTransportInfo();
            }
        }
        return wifiManager.getConnectionInfo();
    }

    @Nullable
    private static String sanitizeSsid(@Nullable String raw) {
        if (raw == null || raw.isEmpty() || "<unknown ssid>".equalsIgnoreCase(raw)) {
            return null;
        }
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return raw.substring(1, raw.length() - 1);
        }
        return raw;
    }

    @NonNull
    private static String wifiStateToString(int state) {
        switch (state) {
            case WifiManager.WIFI_STATE_DISABLING: return "disabling";
            case WifiManager.WIFI_STATE_DISABLED: return "disabled";
            case WifiManager.WIFI_STATE_ENABLING: return "enabling";
            case WifiManager.WIFI_STATE_ENABLED: return "enabled";
            default: return "unknown";
        }
    }

    @NonNull
    private static String frequencyToBand(int freqMhz) {
        if (freqMhz >= 2400 && freqMhz <= 2500) return "2.4GHz";
        if (freqMhz >= 4900 && freqMhz <= 5900) return "5GHz";
        if (freqMhz >= 5925 && freqMhz <= 7125) return "6GHz";
        return "unknown";
    }

    @NonNull
    private static String wifiStandardToString(int standard) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            switch (standard) {
                case 1: return "802.11a/b/g";
                case 4: return "Wi-Fi 4 (802.11n)";
                case 5: return "Wi-Fi 5 (802.11ac)";
                case 6: return "Wi-Fi 6 (802.11ax)";
                case 7: return "Wi-Fi 6E";
                case 8: return "Wi-Fi 7 (802.11be)";
                default: return "unknown";
            }
        }
        return "unknown";
    }
}
