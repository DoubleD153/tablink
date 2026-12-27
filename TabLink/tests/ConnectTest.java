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
    assert Startup.galaxyMobile(0x04e8,0x6860);
    assert Startup.galaxyMobile(0x04e8,0x6866);
    assert !Startup.galaxyMobile(0x04e8,0x6863);
    assert !Startup.galaxyMobile(0x18d1,0x2d00);
    assert Startup.shouldSwap(true,1,1,true);
    assert Startup.shouldSwap(true,2,1,true);
    assert Startup.shouldSwap(false,1,2,true);
    assert !Startup.shouldSwap(false,2,2,true);
    assert !Startup.shouldSwap(true,0,0,true);
    assert !Startup.shouldSwap(true,1,2,true);
    assert !Startup.shouldSwap(true,1,1,false);
    Startup roles=new Startup();
    assert roles.tryRoleOnce();
    roles.roleRequested(100,true);
    assert roles.settling(5599)&&!roles.settling(5600)&&!roles.tryRoleOnce();
    assert roles.next("fallback",false,true,5600)==Startup.Step.SWITCH;
    System.out.println("USB role selection, settle interval and fallback passed");
    String example="TestingAutomationKey1234";
    assert Startup.token(" auth: "+example+" ").equals(example);
    assert Startup.token("AUTH = "+example).equals(example);
    assert Startup.token("123456").isEmpty();
    assert Startup.token("moe.shizuku.privileged.api.START").isEmpty();
    assert Startup.token("").isEmpty();
    System.out.println("Automation value normalization and invalid input checks passed");
    Startup.ManagerStart manager=new Startup.ManagerStart();
    assert !manager.pending(0);
    manager.sent(100);
    assert manager.pending(12100) && manager.pending(15100);
    manager.sent(20100);
    assert manager.pending(60099) && !manager.pending(60100);
    manager.sent(60100);
    manager.ready();
    assert !manager.pending(60101);
    for(int flags=0;flags<16;flags++){
        assert Startup.ManagerStart.onOpen((flags&8)!=0,(flags&4)!=0,(flags&2)!=0,(flags&1)!=0)==(flags==7);
    }
    System.out.println("Manager launch gates and shared startup deadline passed");
    assert Startup.tablet("SM-X210",400);
    assert !Startup.tablet("SM-S928U",800);
    Startup s=new Startup();
    assert s.next(null,false,false,0)==Startup.Step.WAIT;
    assert s.next("Galaxy",false,false,10)==Startup.Step.PERMISSION;
    assert s.next("Galaxy",false,false,20)==Startup.Step.ALLOW;
    assert s.next("Galaxy",false,true,30)==Startup.Step.SWITCH;
    s.switchResult(100,"Switch failed");
    assert s.next("Galaxy",false,true,6099)==Startup.Step.WAIT;
    assert s.next("Galaxy",false,true,6100)==Startup.Step.SWITCH;
    s.switchResult(6200,null);
    assert s.next("Galaxy",false,true,12200)==Startup.Step.SWITCH;
    assert s.next("Galaxy",false,true,19000)==Startup.Step.WAIT;
    assert s.next(null,false,false,19100)==Startup.Step.WAIT;
    assert s.next(null,false,false,22100)==Startup.Step.WAIT;
    assert s.next("Galaxy",false,false,22200)==Startup.Step.PERMISSION;
    assert s.next("Galaxy",false,true,22300)==Startup.Step.SWITCH;
    s.switchResult(22400,"Switch returned -1");
    assert s.next("Accessory",true,false,22500)==Startup.Step.PERMISSION;
    assert s.next("Accessory",true,true,22600)==Startup.Step.READY;
    assert new Startup().next("Accessory",true,true,0)==Startup.Step.READY;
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
