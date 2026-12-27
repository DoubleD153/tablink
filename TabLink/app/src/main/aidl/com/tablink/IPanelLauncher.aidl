package com.tablink;
import android.view.KeyEvent;
import android.view.MotionEvent;

interface IPanelLauncher {
    void destroy() = 16777114;
    String launch(String packageName, String activityName, int displayId) = 1;
    String connectPad(int gameUid) = 2;
    String button(in KeyEvent event) = 3;
    String axes(in MotionEvent event) = 4;
    String focusGame() = 5;
}
