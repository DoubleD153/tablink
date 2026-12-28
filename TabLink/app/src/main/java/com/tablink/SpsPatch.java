package com.tablink;

import java.util.Arrays;

/**
 * Tells the tablet's H.264 decoder that pictures never arrive out of order, so it
 * does not need to hold any back. Sets VUI max_num_reorder_frames to 0 and
 * max_dec_frame_buffering to the stream's reference frame count. Only valid for
 * streams without B frames, which is what the phone encodes.
 * A header this cannot read is passed through unchanged.
 */
final class SpsPatch {
    static final int NONE=0, ADDED=1, TIGHTENED=2, ALREADY=3, UNREADABLE=4;

    static final class Result {
        final byte[] data;
        final int length, state;
        Result(byte[] data,int length,int state){this.data=data;this.length=length;this.state=state;}
    }

    /** Patches every SPS ahead of the first picture slice in an Annex B packet. */
    static Result apply(byte[] data,int length){
        byte[] out=data;
        int size=length, state=NONE;
        int at=nextStart(out,0,size);
        while(at>=0){
            int head=at+3;
            if(head>=size)break;
            int type=out[head]&31;
            // Stop at picture data; never scan a whole frame.
            if(type>=1 && type<=5)break;
            int next=nextStart(out,head,size);
            if(type==7){
                int end=next<0?size:next;
                // Zeros before the next start code are not part of this unit.
                while(end>head+1 && out[end-1]==0)end--;
                byte[] unit=Arrays.copyOfRange(out,head,end);
                byte[] patched;
                try{
                    patched=patch(unit);
                    if(patched==null)state=ALREADY;
                }catch(RuntimeException unreadable){
                    return new Result(data,length,UNREADABLE);
                }
                if(patched!=null){
                    state=hadRestriction(unit)?TIGHTENED:ADDED;
                    int grown=size-unit.length+patched.length;
                    byte[] joined=new byte[grown];
                    System.arraycopy(out,0,joined,0,head);
                    System.arraycopy(patched,0,joined,head,patched.length);
                    System.arraycopy(out,end,joined,head+patched.length,size-end);
                    if(next>=0)next+=grown-size;
                    out=joined;
                    size=grown;
                }
            }
            at=next;
        }
        return new Result(out,size,state);
    }

    private static int nextStart(byte[] d,int from,int size){
        for(int i=from;i+2<size;i++)if(d[i]==0 && d[i+1]==0 && d[i+2]==1)return i;
        return -1;
    }

    private static boolean hadRestriction(byte[] unit){
        Bits in=new Bits(unescape(unit));
        Copy copy=new Copy(in,new Writer());
        return rewrite(copy);
    }

    /** Returns the new SPS unit, or null when it already says what we want. */
    private static byte[] patch(byte[] unit){
        byte[] rbsp=unescape(unit);
        Writer out=new Writer();
        Copy copy=new Copy(new Bits(rbsp),out);
        rewrite(copy);
        if(!copy.changed)return null;
        out.bit(1);
        while(out.used%8!=0)out.bit(0);
        return escape(out.bytes());
    }

    /** Copies an SPS field by field. Returns whether it already had a restriction. */
    private static boolean rewrite(Copy c){
        c.bits(8); // NAL header
        int profile=c.bits(8);
        c.bits(16); // constraint flags and level
        c.ue(); // id
        if(profile==100||profile==110||profile==122||profile==244||profile==44||profile==83
                ||profile==86||profile==118||profile==128||profile==138||profile==139
                ||profile==134||profile==135){
            int chroma=c.ue();
            if(chroma==3)c.bits(1);
            c.ue();c.ue();c.bits(1);
            if(c.bits(1)==1){
                int lists=chroma==3?12:8;
                for(int i=0;i<lists;i++)if(c.bits(1)==1)scalingList(c,i<6?16:64);
            }
        }
        c.ue(); // log2_max_frame_num
        int order=c.ue();
        if(order==0)c.ue();
        else if(order==1){
            c.bits(1);c.ue();c.ue();
            int cycle=c.ue();
            if(cycle>255)throw new IllegalArgumentException("Bad cycle");
            for(int i=0;i<cycle;i++)c.ue();
        }
        int references=c.ue();
        if(references>16)throw new IllegalArgumentException("Bad reference count");
        c.bits(1);
        c.ue();c.ue();
        if(c.bits(1)==0)c.bits(1);
        c.bits(1);
        if(c.bits(1)==1){c.ue();c.ue();c.ue();c.ue();}

        boolean vui=c.in.bit()==1;
        c.out.bit(1);
        if(vui){
            if(c.bits(1)==1 && c.bits(8)==255)c.bits(32); // aspect ratio
            if(c.bits(1)==1)c.bits(1); // overscan
            if(c.bits(1)==1){ // video signal type
                c.bits(4);
                if(c.bits(1)==1)c.bits(24);
            }
            if(c.bits(1)==1){c.ue();c.ue();} // chroma location
            if(c.bits(1)==1){c.bits(32);c.bits(32);c.bits(1);} // timing
            int nal=c.bits(1);
            if(nal==1)hrd(c);
            int vcl=c.bits(1);
            if(vcl==1)hrd(c);
            if(nal==1||vcl==1)c.bits(1);
            c.bits(1); // pic_struct
        }else{
            // Eight absent optional VUI sections.
            for(int i=0;i<8;i++)c.out.bit(0);
        }
        boolean restricted=vui && c.in.bit()==1;
        c.out.bit(1);
        if(restricted){
            c.bits(1);c.ue();c.ue();c.ue();c.ue();
            int reorder=c.in.ue();
            int buffering=c.in.ue();
            c.out.ue(0);
            c.out.ue(references);
            c.changed=reorder!=0 || buffering!=references;
        }else{
            // Standard defaults for every limit other than the two we care about.
            c.out.bit(1);
            c.out.ue(2);c.out.ue(1);c.out.ue(16);c.out.ue(16);
            c.out.ue(0);
            c.out.ue(references);
            c.changed=true;
        }
        return restricted;
    }

    private static void scalingList(Copy c,int count){
        int last=8,next=8;
        for(int i=0;i<count;i++){
            if(next!=0){
                int code=c.ue();
                int delta=(code&1)==1?(code+1)/2:-(code/2);
                next=(last+delta+256)%256;
            }
            last=next==0?last:next;
        }
    }

    private static void hrd(Copy c){
        int count=c.ue();
        if(count>31)throw new IllegalArgumentException("Bad HRD");
        c.bits(8);
        for(int i=0;i<=count;i++){c.ue();c.ue();c.bits(1);}
        c.bits(20);
    }

    private static byte[] unescape(byte[] d){
        byte[] out=new byte[d.length];
        int used=0,zeros=0;
        for(byte b:d){
            if(zeros>=2 && b==3){zeros=0;continue;}
            zeros=b==0?zeros+1:0;
            out[used++]=b;
        }
        return Arrays.copyOf(out,used);
    }

    private static byte[] escape(byte[] d){
        byte[] out=new byte[d.length*3/2+2];
        int used=0,zeros=0;
        for(byte b:d){
            if(zeros>=2 && (b&255)<=3){out[used++]=3;zeros=0;}
            zeros=b==0?zeros+1:0;
            out[used++]=b;
        }
        return Arrays.copyOf(out,used);
    }

    private static final class Bits {
        private final byte[] data;
        private int at;
        Bits(byte[] data){this.data=data;}
        int bit(){
            if(at>=data.length*8)throw new IllegalArgumentException("Short header");
            int value=(data[at>>3]>>(7-(at&7)))&1;
            at++;
            return value;
        }
        int ue(){
            int zeros=0;
            while(bit()==0)if(++zeros>30)throw new IllegalArgumentException("Bad code");
            int value=1;
            for(int i=0;i<zeros;i++)value=(value<<1)|bit();
            return value-1;
        }
    }

    private static final class Writer {
        private byte[] data=new byte[64];
        int used;
        void bit(int value){
            if(used>>3>=data.length)data=Arrays.copyOf(data,data.length*2);
            if(value!=0)data[used>>3]|=(byte)(0x80>>(used&7));
            used++;
        }
        void ue(int value){
            int code=value+1;
            int width=32-Integer.numberOfLeadingZeros(code);
            for(int i=1;i<width;i++)bit(0);
            for(int i=width-1;i>=0;i--)bit((code>>i)&1);
        }
        byte[] bytes(){return Arrays.copyOf(data,(used+7)/8);}
    }

    private static final class Copy {
        final Bits in;
        final Writer out;
        boolean changed;
        Copy(Bits in,Writer out){this.in=in;this.out=out;}
        int bits(int count){
            int value=0;
            for(int i=0;i<count;i++){
                int bit=in.bit();
                out.bit(bit);
                value=(value<<1)|bit;
            }
            return value;
        }
        int ue(){
            int value=in.ue();
            out.ue(value);
            return value;
        }
    }
}
