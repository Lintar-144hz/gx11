package com.termux.x11;

import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import androidx.test.core.app.ApplicationProvider;

import com.termux.x11.bench.PerfBenchmarkActivity;
import com.termux.x11.perf.PerfSnapshot;
import com.termux.x11.perf.ui.PerformanceDashboardActivity;
import com.termux.x11.sysint.SystemIntegrationActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = LorieApp.class)
public class ActivityLifecycleCrashTest {

    private LorieApp app;

    @Before
    public void setUp() {
        app = ApplicationProvider.getApplicationContext();
        Shadows.shadowOf((Application) app).grantPermissions(
                android.Manifest.permission.POST_NOTIFICATIONS
        );
    }

    @Test(timeout = 15000)
    public void mainActivity_lifecycleTouchKeyAndOverlay_doNotCrash() {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
        MainActivity activity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(activity.getLorieView());
        assertTrue(activity.findViewById(R.id.stub).getVisibility() == android.view.View.VISIBLE);
        assertTrue(activity.getLorieView().getVisibility() == android.view.View.INVISIBLE);
        assertTrue(activity.findViewById(R.id.stub).getWidth() > 0);
        assertTrue(activity.findViewById(R.id.stub).getHeight() > 0);

        // Dispatch Ctrl+P shortcut
        KeyEvent ctrlP = new KeyEvent(
                0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_P, 0,
                KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON
        );
        assertTrue(activity.dispatchKeyEvent(ctrlP));
        KeyEvent ctrlPUp = new KeyEvent(
                0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_P, 0,
                KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON
        );
        assertTrue(activity.dispatchKeyEvent(ctrlPUp));

        // Synthetic KEYCODE_BACK with no InputDevice (device == null)
        KeyEvent syntheticBack = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
        activity.mInputHandler.sendKeyEvent(syntheticBack);

        // Simulate touch & stylus on LorieView (device == null / synthetic)
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        MotionEvent up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, 100f, 100f, 0);
        activity.getLorieView().dispatchTouchEvent(down);
        activity.getLorieView().dispatchTouchEvent(up);
        down.recycle();
        up.recycle();

        // ExtraKeys PASTE with empty / null clipboard must not throw IndexOutOfBoundsException
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(new ClipData("empty", new String[]{"text/plain"}, new ClipData.Item((CharSequence) null)));
        }
        if (activity.mExtraKeys != null) {
            activity.mExtraKeys.onLorieExtraKeyButtonClick(activity.getLorieView(), "PASTE", false, false, false, false, false);
        }

        // Malformed custom/exact resolution + PiP hint must not throw ArithmeticException / ArrayIndexOutOfBoundsException
        app.builtInPrefs.displayResolutionMode.put("custom");
        app.builtInPrefs.displayResolutionCustom.put("1280");
        activity.getLorieView().getDimensionsFromSettings(0, 0);
        app.builtInPrefs.displayResolutionMode.put("exact");
        app.builtInPrefs.displayResolutionExact.put("invalid");
        activity.getLorieView().getDimensionsFromSettings(800, 600);
        activity.onUserLeaveHint();

        // Enable in-app overlay and trigger preferences changed directly
        app.builtInPrefs.perfOverlayEnabled.put(true);
        activity.onPreferencesChangedCallback();

        controller.pause().stop().destroy();

        // Late preferences callback after destroy must be safely ignored
        activity.onPreferencesChangedCallback();
    }

    @Test(timeout = 15000)
    public void lorieApp_nonVisualContextAndReceiver_doNotCrash() {
        assertNotNull(app.getPrefs(app));
        LoriePreferences.Receiver receiver = new LoriePreferences.Receiver();
        Intent badRes = new Intent("com.termux.x11.CHANGE_PREFERENCE");
        badRes.putExtra("displayResolutionCustom", "1920");
        receiver.onReceive(app, badRes);
    }

    @Test(timeout = 15000)
    public void loriePreferences_allSubscreensAndToggles_doNotCrash() {
        ActivityController<LoriePreferences> controller = Robolectric.buildActivity(LoriePreferences.class);
        LoriePreferences prefsActivity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        String[] subscreens = {"main", "output", "pointer", "kbd", "other", "performance", "ekbar", "userActions"};
        for (String screenKey : subscreens) {
            LoriePreferences.LoriePreferenceFragment frag = new LoriePreferences.LoriePreferenceFragment(screenKey);
            prefsActivity.getSupportFragmentManager()
                    .beginTransaction()
                    .replace(android.R.id.content, frag)
                    .commitNow();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            PreferenceScreen screen = frag.getPreferenceScreen();
            assertNotNull("PreferenceScreen should not be null for " + screenKey, screen);
            assertTrue("PreferenceScreen " + screenKey + " should have items", screen.getPreferenceCount() > 0);
        }

        // Malformed custom resolution should be rejected cleanly without ArrayIndexOutOfBoundsException
        LoriePreferences.LoriePreferenceFragment outputFrag = new LoriePreferences.LoriePreferenceFragment("output");
        prefsActivity.getSupportFragmentManager()
                .beginTransaction()
                .replace(android.R.id.content, outputFrag)
                .commitNow();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Preference customRes = outputFrag.findPreference("displayResolutionCustom");
        assertNotNull(customRes);
        assertFalse(outputFrag.onPreferenceChange(customRes, "1280"));

        // Toggle perf overlay prefs through fragment
        LoriePreferences.LoriePreferenceFragment perfFrag = new LoriePreferences.LoriePreferenceFragment("performance");
        prefsActivity.getSupportFragmentManager()
                .beginTransaction()
                .replace(android.R.id.content, perfFrag)
                .commitNow();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Preference sysWin = perfFrag.findPreference("perfOverlaySystemWindow");
        assertNotNull(sysWin);
        perfFrag.onPreferenceChange(sysWin, true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        controller.pause().stop().destroy();
    }

    @Test(timeout = 15000)
    public void performanceDashboardActivity_lifecycleAndSnapshotUpdate_doNotCrash() {
        ActivityController<PerformanceDashboardActivity> controller = Robolectric.buildActivity(PerformanceDashboardActivity.class);
        PerformanceDashboardActivity activity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        PerfSnapshot snap = app.getPerfMonitorEngine().sampleNow();
        activity.onPerfSnapshot(snap);

        KeyEvent ctrlP = new KeyEvent(
                0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_P, 0,
                KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON
        );
        assertTrue(activity.dispatchKeyEvent(ctrlP));
        assertTrue(activity.isFinishing());

        controller.pause().stop().destroy();
    }

    @Test(timeout = 15000)
    public void systemIntegrationActivity_lifecycle_doesNotCrash() {
        ActivityController<SystemIntegrationActivity> controller = Robolectric.buildActivity(SystemIntegrationActivity.class);
        SystemIntegrationActivity activity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        controller.pause().stop().destroy();
    }

    @Test(timeout = 15000)
    public void perfBenchmarkActivity_lifecycle_doesNotCrash() {
        ActivityController<PerfBenchmarkActivity> controller = Robolectric.buildActivity(PerfBenchmarkActivity.class);
        PerfBenchmarkActivity activity = controller.create().start().resume().visible().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        controller.pause().stop().destroy();
    }
}
