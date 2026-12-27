package com.tablink;
import android.app.*;import android.os.*;import android.content.*;import android.media.*;import android.media.projection.*;import android.view.*;import android.widget.*;import java.net.*;import java.io.*;
public class Main extends Activity {
 volatile Direct socket;
 TextView status,overlay;
 boolean watching,busy;
 boolean preparingLauncher,waitingForManager;
 private final Runnable checkManager = () -> {
    if(!waitingForManager || !this.resumed)return;
    waitingForManager=false;
    if(rikka.shizuku.Shizuku.pingBinder())this.assisted.prepare();
    else launcherPrepared("Shizuku is still stopped. Continuing with standard USB.");
 };
 Button dex,launch,testSound,controller,focusGame;
 boolean independent,filterOn;
 CheckBox second;
 Button home,probe;
 Spinner shape;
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
    dexStopped=true;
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
 Button guard,dim;
 private CheckBox saver;
 // One automatic start each time Shizuku becomes available; one automatic blackout per connection.
 private long manualDexUntil;
 private boolean dexTried,dexStopped,blackedOnce;
 private String lockStatus="";
 void checkLockSupport(int launchId,boolean tabletAwake){
    lockStatus="";
    if(!getPreferences(MODE_PRIVATE).getBoolean("separateLock",false))return;
    android.hardware.display.DisplayManager manager=getSystemService(android.hardware.display.DisplayManager.class);
    Display display=manager.getDisplay(launchId);
    // Display.FLAG_ALWAYS_UNLOCKED is bit 9, distinct from the creation flag.
    boolean supported=display!=null && (display.getFlags() & (1<<9))!=0;
    lockStatus=!supported?"\nSeparate lock unavailable • use blackout":
        tabletAwake?"\nTablet wake lock acquired • test with side button":"\nIndependent lock allowed • tablet wake lock unavailable";
    Toast.makeText(this,lockStatus.trim(),Toast.LENGTH_LONG).show();
 }
 void desktopStarted(){
    if(blackedOnce||!resumed)return;
    blackedOnce=true;
    blackout(true);
 }
 // One automatic connection per plug-in, so Stop and Cancel are respected.
 private boolean autoConnected;
 private void autoConnect(){
    android.hardware.usb.UsbManager usb=getSystemService(android.hardware.usb.UsbManager.class);
    boolean plugged=Direct.accessory(usb)!=null;
    for(android.hardware.usb.UsbDevice device:usb.getDeviceList().values())
        plugged|=Direct.aoa(device)||device.getVendorId()==0x04e8;
    // The accessory switch drops the device for a moment. That is not a new plug-in.
    if(!plugged){
        if(!busy&&!Host.active&&attempt==null)autoConnected=false;
        return;
    }
    if(autoConnected||!resumed||busy||watching||Host.active||attempt!=null||preparingLauncher)return;
    autoConnected=true;
    begin();
 }
 private void autoDex(boolean live){
    if(!live){manualDexUntil=0;dexTried=dexStopped=blackedOnce=false;lockStatus="";return;}
    if(manualDexUntil!=0 && SystemClock.elapsedRealtime()>=manualDexUntil){
        manualDexUntil=0;
        Toast.makeText(this,"Check Shizuku, Wireless debugging and your key",Toast.LENGTH_LONG).show();
    }
    if(dexStopped||!resumed||manualDexUntil==0&&!getPreferences(MODE_PRIVATE).getBoolean("autoDex",true))return;
    boolean shizuku=rikka.shizuku.Shizuku.pingBinder();
    if(!shizuku){
        dexTried=false;
        long now=SystemClock.elapsedRealtime();
        if(!startingShizuku && !startFailed && now>=nextShizukuStart && getPreferences(MODE_PRIVATE).getBoolean("prepareShizuku",true)){
            nextShizukuStart=now+30000;
            requestShizuku();
        }
        return;
    }
    managerStart.ready();
    startFailed=false;
    if(dexTried||!Host.connected||assisted.busy()||assisted.usingGameDisplay())return;
    manualDexUntil=0;
    dexTried=true;
    assisted.desktop(Host.panel);
 }
 private View black;
 /** Keeps the phone awake for the stream while its screen draws black at minimum brightness. */
 private void blackout(boolean on){
    if(on==(black!=null))return;
    WindowManager.LayoutParams params=getWindow().getAttributes();
    if(on){
        TextView cover=new TextView(this);
        cover.setText("Hold to wake");cover.setTextColor(0xff333333);cover.setGravity(Gravity.CENTER);
        cover.setBackgroundColor(0xff000000);
        cover.setClickable(true);
        cover.setOnLongClickListener(v->{blackout(false);return true;});
        black=cover;
        addContentView(cover,new android.view.ViewGroup.LayoutParams(-1,-1));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        params.screenBrightness=.01f;
    }else{
        ((android.view.ViewGroup)black.getParent()).removeView(black);
        black=null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(0);
        params.screenBrightness=WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    }
    getWindow().setAttributes(params);
 }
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
 private PhoneControls phoneControls;
 private int audioPanel;
 private int selectedQuality,selectedShape;
 private Button settings;
 private volatile String streamInfo="";
 private volatile SoundPipe speakerOutput;
 private volatile long lastAudioPacket;
 private volatile String videoStats="";

 private volatile int shadowMode;
 private int savedShadow(){
    int saved=getPreferences(MODE_PRIVATE).getInt("shadows",1);
    return saved>=0&&saved<Upscale.MODES.length?saved:1;
 }
 private void shadowControls(){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    boolean live=gpu!=null;
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Shadow detail")
        .setSingleChoiceItems(Upscale.MODES,savedShadow(),(d,index)->{
            prefs.edit().putInt("shadows",index).apply();
            shadowMode=index;
            if(gpu!=null)gpu.shadows(index);
        })
        .setPositiveButton("Done",null).create();
    LinearLayout strip=new LinearLayout(this);
    strip.setOrientation(LinearLayout.VERTICAL);
    strip.setPadding(dp(20),0,dp(20),0);
    if(live){
        label(strip,"Tablet reference • black to dark gray",13,0xffbed1df);
        LinearLayout steps=new LinearLayout(this);
        for(int value:new int[]{0,6,12,18,24,32,44}){
            View tile=new View(this);
            tile.setBackgroundColor(android.graphics.Color.rgb(value,value,value));
            steps.addView(tile,new LinearLayout.LayoutParams(0,dp(24),1));
        }
        strip.addView(steps);
    }else{
        label(strip,prefs.getBoolean("safeDecoder",false)?
            "Compatibility mode skips this filter. Turn it off and reconnect.":
            "Direct display active. Reconnect to apply shadow cleanup.",14,0xffbed1df);
    }
    dialog.setView(strip);
    dialog.show();
    Window win=dialog.getWindow();
    if(win!=null){
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        win.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        win.setLayout(Math.min(dp(340),getResources().getDisplayMetrics().widthPixels),-2);
    }
 }

 private void tabletDetails(){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    boolean speaker=prefs.getBoolean("speaker",false);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("USB stream")
            .setMessage("Checking stream…")
            .setPositiveButton("Done",null)
            .setNeutralButton(speaker?"Use system output":"Use tablet speakers",(d,w)->{
                prefs.edit().putBoolean("speaker",!speaker).apply();
                SoundPipe output=speakerOutput;
                if(output!=null)output.preferSpeaker(!speaker);
            }).show();
    Runnable refreshDetails=new Runnable(){
        public void run(){
            if(!dialog.isShowing())return;
            if(!watching){dialog.dismiss();return;}
            SoundPipe output=speakerOutput;
            String info=audioState;
            if(lastAudioPacket>0 && SystemClock.elapsedRealtime()-lastAudioPacket>2000
                    && output!=null && !output.stopped())info="No recent audio. Tap Enable audio on the phone.";
            dialog.setMessage(streamInfo+"\n"+(gpu==null?"Direct display":"Shadows • "+Upscale.MODES[shadowMode])+"\n"+videoStats+"\n"+stats.summary()+"\n\n"
                    +info+(output==null?"":"\n"+output.route()));
            ui.postDelayed(this,500);
        }
    };
    refreshDetails.run();
 }

 void rememberGame(ComponentName target){
    getPreferences(MODE_PRIVATE).edit().putString("lastGame",target.flattenToString()).apply();
    if(phoneControls!=null)phoneControls.loadGame();
 }

 private Spinner preference(LinearLayout box,String key,String[] values,int initial){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    Spinner spinner=new Spinner(this);
    spinner.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,values));
    int saved=prefs.getInt(key,initial);
    spinner.setSelection(saved>=0 && saved<values.length?saved:initial);
    spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
        public void onItemSelected(AdapterView<?> parent,View view,int index,long id){
            prefs.edit().putInt(key,index).apply();
        }
        public void onNothingSelected(AdapterView<?> parent){}
    });
    box.addView(spinner,new LinearLayout.LayoutParams(-1,dp(48)));
    return spinner;
 }

 void requestLiveAudio(){
    if(!Host.connected)return;
    audioPanel=Host.panel;
    if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
        requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},8);
        return;
    }
    approveAudio();
 }

 private void approveAudio(){
    if(!Host.connected||Host.panel!=audioPanel)return;
    if(audioPanel>0)startActivityForResult(capturePrompt(true),2);
    else Host.enableAudio(audioPanel,RESULT_OK,null);
 }

 private Intent capturePrompt(boolean forExtendedAudio){
    MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
    if(forExtendedAudio && Build.VERSION.SDK_INT>=34)
        return manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay());
    return manager.createScreenCaptureIntent();
 }

 private boolean nativeDecoder(){
    try{
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(metrics);
        int w=Math.max(metrics.widthPixels,metrics.heightPixels);
        int h=Math.min(metrics.widthPixels,metrics.heightPixels);
        return w>=1920 && h>=1200 && Math.abs((float)w/h-1.6f)<0.03f
                && VideoDecoder.native60();
    }catch(RuntimeException unavailable){return false;}
 }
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
 public void onCreate(Bundle b){super.onCreate(b);assisted=new AssistedLaunch(this);menu();if(b==null&&!Host.active)Updater.check(this,false);}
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
    label(box,"TABLINK USB     /     1.18",13,0xff67dfc5);
    label(box,tablet?"Tablet monitor":"Phone screen",30,0xffffffff);
    status=label(box,Host.state,16,0xffbed1df);
    primary=new Button(this);
    primary.setAllCaps(false);primary.setTextSize(20);primary.setMinHeight(dp(62));
    primary.setTextColor(0xff07201d);
    primary.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff74e2c8));
    box.addView(primary,new LinearLayout.LayoutParams(-1,-2));
    primary.setOnClickListener(v->{
        if(Host.active){stopShizukuWait();assisted.reset();stopService(new Intent(this,Host.class));return;}
        if(preparingLauncher){cancelAttempt("Connection cancelled.");return;}
        if(attempt!=null){cancelAttempt("Cancelled. Tap Connect to retry.");return;}
        if(!busy)begin();
    });
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    panelInfo=label(box,"",15,0xff74e2c8);
    second=new CheckBox(this);
    second.setText("Extend screen");
    second.setChecked(!tablet&&prefs.getBoolean("extend11",true));
    second.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean("extend11",on).apply();if(on)startOnOpen();});
    box.addView(second);
    phoneControls=tablet?null:new PhoneControls(this,box);
    dex=new Button(this);dex.setText("Start DeX on tablet");dex.setOnClickListener(v->{
        dexStopped=false;
        if(rikka.shizuku.Shizuku.pingBinder())assisted.desktop(Host.panel);
        else if(requestShizuku()){
            dexTried=false;
            manualDexUntil=SystemClock.elapsedRealtime()+Startup.ManagerStart.WAIT_MS+1000;
            nextShizukuStart=manualDexUntil+10000;
            Toast.makeText(this,"Starting Shizuku…",Toast.LENGTH_SHORT).show();
        }
        else if(phoneControls!=null)phoneControls.openShizuku();
    });box.addView(dex);
    launch=new Button(this);launch.setText("Open app on tablet");launch.setOnClickListener(v->chooseApp());box.addView(launch);
    focusGame=new Button(this);
    focusGame.setText("Focus game • Xbox controller");
    focusGame.setOnClickListener(v->assisted.pad.focusGame());
    box.addView(focusGame);
    controller=new Button(this);
    controller.setOnClickListener(v->assisted.pad.toggle());
    box.addView(controller);
    testSound=new Button(this);testSound.setText("Test tablet sound");testSound.setOnClickListener(v->Host.requestTone=true);box.addView(testSound);
    home=new Button(this);home.setOnClickListener(v->{
        if(assisted.usingGameDisplay()) {
            new AlertDialog.Builder(this).setTitle("Close tablet display?")
                    .setOnKeyListener((dialog,key,event)->blockPad(event))
                    .setMessage("Save game progress first. This returns to the test picture.")
                    .setPositiveButton("Close display",(d,w)->{dexStopped=true;assisted.cancel();})
                    .setNegativeButton("Cancel",null).show();
        } else Host.home(!Host.panelVisible);
    });box.addView(home);
    probe=new Button(this);probe.setText("Test app launch");
    probe.setOnClickListener(v->launchOnPanel(new Intent(this,Welcome.class)));box.addView(probe);
    if(!tablet){
        audio=new CheckBox(this);
        audio.setText("Send game and media audio");
        audio.setChecked(prefs.getBoolean("audio",true));
        audio.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("audio",on).apply());
        box.addView(audio);
        quality=preference(box,"quality",VideoProfile.QUALITY,VideoProfile.DEFAULT);
        CheckBox saver=new CheckBox(this);
        saver.setText("Battery saver • 30 fps, lower bitrate");
        saver.setChecked(prefs.getBoolean("saver",false));
        saver.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("saver",on).apply());
        box.addView(saver);
        this.saver=saver;
        dim=new Button(this);dim.setAllCaps(false);dim.setText("Black out phone screen • saves battery");
        dim.setOnClickListener(v->blackout(true));
        box.addView(dim);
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
    settings=new Button(this,null,android.R.attr.borderlessButtonStyle);
    settings.setText("Settings");settings.setAllCaps(false);box.addView(settings);
    options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);box.addView(options);
    options.setVisibility(View.GONE);
    settings.setOnClickListener(v->{
        if(!busy&&!Host.active)options.setVisibility(options.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
    });
    if(!tablet){
        CheckBox opening=new CheckBox(this);
        opening.setText("Start Shizuku when TabLink opens");
        opening.setChecked(prefs.getBoolean("startOnOpen",prefs.getBoolean("prepareShizuku",true)));
        opening.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean("startOnOpen",on).apply();
            if(on)startOnOpen();
        });
        options.addView(opening);
        CheckBox auto=new CheckBox(this);
        auto.setText("Prepare Shizuku on Connect • Extend");
        auto.setChecked(prefs.getBoolean("prepareShizuku",true));
        auto.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("prepareShizuku",on).apply());
        options.addView(auto);
        Button key=new Button(this);key.setAllCaps(false);key.setText("Shizuku auto-start key");
        key.setOnClickListener(v->ShizukuStart.edit(this));
        options.addView(key);
        startupInfo=label(options,"",14,0xffbed1df);
        Button manager=new Button(this);
        manager.setAllCaps(false);
        manager.setText("Open Shizuku for boot settings");
        manager.setOnClickListener(v->phoneControls.openShizuku());
        options.addView(manager);
        refreshStartupStatus();
        CheckBox startDex=new CheckBox(this);
        startDex.setText("Start DeX automatically and black out this screen");
        startDex.setChecked(prefs.getBoolean("autoDex",true));
        startDex.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("autoDex",on).apply());
        options.addView(startDex);
        CheckBox separateLock=new CheckBox(this);
        separateLock.setText("Keep tablet active when phone locks");
        separateLock.setChecked(prefs.getBoolean("separateLock",false));
        separateLock.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("separateLock",on).apply());
        options.addView(separateLock);
        label(options,"DeX and Game display stay accessible on the tablet while the phone is locked. Android may stop shared audio. Applies on the next launch.",14,0xffbed1df);
        label(options,"Extended display size",15,0xffbed1df);
        shape=preference(options,"shape",VideoProfile.SHAPE,VideoProfile.AUTO);
        label(options,"Auto selects 1920 × 1200 on compatible tablets with Sharp or Maximum. Select 16:9 for 1080p.",14,0xffbed1df);
    }else{
        label(options,"Shadow detail • reduce grain in dark areas",15,0xffbed1df);
        preference(options,"shadows",Upscale.MODES,1);
        label(options,"Off with sharpening disabled uses direct display for the lowest latency. Compatibility mode skips shadow cleanup.",13,0xffbed1df);
        CheckBox compatible=new CheckBox(this);
        compatible.setText("Compatibility mode • standard decoder, 1080p with Auto");
        compatible.setChecked(prefs.getBoolean("safeDecoder",false));
        compatible.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("safeDecoder",on).apply());
        options.addView(compatible);
        CheckBox speaker=new CheckBox(this);
        speaker.setText("Prefer tablet speakers over headphones");
        speaker.setChecked(prefs.getBoolean("speaker",false));
        speaker.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("speaker",on).apply());
        options.addView(speaker);
        label(options,"Touches control DeX or the game display. Tap ⋮ to adjust shadows, size and stream details. Press Back to disconnect.",15,0xffbed1df);
    }
    Button swap=new Button(this);swap.setAllCaps(false);swap.setText(tablet?"Use as phone":"Use as tablet");
    swap.setOnClickListener(v->{
        if(busy||Host.active)return;
        prefs.edit().putBoolean("tablet",!tablet).apply();menu();
    });
    options.addView(swap);
    Button update=new Button(this);update.setAllCaps(false);update.setText("Check for updates");
    update.setOnClickListener(v->Updater.check(this,true));
    options.addView(update);
    setContentView(scroll);updateAction();
 }
 void updateAction(){
    if(!tablet){
        audio.setEnabled(!Host.active&&!busy);
        audio.setVisibility(Host.active?View.GONE:View.VISIBLE);
        quality.setVisibility(Host.active?View.GONE:View.VISIBLE);
        quality.setEnabled(!busy);
        guard.setVisibility(second.isChecked()||Host.panel>=0?View.GONE:View.VISIBLE);
        guard.setEnabled(!busy);
        String label=GameGuard.pending()?"Cancel Game Guard timer":GameGuard.enabled()?"Exit Game Guard":"Game Guard";
        if(!label.contentEquals(guard.getText()))guard.setText(label);
    }
    settings.setVisibility(Host.active||busy?View.GONE:View.VISIBLE);
    testSound.setVisibility(!tablet&&Host.connected?View.VISIBLE:View.GONE);
    int panel=Host.panel;
    boolean gaming=assisted.usingGameDisplay();
    launch.setVisibility(!tablet&&Host.active&&panel>0&&!gaming?View.VISIBLE:View.GONE);
    boolean live=!tablet&&Host.active&&panel>0;
    if(!live)blackout(false);
    if(!tablet)autoDex(live);
    if(Host.active)autoConnected=true;
    if(!tablet){
        dim.setVisibility(live?View.VISIBLE:View.GONE);
        saver.setVisibility(Host.active?View.GONE:View.VISIBLE);
        saver.setEnabled(!busy);
    }
    dex.setVisibility(live&&!gaming?View.VISIBLE:View.GONE);
    if(phoneControls!=null)phoneControls.refresh(live,gaming);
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
    String toggle=gaming?"Close tablet display":Host.panelVisible?"Hide test picture":"Show test picture";
    if(!toggle.contentEquals(home.getText()))home.setText(toggle);
    panelInfo.setVisibility(live?View.VISIBLE:View.GONE);
    if(live){
        String focus=assisted.pad.available()&&!gaming?(hasWindowFocus()?"\nPhone has focus":"\nPhone released focus"):"";
        String line=Host.panelNote+focus+(gaming?lockStatus:"")+assisted.pad.status()+"\nEncoded frames: "+Host.frameCount;
        if(!line.contentEquals(panelInfo.getText()))panelInfo.setText(line);
    }
    String text=Host.active?"Stop sharing":attempt!=null||preparingLauncher?"Cancel":busy?"Starting…":"Connect";
    if(!text.contentEquals(primary.getText()))primary.setText(text);
 }
 void cancelAttempt(String message){
    preparingLauncher=waitingForManager=false;
    ui.removeCallbacks(checkManager);stopShizukuWait();
    assisted.reset();
    attempt=null;busy=false;Host.state=message;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);updateAction();
 }
 void begin(){
    startFailed=false;
    options.setVisibility(View.GONE);
    if(!tablet){
        selectedQuality=quality.getSelectedItemPosition();
        selectedShape=shape.getSelectedItemPosition();
        independent=second.isChecked();
        sendAudio=audio.isChecked();
    }
    busy=true;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if(!tablet && independent && getPreferences(MODE_PRIVATE).getBoolean("prepareShizuku",true)){
        preparingLauncher=true;
        Host.state="Preparing Shizuku for Game display…";
        updateAction();
        if(rikka.shizuku.Shizuku.pingBinder()){
            assisted.prepare();
        }else if(requestShizuku()){
            // Accessory negotiation and manager startup are independent.
            launcherPrepared("");
        }else if(getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api")!=null){
            waitingForManager=true;
            Host.state="Start Shizuku, then return here to continue.";
            Toast.makeText(this,Host.state,Toast.LENGTH_LONG).show();
            if(!phoneControls.openShizuku())launcherPrepared("Continuing with standard USB.");
        }else launcherPrepared("Shizuku is unavailable. Continuing with standard USB.");
        return;
    }
    connectUsb();
 }
 private TextView startupInfo;
 private static final Startup.ManagerStart managerStart=new Startup.ManagerStart();
 private long nextShizukuStart;
 void automationChanged(){
    stopShizukuWait();
    managerStart.ready();
    startFailed=false;
    nextShizukuStart=0;
    refreshStartupStatus();
 }
 void refreshStartupStatus(){
    if(!tablet&&startupInfo!=null)startupInfo.setText(ShizukuStart.startupStatus(this));
 }
 private void startOnOpen(){
    if(tablet||!resumed||waitingForManager||busy||Host.active||startingShizuku)return;
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    boolean enabled=prefs.getBoolean("startOnOpen",prefs.getBoolean("prepareShizuku",true));
    if(!Startup.ManagerStart.onOpen(tablet,second.isChecked(),enabled,ShizukuStart.configured(this)))return;
    if(!rikka.shizuku.Shizuku.pingBinder())requestShizuku();
    else managerStart.ready();
 }
 boolean startingShizuku, startFailed;
 void stopShizukuWait(){
    ui.removeCallbacks(pollShizuku);
    startingShizuku=false;
 }
 boolean requestShizuku(){
    if(startingShizuku)return true;
    long now=SystemClock.elapsedRealtime();
    if(!managerStart.pending(now)){
        if(!ShizukuStart.send(this))return false;
        managerStart.sent(now);
    }
    nextShizukuStart=now+Startup.ManagerStart.WAIT_MS;
    startingShizuku=true;
    startFailed=false;
    ui.postDelayed(pollShizuku,500);
    return true;
 }
 private final Runnable pollShizuku=new Runnable(){
    public void run(){
        if(!startingShizuku||isDestroyed()||isFinishing())return;
        if(rikka.shizuku.Shizuku.pingBinder()){
            managerStart.ready();
            stopShizukuWait();
            if(!Host.active&&!busy)Toast.makeText(Main.this,"Shizuku running",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!managerStart.pending(SystemClock.elapsedRealtime())){
            stopShizukuWait();
            startFailed=true;
            manualDexUntil=0;
            Toast.makeText(Main.this,ShizukuStart.help(Main.this),Toast.LENGTH_LONG).show();
            return;
        }
        ui.postDelayed(this,500);
    }
 };

 void launcherPrepared(String error){
    if(!preparingLauncher || isFinishing() || isDestroyed())return;
    preparingLauncher=waitingForManager=false;
    if(!error.isEmpty())Toast.makeText(this,error,Toast.LENGTH_LONG).show();
    connectUsb();
 }
 private void connectUsb(){
    Startup a=new Startup();attempt=a;updateAction();
    Host.state="Checking USB…";
    new Thread(()->{
        try{
            long remaining=90000;
            long tick=SystemClock.elapsedRealtime();
            while(attempt==a){
                long now=SystemClock.elapsedRealtime();
                if(resumed)remaining-=now-tick;
                tick=now;
                if(remaining<=0)throw new IOException("Timed out. "+a.status());
                if(!resumed){Thread.sleep(200);continue;}
                Startup.Step step=Direct.prepare(this,a);
                if(attempt!=a)return;
                if(step==Startup.Step.READY){
                    ui.post(()->ready(a));return;
                }
                String line=step==Startup.Step.WAIT?Direct.waitingStatus(this,a):a.status();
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
    startActivityForResult(capturePrompt(independent),1);
 }
 @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
    super.onRequestPermissionsResult(request,permissions,results);
    if(request==8){
        if(results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED)approveAudio();
        else Toast.makeText(this,"Recording permission is needed for game audio.",Toast.LENGTH_LONG).show();
        return;
    }
    if(request!=7)return;
    sendAudio=results.length>0 && results[0]==android.content.pm.PackageManager.PERMISSION_GRANTED;
    if(!sendAudio)audio.setChecked(false);
    if(!sendAudio)Toast.makeText(this,"Audio permission denied. Sharing video only.",Toast.LENGTH_LONG).show();
    askShare();
 }
 protected void onActivityResult(int r,int c,Intent d){
    super.onActivityResult(r,c,d);
    if(r==2){
        if(c==RESULT_OK && d!=null)Host.enableAudio(audioPanel,c,d);
        return;
    }
    if(r!=1)return;
    if(c!=RESULT_OK||d==null){
        if(independent){
            sendAudio=false;
            Toast.makeText(this,"Audio cancelled. You can enable it during play.",Toast.LENGTH_LONG).show();
            startLink(RESULT_OK,null);
        }else cancelAttempt("Screen sharing cancelled.");
        return;
    }
    startLink(c,d);
 }
 void startLink(int c,Intent d){
    busy=false;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    Host.state="Starting USB…";
    Intent service=new Intent(this,Host.class).putExtra("result",c)
            .putExtra("saver",getPreferences(MODE_PRIVATE).getBoolean("saver",false))
            .putExtra("quality",getPreferences(MODE_PRIVATE).getBoolean("saver",false)?0:selectedQuality).putExtra("shape",selectedShape)
            .putExtra("audio",sendAudio).putExtra("independent",independent);
    if(d!=null)service.putExtra("data",d);
    try{startForegroundService(service);}catch(RuntimeException e){cancelAttempt("Could not start USB service • "+e);}
 }
 final Handler ui=new Handler(Looper.getMainLooper());
 final Runnable refresh=new Runnable(){
    public void run(){
        if(!watching){autoConnect();updateAction();}
        if(!watching && !Host.state.contentEquals(status.getText()))status.setText(Host.state);
        Direct current=socket;
        if(watching && current!=null && current.stalled()){
            leave();Host.state="USB stalled. Reconnect and tap Connect on both devices.";
        }
        ui.postDelayed(this,300);
    }
 };
 protected void onResume(){
    super.onResume();resumed=true;
    refreshStartupStatus();
    startOnOpen();
    refresh.run();
    if(waitingForManager)ui.postDelayed(checkManager,rikka.shizuku.Shizuku.pingBinder()?0:1500);
 }
 protected void onPause(){
    resumed=false;assisted.pad.stop();ui.removeCallbacks(refresh);ui.removeCallbacks(checkManager);super.onPause();
 }
 boolean blockPad(KeyEvent event){
    return !tablet && assisted!=null && assisted.desktopActive() && PadEvents.fromController(event);
 }
 @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(blockPad(event))return true;
    if(assisted!=null && assisted.pad.forward(event))return true;
    return super.dispatchKeyEvent(event);
 }
 @Override public boolean dispatchGenericMotionEvent(MotionEvent event){
    if(!tablet && assisted!=null && assisted.desktopActive()
            && (event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || event.isFromSource(InputDevice.SOURCE_GAMEPAD)))return true;
    if(assisted!=null && assisted.pad.forward(event))return true;
    return super.dispatchGenericMotionEvent(event);
 }
 protected void onDestroy(){stopShizukuWait();assisted.reset();attempt=null;disconnect();super.onDestroy();}
 void monitor(){
    watching=true;
    lastAudioPacket=0;
    speakerOutput=null;
    videoStats="";
    streamInfo="Connecting…";
    gpu=null;encoded=16f/9f;
    shadowMode=savedShadow();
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
    overlay.setOnTouchListener((v,event)->{sendTouch(v,event);return true;});
    Button more=new Button(this);
    more.setText("⋮");more.setTextSize(20);more.setAlpha(.45f);
    more.setContentDescription("Picture size, shadow detail, stream details and disconnect");
    FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP|Gravity.END);
    frame.addView(more,corner);
    more.setOnClickListener(v->new AlertDialog.Builder(this)
        .setItems(new String[]{"Picture size","Shadow detail","Stream details","Disconnect"},(d,which)->{
            if(which==1){shadowControls();return;}
            if(which==2){tabletDetails();return;}
            if(which==3){leave();return;}
        mode=(mode+1)%modes.length;
        resizeVideo();
        getPreferences(MODE_PRIVATE).edit().putInt("scale",mode).apply();
        Toast.makeText(this,modes[mode],Toast.LENGTH_SHORT).show();
    }).show());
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
 private volatile java.util.concurrent.BlockingQueue<Wire.Touch> touches;
 private void sendTouch(View view,MotionEvent event){
    java.util.concurrent.BlockingQueue<Wire.Touch> queue=touches;
    int masked=event.getActionMasked();
    boolean known=masked==MotionEvent.ACTION_DOWN||masked==MotionEvent.ACTION_UP||masked==MotionEvent.ACTION_MOVE
            ||masked==MotionEvent.ACTION_CANCEL||masked==MotionEvent.ACTION_POINTER_DOWN||masked==MotionEvent.ACTION_POINTER_UP;
    if(queue==null||!known||video==null||view.getWidth()<1||view.getHeight()<1)return;
    float[] scale=ScreenScale.scales(mode,view.getWidth(),view.getHeight(),sourceW,sourceH,encoded);
    int count=Math.min(event.getPointerCount(),Wire.MAX_POINTERS);
    if(event.getActionIndex()>=count)return;
    Wire.Touch t=new Wire.Touch(event.getAction(),count);
    for(int i=0;i<count;i++){
        t.ids[i]=event.getPointerId(i);
        t.x[i]=ScreenScale.fraction(event.getX(i),view.getWidth(),scale[0]);
        t.y[i]=ScreenScale.fraction(event.getY(i),view.getHeight(),scale[1]);
    }
    if(!queue.offer(t)){
        // The link is badly behind. Drop the gesture instead of replaying it late.
        queue.clear();
        Wire.Touch stop=new Wire.Touch(MotionEvent.ACTION_CANCEL,count);
        System.arraycopy(t.ids,0,stop.ids,0,count);
        System.arraycopy(t.x,0,stop.x,0,count);
        System.arraycopy(t.y,0,stop.y,0,count);
        queue.offer(stop);
    }
 }
 private void writeTouches(Direct session,long id){
    java.util.concurrent.BlockingQueue<Wire.Touch> queue=new java.util.concurrent.ArrayBlockingQueue<>(256);
    touches=queue;
    session.writesAlive=false;
    Thread writer=new Thread(()->{
        try{
            while(socket==session){
                Wire.Touch t=queue.poll(500,java.util.concurrent.TimeUnit.MILLISECONDS);
                Wire.touch(session.out,id,t!=null?t:new Wire.Touch(Wire.KEEPALIVE,0));
            }
        }catch(IOException|InterruptedException e){
            android.util.Log.i("TabLink","Touch output ended",e);
        }
    },"TabLink-touch");
    writer.setDaemon(true);
    writer.start();
 }
 void disconnect(){
    Direct old=socket;
    socket=null;
    if(old!=null)new Thread(()->{
        VideoDecoder.close(old);
        old.close();
    },"TabLink-disconnect").start();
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
        progress(s,"USB detected • waiting for phone\nCheck Connect and permission prompts on the phone.");
        s.ready(true);
        stage="Waiting for phone header";
        long id=Wire.AUDIO_PEER | (new java.security.SecureRandom().nextLong() & 0xffffffffffL) | 1L;
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        boolean conservative=prefs.getBoolean("safeDecoder",false);
        Wire.hello(s.out,id,!conservative && nativeDecoder());
        DataInputStream in=s.in;
        int[] size=Wire.readHeader(in,id);
        int w=size[0],h=size[1];
        writeTouches(s,id);
        stage="Decoder setup";
        streamInfo=w+" × "+h+" • H.264";
        Surface target=surface;
        if(!conservative && (filterOn || shadowMode!=0)){
            filter=new Upscale(filterOn,shadowMode);
            filter.failed=()->{
                if(socket!=s)return;
                prefs.edit().putInt("shadows",0).putBoolean("sharp",false).apply();
                failure.set(new IOException("GPU output failed. Reconnect to use direct display."));s.close();
            };
            try{target=filter.start(surface,w,h);}
            catch(Exception e){
                filter.close();filter=null;
                runOnUiThread(()->Toast.makeText(this,"GPU unavailable. Using direct display.",Toast.LENGTH_SHORT).show());
            }
        }
        final Upscale selected=filter;
        runOnUiThread(()->{
            if(socket==s){encoded=(float)w/h;sourceW=w;sourceH=h;gpu=selected;if(gpu!=null)gpu.shadows(shadowMode);resizeVideo();}
        });
        MediaCodec decoder;
        try{
            decoder=VideoDecoder.open(s,target,w,h,()->socket==s,conservative);
        }catch(IOException error){
            if(socket==s && surface.isValid() && !conservative){
                prefs.edit().putBoolean("safeDecoder",true).apply();
                throw new IOException(error.getMessage()+"\nCompatibility mode enabled. Reconnect with Auto or 16:9 on the phone.");
            }
            throw error;
        }
        streamInfo+=" • "+decoder.getName();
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
        long sampleStart=SystemClock.elapsedRealtime(),videoBytes=0;
        int pictures=0;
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
                    speakerOutput=playback;
                }
                if(playback.stopped())continue;
                long now=SystemClock.elapsedRealtime();
                lastAudioPacket=now;
                if(firstAudio==0)firstAudio=now;
                if(packet.pts==1)audioState="USB sound check received. Check tablet media volume.";
                else if(AudioProbe.audible(packet.data)){
                    lastSound=now;audioState="Game or media audio is reaching the tablet.";
                }else if(now-Math.max(lastSound,firstAudio)>4500){
                    audioState="Phone is sending silence. Check game volume or playback capture restrictions.";
                    if(!silentNotice){
                        silentNotice=true;
                        runOnUiThread(()->{if(socket==s)Toast.makeText(this,"Silent audio. Tap ⋮ for status.",Toast.LENGTH_SHORT).show();});
                    }
                }
                playback.offer(packet.data);
                if(!shown.get()&&SystemClock.elapsedRealtime()-start>15000)
                    throw new IOException("Audio connected but no video. Try 720p.");
                continue;
            }
            if(packet.flags==Wire.AUDIO_FAILED){
                lastAudioPacket=0;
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
                videoBytes+=packet.length;
                if((packet.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)pictures++;
                long now=SystemClock.elapsedRealtime();
                long elapsed=now-sampleStart;
                if(elapsed>=1000){
                    videoStats=String.format(java.util.Locale.US,"Receiving %.1f Mbps • %.0f fps",
                            videoBytes*0.008/elapsed,pictures*1000.0/elapsed);
                    sampleStart=now;videoBytes=0;pictures=0;
                }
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
            new AlertDialog.Builder(this).setTitle("TabLink USB 1.18").setMessage(message).setPositiveButton("OK",null).show();
        });
    }finally{
        if(playback!=null)playback.close();
        if(rendering!=null){
            rendering.interrupt();
            try{rendering.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
        VideoDecoder.close(s);
        if(filter!=null)filter.close();}
 }
 @Override public void onBackPressed(){if(black!=null)blackout(false);else if(watching)leave();else if(attempt!=null||preparingLauncher)cancelAttempt("Cancelled.");else super.onBackPressed();}
}
