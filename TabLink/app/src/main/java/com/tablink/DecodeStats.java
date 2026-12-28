package com.tablink;

import java.util.Arrays;

// One tablet clock, from decoder submission to the selected output buffer.
// Count skips separately. Never subtract a phone timestamp from a tablet clock.
final class DecodeStats {
    volatile String mode="Standard";
    volatile String transport="";
    private final long[] pts=new long[64],submitted=new long[64],samples=new long[120];
    private int cursor,skipped,count,next;
    private volatile int pending;
    private final RecentWait writes=new RecentWait(),feeds=new RecentWait();
    void writeTime(long now,long ms){writes.add(now,ms);}
    void inputDelay(long arrival,long ready){feeds.add(ready,(ready-arrival)/1000000);}
    private final GapWindow gaps=new GapWindow();
    private volatile boolean hotspot,smoothed;
    void track(boolean smooth){hotspot=true;smoothed=smooth;}
    void received(long stamp,long now){if(hotspot)gaps.received(stamp,now);}
    void released(long now){if(hotspot)gaps.released(now);}
    boolean backedUp(){return pending>=4;}

    synchronized void submit(long stamp,long now){
        if(submitted[cursor]==0)pending++;
        pts[cursor]=stamp;submitted[cursor]=now;
        cursor=(cursor+1)%pts.length;
    }
    boolean mayHaveNewer(){return pending>1;}

    synchronized void output(long stamp,long now,boolean skip){
        if(skip){skipped++;if(hotspot)gaps.skipped(now);}
        for(int offset=1;offset<=pts.length;offset++){
            int i=(cursor-offset+pts.length)%pts.length;
            if(pts[i]!=stamp||submitted[i]==0)continue;
            long dt=now-submitted[i];
            submitted[i]=0;
            pending--;
            if(!skip && dt>=0 && dt<2000000000L){
                samples[next]=dt;
                next=(next+1)%samples.length;
                if(count<samples.length)count++;
            }
            return;
        }
    }
    private static String ms(long nanos){
        long tenth=(nanos+50000)/100000;
        return tenth%10==0?Long.toString(tenth/10):(tenth/10)+"."+(tenth%10);
    }
    String summary(){
        long[] recent;
        int drops;
        synchronized(this){
            recent=Arrays.copyOf(samples,count);
            drops=skipped;
        }
        String result="Decoder warming up";
        if(recent.length>0){
            Arrays.sort(recent);
            long sum=0;
            for(long sample:recent)sum+=sample;
            long p95=recent[(recent.length*95-1)/100];
            result="Tablet decode "+ms(sum/recent.length)+" ms avg · "+ms(p95)+" ms p95";
        }
        return mode+"\n"+result+" • "+drops+" skipped total"+(transport.isEmpty()?"":"\n"+transport)+
            (hotspot?"\n"+gaps.summary(System.nanoTime())+(smoothed?" · paced":" · direct")+
                    "\n5 s peak · phone send "+writes.peak(System.nanoTime())+" · tablet feed "+feeds.peak(System.nanoTime()):"");
    }
}

// The probe travels through the same encrypted stream as video and touch.
final class TripWindow {
    private final int[] samples=new int[20];
    private int cursor,count;
    String add(int ms){
        samples[cursor]=ms;
        cursor=(cursor+1)%samples.length;
        count=Math.min(count+1,samples.length);
        int sum=0,peak=0;
        for(int i=0;i<count;i++){
            sum+=samples[i];
            peak=Math.max(peak,samples[i]);
        }
        return "Stream round trip • "+ms+" ms · "+((sum+count/2)/count)+" avg · "+peak+" peak";
    }
}

// One renderer per session. Use differences between source timestamps only.
// A modest lead absorbs short bursts without building a growing playback queue.
final class FramePacer {
    static final long MS=1000000L, LIMIT=14*MS;
    private long lastPts, due;
    private boolean started;
    private boolean continuous(long pts){
        return started&&pts>lastPts&&pts-lastPts<=50000;
    }
    boolean late(long pts,long now){
        return continuous(pts)&&now-(due+(pts-lastPts)*1000L)>17*MS;
    }
    long schedule(long pts,long now,boolean backlog){
        if(backlog)due=now;
        else if(!continuous(pts))due=now+8*MS;
        else{
            long target=due+(pts-lastPts)*1000L;
            // Expire stale deadlines after a stall. Do not replay old time.
            if(target<now-17*MS)due=now;
            else due=Math.min(now+LIMIT,Math.max(now-6*MS,target));
        }
        started=true;
        lastPts=pts;
        return Math.max(now,due);
    }
}

// Five seconds of maxima. Arrival is measured at the end of each network read. Release is output to the surface, not a panel scanout time.
final class GapWindow {
    private static final long WINDOW=5000000000L;
    private final long[] times=new long[1024];
    private final int[] source=new int[1024],arrival=new int[1024],release=new int[1024],drops=new int[1024];
    private int next;
    private long lastPts,lastArrival,lastRelease;
    private void add(long now,int a,int b,int c,int d){
        times[next]=now;source[next]=a;arrival[next]=b;release[next]=c;drops[next]=d;
        next=(next+1)%times.length;
    }
    private int millis(long nanos){return (int)Math.min(9999,Math.max(0,(nanos+500000)/1000000));}
    synchronized void received(long stamp,long now){
        if(lastArrival!=0)add(now,millis((stamp-lastPts)*1000),millis(now-lastArrival),0,0);
        lastPts=stamp;lastArrival=now;
    }
    synchronized void released(long now){
        if(lastRelease!=0)add(now,0,0,millis(now-lastRelease),0);
        lastRelease=now;
    }
    synchronized void skipped(long now){add(now,0,0,0,1);}
    synchronized String summary(long now){
        int a=0,b=0,c=0,d=0;
        for(int i=0;i<times.length;i++){
            if(times[i]==0||now-times[i]>WINDOW)continue;
            a=Math.max(a,source[i]);b=Math.max(b,arrival[i]);c=Math.max(c,release[i]);d+=drops[i];
        }
        return "Max gap (5 s) · source "+a+" · arrival "+b+" · release "+c+" ms · "+d+" skips";
    }
}

final class RecentWait {
    private final long[] when=new long[512],value=new long[512];
    private int next;
    synchronized void add(long now,long ms){
        when[next]=now;value[next]=ms;next=(next+1)%when.length;
    }
    synchronized String peak(long now){
        long peak=-1;
        for(int i=0;i<when.length;i++)
            if(when[i]!=0&&now-when[i]<=5000000000L)peak=Math.max(peak,value[i]);
        return peak<0?"—":peak+" ms";
    }
}
