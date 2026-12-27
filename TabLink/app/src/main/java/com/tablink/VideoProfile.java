package com.tablink;

final class VideoProfile {
    static final int AUTO=0, WIDE=1, TABLET=2;
    static final int DEFAULT=3;
    static final int[] MBPS={8,4,18,28,40};
    static final String[] QUALITY={"Balanced • 8 Mbps","Fast • 4 Mbps","Detail • 18 Mbps",
            "Sharp • 28 Mbps","Maximum • 40 Mbps"};
    static final String[] SHAPE={"Auto • match tablet when supported","16:9 • standard HD","16:10 • tablet"};
    final int width, height, mbps;

    VideoProfile(int quality,int shape,boolean extend,boolean native60){
        boolean tablet=extend && (shape==TABLET || (shape==AUTO && native60));
        mbps=MBPS[quality];
        if(quality==1){
            width=1280;
            height=tablet?800:720;
        }else if(quality==0 && tablet){
            width=1600;
            height=1000;
        }else{
            width=1920;
            height=tablet?1200:1080;
        }
    }

    static boolean validRate(int rate){
        for(int mbps:MBPS)if(mbps==rate)return true;
        return false;
    }
}
