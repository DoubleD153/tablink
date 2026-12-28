package com.tablink;
public class StatsTest {
    public static void main(String[] args){
        final long ms=FramePacer.MS;
        FramePacer p=new FramePacer();
        long base=1000*ms,previous=0,pts=0;
        // A 60 Hz source with alternating +/- 5 ms delivery jitter.
        for(int i=0;i<120;i++){
            pts=i*16667L;
            long arrival=base+pts*1000+(i==0?0:(i%2==0?-5:5)*ms);
            assert !p.late(pts,arrival);
            long due=p.schedule(pts,arrival,false);
            assert due>=arrival&&due-arrival<=14*ms;
            if(i>0)assert due-previous==16667000L;
            previous=due;
        }
        long stalled=previous+233*ms;
        assert p.late(pts+16667,stalled);
        assert p.schedule(pts+16667,stalled,false)==stalled;
        assert p.schedule(pts+33334,stalled+ms,true)==stalled+ms;
        assert p.schedule(0,stalled+2*ms,false)==stalled+10*ms;
        assert p.schedule(1000000,stalled+1000*ms,false)==stalled+1008*ms;
        GapWindow gaps=new GapWindow();
        gaps.received(0,base);gaps.received(16667,base+233*ms);
        gaps.released(base);gaps.released(base+240*ms);
        gaps.skipped(base+241*ms);
        assert gaps.summary(base+250*ms).contains("source 17 · arrival 233 · release 240 ms · 1 skips");
        assert gaps.summary(base+6000*ms).contains("arrival 0 · release 0 ms · 0 skips");
        System.out.println("60 Hz jitter, 233 ms stall, bounded pacing, reset and rolling gap tests passed");
        DecodeStats s=new DecodeStats();
        for(int i=0;i<300;i++){
            long start=(1L+i)*17000000L;
            s.submit(i,start);
            s.output(i,start+8000000L,false);
        }
        assert s.summary().contains("8 ms avg");
        s.submit(301,88888);
        s.output(301,99999,true);
        assert s.summary().contains("1 skipped");
        DecodeStats one=new DecodeStats();
        one.submit(1,100);
        assert !one.mayHaveNewer();
        one.submit(2,200);
        assert one.mayHaveNewer();
        one.output(1,300,true);
        assert !one.mayHaveNewer();
        one.output(2,3500200,false);
        assert one.summary().contains("3.5 ms avg");
        for(int i=0;i<120;i++){
            one.submit(i,1000);
            one.output(i,1000+(i<114?4000000L:26000000L),false);
        }
        assert one.summary().contains("5.1 ms avg") && one.summary().contains("4 ms p95");
        one.submit(121,1000);
        one.output(121,26001000,false);
        assert one.summary().contains("26 ms p95");
        assert VideoProfile.operatingRate(60)==60;
        assert VideoProfile.operatingRate(89.9)==60;
        assert VideoProfile.operatingRate(90)==90;
        assert VideoProfile.operatingRate(240)==120;
        assert VideoProfile.operatingRate(Double.NaN)==60;
        assert VideoProfile.decoderRank(true,true)>VideoProfile.decoderRank(true,false);
        assert VideoProfile.decoderRank(true,false)>VideoProfile.decoderRank(false,true);
        assert VideoProfile.decoderRank(false,true)>VideoProfile.decoderRank(false,false);
        System.out.println("Decoder ranking, pending frames and rolling latency tail passed");
        System.out.println("Decoder timer rollover and skipped frame count passed");
    }
}
