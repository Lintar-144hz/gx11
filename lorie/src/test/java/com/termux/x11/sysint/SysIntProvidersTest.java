package com.termux.x11.sysint;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import androidx.test.core.app.ApplicationProvider;

import com.termux.x11.LorieApp;
import com.termux.x11.sysint.providers.BatteryProvider;
import com.termux.x11.sysint.providers.BluetoothProvider;
import com.termux.x11.sysint.providers.BrightnessProvider;
import com.termux.x11.sysint.providers.ClipboardProvider;
import com.termux.x11.sysint.providers.MobileNetworkProvider;
import com.termux.x11.sysint.providers.NotificationProvider;
import com.termux.x11.sysint.providers.SensorProvider;
import com.termux.x11.sysint.providers.StorageProvider;
import com.termux.x11.sysint.providers.VolumeProvider;
import com.termux.x11.sysint.providers.WifiProvider;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = LorieApp.class)
public class SysIntProvidersTest {
    private Application app;
    private ShadowApplication shadowApp;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        shadowApp = Shadows.shadowOf(app);
        ShadowPackageManager shadowPm = Shadows.shadowOf(app.getPackageManager());
        shadowPm.setSystemFeature(PackageManager.FEATURE_WIFI, true);
        shadowPm.setSystemFeature(PackageManager.FEATURE_BLUETOOTH, true);
        shadowPm.setSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE, true);
        shadowPm.setSystemFeature(PackageManager.FEATURE_TELEPHONY, true);
    }

    @Test
    public void batteryProvider_readsStickyBatteryIntent() {
        Intent batteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        batteryIntent.putExtra(BatteryManager.EXTRA_LEVEL, 76);
        batteryIntent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        batteryIntent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING);
        batteryIntent.putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB);
        batteryIntent.putExtra(BatteryManager.EXTRA_TEMPERATURE, 315);
        batteryIntent.putExtra(BatteryManager.EXTRA_VOLTAGE, 4120);
        batteryIntent.putExtra(BatteryManager.EXTRA_TECHNOLOGY, "Li-ion");
        app.sendStickyBroadcast(batteryIntent);

        BatteryProvider provider = new BatteryProvider(app);
        SysIntResult res = provider.getStatus();

        assertTrue(res.ok);
        assertEquals(76, res.data.optInt("percentage"));
        assertEquals("charging", res.data.optString("status"));
        assertEquals("usb", res.data.optString("plugged"));
        assertTrue(res.data.optBoolean("charging"));
        assertEquals(31.5, res.data.optDouble("temperatureCelsius"), 0.01);
        assertEquals(4120, res.data.optInt("voltageMv"));
        assertEquals("Li-ion", res.data.optString("technology"));
    }

    @Test
    public void storageProvider_returnsInternalStatsWithoutStoragePermissions() {
        StorageProvider provider = new StorageProvider(app);
        SysIntResult res = provider.getStatus();

        assertTrue(res.ok);
        assertTrue(res.data.has("internal"));
        JSONObject internal = res.data.optJSONObject("internal");
        assertNotNull(internal);
        assertTrue(internal.optLong("totalBytes") >= 0);
        assertTrue(res.data.has("volumes"));
    }

    @Test
    public void wifiProvider_enforcesPermissionsAndReportsWifiState() {
        WifiProvider provider = new WifiProvider(app);
        SysIntResult denied = provider.getStatus();
        assertFalse(denied.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, denied.status);

        shadowApp.grantPermissions(
                Manifest.permission.ACCESS_WIFI_STATE,
                Manifest.permission.ACCESS_NETWORK_STATE
        );
        WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        wm.setWifiEnabled(true);

        SysIntResult okNoLocation = provider.getStatus();
        assertTrue(okNoLocation.ok);
        assertTrue(okNoLocation.data.optBoolean("enabled"));
        assertFalse(okNoLocation.data.optBoolean("ssidPermissionGranted"));
        assertTrue(okNoLocation.data.isNull("ssid"));
    }

    @Test
    public void bluetoothProvider_enforcesBluetoothConnectOnApi34() {
        BluetoothProvider provider = new BluetoothProvider(app);
        SysIntResult denied = provider.getStatus();
        assertFalse(denied.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, denied.status);
        assertEquals(Manifest.permission.BLUETOOTH_CONNECT, denied.missingPermission);

        shadowApp.grantPermissions(Manifest.permission.BLUETOOTH_CONNECT);
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter != null) {
            Shadows.shadowOf(adapter).setEnabled(true);
            adapter.setName("Pixel-BT");
        }

        SysIntResult granted = provider.getStatus();
        assertTrue(granted.ok);
        assertTrue(granted.data.optBoolean("bluetoothConnectGranted"));
        if (adapter != null) {
            assertEquals("Pixel-BT", granted.data.optString("name"));
        }
    }

    @Test
    public void mobileNetworkProvider_enforcesNetworkAndPhoneStatePermissions() {
        MobileNetworkProvider provider = new MobileNetworkProvider(app);
        SysIntResult denied = provider.getStatus();
        assertFalse(denied.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, denied.status);
        assertEquals(Manifest.permission.ACCESS_NETWORK_STATE, denied.missingPermission);

        shadowApp.grantPermissions(Manifest.permission.ACCESS_NETWORK_STATE);
        TelephonyManager tm = (TelephonyManager) app.getSystemService(Context.TELEPHONY_SERVICE);
        Shadows.shadowOf(tm).setNetworkOperatorName("TestCarrier");

        SysIntResult partial = provider.getStatus();
        assertTrue(partial.ok);
        assertEquals("TestCarrier", partial.data.optString("networkOperatorName"));
        assertFalse(partial.data.optBoolean("readPhoneStateGranted"));
        assertTrue(partial.data.isNull("dataNetworkType"));

        shadowApp.grantPermissions(Manifest.permission.READ_PHONE_STATE);
        SysIntResult full = provider.getStatus();
        assertTrue(full.ok);
        assertTrue(full.data.optBoolean("readPhoneStateGranted"));
    }

    @Test
    public void brightnessProvider_handlesPermissionsAndWindowFallback() {
        Settings.System.putInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        Settings.System.putInt(
                app.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        );
        AppOpsManager appOps = (AppOpsManager) app.getSystemService(Context.APP_OPS_SERVICE);
        Shadows.shadowOf(appOps).setMode(
                AppOpsManager.OPSTR_WRITE_SETTINGS,
                android.os.Process.myUid(),
                app.getPackageName(),
                AppOpsManager.MODE_ERRORED
        );

        BrightnessProvider provider = new BrightnessProvider(app);
        SysIntResult read = provider.getStatus();
        assertTrue(read.ok);
        assertEquals(128, read.data.optInt("systemBrightness255"));
        assertEquals("manual", read.data.optString("mode"));

        if (!Settings.System.canWrite(app)) {
            SysIntResult blocked = provider.setBrightness(80, null, null, "system");
            assertFalse(blocked.ok);
            assertEquals(SysIntStatus.PERMISSION_REQUIRED, blocked.status);

            // Attach activity window for window-level fallback
            Activity activity = Robolectric.buildActivity(Activity.class).create().resume().get();
            provider.setActiveActivity(activity);
            SysIntResult windowSet = provider.setBrightness(60, null, null, "auto");
            assertTrue(windowSet.ok);
            assertEquals("window", windowSet.data.optString("appliedScope"));
            assertEquals(60, windowSet.data.optInt("windowBrightnessPercent"));
        }

        // Grant WRITE_SETTINGS -> writes system brightness
        shadowApp.grantPermissions(Manifest.permission.WRITE_SETTINGS);
        Shadows.shadowOf(appOps).setMode(
                AppOpsManager.OPSTR_WRITE_SETTINGS,
                android.os.Process.myUid(),
                app.getPackageName(),
                AppOpsManager.MODE_ALLOWED
        );
        if (Settings.System.canWrite(app)) {
            SysIntResult sysSet = provider.setBrightness(90, null, null, "system");
            assertTrue(sysSet.ok);
            assertEquals("system", sysSet.data.optString("appliedScope"));
            assertEquals(230, Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1));
        }
    }

    @Test
    public void volumeProvider_readsSetsAndValidatesStreams() {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

        VolumeProvider provider = new VolumeProvider(app);
        SysIntResult setRes = provider.setVolume("music", null, 50, false);
        assertTrue(setRes.ok);
        int expected = Math.round(maxMusic * 0.5f);
        assertEquals(expected, am.getStreamVolume(AudioManager.STREAM_MUSIC));

        SysIntResult invalidStream = provider.setVolume("nonexistent", 5, null, false);
        assertFalse(invalidStream.ok);
        assertEquals(SysIntStatus.INVALID_ARGUMENT, invalidStream.status);

        SysIntResult invalidRange = provider.setVolume("music", null, 150, false);
        assertFalse(invalidRange.ok);
        assertEquals(SysIntStatus.INVALID_ARGUMENT, invalidRange.status);
    }

    @Test
    public void clipboardProvider_roundTripsPlainText() {
        ClipboardProvider provider = new ClipboardProvider(app);
        SysIntResult setRes = provider.setClipboard("hello-xenus", "test");
        assertTrue(setRes.ok);

        SysIntResult getRes = provider.getClipboard();
        assertTrue(getRes.ok);
        assertTrue(getRes.data.optBoolean("hasClip"));
        assertTrue(getRes.data.optBoolean("readable"));
        assertEquals("hello-xenus", getRes.data.optString("text"));
    }

    @Test
    public void notificationProvider_respectsPermissionAndReservedCoreId() {
        NotificationProvider provider = new NotificationProvider(app);

        SysIntResult denied = provider.postNotification("XENUS", "Battery low", null, "default", false);
        assertFalse(denied.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, denied.status);
        assertEquals(Manifest.permission.POST_NOTIFICATIONS, denied.missingPermission);

        shadowApp.grantPermissions(Manifest.permission.POST_NOTIFICATIONS);

        SysIntResult reserved = provider.postNotification("XENUS", "Overlap", LorieApp.NOTIFICATION_ID, "default", false);
        assertFalse(reserved.ok);
        assertEquals(SysIntStatus.INVALID_ARGUMENT, reserved.status);

        SysIntResult posted = provider.postNotification("XENUS", "Connected", 8123, "high", false);
        assertTrue(posted.ok);
        assertEquals(8123, posted.data.optInt("id"));

        SysIntResult list = provider.getStatusAndList();
        assertTrue(list.ok);
        assertTrue(list.data.optInt("activeCount") >= 1);

        SysIntResult cancelled = provider.cancelNotification(8123);
        assertTrue(cancelled.ok);
    }

    @Test
    public void sensorProvider_listsSensorsAndHandlesUnsupportedType() {
        SensorProvider provider = new SensorProvider(app);
        SysIntResult listRes = provider.listSensors();
        assertTrue(listRes.ok);
        assertTrue(listRes.data.has("sensors"));

        SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        if (sm.getDefaultSensor(Sensor.TYPE_LIGHT) == null) {
            SysIntResult unsupported = provider.readSingleSample(Sensor.TYPE_LIGHT, 150);
            assertFalse(unsupported.ok);
            assertEquals(SysIntStatus.UNSUPPORTED, unsupported.status);
        }
    }
}
