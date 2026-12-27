package com.tablink;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Runs only in the Shizuku user service. No shell command strings or USB input. */
public final class PanelLauncher extends IPanelLauncher.Stub {
    @Override public void destroy() {
        System.exit(0);
    }

    @Override public String launch(String packageName, String activityName, int displayId) {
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
            return command.exitValue() == 0 ? "" : "Android exit code " + command.exitValue();
        } catch (Exception ex) {
            return ex.toString();
        } finally {
            if (command != null && command.isAlive()) command.destroyForcibly();
        }
    }
}
