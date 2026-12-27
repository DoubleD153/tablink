package com.tablink;
import java.io.*;
class ScaleTest {
 public static void main(String[] args)throws Exception{
    int count=0;
    for(int[] src:new int[][]{{3120,1440},{2340,1080},{1920,1080},{1920,1200},{1080,2340},{1440,1080}}){
        long size=Wire.dimensions(src[0],src[1]);
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        Wire.send(new DataOutputStream(raw),11,new byte[0],Wire.GEOMETRY,size);
        Wire msg=new Wire(new DataInputStream(new ByteArrayInputStream(raw.toByteArray())),11);
        assert msg.flags==Wire.GEOMETRY && msg.pts==size && msg.data.length==0;
        for(int[] dst:new int[][]{{1920,1200},{1200,1920},{1280,720}}){
            for(int m=0;m<3;m++){
                float[] t=ScreenScale.scales(m,dst[0],dst[1],src[0],src[1]);
                double ratio=(double)src[0]/src[1];
                double x=t[0]*Math.min(1,ratio*9/16),y=t[1]*Math.min(1,16/9d/ratio);
                if(m==0)assert Math.abs(x-1)<0.0001&&Math.abs(y-1)<0.0001;
                else assert Math.abs(x*dst[0]/(y*dst[1])-ratio)<0.0001;
                if(m==1)assert Math.abs(Math.min(x,y)-1)<0.0001;
                if(m==2)assert Math.abs(Math.max(x,y)-1)<0.0001;
                count++;
            }
        }
    }
    System.out.println(count+" scale checks passed");
 }
}
