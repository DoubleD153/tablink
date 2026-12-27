package com.tablink;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;

/** Turns tablet touches into events on the Shizuku display. Called from one reader thread at a time. */
final class TouchInjector implements TouchSink {
    private final IPanelLauncher service;
    private final int display,width,height;
    private long downTime;
    private Wire.Touch held;
    private boolean reported;

    TouchInjector(IPanelLauncher service,int display,int width,int height){
        this.service=service;this.display=display;this.width=width;this.height=height;
    }

    @Override public synchronized void touch(Wire.Touch t){
        int masked=t.action & MotionEvent.ACTION_MASK;
        int index=(t.action & MotionEvent.ACTION_POINTER_INDEX_MASK)>>MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        if(t.ids.length==0||index>=t.ids.length)return;
        if(masked==MotionEvent.ACTION_DOWN){
            cancel();
            downTime=SystemClock.uptimeMillis();
        }else if(held==null)return;
        held=t;
        send(t,t.action);
        if(masked==MotionEvent.ACTION_UP||masked==MotionEvent.ACTION_CANCEL)held=null;
    }

    @Override public synchronized void cancel(){
        Wire.Touch last=held;
        if(last==null)return;
        held=null;
        send(last,MotionEvent.ACTION_CANCEL);
    }

    private void send(Wire.Touch t,int action){
        int count=t.ids.length;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[count];
        for(int i=0;i<count;i++){
            props[i]=new MotionEvent.PointerProperties();
            props[i].id=t.ids[i];
            props[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            coords[i]=new MotionEvent.PointerCoords();
            coords[i].x=t.x[i]*(width-1);
            coords[i].y=t.y[i]*(height-1);
            coords[i].pressure=1;
            coords[i].size=1;
        }
        MotionEvent event=null;
        try{
            event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,count,props,coords,
                    0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
            String error=service.touch(event,display);
            if(!error.isEmpty())report(error);
        }catch(Exception ex){
            report(ex.toString());
        }finally{
            if(event!=null)event.recycle();
        }
    }

    private void report(String error){
        if(reported)return;
        reported=true;
        Host.panelNote="Tablet touch failed • "+error;
    }
}
