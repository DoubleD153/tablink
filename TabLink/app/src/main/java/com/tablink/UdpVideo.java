package com.tablink;

import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Experimental video-only UDP path. Pairing, keys, touch and audio stay on the
 * TLS connection. One lost datagram no longer holds up everything behind it:
 * a parity datagram repairs a single loss per group, other losses are asked for
 * again, and a frame that still can't be completed is abandoned for a new keyframe.
 */
final class UdpVideo {
    static final int OFFER_BYTES=66, FRAGMENT=1150, GROUP=8, MAX_FRAME=8000000;
    private static final int DATA=1, PARITY=2, HELLO=10, NACK=11, NEED_KEY=12;
    private static final int HEADER=1+4+8+4+1+2+2;

    /** AES-256-GCM per datagram. Each direction has its own key and counter. */
    static final class Box {
        private final SecretKeySpec key;
        private final Cipher cipher;
        private long counter;
        Box(byte[] both,int direction){
            key=new SecretKeySpec(Arrays.copyOfRange(both,direction*32,direction*32+32),"AES");
            try{cipher=Cipher.getInstance("AES/GCM/NoPadding");}
            catch(GeneralSecurityException e){throw new IllegalStateException(e);}
        }
        private byte[] nonce(long n){return ByteBuffer.allocate(12).putInt(0).putLong(n).array();}
        synchronized byte[] seal(byte[] plain){
            try{
                long n=++counter;
                cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce(n)));
                byte[] sealed=cipher.doFinal(plain);
                return ByteBuffer.allocate(8+sealed.length).putLong(n).put(sealed).array();
            }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
        }
        /** Returns null for anything that was not sealed with this key. */
        synchronized byte[] open(byte[] packet,int length){
            if(length<8+16+1)return null;
            try{
                long n=ByteBuffer.wrap(packet,0,8).getLong();
                cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,nonce(n)));
                return cipher.doFinal(packet,8,length-8);
            }catch(GeneralSecurityException bad){return null;}
        }
    }

    static byte[] newKeys(){
        byte[] keys=new byte[64];
        new SecureRandom().nextBytes(keys);
        return keys;
    }

    /** Splits one frame into data datagrams followed by one parity per group. */
    static List<byte[]> split(int id,long pts,boolean key,byte[] data,int length){
        int count=Math.max(1,(length+FRAGMENT-1)/FRAGMENT);
        List<byte[]> out=new ArrayList<>(count+count/GROUP+1);
        byte[] parity=new byte[FRAGMENT];
        for(int i=0;i<count;i++){
            int at=i*FRAGMENT, size=Math.min(FRAGMENT,length-at);
            ByteBuffer packet=header(DATA,id,pts,length,key,i,count,size);
            packet.put(data,at,size);
            out.add(packet.array());
        }
        for(int group=0;group*GROUP<count;group++){
            Arrays.fill(parity,(byte)0);
            for(int i=group*GROUP;i<Math.min(count,(group+1)*GROUP);i++){
                int at=i*FRAGMENT;
                for(int j=0;j<Math.min(FRAGMENT,length-at);j++)parity[j]^=data[at+j];
            }
            out.add(header(PARITY,id,pts,length,key,group,count,FRAGMENT).put(parity).array());
        }
        return out;
    }
    private static ByteBuffer header(int type,int id,long pts,int length,boolean key,int index,int count,int size){
        return ByteBuffer.allocate(HEADER+size).put((byte)type).putInt(id).putLong(pts).putInt(length)
                .put((byte)(key?1:0)).putShort((short)index).putShort((short)count);
    }

    static final class Frame {
        final byte[] data;
        final long pts;
        final boolean key;
        long arrivalNs;
        Frame(byte[] data,long pts,boolean key){this.data=data;this.pts=pts;this.key=key;}
    }

    private static final class Partial {
        final byte[] data;
        final long pts;
        final boolean key;
        final boolean[] have;
        final byte[][] parity;
        int missing;
        long touched,asked;
        Partial(int length,long pts,boolean key,int count,long now){
            data=new byte[length];this.pts=pts;this.key=key;
            have=new boolean[count];parity=new byte[(count+GROUP-1)/GROUP][];
            missing=count;touched=now;asked=now-1000;
        }
    }

    /** Receiver state. No sockets or threads, so loss handling can be tested. Times in ms. */
    static final class Assembler {
        static final long QUIET=4, AGAIN=12, GIVE_UP=80, KEY_AGAIN=150;
        private final TreeMap<Integer,Partial> frames=new TreeMap<>();
        private int next=1,highest=0;
        private boolean waitingKey=true;
        private long stuckSince=-1,keyAsked=-1,started=-1;
        volatile int repaired,requested,lost;

        synchronized void packet(byte[] plain,long now){
            if(plain.length<HEADER)return;
            ByteBuffer in=ByteBuffer.wrap(plain);
            int type=in.get(),id=in.getInt();
            long pts=in.getLong();
            int length=in.getInt();
            boolean key=in.get()!=0;
            int index=in.getShort()&0xffff,count=in.getShort()&0xffff;
            if((type!=DATA&&type!=PARITY)||id<next||length<1||length>MAX_FRAME
                    ||count!=(length+FRAGMENT-1)/FRAGMENT)return;
            if(started<0)started=now;
            highest=Math.max(highest,id);
            Partial p=frames.get(id);
            if(p==null){
                p=new Partial(length,pts,key,count,now);
                frames.put(id,p);
                while(frames.size()>48){
                    frames.pollFirstEntry();
                    abandon();
                }
            }
            if(p.data.length!=length)return;
            int size=plain.length-HEADER;
            if(type==DATA){
                if(index>=count||p.have[index]||size!=Math.min(FRAGMENT,length-index*FRAGMENT))return;
                System.arraycopy(plain,HEADER,p.data,index*FRAGMENT,size);
                p.have[index]=true;p.missing--;
                repair(p,index/GROUP);
            }else{
                if(index>=p.parity.length||size!=FRAGMENT)return;
                p.parity[index]=Arrays.copyOfRange(plain,HEADER,plain.length);
                repair(p,index);
            }
            p.touched=now;
        }

        private void repair(Partial p,int group){
            byte[] parity=p.parity[group];
            if(parity==null)return;
            int end=Math.min(p.have.length,(group+1)*GROUP),gone=-1;
            for(int i=group*GROUP;i<end;i++)if(!p.have[i]){
                if(gone>=0)return;
                gone=i;
            }
            if(gone<0)return;
            byte[] value=parity.clone();
            for(int i=group*GROUP;i<end;i++){
                if(i==gone)continue;
                int at=i*FRAGMENT;
                for(int j=0;j<Math.min(FRAGMENT,p.data.length-at);j++)value[j]^=p.data[at+j];
            }
            System.arraycopy(value,0,p.data,gone*FRAGMENT,Math.min(FRAGMENT,p.data.length-gone*FRAGMENT));
            p.have[gone]=true;p.missing--;repaired++;
        }

        private void abandon(){
            if(!waitingKey){waitingKey=true;lost++;}
            stuckSince=-1;
        }
        /** The consumer fell behind, so later pictures can't be decoded without a new keyframe. */
        synchronized void restart(){abandon();}

        /** The next decodable frame, or null. */
        synchronized Frame poll(long now){
            if(waitingKey){
                for(Map.Entry<Integer,Partial> e:frames.entrySet()){
                    if(!e.getValue().key||e.getValue().missing!=0)continue;
                    waitingKey=false;
                    next=e.getKey();
                    frames.headMap(next).clear();
                    return take();
                }
                return null;
            }
            Partial p=frames.get(next);
            if(p!=null&&p.missing==0)return take();
            boolean evidence=highest>next||(p!=null&&now-p.touched>=QUIET);
            if(!evidence)stuckSince=-1;
            else if(stuckSince<0)stuckSince=now;
            else if(now-stuckSince>GIVE_UP){
                frames.remove(next);
                next++;
                abandon();
            }
            return null;
        }
        private Frame take(){
            Partial p=frames.remove(next++);
            stuckSince=-1;
            return new Frame(p.data,p.pts,p.key);
        }

        /** Messages to send back to the phone. */
        synchronized List<byte[]> requests(long now){
            List<byte[]> out=new ArrayList<>();
            if(waitingKey&&started>=0&&now-started>300&&(keyAsked<0||now-keyAsked>=KEY_AGAIN)){
                keyAsked=now;
                out.add(new byte[]{NEED_KEY});
            }
            for(int id=next;id<=highest&&id<next+6;id++){
                Partial p=frames.get(id);
                if(p==null){
                    // A whole frame is missing although newer ones arrived.
                    if(!waitingKey&&highest>id&&stuckSince>=0&&id==next&&now-stuckSince>=QUIET
                            &&(now-stuckSince)%AGAIN<4)out.add(nack(id,Collections.<Integer>emptyList()));
                    continue;
                }
                if(p.missing==0||(waitingKey&&!p.key))continue;
                if(now-p.asked<AGAIN||(highest<=id&&now-p.touched<QUIET))continue;
                p.asked=now;
                List<Integer> gone=new ArrayList<>();
                for(int i=0;i<p.have.length&&gone.size()<200;i++)if(!p.have[i])gone.add(i);
                requested+=gone.size();
                out.add(nack(id,gone));
            }
            return out;
        }
        private static byte[] nack(int id,List<Integer> gone){
            ByteBuffer b=ByteBuffer.allocate(7+gone.size()*2).put((byte)NACK).putInt(id).putShort((short)gone.size());
            for(int index:gone)b.putShort((short)index);
            return b.array();
        }
        String summary(){
            return "Video over UDP • "+repaired+" repaired · "+requested+" re-asked · "+lost+" breaks";
        }
    }

    /** Recently sent sealed datagrams, for answering requests. */
    static final class History {
        private final LinkedHashMap<Integer,List<byte[]>> frames=new LinkedHashMap<>();
        private int bytes;
        private volatile boolean keyWanted;
        synchronized void add(int id,List<byte[]> packets){
            frames.put(id,packets);
            for(byte[] p:packets)bytes+=p.length;
            Iterator<List<byte[]>> old=frames.values().iterator();
            while((frames.size()>90||bytes>8<<20)&&frames.size()>1){
                for(byte[] p:old.next())bytes-=p.length;
                old.remove();
            }
        }
        /** Returns the datagrams to send again. */
        synchronized List<byte[]> handle(byte[] message){
            List<byte[]> again=new ArrayList<>();
            if(message.length>=1&&message[0]==NEED_KEY)keyWanted=true;
            if(message.length<7||message[0]!=NACK)return again;
            ByteBuffer in=ByteBuffer.wrap(message,1,message.length-1);
            List<byte[]> packets=frames.get(in.getInt());
            int count=in.getShort()&0xffff;
            if(packets==null||message.length!=7+count*2)return again;
            if(count==0)again.addAll(packets.subList(0,Math.min(200,packets.size())));
            for(int i=0;i<count;i++){
                int index=in.getShort()&0xffff;
                if(index<packets.size())again.add(packets.get(index));
            }
            return again;
        }
        synchronized boolean takeKeyRequest(){
            boolean wanted=keyWanted;
            keyWanted=false;
            return wanted;
        }
    }

    /** Phone side. */
    static final class Sender implements java.io.Closeable {
        final DatagramSocket socket;
        final byte[] keys=newKeys();
        private final Box down=new Box(keys,0),up=new Box(keys,1);
        private final History history=new History();
        private int id;
        private volatile boolean closed;

        Sender()throws IOException{
            socket=new DatagramSocket(0);
            socket.setSendBufferSize(1<<20);
            socket.setTrafficClass(0x88);
        }
        byte[] offer(){
            return ByteBuffer.allocate(OFFER_BYTES).put(keys).putShort((short)socket.getLocalPort()).array();
        }
        /** Waits for the paired tablet to show which port it listens on. */
        boolean await(InetAddress peer,int millis)throws IOException{
            long until=System.nanoTime()+millis*1000000L;
            byte[] data=new byte[1500];
            socket.setSoTimeout(100);
            while(System.nanoTime()<until){
                DatagramPacket packet=new DatagramPacket(data,data.length);
                try{socket.receive(packet);}
                catch(SocketTimeoutException quiet){continue;}
                if(!packet.getAddress().equals(peer))continue;
                byte[] plain=up.open(data,packet.getLength());
                if(plain==null||plain[0]!=HELLO)continue;
                socket.connect(packet.getSocketAddress());
                Thread listen=new Thread(this::listen,"TabLink-udp-requests");
                listen.setDaemon(true);
                listen.start();
                return true;
            }
            return false;
        }
        private void listen(){
            byte[] data=new byte[1500];
            while(!closed){
                DatagramPacket packet=new DatagramPacket(data,data.length);
                try{
                    socket.receive(packet);
                    byte[] plain=up.open(data,packet.getLength());
                    if(plain!=null)for(byte[] again:history.handle(plain))transmit(again);
                }catch(SocketTimeoutException quiet){ /* keep listening */ }
                catch(IOException lost){ /* ICMP or a closing socket; the TLS link decides session health */
                    LockSupport.parkNanos(5000000);
                }
            }
        }
        private void transmit(byte[] sealed)throws IOException{
            socket.send(new DatagramPacket(sealed,sealed.length));
        }
        void send(byte[] data,int length,long pts,boolean key){
            List<byte[]> sealed=new ArrayList<>();
            for(byte[] plain:split(++id,pts,key,data,length))sealed.add(down.seal(plain));
            history.add(id,sealed);
            for(int i=0;i<sealed.size();i++){
                try{transmit(sealed.get(i));}
                catch(IOException dropped){ /* same as a loss on the air */ }
                // Spread large frames out a little so queues don't overflow.
                if(i%24==23)LockSupport.parkNanos(1000000);
            }
        }
        boolean takeKeyRequest(){return history.takeKeyRequest();}
        public void close(){closed=true;socket.close();}
    }

    interface FrameSink { void frame(Frame frame)throws Exception; }

    /** Tablet side: one thread reads the network, another feeds the decoder. */
    static final class Receiver implements java.io.Closeable {
        final DatagramSocket socket;
        final Assembler assembler=new Assembler();
        private final Box down,up;
        private final java.util.concurrent.ArrayBlockingQueue<Frame> ready=new java.util.concurrent.ArrayBlockingQueue<>(6);
        private Thread network,feeder;
        private volatile boolean closed,heard;

        /** The socket is already bound to the right network. */
        Receiver(DatagramSocket socket,InetAddress phone,byte[] offer)throws IOException{
            ByteBuffer in=ByteBuffer.wrap(offer,0,OFFER_BYTES);
            byte[] keys=new byte[64];
            in.get(keys);
            down=new Box(keys,0);up=new Box(keys,1);
            this.socket=socket;
            socket.setReceiveBufferSize(4<<20);
            socket.connect(phone,in.getShort()&0xffff);
        }
        boolean active(){return heard;}
        void start(FrameSink sink,java.util.function.Consumer<Exception> failed){
            network=new Thread(this::read,"TabLink-udp-read");
            feeder=new Thread(()->{
                try{while(!closed){
                    Frame next=ready.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);
                    if(next!=null)sink.frame(next);
                }}catch(InterruptedException stopped){Thread.currentThread().interrupt();}
                catch(Exception error){if(!closed)failed.accept(error);}
            },"TabLink-udp-feed");
            network.setDaemon(true);feeder.setDaemon(true);
            network.start();feeder.start();
        }
        private void send(byte[] plain){
            byte[] sealed=up.seal(plain);
            try{socket.send(new DatagramPacket(sealed,sealed.length));}
            catch(IOException dropped){ /* asked again shortly */ }
        }
        private void read(){
            byte[] data=new byte[1500];
            long hello=0,began=System.nanoTime()/1000000;
            try{socket.setSoTimeout(3);}catch(SocketException closing){return;}
            while(!closed){
                long now=System.nanoTime()/1000000;
                if(!heard&&now>=hello&&now-began<3000){send(new byte[]{HELLO});hello=now+100;}
                DatagramPacket packet=new DatagramPacket(data,data.length);
                try{
                    socket.receive(packet);
                    byte[] plain=down.open(data,packet.getLength());
                    if(plain!=null){heard=true;assembler.packet(plain,System.nanoTime()/1000000);}
                }catch(SocketTimeoutException quiet){ /* check timers */ }
                catch(IOException error){
                    if(closed)return;
                    LockSupport.parkNanos(2000000);
                }
                now=System.nanoTime()/1000000;
                for(Frame frame;(frame=assembler.poll(now))!=null;){
                    frame.arrivalNs=System.nanoTime();
                    if(!ready.offer(frame)){ready.clear();assembler.restart();break;}
                }
                for(byte[] message:assembler.requests(now))send(message);
            }
        }
        public void close(){
            closed=true;
            socket.close();
            if(feeder!=null){
                feeder.interrupt();
                try{feeder.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            }
        }
    }
}
