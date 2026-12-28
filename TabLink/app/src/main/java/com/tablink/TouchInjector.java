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
    private final TwoFingerTap tap;
    private final boolean rightClick;

    TouchInjector(IPanelLauncher service,int display,int width,int height,boolean rightClick){
        this.tap=new TwoFingerTap(width,height);this.rightClick=rightClick;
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
        if(tap.completes(t.action,t.ids,t.x,t.y,SystemClock.uptimeMillis())&&rightClick){
            // Withdraw the two-finger touch, then click where the first finger landed.
            cancel();
            click(tap.clickX(),tap.clickY());
            return;
        }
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

    private void click(float x,float y){
        long now=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties[] props={new MotionEvent.PointerProperties()};
        props[0].toolType=MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords[] coords={new MotionEvent.PointerCoords()};
        coords[0].x=x*(width-1);coords[0].y=y*(height-1);coords[0].pressure=1;
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,1,props,coords,
                    0,action==MotionEvent.ACTION_DOWN?MotionEvent.BUTTON_SECONDARY:0,1,1,0,0,InputDevice.SOURCE_MOUSE,0);
            try{
                String error=service.touch(event,display);
                if(!error.isEmpty())report(error);
            }catch(Exception ex){report(ex.toString());}
            finally{event.recycle();}
        }
    }

    private void report(String error){
        if(reported)return;
        reported=true;
        Host.panelNote="Tablet touch failed • "+error;
    }
}
