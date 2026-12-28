package com.tablink;
import android.app.*;import android.content.*;import android.os.*;import android.media.*;import android.media.projection.*;import android.hardware.display.*;import android.view.*;import java.net.*;import java.io.*;import java.nio.*;
public class Host extends Service {
 volatile boolean running; volatile Direct link; static volatile boolean active; MediaProjection projection; VirtualDisplay display; MediaCodec encoder; Surface surface;
 GameGuard guard;
 volatile long captureSize;
 boolean independent;
 private PowerManager.WakeLock awake;
 private int fps=60;
 private boolean extraDetail;
 private Notification notification;
 private volatile Playback playback;
 // Zero uses the session's starting rate, with adaptation only on a confirmed hotspot.
 private volatile int requestedRate;
 private volatile boolean hotspot;
 private HotspotRate controller;
 private final java.util.concurrent.atomic.AtomicInteger report=new java.util.concurrent.atomic.AtomicInteger(-1);
 static boolean usingHotspot(){Host h=currentHost;return h!=null&&h.hotspot;}
 static boolean automatic(){Host h=currentHost;return h!=null&&h.hotspot&&h.requestedRate==0;}
 static volatile int videoRate;
 static volatile String videoSize="";
 static volatile String soundStatus="Audio off";
 private static final int USB_TYPE=android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
 private static final int CAPTURE_TYPE=android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;

 static void changeRate(int mbps){
    Host host=currentHost;
    if(host!=null && (VideoProfile.validRate(mbps)||(host.hotspot&&mbps==0)))host.requestedRate=mbps;
 }
 static boolean hasAudio(){return currentHost!=null && currentHost.playback!=null;}

 // Permission changes happen on the main thread. Only the stream thread writes USB packets.
 static final class Playback {
    final MediaProjection source;
    volatile String error;
    Playback(MediaProjection source){this.source=source;}
 }
 static void disableAudio(){
    Host host=currentHost;
    if(host==null)return;
    host.playback=null;
    soundStatus="Audio off";
    if(host.independent)host.endAudioProjection();
 }
 private void endAudioProjection(){
    MediaProjection old=projection;
    projection=null;
    if(old!=null)cleanup(old::stop);
    cleanup(()->startForeground(1,notification,USB_TYPE));
 }
 static void enableAudio(int expectedPanel,int result,Intent data){
    Host host=currentHost;
    if(host==null||!host.running||panel!=expectedPanel||!connected)return;
    try{
        if(host.independent){
            host.startForeground(1,host.notification,USB_TYPE|CAPTURE_TYPE);
            host.openProjection(result,data);
        }
        host.beginPlayback();
    }catch(RuntimeException ex){
        if(host.independent)host.endAudioProjection();
        soundStatus="Audio permission failed • "+ex.getClass().getSimpleName();
    }
 }
 private void beginPlayback(){
    if(projection==null)throw new IllegalStateException("Capture consent required");
    soundStatus="Waiting for game audio…";
    playback=new Playback(projection);
 }
 private void openProjection(int result,Intent data){
    MediaProjection source=getSystemService(MediaProjectionManager.class).getMediaProjection(result,data);
    if(source==null)throw new IllegalStateException("Screen capture unavailable");
    projection=source;
    if(!independent){
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(metrics);
        captureSize=Wire.dimensions(metrics.widthPixels,metrics.heightPixels);
    }
    source.registerCallback(new MediaProjection.Callback(){
        @Override public void onCapturedContentResize(int width,int height){
            if(!independent)captureSize=Wire.dimensions(width,height);
        }
        @Override public void onStop(){
            if(projection!=source||destroyed)return;
            if(!independent){stopSelf();return;}
            playback=null;
            projection=null;
            soundStatus="Audio sharing ended • tap Enable audio";
            cleanup(()->startForeground(1,notification,USB_TYPE));
        }
    },main);
 }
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
 static volatile TouchSink touchSink;
 // Drains what the tablet sends. Keeps reading even with no sink so the tablet never blocks.
 static volatile boolean wireless;
 private boolean pairing;
 private volatile UdpVideo.Sender udp;
 private void readTouches(Direct source,long id){
    source.readsAlive=false;
    Thread reader=new Thread(()->{
        TouchSink used=null;
        try{
            while(running&&link==source){
                Wire.Touch t=Wire.readTouch(source.in,id);
                if(t.action==Wire.PING||t.action==Wire.HOTSPOT){
                    if(source.radio!=null){
                        if(t.action==Wire.HOTSPOT){
                            if(!hotspot)source.radio.limitQueue(videoRate);
                            hotspot=true;
                            report.set(t.trip);
                        }
                        int mode=hotspot?(requestedRate==0?1:2):0;
                        Wire.send(source.out,id,new byte[]{1,(byte)videoRate,(byte)mode},Wire.PONG,t.stamp);
                    }
                    continue;
                }
                TouchSink sink=touchSink;
                if(t.action==Wire.KEEPALIVE||sink==null)continue;
                used=sink;
                sink.touch(t);
            }
        }catch(IOException e){
            android.util.Log.i("TabLink","Touch input ended",e);
        }finally{
            if(source.radio!=null)source.close();
            if(used!=null)used.cancel();
        }
    },"TabLink-touch");
    reader.setDaemon(true);
    reader.start();
 }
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
    wireless=i.getBooleanExtra("wireless",false);
    pairing=!wireless&&i.getBooleanExtra("pair",false);
    independent=i.getBooleanExtra("independent",false);
    extraDetail=i.getBooleanExtra("extraDetail",true);
    fps=i.getBooleanExtra("saver",false)?30:60;
    boolean audioEnabled=i.getBooleanExtra("audio",false);
    usbOnly=independent&&!audioEnabled;
    soundStatus="Audio off";videoSize="";videoRate=0;
    requestTone=false;panelNote="";frameCount=0;currentHost=this;
    status(wireless?"Starting wireless…":"Starting USB…");
    try{
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("host","TabLink host",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        notification=new Notification.Builder(this,"host").setContentTitle(independent?"TabLink extended screen":"TabLink screen sharing")
            .setSmallIcon(android.R.drawable.ic_menu_camera).setContentIntent(open).build();
        startForeground(1,notification,independent?USB_TYPE:CAPTURE_TYPE);
        if(!usbOnly){
            try{
                if(independent)startForeground(1,notification,USB_TYPE|CAPTURE_TYPE);
                openProjection(i.getIntExtra("result",0),i.getParcelableExtra("data"));
                if(audioEnabled)beginPlayback();
            }catch(RuntimeException ex){
                if(!independent)throw ex;
                endAudioProjection();
                soundStatus="Audio unavailable • "+ex.getClass().getSimpleName();
            }
        }
        guard=new GameGuard(this);active=true;running=true;
        if(independent){
            // The stream keeps running with the phone locked. Released when sharing stops.
            awake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"TabLink:stream");
            awake.setReferenceCounted(false);
            awake.acquire(12*60*60*1000L);
        }
        int quality=i.getIntExtra("quality",VideoProfile.DEFAULT);
        int shape=i.getIntExtra("shape",VideoProfile.AUTO);
        new Thread(()->stream(quality,shape),"TabLink-stream").start();
    }catch(Exception e){
        status("Host setup • "+e+(usbOnly&&!wireless?" • Reconnect USB or try Extend with audio permission.":""));
        stopSelf();
    }
    return START_NOT_STICKY;
 }
 private void startEncoder(VideoProfile profile,int rate)throws IOException{
    status("Configuring encoder "+profile.width+" × "+profile.height);
    for(int pass=0;pass<4;pass++){
        MediaFormat fmt=MediaFormat.createVideoFormat("video/avc",profile.width,profile.height);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE,rate*1000000);
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE,fps);
        fmt.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
        fmt.setInteger(MediaFormat.KEY_PRIORITY,0);
        // Avoid a large intra-frame burst every second on the reliable hotspot stream.
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,hotspot?3:1);
        // Tag the AVC stream at the source. Use the original encoder options on rejection.
        if(pass==0){
            fmt.setInteger(MediaFormat.KEY_COLOR_STANDARD,MediaFormat.COLOR_STANDARD_BT709);
            fmt.setInteger(MediaFormat.KEY_COLOR_TRANSFER,MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
            fmt.setInteger(MediaFormat.KEY_COLOR_RANGE,MediaFormat.COLOR_RANGE_LIMITED);
        }
        if(pass<3){
            fmt.setInteger(MediaFormat.KEY_LATENCY,1);
            fmt.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER,fps);
        }
        if(pass<=1){
            fmt.setInteger(MediaFormat.KEY_PROFILE,MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
            fmt.setInteger(MediaFormat.KEY_BITRATE_MODE,MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        }
        try{
            encoder=MediaCodec.createEncoderByType("video/avc");
            encoder.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface=encoder.createInputSurface();
            encoder.start();
            return;
        }catch(RuntimeException error){
            if(encoder!=null)cleanup(encoder::release);
            if(surface!=null)cleanup(surface::release);
            encoder=null;surface=null;
            if(pass==3)throw error;
        }
    }
 }
 private void applyRate(){
    int next=requestedRate;
    if(hotspot){
        int ms=report.getAndSet(-1);
        if(ms>=0&&next==0)controller.sample(SystemClock.elapsedRealtime(),ms);
    }
    if(next==0)next=controller.current();
    if(next==videoRate)return;
    Bundle settings=new Bundle();
    settings.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE,next*1000000);
    try{
        encoder.setParameters(settings);
        videoRate=next;
        if(hotspot)link.radio.limitQueue(next);
        status(wireless?"Sending video over Wi-Fi":"Sending video over USB");
    }catch(RuntimeException ex){
        requestedRate=videoRate;
        status("Live bitrate change unavailable. Reconnect to change quality.");
    }
 }
 void stream(int quality,int shape){
    try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}catch(SecurityException ignored){}
    SoundPipe sound=null;long streamId=0;
    try{
        link=new Direct(wireless?new Wireless(null):null);
        if(wireless)status("Waiting for paired tablet…\nPhone IP  "+Wireless.addresses());
        if(!running)return;
        link.open(this);
        status("Waiting for the tablet to connect…");
        new Handler(getMainLooper()).postDelayed(new Runnable(){
            public void run(){
                if(!running)return;
                if(link.stalled()){
                    status(wireless?"Wireless connection stalled.":"Host error • USB stalled. Reconnect cable.");
                    stopSelf();
                }else new Handler(getMainLooper()).postDelayed(this,1000);
            }
        },1000);
        link.ready(false);
        Wire.Receiver receiver=Wire.receiver(link.in);
        long id=receiver.id;
        if(!running)return;
        if(pairing&&receiver.pair)Wireless.pair(this,link,id,false);
        else if(pairing)Wireless.notice(this,"Update both devices to 1.26 and choose Pair on both.");
        DataOutputStream out=link.out;
        boolean compact=wireless&&receiver.compact;
        boolean quick=wireless&&receiver.quick;
        VideoProfile original=new VideoProfile(quality,shape,independent,receiver.native60);
        VideoProfile profile=original.forHotspot(quick);
        controller=new HotspotRate(profile.initialRate(wireless,extraDetail,quality),quick);
        int initialRate=controller.current();
        if(quick){
            hotspot=true;
            link.radio.limitQueue(initialRate);
        }
        try{startEncoder(profile,initialRate);}
        catch(RuntimeException error){
            if(profile==original&&profile.height!=1200)throw error;
            profile=original.height==1200?new VideoProfile(quality,VideoProfile.WIDE,independent,false):original;
            startEncoder(profile,initialRate);
        }
        int w=profile.width,h=profile.height;
        videoSize=w+" × "+h;
        videoRate=initialRate;
        requestedRate=0;
        Wire.header(out,id,w,h);streamId=id;
        readTouches(link,id);
        if(independent){
            captureSize=Wire.dimensions(w,h);
            status("Creating extended display");
            startPanel(w,h);
        }else display=projection.createVirtualDisplay("TabLink",w,h,getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,surface,null,null);MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        status("Encoder ready. Waiting for first frame…");
        Playback recording=null;
        long lastSignal=0,firstBlock=0;
        connected=true;
        int testBlock=AudioProbe.BLOCKS;
        long nextTone=0;
        boolean reported=false;
        long last=SystemClock.elapsedRealtime();
        boolean first=true;
        Wire.Scratch storage=new Wire.Scratch();
        if(wireless&&receiver.udp){
            UdpVideo.Sender candidate=null;
            try{
                candidate=new UdpVideo.Sender();
                udp=candidate;
                Wire.send(out,id,candidate.offer(),Wire.UDP_OFFER,0);
                if(!candidate.await(link.radio.peer(),2000)){candidate.close();udp=null;}
            }catch(IOException unavailable){
                if(candidate!=null)candidate.close();
                udp=null;
                android.util.Log.i("TabLink","UDP unavailable, using TCP",unavailable);
            }
        }
        long keyAt=0;byte[] config=new byte[0];
        long maxSend=0,reportAt=SystemClock.elapsedRealtime()+1000;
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
            if(udp!=null&&udp.takeKeyRequest()&&SystemClock.elapsedRealtime()>=keyAt){
                keyAt=SystemClock.elapsedRealtime()+250;
                Bundle sync=new Bundle();
                sync.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);
                encoder.setParameters(sync);
                if(hotspot&&requestedRate==0)controller.lost(SystemClock.elapsedRealtime());
            }
            applyRate();
            Playback next=playback;
            if(next!=recording){
                if(sound!=null)sound.close();
                sound=null;
                recording=next;
                reported=false;
                firstBlock=lastSignal=0;
                if(next!=null){
                    if(Wire.supportsAudio(id)){
                        sound=new SoundPipe(error->next.error=error);
                        sound.capture(next.source);
                    }else next.error="Update the tablet for audio";
                }
            }
            if(requestTone){
                requestTone=false;testBlock=0;nextTone=SystemClock.elapsedRealtime();
            }
            int n=encoder.dequeueOutputBuffer(info,sound==null && testBlock>=AudioProbe.BLOCKS?50000:3000);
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
                    long startWrite=hotspot?SystemClock.elapsedRealtime():-1;
                    if(udp==null)Wire.send(out,id,data,info.size,info.flags,info.presentationTimeUs);
                    else if((info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0)
                        config=java.util.Arrays.copyOf(data,info.size);
                    else if((info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0){
                        // Every keyframe carries its own header, so it can restart the picture alone.
                        byte[] whole=java.util.Arrays.copyOf(config,config.length+info.size);
                        System.arraycopy(data,0,whole,config.length,info.size);
                        udp.send(whole,whole.length,info.presentationTimeUs,true);
                    }else udp.send(data,info.size,info.presentationTimeUs,false);
                    if(startWrite>=0){
                        long now=SystemClock.elapsedRealtime();
                        long elapsed=now-startWrite;
                        if(requestedRate==0)controller.writeTime(elapsed);
                        maxSend=Math.max(maxSend,elapsed);
                        if(compact&&now>=reportAt){
                            Wire.send(out,id,Wire.EMPTY,Wire.WRITE_TIME,maxSend);
                            maxSend=0;reportAt=now+1000;
                        }
                    }
                    // Over UDP the secure link still needs its own keepalives.
                    if(udp==null)last=SystemClock.elapsedRealtime();
                    if(independent&&(info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)frameCount++;
                    if(first && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        first=false;
                        status(wireless?"Sending video over Wi-Fi":"Sending video over USB");
                    }
                }
            }
            if(recording!=null && recording.error!=null && !reported){
                reported=true;
                Playback failed=recording;
                if(sound!=null)sound.close();
                sound=null;
                Wire.send(out,id,new byte[0],Wire.AUDIO_FAILED,0);
                main.post(()->{
                    if(currentHost==this && playback==failed){
                        disableAudio();
                        soundStatus=failed.error+" • tap Enable audio to retry";
                    }
                });
            }
            if(sound!=null && recording==playback){
                // Drain bursts after large video frames without accumulating a long audio delay.
                for(int block=0;block<4;block++){
                    byte[] pcm=sound.poll();
                    if(pcm==null)break;
                    if(testBlock<AudioProbe.BLOCKS)continue;
                    Wire.audioBlock(out,id,pcm,compact);
                    long now=SystemClock.elapsedRealtime();
                    if(firstBlock==0)firstBlock=now;
                    if(AudioProbe.audible(pcm)){
                        lastSignal=now;
                        soundStatus="Audio • sound sent";
                    }else if(now-Math.max(firstBlock,lastSignal)>4000){
                        soundStatus="Audio • silent capture. Check game volume or test tablet sound.";
                    }
                }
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
    UdpVideo.Sender video=udp;
    if(video!=null)video.close();
 }
 public void onDestroy(){
    destroyed=true;active=false;stopPanel();
    running=false;
    if(awake!=null&&awake.isHeld())awake.release();
    if(guard!=null)guard.destroy();
    closeSockets();
    if(!state.startsWith("Host error")&&!state.startsWith("Host setup"))state="Stopped";
    if(projection!=null)cleanup(projection::stop);
    super.onDestroy();
 }
}
