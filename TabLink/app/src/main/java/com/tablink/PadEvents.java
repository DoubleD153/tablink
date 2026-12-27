package com.tablink;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

final class PadEvents {
    static boolean accept(KeyEvent event) {
        int key = event.getKeyCode();
        boolean dpad = key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER;
        return (event.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || (dpad && event.isFromSource(InputDevice.SOURCE_DPAD)))
                && (dpad || KeyEvent.isGamepadButton(key));
    }

    static boolean accept(MotionEvent event) {
        return event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                && event.getActionMasked() == MotionEvent.ACTION_MOVE;
    }
}
