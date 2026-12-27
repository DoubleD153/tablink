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
        System.out.println("Decoder timer rollover and skipped frame count passed");
    }
}
