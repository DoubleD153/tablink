package com.tablink;

import java.io.*;

class QualityTest {
    static DataInputStream input(ByteArrayOutputStream data) {
        return new DataInputStream(new ByteArrayInputStream(data.toByteArray()));
    }

    public static void main(String[] args) throws Exception {
        TripWindow window=new TripWindow();
        window.add(187);
        assert window.add(11).contains("99 avg · 187 peak");
        for(int i=0;i<20;i++)window.add(12);
        assert window.add(12).contains("12 avg · 12 peak");
        ByteArrayOutputStream bytesOut=new ByteArrayOutputStream();
        DataOutputStream probes=new DataOutputStream(bytesOut);
        Wire.ping(probes,42,1);
        Wire.touch(probes,42,new Wire.Touch(Wire.KEEPALIVE,0));
        DataInputStream feedback=input(bytesOut);
        Wire.Touch ping=Wire.readTouch(feedback,42);
        assert ping.action==Wire.PING&&ping.stamp==1;
        assert Wire.readTouch(feedback,42).action==Wire.KEEPALIVE;
        System.out.println("Round trip window and ping checks passed");
        long id = Wire.AUDIO_PEER | 0xaabbccddL;
        for (boolean native60 : new boolean[]{false, true}) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(data);
            out.writeInt(123);
            Wire.hello(out, id, native60);
            assert Wire.find(input(data), Wire.HELLO, 0) == id;
            Wire.Receiver peer = Wire.receiver(input(data));
            assert peer.id == id && peer.native60 == native60 && Wire.supportsAudio(peer.id);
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
