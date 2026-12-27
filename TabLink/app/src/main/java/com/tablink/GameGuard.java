package com.tablink;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import static android.view.WindowManager.LayoutParams.*;

// Main-thread only. No key events, no touch forwarding, no global brightness changes.
final class GameGuard {
    private static GameGuard instance;
    private final Host owner;
    private final WindowManager manager;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private TextView shield;
    private boolean armed;
    private final Runnable activate=()->{armed=false;show();};
    private final Runnable release=this::hide;
    private final Runnable safety=new Runnable(){
        public void run(){
            if(shield==null)return;
            if(!valid()||!shield.isAttachedToWindow()){hide();return;}
            ui.postDelayed(this,750);
        }
    };
    GameGuard(Host service){
        owner=service;manager=service.getSystemService(WindowManager.class);
        if(instance!=null)instance.hide();
        instance=this;
    }
    static boolean enabled(){return instance!=null&&instance.shield!=null;}
    static boolean pending(){return instance!=null&&instance.armed;}
    static void toggle(){
        if(instance==null)return;
        if(enabled()||pending())instance.hide();else instance.show();
    }
    static void delay(){
        if(instance==null)return;
        if(pending()||enabled()){instance.hide();return;}
        instance.armed=true;instance.ui.postDelayed(instance.activate,15000);
        Toast.makeText(instance.owner,"Open your game now. Hold the phone screen for 2 seconds to exit Game Guard.",Toast.LENGTH_LONG).show();
    }
    private boolean valid(){
        return instance==this&&owner.running&&Host.connected&&!owner.independent
            && Settings.canDrawOverlays(owner)
            && owner.getSystemService(PowerManager.class).isInteractive()
            && !owner.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private void show(){
        if(!valid()||shield!=null)return;
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT,
            TYPE_APPLICATION_OVERLAY,FLAG_NOT_FOCUSABLE|FLAG_KEEP_SCREEN_ON|FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        p.screenBrightness=0.01f;
        p.setTitle("TabLink Game Guard");
        TextView v=new TextView(owner);
        v.setText("Game Guard   •   Hold 2 seconds to exit");
        v.setTextSize(13);v.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        v.setPadding(0,(int)(owner.getResources().getDisplayMetrics().density*32),0,0);
        v.setTextColor(0xffffffff);v.setShadowLayer(4,0,1,0xff000000);
        v.setOnTouchListener((view,event)->{
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    view.animate().cancel();view.setAlpha(1f);
                    ui.removeCallbacks(release);ui.postDelayed(release,2000);break;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(release);view.animate().alpha(.12f).setDuration(500).start();break;
            }
            return true;
        });
        try{
            manager.addView(v,p);shield=v;
            v.animate().alpha(.12f).setStartDelay(2300).setDuration(600).start();
            ui.postDelayed(safety,750);
        }catch(RuntimeException err){hide();Toast.makeText(owner,"Game Guard unavailable. Check Appear on top.",Toast.LENGTH_LONG).show();}
    }
    private void hide(){
        ui.removeCallbacksAndMessages(null);armed=false;
        TextView v=shield;shield=null;
        if(v!=null)try{manager.removeViewImmediate(v);}catch(IllegalArgumentException ignored){}
    }
    void destroy(){hide();if(instance==this)instance=null;}
}
