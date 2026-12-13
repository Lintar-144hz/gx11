package com.termux.x11.bench;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.termux.x11.R;
import com.termux.x11.sysint.providers.DeviceActionsHelper;

import org.json.JSONException;

public class PerfBenchmarkActivity extends AppCompatActivity {
    private PerfBenchmarkRunner runner;
    private PerfBenchmarkRunner.BenchmarkReport lastReport;

    private Button runButton;
    private Button shareButton;
    private ProgressBar progressBar;
    private TextView statusText;
    private TextView resultsText;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.perf_benchmark_activity);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setTitle(R.string.bench_title);
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.bench_scroll), (v, insets) -> {
            Insets sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
            return insets;
        });

        runButton = findViewById(R.id.bench_run_btn);
        shareButton = findViewById(R.id.bench_share_btn);
        progressBar = findViewById(R.id.bench_progress);
        statusText = findViewById(R.id.bench_status_text);
        resultsText = findViewById(R.id.bench_results_text);

        runner = new PerfBenchmarkRunner();

        runButton.setOnClickListener(v -> startBenchmark());
        shareButton.setOnClickListener(v -> {
            if (lastReport == null) return;
            String json;
            try {
                json = lastReport.toJson().toString(2);
            } catch (JSONException e) {
                json = lastReport.toJson().toString();
            }
            DeviceActionsHelper.shareText(this, "Termux:X11 Benchmark Report",
                    lastReport.formatReadable() + "\nJSON:\n" + json);
        });
    }

    private void startBenchmark() {
        runButton.setEnabled(false);
        shareButton.setEnabled(false);
        progressBar.setProgress(0);
        resultsText.setText("");

        runner.runAll(this, new PerfBenchmarkRunner.ProgressCallback() {
            @Override
            public void onProgress(@NonNull String stage, int percent) {
                if (isFinishing() || isDestroyed()) return;
                statusText.setText(stage);
                progressBar.setProgress(percent);
            }

            @Override
            public void onComplete(@NonNull PerfBenchmarkRunner.BenchmarkReport report) {
                if (isFinishing() || isDestroyed()) return;
                lastReport = report;
                runButton.setEnabled(true);
                shareButton.setEnabled(true);
                resultsText.setText(report.formatReadable());
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (runner != null) {
            runner.cancel();
        }
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public static void launch(@NonNull Context context) {
        context.startActivity(new Intent(context, PerfBenchmarkActivity.class));
    }
}
