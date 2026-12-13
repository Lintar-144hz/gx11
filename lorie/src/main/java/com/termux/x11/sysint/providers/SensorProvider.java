package com.termux.x11.sysint.providers;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.sysint.SysIntResult;
import com.termux.x11.sysint.SysIntStatus;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class SensorProvider {
    private static final long MIN_TIMEOUT_MS = 100L;
    private static final long MAX_TIMEOUT_MS = 3000L;
    private static final long DEFAULT_TIMEOUT_MS = 800L;

    private final Context context;

    public SensorProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    @NonNull
    public SysIntResult listSensors() {
        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "SensorManager unavailable");
        }

        List<Sensor> sensors = sm.getSensorList(Sensor.TYPE_ALL);
        JSONArray arr = new JSONArray();
        for (Sensor s : sensors) {
            try {
                arr.put(sensorMetadata(s));
            } catch (JSONException ignored) {}
        }

        JSONObject data = new JSONObject();
        try {
            data.put("count", arr.length());
            data.put("sensors", arr);
        } catch (JSONException ignored) {}
        return SysIntResult.ok(data);
    }

    @NonNull
    public SysIntResult readSingleSample(@Nullable Integer sensorType, long timeoutMs) {
        if (sensorType == null) {
            return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "type parameter is required (Android Sensor.TYPE_* integer)");
        }

        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "SensorManager unavailable");
        }

        Sensor sensor = sm.getDefaultSensor(sensorType);
        if (sensor == null) {
            return SysIntResult.error(SysIntStatus.UNSUPPORTED, "No default sensor available for type " + sensorType);
        }

        long clampedTimeout = timeoutMs <= 0
                ? DEFAULT_TIMEOUT_MS
                : Math.max(MIN_TIMEOUT_MS, Math.min(MAX_TIMEOUT_MS, timeoutMs));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<float[]> valuesRef = new AtomicReference<>();
        AtomicReference<Integer> accuracyRef = new AtomicReference<>();
        AtomicReference<Long> eventTsRef = new AtomicReference<>();

        HandlerThread thread = new HandlerThread("sysint-sensor-oneshot");
        thread.start();
        Handler handler = new Handler(thread.getLooper());

        SensorEventListener listener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (event != null && event.values != null && valuesRef.compareAndSet(null, event.values.clone())) {
                    accuracyRef.set(event.accuracy);
                    eventTsRef.set(event.timestamp);
                    latch.countDown();
                }
            }

            @Override
            public void onAccuracyChanged(Sensor s, int accuracy) {}
        };

        try {
            boolean registered = sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler);
            if (!registered) {
                return SysIntResult.error(SysIntStatus.UNSUPPORTED, "Failed to register listener for sensor: " + sensor.getName());
            }
            boolean received = latch.await(clampedTimeout, TimeUnit.MILLISECONDS);
            if (!received || valuesRef.get() == null) {
                JSONObject partial = new JSONObject();
                try {
                    partial.put("sensor", sensorMetadata(sensor));
                    partial.put("timeoutMs", clampedTimeout);
                } catch (JSONException ignored) {}
                return SysIntResult.error(
                        SysIntStatus.TIMEOUT,
                        "No sample emitted within " + clampedTimeout + "ms (on-change/trigger sensors only emit when values change)",
                        partial
                );
            }

            JSONObject data = new JSONObject();
            try {
                data.put("sensor", sensorMetadata(sensor));
                JSONArray valuesArr = new JSONArray();
                for (float v : valuesRef.get()) {
                    valuesArr.put(v);
                }
                data.put("values", valuesArr);
                data.put("accuracy", accuracyRef.get());
                data.put("eventTimestampNs", eventTsRef.get());
            } catch (JSONException ignored) {}
            return SysIntResult.ok(data);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SysIntResult.error(SysIntStatus.ERROR, "Sensor sampling interrupted");
        } finally {
            sm.unregisterListener(listener);
            thread.quitSafely();
        }
    }

    @NonNull
    private static JSONObject sensorMetadata(@NonNull Sensor s) throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("name", s.getName());
        obj.put("type", s.getType());
        obj.put("stringType", s.getStringType());
        obj.put("vendor", s.getVendor());
        obj.put("version", s.getVersion());
        obj.put("resolution", s.getResolution());
        obj.put("maximumRange", s.getMaximumRange());
        obj.put("powerMa", s.getPower());
        obj.put("minDelayUs", s.getMinDelay());
        obj.put("maxDelayUs", s.getMaxDelay());
        obj.put("wakeUpSensor", s.isWakeUpSensor());
        obj.put("reportingMode", reportingModeToString(s.getReportingMode()));
        return obj;
    }

    @NonNull
    private static String reportingModeToString(int mode) {
        switch (mode) {
            case Sensor.REPORTING_MODE_CONTINUOUS: return "continuous";
            case Sensor.REPORTING_MODE_ON_CHANGE: return "on_change";
            case Sensor.REPORTING_MODE_ONE_SHOT: return "one_shot";
            case Sensor.REPORTING_MODE_SPECIAL_TRIGGER: return "special_trigger";
            default: return "unknown";
        }
    }
}
