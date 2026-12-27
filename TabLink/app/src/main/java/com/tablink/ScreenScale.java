package com.tablink;

// MediaProjection centers the phone image inside the encoder's 16:9 buffer.
// The SurfaceView fills the tablet before these center-pivot transforms.
final class ScreenScale {
    static final int FULL=0, ZOOM=1, FIT=2;
    /** Where a touch lands in the video frame, 0 to 1, given a centre-pivot scale. */
    static float fraction(float touch,int view,float scale){
        float f=(touch-view/2f)/(view*scale)+.5f;
        return f<0?0:f>1?1:f;
    }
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
