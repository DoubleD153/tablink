package com.tablink;

// MediaProjection centers the phone image inside the encoder's 16:9 buffer.
// The SurfaceView fills the tablet before these center-pivot transforms.
final class ScreenScale {
    static final int FULL=0, ZOOM=1, FIT=2;
    static float[] scales(int mode,int vw,int vh,int sw,int sh){
        return scales(mode,vw,vh,sw,sh,16f/9f);
    }
    static float[] scales(int mode,int vw,int vh,int sw,int sh,float enc){
        if(vw<=0||vh<=0||sw<=0||sh<=0)return new float[]{1,1};
        float src=(float)sw/sh, dst=(float)vw/vh;
        float x=Math.max(1f,enc/src), y=Math.max(1f,src/enc);
        if(mode==ZOOM){x*=Math.max(1f,src/dst);y*=Math.max(1f,dst/src);}
        if(mode==FIT){x*=Math.min(1f,src/dst);y*=Math.min(1f,dst/src);}
        return new float[]{x,y};
    }
}
