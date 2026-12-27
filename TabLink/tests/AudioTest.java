package com.tablink;
import java.io.*;
import java.util.*;
class AudioTest {
 public static void main(String[] args)throws Exception{
    Random rand=new Random(8);
    assert !Wire.supportsAudio(17);
    for(int i=0;i<100;i++){
        long id=Wire.AUDIO_PEER|(rand.nextLong() & 0xffffffffffL)|1L;
        assert Wire.supportsAudio(id);
        byte[] audio=new byte[Wire.PCM_BYTES],video=new byte[16354+i*512];
        rand.nextBytes(video);rand.nextBytes(audio);
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(b,16383));
        Wire.send(out,id,video,1,16);
        Wire.send(out,id,audio,Wire.AUDIO,0);
        Wire.send(out,id,video,0,33);
        Wire.send(out,id,new byte[0],Wire.AUDIO_FAILED,0);
        Wire.send(out,id,new byte[16],Wire.AUDIO,0);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(b.toByteArray()));
        assert Arrays.equals(new Wire(in,id).data,video);
        Wire pcm=new Wire(in,id);
        assert pcm.flags==Wire.AUDIO && Arrays.equals(pcm.data,audio);
        Wire next=new Wire(in,id);
        assert next.pts==33 && Arrays.equals(next.data,video);
        assert new Wire(in,id).flags==Wire.AUDIO_FAILED;
        try{new Wire(in,id);throw new AssertionError();}catch(IOException expected){assert expected.getMessage().contains("PCM");}
    }
    System.out.println("100 mixed audio/video packet sequences passed");
 }
}
