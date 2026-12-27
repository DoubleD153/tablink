package com.tablink;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.HashMap;

/** Forward only controller events delivered to TabLink's foreground activity. */
final class PadRelay {
    private final Handler main = new Handler(Looper.getMainLooper());
    private IPanelLauncher service;
    private int display, uid;
    private volatile Forwarder active;
    private int received;
    private int focusRequest;
    private boolean focusing;

    void attach(IPanelLauncher launcher, int panel, int gameUid) {
        stop();
        service = launcher;
        display = panel;
        uid = gameUid;
    }

    boolean stale(int panel) { return service != null && display != panel; }
    boolean available() { return service != null && display == Host.panel; }
    boolean enabled() { return active != null; }
    String status() {
        if (active == null) return "";
        String waiting = received > active.count + active.merged ? "\nWaiting for Android to confirm input…" : "";
        return "\nPhone received: " + received + " • Android accepted: " + active.count + "\nStick samples merged: " + active.merged + waiting;
    }

    void focusGame() {
        if (!available() || focusing || Host.panelVisible) return;
        stop();
        int request = ++focusRequest;
        IPanelLauncher launcher = service;
        focusing = true;
        Host.panelNote = "Requesting game focus…";
        new Thread(() -> {
            String message;
            try {
                message = launcher.focusGame();
            } catch (Exception ex) {
                message = "Focus failed: " + ex;
            }
            String result = message;
            main.post(() -> {
                if (request != focusRequest) return;
                focusing = false;
                if (available() && !Host.panelVisible) Host.panelNote = result;
            });
        }, "GameFocus").start();
    }

    void detach() {
        focusRequest++;
        focusing = false;
        stop();
        service = null;
    }

    void toggle() {
        if (focusing) return;
        if (enabled()) {
            stop();
        } else if (available() && !Host.panelVisible) {
            Forwarder next = new Forwarder(service, display);
            received = 0;
            active = next;
            int target = uid;
            Host.panelNote = "Connecting controller…";
            next.worker.post(() -> {
                try {
                    String error = next.remote.connectPad(target);
                    if (!error.isEmpty()) next.fail(error);
                    else main.post(() -> {
                        if (active == next) Host.panelNote = "Controller on • Keep TabLink open on the phone.";
                    });
                } catch (Exception ex) {
                    next.fail(ex.toString());
                }
            });
        }
    }

    void stop() {
        Forwarder old = active;
        if (old == null) return;
        active = null;
        if (available()) Host.panelNote = "Controller off";
        old.worker.post(old::release);
    }

    boolean forward(KeyEvent event) {
        Forwarder route = active;
        if (route == null || !route.current() || !PadEvents.accept(event)) return false;
        received++;
        KeyEvent copy = new KeyEvent(event);
        route.queueKey(copy);
        return true;
    }

    boolean forward(MotionEvent event) {
        Forwarder route = active;
        if (route == null || !route.current() || !PadEvents.accept(event)) return false;
        received++;
        MotionEvent copy = MotionEvent.obtainNoHistory(event);
        route.queueMove(copy);
        return true;
    }

    private final class Forwarder {
        final IPanelLauncher remote;
        final int panel;
        final Handler worker;
        final HashMap<Integer, KeyEvent> held = new HashMap<>();
        volatile int count;
        boolean failed;
        MotionEvent lastMove;

        Forwarder(IPanelLauncher remote, int panel) {
            this.remote = remote;
            this.panel = panel;
            HandlerThread thread = new HandlerThread("TabLinkPad", android.os.Process.THREAD_PRIORITY_DISPLAY);
            thread.start();
            worker = new Handler(thread.getLooper());
        }

        // Replace only a waiting stick sample. A queued key seals the previous batch.
        private AxisBatch pending;
        private volatile int merged;
        private final int[] edges = {MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
                MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
                MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS};

        synchronized void queueKey(KeyEvent copy) {
            pending = null;
            worker.post(() -> key(copy));
        }

        private boolean compatible(MotionEvent a, MotionEvent b) {
            if (a.getDeviceId() != b.getDeviceId() || a.getSource() != b.getSource()
                    || a.getButtonState() != b.getButtonState() || a.getMetaState() != b.getMetaState()
                    || a.getAction() != MotionEvent.ACTION_MOVE || b.getAction() != MotionEvent.ACTION_MOVE)
                return false;
            for (int axis : edges) if (a.getAxisValue(axis) != b.getAxisValue(axis)) return false;
            return true;
        }

        synchronized void queueMove(MotionEvent copy) {
            if (pending != null && compatible(pending.event, copy)) {
                pending.event.recycle();
                pending.event = copy;
                merged++;
            } else {
                pending = new AxisBatch(copy);
                worker.post(pending);
            }
        }

        private final class AxisBatch implements Runnable {
            MotionEvent event;
            AxisBatch(MotionEvent event) { this.event = event; }
            public void run() {
                MotionEvent sample;
                synchronized (Forwarder.this) {
                    if (pending == this) pending = null;
                    sample = event;
                }
                move(sample);
            }
        }

        boolean current() {
            return active == this && Host.panel == panel && !Host.panelVisible;
        }

        void fail(String error) {
            failed = true;
            main.post(() -> {
                if (active != this) return;
                stop();
                Host.panelNote = "Phone received: " + received + " • Android accepted: " + count + "\n" + error;
            });
        }

        void key(KeyEvent event) {
            if (!current() || failed) return;
            try {
                String error = remote.button(event);
                if (!error.isEmpty()) {
                    fail(error);
                    return;
                }
                if (event.getAction() == KeyEvent.ACTION_DOWN) held.put(event.getKeyCode(), event);
                else held.remove(event.getKeyCode());
                count++;
            } catch (Exception ex) {
                fail(ex.toString());
            }
        }

        void move(MotionEvent event) {
            try {
                if (!current() || failed) return;
                String error = remote.axes(event);
                if (!error.isEmpty()) {
                    fail(error);
                    return;
                }
                if (lastMove != null) lastMove.recycle();
                lastMove = event;
                count++;
            } catch (Exception ex) {
                fail(ex.toString());
            } finally {
                if (lastMove != event) event.recycle();
            }
        }

        void release() {
            try {
                if (Host.panel != panel) return;
                long now = SystemClock.uptimeMillis();
                for (KeyEvent event : held.values()) {
                    remote.button(KeyEvent.changeTimeRepeat(
                            KeyEvent.changeAction(event, KeyEvent.ACTION_UP), now, 0));
                }
                if (lastMove != null) {
                    MotionEvent.PointerProperties props = new MotionEvent.PointerProperties();
                    lastMove.getPointerProperties(0, props);
                    MotionEvent neutral = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1,
                            new MotionEvent.PointerProperties[]{props},
                            new MotionEvent.PointerCoords[]{new MotionEvent.PointerCoords()},
                            0, 0, 1, 1, lastMove.getDeviceId(), 0, lastMove.getSource(), 0);
                    try { remote.axes(neutral); } finally { neutral.recycle(); }
                }
            } catch (Exception ignored) {
                // The game or Shizuku may already have disconnected.
            } finally {
                if (lastMove != null) lastMove.recycle();
                worker.getLooper().quitSafely();
            }
        }
    }
}
