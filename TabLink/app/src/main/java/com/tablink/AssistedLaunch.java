package com.tablink;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

final class AssistedLaunch {
    private static final int REQUEST = 120;
    private final Main activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private Attempt pending;

    AssistedLaunch(Main activity) {
        this.activity = activity;
        args = new Shizuku.UserServiceArgs(new ComponentName(activity.getPackageName(),
                PanelLauncher.class.getName())).processNameSuffix("launcher").daemon(false).version(14);
    }

    void offer(ComponentName target, int display) {
        if (pending != null) {
            Toast.makeText(activity, "A launch is already pending", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Try Shizuku?")
                .setMessage("Android blocked " + target.getPackageName() + " on display " + display
                        + ". Shizuku gives TabLink debugging privileges to request this launch. "
                        + "The game may still open on the phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use Shizuku", (dialog, which) -> {
                    if (Host.panel != display || pending != null) return;
                    pending = new Attempt(target, display);
                    pending.start();
                }).show();
    }

    void cancel() {
        if (pending == null) return;
        Attempt old = pending;
        pending = null;
        main.removeCallbacks(old.timeout);
        Shizuku.removeRequestPermissionResultListener(old);
        if (old.bound) {
            try {
                Shizuku.unbindUserService(args, old, true);
            } catch (RuntimeException ignored) {
                // The Shizuku process may already have stopped.
            }
        }
    }

    private final class Attempt implements ServiceConnection, Shizuku.OnRequestPermissionResultListener {
        final ComponentName target;
        final int display;
        final Runnable timeout = () -> finish("Shizuku timed out. Check permission and retry.");
        boolean bound;

        Attempt(ComponentName target, int display) {
            this.target = target;
            this.display = display;
        }

        void start() {
            try {
                if (!Shizuku.pingBinder()) {
                    finish("Start Shizuku on the phone, then reopen TabLink 1.2 Test.");
                    return;
                }
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    bind();
                } else {
                    Shizuku.addRequestPermissionResultListener(this, main);
                    main.postDelayed(timeout, 60000);
                    Shizuku.requestPermission(REQUEST);
                }
            } catch (RuntimeException ex) {
                finish(ex.toString());
            }
        }

        @Override public void onRequestPermissionResult(int code, int result) {
            if (code != REQUEST || pending != this) return;
            if (result == PackageManager.PERMISSION_GRANTED) bind();
            else finish("Allow TabLink 1.2 Test in Shizuku’s authorized apps to use this option.");
        }

        void bind() {
            if (Host.panel != display) {
                cancel();
                return;
            }
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 15000);
            Host.panelNote = "Waiting for Shizuku…";
            try {
                bound = true;
                Shizuku.bindUserService(args, this);
            } catch (RuntimeException ex) {
                finish(ex.toString());
            }
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (pending != this) return;
            if (Host.panel != display) {
                cancel();
                return;
            }
            new Thread(() -> {
                try {
                    String result = IPanelLauncher.Stub.asInterface(binder).launch(
                            target.getPackageName(), target.getClassName(), display);
                    main.post(() -> finish(result));
                } catch (Exception ex) {
                    main.post(() -> finish(ex.toString()));
                }
            }, "PanelLaunch").start();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            finish("Shizuku disconnected.");
        }

        void finish(String error) {
            if (pending != this) return;
            cancel();
            if (activity.isFinishing() || activity.isDestroyed() || Host.panel != display) return;
            if (error.isEmpty()) {
                Host.home(false);
                Host.panelNote = "Launch requested on display " + display + ". Check the tablet.";
            } else {
                Host.panelNote = "Shizuku • " + error;
                new AlertDialog.Builder(activity).setTitle("Shizuku launch result")
                        .setMessage(error).setPositiveButton("OK", null).show();
            }
        }
    }
}
