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
    boolean backedUp(){return pending>=4;}

    synchronized void submit(long stamp,long now){
        if(submitted[cursor]==0)pending++;
        pts[cursor]=stamp;submitted[cursor]=now;
        cursor=(cursor+1)%pts.length;
    }
    boolean mayHaveNewer(){return pending>1;}

    synchronized void output(long stamp,long now,boolean skip){
        if(skip){skipped++;}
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
        return mode+"\n"+result+" • "+drops+" skipped total"+(transport.isEmpty()?"":"\n"+transport);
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
