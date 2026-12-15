package com.termux.x11.sysint;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.LorieApp;
import com.termux.x11.sysint.providers.AudioDeviceProvider;
import com.termux.x11.sysint.providers.BatteryProvider;
import com.termux.x11.sysint.providers.BrightnessProvider;
import com.termux.x11.sysint.providers.BluetoothProvider;
import com.termux.x11.sysint.providers.ClipboardProvider;
import com.termux.x11.sysint.providers.ConnectivitySummaryProvider;
import com.termux.x11.sysint.providers.CpuInfoProvider;
import com.termux.x11.sysint.providers.DisplayInfoProvider;
import com.termux.x11.sysint.providers.MediaCapabilityProvider;
import com.termux.x11.sysint.providers.MemoryInfoProvider;
import com.termux.x11.sysint.providers.MobileNetworkProvider;
import com.termux.x11.sysint.providers.NotificationProvider;
import com.termux.x11.sysint.providers.SensorProvider;
import com.termux.x11.sysint.providers.StorageProvider;
import com.termux.x11.sysint.providers.UsbAndInputProvider;
import com.termux.x11.sysint.providers.VolumeProvider;
import com.termux.x11.sysint.providers.WifiProvider;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public final class SystemIntegrationManager {
    private static final String TAG = "SystemIntegrationMgr";
    public static final int DEFAULT_BRIDGE_PORT = 7893;

    private final Context context;
    private final SysIntTokenStore tokenStore;
    private final WifiProvider wifiProvider;
    private final BluetoothProvider bluetoothProvider;
    private final BatteryProvider batteryProvider;
    private final StorageProvider storageProvider;
    private final MobileNetworkProvider mobileNetworkProvider;
    private final BrightnessProvider brightnessProvider;
    private final VolumeProvider volumeProvider;
    private final ClipboardProvider clipboardProvider;
    private final NotificationProvider notificationProvider;
    private final SensorProvider sensorProvider;
    private final DisplayInfoProvider displayInfoProvider;
    private final AudioDeviceProvider audioDeviceProvider;
    private final MediaCapabilityProvider mediaCapabilityProvider;
    private final UsbAndInputProvider usbAndInputProvider;
    private final CpuInfoProvider cpuInfoProvider;
    private final MemoryInfoProvider memoryInfoProvider;
    private final ConnectivitySummaryProvider connectivitySummaryProvider;
    private final SysIntDispatcher dispatcher;
    private final SysIntBridgeServer bridgeServer;
    private volatile boolean bridgeManagedByPreferences = false;
    private final ExecutorService bridgeExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "XENUS-SysInt-BridgeSync");
        t.setDaemon(true);
        return t;
    });

    public SystemIntegrationManager(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.tokenStore = new SysIntTokenStore(this.context);
        this.wifiProvider = new WifiProvider(this.context);
        this.bluetoothProvider = new BluetoothProvider(this.context);
        this.batteryProvider = new BatteryProvider(this.context);
        this.storageProvider = new StorageProvider(this.context);
        this.mobileNetworkProvider = new MobileNetworkProvider(this.context);
        this.brightnessProvider = new BrightnessProvider(this.context);
        this.volumeProvider = new VolumeProvider(this.context);
        this.clipboardProvider = new ClipboardProvider(this.context);
        this.notificationProvider = new NotificationProvider(this.context);
        this.sensorProvider = new SensorProvider(this.context);
        this.displayInfoProvider = new DisplayInfoProvider(this.context);
        this.audioDeviceProvider = new AudioDeviceProvider(this.context);
        this.mediaCapabilityProvider = new MediaCapabilityProvider(this.context);
        this.usbAndInputProvider = new UsbAndInputProvider(this.context);
        this.cpuInfoProvider = new CpuInfoProvider(this.context);
        this.memoryInfoProvider = new MemoryInfoProvider(this.context);
        this.connectivitySummaryProvider = new ConnectivitySummaryProvider(this.context);
        this.dispatcher = new SysIntDispatcher(this);
        this.bridgeServer = new SysIntBridgeServer(this.tokenStore, this.dispatcher);
    }

    @NonNull public Context getContext() { return context; }
    @NonNull public SysIntTokenStore getTokenStore() { return tokenStore; }
    @NonNull public WifiProvider getWifiProvider() { return wifiProvider; }
    @NonNull public BluetoothProvider getBluetoothProvider() { return bluetoothProvider; }
    @NonNull public BatteryProvider getBatteryProvider() { return batteryProvider; }
    @NonNull public StorageProvider getStorageProvider() { return storageProvider; }
    @NonNull public MobileNetworkProvider getMobileNetworkProvider() { return mobileNetworkProvider; }
    @NonNull public BrightnessProvider getBrightnessProvider() { return brightnessProvider; }
    @NonNull public VolumeProvider getVolumeProvider() { return volumeProvider; }
    @NonNull public ClipboardProvider getClipboardProvider() { return clipboardProvider; }
    @NonNull public NotificationProvider getNotificationProvider() { return notificationProvider; }
    @NonNull public SensorProvider getSensorProvider() { return sensorProvider; }
    @NonNull public DisplayInfoProvider getDisplayInfoProvider() { return displayInfoProvider; }
    @NonNull public AudioDeviceProvider getAudioDeviceProvider() { return audioDeviceProvider; }
    @NonNull public MediaCapabilityProvider getMediaCapabilityProvider() { return mediaCapabilityProvider; }
    @NonNull public UsbAndInputProvider getUsbAndInputProvider() { return usbAndInputProvider; }
    @NonNull public CpuInfoProvider getCpuInfoProvider() { return cpuInfoProvider; }
    @NonNull public MemoryInfoProvider getMemoryInfoProvider() { return memoryInfoProvider; }
    @NonNull public ConnectivitySummaryProvider getConnectivitySummaryProvider() { return connectivitySummaryProvider; }
    @NonNull public SysIntDispatcher getDispatcher() { return dispatcher; }
    @NonNull public SysIntBridgeServer getBridgeServer() { return bridgeServer; }

    public void setActiveActivity(@Nullable Activity activity) {
        brightnessProvider.setActiveActivity(activity);
        displayInfoProvider.setActiveActivity(activity);
    }

    @SuppressWarnings("deprecation")
    private SharedPreferences getPrefs() {
        Context app = context.getApplicationContext();
        if (app instanceof LorieApp) {
            try {
                return ((LorieApp) app).builtInPrefs.get();
            } catch (Exception ignored) {}
        }
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public boolean isBridgeEnabled() {
        return getPrefs().getBoolean("sysintBridgeEnabled", false);
    }

    public int getConfiguredBridgePort() {
        String raw = getPrefs().getString("sysintBridgePort", String.valueOf(DEFAULT_BRIDGE_PORT));
        if (raw == null) return DEFAULT_BRIDGE_PORT;
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed >= 1024 && parsed <= 65535) {
                return parsed;
            }
        } catch (NumberFormatException ignored) {}
        return DEFAULT_BRIDGE_PORT;
    }

    public boolean isSystemWritesAllowed() {
        return getPrefs().getBoolean("sysintAllowSystemWrites", true);
    }

    public boolean isClipboardExposed() {
        return getPrefs().getBoolean("sysintExposeClipboard", true)
                && getPrefs().getBoolean("clipboardEnable", true);
    }

    public boolean isSensorsExposed() {
        return getPrefs().getBoolean("sysintExposeSensors", true);
    }

    public void syncBridgeWithPreferencesAsync() {
        if (bridgeExecutor.isShutdown()) {
            return;
        }
        try {
            bridgeExecutor.execute(this::syncBridgeWithPreferences);
        } catch (RejectedExecutionException ignored) {}
    }

    public synchronized void syncBridgeWithPreferences() {
        boolean enabled = isBridgeEnabled();
        int port = getConfiguredBridgePort();
        if (!enabled) {
            if (bridgeManagedByPreferences) {
                bridgeServer.stop();
                bridgeManagedByPreferences = false;
            }
            return;
        }
        if (bridgeServer.isRunning() && bridgeServer.getListeningPort() == port) {
            bridgeManagedByPreferences = true;
            return;
        }
        bridgeServer.stop();
        try {
            tokenStore.getOrCreateToken();
            bridgeServer.start(port);
            bridgeManagedByPreferences = true;
        } catch (IOException | RuntimeException e) {
            bridgeManagedByPreferences = false;
            Log.e(TAG, "Failed to start XENUS SysInt bridge on 127.0.0.1:" + port, e);
        }
    }

    public synchronized void shutdown() {
        bridgeExecutor.shutdownNow();
        bridgeManagedByPreferences = false;
        bridgeServer.stop();
    }

    @NonNull
    public SysIntResult getCapabilities() {
        JSONObject data = new JSONObject();
        try {
            data.put("apiVersion", SysIntResult.API_VERSION);
            data.put("androidSdk", Build.VERSION.SDK_INT);
            data.put("deviceManufacturer", Build.MANUFACTURER);
            data.put("deviceModel", Build.MODEL);

            JSONObject bridge = new JSONObject();
            bridge.put("enabledByPreference", isBridgeEnabled());
            bridge.put("running", bridgeServer.isRunning());
            bridge.put("host", "127.0.0.1");
            bridge.put("port", bridgeServer.isRunning() ? bridgeServer.getListeningPort() : getConfiguredBridgePort());
            bridge.put("protocols", new JSONArray(Arrays.asList("http-1.1", "ndjson-rpc", "android-broadcast-binder")));
            data.put("bridge", bridge);

            JSONObject policy = new JSONObject();
            policy.put("allowSystemWrites", isSystemWritesAllowed());
            policy.put("exposeClipboard", isClipboardExposed());
            policy.put("exposeSensors", isSensorsExposed());
            data.put("policy", policy);

            data.put("permissions", SysIntPermissions.toJson(context));
            data.put("methods", new JSONArray(Arrays.asList(
                    "system.capabilities",
                    "system.snapshot",
                    "connectivity.get",
                    "wifi.get",
                    "wifi.openSettings",
                    "bluetooth.get",
                    "bluetooth.openSettings",
                    "battery.get",
                    "storage.get",
                    "mobile.get",
                    "brightness.get",
                    "brightness.set",
                    "brightness.openSettings",
                    "volume.get",
                    "volume.set",
                    "volume.adjust",
                    "clipboard.get",
                    "clipboard.set",
                    "notifications.list",
                    "notifications.post",
                    "notifications.cancel",
                    "sensors.list",
                    "sensors.read",
                    "display.get",
                    "audio.get",
                    "camera.get",
                    "microphone.get",
                    "microphone.probe",
                    "usb.get",
                    "input.get",
                    "cpu.get",
                    "memory.get",
                    "perf.snapshot"
            )));
        } catch (JSONException ignored) {}
        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult getPerfSnapshot() {
        if (context instanceof LorieApp) {
            return SysIntResult.ok(((LorieApp) context).getPerfMonitorEngine().sampleNow().toJson());
        }
        return SysIntResult.ok(new com.termux.x11.perf.PerfMonitorEngine(context).sampleNow().toJson());
    }

    @NonNull
    public SysIntResult getSnapshot() {
        JSONObject data = new JSONObject();
        try {
            data.put("connectivity", connectivitySummaryProvider.getStatus(wifiProvider, bluetoothProvider, mobileNetworkProvider).toJson());
            data.put("wifi", wifiProvider.getStatus().toJson());
            data.put("bluetooth", bluetoothProvider.getStatus().toJson());
            data.put("battery", batteryProvider.getStatus().toJson());
            data.put("storage", storageProvider.getStatus().toJson());
            data.put("mobile", mobileNetworkProvider.getStatus().toJson());
            data.put("brightness", brightnessProvider.getStatus().toJson());
            data.put("volume", volumeProvider.getStatus().toJson());
            data.put("display", displayInfoProvider.getStatus().toJson());
            data.put("audio", audioDeviceProvider.getStatus().toJson());
            data.put("camera", mediaCapabilityProvider.getCameraInfo().toJson());
            data.put("microphone", mediaCapabilityProvider.getMicrophoneInfo().toJson());
            data.put("usb", usbAndInputProvider.getUsbDevices().toJson());
            data.put("input", usbAndInputProvider.getInputDevices().toJson());
            data.put("cpu", cpuInfoProvider.getStatus().toJson());
            data.put("memory", memoryInfoProvider.getStatus().toJson());
            data.put("clipboard", isClipboardExposed()
                    ? clipboardProvider.getClipboard().toJson()
                    : SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Clipboard API disabled in preferences").toJson());
            data.put("notifications", notificationProvider.getStatusAndList().toJson());
            data.put("sensors", isSensorsExposed()
                    ? sensorProvider.listSensors().toJson()
                    : SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Sensors API disabled in preferences").toJson());
            data.put("permissions", SysIntPermissions.toJson(context));
        } catch (JSONException ignored) {}
        return SysIntResult.ok(data);
    }
}
