package com.tablink;
import java.io.*;
class PanelTest{
 public static void main(String[] args)throws Exception{
    for(int w:new int[]{1280,1600,1920}){
        int h=w*5/8;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Wire.header(new DataOutputStream(bytes),1,w,h);
        int[] wh=Wire.readHeader(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),1);
        assert wh[0]==w && wh[1]==h;
        for(int m=0;m<3;m++){
            float[] s=ScreenScale.scales(m,1920,1200,w,h,(float)w/h);
            assert s[0]==1 && s[1]==1;
        }
    }
    assert !AudioProbe.audible(new byte[Wire.PCM_BYTES]);
    for(int i=0;i<AudioProbe.BLOCKS;i++){
        byte[] data=AudioProbe.tone(i);assert AudioProbe.audible(data);
        for(int j=0;j<data.length;j+=4){
            assert data[j]==data[j+2]&&data[j+1]==data[j+3];
            int sample=(data[j]&255)|(data[j+1]<<8);assert Math.abs(sample)<=3600;
        }
    }
    System.out.println("Panel geometry, headers, stereo probe and silence tests passed");
 }
}
