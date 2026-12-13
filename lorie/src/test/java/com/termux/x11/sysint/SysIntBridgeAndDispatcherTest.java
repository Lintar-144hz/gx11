package com.termux.x11.sysint;

import android.app.Application;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.Bundle;

import androidx.appcompat.widget.SwitchCompat;
import androidx.test.core.app.ApplicationProvider;

import com.termux.x11.IRemoteCmdImterface;
import com.termux.x11.LorieApp;
import com.termux.x11.R;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = LorieApp.class)
public class SysIntBridgeAndDispatcherTest {
    private LorieApp app;
    private SystemIntegrationManager manager;
    private SysIntBridgeServer bridge;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        manager = app.getSystemIntegrationManager();
        bridge = manager.getBridgeServer();

        Intent batteryIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);
        batteryIntent.putExtra(BatteryManager.EXTRA_LEVEL, 88);
        batteryIntent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        batteryIntent.putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
        app.sendStickyBroadcast(batteryIntent);
    }

    @After
    public void tearDown() {
        manager.shutdown();
    }

    @Test
    public void tokenStore_generatesValidatesAndRotatesToken() {
        SysIntTokenStore store = manager.getTokenStore();
        String t1 = store.getOrCreateToken();
        assertTrue(t1.length() >= 64);
        assertTrue(store.isValidToken(t1));
        assertFalse(store.isValidToken("wrong-token"));
        assertFalse(store.isValidToken(""));
        assertFalse(store.isValidToken(null));

        String t2 = store.rotateToken();
        assertNotEquals(t1, t2);
        assertFalse(store.isValidToken(t1));
        assertTrue(store.isValidToken(t2));
    }

    @Test
    public void dispatcher_enforcesPreferencePoliciesAndHandlesUnknownMethods() {
        SysIntDispatcher dispatcher = manager.getDispatcher();

        SysIntResult caps = dispatcher.dispatch("system.capabilities", null);
        assertTrue(caps.ok);
        assertEquals(1, caps.data.optInt("apiVersion"));

        SysIntResult unknown = dispatcher.dispatch("unknown.method", null);
        assertFalse(unknown.ok);
        assertEquals(SysIntStatus.UNSUPPORTED, unknown.status);

        // Disable clipboard & writes in prefs
        app.builtInPrefs.sysintAllowSystemWrites.put(false);
        app.builtInPrefs.sysintExposeClipboard.put(false);
        app.builtInPrefs.sysintExposeSensors.put(false);

        SysIntResult volDenied = dispatcher.dispatch("volume.set", new JSONObject());
        assertFalse(volDenied.ok);
        assertEquals(SysIntStatus.RESTRICTED_BY_OS, volDenied.status);

        SysIntResult clipDenied = dispatcher.dispatch("clipboard.get", null);
        assertFalse(clipDenied.ok);
        assertEquals(SysIntStatus.RESTRICTED_BY_OS, clipDenied.status);

        SysIntResult sensorsDenied = dispatcher.dispatch("sensors.list", null);
        assertFalse(sensorsDenied.ok);
        assertEquals(SysIntStatus.RESTRICTED_BY_OS, sensorsDenied.status);
    }

    @Test
    public void bridgeServer_servesAuthenticatedHttpAndNdjsonOverLoopback() throws Exception {
        String token = manager.getTokenStore().getOrCreateToken();
        bridge.start(0);
        int port = bridge.getListeningPort();
        assertTrue(bridge.isRunning());
        assertTrue(port > 0);

        // 1. Health endpoint succeeds
        HttpURLConnection healthConn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/v1/health").openConnection();
        assertEquals(200, healthConn.getResponseCode());
        healthConn.disconnect();

        // 2. Unauthenticated request rejected with 401
        HttpURLConnection unauthConn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/v1/battery").openConnection();
        assertEquals(401, unauthConn.getResponseCode());
        unauthConn.disconnect();

        // 3. Authenticated HTTP GET /v1/battery
        HttpURLConnection authConn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/v1/battery").openConnection();
        authConn.setRequestProperty("Authorization", "Bearer " + token);
        assertEquals(200, authConn.getResponseCode());
        String httpBody = readAll(authConn.getInputStream());
        authConn.disconnect();
        JSONObject batteryResp = new JSONObject(httpBody);
        assertTrue(batteryResp.optBoolean("ok"));
        assertEquals(88, batteryResp.getJSONObject("data").optInt("percentage"));

        // 4. Authenticated HTTP POST /v1/rpc
        HttpURLConnection rpcConn = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/v1/rpc").openConnection();
        rpcConn.setRequestMethod("POST");
        rpcConn.setDoOutput(true);
        rpcConn.setRequestProperty("Authorization", "Bearer " + token);
        rpcConn.setRequestProperty("Content-Type", "application/json");
        try (OutputStream os = rpcConn.getOutputStream()) {
            os.write("{\"method\":\"storage.get\",\"params\":{}}".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(200, rpcConn.getResponseCode());
        JSONObject rpcResp = new JSONObject(readAll(rpcConn.getInputStream()));
        assertTrue(rpcResp.optBoolean("ok"));
        assertTrue(rpcResp.getJSONObject("data").has("internal"));
        rpcConn.disconnect();

        // 5. NDJSON RPC socket mode (valid + invalid token)
        try (Socket socket = new Socket("127.0.0.1", port)) {
            OutputStream out = socket.getOutputStream();
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            out.write(("{\"id\":\"1\",\"token\":\"bad\",\"method\":\"battery.get\"}\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            JSONObject badLine = new JSONObject(in.readLine());
            assertEquals("1", badLine.optString("id"));
            assertFalse(badLine.optBoolean("ok"));
            assertEquals("UNAUTHORIZED", badLine.optString("status"));

            out.write(("{\"id\":\"2\",\"token\":\"" + token + "\",\"method\":\"battery.get\"}\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            JSONObject okLine = new JSONObject(in.readLine());
            assertEquals("2", okLine.optString("id"));
            assertTrue(okLine.optBoolean("ok"));
            assertEquals(88, okLine.getJSONObject("data").optInt("percentage"));
        }
    }

    @Test
    public void receiver_enforcesTokenAndDispatchesViaRemoteBinder() throws Exception {
        String token = manager.getTokenStore().getOrCreateToken();
        SysIntReceiver receiver = new SysIntReceiver();

        CountDownLatch unauthLatch = new CountDownLatch(1);
        AtomicInteger unauthCode = new AtomicInteger(-1);
        AtomicReference<String> unauthOut = new AtomicReference<>();

        Intent badIntent = new Intent(SysIntReceiver.ACTION_SYSINT_REQUEST);
        Bundle badBundle = new Bundle();
        badBundle.putBinder(null, new IRemoteCmdImterface.Stub() {
            @Override
            public void exit(int code, String output) {
                unauthCode.set(code);
                unauthOut.set(output);
                unauthLatch.countDown();
            }
        });
        badIntent.putExtra(null, badBundle);
        badIntent.putExtra(SysIntReceiver.EXTRA_METHOD, "battery.get");
        badIntent.putExtra(SysIntReceiver.EXTRA_TOKEN, "invalid");

        receiver.onReceive(app, badIntent);
        assertTrue(unauthLatch.await(2, TimeUnit.SECONDS));
        assertEquals(1, unauthCode.get());
        assertEquals("UNAUTHORIZED", new JSONObject(unauthOut.get()).optString("status"));

        CountDownLatch okLatch = new CountDownLatch(1);
        AtomicInteger okCode = new AtomicInteger(-1);
        AtomicReference<String> okOut = new AtomicReference<>();

        Intent okIntent = new Intent(SysIntReceiver.ACTION_SYSINT_REQUEST);
        Bundle okBundle = new Bundle();
        okBundle.putBinder(null, new IRemoteCmdImterface.Stub() {
            @Override
            public void exit(int code, String output) {
                okCode.set(code);
                okOut.set(output);
                okLatch.countDown();
            }
        });
        okIntent.putExtra(null, okBundle);
        okIntent.putExtra(SysIntReceiver.EXTRA_METHOD, "battery.get");
        okIntent.putExtra(SysIntReceiver.EXTRA_TOKEN, token);

        receiver.onReceive(app, okIntent);
        assertTrue(okLatch.await(2, TimeUnit.SECONDS));
        assertEquals(0, okCode.get());
        JSONObject parsed = new JSONObject(okOut.get());
        assertTrue(parsed.optBoolean("ok"));
        assertEquals(88, parsed.getJSONObject("data").optInt("percentage"));
    }

    @Test
    public void systemIntegrationActivity_rendersAndTogglesBridge() {
        ActivityController<SystemIntegrationActivity> controller =
                Robolectric.buildActivity(SystemIntegrationActivity.class).create().start().resume();
        SystemIntegrationActivity activity = controller.get();
        SwitchCompat bridgeSwitch = activity.findViewById(R.id.sysint_bridge_switch);
        assertFalse(bridgeSwitch.isChecked());
        bridgeSwitch.performClick();
        assertTrue(bridgeSwitch.isChecked());
        assertTrue(manager.isBridgeEnabled());
        assertTrue(bridge.isRunning());
        controller.pause().stop().destroy();
    }

    private static String readAll(java.io.InputStream is) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        return sb.toString();
    }
}
