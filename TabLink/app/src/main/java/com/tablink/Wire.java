package com.tablink;
import java.io.*;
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
    private static final int NATIVE_60=0x544c4601;
    static final class Receiver {
        final long id;
        final boolean native60;
        Receiver(long id,boolean native60){this.id=id;this.native60=native60;}
    }
    static Receiver receiver(DataInputStream in)throws IOException{
        long window=0;
        for(int n=0;n<2*MAX;n++){
            window=(window<<8)|in.readUnsignedByte();
            if((int)window==HELLO)return new Receiver(in.readLong(),(int)(window>>>32)==NATIVE_60);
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
    static void header(DataOutputStream out,long id,int w,int h)throws IOException{
        mark(out,HEADER,id);out.writeInt(w);out.writeInt(h);out.flush();
    }
    static int[] readHeader(DataInputStream in,long id)throws IOException{
        find(in,HEADER,id);
        int w=in.readInt(),h=in.readInt();
        if(!((w==1280&&h==720)||(w==1920&&h==1080)||(w==1600&&h==1000)||(w==1280&&h==800)||(w==1920&&h==1200)))throw new IOException("Invalid size");
        return new int[]{w,h};
    }
    static void send(DataOutputStream out,long id,byte[] data,int flags,long pts)throws IOException{
        send(out,id,data,data.length,flags,pts);
    }
    static void send(DataOutputStream out,long id,byte[] data,int length,int flags,long pts)throws IOException{
        if(length<0||length>data.length||length>MAX)throw new IOException("Frame too large");
        mark(out,FRAME,id);
        out.writeInt(length);out.writeInt(flags);out.writeLong(pts);
        // Fill the first USB transfer instead of flushing a 28-byte header alone.
        int first=Math.min(16383-28,length);
        out.write(data,0,first);
        if(length>first)out.write(data,first,length-first);
        out.flush();
    }
    // Tablet to phone, after the handshake. Coordinates are fractions of the video frame.
    static final int INPUT=0x544c3a01, KEEPALIVE=-1, MAX_POINTERS=10;
    static final class Touch {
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
        for(int i=0;i<count;i++){
            t.ids[i]=in.readInt();t.x[i]=in.readFloat();t.y[i]=in.readFloat();
            if(t.ids[i]<0||t.ids[i]>31||!(t.x[i]>=0&&t.x[i]<=1)||!(t.y[i]>=0&&t.y[i]<=1))
                throw new IOException("Invalid touch point");
        }
        return t;
    }
    final int flags,length;
    final long pts;
    final byte[] data;
    Wire(DataInputStream in,long id)throws IOException{this(in,id,null);}
    Wire(DataInputStream in,long id,Scratch storage)throws IOException{
        find(in,FRAME,id);
        int len=in.readInt();
        if(len<0||len>MAX)throw new IOException("Invalid frame length "+len);
        flags=in.readInt();pts=in.readLong();
        if((flags==PANEL_NOTE||flags==PANEL_ERROR)&&len>1600)throw new IOException("Invalid panel message");
        if(flags==AUDIO && len!=PCM_BYTES)throw new IOException("Invalid PCM block");
        length=len;
        // Audio crosses threads and must own its bytes. Video is consumed synchronously.
        data=storage!=null && len>0 && flags!=AUDIO?storage.space(len):new byte[len];
        in.readFully(data,0,len);
    }
}
