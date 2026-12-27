package com.tablink;

import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.IBinder;
import android.view.Surface;
import java.lang.reflect.Method;
import java.util.concurrent.Executor;

/** Display created inside the Shizuku user service. Its binder owns the display lifetime. */
final class GameDisplay {
    private Object manager;
    private Object token;
    private Method release;
    private int displayId = -1;
    boolean active() { return token != null; }
    boolean is(int id) { return token != null && displayId == id; }

    int open(Surface output, int width, int height, int density, boolean desktop, boolean separateLock) throws Exception {
        if (token != null) throw new IllegalStateException("Game display already active");
        Class<?> api = Class.forName("android.hardware.display.IDisplayManager");
        Class<?> callback = Class.forName("android.hardware.display.IVirtualDisplayCallback");
        Class<?> config = Class.forName("android.hardware.display.VirtualDisplayConfig");
        Class<?> builder = Class.forName(config.getName() + "$Builder");
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "display");
        manager = Class.forName(api.getName() + "$Stub").getMethod("asInterface", IBinder.class)
                .invoke(null, binder);
        release = api.getMethod("releaseVirtualDisplay", callback);
        int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | flag("TRUSTED") | flag("OWN_FOCUS") | flag("DESTROY_CONTENT_ON_REMOVAL");
        // DeX needs a display that accepts touch and draws its own taskbar (hidden AOSP flags 6 and 9).
        if (desktop) flags |= (1 << 6) | (1 << 9);
        Method create = api.getMethod("createVirtualDisplay", config, callback,
                Class.forName("android.media.projection.IMediaProjection"), String.class);
        int[] choices = {flags};
        if (separateLock) {
            try {
                choices = new int[]{flags | flag("OWN_DISPLAY_GROUP") | flag("ALWAYS_UNLOCKED"), flags};
            } catch (ReflectiveOperationException unavailable) {
                // Older systems still support the original display.
            }
        }
        Object lifecycle = null;
        int id = 0;
        boolean isolated = false;
        Exception refused = null;
        for (int choice : choices) {
            lifecycle = Class.forName("android.hardware.display.DisplayManagerGlobal$VirtualDisplayCallback")
                    .getConstructor(VirtualDisplay.Callback.class, Executor.class).newInstance(null, null);
            Object settings = builder.getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(desktop ? "TabLink DeX" : "TabLink Game", width, height, density);
            builder.getMethod("setSurface", Surface.class).invoke(settings, output);
            builder.getMethod("setFlags", int.class).invoke(settings, choice);
            Object spec = builder.getMethod("build").invoke(settings);
            try {
                id = (int) create.invoke(manager, spec, lifecycle, null, "com.android.shell");
            } catch (java.lang.reflect.InvocationTargetException error) {
                refused = error;
            }
            if (id > 0) { isolated = choice != flags; break; }
        }
        if (id <= 0) throw refused != null ? refused : new IllegalStateException("Android refused the game display");
        token = lifecycle;
        displayId = id;
        if (isolated) holdTablet(id);
        return id;
    }

    private static int flag(String name) throws Exception {
        return DisplayManager.class.getField("VIRTUAL_DISPLAY_FLAG_" + name).getInt(null);
    }

    // A CPU lock alone does not keep the virtual display's power group rendering.
    // Only use the display-specific API. Never acquire a global screen lock.
    private Object power;
    private IBinder hold;
    private Method drop;
    boolean holding() { return hold != null; }
    private void holdTablet(int id) {
        if (id <= 0) return;
        try {
            Class<?> api = Class.forName("android.os.IPowerManager");
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "power");
            power = Class.forName(api.getName()+"$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);
            drop = api.getMethod("releaseWakeLock",IBinder.class,int.class);
            Method acquire = api.getMethod("acquireWakeLock",IBinder.class,int.class,String.class,String.class,
                    android.os.WorkSource.class,String.class,int.class,Class.forName("android.os.IWakeLockCallback"));
            IBinder token = new android.os.Binder();
            acquire.invoke(power,token,android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                    "TabLink:tablet","com.android.shell",null,null,id,null);
            hold = token;
        } catch (Exception unsupported) {
            android.util.Log.w("TabLink","Separate display power request unavailable",unsupported);
        }
    }

    void close() {
        if (hold != null) {
            try { drop.invoke(power,hold,0); } catch (Exception ignored) {}
            hold = null;
        }
        if (token == null) return;
        try {
            release.invoke(manager, token);
        } catch (Exception ignored) {
            // Android also releases the display on binder death.
        } finally {
            token = null;
        }
    }
}
