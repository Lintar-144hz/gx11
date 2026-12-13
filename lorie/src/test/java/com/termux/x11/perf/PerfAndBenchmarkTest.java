package com.termux.x11.perf;

import androidx.test.core.app.ApplicationProvider;

import com.termux.x11.LorieApp;
import com.termux.x11.bench.PerfBenchmarkRunner;
import com.termux.x11.overlay.PerfOverlayController;
import com.termux.x11.overlay.PerfOverlayView;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileWriter;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = LorieApp.class)
public class PerfAndBenchmarkTest {
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void procStatReader_computesCpuUtilizationDelta() throws Exception {
        File statFile = tempFolder.newFile("stat");
        try (FileWriter fw = new FileWriter(statFile)) {
            fw.write("cpu  100 0 100 800 0 0 0 0\n");
            fw.write("cpu0 50 0 50 400 0 0 0 0\n");
        }
        ProcStatReader reader = new ProcStatReader(statFile);
        ProcStatReader.CpuSample first = reader.sample(1);
        assertTrue(first.readable);
        assertEquals(0f, first.totalPercent, 0.01f);

        // Second sample: +50 user + 50 system + 100 idle => 50% busy
        try (FileWriter fw = new FileWriter(statFile)) {
            fw.write("cpu  150 0 150 900 0 0 0 0\n");
            fw.write("cpu0 75 0 75 450 0 0 0 0\n");
        }
        ProcStatReader.CpuSample second = reader.sample(1);
        assertTrue(second.readable);
        assertEquals(50f, second.totalPercent, 0.1f);
        assertEquals(50f, second.perCorePercent[0], 0.1f);
    }

    @Test
    public void procStatReader_handlesUnreadableFileGracefully() {
        File missing = new File(tempFolder.getRoot(), "nonexistent_stat");
        ProcStatReader reader = new ProcStatReader(missing);
        ProcStatReader.CpuSample sample = reader.sample(4);
        assertFalse(sample.readable);
        assertEquals(-1f, sample.totalPercent, 0.01f);
        assertEquals(4, sample.perCorePercent.length);
    }

    @Test
    public void sysfsReader_parsesThermalZonesAndDetectsProcRestriction() throws Exception {
        File thermalDir = tempFolder.newFolder("thermal");
        File z0 = new File(thermalDir, "thermal_zone0");
        assertTrue(z0.mkdirs());
        try (FileWriter fw = new FileWriter(new File(z0, "type"))) {
            fw.write("cpu-0-0\n");
        }
        try (FileWriter fw = new FileWriter(new File(z0, "temp"))) {
            fw.write("43500\n");
        }

        List<PerfSnapshot.ThermalZoneSample> zones = SysfsHardwareReader.readThermalZones(thermalDir);
        assertEquals(1, zones.size());
        assertEquals("cpu-0-0", zones.get(0).type);
        assertEquals(43.5, zones.get(0).tempCelsius, 0.01);

        File fakeProc = tempFolder.newFolder("fake_proc");
        SysfsHardwareReader.ProcessScanResult scan = SysfsHardwareReader.scanVisibleProcesses(fakeProc, 9999, 12.5f);
        assertTrue(scan.crossUidRestricted);
        assertFalse(scan.entries.isEmpty());
        assertEquals("android_app", scan.entries.get(0).scope);
    }

    @Test
    public void perfEngineAndHistory_sampleAndPreserveBoundedSeries() {
        LorieApp app = ApplicationProvider.getApplicationContext();
        PerfMonitorEngine engine = app.getPerfMonitorEngine();
        PerfSnapshot s1 = engine.sampleNow();
        PerfSnapshot s2 = engine.sampleNow();
        assertNotNull(s1);
        assertNotNull(s2);
        JSONObject json = s2.toJson();
        assertTrue(json.has("cpu"));
        assertTrue(json.has("ram"));
        assertTrue(json.has("fps"));
        assertTrue(json.has("gpu"));
        assertTrue(json.has("thermal"));
        assertTrue(json.has("processes"));

        PerfHistoryBuffer buf = engine.getHistoryBuffer();
        assertEquals(2, buf.getRamSeries().length);
    }

    @Test
    public void overlayPrefs_defaultDisabledAndConfigClamped() {
        LorieApp app = ApplicationProvider.getApplicationContext();
        assertFalse(app.builtInPrefs.perfOverlayEnabled.get());
        PerfOverlayView.Config cfg = PerfOverlayController.readConfig(app.builtInPrefs);
        assertTrue(cfg.compact);
        assertEquals(0.8f, cfg.alpha, 0.02f);
        assertTrue(cfg.showCpu && cfg.showRam && cfg.showFps && cfg.showTemp && cfg.showBattery);
    }

    @Test
    public void benchmarkStats_computeExactPercentilesAndStddev() {
        PerfBenchmarkRunner.Stats stats = PerfBenchmarkRunner.computeStats(new double[]{10.0, 20.0, 30.0, 40.0, 50.0});
        assertEquals(5, stats.count);
        assertEquals(10.0, stats.min, 0.001);
        assertEquals(30.0, stats.avg, 0.001);
        assertEquals(50.0, stats.max, 0.001);
        assertEquals(50.0, stats.p95, 0.001);
        assertTrue(stats.stddev > 14.0 && stats.stddev < 14.2);
    }

    @Test
    public void performanceShortcut_matchesCtrlPOnly() {
        android.view.KeyEvent ctrlP = new android.view.KeyEvent(
                0L, 0L, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_P, 0,
                android.view.KeyEvent.META_CTRL_ON | android.view.KeyEvent.META_CTRL_LEFT_ON
        );
        assertTrue(com.termux.x11.MainActivity.isPerformanceShortcut(ctrlP, false));

        android.view.KeyEvent plainP = new android.view.KeyEvent(
                0L, 0L, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_P, 0, 0
        );
        assertFalse(com.termux.x11.MainActivity.isPerformanceShortcut(plainP, false));
        assertTrue(com.termux.x11.MainActivity.isPerformanceShortcut(plainP, true));

        android.view.KeyEvent ctrlShiftP = new android.view.KeyEvent(
                0L, 0L, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_P, 0,
                android.view.KeyEvent.META_CTRL_ON | android.view.KeyEvent.META_SHIFT_ON
        );
        assertFalse(com.termux.x11.MainActivity.isPerformanceShortcut(ctrlShiftP, false));

        android.view.KeyEvent ctrlAltP = new android.view.KeyEvent(
                0L, 0L, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_P, 0,
                android.view.KeyEvent.META_CTRL_ON | android.view.KeyEvent.META_ALT_ON
        );
        assertFalse(com.termux.x11.MainActivity.isPerformanceShortcut(ctrlAltP, false));

        android.view.KeyEvent ctrlA = new android.view.KeyEvent(
                0L, 0L, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_A, 0,
                android.view.KeyEvent.META_CTRL_ON
        );
        assertFalse(com.termux.x11.MainActivity.isPerformanceShortcut(ctrlA, false));
    }
}
