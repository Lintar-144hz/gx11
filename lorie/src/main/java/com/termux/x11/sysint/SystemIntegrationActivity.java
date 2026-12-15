package com.termux.x11.sysint;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.termux.x11.LorieApp;
import com.termux.x11.MainActivity;
import com.termux.x11.R;
import com.termux.x11.bench.PerfBenchmarkActivity;
import com.termux.x11.perf.ui.PerformanceDashboardActivity;
import com.termux.x11.sysint.providers.DeviceActionsHelper;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public class SystemIntegrationActivity extends AppCompatActivity {
    private static final int REQ_CODE_PERMS = 401;

    private SystemIntegrationManager manager;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sysint-ui-worker");
        t.setDaemon(true);
        return t;
    });

    private SwitchCompat bridgeSwitch;
    private TextView bridgeStatusText;
    private TextView tokenText;
    private TextView snapshotText;
    private TextView brightnessLabel;
    private TextView volumeLabel;
    private SeekBar brightnessSeekBar;
    private SeekBar volumeSeekBar;
    private Button permBluetoothBtn;
    private Button permPhoneBtn;
    private Button permWifiSsidBtn;
    private Button permNotificationsBtn;
    private Button permCameraBtn;
    private Button permMicBtn;
    private Button permWriteSettingsBtn;

    private final ActivityResultLauncher<String[]> documentPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),
            uri -> {
                if (uri != null) {
                    Toast.makeText(this, "Picked: " + uri, Toast.LENGTH_LONG).show();
                }
            }
    );

    private boolean suppressUiCallbacks = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.system_integration_activity);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setTitle(R.string.sysint_title);
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.sysint_scroll), (v, insets) -> {
            Insets sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
            return insets;
        });

        LorieApp app = (LorieApp) getApplication();
        manager = app.getSystemIntegrationManager();

        bridgeSwitch = findViewById(R.id.sysint_bridge_switch);
        bridgeStatusText = findViewById(R.id.sysint_bridge_status_text);
        tokenText = findViewById(R.id.sysint_token_text);
        snapshotText = findViewById(R.id.sysint_snapshot_text);
        brightnessLabel = findViewById(R.id.sysint_brightness_value);
        volumeLabel = findViewById(R.id.sysint_volume_value);
        brightnessSeekBar = findViewById(R.id.sysint_brightness_seekbar);
        volumeSeekBar = findViewById(R.id.sysint_volume_seekbar);

        permBluetoothBtn = findViewById(R.id.sysint_perm_bluetooth);
        permPhoneBtn = findViewById(R.id.sysint_perm_phone);
        permWifiSsidBtn = findViewById(R.id.sysint_perm_wifi_ssid);
        permNotificationsBtn = findViewById(R.id.sysint_perm_notifications);
        permCameraBtn = findViewById(R.id.sysint_perm_camera);
        permMicBtn = findViewById(R.id.sysint_perm_mic);
        permWriteSettingsBtn = findViewById(R.id.sysint_perm_write_settings);

        bridgeSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressUiCallbacks) return;
            app.builtInPrefs.sysintBridgeEnabled.put(isChecked);
            manager.syncBridgeWithPreferences();
            refreshBridgeSection();
            refreshSnapshotAsync();
        });

        findViewById(R.id.sysint_copy_token_button).setOnClickListener(v -> {
            String token = manager.getTokenStore().getOrCreateToken();
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("XENUS SysInt Bearer Token", token));
                Toast.makeText(this, "Bearer token copied to clipboard", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.sysint_rotate_token_button).setOnClickListener(v -> {
            manager.getTokenStore().rotateToken();
            refreshBridgeSection();
            Toast.makeText(this, "Bearer token rotated", Toast.LENGTH_SHORT).show();
        });

        permBluetoothBtn.setOnClickListener(v -> {
            String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? Manifest.permission.BLUETOOTH_CONNECT
                    : Manifest.permission.BLUETOOTH;
            ActivityCompat.requestPermissions(this, new String[]{perm}, REQ_CODE_PERMS);
        });

        permPhoneBtn.setOnClickListener(v ->
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_PHONE_STATE}, REQ_CODE_PERMS));

        permWifiSsidBtn.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityCompat.requestPermissions(
                        this,
                        new String[]{Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION},
                        REQ_CODE_PERMS
                );
            } else {
                ActivityCompat.requestPermissions(
                        this,
                        new String[]{Manifest.permission.ACCESS_FINE_LOCATION},
                        REQ_CODE_PERMS
                );
            }
        });

        permNotificationsBtn.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_CODE_PERMS);
            } else {
                Toast.makeText(this, "Runtime notification permission not required below Android 13", Toast.LENGTH_SHORT).show();
            }
        });

        permCameraBtn.setOnClickListener(v ->
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, REQ_CODE_PERMS));

        permMicBtn.setOnClickListener(v ->
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, REQ_CODE_PERMS));

        permWriteSettingsBtn.setOnClickListener(v -> {
            SysIntResult res = manager.getBrightnessProvider().openWriteSettings();
            if (!res.ok) {
                Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show();
            }
        });

        brightnessSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    brightnessLabel.setText(getString(R.string.sysint_brightness_label) + ": " + progress + "%");
                }
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int target = seekBar.getProgress();
                executor.execute(() -> {
                    SysIntResult res = manager.getBrightnessProvider().setBrightness(target, null, null, "auto");
                    runOnUiThread(() -> {
                        if (!res.ok) {
                            Toast.makeText(SystemIntegrationActivity.this, res.message, Toast.LENGTH_SHORT).show();
                        }
                        refreshSnapshotAsync();
                    });
                });
            }
        });

        volumeSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    volumeLabel.setText(getString(R.string.sysint_volume_media_label) + ": " + progress + "%");
                }
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int target = seekBar.getProgress();
                executor.execute(() -> {
                    SysIntResult res = manager.getVolumeProvider().setVolume("music", null, target, false);
                    runOnUiThread(() -> {
                        if (!res.ok) {
                            Toast.makeText(SystemIntegrationActivity.this, res.message, Toast.LENGTH_SHORT).show();
                        }
                        refreshSnapshotAsync();
                    });
                });
            }
        });

        findViewById(R.id.sysint_test_notification_button).setOnClickListener(v -> executor.execute(() -> {
            SysIntResult res = manager.getNotificationProvider().postNotification(
                    "Termux:X11 System Integration",
                    "XENUS notification channel is active",
                    null,
                    "default",
                    false
            );
            runOnUiThread(() -> {
                Toast.makeText(this, res.ok ? "Test notification sent" : res.message, Toast.LENGTH_SHORT).show();
                refreshSnapshotAsync();
            });
        }));

        findViewById(R.id.sysint_refresh_button).setOnClickListener(v -> refreshSnapshotAsync());

        findViewById(R.id.sysint_pick_file_button).setOnClickListener(v ->
                documentPickerLauncher.launch(new String[]{"*/*"}));

        findViewById(R.id.sysint_screenshot_button).setOnClickListener(v -> {
            MainActivity main = MainActivity.getFocusedOrAnyInstance();
            if (main == null) {
                Toast.makeText(this, "Open Main X11 window first to capture screenshot", Toast.LENGTH_SHORT).show();
                return;
            }
            DeviceActionsHelper.captureLorieScreenshot(main, main.getLorieView(), (file, uri, error) ->
                    runOnUiThread(() -> {
                        if (uri != null) {
                            DeviceActionsHelper.shareUri(this, uri, "image/png", "Share X11 Screenshot");
                        } else {
                            Toast.makeText(this, error != null ? error : "Screenshot failed", Toast.LENGTH_SHORT).show();
                        }
                    }));
        });

        findViewById(R.id.sysint_open_perf_button).setOnClickListener(v -> PerformanceDashboardActivity.launch(this));
        findViewById(R.id.sysint_open_bench_button).setOnClickListener(v -> PerfBenchmarkActivity.launch(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        manager.setActiveActivity(this);
        refreshBridgeSection();
        refreshPermissionsSection();
        refreshSnapshotAsync();
    }

    @Override
    protected void onPause() {
        manager.setActiveActivity(null);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        try {
            executor.awaitTermination(500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshPermissionsSection();
        refreshSnapshotAsync();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void refreshBridgeSection() {
        suppressUiCallbacks = true;
        bridgeSwitch.setChecked(manager.isBridgeEnabled());
        suppressUiCallbacks = false;

        SysIntBridgeServer server = manager.getBridgeServer();
        if (server.isRunning()) {
            bridgeStatusText.setText(getString(R.string.sysint_bridge_status_running, server.getListeningPort()));
        } else {
            bridgeStatusText.setText(getString(R.string.sysint_bridge_status_stopped));
        }

        String token = manager.getTokenStore().getOrCreateToken();
        String masked = token.length() > 12
                ? token.substring(0, 6) + "..." + token.substring(token.length() - 6)
                : token;
        tokenText.setText(getString(R.string.sysint_token_label, masked));
    }

    private void refreshPermissionsSection() {
        permBluetoothBtn.setText(getString(R.string.sysint_grant_bluetooth) +
                (SysIntPermissions.hasBluetoothConnectPermission(this) ? " (OK)" : " (Grant)"));
        permPhoneBtn.setText(getString(R.string.sysint_grant_phone) +
                (SysIntPermissions.hasPhoneStatePermission(this) ? " (OK)" : " (Grant)"));
        permWifiSsidBtn.setText(getString(R.string.sysint_grant_wifi_location) +
                (SysIntPermissions.hasWifiSsidPermission(this) ? " (OK)" : " (Grant)"));
        permNotificationsBtn.setText(getString(R.string.sysint_grant_notifications) +
                (SysIntPermissions.hasPostNotificationsPermission(this) ? " (OK)" : " (Grant)"));
        permCameraBtn.setText(getString(R.string.sysint_grant_camera) +
                (SysIntPermissions.hasCameraPermission(this) ? " (OK)" : " (Grant)"));
        permMicBtn.setText(getString(R.string.sysint_grant_mic) +
                (SysIntPermissions.hasRecordAudioPermission(this) ? " (OK)" : " (Grant)"));
        permWriteSettingsBtn.setText(getString(R.string.sysint_grant_write_settings) +
                (SysIntPermissions.canWriteSystemSettings(this) ? " (OK)" : " (Open Settings)"));
    }

    private void refreshSnapshotAsync() {
        if (executor.isShutdown() || isFinishing() || isDestroyed()) {
            return;
        }
        try {
            executor.execute(() -> {
                if (isFinishing() || isDestroyed()) return;
                SysIntResult snapshot = manager.getSnapshot();
                String formatted;
                try {
                    formatted = snapshot.toJson().toString(2);
                } catch (JSONException e) {
                    formatted = snapshot.toJson().toString();
                }

                int brightnessPct = snapshot.data.optJSONObject("brightness") != null
                        ? snapshot.data.optJSONObject("brightness").optJSONObject("data") != null
                        ? snapshot.data.optJSONObject("brightness").optJSONObject("data").optInt("systemBrightnessPercent", 50)
                        : 50
                        : 50;

                int mediaVolPct = 50;
                JSONObject volObj = snapshot.data.optJSONObject("volume");
                if (volObj != null && volObj.optJSONObject("data") != null) {
                    JSONObject streams = volObj.optJSONObject("data").optJSONObject("streams");
                    if (streams != null && streams.optJSONObject("music") != null) {
                        mediaVolPct = streams.optJSONObject("music").optInt("percent", 50);
                    }
                }

                final String finalFormatted = formatted;
                final int finalBrightness = Math.max(0, Math.min(100, brightnessPct));
                final int finalVolume = Math.max(0, Math.min(100, mediaVolPct));

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    brightnessSeekBar.setProgress(finalBrightness);
                    brightnessLabel.setText(getString(R.string.sysint_brightness_label) + ": " + finalBrightness + "%");
                    volumeSeekBar.setProgress(finalVolume);
                    volumeLabel.setText(getString(R.string.sysint_volume_media_label) + ": " + finalVolume + "%");
                    snapshotText.setText(finalFormatted);
                });
            });
        } catch (RejectedExecutionException ignored) {}
    }

    public static void launch(@NonNull Context context) {
        Intent intent = new Intent(context, SystemIntegrationActivity.class);
        context.startActivity(intent);
    }
}
