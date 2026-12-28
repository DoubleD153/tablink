package com.tablink;
import java.io.*;
import javax.net.ssl.*;
import java.security.*;
import java.nio.file.*;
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
 static KeyStore.PrivateKeyEntry device(String name)throws Exception{
    Path tmp=Files.createTempDirectory("tablink-test");
    Path file=tmp.resolve("test.p12");
    try{
        Process gen=new ProcessBuilder(System.getProperty("java.home")+"/bin/keytool","-genkeypair",
            "-alias","dev","-keystore",file.toString(),"-storetype","PKCS12","-storepass","sample123",
            "-keyalg","EC","-groupname","secp256r1","-dname","CN="+name).inheritIO().start();
        if(gen.waitFor()!=0)throw new IOException("test identity");
        char[] password="sample123".toCharArray();
        KeyStore store=KeyStore.getInstance(file.toFile(),password);
        return (KeyStore.PrivateKeyEntry)store.getEntry("dev",new KeyStore.PasswordProtection(password));
    }finally{Files.deleteIfExists(file);Files.deleteIfExists(tmp);}
 }
 static void radio()throws Exception{
    KeyStore.PrivateKeyEntry phone=device("phone"),tab=device("tablet");
    CableTrust.checkSigner(phone);
    CableTrust.checkSigner(tab);
    boolean failed=false;
    try{CableTrust.checkSigner(new KeyStore.PrivateKeyEntry(phone.getPrivateKey(),tab.getCertificateChain()));}
    catch(SignatureException expected){failed=true;}
    assert failed;
    assert CableTrust.reason(new IOException("handshake",new IOException("pin mismatch"))).contains("pin mismatch");
    ByteArrayOutputStream legacy=new ByteArrayOutputStream();
    DataOutputStream hello=new DataOutputStream(legacy);
    hello.writeInt(0x544c4702);
    Wire.hello(hello,42);
    Wire.Receiver old=Wire.receiver(new DataInputStream(new ByteArrayInputStream(legacy.toByteArray())));
    assert !old.pair&&old.id==42;
    System.out.println("Prehashed EC signing, mismatched key rejection, nested errors and legacy pairing isolation passed");
    byte[] a=phone.getCertificate().getEncoded(),b=tab.getCertificate().getEncoded();
    try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
        Socket x=new Socket(listener.getInetAddress(),listener.getLocalPort());Socket y=listener.accept()){
        x.setSoTimeout(4000);y.setSoTimeout(4000);
        FutureTask<byte[]> f=new FutureTask<>(()->{
            DataInputStream input=new DataInputStream(y.getInputStream());
            Wire.Receiver r=Wire.receiver(input);
            assert r.pair&&r.native60&&r.id==42;
            return CableTrust.exchange(input,new DataOutputStream(y.getOutputStream()),42,false,a);
        });
        new Thread(f).start();
        DataOutputStream output=new DataOutputStream(x.getOutputStream());
        Wire.hello(output,42,true,true);
        assert Arrays.equals(a,CableTrust.exchange(new DataInputStream(x.getInputStream()),output,42,true,b));
        assert Arrays.equals(b,f.get(5,TimeUnit.SECONDS));
    }
    for(int mode=0;mode<3;mode++){
        SSLContext server=CableTrust.context(new CableTrust.Keys(phone),mode==1?a:b);
        SSLContext client=CableTrust.context(new CableTrust.Keys(tab),mode==2?b:a);
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
            Socket x=new Socket(listener.getInetAddress(),listener.getLocalPort());Socket y=listener.accept()){
            FutureTask<Boolean> f=new FutureTask<>(()->{
                try(SSLSocket tls=(SSLSocket)server.getSocketFactory().createSocket(y,"localhost",y.getPort(),true)){
                    CableTrust.handshake(tls,false);
                    Wire.Touch ping=Wire.readTouch(new DataInputStream(tls.getInputStream()),42);
                    assert ping.action==Wire.PING;
                    Wire.send(new DataOutputStream(tls.getOutputStream()),42,new byte[0],Wire.PONG,ping.stamp);
                    return true;
                }catch(IOException e){return false;}
            });
            new Thread(f).start();
            boolean success=false;
            try(SSLSocket tls=(SSLSocket)client.getSocketFactory().createSocket(x,"localhost",x.getPort(),true)){
                CableTrust.handshake(tls,true);
                Wire.ping(new DataOutputStream(tls.getOutputStream()),42,1003);
                Wire packet=new Wire(new DataInputStream(tls.getInputStream()),42);
                success=packet.flags==Wire.PONG&&packet.pts==1003;
            }catch(IOException e){if(mode==0)throw e;}
            assert f.get(6,TimeUnit.SECONDS)==(mode==0);
            assert success==(mode==0);
        }
    }
    System.out.println("USB pairing, TLS 1.3 loopback, both pin rejections and round trip passed");
 }
 public static void main(String[] args)throws Exception{
    radio();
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
