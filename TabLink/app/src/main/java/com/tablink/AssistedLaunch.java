package com.tablink;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Surface;
import android.view.Display;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

final class AssistedLaunch {
    private static final int REQUEST = 120;
    private final Main activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private Attempt pending;
    private Attempt session;
    private Attempt prepared;
    final PadRelay pad = new PadRelay();

    AssistedLaunch(Main activity) {
        this.activity = activity;
        args = new Shizuku.UserServiceArgs(new ComponentName(activity.getPackageName(),
                PanelLauncher.class.getName())).processNameSuffix("launcher").daemon(false).version(46);
    }

    void prepare() {
        reset();
        pending = new Attempt(null, -1, false);
        pending.start();
    }

    void reset() {
        if (prepared != null) {
            pending = prepared;
            prepared = null;
        }
        cancel();
    }

    IPanelLauncher usbHelper() {
        return ready() ? prepared.service : null;
    }

    boolean ready() {
        return prepared != null && prepared.service.asBinder().pingBinder();
    }

    void offer(ComponentName target, int display) {
        if (pending != null) {
            Toast.makeText(activity, "A launch is already pending", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Open with Shizuku")
                .setMessage("Game display requests separate input focus for " + target.getPackageName()
                        + " using Shizuku’s debugging privileges. Stopping it closes the game display. "
                        + "Standard uses the original Extend screen.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Standard", (d, w) -> begin(target, display, false))
                .setPositiveButton("Game display", (d, w) -> begin(target, display, true)).show();
    }

    void begin(ComponentName target, int display, boolean ownFocus) {
        if (Host.panel != display || pending != null) return;
        cancel();
        if (ready()) {
            pending = prepared;
            prepared = null;
            pending.target = target;
            pending.display = pending.launchId = display;
            pending.ownFocus = ownFocus;
            main.postDelayed(pending.timeout, 15000);
            pending.launch();
        } else {
            reset();
            pending = new Attempt(target, display, ownFocus);
            pending.start();
        }
    }

    /** Gives the tablet a display of its own with no app on it, so One UI can put DeX there. */
    void desktop(int display) {
        if (Host.panel != display || pending != null) return;
        boolean warm = ready();
        if (warm) {
            pending = prepared;
            prepared = null;
        } else {
            reset();
            pending = new Attempt(null, -1, false);
        }
        pending.desktop = true;
        pending.ownFocus = true;
        pending.display = pending.launchId = display;
        if (warm) {
            main.postDelayed(pending.timeout, 15000);
            pending.launch();
        } else pending.start();
    }

    boolean busy() { return pending != null; }

    boolean desktopActive() {
        return (session != null && session.desktop) || (pending != null && pending.desktop);
    }

    boolean usingGameDisplay() {
        return (session != null && session.ownFocus) || (pending != null && pending.ownFocus);
    }

    void cancel() {
        pad.detach();
        TouchSink touching = Host.touchSink;
        Host.touchSink = null;
        if (touching != null) new Thread(touching::cancel, "TouchCancel").start();
        Attempt old = pending != null ? pending : session;
        if (old == null) return;
        pending = null;
        session = null;
        main.removeCallbacks(old.timeout);
        Shizuku.removeRequestPermissionResultListener(old);
        if (old.bound) {
            try {
                Shizuku.unbindUserService(args, old, true);
            } catch (RuntimeException ignored) {
                // The Shizuku process may already have stopped.
            }
        }
        if (old.switched) {
            Host.onGameStop = null;
            Host.restorePanel(old.display);
        }
    }

    private final class Attempt implements ServiceConnection, Shizuku.OnRequestPermissionResultListener {
        ComponentName target;
        int display;
        boolean ownFocus;
        boolean switched, tabletAwake;
        boolean desktop;
        int width, height;
        int launchId;
        final Runnable timeout = () -> finish("Shizuku timed out. Check permission and retry.");
        boolean bound;
        IPanelLauncher service;

        Attempt(ComponentName target, int display, boolean ownFocus) {
            this.target = target;
            this.display = display;
            this.ownFocus = ownFocus;
            launchId = display;
        }

        void start() {
            try {
                if (!Shizuku.pingBinder()) {
                    finish("Tap Open Shizuku, start the service, then return to TabLink.");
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
            else finish("Allow TabLink 1.34 in Shizuku’s authorized apps to use this option.");
        }

        void bind() {
            if ((target != null || desktop) && Host.panel != display) {
                cancel();
                return;
            }
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, 15000);
            if (target != null || desktop) Host.panelNote = "Waiting for Shizuku…";
            try {
                bound = true;
                Shizuku.bindUserService(args, this);
            } catch (RuntimeException ex) {
                finish(ex.toString());
            }
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (pending != this) return;
            if (binder == null || !binder.pingBinder()) {
                finish("Shizuku service unavailable.");
                return;
            }
            service = IPanelLauncher.Stub.asInterface(binder);
            if (target == null && !desktop) {
                main.removeCallbacks(timeout);
                Shizuku.removeRequestPermissionResultListener(this);
                pending = null;
                prepared = this;
                activity.launcherPrepared("");
                return;
            }
            launch();
        }

        void launch() {
            if (Host.panel != display) {
                cancel();
                return;
            }
            DisplayMetrics metrics = new DisplayMetrics();
            Surface output;
            try {
                Display original = activity.getSystemService(DisplayManager.class).getDisplay(display);
                if (original == null) throw new IllegalStateException("Extend display closed");
                original.getRealMetrics(metrics);
                output = ownFocus ? Host.takeGameSurface(display) : null;
                if (ownFocus && output == null) throw new IllegalStateException("Encoder unavailable");
                if (ownFocus) {
                    switched = true;
                    Host.onGameStop = AssistedLaunch.this::cancel;
                    Host.panelNote = "Starting game display…";
                }
            } catch (RuntimeException ex) {
                finish(ex.toString());
                return;
            }
            width = metrics.widthPixels;
            height = metrics.heightPixels;
            boolean separateLock = activity.getPreferences(Main.MODE_PRIVATE).getBoolean("separateLock",false);
            new Thread(() -> {
                try {
                    if (ownFocus) {
                        launchId = service.createGameDisplay(output, metrics.widthPixels,
                                metrics.heightPixels,
                                desktop ? metrics.widthPixels / 8 : metrics.densityDpi, desktop, separateLock);
                        if(separateLock)tabletAwake=service.tabletAwake();
                        if (Host.panel != display) return;
                    }
                    String result = desktop ? "" : service.launch(
                            target.getPackageName(), target.getClassName(), launchId);
                    main.post(() -> finish(result));
                } catch (Exception ex) {
                    main.post(() -> finish(ex.toString()));
                }
            }, "PanelLaunch").start();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (prepared == this) {
                reset();
                return;
            }
            if (session == this) {
                cancel();
                Host.panelNote = "Shizuku disconnected. Launch the game again.";
                return;
            }
            finish("Shizuku disconnected.");
        }

        void finish(String error) {
            if (pending != this) return;
            if (target == null && !desktop) {
                cancel();
                activity.launcherPrepared(error);
                return;
            }
            if (activity.isFinishing() || activity.isDestroyed() || Host.panel != display) {
                cancel();
                return;
            }
            if (error.isEmpty()) {
                main.removeCallbacks(timeout);
                Shizuku.removeRequestPermissionResultListener(this);
                session = this;
                pending = null;
                Host.home(false);
                if (ownFocus) {
                    Host.touchSink = new TouchInjector(service, launchId, width, height,
                            activity.getPreferences(0).getBoolean("twoFingerClick",true));
                    activity.checkLockSupport(launchId,tabletAwake);
                }
                if (desktop) {
                    Host.panelNote = "Tablet display " + launchId + " started. DeX should appear on the tablet. Touch it to control.";
                    activity.desktopStarted();
                    return;
                }
                Host.panelNote = ownFocus
                        ? "Game display " + launchId + " • Try the controller, then Try controller relay if needed."
                        : "When the game appears, tap Focus game. Use the controller without touching the phone.";
                try {
                    int uid = activity.getPackageManager().getApplicationInfo(target.getPackageName(), 0).uid;
                    pad.attach(service, display, uid);
                    if (ownFocus) activity.rememberGame(target);
                } catch (PackageManager.NameNotFoundException ex) {
                    Host.panelNote = "Cannot identify the game for controller input.";
                    cancel();
                }
            } else {
                cancel();
                Host.panelNote = "Shizuku • " + error;
                new AlertDialog.Builder(activity).setTitle("Shizuku launch result")
                        .setMessage(error).setPositiveButton("OK", null).show();
            }
        }
    }
}
