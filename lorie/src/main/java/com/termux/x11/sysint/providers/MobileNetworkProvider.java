package com.termux.x11.sysint.providers;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.telephony.TelephonyManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;

public final class MobileNetworkProvider {
    private final Context context;

    public MobileNetworkProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @SuppressLint("MissingPermission")
    @NonNull
    public SysIntResult getStatus() {
        PackageManager pm = context.getPackageManager();
        boolean hasTelephony = pm != null && pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY);

        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        TelephonyManager tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);

        if (!hasTelephony && tm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Mobile telephony hardware is not available on this device");
        }

        if (!SysIntPermissions.isGranted(context, Manifest.permission.ACCESS_NETWORK_STATE)) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.ACCESS_NETWORK_STATE,
                    "ACCESS_NETWORK_STATE permission is required",
                    null
            );
        }

        JSONObject data = new JSONObject();
        boolean phoneStateGranted = SysIntPermissions.hasPhoneStatePermission(context);
        try {
            data.put("supported", hasTelephony);
            data.put("readPhoneStateGranted", phoneStateGranted);

            Network cellularNetwork = findCellularNetwork(cm);
            boolean cellularConnected = cellularNetwork != null;
            data.put("connected", cellularConnected);

            if (cm != null && cellularNetwork != null) {
                try {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(cellularNetwork);
                    if (caps != null) {
                        data.put("validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                        data.put("metered", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
                        data.put("upstreamBandwidthKbps", caps.getLinkUpstreamBandwidthKbps());
                        data.put("downstreamBandwidthKbps", caps.getLinkDownstreamBandwidthKbps());
                    }
                    LinkProperties lp = cm.getLinkProperties(cellularNetwork);
                    if (lp != null) {
                        data.put("interfaceName", lp.getInterfaceName());
                        JSONArray dnsServers = new JSONArray();
                        for (InetAddress dns : lp.getDnsServers()) {
                            if (dns != null) {
                                dnsServers.put(dns.getHostAddress());
                            }
                        }
                        data.put("dnsServers", dnsServers);
                    }
                } catch (RuntimeException ignored) {}
            }

            if (tm != null) {
                try {
                    data.put("networkOperatorName", emptyToNull(tm.getNetworkOperatorName()));
                    data.put("simOperatorName", emptyToNull(tm.getSimOperatorName()));
                    data.put("networkCountryIso", emptyToNull(tm.getNetworkCountryIso()));
                    data.put("simState", simStateToString(tm.getSimState()));
                    data.put("phoneType", phoneTypeToString(tm.getPhoneType()));
                    data.put("roaming", tm.isNetworkRoaming());
                } catch (RuntimeException ignored) {}

                if (phoneStateGranted) {
                    try {
                        data.put("dataNetworkType", networkTypeToString(tm.getDataNetworkType()));
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            data.put("dataEnabled", tm.isDataEnabled());
                        }
                    } catch (RuntimeException se) {
                        data.put("dataNetworkType", "restricted");
                    }
                } else {
                    data.put("dataNetworkType", JSONObject.NULL);
                    data.put("dataNetworkTypePermissionRequired", Manifest.permission.READ_PHONE_STATE);
                }
            }
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @Nullable
    private Network findCellularNetwork(@Nullable ConnectivityManager cm) {
        if (cm == null) return null;
        try {
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities activeCaps = cm.getNetworkCapabilities(active);
                if (activeCaps != null && activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    return active;
                }
            }
            for (Network network : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    return network;
                }
            }
        } catch (RuntimeException ignored) {}
        return null;
    }

    @Nullable
    private static String emptyToNull(@Nullable String s) {
        return s == null || s.trim().isEmpty() ? null : s;
    }

    @NonNull
    private static String simStateToString(int state) {
        switch (state) {
            case TelephonyManager.SIM_STATE_ABSENT: return "absent";
            case TelephonyManager.SIM_STATE_PIN_REQUIRED: return "pin_required";
            case TelephonyManager.SIM_STATE_PUK_REQUIRED: return "puk_required";
            case TelephonyManager.SIM_STATE_NETWORK_LOCKED: return "network_locked";
            case TelephonyManager.SIM_STATE_READY: return "ready";
            case TelephonyManager.SIM_STATE_NOT_READY: return "not_ready";
            case TelephonyManager.SIM_STATE_PERM_DISABLED: return "perm_disabled";
            case TelephonyManager.SIM_STATE_CARD_IO_ERROR: return "io_error";
            case TelephonyManager.SIM_STATE_CARD_RESTRICTED: return "restricted";
            default: return "unknown";
        }
    }

    @NonNull
    private static String phoneTypeToString(int type) {
        switch (type) {
            case TelephonyManager.PHONE_TYPE_GSM: return "gsm";
            case TelephonyManager.PHONE_TYPE_CDMA: return "cdma";
            case TelephonyManager.PHONE_TYPE_SIP: return "sip";
            case TelephonyManager.PHONE_TYPE_NONE: return "none";
            default: return "unknown";
        }
    }

    @NonNull
    private static String networkTypeToString(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT:
            case TelephonyManager.NETWORK_TYPE_IDEN:
            case TelephonyManager.NETWORK_TYPE_GSM:
                return "2G";
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_EHRPD:
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA:
                return "3G";
            case TelephonyManager.NETWORK_TYPE_LTE:
            case TelephonyManager.NETWORK_TYPE_IWLAN:
                return "4G/LTE";
            case TelephonyManager.NETWORK_TYPE_NR:
                return "5G/NR";
            default:
                return "unknown";
        }
    }
}
