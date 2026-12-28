package com.tablink;

final class VideoProfile {
    static final int AUTO=0, WIDE=1, TABLET=2;
    static final int DEFAULT=3, GAME=5;
    static final int[] MBPS={8,4,18,28,40,18};
    static final String[] QUALITY={"Balanced • 8 Mbps","Fast • 4 Mbps","Detail • 18 Mbps",
            "Sharp • 28 Mbps","Maximum • 40 Mbps","Game • lower delay · 18 Mbps"};
    static final String[] SHAPE={"Auto • match tablet when supported","16:9 • standard HD","16:10 • tablet"};
    final int width, height, mbps;

    VideoProfile(int quality,int shape,boolean extend,boolean native60){
        boolean tablet=extend && (shape==TABLET || (shape==AUTO && native60));
        mbps=MBPS[quality];
        if(quality==GAME){
            // Existing USB dimensions also work with 1.21 tablets.
            width=tablet?1600:1280;
            height=tablet?1000:720;
        }else if(quality==1){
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

    private VideoProfile(int width,int height,int mbps){
        this.width=width;this.height=height;this.mbps=mbps;
    }
    VideoProfile forHotspot(boolean quick){
        if(!quick||width<=1600)return this;
        return new VideoProfile(1600,height==1200?1000:900,mbps);
    }

    int initialRate(boolean wireless,boolean extraDetail,int quality){
        if(!wireless||!extraDetail)return mbps;
        if(quality==GAME)return 28;
        if(quality==DEFAULT)return 40;
        return mbps;
    }

    static int operatingRate(double supported){
        if(supported>=120)return 120;
        if(supported>=90)return 90;
        return 60;
    }

    static int decoderRank(boolean lowLatency,boolean dedicated){
        // Capability takes priority over component naming. Preserve system
        // order for equal candidates, including otherwise ordinary hardware.
        return 1+(lowLatency?2:0)+(dedicated?1:0);
    }

    static boolean validRate(int rate){
        for(int mbps:MBPS)if(mbps==rate)return true;
        return false;
    }
}

// Tablet reports one application round trip per half second. Only the stream
// thread updates this state. No change in resolution, codec or frame cadence.
final class HotspotRate {
    private final int ceiling,floor;
    private int rate,slow,good,blocked;
    private long previous=-1,holdUntil;
    HotspotRate(int selected){this(selected,false);}
    HotspotRate(int selected,boolean quick){
        ceiling=selected;
        rate=quick?Math.min(16,selected):selected;
        floor=Math.min(8,selected);
    }
    int current(){return rate;}
    // Leave space for several TLS records during a frame burst at low rates.
    static int sendBuffer(int mbps){
        return Math.max(49152,Math.min(65536,mbps*2048));
    }
    // UDP lost a picture for good: step down once, then let good readings restore it.
    void lost(long now){
        if(now<holdUntil)return;
        rate=Math.max(floor,rate*4/5);
        holdUntil=now+2000;
        slow=good=0;
    }
    void writeTime(long ms){
        // Saturated writes matter only when the tablet also observes delay.
        if(ms>=22)blocked++;
    }
    void sample(long now,int tripMs){
        if(previous<0||now-previous>2500){
            slow=good=blocked=0;
        }
        previous=now;
        boolean congested=tripMs>=45||(tripMs>=28&&blocked>=3);
        boolean clear=tripMs<=28&&blocked<3;
        blocked=0;
        if(now<holdUntil)return;
        slow=congested?slow+1:0;
        good=clear?good+1:0;
        if(slow>=2){
            rate=Math.max(floor,tripMs>=100?rate*2/3:rate*4/5);
            holdUntil=now+1500;
            slow=good=0;
        }else if(good>=6){
            rate=Math.min(ceiling,rate+Math.max(2,ceiling/10));
            good=0;
        }
    }
}
