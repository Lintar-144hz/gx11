package com.termux.x11.sysint.providers;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Size;

import androidx.annotation.NonNull;

import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MediaCapabilityProvider {
    private static final int PROBE_SAMPLE_RATE = 16000;

    private final Context context;

    public MediaCapabilityProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getCameraInfo() {
        PackageManager pm = context.getPackageManager();
        boolean featureCamera = pm == null || pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        boolean permissionGranted = SysIntPermissions.hasCameraPermission(context);

        CameraManager cm = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "CameraManager unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            data.put("featureSupported", featureCamera);
            data.put("cameraPermissionGranted", permissionGranted);
            data.put("permissionRequiredForCapture", Manifest.permission.CAMERA);

            String[] ids = cm.getCameraIdList();
            JSONArray cameras = new JSONArray();
            if (ids != null) {
                for (String id : ids) {
                    CameraCharacteristics chars = cm.getCameraCharacteristics(id);
                    JSONObject cam = new JSONObject();
                    cam.put("id", id);

                    Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                    cam.put("facing", lensFacingToString(facing));

                    Integer hwLevel = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                    cam.put("hardwareLevel", hardwareLevelToString(hwLevel));

                    Boolean flash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    cam.put("flashAvailable", flash != null && flash);

                    android.graphics.Rect activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                    if (activeArray != null) {
                        cam.put("sensorWidthPx", activeArray.width());
                        cam.put("sensorHeightPx", activeArray.height());
                    }

                    Size pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
                    if (pixelArray != null) {
                        cam.put("pixelArrayWidth", pixelArray.getWidth());
                        cam.put("pixelArrayHeight", pixelArray.getHeight());
                    }

                    Integer sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    if (sensorOrientation != null) {
                        cam.put("sensorOrientationDegrees", sensorOrientation);
                    }
                    cameras.put(cam);
                }
            }
            data.put("cameraCount", cameras.length());
            data.put("cameras", cameras);
        } catch (CameraAccessException cae) {
            return SysIntResult.error(SysIntStatus.ERROR, "Camera metadata query failed: " + cae.getMessage());
        } catch (SecurityException se) {
            return SysIntResult.permissionRequired(Manifest.permission.CAMERA, "Camera access rejected by OS: " + se.getMessage(), data);
        } catch (RuntimeException re) {
            return SysIntResult.error(SysIntStatus.ERROR, "Camera service error: " + re.getMessage());
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult getMicrophoneInfo() {
        PackageManager pm = context.getPackageManager();
        boolean featureMic = pm == null || pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE);
        boolean permissionGranted = SysIntPermissions.hasRecordAudioPermission(context);

        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        JSONObject data = new JSONObject();
        try {
            data.put("featureSupported", featureMic);
            data.put("recordAudioPermissionGranted", permissionGranted);
            data.put("permissionRequiredForCapture", Manifest.permission.RECORD_AUDIO);
            if (am != null) {
                try {
                    data.put("microphoneMuted", am.isMicrophoneMute());
                    AudioDeviceInfo[] inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
                    JSONArray inputList = new JSONArray();
                    if (inputs != null) {
                        for (AudioDeviceInfo info : inputs) {
                            if (info == null) continue;
                            JSONObject item = new JSONObject();
                            item.put("id", info.getId());
                            CharSequence name = info.getProductName();
                            item.put("productName", name != null ? name.toString() : "Audio Input");
                            item.put("type", AudioDeviceProvider.deviceTypeToString(info.getType()));
                            inputList.put(item);
                        }
                    }
                    data.put("inputDeviceCount", inputList.length());
                    data.put("inputDevices", inputList);
                } catch (RuntimeException ignored) {}
            }
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    @SuppressLint("MissingPermission")
    public SysIntResult probeMicrophoneLevel() {
        if (!SysIntPermissions.hasRecordAudioPermission(context)) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.RECORD_AUDIO,
                    "RECORD_AUDIO permission is required to probe live microphone input",
                    null
            );
        }

        int minBuf = AudioRecord.getMinBufferSize(
                PROBE_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        if (minBuf <= 0) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioRecord buffer size unsupported for 16kHz mono PCM16");
        }

        AudioRecord recorder = null;
        try {
            int bufSize = Math.max(minBuf, PROBE_SAMPLE_RATE / 5);
            recorder = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    PROBE_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
            );
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioRecord failed to initialize");
            }

            recorder.startRecording();
            short[] samples = new short[PROBE_SAMPLE_RATE / 10]; // ~100ms
            int read = recorder.read(samples, 0, samples.length);
            double sumSquares = 0.0;
            int peak = 0;
            if (read > 0) {
                for (int i = 0; i < read; i++) {
                    int abs = Math.abs(samples[i]);
                    if (abs > peak) peak = abs;
                    double norm = samples[i] / 32768.0;
                    sumSquares += norm * norm;
                }
            }
            double rms = read > 0 ? Math.sqrt(sumSquares / read) : 0.0;

            JSONObject data = new JSONObject();
            try {
                data.put("sampleRateHz", PROBE_SAMPLE_RATE);
                data.put("samplesRead", Math.max(0, read));
                data.put("rmsAmplitude", rms);
                data.put("peakNormalized", peak / 32768.0);
            } catch (JSONException ignored) {}
            return SysIntResult.ok(data);
        } catch (SecurityException se) {
            return SysIntResult.permissionRequired(Manifest.permission.RECORD_AUDIO, "Microphone capture denied: " + se.getMessage(), null);
        } catch (Exception e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Microphone probe failed: " + e.getMessage());
        } finally {
            if (recorder != null) {
                try {
                    if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop();
                    }
                } catch (IllegalStateException ignored) {}
                recorder.release();
            }
        }
    }

    @NonNull
    private static String lensFacingToString(Integer facing) {
        if (facing == null) return "unknown";
        switch (facing) {
            case CameraCharacteristics.LENS_FACING_FRONT: return "front";
            case CameraCharacteristics.LENS_FACING_BACK: return "back";
            case CameraCharacteristics.LENS_FACING_EXTERNAL: return "external";
            default: return "unknown";
        }
    }

    @NonNull
    private static String hardwareLevelToString(Integer level) {
        if (level == null) return "unknown";
        switch (level) {
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED: return "limited";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL: return "full";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY: return "legacy";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3: return "level_3";
            case CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL: return "external";
            default: return "unknown";
        }
    }
}
