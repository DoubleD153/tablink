package com.tablink;

interface IPanelLauncher {
    void destroy() = 16777114;
    String launch(String packageName, String activityName, int displayId) = 1;
}
