package com.tablink;
import java.io.*;
import java.net.Socket;
import java.util.Arrays;
import javax.net.ssl.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
final class Wire {
    // Empty packets carrying geometry remain harmless keepalives to v0.5.
    static final int AUDIO=0x544c3701, AUDIO_FAILED=0x544c3702, PCM_BYTES=1920;
    static final long AUDIO_PEER=0x544c370000000000L;
    static boolean supportsAudio(long id){return (id & 0xffffff0000000000L)==AUDIO_PEER;}
    static final int PANEL_NOTE=0x544c3901, PANEL_ERROR=0x544c3902;
    static void note(DataOutputStream out,long id,String message,boolean error)throws IOException{
        byte[] bytes=message.substring(0,Math.min(message.length(),400)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        send(out,id,bytes,error?PANEL_ERROR:PANEL_NOTE,0);
    }
    static final int GEOMETRY=0x544c3601;
    static long dimensions(int w,int h){
        if(w<1||h<1||w>16384||h>16384)return 0;
        return ((long)w<<32) | h;
    }
    static final int HELLO=0x544c3501, HEADER=0x544c3502, FRAME=0x544c3503, MAX=8000000;
    // Older senders scan past this optional prefix to the unchanged HELLO marker.
    private static final int NATIVE_60=0x544c4601, QUICK_WIDE=0x544c4901, QUICK_TABLET=0x544c4902;
    // Optional hotspot features precede the existing size prefix. Earlier readers scan past them.
    static final int COMPACT=0x544c5101,SILENCE=0x544c5102,WRITE_TIME=0x544c5103;
    // Tablet accepts video over UDP (written before the other prefixes), and the phone's offer.
    static final int UDP=0x544c5104,UDP_OFFER=0x544c5105;
    static final byte[] EMPTY=new byte[0];
    static void audioBlock(DataOutputStream out,long id,byte[] pcm,boolean compact)throws IOException{
        if(compact&&pcm.length==PCM_BYTES){
            int i=0;
            while(i<pcm.length&&pcm[i]==0)i++;
            if(i==pcm.length){send(out,id,EMPTY,SILENCE,0);return;}
        }
        send(out,id,pcm,AUDIO,0);
    }
    static final class Receiver {
        boolean compact,udp;
        final long id;
        final boolean native60,pair,quick;
        Receiver(long id,int prefix){
            this.id=id;pair=prefix==PAIR_NATIVE||prefix==PAIR;
            quick=prefix==QUICK_WIDE||prefix==QUICK_TABLET;
            native60=prefix==NATIVE_60||prefix==PAIR_NATIVE||prefix==QUICK_TABLET;
        }
    }
    static Receiver receiver(DataInputStream in)throws IOException{
        long window=0;
        int compactAt=-100,udpAt=-100;
        for(int n=0;n<2*MAX;n++){
            window=(window<<8)|in.readUnsignedByte();
            if((int)window==COMPACT)compactAt=n;
            if((int)window==UDP)udpAt=n;
            if((int)window==HELLO){
                Receiver r=new Receiver(in.readLong(),(int)(window>>>32));
                r.compact=n-compactAt==4||n-compactAt==8;
                r.udp=n-udpAt==4||n-udpAt==8||n-udpAt==12;
                return r;
            }
        }
        throw new IOException("No tablet handshake. Reconnect both devices.");
    }
    static void mark(DataOutputStream out,int magic,long id)throws IOException{
        out.writeInt(magic);
        out.writeLong(id);
    }
    // A previous transfer can end halfway through a packet. Only accept this session.
    static long find(DataInputStream in,int magic,long expected)throws IOException{
        int window=0;
        for(int n=0;n<2*MAX;n++){
            window=(window<<8)|in.readUnsignedByte();
            if(window==magic){
                long id=in.readLong();
                if(expected==0 || expected==id)return id;
                window=0;
            }
        }
        throw new IOException("Cannot synchronize USB session. Restart sharing on both devices.");
    }
    // The accessory speaks first, so a host-side write never races openAccessory.
    static final int OPEN=0x544c3801, CONFIRM=0x544c3802;
    static void ready(DataInputStream in,DataOutputStream out,boolean controller,boolean tablet)throws IOException{
        long role=tablet?1:0;
        if(controller){
            long token=find(in,OPEN,0);
            mark(out,CONFIRM,token^role);out.flush();
            if((token&1)==role)throw new IOException("Both apps have the same role. Switch one in Settings.");
        }else{
            long token=(new java.security.SecureRandom().nextLong() & ~1L)|role;
            mark(out,OPEN,token);out.flush();
            long reply=find(in,CONFIRM,0);
            if(reply!=(token^(1-role)))throw new IOException("Check that one device is Phone and the other Tablet, then reconnect.");
        }
    }
    static final class Scratch {
        private byte[] bytes=new byte[65536];
        byte[] space(int size)throws IOException{
            if(size<0||size>MAX)throw new IOException("Frame size out of range");
            if(bytes.length<size)bytes=new byte[Math.min(MAX,Math.max(size,bytes.length*2))];
            return bytes;
        }
    }
    static void hello(DataOutputStream out,long id)throws IOException{
        mark(out,HELLO,id);out.flush();
    }
    static void hello(DataOutputStream out,long id,boolean native60)throws IOException{
        if(native60)out.writeInt(NATIVE_60);
        hello(out,id);
    }
    static final int PAIR=0x544c4801,PAIR_NATIVE=0x544c4802,OFFER=0x544c4703,ACCEPT=0x544c4704,DONE=0x544c4705;
    static void hello(DataOutputStream out,long id,boolean native60,boolean pair)throws IOException{
        if(pair){out.writeInt(native60?PAIR_NATIVE:PAIR);hello(out,id);}
        else hello(out,id,native60);
    }
    static void quickHello(DataOutputStream out,long id,boolean tablet)throws IOException{
        out.writeInt(tablet?QUICK_TABLET:QUICK_WIDE);
        hello(out,id);
    }
    static void header(DataOutputStream out,long id,int w,int h)throws IOException{
        mark(out,HEADER,id);out.writeInt(w);out.writeInt(h);out.flush();
    }
    static int[] readHeader(DataInputStream in,long id)throws IOException{
        find(in,HEADER,id);
        int w=in.readInt(),h=in.readInt();
        if(!((w==1280&&h==720)||(w==1920&&h==1080)||(w==1600&&(h==1000||h==900))||(w==1280&&h==800)||(w==1920&&h==1200)))throw new IOException("Invalid size");
        return new int[]{w,h};
    }
    static void send(DataOutputStream out,long id,byte[] data,int flags,long pts)throws IOException{
        send(out,id,data,data.length,flags,pts);
    }
    static void send(DataOutputStream out,long id,byte[] data,int length,int flags,long pts)throws IOException{
        if(length<0||length>data.length||length>MAX)throw new IOException("Frame too large");
        synchronized(out){
        mark(out,FRAME,id);
        out.writeInt(length);out.writeInt(flags);out.writeLong(pts);
        // Fill the first USB transfer instead of flushing a 28-byte header alone.
        int first=Math.min(16383-28,length);
        out.write(data,0,first);
        if(length>first)out.write(data,first,length-first);
        out.flush();
        }
    }
    // Tablet to phone, after the handshake. Coordinates are fractions of the video frame.
    static final int INPUT=0x544c3a01, KEEPALIVE=-1, MAX_POINTERS=10;
    static final int PING=-2,HOTSPOT=-3,PONG=0x544c4706;
    static void ping(DataOutputStream out,long id,long stamp)throws IOException{
        mark(out,INPUT,id);out.writeInt(PING);out.writeInt(0);out.writeLong(stamp);out.flush();
    }
    // Empty PONG in older releases means the other side only understands PING.
    static void probe(DataOutputStream out,long id,long stamp,int trip)throws IOException{
        if(trip<0){ping(out,id,stamp);return;}
        mark(out,INPUT,id);out.writeInt(HOTSPOT);out.writeInt(0);
        out.writeLong(stamp);out.writeInt(Math.min(15000,trip));out.flush();
    }
    static boolean hasFeedback(byte[] data,int length){
        return length==3&&data[0]==1;
    }
    static final class Touch {
        int trip=-1;
        long stamp;
        final int action;
        final int[] ids;
        final float[] x,y;
        Touch(int action,int count){this.action=action;ids=new int[count];x=new float[count];y=new float[count];}
    }
    static void touch(DataOutputStream out,long id,Touch t)throws IOException{
        mark(out,INPUT,id);
        out.writeInt(t.action);out.writeInt(t.ids.length);
        for(int i=0;i<t.ids.length;i++){out.writeInt(t.ids[i]);out.writeFloat(t.x[i]);out.writeFloat(t.y[i]);}
        out.flush();
    }
    static Touch readTouch(DataInputStream in,long id)throws IOException{
        find(in,INPUT,id);
        int action=in.readInt(),count=in.readInt();
        if(count<0||count>MAX_POINTERS)throw new IOException("Invalid touch packet");
        Touch t=new Touch(action,count);
        if(action==PING||action==HOTSPOT){
            if(count!=0)throw new IOException("Invalid ping");
            t.stamp=in.readLong();
            if(action==HOTSPOT){
                t.trip=in.readInt();
                if(t.trip<0||t.trip>15000)throw new IOException("Invalid round trip");
            }
        }
        for(int i=0;i<count;i++){
            t.ids[i]=in.readInt();t.x[i]=in.readFloat();t.y[i]=in.readFloat();
            if(t.ids[i]<0||t.ids[i]>31||!(t.x[i]>=0&&t.x[i]<=1)||!(t.y[i]>=0&&t.y[i]<=1))
                throw new IOException("Invalid touch point");
        }
        return t;
    }
    long arrivalNs;
    final int flags,length;
    final long pts;
    final byte[] data;
    Wire(DataInputStream in,long id)throws IOException{this(in,id,null);}
    Wire(DataInputStream in,long id,Scratch storage)throws IOException{
        find(in,FRAME,id);
        int len=in.readInt();
        if(len<0||len>MAX)throw new IOException("Invalid frame length "+len);
        int kind=in.readInt();pts=in.readLong();
        if(kind==SILENCE){
            if(len!=0)throw new IOException("Invalid silence marker");
            flags=AUDIO;length=PCM_BYTES;data=new byte[PCM_BYTES];return;
        }
        flags=kind;
        if((flags==PANEL_NOTE||flags==PANEL_ERROR)&&len>1600)throw new IOException("Invalid panel message");
        if(flags==UDP_OFFER && len!=UdpVideo.OFFER_BYTES)throw new IOException("Invalid UDP offer");
        if(flags==AUDIO && len!=PCM_BYTES)throw new IOException("Invalid PCM block");
        length=len;
        // Audio outlives the reader slot and must own its bytes.
        data=storage!=null && len>0 && flags!=AUDIO?storage.space(len):new byte[len];
        in.readFully(data,0,len);
    }
}

/** Only the deliberately armed, physical USB connection may change the peer pin. */
final class CableTrust {
    // Expose only our own Android Keystore alias to JSSE.
    static final class Keys extends X509ExtendedKeyManager {
        static final String ALIAS="identity";
        final KeyStore.PrivateKeyEntry key;
        Keys(KeyStore.PrivateKeyEntry key){this.key=key;}
        public String[] getClientAliases(String t,Principal[] p){return "EC".equals(t)?new String[]{ALIAS}:null;}
        public String[] getServerAliases(String t,Principal[] p){return getClientAliases(t,p);}
        public String chooseClientAlias(String[] t,Principal[] p,Socket s){return Arrays.asList(t).contains("EC")?ALIAS:null;}
        public String chooseServerAlias(String t,Principal[] p,Socket s){return "EC".equals(t)?ALIAS:null;}
        public String chooseEngineClientAlias(String[] t,Principal[] p,SSLEngine e){return chooseClientAlias(t,p,null);}
        public String chooseEngineServerAlias(String t,Principal[] p,SSLEngine e){return chooseServerAlias(t,p,null);}
        public PrivateKey getPrivateKey(String alias){return ALIAS.equals(alias)?key.getPrivateKey():null;}
        public X509Certificate[] getCertificateChain(String alias){
            return ALIAS.equals(alias)?new X509Certificate[]{(X509Certificate)key.getCertificate()}:null;
        }
    }
    private static void write(DataOutputStream out,int type,long id,byte[] cert)throws IOException{
        Wire.mark(out,type,id);out.writeInt(cert.length);out.write(cert);out.flush();
    }
    private static void expect(DataInputStream in,int type,long id)throws IOException{
        if(in.readInt()!=type||in.readLong()!=id)throw new IOException("Pairing failed. Choose Pair on both devices before connecting USB.");
    }
    static byte[] exchange(DataInputStream in,DataOutputStream out,long id,boolean tablet,byte[] local)throws Exception{
        if(!tablet)write(out,Wire.OFFER,id,local);
        expect(in,tablet?Wire.OFFER:Wire.ACCEPT,id);
        int length=in.readInt();
        if(length<1||length>4096)throw new IOException("Invalid pairing certificate size");
        byte[] peer=new byte[length];in.readFully(peer);
        X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(peer));
        if(!"EC".equals(cert.getPublicKey().getAlgorithm())||!MessageDigest.isEqual(peer,cert.getEncoded())
                ||MessageDigest.isEqual(peer,local))throw new CertificateException("Invalid peer identity");
        if(tablet){
            write(out,Wire.ACCEPT,id,local);
            expect(in,Wire.DONE,id);
        }else{Wire.mark(out,Wire.DONE,id);out.flush();}
        return peer;
    }
    // Exercise the same pre-hashed EC signing operation Android TLS needs, locally.
    static void checkSigner(KeyStore.PrivateKeyEntry device)throws GeneralSecurityException{
        byte[] challenge=new byte[32];
        new SecureRandom().nextBytes(challenge);
        Signature signer=Signature.getInstance("NONEwithECDSA");
        signer.initSign(device.getPrivateKey());
        signer.update(challenge);
        byte[] proof=signer.sign();
        Signature verifier=Signature.getInstance("NONEwithECDSA");
        verifier.initVerify(device.getCertificate().getPublicKey());
        verifier.update(challenge);
        if(!verifier.verify(proof))throw new SignatureException("Signing key and certificate differ");
    }
    static String reason(Throwable error){
        Throwable cause=error;
        for(int i=0;i<8&&cause.getCause()!=null&&cause.getCause()!=cause;i++)cause=cause.getCause();
        String detail=cause.getMessage();
        String label=cause.getClass().getSimpleName();
        if(detail==null||detail.trim().isEmpty())return label;
        return label+" • "+detail.substring(0,Math.min(200,detail.length())).replace('\n',' ');
    }
    static SSLContext context(KeyManager key,byte[] pin)throws GeneralSecurityException{
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            private void verify(X509Certificate[] chain)throws CertificateException{
                if(chain==null||chain.length==0||!MessageDigest.isEqual(chain[0].getEncoded(),pin))
                    throw new CertificateException("Device does not match USB pairing");
            }
            public void checkClientTrusted(X509Certificate[] chain,String type)throws CertificateException{verify(chain);}
            public void checkServerTrusted(X509Certificate[] chain,String type)throws CertificateException{verify(chain);}
        };
        SSLContext ctx=SSLContext.getInstance("TLSv1.3");
        ctx.init(new KeyManager[]{key},new TrustManager[]{trust},null);
        return ctx;
    }
    static void handshake(SSLSocket socket,boolean tablet)throws IOException{
        socket.setUseClientMode(tablet);
        socket.setEnabledProtocols(new String[]{"TLSv1.3"});
        if(!tablet)socket.setNeedClientAuth(true);
        socket.setSoTimeout(5000);
        socket.startHandshake();
        socket.setSoTimeout(15000);
    }
}

// One producer, one consumer. A slot cannot be reused until the consumer
// asks for its next packet. Never discard compressed H.264 references.
final class HotspotReader implements Closeable {
    private static final class Slot {
        final Wire.Scratch storage=new Wire.Scratch();
        Wire packet;
        IOException failure;
    }
    private final java.util.concurrent.ArrayBlockingQueue<Slot> free=new java.util.concurrent.ArrayBlockingQueue<>(3);
    private final java.util.concurrent.ArrayBlockingQueue<Slot> ready=new java.util.concurrent.ArrayBlockingQueue<>(3);
    private final Thread worker;
    private Slot held;
    private volatile boolean closed;
    HotspotReader(DataInputStream input,long id){
        for(int i=0;i<3;i++)free.add(new Slot());
        worker=new Thread(()->{
            try{
                while(!closed){
                    Slot next=free.take();
                    try{
                        next.packet=new Wire(input,id,next.storage);
                        next.packet.arrivalNs=System.nanoTime();
                    }catch(Exception error){
                        next.failure=error instanceof IOException?(IOException)error:new IOException(error);
                    }
                    ready.put(next);
                    if(next.failure!=null)return;
                }
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        },"TabLink-hotspot-read");
        worker.setDaemon(true);
        worker.start();
    }
    Wire next()throws IOException,InterruptedException{
        if(held!=null){held.packet=null;free.add(held);held=null;}
        while(!closed){
            held=ready.poll(250,java.util.concurrent.TimeUnit.MILLISECONDS);
            if(held==null){
                if(!worker.isAlive()&&ready.isEmpty())break;
                continue;
            }
            if(held.failure!=null)throw held.failure;
            return held.packet;
        }
        throw new IOException("Hotspot reader stopped");
    }
    // Direct owns the socket and closes it to interrupt a pending TLS read.
    public void close(){closed=true;worker.interrupt();}
}
