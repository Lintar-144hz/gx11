package com.termux.x11.sysint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

public final class SysIntResult {
    public static final int API_VERSION = 1;

    public final boolean ok;
    @NonNull public final SysIntStatus status;
    @Nullable public final String message;
    @Nullable public final String missingPermission;
    @NonNull public final JSONObject data;
    public final long timestampMs;

    private SysIntResult(
            boolean ok,
            @NonNull SysIntStatus status,
            @Nullable String message,
            @Nullable String missingPermission,
            @Nullable JSONObject data
    ) {
        this.ok = ok;
        this.status = status;
        this.message = message;
        this.missingPermission = missingPermission;
        this.data = data != null ? data : new JSONObject();
        this.timestampMs = System.currentTimeMillis();
    }

    public static SysIntResult ok(@NonNull JSONObject data) {
        return new SysIntResult(true, SysIntStatus.OK, null, null, data);
    }

    public static SysIntResult ok(@NonNull JSONObject data, @Nullable String message) {
        return new SysIntResult(true, SysIntStatus.OK, message, null, data);
    }

    public static SysIntResult permissionRequired(
            @NonNull String permission,
            @NonNull String message,
            @Nullable JSONObject partialData
    ) {
        return new SysIntResult(false, SysIntStatus.PERMISSION_REQUIRED, message, permission, partialData);
    }

    public static SysIntResult error(@NonNull SysIntStatus status, @NonNull String message) {
        return new SysIntResult(false, status, message, null, null);
    }

    public static SysIntResult error(
            @NonNull SysIntStatus status,
            @NonNull String message,
            @Nullable JSONObject partialData
    ) {
        return new SysIntResult(false, status, message, null, partialData);
    }

    @NonNull
    public JSONObject toJson() {
        JSONObject root = new JSONObject();
        try {
            root.put("apiVersion", API_VERSION);
            root.put("ok", ok);
            root.put("status", status.name());
            root.put("timestampMs", timestampMs);
            if (message != null) {
                root.put("message", message);
            }
            if (missingPermission != null) {
                root.put("missingPermission", missingPermission);
            }
            root.put("data", data);
        } catch (JSONException ignored) {
            // Standard JSONObject keys and primitive values cannot fail here.
        }
        return root;
    }
}
