package com.tablink;

/**
 * Spots a short, still, two-finger tap in the tablet's touch stream so the phone can
 * turn it into a right-click. Scrolls, pinches and long holds are left alone.
 */
final class TwoFingerTap {
    static final long TOGETHER=150, LIMIT=300;
    static final float SLOP=14f;
    // MotionEvent action values, repeated here so this can be tested off the device.
    private static final int DOWN=0,UP=1,MOVE=2,CANCEL=3,POINTER_DOWN=5,POINTER_UP=6;
    private final int width,height;
    private long began;
    private boolean possible,paired;
    private int firstId,secondId;
    private float x1,y1,x2,y2;

    TwoFingerTap(int width,int height){this.width=width;this.height=height;}

    /** True when this event completes a two-finger tap. */
    boolean completes(int action,int[] ids,float[] x,float[] y,long now){
        int masked=action&0xff;
        if(masked==DOWN){
            possible=ids.length==1;paired=false;began=now;
            if(possible){firstId=ids[0];x1=x[0];y1=y[0];}
            return false;
        }
        if(!possible)return false;
        if(masked==CANCEL||ids.length>2||now-began>LIMIT){possible=false;return false;}
        if(masked==POINTER_DOWN){
            if(paired||ids.length!=2||now-began>TOGETHER){possible=false;return false;}
            int second=ids[0]==firstId?1:0;
            secondId=ids[second];x2=x[second];y2=y[second];paired=true;
        }
        for(int i=0;i<ids.length;i++){
            if(ids[i]==firstId&&moved(x[i]-x1,y[i]-y1))possible=false;
            if(paired&&ids[i]==secondId&&moved(x[i]-x2,y[i]-y2))possible=false;
        }
        if(masked==UP){
            boolean tap=possible&&paired;
            possible=false;
            return tap;
        }
        return false;
    }
    private boolean moved(float dx,float dy){
        float px=dx*width,py=dy*height;
        return px*px+py*py>SLOP*SLOP*4;
    }
    float clickX(){return x1;}
    float clickY(){return y1;}
}
