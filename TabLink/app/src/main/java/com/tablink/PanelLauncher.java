package com.tablink;

import android.os.IBinder;
import android.content.ComponentName;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import java.lang.reflect.Method;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs only in the Shizuku user service. No shell command strings or USB input. */
public final class PanelLauncher extends IPanelLauncher.Stub {
    // Only negotiate this phone as a power sink + USB peripheral before DeX.
    // Never choose between multiple ports or override an unsupported combination.
    @Override public synchronized boolean preferPhoneSink(boolean phoneIsHost) {
        if(game.active())return false;
        try {
            Class<?> api=Class.forName("android.hardware.usb.IUsbManager");
            IBinder binder=(IBinder)Class.forName("android.os.ServiceManager")
                    .getMethod("getService",String.class).invoke(null,"usb");
            Object manager=Class.forName(api.getName()+"$Stub").getMethod("asInterface",IBinder.class)
                    .invoke(null,binder);
            java.util.List<?> ports=(java.util.List<?>)api.getMethod("getPorts").invoke(manager);
            if(ports==null || ports.size()!=1)return false;
            Object port=ports.get(0);
            java.lang.reflect.Field name=port.getClass().getDeclaredField("mId");
            name.setAccessible(true);
            String id=(String)name.get(port);
            Object status=api.getMethod("getPortStatus",String.class).invoke(manager,id);
            if(status==null)return false;
            Class<?> type=status.getClass();
            int power=(Integer)type.getMethod("getCurrentPowerRole").invoke(status);
            int data=(Integer)type.getMethod("getCurrentDataRole").invoke(status);
            int sink=type.getField("POWER_ROLE_SINK").getInt(null);
            int device=type.getField("DATA_ROLE_DEVICE").getInt(null);
            boolean supported=(Boolean)type.getMethod("isRoleCombinationSupported",int.class,int.class)
                    .invoke(status,sink,device);
            if(!Startup.shouldSwap(phoneIsHost,power,data,supported))return false;
            api.getMethod("setPortRoles",String.class,int.class,int.class).invoke(manager,id,sink,device);
            return true; // A request only. Re-enumeration is checked by the connector.
        }catch(Exception unsupported){
            android.util.Log.i("TabLink","USB role change unavailable: "+unsupported.getClass().getSimpleName());
            return false;
        }
    }

    private final GameDisplay game = new GameDisplay();

    @Override public synchronized int createGameDisplay(Surface surface, int width, int height, int density, boolean desktop, boolean separateLock) {
        try {
            return game.open(surface, width, height, density, desktop, separateLock);
        } catch (Exception ex) {
            throw new IllegalStateException("Game display: " + (ex.getCause() == null ? ex : ex.getCause()));
        } finally {
            surface.release();
        }
    }
    @Override public synchronized boolean tabletAwake() { return game.holding(); }
    private int panel = -1;
    private String launchedPackage;
    private int uid = -1;
    private Object input;
    private Method setDisplay, inject;

    @Override public synchronized String focusGame() {
        if (panel <= 0 || launchedPackage == null) return "Launch a game on the tablet first.";
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "activity_task");
            Class<?> tasks = Class.forName("android.app.IActivityTaskManager");
            Object manager = Class.forName("android.app.IActivityTaskManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            // Move the tablet's top task to the front so Android routes the physical pad itself.
            tasks.getMethod("focusTopTask", int.class).invoke(manager, panel);
            if (game.active()) {
                return "Focus requested on game display " + panel + ". Try the controller or start the relay.";
            }
            Method focused = tasks.getMethod("getFocusedRootTaskInfo");
            int actual = -1;
            for (int attempt = 0; attempt < 8; attempt++) {
                Thread.sleep(100);
                Object task = focused.invoke(manager);
                if (task == null) continue;
                actual = task.getClass().getField("displayId").getInt(task);
                ComponentName top = (ComponentName) task.getClass().getField("topActivity").get(task);
                if (actual == panel && top != null && launchedPackage.equals(top.getPackageName())) {
                    return "Game focused on display " + panel + ". Try the Xbox controller now.";
                }
            }
            if (actual == panel) return "Tablet focused. Could not confirm the game. Try the controller.";
            return "Game focus unconfirmed. Android reports display " + actual + ", expected " + panel + ".";
        } catch (Exception ex) {
            Throwable reason = ex.getCause() == null ? ex : ex.getCause();
            return "Focus check failed: " + reason;
        }
    }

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

    @Override public synchronized String touch(MotionEvent event, int displayId) {
        try {
            // Only ever inject into the display this service created.
            if (!game.is(displayId)) return "Tablet display is closed";
            if (!event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)
                    && !event.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) return "Not a touch event";
            if (inject == null) resolveInput();
            setDisplay.invoke(event, displayId);
            // Mode 0 does not wait for the app; uid -1 allows any window on our display.
            if (Boolean.TRUE.equals(inject.invoke(input, event, 0, -1))) return "";
            return "Android rejected the touch";
        } catch (Exception ex) {
            return String.valueOf(ex.getCause() == null ? ex : ex.getCause());
        } finally {
            event.recycle();
        }
    }

    private void resolveInput() throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "input");
        input = Class.forName("android.hardware.input.IInputManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
        setDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
        inject = Class.forName("android.hardware.input.IInputManager")
                .getMethod("injectInputEventToTarget", InputEvent.class, int.class, int.class);
    }

    @Override public void destroy() {
        game.close();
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
                            line.contains("Permission Denial") || (line.startsWith("Warning:")
                            && !line.contains("brought to the front") && !line.contains("intent has been delivered"))) {
                        return line.substring(0, Math.min(300, line.length()));
                    }
                }
            }
            if (command.exitValue() != 0) return "Android exit code " + command.exitValue();
            panel = displayId;
            launchedPackage = packageName;
            return "";
        } catch (Exception ex) {
            return ex.toString();
        } finally {
            if (command != null && command.isAlive()) command.destroyForcibly();
        }
    }
}
