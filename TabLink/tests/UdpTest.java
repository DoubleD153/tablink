package com.tablink;
import java.net.*;
import java.util.*;

public class UdpTest {
    static byte[] bytes(int size,long seed){byte[] b=new byte[size];new Random(seed).nextBytes(b);return b;}

    public static void main(String[] args)throws Exception{
        // Repeated loss, reordering and duplicates: every delivered frame is exact and in order.
        for(int trial=0;trial<40;trial++){
            Random random=new Random(trial);
            UdpVideo.Assembler assembler=new UdpVideo.Assembler();
            UdpVideo.History history=new UdpVideo.History();
            List<byte[]> air=new ArrayList<>();
            byte[][] sent=new byte[121][];
            double loss=trial%4*.03;
            long now=0,expected=1,delivered=0;
            for(int tick=0;tick<600;tick++,now+=4){
                if(tick%4==0&&tick/4<120){
                    int id=tick/4+1;
                    sent[id]=bytes(1+random.nextInt(60000),id*31L+trial);
                    List<byte[]> packets=UdpVideo.split(id,id,id%30==1,sent[id],sent[id].length);
                    history.add(id,packets);
                    air.addAll(packets);
                    Collections.shuffle(air,random);
                }
                for(byte[] p:air){
                    if(random.nextDouble()<loss)continue;
                    assembler.packet(p,now);
                    if(random.nextInt(50)==0)assembler.packet(p,now);
                }
                air.clear();
                for(UdpVideo.Frame f;(f=assembler.poll(now))!=null;){
                    assert f.pts>=expected:"order";
                    assert f.pts==expected||f.key:"gap without keyframe";
                    assert Arrays.equals(f.data,sent[(int)f.pts]);
                    expected=f.pts+1;delivered++;
                }
                for(byte[] message:assembler.requests(now))
                    if(random.nextDouble()>=loss)air.addAll(history.handle(message));
            }
            if(loss==0)assert delivered==120&&assembler.lost==0:delivered;
            else assert delivered>100:"trial "+trial+" delivered "+delivered;
        }

        // A frame that never arrives leads to a keyframe request, then recovery.
        UdpVideo.Assembler assembler=new UdpVideo.Assembler();
        UdpVideo.History history=new UdpVideo.History();
        for(byte[] p:UdpVideo.split(1,1,true,bytes(5000,1),5000))assembler.packet(p,0);
        assert assembler.poll(0).key;
        for(byte[] p:UdpVideo.split(3,3,false,bytes(5000,3),5000))assembler.packet(p,10);
        for(long now=10;now<600;now+=3){
            assert assembler.poll(now)==null;
            for(byte[] m:assembler.requests(now))history.handle(m);
        }
        assert assembler.lost==1&&history.takeKeyRequest()&&!history.takeKeyRequest();
        for(byte[] p:UdpVideo.split(4,4,true,bytes(100,4),100))assembler.packet(p,700);
        assert assembler.poll(700).pts==4;

        // Real sockets and encryption, including a stranger with the wrong key.
        InetAddress loop=InetAddress.getLoopbackAddress();
        List<UdpVideo.Frame> got=Collections.synchronizedList(new ArrayList<>());
        try(UdpVideo.Sender sender=new UdpVideo.Sender();
            UdpVideo.Receiver receiver=new UdpVideo.Receiver(new DatagramSocket(0,loop),loop,sender.offer())){
            receiver.start(got::add,e->{throw new AssertionError(e);});
            assert sender.await(loop,3000);
            byte[] key=bytes(300000,9),delta=bytes(20000,10);
            sender.send(key,key.length,1,true);
            sender.send(delta,delta.length,2,false);
            for(int i=0;i<200&&got.size()<2;i++)Thread.sleep(10);
            assert got.size()==2&&Arrays.equals(got.get(0).data,key)&&Arrays.equals(got.get(1).data,delta):got.size();
            assert receiver.active();
        }
        UdpVideo.Box box=new UdpVideo.Box(UdpVideo.newKeys(),0);
        byte[] sealed=box.seal(new byte[]{1,2,3});
        assert Arrays.equals(box.open(sealed,sealed.length),new byte[]{1,2,3});
        assert new UdpVideo.Box(UdpVideo.newKeys(),0).open(sealed,sealed.length)==null;
        sealed[sealed.length-1]^=1;
        assert box.open(sealed,sealed.length)==null;

        // The tablet's UDP marker is optional and doesn't disturb the other prefixes.
        for(boolean udp:new boolean[]{false,true})for(boolean compact:new boolean[]{false,true})
        for(int size=0;size<3;size++){
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream out=new java.io.DataOutputStream(raw);
            if(udp)out.writeInt(Wire.UDP);
            if(compact)out.writeInt(Wire.COMPACT);
            if(size==0)Wire.hello(out,7,false);else if(size==1)Wire.hello(out,7,true);else Wire.quickHello(out,7,true);
            Wire.Receiver r=Wire.receiver(new java.io.DataInputStream(new java.io.ByteArrayInputStream(raw.toByteArray())));
            assert r.udp==udp&&r.compact==compact&&r.id==7&&r.native60==(size>0)&&r.quick==(size==2);
        }
        System.out.println("UDP loss repair, encryption and marker checks passed");
    }
}
