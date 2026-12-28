package com.tablink;

import java.io.*;

class QualityTest {
    static DataInputStream input(ByteArrayOutputStream data) {
        return new DataInputStream(new ByteArrayInputStream(data.toByteArray()));
    }

    public static void main(String[] args) throws Exception {
        ByteArrayOutputStream mix=new ByteArrayOutputStream();
        DataOutputStream link=new DataOutputStream(mix);
        link.writeInt(Wire.COMPACT);
        Wire.quickHello(link,31,false);
        for(int n=1;n<=50;n++){
            byte[] frame=new byte[70000+n];
            frame[frame.length-1]=(byte)n;
            Wire.send(link,31,frame,0,n);
            byte[] pcm=new byte[Wire.PCM_BYTES];
            if(n%2==0)pcm[pcm.length-1]=1;
            int before=mix.size();
            Wire.audioBlock(link,31,pcm,true);
            assert mix.size()-before==28+(n%2==0?Wire.PCM_BYTES:0);
        }
        DataInputStream network=input(mix);
        Wire.Receiver client=Wire.receiver(network);
        assert client.quick&&client.compact&&!client.pair;
        try(HotspotReader reader=new HotspotReader(network,31)){
            for(int n=1;n<=50;n++){
                Wire frame=reader.next();
                if(n%10==0)Thread.sleep(5);
                assert frame.pts==n&&frame.data[frame.length-1]==n;
                Wire audio=reader.next();
                assert audio.flags==Wire.AUDIO&&audio.length==Wire.PCM_BYTES;
                assert audio.data[audio.length-1]==(n%2==0?1:0);
                assert audio.arrivalNs>=frame.arrivalNs;
            }
            try{reader.next();throw new AssertionError("Missing EOF");}catch(EOFException expected){}
        }
        RecentWait delay=new RecentWait();
        delay.add(100,220);
        delay.add(4000000000L,3);
        assert delay.peak(4000000000L).equals("220 ms");
        assert delay.peak(6000000000L).equals("3 ms");
        System.out.println("Hotspot slow consumer, buffer ownership, silence, quiet audio, timing and EOF passed");
        HotspotRate busy=new HotspotRate(40,true);
        assert busy.current()==16;
        busy.sample(0,187);
        assert busy.current()==16;
        busy.sample(500,187);
        assert busy.current()==10;
        busy.sample(2000,187);
        busy.sample(2500,187);
        assert busy.current()==8;
        for(int i=0;i<60;i++)busy.sample(4000+i*500,12);
        assert busy.current()==40;
        assert HotspotRate.sendBuffer(8)==49152&&HotspotRate.sendBuffer(40)==65536;
        TripWindow window=new TripWindow();
        window.add(187);
        assert window.add(11).contains("99 avg · 187 peak");
        for(int i=0;i<20;i++)window.add(12);
        assert window.add(12).contains("12 avg · 12 peak");
        for(boolean nativeSize:new boolean[]{true,false}){
            ByteArrayOutputStream b=new ByteArrayOutputStream();
            Wire.quickHello(new DataOutputStream(b),42,nativeSize);
            Wire.Receiver peer=Wire.receiver(input(b));
            assert peer.quick&&peer.native60==nativeSize&&!peer.pair&&peer.id==42;
            VideoProfile orig=new VideoProfile(3,VideoProfile.AUTO,true,nativeSize);
            VideoProfile fast=orig.forHotspot(true);
            assert orig.forHotspot(false)==orig&&orig.width==1920;
            assert fast.width==1600&&fast.height==(nativeSize?1000:900);
            b.reset();
            Wire.header(new DataOutputStream(b),42,fast.width,fast.height);
            assert Wire.readHeader(input(b),42)[1]==fast.height;
            assert new VideoProfile(1,VideoProfile.AUTO,true,nativeSize).forHotspot(true).width==1280;
        }
        System.out.println("187 ms congestion simulation, recovery, timing window and hotspot size negotiation passed");
        HotspotRate wifiRate=new HotspotRate(40);
        wifiRate.sample(0,10);
        wifiRate.sample(500,160);
        wifiRate.sample(1000,8);
        assert wifiRate.current()==40; // isolated spikes
        wifiRate.sample(1500,60);
        wifiRate.sample(2000,50);
        assert wifiRate.current()==32;
        wifiRate.sample(2500,80);
        wifiRate.sample(3000,100);
        assert wifiRate.current()==32; // cooldown
        for(int i=7;i<19;i++)wifiRate.sample(i*500,10);
        assert wifiRate.current()==40;
        for(int i=19;i<=20;i++){
            for(int j=0;j<3;j++)wifiRate.writeTime(26);
            wifiRate.sample(i*500,32);
        }
        assert wifiRate.current()==32;
        for(int peak:new int[]{4,8,18,28,40}){
            HotspotRate limited=new HotspotRate(peak);
            for(int i=0;i<80;i++)limited.sample(i*500,80);
            assert limited.current()==Math.min(8,peak);
            for(int i=80;i<180;i++)limited.sample(i*500,11);
            assert limited.current()==peak;
        }
        ByteArrayOutputStream bytesOut=new ByteArrayOutputStream();
        DataOutputStream probes=new DataOutputStream(bytesOut);
        Wire.probe(probes,42,1,-1);
        Wire.probe(probes,42,2,66);
        Wire.touch(probes,42,new Wire.Touch(Wire.KEEPALIVE,0));
        DataInputStream feedback=input(bytesOut);
        assert Wire.readTouch(feedback,42).action==Wire.PING;
        Wire.Touch report=Wire.readTouch(feedback,42);
        assert report.trip==66&&report.stamp==2&&report.action==Wire.HOTSPOT;
        assert Wire.readTouch(feedback,42).action==Wire.KEEPALIVE;
        assert !Wire.hasFeedback(new byte[0],0);
        assert Wire.hasFeedback(new byte[]{1,40,1},3);
        System.out.println("Hotspot congestion, isolated spikes, recovery, quality limits and feedback compatibility passed");
        long id = Wire.AUDIO_PEER | 0xaabbccddL;
        for (boolean native60 : new boolean[]{false, true}) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(data);
            out.writeInt(123);
            Wire.hello(out, id, native60);
            assert Wire.find(input(data), Wire.HELLO, 0) == id;
            Wire.Receiver peer = Wire.receiver(input(data));
            assert !peer.quick && peer.id == id && peer.native60 == native60 && Wire.supportsAudio(peer.id);
            VideoProfile profile = new VideoProfile(VideoProfile.DEFAULT, VideoProfile.AUTO, true, native60);
            assert profile.width == 1920 && profile.height == (native60 ? 1200 : 1080);
            assert profile.mbps == 28;
        }
        VideoProfile game=new VideoProfile(VideoProfile.GAME,VideoProfile.TABLET,true,true);
        VideoProfile wide=new VideoProfile(VideoProfile.GAME,VideoProfile.WIDE,true,true);
        assert game.width==1600 && game.height==1000 && game.mbps==18;
        assert wide.width==1280 && wide.height==720 && wide.mbps==18;
        assert VideoProfile.DEFAULT==3 && VideoProfile.MBPS[4]==40;
        assert VideoProfile.QUALITY.length==VideoProfile.MBPS.length;
        assert !VideoProfile.validRate(0) && !VideoProfile.validRate(100);
        for (int q = 0; q < VideoProfile.QUALITY.length; q++) {
            for (int shape = 0; shape < VideoProfile.SHAPE.length; shape++) {
                for (boolean extend : new boolean[]{false, true}) {
                    for (boolean native60 : new boolean[]{false, true}) {
                        VideoProfile p = new VideoProfile(q,shape,extend,native60);
                        assert VideoProfile.validRate(p.mbps);
                        assert p.initialRate(false,true,q)==p.mbps;
                        assert p.initialRate(true,false,q)==p.mbps;
                        int wifi=p.initialRate(true,true,q);
                        assert wifi==(q==VideoProfile.GAME?28:q==VideoProfile.DEFAULT?40:p.mbps);
                        assert VideoProfile.validRate(wifi);
                        if (!extend || shape == VideoProfile.WIDE) assert p.width*9 == p.height*16;
                        if (extend && shape == VideoProfile.TABLET) assert p.width*10 == p.height*16;
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        Wire.header(new DataOutputStream(bytes),id,p.width,p.height);
                        int[] received = Wire.readHeader(input(bytes), id);
                        assert received[0] == p.width && received[1] == p.height;
                    }
                }
            }
        }
        System.out.println("Legacy and native handshakes and 72 video profile combinations passed");
    }
}
