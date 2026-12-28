package com.tablink;
public class StatsTest {
    public static void main(String[] args){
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
