package com.tablink;

/** Receives tablet touches on the phone. */
interface TouchSink {
    void touch(Wire.Touch touch);
    void cancel();
}
