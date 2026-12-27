package com.tablink;

final class AudioProbe {
    static final int BLOCKS=35;
    static byte[] tone(int block){
        byte[] bytes=new byte[Wire.PCM_BYTES];
        int frames=bytes.length/4;
        for(int i=0;i<frames;i++){
            int n=block*frames+i;
            double fade=Math.min(1,Math.min(n,BLOCKS*frames-1-n)/480.0);
            int sample=(int)(3600*fade*Math.sin(2*Math.PI*540*n/48000));
            bytes[i*4]=bytes[i*4+2]=(byte)sample;
            bytes[i*4+1]=bytes[i*4+3]=(byte)(sample>>8);
        }
        return bytes;
    }
    static boolean audible(byte[] data){
        for(int i=0;i+1<data.length;i+=2){
            int s=(data[i]&255)|(data[i+1]<<8);
            if(Math.abs(s)>8)return true;
        }
        return false;
    }
}
