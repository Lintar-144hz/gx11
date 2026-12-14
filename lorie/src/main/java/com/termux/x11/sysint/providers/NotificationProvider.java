package com.termux.x11.sysint.providers;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.service.notification.StatusBarNotification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.termux.x11.LorieApp;
import com.termux.x11.R;
import com.termux.x11.sysint.SysIntPermissions;
import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicInteger;

public final class NotificationProvider {
    public static final String CHANNEL_ID = "termux_x11_sysint";
    private static final int DEFAULT_BASE_ID = 8000;

    private final Context context;
    private final AtomicInteger nextId = new AtomicInteger(DEFAULT_BASE_ID);

    public NotificationProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    public void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.sysint_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                nm.createNotificationChannel(channel);
            }
        }
    }

    @NonNull
    public SysIntResult getStatusAndList() {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "NotificationManager unavailable");
        }

        JSONObject data = new JSONObject();
        try {
            data.put("notificationsEnabled", NotificationManagerCompat.from(context).areNotificationsEnabled());
            data.put("postNotificationsGranted", SysIntPermissions.hasPostNotificationsPermission(context));
            data.put("channelId", CHANNEL_ID);

            JSONArray activeList = new JSONArray();
            StatusBarNotification[] active = null;
            try {
                active = nm.getActiveNotifications();
            } catch (RuntimeException ignored) {}
            if (active != null) {
                for (StatusBarNotification sbn : active) {
                    JSONObject nObj = new JSONObject();
                    nObj.put("id", sbn.getId());
                    nObj.put("postTimeMs", sbn.getPostTime());
                    nObj.put("ongoing", sbn.isOngoing());
                    nObj.put("isCoreX11ServiceNotification", sbn.getId() == LorieApp.NOTIFICATION_ID);
                    Notification n = sbn.getNotification();
                    if (n != null && n.extras != null) {
                        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
                        CharSequence text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                        if (title != null) nObj.put("title", title.toString());
                        if (text != null) nObj.put("body", text.toString());
                    }
                    activeList.put(nObj);
                }
            }
            data.put("activeNotifications", activeList);
            data.put("activeCount", activeList.length());
        } catch (JSONException ignored) {}

        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult postNotification(
            @Nullable String title,
            @Nullable String body,
            @Nullable Integer requestedId,
            @Nullable String priority,
            boolean ongoing
    ) {
        if ((title == null || title.trim().isEmpty()) && (body == null || body.trim().isEmpty())) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Either title or body must be non-empty");
        }
        if (requestedId != null && requestedId == LorieApp.NOTIFICATION_ID) {
            return SysIntResult.error(
                    SysIntStatus.INVALID_ARGUMENT,
                    "Notification ID " + LorieApp.NOTIFICATION_ID + " is reserved for core Termux:X11 session notification"
            );
        }

        if (!SysIntPermissions.hasPostNotificationsPermission(context)) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "POST_NOTIFICATIONS permission is required on Android 13+",
                    null
            );
        }

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "NotificationManager unavailable");
        }

        ensureChannel();
        int notifId = requestedId != null ? requestedId : nextId.getAndIncrement();
        int compatPriority = mapPriority(priority);

        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_x11_icon)
                .setContentTitle(title != null ? title : context.getString(R.string.lorie_app_name))
                .setContentText(body != null ? body : "")
                .setPriority(compatPriority)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .build();

        try {
            nm.notify(notifId, notification);
        } catch (SecurityException se) {
            return SysIntResult.permissionRequired(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "Notification blocked by OS permission: " + se.getMessage(),
                    null
            );
        }

        JSONObject data = new JSONObject();
        try {
            data.put("id", notifId);
            data.put("channelId", CHANNEL_ID);
            data.put("title", title);
            data.put("body", body);
        } catch (JSONException ignored) {}
        return SysIntResult.ok(data, "Notification posted");
    }

    @NonNull
    public SysIntResult cancelNotification(@Nullable Integer id) {
        if (id == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "id parameter is required");
        }
        if (id == LorieApp.NOTIFICATION_ID) {
            return SysIntResult.error(
                    SysIntStatus.INVALID_ARGUMENT,
                    "Cannot cancel reserved Termux:X11 core notification ID " + LorieApp.NOTIFICATION_ID
            );
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "NotificationManager unavailable");
        }
        nm.cancel(id);
        JSONObject data = new JSONObject();
        try {
            data.put("cancelledId", id);
        } catch (JSONException ignored) {}
        return SysIntResult.ok(data, "Notification cancelled");
    }

    private static int mapPriority(@Nullable String priority) {
        if (priority == null) return NotificationCompat.PRIORITY_DEFAULT;
        switch (priority.toLowerCase()) {
            case "low": return NotificationCompat.PRIORITY_LOW;
            case "high": return NotificationCompat.PRIORITY_HIGH;
            case "min": return NotificationCompat.PRIORITY_MIN;
            default: return NotificationCompat.PRIORITY_DEFAULT;
        }
    }
}
