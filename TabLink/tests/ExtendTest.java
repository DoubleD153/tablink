package com.tablink;
import java.io.*;
import java.nio.charset.StandardCharsets;
class ExtendTest {
 public static void main(String[] args)throws Exception{
    for(int[] pair:new int[][]{{1280,720},{1920,1080},{1280,800},{1600,1000},{1920,1200}}){
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        Wire.header(out,13,pair[0],pair[1]);
        Wire.note(out,13,"Display 2 • test",false);
        Wire.send(out,13,new byte[]{5,7},1,14);
        Wire.note(out,13,"東京".repeat(600),true);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assert java.util.Arrays.equals(Wire.readHeader(in,13),pair);
        Wire.Scratch storage=new Wire.Scratch();
        Wire a=new Wire(in,13,storage);
        assert a.flags==Wire.PANEL_NOTE;
        assert "Display 2 • test".equals(new String(a.data,0,a.length,StandardCharsets.UTF_8));
        Wire b=new Wire(in,13,storage);
        assert b.flags==1&&b.length==2&&b.data[0]==5&&b.data[1]==7;
        Wire c=new Wire(in,13,storage);
        assert c.flags==Wire.PANEL_ERROR&&c.length==1200&&in.available()==0;
    }
    System.out.println("5 panel size and diagnostic round trips passed");
 }
}
