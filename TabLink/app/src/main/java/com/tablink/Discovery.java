package com.tablink;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Lets the tablet find a waiting phone on the same Wi-Fi network. It only supplies
 * an address: the TLS certificate pins still decide whether that phone is trusted.
 */
final class Discovery {
    static final int PORT=48578;
    private static final byte[] ASK="TABLINK-FIND-1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HERE="TABLINK-HERE-1".getBytes(StandardCharsets.US_ASCII);

    private static boolean is(DatagramPacket p,byte[] expected){
        return p.getLength()==expected.length
                &&Arrays.equals(Arrays.copyOfRange(p.getData(),p.getOffset(),p.getOffset()+p.getLength()),expected);
    }

    /** Phone side: answer searches until closed. */
    static final class Responder implements Closeable {
        private final DatagramSocket socket;
        Responder()throws IOException{this(PORT);}
        Responder(int port)throws IOException{
            socket=new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(port));
            Thread thread=new Thread(()->{
                byte[] data=new byte[64];
                while(!socket.isClosed()){
                    try{
                        DatagramPacket ask=new DatagramPacket(data,data.length);
                        socket.receive(ask);
                        if(is(ask,ASK))socket.send(new DatagramPacket(HERE,HERE.length,ask.getSocketAddress()));
                    }catch(IOException closingOrUnreachable){
                        if(!socket.isClosed())java.util.concurrent.locks.LockSupport.parkNanos(20000000);
                    }
                }
            },"TabLink-find");
            thread.setDaemon(true);
            thread.start();
        }
        int port(){return socket.getLocalPort();}
        public void close(){socket.close();}
    }

    /** Tablet side: the address of the first phone to answer, or null. */
    static InetAddress find(DatagramSocket socket,List<InetAddress> targets,int port,int millis)throws IOException{
        socket.setBroadcast(true);
        for(InetAddress target:targets){
            try{socket.send(new DatagramPacket(ASK,ASK.length,target,port));}
            catch(IOException blocked){ /* try the other addresses */ }
        }
        long until=System.nanoTime()+millis*1000000L;
        byte[] data=new byte[64];
        long left;
        while((left=(until-System.nanoTime())/1000000)>0){
            socket.setSoTimeout((int)left);
            DatagramPacket answer=new DatagramPacket(data,data.length);
            try{socket.receive(answer);}
            catch(SocketTimeoutException quiet){break;}
            if(is(answer,HERE))return answer.getAddress();
        }
        return null;
    }

    /** The broadcast address of an IPv4 subnet. */
    static InetAddress broadcast(byte[] address,int prefix)throws UnknownHostException{
        byte[] out=address.clone();
        for(int bit=Math.max(0,prefix);bit<32;bit++)out[bit/8]|=(byte)(0x80>>>(bit%8));
        return InetAddress.getByAddress(out);
    }
}
