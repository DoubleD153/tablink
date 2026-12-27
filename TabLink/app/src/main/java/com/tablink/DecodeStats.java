package com.tablink;

// One device clock. Measures decoder submission to output only, never controller latency.
final class DecodeStats {
    private final long[] pts=new long[64],submitted=new long[64];
    private int cursor,skipped,count;
    private long sum,mean;
    synchronized void submit(long stamp,long now){
        pts[cursor]=stamp;submitted[cursor]=now;
        cursor=(cursor+1)%pts.length;
    }
    synchronized void output(long stamp,long now,boolean skip){
        if(skip)skipped++;
        for(int i=0;i<pts.length;i++){
            if(pts[i]!=stamp||submitted[i]==0)continue;
            long dt=now-submitted[i];submitted[i]=0;
            if(!skip && dt>=0 && dt<2000000000L){
                sum+=dt;
                if(++count==30){mean=sum/count;sum=0;count=0;}
            }
            return;
        }
    }
    synchronized String summary(){
        return (mean==0?"Decoder warming up":"Tablet decode "+((mean+500000)/1000000)+" ms avg")+" • "+skipped+" skipped";
    }
}
