package com.tablink;

import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Direct implements Closeable {
    static final String MODEL="TabLink USB Link";

    static boolean aoa(UsbDevice d){
        return d.getVendorId()==0x18d1 && (d.getProductId()==0x2d00 || d.getProductId()==0x2d01);
    }
    static boolean mobile(UsbDevice d){
        return Startup.galaxyMobile(d.getVendorId(),d.getProductId());
    }
    static boolean galaxyAttached(Context c){
        for(UsbDevice d:c.getSystemService(UsbManager.class).getDeviceList().values())
            if(mobile(d))return true;
        return false;
    }
    static UsbAccessory accessory(UsbManager m){
        UsbAccessory[] all=m.getAccessoryList();
        if(all!=null)for(UsbAccessory a:all){
            if("TabLink".equals(a.getManufacturer()) &&
                    (MODEL.equals(a.getModel()) || "TabLink USB".equals(a.getModel())))return a;
        }
        return null;
    }
    static UsbDevice device(UsbManager m)throws IOException{
        UsbDevice selected=null;
        for(UsbDevice d:m.getDeviceList().values()){
            if(!aoa(d) && d.getVendorId()!=0x04e8)continue;
            if(selected!=null)throw new IOException("Connect only the two Galaxy devices.");
            selected=d;
        }

        return selected;
    }
    static String waitingStatus(Context context,Startup attempt){
        UsbManager manager=context.getSystemService(UsbManager.class);
        UsbAccessory[] attached=manager.getAccessoryList();
        if(attached!=null && attached.length>0 && accessory(manager)==null)
            return "Another accessory is active. Reconnect the cable with TabLink 1.32 open on both screens.";
        for(UsbDevice device:manager.getDeviceList().values()){
            if(!aoa(device) && device.getVendorId()!=0x04e8)
                return String.format(Locale.US,"USB %04x:%04x detected • waiting for a Galaxy or TabLink device.",
                        device.getVendorId(),device.getProductId());
        }
        return attempt.status();
    }
    static Startup.Step prepare(Context c,Startup attempt,IPanelLauncher helper)throws IOException{
        UsbManager m=c.getSystemService(UsbManager.class);
        UsbAccessory a=accessory(m);
        UsbDevice d=a==null?device(m):null;
        long now=SystemClock.elapsedRealtime();
        if(attempt.settling(now))return Startup.Step.WAIT;
        if(d==null&&a==null)return attempt.next(null,false,false,now);
        // A matching, authorized phone-side attach is required. Don't renegotiate
        // AOA devices, hubs, or an already streaming session.
        if(helper!=null && ((a!=null&&m.hasPermission(a)) ||
                (d!=null&&mobile(d)&&m.hasPermission(d)&&m.getDeviceList().size()==1))
                && attempt.tryRoleOnce()){
            try{
                if(helper.preferPhoneSink(d!=null)){
                    attempt.roleRequested(SystemClock.elapsedRealtime(),d!=null);
                    return Startup.Step.WAIT;
                }
            }catch(RemoteException|RuntimeException unavailable){
                // Remain in the negotiated roles. Either orientation supports video.
            }
        }
        String id=a!=null?"accessory":d.getDeviceName()+"/"+d.getProductId();
        Startup.Step step=attempt.next(id,a!=null||aoa(d),a!=null?m.hasPermission(a):m.hasPermission(d),now);
        if(step==Startup.Step.PERMISSION){
            PendingIntent p=PendingIntent.getBroadcast(c,1,new Intent(c.getPackageName()+".USB")
                    .setPackage(c.getPackageName()),PendingIntent.FLAG_IMMUTABLE);
            if(a!=null)m.requestPermission(a,p);else m.requestPermission(d,p);
        }
        if(step!=Startup.Step.SWITCH)return step;
        try{
            switchMode(m,d);
            attempt.switchResult(SystemClock.elapsedRealtime(),null);
        }catch(IOException|SecurityException error){
            attempt.switchResult(SystemClock.elapsedRealtime(),error.getMessage());
        }
        return step;
    }
    private static void switchMode(UsbManager m,UsbDevice d)throws IOException{
        UsbDeviceConnection u=m.openDevice(d);
        if(u==null)throw new IOException("Cannot open Samsung USB device");
        try{
            byte[] v=new byte[2];
            if(u.controlTransfer(0xc0,51,0,0,v,2,2500)!=2 || (v[0]==0 && v[1]==0))
                throw new IOException("No accessory protocol response");
            String[] fields={"TabLink",MODEL,"Direct screen link","1"};
            for(int i=0;i<fields.length;i++){
                byte[] b=(fields[i]+"\0").getBytes(StandardCharsets.UTF_8);
                if(u.controlTransfer(0x40,52,0,i,b,b.length,2500)!=b.length)
                    throw new IOException("Accessory identification failed at "+i);
            }
            int result=u.controlTransfer(0x40,53,0,0,null,0,2500);
            if(result<0)throw new IOException("USB mode switch returned "+result);
        }finally{u.close();}
    }
    private UsbDeviceConnection usb;

    private ParcelFileDescriptor fd;
    private UsbEndpoint rx,tx;
    private FileInputStream input;
    private FileOutputStream output;
    private volatile boolean closed;
    private volatile boolean paired;
    DataInputStream in;
    DataOutputStream out;
    volatile long last=SystemClock.elapsedRealtime();
    // Once touch flows the other way, only the video direction may prove the link is alive.
    volatile boolean readsAlive=true,writesAlive=true;
    boolean stalled(){
        return SystemClock.elapsedRealtime()-last>(radio!=null&&paired?18000:paired?48000:95000);
    }
    final java.util.concurrent.atomic.AtomicInteger hotspotTrip=new java.util.concurrent.atomic.AtomicInteger(-1);
    final Wireless radio;
    boolean hotspot(){return radio!=null&&"".equals(radio.address);}
    Direct(){this(null);}
    Direct(Wireless radio){this.radio=radio;}
    void open(Context c)throws Exception{
        if(radio==null){openUsb(c);return;}
        javax.net.ssl.SSLSocket socket=radio.open(c);
        last=SystemClock.elapsedRealtime();
        in=new DataInputStream(new BufferedInputStream(new FilterInputStream(socket.getInputStream()){
            public int read(byte[] b,int off,int len)throws IOException{
                int n=super.read(b,off,len);
                if(n>0&&readsAlive)last=SystemClock.elapsedRealtime();
                return n;
            }
        },16384));
        out=new DataOutputStream(new BufferedOutputStream(new OutputStream(){
            final OutputStream sink=socket.getOutputStream();
            public void write(int b)throws IOException{sink.write(b);}
            public void write(byte[] b,int off,int len)throws IOException{
                sink.write(b,off,len);
                if(writesAlive)last=SystemClock.elapsedRealtime();
            }
        },16384));
    }
    private synchronized void openUsb(Context c)throws IOException{
        if(closed)throw new IOException("Cancelled");
        UsbManager m=c.getSystemService(UsbManager.class);
        UsbAccessory a=accessory(m);
        if(a!=null){
            fd=m.openAccessory(a);
            if(fd==null)throw new IOException("Accessory unavailable. Prepare USB again.");
            input=new FileInputStream(fd.getFileDescriptor());
            output=new FileOutputStream(fd.getFileDescriptor());
        }else{
            UsbDevice d=device(m);
            if(d==null||!aoa(d)||!m.hasPermission(d))throw new IOException("USB connection changed. Tap Connect on both devices again.");
            usb=m.openDevice(d);
            if(usb==null)throw new IOException("USB unavailable");
            for(int i=0;i<d.getInterfaceCount();i++){
                UsbInterface f=d.getInterface(i);
                if(f.getInterfaceClass()!=255 || f.getInterfaceSubclass()!=255)continue;
                UsbEndpoint r=null,t=null;
                for(int j=0;j<f.getEndpointCount();j++){
                    UsbEndpoint e=f.getEndpoint(j);
                    if(e.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)continue;
                    if(e.getDirection()==UsbConstants.USB_DIR_IN)r=e;else t=e;
                }
                if(r!=null&&t!=null&&usb.claimInterface(f,true)){rx=r;tx=t;break;}
            }
            if(rx==null)throw new IOException("Accessory data endpoints unavailable");
        }
        last=SystemClock.elapsedRealtime();
        // Never issue a USB read sized to the tail of a video frame.
        in=new DataInputStream(new BufferedInputStream(new InputStream(){
            public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
            public int read(byte[] b,int off,int len)throws IOException{
                if(len==0)return 0;
                if(closed)throw new IOException("USB closed");
                int n=usb==null?input.read(b,off,Math.min(len,16384)):usb.bulkTransfer(rx,b,off,Math.min(len,16384),paired?45000:90000);
                if(n<=0)throw new IOException("USB read timed out or disconnected");
                if(closed)throw new IOException("USB closed");
                if(readsAlive)last=SystemClock.elapsedRealtime();
                return n;
            }
        },16384));
        out=new DataOutputStream(new BufferedOutputStream(new OutputStream(){
            public void write(int b)throws IOException{write(new byte[]{(byte)b},0,1);}
            public void write(byte[] b,int off,int len)throws IOException{
                while(len>0){
                    if(closed)throw new IOException("USB closed");
                    int n=Math.min(16383,len);
                    if(n%64==0)n--;
                    if(usb==null)output.write(b,off,n);
                    else n=usb.bulkTransfer(tx,b,off,n,8000);
                    if(n<=0)throw new IOException("USB write failed");
                    off+=n;len-=n;
                    if(writesAlive)last=SystemClock.elapsedRealtime();
                }
            }
        },16383));
    }
    void ready(boolean tablet)throws IOException{
        Wire.ready(in,out,radio!=null?tablet:usb!=null,tablet);
        paired=true;
    }
    public synchronized void close(){
        if(closed)return;
        closed=true;
        if(radio!=null)radio.close();
        if(usb!=null)usb.close();
        if(fd!=null)try{fd.close();}catch(IOException ignored){}
    }
}
