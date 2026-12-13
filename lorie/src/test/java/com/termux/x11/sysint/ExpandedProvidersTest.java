package com.termux.x11.sysint;

import android.app.Application;
import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;

import com.termux.x11.LorieApp;
import com.termux.x11.sysint.providers.CpuInfoProvider;
import com.termux.x11.sysint.providers.DeviceActionsHelper;
import com.termux.x11.sysint.providers.MemoryInfoProvider;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileWriter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = LorieApp.class)
public class ExpandedProvidersTest {
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    private Context context;
    private SystemIntegrationManager manager;
    private SysIntDispatcher dispatcher;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        manager = ((LorieApp) context).getSystemIntegrationManager();
        dispatcher = manager.getDispatcher();
    }

    @Test
    public void cpuInfoProvider_parsesProcAndCpufreqFiles() throws Exception {
        File cpuinfo = tempFolder.newFile("cpuinfo");
        try (FileWriter fw = new FileWriter(cpuinfo)) {
            fw.write("processor\t: 0\nmodel name\t: ARMv8 Test Core\nHardware\t: Qualcomm Test\nFeatures\t: fp asimd\nBogoMIPS\t: 38.40\n");
        }
        File sysCpu = tempFolder.newFolder("sys_cpu");
        File freq0 = new File(sysCpu, "cpu0/cpufreq");
        assertTrue(freq0.mkdirs());
        try (FileWriter fw = new FileWriter(new File(freq0, "scaling_cur_freq"))) {
            fw.write("1800000\n");
        }
        try (FileWriter fw = new FileWriter(new File(freq0, "cpuinfo_max_freq"))) {
            fw.write("2400000\n");
        }

        CpuInfoProvider provider = new CpuInfoProvider(cpuinfo, sysCpu);
        SysIntResult res = provider.getStatus();
        assertTrue(res.ok);
        assertEquals("ARMv8 Test Core", res.data.getString("modelName"));
        assertEquals("Qualcomm Test", res.data.getString("hardware"));
        assertTrue(res.data.getBoolean("procCpuInfoReadable"));
        JSONObject core0 = res.data.getJSONArray("cores").getJSONObject(0);
        assertEquals(1800.0, core0.getDouble("currentFreqMhz"), 0.1);
        assertEquals(2400.0, core0.getDouble("maxFreqMhz"), 0.1);
    }

    @Test
    public void memoryInfoProvider_parsesProcMeminfo() throws Exception {
        File meminfo = tempFolder.newFile("meminfo");
        try (FileWriter fw = new FileWriter(meminfo)) {
            fw.write("MemTotal:        8000000 kB\nBuffers:          102400 kB\nCached:          2048000 kB\nSwapTotal:       1048576 kB\n");
        }
        MemoryInfoProvider provider = new MemoryInfoProvider(context, meminfo);
        SysIntResult res = provider.getStatus();
        assertTrue(res.ok);
        assertTrue(res.data.getBoolean("procMemInfoReadable"));
        assertEquals(100.0, res.data.getDouble("buffersMb"), 0.1);
        assertEquals(2000.0, res.data.getDouble("cachedMb"), 0.1);
    }

    @Test
    public void microphoneProbe_requiresPermissionWhenNotGranted() {
        SysIntResult res = dispatcher.dispatch("microphone.probe", new JSONObject());
        assertFalse(res.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, res.status);
    }

    @Test
    public void dispatcher_handlesExpandedEndpointsAndRoutes() {
        assertTrue(dispatcher.dispatch("display.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("audio.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("usb.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("input.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("camera.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("microphone.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("cpu.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("memory.get", new JSONObject()).ok);

        SysIntResult connDenied = dispatcher.dispatch("connectivity.get", new JSONObject());
        assertFalse(connDenied.ok);
        assertEquals(SysIntStatus.PERMISSION_REQUIRED, connDenied.status);

        org.robolectric.Shadows.shadowOf((Application) context).grantPermissions(
                android.Manifest.permission.ACCESS_NETWORK_STATE,
                android.Manifest.permission.ACCESS_WIFI_STATE
        );
        assertTrue(dispatcher.dispatch("connectivity.get", new JSONObject()).ok);
        assertTrue(dispatcher.dispatch("perf.snapshot", new JSONObject()).ok);

        assertEquals("display.get", SysIntDispatcher.mapHttpRouteToMethod("GET", "/v1/display"));
        assertEquals("audio.get", SysIntDispatcher.mapHttpRouteToMethod("GET", "/v1/audio"));
        assertEquals("usb.get", SysIntDispatcher.mapHttpRouteToMethod("GET", "/v1/usb"));
        assertEquals("input.get", SysIntDispatcher.mapHttpRouteToMethod("GET", "/v1/input"));
        assertEquals("perf.snapshot", SysIntDispatcher.mapHttpRouteToMethod("GET", "/v1/perf"));
        assertEquals("microphone.probe", SysIntDispatcher.mapHttpRouteToMethod("POST", "/v1/microphone/probe"));
    }

    @Test
    public void deviceActions_buildPlayCompliantPickerIntents() {
        Intent doc = DeviceActionsHelper.createDocumentPickerIntent(new String[]{"application/pdf"}, true);
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, doc.getAction());
        assertTrue(doc.hasCategory(Intent.CATEGORY_OPENABLE));
        assertTrue(doc.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false));

        Intent photo = DeviceActionsHelper.createPhotoPickerIntent();
        assertNotNull(photo.getAction());
    }
}
