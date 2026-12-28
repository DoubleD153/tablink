package com.tablink;
import java.util.Arrays;

public class HeaderTest {
    static byte[] hex(String text){
        byte[] out=new byte[text.length()/2];
        for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(text.substring(i*2,i*2+2),16);
        return out;
    }
    public static void main(String[] args){
        for(String sample:SAMPLES){
            byte[] in=hex(sample);
            SpsPatch.Result first=SpsPatch.apply(in,in.length);
            assert first.state==SpsPatch.ADDED || first.state==SpsPatch.TIGHTENED : first.state;
            // A patched header must read back as already correct.
            SpsPatch.Result again=SpsPatch.apply(first.data,first.length);
            assert again.state==SpsPatch.ALREADY : again.state;
            assert again.length==first.length;
        }
        for(String sample:TIGHT){
            byte[] in=hex(sample);
            SpsPatch.Result untouched=SpsPatch.apply(in,in.length);
            assert untouched.state==SpsPatch.ALREADY && untouched.data==in : untouched.state;
        }
        // Picture data is never touched.
        byte[] slice=hex("000000016588840000");
        SpsPatch.Result same=SpsPatch.apply(slice,slice.length);
        assert same.data==slice && same.state==SpsPatch.NONE && same.length==slice.length;
        // A truncated header passes through.
        byte[] broken=hex("0000000167640028");
        SpsPatch.Result kept=SpsPatch.apply(broken,broken.length);
        assert kept.data==broken && kept.state==SpsPatch.UNREADABLE && kept.length==broken.length;
        System.out.println("HeaderTest passed");
    }
    // x264 headers with the low-delay limit removed or set loosely.
    static final String[] SAMPLES={
        "000000016764002aacb403203ffcb80880000003008000003c020000000168ef3cb0",
        "000000016764002aacb403203ffca80000000168ef3cb0",
        "000000016764002aacb403203ffcb80880000003008000003c078c181108c00000000168ef3cb0",
        "00000001674d402ada01901ffe5c0440000003004000001e010000000168ef3c80",
        "00000001674d402ada01901ffe540000000168ef3c80",
        "00000001674d402ada01901ffe5c0440000003004000001e03c60c0884600000000168ef3c80",
        "000000016742c02ada01901ffe5c0440000003004000001e010000000168ce3c80",
        "000000016742c02ada01901ffe540000000168ce3c80",
        "000000016742c02ada01901ffe5c0440000003004000001e03c60c0884600000000168ce3c80",
        "000000016764002aacb200c80fff2e02d404040500000300010000030078624000f424001e84e2d380200000000168ebccb22c",
        "000000016764002aacb200c80fff2a0000000168ebccb22c",
        "000000016764002aacb200c80fff2e02d404040500000300010000030078624000f424001e84e2d38078c181108c0000000168ebccb22c",
        "000000016764002aacb280c80fff2e0220000003002000000f00800000000168e933cc03",
        "000000016764002aacb280c80fff2a0000000168e933cc03",
        "000000016764002aacb280c80fff2e0220000003002000000f01e3060442300000000168e933cc03",
    };
    // Unmodified x264 headers without B frames already carry the limit.
    static final String[] TIGHT={
        "000000016764002aacb403203ffcb80880000003008000003c078c19500000000168ef3cb0",
        "00000001674d402ada01901ffe5c0440000003004000001e03c60ca80000000168ef3c80",
        "000000016742c02ada01901ffe5c0440000003004000001e03c60ca80000000168ce3c80",
        "000000016764002aacb200c80fff2e02d404040500000300010000030078624000f424001e84e2d38078c192400000000168ebccb22c",
        "000000016764002aacb280c80fff2e0220000003002000000f01e3064b0000000168e933cc03",
    };
}
