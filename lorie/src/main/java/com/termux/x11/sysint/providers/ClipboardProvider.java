package com.termux.x11.sysint.providers;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class ClipboardProvider {
    private final Context context;

    public ClipboardProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult getClipboard() {
        try {
            return runOnMainSync(() -> {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) {
                    return SysIntResult.error(SysIntStatus.UNSUPPORTED, "ClipboardManager unavailable");
                }
                JSONObject data = new JSONObject();
                try {
                    boolean hasClip = cm.hasPrimaryClip();
                    data.put("hasClip", hasClip);

                    ClipDescription desc = cm.getPrimaryClipDescription();
                    if (desc != null) {
                        data.put("label", desc.getLabel() != null ? desc.getLabel().toString() : JSONObject.NULL);
                        if (desc.getMimeTypeCount() > 0) {
                            data.put("mimeType", desc.getMimeType(0));
                        }
                    }

                    ClipData clip = cm.getPrimaryClip();
                    if (clip == null || clip.getItemCount() == 0) {
                        data.put("readable", !hasClip);
                        data.put("text", JSONObject.NULL);
                        if (hasClip) {
                            data.put("restrictionReason", "Clipboard read restricted while app does not have input focus (Android 10+)");
                        }
                    } else {
                        CharSequence text = clip.getItemAt(0).coerceToText(context);
                        data.put("readable", true);
                        data.put("text", text != null ? text.toString() : "");
                    }
                } catch (SecurityException se) {
                    return SysIntResult.error(
                            SysIntStatus.RESTRICTED_BY_OS,
                            "Clipboard read restricted by OS: " + se.getMessage(),
                            data
                    );
                } catch (JSONException ignored) {}

                return SysIntResult.ok(data);
            });
        } catch (Exception e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Failed to read clipboard: " + e.getMessage());
        }
    }

    @NonNull
    public SysIntResult setClipboard(@Nullable String text, @Nullable String label) {
        if (text == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "text parameter is required");
        }
        try {
            return runOnMainSync(() -> {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) {
                    return SysIntResult.error(SysIntStatus.UNSUPPORTED, "ClipboardManager unavailable");
                }
                String clipLabel = (label == null || label.isEmpty()) ? "termux-x11-sysint" : label;
                cm.setPrimaryClip(ClipData.newPlainText(clipLabel, text));

                JSONObject data = new JSONObject();
                try {
                    data.put("length", text.length());
                    data.put("label", clipLabel);
                } catch (JSONException ignored) {}
                return SysIntResult.ok(data, "Clipboard updated");
            });
        } catch (Exception e) {
            return SysIntResult.error(SysIntStatus.ERROR, "Failed to update clipboard: " + e.getMessage());
        }
    }

    private static <T> T runOnMainSync(@NonNull Callable<T> task) throws Exception {
        Looper mainLooper = Looper.getMainLooper();
        if (mainLooper == null || Looper.myLooper() == mainLooper) {
            return task.call();
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> resultRef = new AtomicReference<>();
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        new Handler(mainLooper).post(() -> {
            try {
                resultRef.set(task.call());
            } catch (Exception e) {
                errorRef.set(e);
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(2, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for main looper");
        }
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
        return resultRef.get();
    }
}
