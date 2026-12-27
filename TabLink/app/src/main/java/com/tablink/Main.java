package com.tablink;
import android.app.*;import android.os.*;import android.content.*;import android.media.*;import android.media.projection.*;import android.view.*;import android.widget.*;import java.net.*;import java.io.*;
public class Main extends Activity {
 volatile Direct socket;
 TextView status,overlay;
 boolean watching,busy;
 Button launch,testSound,controller,focusGame;
 boolean independent,filterOn;
 CheckBox second;
 Button home,probe;
 CheckBox nativeShape;
 TextView panelInfo;
 Upscale gpu;
 float encoded=16f/9f;
 volatile String audioState="Waiting for audio";
 AssistedLaunch assisted;
 void launchOnPanel(Intent intent){
    int id=Host.panel;
    if(id<1||intent==null)return;
    assisted.cancel();
    boolean restore=Host.panelVisible;
    try{
        if(!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
            throw new IllegalStateException("Android has disabled app launches on extra displays");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        if(!getSystemService(ActivityManager.class).isActivityStartAllowedOnDisplay(this,id,intent)){
            if(!getPackageName().equals(intent.getComponent().getPackageName())){
                assisted.offer(intent.getComponent(),id);
                return;
            }
            throw new SecurityException("Android denied this app on display "+id);
        }
        Host.home(false);
        Host.panelNote="Launch requested on display "+id+". If blank, tap Show test picture.";
        startActivity(intent,ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
    }catch(RuntimeException e){
        if(restore)Host.home(true);
        Host.panelNote="Launch blocked • "+e.getClass().getSimpleName()+" • "+e.getMessage();
        new AlertDialog.Builder(this).setTitle("Could not open app on tablet").setMessage(Host.panelNote).setPositiveButton("OK",null).show();
    }
 }
 void chooseApp(){
    android.content.pm.PackageManager pm=getPackageManager();
    Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    java.util.List<android.content.pm.ResolveInfo> apps=pm.queryIntentActivities(launcher,0);
    apps.removeIf(a->!a.activityInfo.exported||a.activityInfo.packageName.equals(getPackageName()));
    apps.sort(new android.content.pm.ResolveInfo.DisplayNameComparator(pm));
    String[] names=new String[apps.size()];
    for(int i=0;i<apps.size();i++)names[i]=apps.get(i).loadLabel(pm).toString();
    new AlertDialog.Builder(this).setTitle("Open on tablet").setItems(names,(dialog,which)->{
        android.content.pm.ActivityInfo info=apps.get(which).activityInfo;
        launchOnPanel(new Intent(launcher).setClassName(info.packageName,info.name));
    }).setNegativeButton("Cancel",null).show();
 }
 Button guard;
 DecodeStats stats=new DecodeStats();
 void guardOptions(){
    boolean granted=android.provider.Settings.canDrawOverlays(this);
    AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Game Guard")
        .setMessage("Your phone stays unlocked. Game Guard uses Appear on top to block accidental touches and request minimum screen brightness during mirroring. It does not change your system brightness setting.\n\nOpen your game and tap the Game Guard Quick Settings tile. To exit, hold the phone screen for two seconds, turn off the tile, or stop sharing.\n\nThe power button still locks the phone and stops mirroring.")
        .setNegativeButton("Close",null);
    if(!granted)dialog.setPositiveButton("Allow overlay",(d,w)->{
        try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            android.net.Uri.parse("package:"+getPackageName())));}
        catch(RuntimeException e){Toast.makeText(this,"Find Appear on top in Android Settings.",Toast.LENGTH_LONG).show();}
    });
    else {
        if(Build.VERSION.SDK_INT>=33)dialog.setNeutralButton("Add tile",(d,w)->addTile());
        if(Host.connected)dialog.setPositiveButton("Start in 15 seconds",(d,w)->GameGuard.delay());
    }
    dialog.show();
 }
 @android.annotation.TargetApi(33)
 void addTile(){
    try{
        getSystemService(android.app.StatusBarManager.class).requestAddTileService(
            new ComponentName(this,GuardTile.class),"Game Guard",
            android.graphics.drawable.Icon.createWithResource(this,R.drawable.guard),
            getMainExecutor(),result->Toast.makeText(this,result==android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED?
                "Game Guard added":"Check your Quick Settings tiles. You can also use the 15-second timer.",Toast.LENGTH_LONG).show());
    }catch(RuntimeException e){Toast.makeText(this,"Add Game Guard from Quick Settings or use the timer.",Toast.LENGTH_LONG).show();}
 }
 boolean sendAudio;
 int width=1920,height=1080,bitrate=8000000;
 int mode,sourceW=16,sourceH=9;
 SurfaceView video;
 final String[] modes={"Full • stretch to screen","Zoom • crop edges","Fit • entire picture"};
 void resizeVideo(){
    if(video==null)return;
    float[] scale=ScreenScale.scales(mode,video.getWidth(),video.getHeight(),sourceW,sourceH,encoded);
    if(gpu!=null){video.setScaleX(1);video.setScaleY(1);gpu.resize(video.getWidth(),video.getHeight(),scale);return;}
    video.setScaleX(scale[0]);
    video.setScaleY(scale[1]);
 }
 void sizeFromPhone(Direct link,long packed){
    int w=(int)(packed>>>32),h=(int)packed;
    if(Wire.dimensions(w,h)==0)return;
    runOnUiThread(()->{
        if(socket!=link)return;
        sourceW=w;sourceH=h;
        resizeVideo();
    });
 }
 public void onCreate(Bundle b){super.onCreate(b);assisted=new AssistedLaunch(this);menu();}
 boolean tablet; volatile boolean resumed;
 volatile Startup attempt;
 Button primary;
 CheckBox audio;
 Spinner quality;
 LinearLayout options;
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView label(LinearLayout parent,String msg,int size,int color){
    TextView t=new TextView(this);
    t.setText(msg);t.setTextSize(size);t.setTextColor(color);
    t.setPadding(0,dp(6),0,dp(6));parent.addView(t);
    return t;
 }
 void menu(){
    tablet=getPreferences(MODE_PRIVATE).getBoolean("tablet",Startup.tablet(Build.MODEL,getResources().getConfiguration().smallestScreenWidthDp));
    ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xff0d161f);
    LinearLayout outer=new LinearLayout(this);outer.setGravity(Gravity.CENTER);scroll.addView(outer);
    LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(22),dp(18),dp(22),dp(18));
    outer.addView(box,new LinearLayout.LayoutParams(Math.min(dp(540),getResources().getDisplayMetrics().widthPixels),-2));
    label(box,"TABLINK USB     /     1.5 TEST",13,0xff67dfc5);
    label(box,tablet?"Tablet monitor":"Phone screen",30,0xffffffff);
    status=label(box,Host.state,16,0xffbed1df);
    primary=new Button(this);
    primary.setAllCaps(false);primary.setTextSize(20);primary.setMinHeight(dp(62));
    primary.setTextColor(0xff07201d);
    primary.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff74e2c8));
    box.addView(primary,new LinearLayout.LayoutParams(-1,-2));
    primary.setOnClickListener(v->{
        if(Host.active){stopService(new Intent(this,Host.class));return;}
        if(attempt!=null){cancelAttempt("Cancelled. Tap Connect to retry.");return;}
        if(!busy)begin();
    });
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    panelInfo=label(box,"",15,0xff74e2c8);
    second=new CheckBox(this);
    second.setText("Extend screen");
    second.setChecked(!tablet&&prefs.getBoolean("extend11",false));
    second.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("extend11",on).apply());
    box.addView(second);
    home=new Button(this);home.setOnClickListener(v->{
        if(assisted.usingGameDisplay()) {
            new AlertDialog.Builder(this).setTitle("Close game display?")
                    .setMessage("Save game progress first. This returns to the test picture.")
                    .setPositiveButton("Close display",(d,w)->assisted.cancel())
                    .setNegativeButton("Cancel",null).show();
        } else Host.home(!Host.panelVisible);
    });box.addView(home);
    probe=new Button(this);probe.setText("Test app launch");
    probe.setOnClickListener(v->launchOnPanel(new Intent(this,Welcome.class)));box.addView(probe);
    launch=new Button(this);launch.setText("Open app on tablet");launch.setOnClickListener(v->chooseApp());box.addView(launch);
    focusGame=new Button(this);
    focusGame.setText("Focus game • Xbox controller");
    focusGame.setOnClickListener(v->assisted.pad.focusGame());
    box.addView(focusGame);
    controller=new Button(this);
    controller.setOnClickListener(v->assisted.pad.toggle());
    box.addView(controller);
    testSound=new Button(this);testSound.setText("Test tablet sound");testSound.setOnClickListener(v->Host.requestTone=true);box.addView(testSound);
    if(!tablet){
        audio=new CheckBox(this);
        audio.setText("Send game and media audio");
        audio.setChecked(prefs.getBoolean("audio",false));
        audio.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("audio",on).apply());
        box.addView(audio);
        guard=new Button(this);
        guard.setAllCaps(false);
        guard.setOnClickListener(v->{
            if(GameGuard.pending()||GameGuard.enabled())GameGuard.toggle();
            else guardOptions();
        });
        box.addView(guard);
    }else{
        CheckBox sharp=new CheckBox(this);
        sharp.setText("GPU upscale + sharpen");
        sharp.setChecked(prefs.getBoolean("sharp",false));
        sharp.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("sharp",on).apply());
        box.addView(sharp);
    }
    Button settings=new Button(this,null,android.R.attr.borderlessButtonStyle);
    settings.setText("Settings");settings.setAllCaps(false);box.addView(settings);
    options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);box.addView(options);
    options.setVisibility(View.GONE);
    settings.setOnClickListener(v->{
        if(!busy&&!Host.active)options.setVisibility(options.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
    });
    if(!tablet){
        nativeShape=new CheckBox(this);
        nativeShape.setText("Extend at 16:10 • experimental");
        nativeShape.setChecked(prefs.getBoolean("nativeShape",false));
        nativeShape.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("nativeShape",on).apply());
        options.addView(nativeShape);
        label(options,"Extend uses standard HD by default. Try 16:10 after confirming the test picture.",14,0xffbed1df);
        label(options,"Video quality",15,0xffbed1df);
        quality=new Spinner(this);
        quality.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Balanced • 8 Mbps","Fast • 4 Mbps","Detail • 18 Mbps"}));
        quality.setSelection(prefs.getInt("quality",1));
        quality.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> a,View v,int pos,long id){prefs.edit().putInt("quality",pos).apply();}
            public void onNothingSelected(AdapterView<?> a){}
        });
        options.addView(quality);
    }else{
        CheckBox speaker=new CheckBox(this);
        speaker.setText("Prefer tablet speakers over headphones");
        speaker.setChecked(prefs.getBoolean("speaker",false));
        speaker.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("speaker",on).apply());
        options.addView(speaker);
        label(options,"Tap for Full, Zoom or Fit. Hold for decoder timing and audio status. Press Back to disconnect.",15,0xffbed1df);
    }
    Button swap=new Button(this);swap.setAllCaps(false);swap.setText(tablet?"Use as phone":"Use as tablet");
    swap.setOnClickListener(v->{
        if(busy||Host.active)return;
        prefs.edit().putBoolean("tablet",!tablet).apply();menu();
    });
    options.addView(swap);
    setContentView(scroll);updateAction();
 }
 void updateAction(){
    if(!tablet){
        audio.setEnabled(!Host.active&&!busy);
        guard.setVisibility(second.isChecked()||Host.panel>=0?View.GONE:View.VISIBLE);
        guard.setEnabled(!busy);
        String label=GameGuard.pending()?"Cancel Game Guard timer":GameGuard.enabled()?"Exit Game Guard":"Game Guard";
        if(!label.contentEquals(guard.getText()))guard.setText(label);
    }
    testSound.setVisibility(!tablet&&Host.connected?View.VISIBLE:View.GONE);
    int panel=Host.panel;
    boolean gaming=assisted.usingGameDisplay();
    launch.setVisibility(!tablet&&Host.active&&panel>0&&!gaming?View.VISIBLE:View.GONE);
    boolean live=!tablet&&Host.active&&panel>0;
    if(assisted.pad.stale(panel))assisted.cancel();
    if(Host.panelVisible)assisted.pad.stop();
    controller.setVisibility(live&&assisted.pad.available()&&!Host.panelVisible?View.VISIBLE:View.GONE);
    focusGame.setVisibility(controller.getVisibility());
    String padLabel=assisted.pad.enabled()?"Stop controller relay":"Try controller relay";
    if(!padLabel.contentEquals(controller.getText()))controller.setText(padLabel);
    second.setVisibility(tablet||Host.active?View.GONE:View.VISIBLE);
    second.setEnabled(!busy);
    home.setVisibility(live?View.VISIBLE:View.GONE);
    probe.setVisibility(live&&!gaming?View.VISIBLE:View.GONE);
    String toggle=gaming?"Close game display":Host.panelVisible?"Hide test picture":"Show test picture";
    if(!toggle.contentEquals(home.getText()))home.setText(toggle);
    panelInfo.setVisibility(live?View.VISIBLE:View.GONE);
    if(live){
        String focus=assisted.pad.available()&&!gaming?(hasWindowFocus()?"\nPhone has focus":"\nPhone released focus"):"";
        String line=Host.panelNote+focus+assisted.pad.status()+"\nEncoded frames: "+Host.frameCount;
        if(!line.contentEquals(panelInfo.getText()))panelInfo.setText(line);
    }
    String text=Host.active?"Stop sharing":attempt!=null?"Cancel":busy?"Starting…":"Connect";
    if(!text.contentEquals(primary.getText()))primary.setText(text);
 }
 void cancelAttempt(String message){
    attempt=null;busy=false;Host.state=message;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);updateAction();
 }
 void begin(){
    options.setVisibility(View.GONE);
    if(!tablet){
        int choice=quality.getSelectedItemPosition();boolean hd=choice!=1;
        width=hd?1920:1280;height=hd?1080:720;bitrate=choice==2?14000000:hd?8000000:4000000;
        independent=second.isChecked();
        if(choice==2)bitrate=18000000;
        if(independent&&nativeShape.isChecked()){
            width=choice==1?1280:choice==2?1920:1600;
            height=choice==1?800:choice==2?1200:1000;
        }
        sendAudio=audio.isChecked();
    }
    busy=true;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    Startup a=new Startup();attempt=a;updateAction();
    long end=SystemClock.elapsedRealtime()+90000;
    Host.state="Checking USB…";
    new Thread(()->{
        try{
            while(attempt==a){
                if(SystemClock.elapsedRealtime()>=end)throw new IOException("Timed out. Unlock both devices, reconnect the cable and tap Connect on both.");
                if(!resumed){Thread.sleep(200);continue;}
                Startup.Step step=Direct.prepare(this,a);
                if(attempt!=a)return;
                if(step==Startup.Step.READY){
                    ui.post(()->ready(a));return;
                }
                String line=step==Startup.Step.WAIT?"Waiting for USB. Tap Connect on the other device.":
                    step==Startup.Step.SWITCH?"Switching USB mode…":"Allow USB access to continue.";
                ui.post(()->{if(attempt==a)Host.state=line;});
                Thread.sleep(step==Startup.Step.SWITCH?700:300);
            }
        }catch(Exception e){ui.post(()->{if(attempt==a)cancelAttempt("USB • "+e.getMessage());});}
    },"TabLink-connect").start();
 }
 void ready(Startup a){
    if(attempt!=a)return;
    if(!resumed){ui.postDelayed(()->ready(a),250);return;}
    attempt=null;
    if(tablet){busy=false;monitor();return;}
    Host.state=independent&&!sendAudio?"Starting extended display…":"Approve screen sharing on this phone.";updateAction();
    if(sendAudio && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},7);
    else askShare();
 }
 void askShare(){
    if(independent&&!sendAudio){startLink(RESULT_OK,null);return;}
    startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),1);
 }
 @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
    super.onRequestPermissionsResult(request,permissions,results);
    if(request!=7)return;
    sendAudio=results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED;
    if(!sendAudio)audio.setChecked(false);
    if(!sendAudio)Toast.makeText(this,"Audio permission denied. Sharing video only.",Toast.LENGTH_LONG).show();
    askShare();
 }
 protected void onActivityResult(int r,int c,Intent d){super.onActivityResult(r,c,d);if(r!=1)return;
    if(c!=RESULT_OK||d==null){cancelAttempt("Screen sharing cancelled.");return;}
    startLink(c,d);
 }
 void startLink(int c,Intent d){
    busy=false;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    Host.state="Starting USB…";
    Intent service=new Intent(this,Host.class).putExtra("result",c).putExtra("w",width).putExtra("h",height).putExtra("b",bitrate).putExtra("audio",sendAudio).putExtra("independent",independent);
    if(d!=null)service.putExtra("data",d);
    try{startForegroundService(service);}catch(RuntimeException e){cancelAttempt("Could not start USB service • "+e);}
 }
 final Handler ui=new Handler(Looper.getMainLooper());
 final Runnable refresh=new Runnable(){
    public void run(){
        if(!watching)updateAction();
        if(!watching && !Host.state.contentEquals(status.getText()))status.setText(Host.state);
        Direct current=socket;
        if(watching && current!=null && SystemClock.elapsedRealtime()-current.last>48000){
            leave();Host.state="USB stalled. Reconnect and tap Connect on both devices.";
        }
        ui.postDelayed(this,300);
    }
 };
 protected void onResume(){super.onResume();resumed=true;refresh.run();}
 protected void onPause(){resumed=false;assisted.pad.stop();ui.removeCallbacks(refresh);super.onPause();}
 @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(assisted!=null && assisted.pad.forward(event))return true;
    return super.dispatchKeyEvent(event);
 }
 @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
    if(assisted!=null && assisted.pad.forward(event))return true;
    return super.dispatchGenericMotionEvent(event);
 }
 protected void onDestroy(){assisted.cancel();attempt=null;disconnect();super.onDestroy();}
 void monitor(){
    watching=true;
    gpu=null;encoded=16f/9f;
    filterOn=getPreferences(MODE_PRIVATE).getBoolean("sharp",false);
    audioState="No audio packets yet. Check Send game and media audio on the phone.";
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(5894);
    FrameLayout frame=new FrameLayout(this);
    SurfaceView view=new SurfaceView(this);
    frame.setBackgroundColor(0xff000000);
    video=view;
    sourceW=16;sourceH=9;
    mode=getPreferences(MODE_PRIVATE).getInt("scale",ScreenScale.FULL);
    view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob)->resizeVideo());
    frame.addView(view);
    overlay=new TextView(this);
    overlay.setTextSize(20);
    overlay.setGravity(Gravity.CENTER);
    overlay.setText("Waiting for phone over USB…");
    frame.addView(overlay);
    overlay.setContentDescription("Change picture size");
    overlay.setOnClickListener(v->{
        mode=(mode+1)%modes.length;
        resizeVideo();
        getPreferences(MODE_PRIVATE).edit().putInt("scale",mode).apply();
        Toast.makeText(this,modes[mode],Toast.LENGTH_SHORT).show();
    });
    overlay.setOnLongClickListener(v->{
        Toast.makeText(this,stats.summary()+"\n"+audioState,Toast.LENGTH_LONG).show();return true;
    });
    view.getHolder().addCallback(new SurfaceHolder.Callback(){
        private Direct owned;
        public void surfaceCreated(SurfaceHolder h){
            if(!watching || !view.isAttachedToWindow())return;
            disconnect();
            Direct session=new Direct();
            owned=session; socket=session;
            Surface surface=h.getSurface();
            stats=new DecodeStats();
            new Thread(()->receive(session,surface)).start();
        }
        public void surfaceChanged(SurfaceHolder h,int f,int w,int z){
            if(view==video)resizeVideo();
        }
        public void surfaceDestroyed(SurfaceHolder h){
            if(owned!=null && socket==owned)disconnect();
            owned=null;
        }
    });
    setContentView(frame);
 }
 void disconnect(){
    Direct old=socket;
    socket=null;
    if(old!=null)new Thread(old::close).start();
 }
 void leave(){
    disconnect();
    watching=false;video=null;gpu=null;Host.state="Disconnected. Tap Connect on both devices.";
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(0);
    menu();
 }
 void progress(Direct s,String msg){
    runOnUiThread(()->{if(socket==s)overlay.setText(msg);});
 }
 void receive(Direct s,Surface surface){
    final DecodeStats meter=stats;
    MediaCodec decoder=null;
    SoundPipe playback=null;
    Upscale filter=null;
    Thread rendering=null;
    java.util.concurrent.atomic.AtomicBoolean shown=new java.util.concurrent.atomic.AtomicBoolean();
    java.util.concurrent.atomic.AtomicReference<Exception> failure=new java.util.concurrent.atomic.AtomicReference<>();
    String stage="Opening USB";
    try(Direct session=s){
        try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}catch(SecurityException ignored){}
        s.open(this);
        stage="Waiting for phone • Check Connect and screen permission";
        s.ready(true);
        stage="Waiting for phone header";
        long id=Wire.AUDIO_PEER | (new java.security.SecureRandom().nextLong() & 0xffffffffffL) | 1L;
        Wire.hello(s.out,id);
        DataInputStream in=s.in;
        int[] size=Wire.readHeader(in,id);
        int w=size[0],h=size[1];
        stage="Decoder setup";
        decoder=MediaCodec.createDecoderByType("video/avc");
        MediaFormat format=MediaFormat.createVideoFormat("video/avc",w,h);
        format.setInteger(MediaFormat.KEY_PRIORITY,0);
        if(Build.VERSION.SDK_INT>=30 && decoder.getCodecInfo().getCapabilitiesForType("video/avc")
             .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency))
            format.setInteger(MediaFormat.KEY_LOW_LATENCY,1);
        Surface target=surface;
        if(filterOn){
            filter=new Upscale();
            filter.failed=()->{failure.set(new IOException("GPU output failed. Turn off GPU upscale and reconnect."));s.close();};
            try{target=filter.start(surface,w,h);}
            catch(Exception e){
                filter.close();filter=null;
                runOnUiThread(()->Toast.makeText(this,"GPU unavailable. Using direct display.",Toast.LENGTH_SHORT).show());
            }
        }
        final Upscale selected=filter;
        runOnUiThread(()->{
            if(socket==s){encoded=(float)w/h;sourceW=w;sourceH=h;gpu=selected;resizeVideo();}
        });
        decoder.configure(format,target,null,0);
        decoder.start();
        decoder.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT);
        progress(s,"Paired. Waiting for video…");
        final MediaCodec codec=decoder;
        rendering=new Thread(()->{
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}catch(SecurityException ignored){}
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            try{
                while(!Thread.currentThread().isInterrupted()&&socket==s){
                    int o=codec.dequeueOutputBuffer(info,5000);
                    if(o<0)continue;
                    // Drop only already decoded pictures. H.264 reference frames still reach the decoder.
                    int latest=-1;long latestPts=0;
                    for(int count=0;count<6;count++){
                        boolean valid=(info.flags & (MediaCodec.BUFFER_FLAG_CODEC_CONFIG|MediaCodec.BUFFER_FLAG_END_OF_STREAM))==0;
                        if(valid){
                            if(latest>=0){codec.releaseOutputBuffer(latest,false);meter.output(latestPts,System.nanoTime(),true);}
                            latest=o;latestPts=info.presentationTimeUs;
                        }else codec.releaseOutputBuffer(o,false);
                        if(count==5)break;
                        o=codec.dequeueOutputBuffer(info,0);
                        if(o<0)break;
                    }
                    if(latest<0)continue;
                    meter.output(latestPts,System.nanoTime(),false);
                    codec.releaseOutputBuffer(latest,true);
                    if(!shown.getAndSet(true))progress(s,"");
                }
            }catch(Exception e){failure.set(e);s.close();}
        },"TabLink-render");
        rendering.start();
        Wire.Scratch storage=new Wire.Scratch();
        String panelStatus="";
        boolean received=false;long lastSound=0,firstAudio=0;boolean silentNotice=false;
        long start=SystemClock.elapsedRealtime();
        while(socket==s){
            stage=received?"Reading video":"Waiting for first video packet";
            Wire packet=new Wire(in,id,storage);
            if(packet.flags==Wire.PANEL_NOTE || packet.flags==Wire.PANEL_ERROR){
                panelStatus=new String(packet.data,0,packet.length,java.nio.charset.StandardCharsets.UTF_8);
                if(packet.flags==Wire.PANEL_ERROR)throw new IOException(panelStatus);
                if(!shown.get())progress(s,"Extended display • waiting for video\n"+panelStatus);
                continue;
            }
            if(packet.flags==Wire.AUDIO){
                if(playback==null){
                    playback=new SoundPipe(error->runOnUiThread(()->{
                        if(socket==s){audioState=error;Toast.makeText(this,error,Toast.LENGTH_LONG).show();}
                    }));
                    playback.play(getApplicationContext(),getPreferences(MODE_PRIVATE).getBoolean("speaker",false));
                }
                long now=SystemClock.elapsedRealtime();
                if(firstAudio==0)firstAudio=now;
                if(packet.pts==1)audioState="USB sound check received. Check tablet media volume.";
                else if(AudioProbe.audible(packet.data)){
                    lastSound=now;audioState="Game or media audio is reaching the tablet.";
                }else if(now-Math.max(lastSound,firstAudio)>4500){
                    audioState="Phone is sending silence. Check game volume or playback capture restrictions.";
                    if(!silentNotice){
                        silentNotice=true;
                        runOnUiThread(()->{if(socket==s)Toast.makeText(this,"Silent audio. Hold picture for status.",Toast.LENGTH_SHORT).show();});
                    }
                }
                playback.offer(packet.data);
                if(!shown.get()&&SystemClock.elapsedRealtime()-start>15000)
                    throw new IOException("Audio connected but no video. Try 720p.");
                continue;
            }
            if(packet.flags==Wire.AUDIO_FAILED){
                audioState="Phone capture failed. Check recording permission.";
                runOnUiThread(()->Toast.makeText(this,"Phone audio unavailable. Video continues.",Toast.LENGTH_LONG).show());
                continue;
            }
            if(packet.length==0 && packet.flags==Wire.GEOMETRY){
                sizeFromPhone(s,packet.pts);
                continue;
            }
            stage="Decoder input";
            if(packet.length>0){
                int idx;
                long until=SystemClock.elapsedRealtime()+3000;
                while((idx=decoder.dequeueInputBuffer(10000))<0){
                    if(socket!=s)return;
                    if(failure.get()!=null)throw failure.get();
                    if(SystemClock.elapsedRealtime()>until)throw new IOException("Decoder input stalled");
                }
                java.nio.ByteBuffer buf=decoder.getInputBuffer(idx);
                buf.clear();
                if(buf.remaining()<packet.length)throw new IOException("Frame exceeds decoder capacity. Try 720p.");
                buf.put(packet.data,0,packet.length);
                if((packet.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)meter.submit(packet.pts,System.nanoTime());
                decoder.queueInputBuffer(idx,0,packet.length,packet.pts,packet.flags);
                if((packet.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)received=true;
            }
            stage="Decoder output";
            if(failure.get()!=null)throw failure.get();
            if(!shown.get()&&SystemClock.elapsedRealtime()-start>15000){
                stage=received?"Video arrived but decoder returned no picture":"Connected but no encoded frames";
                throw new IOException(panelStatus.isEmpty()?"Check host status":panelStatus);
            }
        }
    }catch(Exception e){
        String message=failure.get()!=null?"Decoder output\n"+failure.get():stage+"\n"+e;
        runOnUiThread(()->{
            if(socket!=s||isFinishing()||isDestroyed())return;
            leave();
            new AlertDialog.Builder(this).setTitle("TabLink USB 1.5 Test").setMessage(message).setPositiveButton("OK",null).show();
        });
    }finally{
        if(playback!=null)playback.close();
        if(rendering!=null){
            rendering.interrupt();
            try{rendering.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
        if(decoder!=null)try{decoder.release();}catch(RuntimeException e){android.util.Log.w("TabLink","Decoder cleanup",e);}
        if(filter!=null)filter.close();}
 }
 @Override public void onBackPressed(){if(watching)leave();else if(attempt!=null)cancelAttempt("Cancelled.");else super.onBackPressed();}
}
