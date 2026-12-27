package com.tablink;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
class ConnectTest {
 static void handshake(boolean tablet,boolean peer)throws Exception{
    try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
        Socket a=new Socket(server.getInetAddress(),server.getLocalPort()); Socket b=server.accept()){
        a.setSoTimeout(2000);b.setSoTimeout(2000);
        FutureTask<Boolean> reply=new FutureTask<>(()->{
            try{Wire.ready(new DataInputStream(b.getInputStream()),new DataOutputStream(b.getOutputStream()),true,peer);return true;}
            catch(IOException e){return false;}
        });
        new Thread(reply).start();
        boolean connected=false;
        try{Wire.ready(new DataInputStream(a.getInputStream()),new DataOutputStream(a.getOutputStream()),false,tablet);connected=true;}
        catch(IOException ignored){}
        assert reply.get(3,TimeUnit.SECONDS)==(tablet!=peer);
        assert connected==(tablet!=peer);
    }
 }
 public static void main(String[] args)throws Exception{
    assert Startup.tablet("SM-X210",400);
    assert !Startup.tablet("SM-S928U",800);
    Startup s=new Startup();
    assert s.next(null,false,false)==Startup.Step.WAIT;
    assert s.next("Galaxy",false,false)==Startup.Step.PERMISSION;
    assert s.next("Galaxy",false,false)==Startup.Step.ALLOW;
    assert s.next("Galaxy",false,true)==Startup.Step.SWITCH;
    assert s.next("Galaxy",false,true)==Startup.Step.WAIT;
    assert s.next("Accessory",true,false)==Startup.Step.PERMISSION;
    assert s.next("Accessory",true,true)==Startup.Step.READY;
    assert new Startup().next("Accessory",true,true)==Startup.Step.READY;
    handshake(true,false); handshake(false,true); handshake(false,false); handshake(true,true);
    Wire.Scratch tx=new Wire.Scratch(),rx=new Wire.Scratch();
    Random r=new Random(35);
    for(int i=0;i<1000;i++){
        int n=1+r.nextInt(180000);
        byte[] payload=tx.space(n);
        r.nextBytes(payload);
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(raw);
        Wire.send(out,7,payload,n,0,i);
        Wire.send(out,7,new byte[Wire.PCM_BYTES],Wire.AUDIO,0);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw.toByteArray()));
        Wire frame=new Wire(in,7,rx);
        assert frame.length==n && frame.pts==i;
        for(int j=0;j<n;j++)assert frame.data[j]==payload[j];
        Wire pcm=new Wire(in,7,rx);
        assert pcm.length==Wire.PCM_BYTES && pcm.data!=frame.data && in.available()==0;
    }
    System.out.println("Startup, 4 handshakes and 1000 mixed frame pairs passed");
 }
}
