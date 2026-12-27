package com.tablink;
import java.io.*;
import java.util.*;
class Test {
 public static void main(String[] args)throws Exception{
    if(!Test.class.desiredAssertionStatus())throw new IllegalStateException("Enable -ea");
    Random rand=new Random(42);
    for(int i=0;i<100;i++){
        long id=rand.nextLong()|1L;
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(b);
        byte[] payload=new byte[16383+i*311];rand.nextBytes(payload);
        out.write(payload,0,i);
        Wire.hello(out,id);
        Wire.header(out,id-1,1920,1080);
        Wire.send(out,id-1,payload,1,5);
        Wire.header(out,id,1280,720);
        Wire.send(out,id-1,payload,1,6);
        Wire.send(out,id,new byte[0],0,0);
        Wire.send(out,id,payload,1,1234567890123L);
        Wire.mark(out,Wire.FRAME,id);out.writeInt(-1);
        Wire.mark(out,Wire.FRAME,id);out.writeInt(Wire.MAX+1);
        Wire.mark(out,Wire.FRAME,id);out.writeInt(8);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(b.toByteArray()){
            public synchronized int read(byte[] bytes,int offset,int len){
                return super.read(bytes,offset,Math.min(len,137));
            }
        });
        assert Wire.find(in,Wire.HELLO,0)==id;
        assert Arrays.equals(Wire.readHeader(in,id),new int[]{1280,720});
        assert new Wire(in,id).data.length==0;
        Wire packet=new Wire(in,id);
        assert Arrays.equals(packet.data,payload)&&packet.flags==1&&packet.pts==1234567890123L;
        for(int j=0;j<2;j++)try{new Wire(in,id);throw new AssertionError();}catch(IOException e){assert e.getMessage().startsWith("Invalid frame");}
        try{new Wire(in,id);throw new AssertionError();}catch(EOFException expected){}
    }
    System.out.println("100 simulated session restarts passed");
 }
}
