package com.termux.x11.sysint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

public final class SysIntDispatcher {
    private final SystemIntegrationManager manager;

    public SysIntDispatcher(@NonNull SystemIntegrationManager manager) {
        this.manager = manager;
    }

    @NonNull
    public SysIntResult dispatch(@Nullable String method, @Nullable JSONObject params) {
        if (method == null || method.trim().isEmpty()) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "method is required");
        }
        JSONObject p = params != null ? params : new JSONObject();
        String m = method.trim();

        switch (m) {
            case "system.capabilities":
                return manager.getCapabilities();
            case "system.snapshot":
                return manager.getSnapshot();

            case "wifi.get":
                return manager.getWifiProvider().getStatus();
            case "wifi.openSettings":
                return manager.getWifiProvider().openWifiSettings();

            case "bluetooth.get":
                return manager.getBluetoothProvider().getStatus();
            case "bluetooth.openSettings":
                return manager.getBluetoothProvider().openBluetoothSettings();

            case "battery.get":
                return manager.getBatteryProvider().getStatus();

            case "storage.get":
                return manager.getStorageProvider().getStatus();

            case "mobile.get":
                return manager.getMobileNetworkProvider().getStatus();

            case "brightness.get":
                return manager.getBrightnessProvider().getStatus();
            case "brightness.set": {
                if (!manager.isSystemWritesAllowed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "System device controls are disabled in Termux:X11 preferences");
                }
                Integer percent = p.has("percent") && !p.isNull("percent") ? optIntObj(p, "percent") : null;
                Integer value255 = p.has("value255") && !p.isNull("value255") ? optIntObj(p, "value255") : null;
                String mode = p.has("mode") && !p.isNull("mode") ? p.optString("mode", null) : null;
                String scope = p.has("scope") && !p.isNull("scope") ? p.optString("scope", null) : null;
                return manager.getBrightnessProvider().setBrightness(percent, value255, mode, scope);
            }
            case "brightness.openSettings":
                return manager.getBrightnessProvider().openWriteSettings();

            case "volume.get":
                return manager.getVolumeProvider().getStatus();
            case "volume.set": {
                if (!manager.isSystemWritesAllowed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "System device controls are disabled in Termux:X11 preferences");
                }
                String stream = p.optString("stream", "music");
                Integer level = p.has("level") && !p.isNull("level") ? optIntObj(p, "level") : null;
                Integer percent = p.has("percent") && !p.isNull("percent") ? optIntObj(p, "percent") : null;
                boolean showUi = p.optBoolean("showUi", false);
                return manager.getVolumeProvider().setVolume(stream, level, percent, showUi);
            }
            case "volume.adjust": {
                if (!manager.isSystemWritesAllowed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "System device controls are disabled in Termux:X11 preferences");
                }
                String stream = p.optString("stream", "music");
                String direction = p.optString("direction", "");
                boolean showUi = p.optBoolean("showUi", false);
                return manager.getVolumeProvider().adjustVolume(stream, direction, showUi);
            }

            case "clipboard.get":
                if (!manager.isClipboardExposed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Clipboard exposure is disabled in Termux:X11 preferences");
                }
                return manager.getClipboardProvider().getClipboard();
            case "clipboard.set": {
                if (!manager.isClipboardExposed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Clipboard exposure is disabled in Termux:X11 preferences");
                }
                String text = p.has("text") && !p.isNull("text") ? p.optString("text", null) : null;
                String label = p.has("label") && !p.isNull("label") ? p.optString("label", null) : null;
                return manager.getClipboardProvider().setClipboard(text, label);
            }

            case "notifications.list":
                return manager.getNotificationProvider().getStatusAndList();
            case "notifications.post": {
                if (!manager.isSystemWritesAllowed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "System device controls are disabled in Termux:X11 preferences");
                }
                String title = p.has("title") && !p.isNull("title") ? p.optString("title", null) : null;
                String body = p.has("body") && !p.isNull("body") ? p.optString("body", null) : null;
                Integer id = p.has("id") && !p.isNull("id") ? optIntObj(p, "id") : null;
                String priority = p.has("priority") && !p.isNull("priority") ? p.optString("priority", null) : null;
                boolean ongoing = p.optBoolean("ongoing", false);
                return manager.getNotificationProvider().postNotification(title, body, id, priority, ongoing);
            }
            case "notifications.cancel": {
                if (!manager.isSystemWritesAllowed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "System device controls are disabled in Termux:X11 preferences");
                }
                Integer id = p.has("id") && !p.isNull("id") ? optIntObj(p, "id") : null;
                return manager.getNotificationProvider().cancelNotification(id);
            }

            case "sensors.list":
                if (!manager.isSensorsExposed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Sensors exposure is disabled in Termux:X11 preferences");
                }
                return manager.getSensorProvider().listSensors();
            case "sensors.read": {
                if (!manager.isSensorsExposed()) {
                    return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Sensors exposure is disabled in Termux:X11 preferences");
                }
                Integer type = p.has("type") && !p.isNull("type") ? optIntObj(p, "type") : null;
                long timeoutMs = p.optLong("timeoutMs", 800L);
                return manager.getSensorProvider().readSingleSample(type, timeoutMs);
            }

            case "connectivity.get":
                return manager.getConnectivitySummaryProvider().getStatus(
                        manager.getWifiProvider(),
                        manager.getBluetoothProvider(),
                        manager.getMobileNetworkProvider()
                );

            case "display.get":
                return manager.getDisplayInfoProvider().getStatus();

            case "audio.get":
                return manager.getAudioDeviceProvider().getStatus();

            case "camera.get":
                return manager.getMediaCapabilityProvider().getCameraInfo();

            case "microphone.get":
                return manager.getMediaCapabilityProvider().getMicrophoneInfo();

            case "microphone.probe":
                return manager.getMediaCapabilityProvider().probeMicrophoneLevel();

            case "usb.get":
                return manager.getUsbAndInputProvider().getUsbDevices();

            case "input.get":
                return manager.getUsbAndInputProvider().getInputDevices();

            case "cpu.get":
                return manager.getCpuInfoProvider().getStatus();

            case "memory.get":
                return manager.getMemoryInfoProvider().getStatus();

            case "perf.snapshot":
                return manager.getPerfSnapshot();

            default:
                return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Unknown method: " + m);
        }
    }

    @Nullable
    public static String mapHttpRouteToMethod(@NonNull String httpMethod, @NonNull String path) {
        String cleanPath = path;
        int q = cleanPath.indexOf('?');
        if (q >= 0) {
            cleanPath = cleanPath.substring(0, q);
        }
        String upper = httpMethod.toUpperCase();
        if ("GET".equals(upper)) {
            switch (cleanPath) {
                case "/v1/capabilities": return "system.capabilities";
                case "/v1/snapshot": return "system.snapshot";
                case "/v1/connectivity": return "connectivity.get";
                case "/v1/wifi": return "wifi.get";
                case "/v1/bluetooth": return "bluetooth.get";
                case "/v1/battery": return "battery.get";
                case "/v1/storage": return "storage.get";
                case "/v1/mobile": return "mobile.get";
                case "/v1/brightness": return "brightness.get";
                case "/v1/volume": return "volume.get";
                case "/v1/clipboard": return "clipboard.get";
                case "/v1/notifications": return "notifications.list";
                case "/v1/sensors": return "sensors.list";
                case "/v1/display": return "display.get";
                case "/v1/audio": return "audio.get";
                case "/v1/camera": return "camera.get";
                case "/v1/microphone": return "microphone.get";
                case "/v1/usb": return "usb.get";
                case "/v1/input": return "input.get";
                case "/v1/cpu": return "cpu.get";
                case "/v1/memory": return "memory.get";
                case "/v1/perf": return "perf.snapshot";
                default: return null;
            }
        } else if ("POST".equals(upper)) {
            switch (cleanPath) {
                case "/v1/wifi/settings": return "wifi.openSettings";
                case "/v1/bluetooth/settings": return "bluetooth.openSettings";
                case "/v1/brightness": return "brightness.set";
                case "/v1/brightness/settings": return "brightness.openSettings";
                case "/v1/volume": return "volume.set";
                case "/v1/volume/adjust": return "volume.adjust";
                case "/v1/clipboard": return "clipboard.set";
                case "/v1/notifications": return "notifications.post";
                case "/v1/notifications/cancel": return "notifications.cancel";
                case "/v1/sensors/read": return "sensors.read";
                case "/v1/microphone/probe": return "microphone.probe";
                default: return null;
            }
        }
        return null;
    }

    @Nullable
    private static Integer optIntObj(@NonNull JSONObject obj, @NonNull String key) {
        Object val = obj.opt(key);
        if (val instanceof Number) {
            return ((Number) val).intValue();
        }
        if (val instanceof String) {
            try {
                return Integer.parseInt(((String) val).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
