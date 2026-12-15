package com.termux.x11.sysint;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.termux.x11.IRemoteCmdImterface;
import com.termux.x11.LorieApp;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Broadcast + AIDL response receiver for Termux CLI and shell callers:
 * Action: com.termux.x11.SYSINT_REQUEST
 * Extras: method (String), params (JSON String, optional), token (String, required),
 *         and optional Bundle(null -> IBinder IRemoteCmdImterface).
 */
public class SysIntReceiver extends BroadcastReceiver {
    private static final String TAG = "SysIntReceiver";
    public static final String ACTION_SYSINT_REQUEST = "com.termux.x11.SYSINT_REQUEST";
    public static final String EXTRA_METHOD = "method";
    public static final String EXTRA_PARAMS = "params";
    public static final String EXTRA_TOKEN = "token";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sysint-broadcast-worker");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !ACTION_SYSINT_REQUEST.equals(intent.getAction())) {
            return;
        }

        Bundle bundle = intent.getBundleExtra(null);
        IBinder binder = bundle != null ? bundle.getBinder(null) : null;
        IRemoteCmdImterface remote = binder != null ? IRemoteCmdImterface.Stub.asInterface(binder) : null;

        String method = intent.getStringExtra(EXTRA_METHOD);
        String paramsJson = intent.getStringExtra(EXTRA_PARAMS);
        String token = intent.getStringExtra(EXTRA_TOKEN);

        Context appCtx = context.getApplicationContext();
        SystemIntegrationManager manager = (appCtx instanceof LorieApp)
                ? ((LorieApp) appCtx).getSystemIntegrationManager()
                : new SystemIntegrationManager(appCtx);

        if (!manager.getTokenStore().isValidToken(token)) {
            SysIntResult unauth = SysIntResult.error(
                    SysIntStatus.UNAUTHORIZED,
                    "Missing or invalid bearer token. Copy token from Termux:X11 -> Preferences -> Android System Integration."
            );
            respond(remote, unauth);
            return;
        }

        if (remote != null) {
            final PendingResult pending = goAsync();
            EXECUTOR.execute(() -> {
                try {
                    SysIntResult res = executeDispatch(manager, method, paramsJson);
                    respond(remote, res);
                } finally {
                    if (pending != null) {
                        pending.finish();
                    }
                }
            });
        } else if (isOrderedBroadcast()) {
            SysIntResult res = executeDispatch(manager, method, paramsJson);
            setResultCode(res.ok ? 0 : 1);
            setResultData(res.toJson().toString());
        }
    }

    @NonNull
    private static SysIntResult executeDispatch(
            @NonNull SystemIntegrationManager manager,
            @Nullable String method,
            @Nullable String paramsJson
    ) {
        JSONObject params = null;
        if (paramsJson != null && !paramsJson.trim().isEmpty()) {
            try {
                params = new JSONObject(paramsJson);
            } catch (JSONException e) {
                return SysIntResult.error(SysIntStatus.INVALID_ARGUMENT, "Invalid params JSON: " + e.getMessage());
            }
        }
        return manager.getDispatcher().dispatch(method, params);
    }

    private void respond(@Nullable IRemoteCmdImterface remote, @NonNull SysIntResult result) {
        String payload = result.toJson().toString();
        if (remote != null) {
            try {
                remote.exit(result.ok ? 0 : 1, payload);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send response via binder", e);
            }
        } else if (isOrderedBroadcast()) {
            setResultCode(result.ok ? 0 : 1);
            setResultData(payload);
        }
    }
}
