package com.termux.x11.perf.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.termux.x11.LorieApp;
import com.termux.x11.R;
import com.termux.x11.bench.PerfBenchmarkActivity;
import com.termux.x11.perf.PerfHistoryBuffer;
import com.termux.x11.perf.PerfMonitorEngine;
import com.termux.x11.perf.PerfSnapshot;
import com.termux.x11.sysint.providers.DeviceActionsHelper;

import org.json.JSONException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class PerformanceDashboardActivity extends AppCompatActivity implements PerfMonitorEngine.Listener {
    private static final long[] INTERVAL_OPTIONS_MS = {500L, 1000L, 2000L, 5000L};
    private static final String[] INTERVAL_LABELS = {"500 ms", "1 sec", "2 sec", "5 sec"};

    private PerfMonitorEngine engine;
    private final Map<String, View> sectionViews = new LinkedHashMap<>();
    private String selectedFilter = "All";

    private TextView overviewText;
    private TextView cpuText;
    private TextView ramText;
    private TextView gpuText;
    private TextView fpsText;
    private TextView thermalText;
    private TextView batteryText;
    private TextView networkText;
    private TextView storageText;
    private TextView processesText;

    private ProgressBar ramProgress;
    private ProgressBar storageProgress;

    private MetricChartView cpuChart;
    private MetricChartView ramChart;
    private MetricChartView fpsChart;
    private MetricChartView thermalChart;
    private MetricChartView networkChart;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.performance_dashboard_activity);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setTitle(R.string.perf_dashboard_title);
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.perf_root), (v, insets) -> {
            Insets sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
            return insets;
        });

        engine = ((LorieApp) getApplication()).getPerfMonitorEngine();

        bindViews();
        setupIntervalSpinner();
        setupSectionTabs();

        findViewById(R.id.perf_open_benchmark_btn).setOnClickListener(v -> PerfBenchmarkActivity.launch(this));
        findViewById(R.id.perf_export_btn).setOnClickListener(v -> {
            PerfSnapshot snap = engine.getLatestSnapshot();
            if (snap == null) {
                Toast.makeText(this, "Waiting for first sample...", Toast.LENGTH_SHORT).show();
                return;
            }
            String json;
            try {
                json = snap.toJson().toString(2);
            } catch (JSONException e) {
                json = snap.toJson().toString();
            }
            DeviceActionsHelper.shareText(this, "Termux:X11 Performance Snapshot", json);
        });
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event != null
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && event.getRepeatCount() == 0
                && com.termux.x11.MainActivity.isPerformanceShortcut(event, false)) {
            finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void bindViews() {
        overviewText = findViewById(R.id.perf_overview_text);
        cpuText = findViewById(R.id.perf_cpu_text);
        ramText = findViewById(R.id.perf_ram_text);
        gpuText = findViewById(R.id.perf_gpu_text);
        fpsText = findViewById(R.id.perf_fps_text);
        thermalText = findViewById(R.id.perf_thermal_text);
        batteryText = findViewById(R.id.perf_battery_text);
        networkText = findViewById(R.id.perf_network_text);
        storageText = findViewById(R.id.perf_storage_text);
        processesText = findViewById(R.id.perf_processes_text);

        ramProgress = findViewById(R.id.perf_ram_progress);
        storageProgress = findViewById(R.id.perf_storage_progress);

        cpuChart = findViewById(R.id.perf_cpu_chart);
        cpuChart.setFixedMax(100f);
        cpuChart.setUnitSuffix("%");

        ramChart = findViewById(R.id.perf_ram_chart);
        ramChart.setFixedMax(100f);
        ramChart.setUnitSuffix("%");
        ramChart.setAccentColor(ContextCompat.getColor(this, R.color.perf_accent_secondary));

        fpsChart = findViewById(R.id.perf_fps_chart);
        fpsChart.setUnitSuffix(" fps");

        thermalChart = findViewById(R.id.perf_thermal_chart);
        thermalChart.setFixedMax(100f);
        thermalChart.setUnitSuffix("°C");
        thermalChart.setAccentColor(ContextCompat.getColor(this, R.color.perf_accent_warn));

        networkChart = findViewById(R.id.perf_network_chart);
        networkChart.setUnitSuffix(" KB/s");

        sectionViews.put("Overview", findViewById(R.id.section_overview));
        sectionViews.put("CPU", findViewById(R.id.section_cpu));
        sectionViews.put("RAM", findViewById(R.id.section_ram));
        sectionViews.put("GPU", findViewById(R.id.section_gpu));
        sectionViews.put("FPS", findViewById(R.id.section_fps));
        sectionViews.put("Thermal", findViewById(R.id.section_thermal));
        sectionViews.put("Battery", findViewById(R.id.section_battery));
        sectionViews.put("Network", findViewById(R.id.section_network));
        sectionViews.put("Storage", findViewById(R.id.section_storage));
        sectionViews.put("Processes", findViewById(R.id.section_processes));
    }

    private void setupIntervalSpinner() {
        Spinner spinner = findViewById(R.id.perf_interval_spinner);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, INTERVAL_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);

        long current = engine.getIntervalMs();
        int defaultIdx = 1;
        for (int i = 0; i < INTERVAL_OPTIONS_MS.length; i++) {
            if (INTERVAL_OPTIONS_MS[i] == current) {
                defaultIdx = i;
                break;
            }
        }
        spinner.setSelection(defaultIdx);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                engine.setIntervalMs(INTERVAL_OPTIONS_MS[position]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setupSectionTabs() {
        LinearLayout tabsRow = findViewById(R.id.perf_section_tabs);
        tabsRow.removeAllViews();
        addSectionButton(tabsRow, "All");
        for (String name : sectionViews.keySet()) {
            addSectionButton(tabsRow, name);
        }
    }

    private void addSectionButton(@NonNull LinearLayout container, @NonNull String label) {
        Button btn = new Button(this, null, android.R.attr.buttonStyleSmall);
        btn.setText(label);
        btn.setMinHeight((int) (48 * getResources().getDisplayMetrics().density));
        btn.setAllCaps(false);
        btn.setOnClickListener(v -> {
            selectedFilter = label;
            applySectionFilter();
        });
        container.addView(btn);
    }

    private void applySectionFilter() {
        boolean showAll = "All".equals(selectedFilter);
        for (Map.Entry<String, View> entry : sectionViews.entrySet()) {
            entry.getValue().setVisibility(showAll || selectedFilter.equals(entry.getKey()) ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine.addListener(this);
    }

    @Override
    protected void onPause() {
        engine.removeListener(this);
        super.onPause();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onPerfSnapshot(@NonNull PerfSnapshot s) {
        if (isFinishing() || isDestroyed()) return;
        PerfHistoryBuffer h = engine.getHistoryBuffer();

        // 1. Overview
        String cpuStr = s.systemCpuAvailable && s.cpuTotalPercent >= 0
                ? String.format(Locale.US, "%.1f%% (sys)", s.cpuTotalPercent)
                : String.format(Locale.US, "%.1f%% (app)", s.appCpuPercent);
        String tempStr = !Double.isNaN(s.cpuTempC)
                ? String.format(Locale.US, "%.1f°C (CPU)", s.cpuTempC)
                : (!Double.isNaN(s.batteryTempC) ? String.format(Locale.US, "%.1f°C (Bat)", s.batteryTempC) : "N/A");
        overviewText.setText(String.format(Locale.US,
                "CPU: %s  |  RAM: %.0f / %.0f MB (%.1f%%)\n"
                        + "X11 FPS: %.1f (Display: %.0f Hz)  |  Temp: %s\n"
                        + "Battery: %d%% (%s)  |  Net: %s (%.1f↓ / %.1f↑ KB/s)",
                cpuStr, s.ramUsedMb, s.ramTotalMb, s.ramUsedPercent,
                s.renderedFps, s.displayRefreshRateHz, tempStr,
                s.batteryPercent, s.batteryStatus, s.networkType,
                s.rxBytesPerSec / 1024.0, s.txBytesPerSec / 1024.0));

        // 2. CPU
        cpuChart.setSeries(h.getCpuSeries(), null);
        StringBuilder cpuSb = new StringBuilder();
        cpuSb.append(String.format(Locale.US, "Cores: %d  |  App CPU: %.1f%%\n", s.coreCount, s.appCpuPercent));
        cpuSb.append("System CPU: ").append(s.systemCpuAvailable ? String.format(Locale.US, "%.1f%%", s.cpuTotalPercent) : "Unavailable (/proc/stat restricted)").append('\n');
        cpuSb.append(s.loadAvg1m >= 0
                ? String.format(Locale.US, "Load Avg: %.2f, %.2f, %.2f\n", s.loadAvg1m, s.loadAvg5m, s.loadAvg15m)
                : "Load Avg: Unavailable\n");
        for (int i = 0; i < s.coreCount; i++) {
            String load = i < s.cpuPerCorePercent.length && s.cpuPerCorePercent[i] >= 0
                    ? String.format(Locale.US, "%.0f%%", s.cpuPerCorePercent[i]) : "N/A";
            String freq = i < s.coreFreqMhz.length && s.coreFreqMhz[i] > 0
                    ? String.format(Locale.US, "%.0f MHz", s.coreFreqMhz[i]) : "N/A";
            cpuSb.append(String.format(Locale.US, "  cpu%d: %s @ %s\n", i, load, freq));
        }
        cpuSb.append("Note: ").append(s.cpuStatusNote);
        cpuText.setText(cpuSb.toString().trim());

        // 3. RAM
        ramChart.setSeries(h.getRamSeries(), null);
        ramProgress.setProgress(Math.round(Math.max(0f, Math.min(100f, s.ramUsedPercent))));
        ramText.setText(String.format(Locale.US,
                "Total: %.1f MB  |  Used: %.1f MB (%.1f%%)\n"
                        + "Available: %.1f MB\n"
                        + "Buffers/Cached: %s / %s\n"
                        + "App Heap (JVM / Native): %.1f MB / %.1f MB",
                s.ramTotalMb, s.ramUsedMb, s.ramUsedPercent, s.ramAvailableMb,
                s.ramBuffersMb >= 0 ? String.format(Locale.US, "%.1f MB", s.ramBuffersMb) : "N/A",
                s.ramCachedMb >= 0 ? String.format(Locale.US, "%.1f MB", s.ramCachedMb) : "N/A",
                s.appJvmUsedMb, s.appNativeUsedMb));

        // 4. GPU
        gpuText.setText(String.format(Locale.US,
                "Renderer: %s\nVendor: %s\nVersion: %s\nUtilization: %s  |  Freq: %s\nNote: %s",
                s.gpuRenderer != null ? s.gpuRenderer : "Unavailable",
                s.gpuVendor != null ? s.gpuVendor : "Unavailable",
                s.gpuVersion != null ? s.gpuVersion : "Unavailable",
                s.gpuUtilizationPercent >= 0 ? String.format(Locale.US, "%.1f%%", s.gpuUtilizationPercent) : "Unavailable",
                s.gpuFreqMhz >= 0 ? String.format(Locale.US, "%.0f MHz", s.gpuFreqMhz) : "Unavailable",
                s.gpuStatusNote));

        // 5. FPS
        fpsChart.setFixedMax(Math.max(60f, s.displayRefreshRateHz));
        fpsChart.setSeries(h.getFpsSeries(), null);
        fpsText.setText(String.format(Locale.US,
                "X11 Server: %s  |  Surface Active: %s\n"
                        + "Rendered FPS: %.1f fps  |  Display Refresh: %.1f Hz\n"
                        + "Frame Time Avg/Max: %s / %s ms\n"
                        + "GPU Frame Time: %s  |  Dropped: %d / %d (%.1f%% jank)\n"
                        + "Note: %s",
                s.x11Connected ? "Connected" : "Disconnected",
                s.x11SurfaceActive ? "Yes" : "No",
                s.renderedFps, s.displayRefreshRateHz,
                s.frameTimeAvgMs >= 0 ? String.format(Locale.US, "%.2f", s.frameTimeAvgMs) : "N/A",
                s.frameTimeMaxMs >= 0 ? String.format(Locale.US, "%.2f", s.frameTimeMaxMs) : "N/A",
                s.gpuFrameTimeAvgMs >= 0 ? String.format(Locale.US, "%.2f ms", s.gpuFrameTimeAvgMs) : "Unavailable",
                s.droppedFramesCount, s.totalObservedFrames, s.jankPercent, s.fpsStatusNote));

        // 6. Thermal
        thermalChart.setSeries(h.getTempSeries(), null);
        StringBuilder thSb = new StringBuilder();
        thSb.append(String.format(Locale.US, "Throttling Status: %s (code %d)\n", s.thermalStatus, s.thermalStatusCode));
        thSb.append("Thermal Headroom (5s): ").append(!Float.isNaN(s.thermalHeadroom)
                ? String.format(Locale.US, "%.2f", s.thermalHeadroom) : "Unavailable").append('\n');
        thSb.append("CPU Temp: ").append(!Double.isNaN(s.cpuTempC)
                ? String.format(Locale.US, "%.1f°C", s.cpuTempC) : "Unavailable")
                .append("  |  Battery Temp: ").append(!Double.isNaN(s.batteryTempC)
                ? String.format(Locale.US, "%.1f°C", s.batteryTempC) : "Unavailable").append('\n');
        int zoneLimit = Math.min(6, s.thermalZones.size());
        for (int i = 0; i < zoneLimit; i++) {
            PerfSnapshot.ThermalZoneSample z = s.thermalZones.get(i);
            thSb.append(String.format(Locale.US, "  %s (%s): %.1f°C\n", z.name, z.type, z.tempCelsius));
        }
        thSb.append("Note: ").append(s.thermalStatusNote);
        thermalText.setText(thSb.toString().trim());

        // 7. Battery
        batteryText.setText(String.format(Locale.US,
                "Level: %d%%  |  Status: %s (%s)\n"
                        + "Health: %s  |  Temp: %s\n"
                        + "Voltage: %s  |  Current: %s  |  Power: %s",
                s.batteryPercent, s.batteryStatus, s.batteryPlugged,
                s.batteryHealth != null ? s.batteryHealth : "good",
                !Double.isNaN(s.batteryTempC) ? String.format(Locale.US, "%.1f°C", s.batteryTempC) : "N/A",
                s.batteryVoltageMv >= 0 ? s.batteryVoltageMv + " mV" : "Unavailable",
                s.batteryCurrentUa != Integer.MIN_VALUE ? (s.batteryCurrentUa / 1000.0) + " mA" : "Unavailable",
                !Double.isNaN(s.batteryPowerMw) ? String.format(Locale.US, "%.0f mW", s.batteryPowerMw) : "Unavailable"));

        // 8. Network
        networkChart.setSeries(h.getNetRxSeries(), h.getNetTxSeries());
        networkText.setText(String.format(Locale.US,
                "Status: %s (%s)\n"
                        + "Device Download / Upload: %.1f KB/s  /  %.1f KB/s\n"
                        + "Termux:X11 UID Down / Up: %.1f KB/s  /  %.1f KB/s\n"
                        + "Session Totals (Rx / Tx): %.2f MB / %.2f MB",
                s.networkConnected ? "Connected" : "Offline", s.networkType,
                s.rxBytesPerSec / 1024.0, s.txBytesPerSec / 1024.0,
                s.uidRxBytesPerSec / 1024.0, s.uidTxBytesPerSec / 1024.0,
                s.totalRxBytes / (1024.0 * 1024.0), s.totalTxBytes / (1024.0 * 1024.0)));

        // 9. Storage
        storageProgress.setProgress(Math.round(Math.max(0f, Math.min(100f, s.internalUsedPercent))));
        storageText.setText(String.format(Locale.US,
                "Internal (/data): %.2f GB used / %.2f GB total (%.1f%%) — %.2f GB free\n"
                        + "App External Storage: %s",
                s.internalUsedGb, s.internalTotalGb, s.internalUsedPercent, s.internalFreeGb,
                s.externalTotalGb >= 0
                        ? String.format(Locale.US, "%.2f GB free / %.2f GB total", s.externalFreeGb, s.externalTotalGb)
                        : "Unavailable"));

        // 10. Processes
        StringBuilder pSb = new StringBuilder();
        pSb.append("Scope Note: ").append(s.processStatusNote).append("\n\n");
        for (PerfSnapshot.ProcessEntry p : s.processes) {
            pSb.append(String.format(Locale.US, "[%s] PID %d | RSS %.1f MB | CPU %s\n  %s\n",
                    p.scope, p.pid, p.rssMb,
                    p.cpuPercent >= 0 ? String.format(Locale.US, "%.1f%%", p.cpuPercent) : "N/A",
                    p.name));
        }
        processesText.setText(pSb.toString().trim());
    }

    public static void launch(@NonNull Context context) {
        Intent intent = new Intent(context, PerformanceDashboardActivity.class);
        context.startActivity(intent);
    }
}
