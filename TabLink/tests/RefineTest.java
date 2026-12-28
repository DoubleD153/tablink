package com.tablink;

import java.net.*;
import java.util.*;

class RefineTest {
    static boolean step(TwoFingerTap t,int action,long now,int[] ids,float... xy){
        float[] x=new float[ids.length],y=new float[ids.length];
        for(int i=0;i<ids.length;i++){x[i]=xy[i*2];y[i]=xy[i*2+1];}
        return t.completes(action,ids,x,y,now);
    }
    static boolean gesture(long second,long end,float drift){
        TwoFingerTap t=new TwoFingerTap(1920,1200);
        int[] one={0},two={0,1};
        assert !step(t,0,1000,one,.3f,.3f);
        assert !step(t,5|(1<<8),1000+second,two,.3f,.3f,.4f,.3f);
        assert !step(t,2,1000+second+10,two,.3f+drift,.3f,.4f+drift,.3f);
        assert !step(t,6,1000+end-5,two,.3f+drift,.3f,.4f+drift,.3f);
        boolean tap=step(t,1,1000+end,new int[]{1},.4f+drift,.3f);
        if(tap)assert t.clickX()==.3f&&t.clickY()==.3f;
        return tap;
    }
    public static void main(String[] args)throws Exception{
        assert gesture(30,120,0);
        assert gesture(30,120,.005f);
        assert !gesture(30,120,.1f);   // scroll
        assert !gesture(30,600,0);     // hold
        assert !gesture(220,260,0);    // second finger much later
        TwoFingerTap single=new TwoFingerTap(1920,1200);
        step(single,0,0,new int[]{0},.5f,.5f);
        assert !step(single,1,80,new int[]{0},.5f,.5f);
        TwoFingerTap three=new TwoFingerTap(1920,1200);
        step(three,0,0,new int[]{0},.5f,.5f);
        step(three,5,10,new int[]{0,1},.5f,.5f,.6f,.5f);
        step(three,5,20,new int[]{0,1,2},.5f,.5f,.6f,.5f,.7f,.5f);
        assert !step(three,1,90,new int[]{0},.5f,.5f);

        InetAddress loop=InetAddress.getByName("127.0.0.1");
        try(Discovery.Responder phone=new Discovery.Responder(0);DatagramSocket tablet=new DatagramSocket()){
            assert loop.equals(Discovery.find(tablet,Collections.singletonList(loop),phone.port(),2000));
            // Unrelated traffic is ignored.
            tablet.send(new DatagramPacket(new byte[]{1,2,3},3,loop,phone.port()));
            tablet.setSoTimeout(200);
            try{tablet.receive(new DatagramPacket(new byte[64],64));throw new AssertionError("answered noise");}
            catch(SocketTimeoutException expected){}
        }
        try(DatagramSocket tablet=new DatagramSocket();DatagramSocket silent=new DatagramSocket(0,loop)){
            assert Discovery.find(tablet,Collections.singletonList(loop),silent.getLocalPort(),200)==null;
        }
        assert Discovery.broadcast(new byte[]{(byte)192,(byte)168,1,37},24).getHostAddress().equals("192.168.1.255");
        assert Discovery.broadcast(new byte[]{10,1,2,3},20).getHostAddress().equals("10.1.15.255");
        System.out.println("Two-finger tap and phone search checks passed");
    }
}
