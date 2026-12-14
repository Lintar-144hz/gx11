package com.termux.x11.sysint.providers;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.PixelCopy;
import android.view.SurfaceView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.termux.x11.BuildConfig;
import com.termux.x11.LorieView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class DeviceActionsHelper {
    public interface ScreenshotCallback {
        void onComplete(@Nullable File savedFile, @Nullable Uri contentUri, @Nullable String error);
    }

    private DeviceActionsHelper() {}

    @NonNull
    public static Intent createDocumentPickerIntent(@Nullable String[] mimeTypes, boolean allowMultiple) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        if (mimeTypes != null && mimeTypes.length > 0) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        }
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple);
        return intent;
    }

    @NonNull
    public static Intent createPhotoPickerIntent() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return new Intent(MediaStore.ACTION_PICK_IMAGES);
        }
        return createDocumentPickerIntent(new String[]{"image/*"}, false);
    }

    public static void shareText(@NonNull Context context, @NonNull String subject, @NonNull String text) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, subject);
        share.putExtra(Intent.EXTRA_TEXT, text);
        Intent chooser = Intent.createChooser(share, subject);
        if (!(context instanceof Activity)) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(chooser);
        } catch (android.content.ActivityNotFoundException | SecurityException ignored) {}
    }

    public static void shareUri(@NonNull Context context, @NonNull Uri uri, @NonNull String mimeType, @NonNull String title) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType(mimeType);
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(share, title);
        if (!(context instanceof Activity)) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(chooser);
        } catch (android.content.ActivityNotFoundException | SecurityException ignored) {}
    }

    @NonNull
    public static Uri getUriForFile(@NonNull Context context, @NonNull File file) {
        String authority = BuildConfig.APPLICATION_ID + ".fileprovider";
        return FileProvider.getUriForFile(context, authority, file);
    }

    public static void captureLorieScreenshot(
            @NonNull Activity activity,
            @Nullable LorieView lorieView,
            @NonNull ScreenshotCallback callback
    ) {
        Handler mainHandler = new Handler(Looper.getMainLooper());
        SurfaceView surfaceView = lorieView != null ? lorieView.getPictureSurfaceView() : null;

        if (surfaceView != null && surfaceView.getWidth() > 0 && surfaceView.getHeight() > 0
                && surfaceView.getHolder() != null && surfaceView.getHolder().getSurface() != null
                && surfaceView.getHolder().getSurface().isValid()) {
            Bitmap bitmap = Bitmap.createBitmap(surfaceView.getWidth(), surfaceView.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(surfaceView, bitmap, copyResult -> {
                    if (copyResult == PixelCopy.SUCCESS) {
                        saveBitmapAndNotify(activity, bitmap, callback);
                    } else {
                        bitmap.recycle();
                        captureWindowFallback(activity, mainHandler, callback);
                    }
                }, mainHandler);
                return;
            } catch (IllegalArgumentException ignored) {
                bitmap.recycle();
            }
        }
        captureWindowFallback(activity, mainHandler, callback);
    }

    private static void captureWindowFallback(
            @NonNull Activity activity,
            @NonNull Handler mainHandler,
            @NonNull ScreenshotCallback callback
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity.getWindow() != null
                && activity.getWindow().getDecorView().getWidth() > 0
                && activity.getWindow().getDecorView().getHeight() > 0) {
            int w = activity.getWindow().getDecorView().getWidth();
            int h = activity.getWindow().getDecorView().getHeight();
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(activity.getWindow(), bitmap, copyResult -> {
                    if (copyResult == PixelCopy.SUCCESS) {
                        saveBitmapAndNotify(activity, bitmap, callback);
                    } else {
                        bitmap.recycle();
                        callback.onComplete(null, null, "PixelCopy failed with code " + copyResult);
                    }
                }, mainHandler);
                return;
            } catch (IllegalArgumentException e) {
                bitmap.recycle();
                callback.onComplete(null, null, "Screenshot unavailable: " + e.getMessage());
                return;
            }
        }
        callback.onComplete(null, null, "No valid active surface or window available for screenshot");
    }

    private static void saveBitmapAndNotify(
            @NonNull Context context,
            @NonNull Bitmap bitmap,
            @NonNull ScreenshotCallback callback
    ) {
        File dir = new File(context.getCacheDir(), "screenshots");
        if (!dir.exists() && !dir.mkdirs()) {
            bitmap.recycle();
            callback.onComplete(null, null, "Failed to create screenshot cache directory");
            return;
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File outFile = new File(dir, "termux_x11_" + ts + ".png");
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            Uri uri = getUriForFile(context, outFile);
            callback.onComplete(outFile, uri, null);
        } catch (IOException | IllegalArgumentException e) {
            callback.onComplete(null, null, "Failed to save screenshot: " + e.getMessage());
        } finally {
            bitmap.recycle();
        }
    }
}
