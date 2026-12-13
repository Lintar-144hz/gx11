package com.termux.x11.sysint.providers;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntResult;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.List;

public final class StorageProvider {
    private final Context context;

    public StorageProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getStatus() {
        JSONObject data = new JSONObject();
        try {
            File dataDir = Environment.getDataDirectory();
            if (dataDir != null) {
                JSONObject internal = tryBuildStatJson(dataDir);
                if (internal != null) {
                    data.put("internal", internal);
                }
            }

            File appExternalDir = context.getExternalFilesDir(null);
            if (appExternalDir != null) {
                JSONObject appExternal = tryBuildStatJson(appExternalDir);
                if (appExternal != null) {
                    data.put("appExternal", appExternal);
                }
            }

            File filesDir = context.getFilesDir();
            if (filesDir != null) {
                JSONObject appInternal = tryBuildStatJson(filesDir);
                if (appInternal != null) {
                    data.put("appInternal", appInternal);
                }
            }

            StorageManager sm = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            JSONArray volumesJson = new JSONArray();
            if (sm != null) {
                List<StorageVolume> volumes = sm.getStorageVolumes();
                for (StorageVolume vol : volumes) {
                    JSONObject vObj = new JSONObject();
                    vObj.put("description", vol.getDescription(context));
                    vObj.put("state", vol.getState());
                    vObj.put("primary", vol.isPrimary());
                    vObj.put("removable", vol.isRemovable());
                    vObj.put("emulated", vol.isEmulated());
                    if (vol.getUuid() != null) {
                        vObj.put("uuid", vol.getUuid());
                    }
                    volumesJson.put(vObj);
                }
            }
            data.put("volumes", volumesJson);
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @Nullable
    private static JSONObject tryBuildStatJson(@NonNull File path) throws JSONException {
        try {
            return buildStatJson(path);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @NonNull
    private static JSONObject buildStatJson(@NonNull File path) throws JSONException {
        StatFs stat = new StatFs(path.getAbsolutePath());
        long total = stat.getTotalBytes();
        long available = stat.getAvailableBytes();
        long free = stat.getFreeBytes();
        long used = Math.max(0L, total - free);
        double usagePct = total > 0 ? Math.round((used * 1000.0) / total) / 10.0 : 0.0;

        JSONObject obj = new JSONObject();
        obj.put("path", path.getAbsolutePath());
        obj.put("totalBytes", total);
        obj.put("availableBytes", available);
        obj.put("freeBytes", free);
        obj.put("usedBytes", used);
        obj.put("usagePercent", usagePct);
        return obj;
    }
}
