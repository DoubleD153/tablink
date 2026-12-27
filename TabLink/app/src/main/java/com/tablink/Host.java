package com.tablink;
import android.app.*;import android.content.*;import android.os.*;import android.media.*;import android.media.projection.*;import android.hardware.display.*;import android.view.*;import java.net.*;import java.io.*;import java.nio.*;
public class Host extends Service {
 volatile boolean running; volatile Direct link; static volatile boolean active; MediaProjection projection; VirtualDisplay display; MediaCodec encoder; Surface surface;
 GameGuard guard;
 volatile long captureSize;
 volatile String audioError;
 boolean audioEnabled, independent;
 static volatile int panel=-1;
 static volatile boolean requestTone,connected;
 static volatile String state="Plug in the cable and tap Connect on both devices.";
 
 private volatile boolean destroyed;
 void status(String msg){if(!destroyed)state=msg;}
 public IBinder onBind(Intent i){return null;}
 static volatile String panelNote="";
 static volatile int frameCount;
 static volatile boolean panelVisible;
 private static Host currentHost;
 static Runnable onGameStop;
 static Surface takeGameSurface(int expected){
    Host host=currentHost;
    if(host==null||panel!=expected||!host.running||host.destroyed||host.display==null
            ||host.surface==null||!host.surface.isValid())return null;
    host.hideCard();
    host.display.setSurface(null);
    return host.surface;
 }
 static void restorePanel(int expected){
    Host host=currentHost;
    if(host==null||panel!=expected||!host.running||host.destroyed)return;
    host.cleanup(()->host.display.setSurface(host.surface));
    host.showCard();
 }
 private final Handler main=new Handler(Looper.getMainLooper());
 private PanelScreen card;
 private boolean usbOnly;
 static void home(boolean show){
    Host service=currentHost;
    if(service==null||!service.independent)return;
    if(show)service.showCard();
    else service.hideCard();
 }
 void hideCard(){
    if(card!=null){cleanup(card::dismiss);card=null;}
    panelVisible=false;
 }
 void showCard(){
    if(!running||destroyed||panel<1||card!=null)return;
    try{
        Display d=getSystemService(DisplayManager.class).getDisplay(panel);
        if(d==null||!d.isValid())throw new IllegalStateException("Display gone");
        card=new PanelScreen(this,d);card.show();
        panelVisible=true;
        panelNote="Test picture on display "+panel+" • Check the tablet clock.";
    }catch(RuntimeException ex){
        hideCard();
        panelNote="Test window failed • "+ex.getClass().getSimpleName()+". Try Test app on the phone.";
    }
 }
 void stopPanel(){
    if(currentHost!=this)return;
    hideCard();panel=-1;connected=false;currentHost=null;
    if(onGameStop!=null)onGameStop.run();
 }
 void startPanel(int w,int h)throws IOException{
    DisplayManager dm=getSystemService(DisplayManager.class);
    int common=DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION|DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
    int dpi=Math.round(w/6f);
    try{
        display=dm.createVirtualDisplay("TabLink Extend",w,h,dpi,surface,common|DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC);
    }catch(SecurityException|IllegalArgumentException refused){
        android.util.Log.w("TabLink","Public panel unavailable",refused);
    }
    if(display==null)display=dm.createVirtualDisplay("TabLink Extend",w,h,dpi,surface,common);
    if(display==null||display.getDisplay()==null)throw new IOException("No display returned by Android");
    final int displayId=display.getDisplay().getDisplayId();
    if(displayId<=0)throw new IOException("Invalid virtual display ID");
    main.post(()->{
        if(!running||destroyed||currentHost!=this)return;
        panel=displayId;showCard();
    });
 }
 public int onStartCommand(Intent i,int f,int id){
    if(running||i==null)return START_NOT_STICKY;
    independent=i.getBooleanExtra("independent",false);
    audioEnabled=i.getBooleanExtra("audio",false);
    usbOnly=independent&&!audioEnabled&&!i.hasExtra("data");
    requestTone=false;panelNote="";frameCount=0;currentHost=this;
    status("Starting USB…");
    try{
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("host","TabLink host",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,"host").setContentTitle(independent?"TabLink extended screen":"TabLink screen sharing")
            .setSmallIcon(android.R.drawable.ic_menu_camera).setContentIntent(open).build();
        int type=usbOnly?android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE:
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        startForeground(1,n,type);
        if(!usbOnly){
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(i.getIntExtra("result",0),i.getParcelableExtra("data"));
            if(projection==null)throw new IllegalStateException("Screen capture unavailable");
            android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
            getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(metrics);
            captureSize=Wire.dimensions(metrics.widthPixels,metrics.heightPixels);
            projection.registerCallback(new MediaProjection.Callback(){
                @Override public void onCapturedContentResize(int width,int height){
                    if(!independent)captureSize=Wire.dimensions(width,height);
                }
                public void onStop(){stopSelf();}
            },main);
        }
        guard=new GameGuard(this);active=true;running=true;
        int w=i.getIntExtra("w",1280),h=i.getIntExtra("h",720),b=i.getIntExtra("b",4000000);
        new Thread(()->stream(w,h,b),"TabLink-stream").start();
    }catch(Exception e){
        status("Host setup • "+e+(usbOnly?" • Reconnect USB or try Extend with audio permission.":""));
        stopSelf();
    }
    return START_NOT_STICKY;
 }
 void stream(int w,int h,int b){
    SoundPipe sound=null;long streamId=0;
    try{
        link=new Direct();
        if(!running)return;
        link.open(this);
        status("Waiting for the tablet to connect…");
        new Handler(getMainLooper()).postDelayed(new Runnable(){
            public void run(){
                if(!running)return;
                if(SystemClock.elapsedRealtime()-link.last>48000){
                    status("Host error • USB stalled. Reconnect cable.");
                    stopSelf();
                }else new Handler(getMainLooper()).postDelayed(this,1000);
            }
        },1000);
        link.ready(false);
        long id=Wire.find(link.in,Wire.HELLO,0);
        if(!running)return;
        DataOutputStream out=link.out;
        Wire.header(out,id,w,h);streamId=id;
        status("Configuring encoder "+w+" × "+h);
        MediaFormat fmt=MediaFormat.createVideoFormat("video/avc",w,h);fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);fmt.setInteger(MediaFormat.KEY_BIT_RATE,b);fmt.setInteger(MediaFormat.KEY_FRAME_RATE,60);fmt.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);fmt.setInteger(MediaFormat.KEY_PRIORITY,0);fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
        fmt.setInteger(MediaFormat.KEY_LATENCY,1);
        fmt.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER,60f);
        for(int pass=0;pass<2;pass++){
            try{
                encoder=MediaCodec.createEncoderByType("video/avc");
                encoder.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                surface=encoder.createInputSurface();
                encoder.start();
                break;
            }catch(RuntimeException error){
                if(pass==1)throw error;
                if(encoder!=null)cleanup(encoder::release);
                if(surface!=null)cleanup(surface::release);
                encoder=null; surface=null;
                fmt.removeKey(MediaFormat.KEY_LATENCY);
                fmt.removeKey(MediaFormat.KEY_MAX_FPS_TO_ENCODER);
            }
        }
        if(independent){
            captureSize=Wire.dimensions(w,h);
            status("Creating extended display");
            startPanel(w,h);
        }else display=projection.createVirtualDisplay("TabLink",w,h,getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,surface,null,null);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        status("Encoder ready. Waiting for first frame…");
        if(audioEnabled && Wire.supportsAudio(id)){
            sound=new SoundPipe(error->audioError=error);
            sound.capture(projection);
        }
        connected=true;
        int testBlock=AudioProbe.BLOCKS;
        long nextTone=0;
        boolean warned=false;
        long last=SystemClock.elapsedRealtime();
        boolean first=true;
        Wire.Scratch storage=new Wire.Scratch();
        long sentSize=0;String sentNote="";
        while(running){
            if(independent&&!sentNote.equals(panelNote)){
                sentNote=panelNote;
                Wire.note(out,id,sentNote,false);
            }
            long current=captureSize;
            if(current!=0 && sentSize!=current){
                Wire.send(out,id,new byte[0],Wire.GEOMETRY,current);
                sentSize=current;
            }
            if(requestTone){
                requestTone=false;testBlock=0;nextTone=SystemClock.elapsedRealtime();
            }
            int n=encoder.dequeueOutputBuffer(info,sound==null && testBlock>=AudioProbe.BLOCKS?12000:3000);
            if(n>=0){
                byte[] data=null;
                try{
                    if(info.size>0){
                        ByteBuffer buf=encoder.getOutputBuffer(n);
                        data=storage.space(info.size);
                        buf.position(info.offset);
                        buf.limit(info.offset+info.size);
                        buf.get(data,0,info.size);
                    }
                }finally{encoder.releaseOutputBuffer(n,false);}
                if(data!=null){
                    Wire.send(out,id,data,info.size,info.flags,info.presentationTimeUs);
                    last=SystemClock.elapsedRealtime();
                    if(independent&&(info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)frameCount++;
                    if(first && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        first=false;
                        status(audioError!=null?audioError:sound==null?"Sending video over USB":"Streaming • playback capture enabled");
                    }
                }
            }
            if(sound!=null){
                if(audioError!=null && !warned){
                    warned=true;
                    status(audioError);
                    Wire.send(out,id,new byte[0],Wire.AUDIO_FAILED,0);
                }
                byte[] pcm=sound.poll();
                if(pcm!=null && testBlock>=AudioProbe.BLOCKS)Wire.send(out,id,pcm,Wire.AUDIO,0);
            }
            if(testBlock<AudioProbe.BLOCKS && SystemClock.elapsedRealtime()>=nextTone){
                Wire.send(out,id,AudioProbe.tone(testBlock++),Wire.AUDIO,1);
                nextTone+=10;
            }
            if(SystemClock.elapsedRealtime()-last>=100){
                Wire.send(out,id,new byte[0],0,0);
                last=SystemClock.elapsedRealtime();
            }
        }
    }catch(Exception e){
        if(running){
            status("Host error • "+state+" • "+e);
            if(independent && link!=null && link.out!=null && streamId!=0)
                try{Wire.note(link.out,streamId,state,true);}catch(Exception ignored){}
        }
    }finally{
        main.post(this::stopPanel);
        if(sound!=null)sound.close();
        closeSockets();
        if(display!=null)cleanup(display::release);
        if(encoder!=null)cleanup(encoder::release);
        if(surface!=null)cleanup(surface::release);
        stopSelf();
    }
 }
 void cleanup(Runnable r){
    try{r.run();}catch(RuntimeException e){android.util.Log.w("TabLink","Cleanup",e);}
 }
 void closeSockets(){
    if(link!=null)link.close();
 }
 public void onDestroy(){
    destroyed=true;active=false;stopPanel();
    running=false;
    if(guard!=null)guard.destroy();
    closeSockets();
    if(!state.startsWith("Host error")&&!state.startsWith("Host setup"))state="Stopped";
    if(projection!=null)cleanup(projection::stop);
    super.onDestroy();
 }
}
