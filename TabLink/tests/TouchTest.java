package com.tablink;
import java.io.*;
public class TouchTest {
    public static void main(String[] args)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(12345); // stray data before the first packet
        Wire.touch(out,7,new Wire.Touch(Wire.KEEPALIVE,0));
        Wire.Touch sent=new Wire.Touch(5|(1<<8),2);
        sent.ids[1]=1;sent.x[0]=.25f;sent.y[1]=1;
        Wire.touch(out,7,sent);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assert Wire.readTouch(in,7).action==Wire.KEEPALIVE;
        Wire.Touch got=Wire.readTouch(in,7);
        assert got.action==sent.action && got.ids[1]==1 && got.x[0]==.25f && got.y[1]==1;
        assert ScreenScale.fraction(500,1000,1)==.5f;
        assert ScreenScale.fraction(0,1000,2)==.25f;
        assert ScreenScale.fraction(0,1000,.5f)==0;
        System.out.println("Touch packets and mapping passed");
    }
}
