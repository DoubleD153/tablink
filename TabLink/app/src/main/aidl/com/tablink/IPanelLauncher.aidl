package com.tablink;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

interface IPanelLauncher {
    void destroy() = 16777114;
    String launch(String packageName, String activityName, int displayId) = 1;
    String connectPad(int gameUid) = 2;
    String button(in KeyEvent event) = 3;
    String axes(in MotionEvent event) = 4;
    String focusGame() = 5;
    int createGameDisplay(in Surface surface, int width, int height, int density, boolean desktop, boolean separateLock) = 6;
    boolean preferPhoneSink(boolean phoneIsHost) = 9;
    boolean tabletAwake() = 8;
    String touch(in MotionEvent event, int displayId) = 7;
}
