package com.termux.x11.sysint;

import static android.system.Os.getuid;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.Keep;

import com.termux.x11.BuildConfig;
import com.termux.x11.CmdEntryPoint;
import com.termux.x11.IRemoteCmdImterface;

/**
 * CLI client invokable via app_process from Termux or shell:
 *   app_process / com.termux.x11.sysint.SysIntCli --token <token> <method> [<paramsJson>]
 * (or set TERMUX_X11_SYSINT_TOKEN in environment).
 */
@Keep
public final class SysIntCli {
    private static final String USAGE =
            "Usage: SysIntCli [--token <bearer_token>] <method> [<params_json>]\n" +
            "Token can also be provided via TERMUX_X11_SYSINT_TOKEN environment variable.\n";

    private SysIntCli() {}

    @SuppressLint("WrongConstant")
    public static Intent createRequestIntent(IBinder binder, String token, String method, String paramsJson) {
        Intent i = new Intent(SysIntReceiver.ACTION_SYSINT_REQUEST);
        Bundle bundle = new Bundle();
        bundle.putBinder(null, binder);
        i.setPackage(BuildConfig.APPLICATION_ID);
        i.putExtra(null, bundle);
        i.putExtra(SysIntReceiver.EXTRA_TOKEN, token);
        i.putExtra(SysIntReceiver.EXTRA_METHOD, method);
        if (paramsJson != null) {
            i.putExtra(SysIntReceiver.EXTRA_PARAMS, paramsJson);
        }
        if (getuid() == 0 || getuid() == 2000) {
            i.setFlags(0x00400000 /* FLAG_RECEIVER_FROM_SHELL */);
        }
        return i;
    }

    public static void main(String[] args) {
        String token = System.getenv("TERMUX_X11_SYSINT_TOKEN");
        String method = null;
        String paramsJson = "{}";

        for (int idx = 0; idx < args.length; idx++) {
            String arg = args[idx];
            if ("--token".equals(arg) && idx + 1 < args.length) {
                token = args[++idx];
            } else if ("--help".equals(arg) || "-h".equals(arg)) {
                System.out.print(USAGE);
                System.exit(0);
            } else if (method == null) {
                method = arg;
            } else {
                paramsJson = arg;
            }
        }

        if (method == null || token == null || token.isEmpty()) {
            System.err.print(USAGE);
            System.exit(2);
        }

        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }
        Handler handler = new Handler(Looper.getMainLooper());
        CmdEntryPoint.ctx = CmdEntryPoint.createContext();

        IBinder callback = new IRemoteCmdImterface.Stub() {
            @Override
            public void exit(int code, String output) {
                System.out.println(output);
                handler.post(() -> System.exit(code));
            }
        };

        Intent intent = createRequestIntent(callback, token, method, paramsJson);
        handler.post(() -> {
            if (CmdEntryPoint.ctx != null) {
                CmdEntryPoint.ctx.sendBroadcast(intent);
            }
        });
        handler.postDelayed(() -> {
            System.err.println("{\"ok\":false,\"status\":\"TIMEOUT\",\"message\":\"Timed out waiting for Termux:X11 response\"}");
            System.exit(1);
        }, 5000);
        Looper.loop();
    }
}
