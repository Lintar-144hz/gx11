package com.termux.x11.sysint.providers;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

public final class VolumeProvider {
    private static final Map<String, Integer> STREAM_MAP = new LinkedHashMap<>();
    static {
        STREAM_MAP.put("music", AudioManager.STREAM_MUSIC);
        STREAM_MAP.put("ring", AudioManager.STREAM_RING);
        STREAM_MAP.put("notification", AudioManager.STREAM_NOTIFICATION);
        STREAM_MAP.put("alarm", AudioManager.STREAM_ALARM);
        STREAM_MAP.put("system", AudioManager.STREAM_SYSTEM);
        STREAM_MAP.put("voice_call", AudioManager.STREAM_VOICE_CALL);
    }

    private final Context context;

    public VolumeProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getStatus() {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioManager service unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            try {
                data.put("ringerMode", ringerModeToString(am.getRingerMode()));
                data.put("volumeFixed", am.isVolumeFixed());
            } catch (RuntimeException ignored) {}

            JSONObject streams = new JSONObject();
            for (Map.Entry<String, Integer> entry : STREAM_MAP.entrySet()) {
                try {
                    int streamType = entry.getValue();
                    int current = am.getStreamVolume(streamType);
                    int max = am.getStreamMaxVolume(streamType);
                    int min = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? am.getStreamMinVolume(streamType) : 0;
                    boolean muted = am.isStreamMute(streamType);
                    int span = Math.max(1, max - min);
                    int percent = Math.round(((current - min) * 100f) / span);

                    JSONObject sObj = new JSONObject();
                    sObj.put("current", current);
                    sObj.put("min", min);
                    sObj.put("max", max);
                    sObj.put("percent", Math.max(0, Math.min(100, percent)));
                    sObj.put("muted", muted);
                    streams.put(entry.getKey(), sObj);
                } catch (RuntimeException ignored) {}
            }
            data.put("streams", streams);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult setVolume(
            @Nullable String streamName,
            @Nullable Integer level,
            @Nullable Integer percent,
            boolean showUi
    ) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioManager service unavailable");
        }
        Integer streamType = resolveStream(streamName);
        if (streamType == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Unknown audio stream: " + streamName);
        }

        int max;
        int min;
        try {
            if (am.isVolumeFixed()) {
                return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Device audio volume is fixed by the OS");
            }
            max = am.getStreamMaxVolume(streamType);
            min = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? am.getStreamMinVolume(streamType) : 0;
        } catch (RuntimeException e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Unable to query audio stream bounds: " + e.getMessage());
        }
        int target;
        if (level != null) {
            if (level < min || level > max) {
                return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "level must be between " + min + " and " + max);
            }
            target = level;
        } else if (percent != null) {
            if (percent < 0 || percent > 100) {
                return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "percent must be between 0 and 100");
            }
            target = min + Math.round(((max - min) * percent) / 100f);
        } else {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Provide level or percent");
        }

        try {
            am.setStreamVolume(streamType, target, showUi ? AudioManager.FLAG_SHOW_UI : 0);
            return SysIntResult.ok(getStatus().data, "Updated stream volume");
        } catch (SecurityException se) {
            return SysIntResult.error(
                    SysIntStatus.RESTRICTED_BY_OS,
                    "OS Do Not Disturb policy blocked modifying stream '" + streamName + "': " + se.getMessage(),
                    getStatus().data
            );
        }
    }

    @NonNull
    public SysIntResult adjustVolume(
            @Nullable String streamName,
            @Nullable String direction,
            boolean showUi
    ) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "AudioManager service unavailable");
        }
        if (am.isVolumeFixed()) {
            return SysIntResult.error(SysIntStatus.RESTRICTED_BY_OS, "Device audio volume is fixed by the OS");
        }

        Integer streamType = resolveStream(streamName);
        if (streamType == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Unknown audio stream: " + streamName);
        }

        int adjustDir;
        if ("raise".equalsIgnoreCase(direction) || "up".equalsIgnoreCase(direction)) {
            adjustDir = AudioManager.ADJUST_RAISE;
        } else if ("lower".equalsIgnoreCase(direction) || "down".equalsIgnoreCase(direction)) {
            adjustDir = AudioManager.ADJUST_LOWER;
        } else if ("mute".equalsIgnoreCase(direction)) {
            adjustDir = AudioManager.ADJUST_MUTE;
        } else if ("unmute".equalsIgnoreCase(direction)) {
            adjustDir = AudioManager.ADJUST_UNMUTE;
        } else if ("toggle_mute".equalsIgnoreCase(direction) || "toggle".equalsIgnoreCase(direction)) {
            adjustDir = AudioManager.ADJUST_TOGGLE_MUTE;
        } else {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Unknown direction: " + direction + " (raise, lower, mute, unmute, toggle_mute)");
        }

        try {
            am.adjustStreamVolume(streamType, adjustDir, showUi ? AudioManager.FLAG_SHOW_UI : 0);
            return SysIntResult.ok(getStatus().data, "Adjusted stream volume");
        } catch (SecurityException se) {
            return SysIntResult.error(
                    SysIntStatus.RESTRICTED_BY_OS,
                    "OS Do Not Disturb policy blocked adjusting stream '" + streamName + "': " + se.getMessage(),
                    getStatus().data
            );
        }
    }

    @Nullable
    private static Integer resolveStream(@Nullable String name) {
        if (name == null || name.trim().isEmpty()) {
            return AudioManager.STREAM_MUSIC;
        }
        return STREAM_MAP.get(name.trim().toLowerCase());
    }

    @NonNull
    private static String ringerModeToString(int mode) {
        switch (mode) {
            case AudioManager.RINGER_MODE_NORMAL: return "normal";
            case AudioManager.RINGER_MODE_VIBRATE: return "vibrate";
            case AudioManager.RINGER_MODE_SILENT: return "silent";
            default: return "unknown";
        }
    }
}
