package com.tablink;
import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
public final class Welcome extends Activity {
    private TextView pad;
    private int events;
    private long lastUpdate;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        int actual=getWindowManager().getDefaultDisplay().getDisplayId();
        if(actual<=0||actual!=Host.panel){
            Host.panelNote="Android redirected the test to the phone.";
            finish();return;
        }
        Host.panelNote="Test app opened on display "+actual+". Choose a game on the phone.";
        LinearLayout card=(LinearLayout)PanelScreen.card(this,"App launch confirmed",
                "Display "+actual+" • Press A or move a stick before touching the phone.");
        pad=new TextView(this);
        pad.setTextColor(0xff74e2c8);
        pad.setTextSize(20);
        card.addView(pad);
        setContentView(card);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(pad!=null) pad.setText(focused?"Test has focus • Waiting for controller":"Test lost focus");
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (pad==null || !PadEvents.accept(event)) return super.dispatchKeyEvent(event);
        if (event.getAction()==KeyEvent.ACTION_DOWN)
            pad.setText("Received "+(++events)+" • "+KeyEvent.keyCodeToString(event.getKeyCode()));
        return true;
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (pad==null || !PadEvents.accept(event)) return super.dispatchGenericMotionEvent(event);
        events++;
        if (event.getEventTime()-lastUpdate>=100) {
            lastUpdate=event.getEventTime();
            pad.setText("Received "+events+" • Joystick");
        }
        return true;
    }
}
