package com.tablink;

import android.os.IBinder;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs only in the Shizuku user service. No shell command strings or USB input. */
public final class PanelLauncher extends IPanelLauncher.Stub {
    private int panel = -1;
    private int uid = -1;
    private Object input;
    private Method setDisplay, inject;

    @Override public synchronized String connectPad(int gameUid) {
        if (panel <= 0 || gameUid < 10000) return "Launch a game on the tablet first.";
        try {
            // Resolve the system input service inside the Shizuku process only.
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "input");
            input = Class.forName("android.hardware.input.IInputManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            setDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
            inject = Class.forName("android.hardware.input.IInputManager")
                    .getMethod("injectInputEventToTarget", InputEvent.class, int.class, int.class);
            uid = gameUid;
            return "";
        } catch (Exception ex) {
            return "Controller routing unavailable: " + ex;
        }
    }

    private synchronized String send(InputEvent event) {
        if (uid < 0 || panel <= 0) return "Controller disconnected";
        try {
            setDisplay.invoke(event, panel);
            // WAIT_FOR_RESULT reports a wrong foreground app instead of silently dropping it.
            if (Boolean.TRUE.equals(inject.invoke(input, event, 1, uid))) return "";
            return "Input rejected. Check that the selected game is visible.";
        } catch (Exception ex) {
            return String.valueOf(ex.getCause() == null ? ex : ex.getCause());
        }
    }

    @Override public String button(KeyEvent event) {
        return PadEvents.accept(event) ? send(event) : "Unsupported gamepad button";
    }

    @Override public String axes(MotionEvent event) {
        try {
            return PadEvents.accept(event) ? send(event) : "Unsupported joystick input";
        } finally {
            event.recycle();
        }
    }

    @Override public void destroy() {
        System.exit(0);
    }

    @Override public synchronized String launch(String packageName, String activityName, int displayId) {
        panel = uid = -1;
        if (displayId <= 0 || !packageName.matches("[A-Za-z][A-Za-z0-9_.]*")
                || !activityName.matches("[A-Za-z_.$][A-Za-z0-9_.$]*")) {
            return "Invalid display or app";
        }
        Process command = null;
        try {
            command = new ProcessBuilder("/system/bin/cmd", "activity", "start-activity",
                    "--user", "current", "--display", Integer.toString(displayId),
                    "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                    "-f", "0x10000000", "-n", packageName + "/" + activityName)
                    .redirectErrorStream(true).start();
            if (!command.waitFor(6, TimeUnit.SECONDS)) return "Launch timed out";
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    command.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.contains("Error") || line.contains("Exception") ||
                            line.contains("Permission Denial") || line.startsWith("Warning:")) {
                        return line.substring(0, Math.min(300, line.length()));
                    }
                }
            }
            if (command.exitValue() != 0) return "Android exit code " + command.exitValue();
            panel = displayId;
            return "";
        } catch (Exception ex) {
            return ex.toString();
        } finally {
            if (command != null && command.isAlive()) command.destroyForcibly();
        }
    }
}
