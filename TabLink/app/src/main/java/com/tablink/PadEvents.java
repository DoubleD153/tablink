package com.tablink;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

final class PadEvents {
    static boolean accept(KeyEvent event) {
        int key = event.getKeyCode();
        boolean dpad = key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER;
        if (KeyEvent.isGamepadButton(key)) return true;
        if (!dpad) return false;
        InputDevice device = event.getDevice();
        return event.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || event.isFromSource(InputDevice.SOURCE_DPAD)
                || (device != null && (device.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || device.supportsSource(InputDevice.SOURCE_JOYSTICK)));
    }

    static boolean accept(MotionEvent event) {
        return event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                && event.getActionMasked() == MotionEvent.ACTION_MOVE;
    }
}
