package com.termux.x11.sysint.providers;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class AudioDeviceProvider {
    private final Context context;

    public AudioDeviceProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    @SuppressWarnings("deprecation")
    public SysIntResult getStatus() {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioManager unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            data.put("audioMode", modeToString(am.getMode()));
            data.put("microphoneMute", am.isMicrophoneMute());
            data.put("speakerphoneOn", am.isSpeakerphoneOn());
            data.put("bluetoothA2dpOn", am.isBluetoothA2dpOn());
            data.put("bluetoothScoOn", am.isBluetoothScoOn());
            data.put("wiredHeadsetOn", am.isWiredHeadsetOn());
            data.put("musicActive", am.isMusicActive());

            AudioDeviceInfo[] all = am.getDevices(AudioManager.GET_DEVICES_ALL);
            JSONArray outputs = new JSONArray();
            JSONArray inputs = new JSONArray();

            if (all != null) {
                for (AudioDeviceInfo info : all) {
                    if (info == null) continue;
                    JSONObject item = buildDeviceJson(info);
                    if (info.isSink()) {
                        outputs.put(item);
                    }
                    if (info.isSource()) {
                        inputs.put(item);
                    }
                }
            }

            data.put("outputCount", outputs.length());
            data.put("inputCount", inputs.length());
            data.put("outputs", outputs);
            data.put("inputs", inputs);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    private static JSONObject buildDeviceJson(@NonNull AudioDeviceInfo info) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", info.getId());
        CharSequence name = info.getProductName();
        obj.put("productName", name != null ? name.toString() : "Audio Device");
        obj.put("type", deviceTypeToString(info.getType()));
        obj.put("typeCode", info.getType());
        obj.put("isSink", info.isSink());
        obj.put("isSource", info.isSource());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            String addr = info.getAddress();
            if (addr != null && !addr.isEmpty()) {
                obj.put("address", addr);
            }
        }
        JSONArray sampleRates = new JSONArray();
        for (int rate : info.getSampleRates()) {
            sampleRates.put(rate);
        }
        obj.put("sampleRates", sampleRates);

        JSONArray channels = new JSONArray();
        for (int ch : info.getChannelCounts()) {
            channels.put(ch);
        }
        obj.put("channelCounts", channels);
        return obj;
    }

    @NonNull
    private static String modeToString(int mode) {
        switch (mode) {
            case AudioManager.MODE_NORMAL: return "normal";
            case AudioManager.MODE_RINGTONE: return "ringtone";
            case AudioManager.MODE_IN_CALL: return "in_call";
            case AudioManager.MODE_IN_COMMUNICATION: return "in_communication";
            case AudioManager.MODE_CALL_SCREENING: return "call_screening";
            default: return "unknown";
        }
    }

    @NonNull
    public static String deviceTypeToString(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "builtin_earpiece";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "builtin_speaker";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired_headset";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "wired_headphones";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "bluetooth_sco";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "bluetooth_a2dp";
            case AudioDeviceInfo.TYPE_HDMI: return "hdmi";
            case AudioDeviceInfo.TYPE_HDMI_ARC: return "hdmi_arc";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "usb_device";
            case AudioDeviceInfo.TYPE_USB_ACCESSORY: return "usb_accessory";
            case AudioDeviceInfo.TYPE_USB_HEADSET: return "usb_headset";
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: return "builtin_mic";
            case AudioDeviceInfo.TYPE_TELEPHONY: return "telephony";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: return "ble_headset";
            case AudioDeviceInfo.TYPE_BLE_SPEAKER: return "ble_speaker";
            case AudioDeviceInfo.TYPE_BLE_BROADCAST: return "ble_broadcast";
            default: return "type_" + type;
        }
    }
}
