package com.tablink;
import android.app.*;import android.os.*;import android.content.*;import android.media.*;import android.media.projection.*;import android.view.*;import android.widget.*;import java.net.*;import java.io.*;
public class Main extends Activity {
 volatile Direct socket;
 TextView status,overlay;
 boolean watching,busy;
 boolean preparingLauncher;
 Button dex;
 boolean independent,filterOn;
 Spinner shape;
 Upscale gpu;
 float encoded=16f/9f;
 volatile String audioState="Waiting for audio";
 AssistedLaunch assisted;
 Button dim;
 private boolean dexTried,blackedOnce;
 private String lockStatus="";
 void checkLockSupport(int launchId,boolean tabletAwake){
    lockStatus="";
    if(!getPreferences(MODE_PRIVATE).getBoolean("separateLock",false))return;
    android.hardware.display.DisplayManager manager=getSystemService(android.hardware.display.DisplayManager.class);
    Display display=manager.getDisplay(launchId);
    // Display.FLAG_ALWAYS_UNLOCKED is bit 9, distinct from the creation flag.
    boolean supported=display!=null && (display.getFlags() & (1<<9))!=0;
    lockStatus=!supported?"\nSeparate lock unavailable • use blackout":
        tabletAwake?"\nTablet active while locked":"\nIndependent lock allowed • tablet wake lock unavailable";
    if(!supported||!tabletAwake)Toast.makeText(this,lockStatus.trim(),Toast.LENGTH_LONG).show();
 }
 void desktopStarted(){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    if(blackedOnce||!resumed||!prefs.getBoolean("dimOnDex",prefs.getBoolean("autoDex",true)))return;
    blackedOnce=true;
    blackout(true);
 }
 // One automatic connection per plug-in, so Stop and Cancel are respected.
 private boolean autoConnected;
 private void autoConnect(){
    android.hardware.usb.UsbManager usb=getSystemService(android.hardware.usb.UsbManager.class);
    boolean plugged=Direct.accessory(usb)!=null;
    for(android.hardware.usb.UsbDevice device:usb.getDeviceList().values())
        plugged|=Direct.aoa(device)||Direct.mobile(device);
    // The accessory switch drops the device for a moment. That is not a new plug-in.
    if(!plugged){
        if(!busy&&!Host.active&&attempt==null)autoConnected=false;
        return;
    }
    if(options.getVisibility()==View.VISIBLE)return;
    if(autoConnected||!resumed||busy||watching||Host.active||attempt!=null||preparingLauncher)return;
    autoConnected=true;
    begin();
 }
 private void autoDex(boolean live){
    if(!live){dexTried=blackedOnce=false;lockStatus="";return;}
    if(!resumed)return;
    boolean shizuku=rikka.shizuku.Shizuku.pingBinder();
    if(!shizuku){
        dexTried=false;
        long now=SystemClock.elapsedRealtime();
        if(!startingShizuku && !startFailed && now>=nextShizukuStart && autoStartup()){
            nextShizukuStart=now+30000;
            requestShizuku();
        }
        return;
    }
    managerStart.ready();
    startFailed=false;
    if(dexTried||!Host.connected||assisted.busy()||assisted.usingGameDisplay())return;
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
 boolean sendAudio;
 private PhoneControls phoneControls;
 private int audioPanel;
 private int selectedQuality,selectedShape;
 private Button settings;
 private volatile String streamInfo="";
 private volatile SoundPipe speakerOutput;
 private volatile long lastAudioPacket;
 private volatile String videoStats="";
 private volatile String headerInfo="";

 // The stream is 60 fps (30 in Battery saver). On a 90 Hz panel some pictures stay up
 // longer than others, which looks like stutter. Ask for 60 Hz while streaming.
 private void matchRefresh(boolean streaming){
    WindowManager.LayoutParams params=getWindow().getAttributes();
    int chosen=0;
    if(streaming){
        Display display=getWindowManager().getDefaultDisplay();
        Display.Mode now=display.getMode();
        for(Display.Mode option:display.getSupportedModes()){
            if(option.getPhysicalWidth()==now.getPhysicalWidth()
                    && option.getPhysicalHeight()==now.getPhysicalHeight()
                    && Math.abs(option.getRefreshRate()-60f)<1f){chosen=option.getModeId();break;}
        }
    }
    params.preferredDisplayModeId=chosen;
    params.preferredRefreshRate=streaming?60f:0f;
    getWindow().setAttributes(params);
 }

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
    if(wirelessMode){
        CheckBox grain=new CheckBox(this);
        grain.setText("Reduce wireless grain");
        grain.setChecked(prefs.getBoolean("wifiGrain",true));
        grain.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean("wifiGrain",on).apply();
            if(gpu!=null)gpu.grain(on);
        });
        strip.addView(grain);
    }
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
            "Direct display active. Reconnect to apply filters.",14,0xffbed1df);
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

 private String displayRange(){
    try{
        Display display=getWindowManager().getDefaultDisplay();
        int[] types=Build.VERSION.SDK_INT>=34?display.getMode().getSupportedHdrTypes():
            display.getHdrCapabilities().getSupportedHdrTypes();
        if(types.length==0)return "SDR · no HDR display mode reported";
        java.util.ArrayList<String> names=new java.util.ArrayList<>();
        for(int type:types){
            switch(type){
                case Display.HdrCapabilities.HDR_TYPE_HDR10:names.add("HDR10");break;
                case Display.HdrCapabilities.HDR_TYPE_HLG:names.add("HLG");break;
                case Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS:names.add("HDR10+");break;
                case Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION:names.add("Dolby Vision");break;
                default:names.add("HDR");
            }
        }
        return "SDR stream · display supports "+android.text.TextUtils.join(", ",names);
    }catch(RuntimeException e){return "SDR · display capability unavailable";}
 }
 private void tabletDetails(){
    String range=displayRange();
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    boolean speaker=prefs.getBoolean("speaker",false);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(wirelessMode?"Wireless stream":"USB stream")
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
            dialog.setMessage(streamInfo+"\n"+range+"\n"+(gpu==null?"Direct display":"Shadows • "+Upscale.MODES[shadowMode])+"\n"+videoStats+"\n"+"Tablet screen "+Math.round(getWindowManager().getDefaultDisplay().getRefreshRate())+" Hz\n"+headerInfo+"\n"+trip+stats.summary()+"\n\n"
                    +info+(output==null?"":"\n"+output.route()));
            ui.postDelayed(this,500);
        }
    };
    refreshDetails.run();
 }

 void rememberGame(ComponentName target){
    getPreferences(MODE_PRIVATE).edit().putString("lastGame",target.flattenToString()).apply();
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
 private boolean usbLaunch(Intent intent){
    return intent!=null && (android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction()) ||
        android.hardware.usb.UsbManager.ACTION_USB_ACCESSORY_ATTACHED.equals(intent.getAction()));
 }
 public void onCreate(Bundle b){
    super.onCreate(b);assisted=new AssistedLaunch(this);menu();
    if(b==null&&!Host.active&&!usbLaunch(getIntent()))Updater.check(this,false);
 }
 @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);
    setIntent(intent);
    // Ignore duplicate launches from AOA re-enumeration. Normal polling checks
    // the real USB objects and their grants, never an intent-supplied device.
    if(usbLaunch(intent)&&!busy&&!Host.active&&!watching&&attempt==null&&!preparingLauncher){
        autoConnected=false;
        if(options.getVisibility()!=View.VISIBLE)autoConnect();
    }
 }
 boolean tablet; volatile boolean resumed;
 volatile Startup attempt;
 Button primary,wirelessButton;
 private boolean wirelessMode,pairThisSession;
 private String phoneAddress="";
 private volatile String trip="";
 private interface VideoFeed{void accept(byte[] data,int length,long pts,int flags,long arrived)throws Exception;}
 private static long armedUntil;
 private boolean armed(){return SystemClock.elapsedRealtime()<armedUntil;}
 private void wirelessMenu(){
    if(busy||Host.active||watching)return;
    if(!Wireless.paired(this)){
        if(armed()){armedUntil=0;return;}
        new AlertDialog.Builder(this).setTitle("Pair over USB")
            .setMessage("Update both devices to 1.26 or later. Unplug the cable. Tap Pair on both devices, then connect them directly within two minutes. Only pair a tablet you trust to view and control DeX.")
            .setPositiveButton("Pair",(d,w)->{
                if(!busy&&!Host.active&&!watching){
                    armedUntil=SystemClock.elapsedRealtime()+120000;
                    autoConnected=false;updateAction();
                }
            }).setNegativeButton("Cancel",null).show();
        return;
    }
    if(!tablet){begin(true);return;}
    EditText ip=new EditText(this);
    ip.setHint("Phone IP for home Wi-Fi");
    ip.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
    ip.setText(getPreferences(0).getString("phoneIP",""));
    new AlertDialog.Builder(this).setTitle("Wireless DeX")
        .setMessage("Start Wireless DeX on the phone. If connected to its hotspot, tap Hotspot. On shared Wi-Fi, enter the address shown on the phone.")
        .setView(ip).setPositiveButton("Hotspot",(d,w)->{phoneAddress="";begin(true);})
        .setNeutralButton("Use IP",(d,w)->{
            String value=ip.getText().toString().trim();
            try{Wireless.parse(value);}catch(IOException ex){Wireless.notice(this,ex.getMessage());return;}
            phoneAddress=value;getPreferences(0).edit().putString("phoneIP",value).apply();begin(true);
        }).setNegativeButton("Cancel",null).show();
 }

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
 private LinearLayout landing;
 private ScrollView scroll;
 private TextView title;
 private Button serviceButton;
 private android.graphics.drawable.GradientDrawable shapeOf(int color,int radius){
    android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
    d.setColor(color);d.setCornerRadius(dp(radius));return d;
 }
 Button action(LinearLayout parent,String text,View.OnClickListener click){
    Button b=new Button(this);
    b.setAllCaps(false);b.setTextSize(16);b.setTextColor(0xffddf4ef);
    b.setText(text);b.setGravity(Gravity.CENTER);b.setOnClickListener(click);
    b.setPadding(dp(12),dp(9),dp(12),dp(9));
    b.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x337cf6dd),shapeOf(0xff1b2c37,15),null));
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
    params.topMargin=dp(10);parent.addView(b,params);
    return b;
 }
 private TextView section(LinearLayout parent,String text){
    TextView t=label(parent,text,12,0xff75e4ca);
    t.setLetterSpacing(.13f);t.setPadding(0,dp(24),0,dp(6));return t;
 }
 private CheckBox toggle(String text,String key,boolean initial){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    CheckBox b=new CheckBox(this);b.setText(text);b.setTextSize(16);b.setMinHeight(dp(48));
    b.setButtonTintList(android.content.res.ColorStateList.valueOf(0xff75e4ca));
    b.setChecked(prefs.getBoolean(key,initial));
    b.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean(key,on).apply());
    options.addView(b);return b;
 }
 private void page(boolean editing){
    options.setVisibility(editing?View.VISIBLE:View.GONE);
    landing.setVisibility(editing?View.GONE:View.VISIBLE);
    scroll.scrollTo(0,0);
 }
 void menu(){
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    tablet=prefs.getBoolean("tablet",Startup.tablet(Build.MODEL,getResources().getConfiguration().smallestScreenWidthDp));
    scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(0xff0b141c);
    LinearLayout outer=new LinearLayout(this);outer.setGravity(Gravity.CENTER);scroll.addView(outer);
    LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(24),dp(28),dp(24),dp(28));
    outer.addView(box,new LinearLayout.LayoutParams(Math.min(dp(460),getResources().getDisplayMetrics().widthPixels),-2));
    landing=new LinearLayout(this);landing.setOrientation(LinearLayout.VERTICAL);box.addView(landing);
    options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);box.addView(options);
    options.setVisibility(View.GONE);
    landing.addView(new DeviceMark(this),new LinearLayout.LayoutParams(dp(116),dp(78)));
    section(landing,tablet?"TABLINK   /   TABLET":"TABLINK   /   PHONE");
    title=label(landing,tablet?"Tablet display":"DeX over USB",32,0xffffffff);
    title.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
    status=label(landing,"",16,0xffb6cad5);
    status.setPadding(0,0,0,dp(14));
    primary=action(landing,"Connect",v->{
        if(Host.active){stopShizukuWait();assisted.reset();stopService(new Intent(this,Host.class));return;}
        if(preparingLauncher||attempt!=null){cancelAttempt("Connection cancelled.");return;}
        if(!busy)begin();
    });
    primary.setTextSize(18);primary.setMinHeight(dp(58));primary.setTextColor(0xff07201d);
    primary.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(0x33ffffff),shapeOf(0xff74e2c8,17),null));
    wirelessButton=action(landing,"Wireless DeX",v->wirelessMenu());
    phoneControls=null;startupInfo=null;
    if(!tablet){
        serviceButton=action(landing,"Shizuku",v->phoneControls.startup());
        dex=action(landing,"Start DeX",v->{
            if(rikka.shizuku.Shizuku.pingBinder())assisted.desktop(Host.panel);
            else phoneControls.startup();
        });
        dim=action(landing,"Black out phone screen",v->blackout(true));
        phoneControls=new PhoneControls(this,landing);
    }
    settings=action(landing,"Settings",v->page(true));
    settings.setBackgroundColor(0);settings.setTextColor(0xffa6c1ce);
    action(options,"‹  Back to TabLink",v->page(false));
    if(!tablet){
        section(options,"DEX");
        audio=toggle("Ask to stream audio on connect","askAudioOnConnect",false);
        label(options,"Off starts DeX immediately with phone audio. To send audio later, use Session settings → Enable audio and approve Android’s prompt.",13,0xffbed1df);
        toggle("Black out phone when DeX starts","dimOnDex",prefs.getBoolean("autoDex",true));
        toggle("Keep tablet active when phone locks","separateLock",false);
        label(options,"Anyone with the tablet can use it while the phone is locked. Audio may stop.",13,0xffa6c1ce);
        section(options,"USB");
        toggle("Prefer tablet as USB host and charger","tabletPower",true);
        label(options,"Uses Shizuku before streaming. The tablet supplies power if supported. Choose Always when Android asks to open TabLink.",13,0xffbed1df);
        section(options,"STARTUP");
        CheckBox opening=toggle("Start Shizuku when TabLink opens","startOnOpen",prefs.getBoolean("prepareShizuku",true));
        opening.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean("startOnOpen",on).putBoolean("prepareShizuku",on).apply();
            if(on)startOnOpen();
        });
        startupInfo=label(options,"",14,0xffbed1df);
        action(options,"Shizuku setup",v->phoneControls.setup());
        refreshStartupStatus();
        section(options,"PICTURE");
        quality=preference(options,"quality",VideoProfile.QUALITY,VideoProfile.DEFAULT);
        label(options,"Game reduces decode work at 1600 × 1000 on 16:10 or 1280 × 720 on 16:9. Leave Battery saver off for 60 fps.",13,0xffbed1df);
        toggle("Extra wireless detail","extraDetail",true);
        label(options,"On Wi-Fi, Sharp uses 40 Mbps and Game uses 28 Mbps. Turn off if playback stutters.",13,0xffbed1df);
        shape=preference(options,"shape",VideoProfile.SHAPE,VideoProfile.AUTO);
        toggle("Battery saver · 30 fps, lower bitrate","saver",false);
    }else{
        section(options,"PICTURE");
        label(options,displayRange(),13,0xffbed1df);
        label(options,"Shadow detail",15,0xffbed1df);
        preference(options,"shadows",Upscale.MODES,1);
        toggle("Smooth hotspot motion","hotspotPacing",true);
        toggle("Experimental UDP video (wireless)","udpVideo",false);
        label(options,"A lost packet no longer holds up the video behind it. Picture quality settings stay the same. Reconnect to apply.",13,0xffbed1df);
        label(options,"Space out frames after small Wi-Fi delays. Adds up to 14 ms of scheduled wait. Reconnect to apply.",13,0xffbed1df);
        toggle("Faster hotspot video","quickHotspot",true);
        label(options,"Limit hotspot video to 1600 pixels wide to reduce delay. Turn off and reconnect for full resolution.",13,0xffbed1df);
        toggle("Reduce wireless grain","wifiGrain",true);
        toggle("Sharpen picture","sharp",false);
        toggle("Compatibility mode · skip GPU filters","safeDecoder",false);
        toggle("Low-delay video header","fastHeader",true);
        label(options,"Asks the decoder not to hold pictures back. Applies on the next connection. Turn off to compare.",13,0xffbed1df);
        section(options,"AUDIO");
        toggle("Prefer tablet speakers","speaker",false);
    }
    if(tablet)label(options,"Choose TabLink and Always when Android asks which app to open for the USB device.",13,0xffbed1df);
    if(Wireless.paired(this))action(options,"Forget wireless pairing",v->
        new AlertDialog.Builder(this).setMessage("Forget the paired device? To pair again, forget on both devices.")
        .setPositiveButton("Forget",(d,w)->{Wireless.forget(this);menu();}).setNegativeButton("Cancel",null).show());
    section(options,"TABLINK   /   1.32");
    action(options,"Check for updates",v->Updater.check(this,true));
    action(options,tablet?"Use as phone":"Use as tablet",v->{
        if(busy||Host.active)return;
        prefs.edit().putBoolean("tablet",!tablet).apply();menu();startOnOpen();
    });
    setContentView(scroll);updateAction();
 }
 private void wording(TextView view,String value){
    if(!value.contentEquals(view.getText()))view.setText(value);
 }
 void updateAction(){
    boolean live=!tablet&&Host.active&&Host.panel>0;
    boolean desktop=live&&assisted.desktopActive();
    boolean active=desktop&&!assisted.busy();
    if(!live)blackout(false);
    if(!tablet)autoDex(live);
    if(Host.active)autoConnected=true;
    settings.setVisibility(Host.active||busy?View.GONE:View.VISIBLE);
    if(!tablet){
        dim.setVisibility(active?View.VISIBLE:View.GONE);
        phoneControls.refresh(live,desktop,serviceButton,dex);
    }
    wirelessButton.setVisibility(Host.active||busy?View.GONE:View.VISIBLE);
    wording(wirelessButton,armed()?"Cancel pairing":Wireless.paired(this)?"Wireless DeX":"Pair wireless via USB");
    boolean wifi=Host.active?Host.wireless:busy&&wirelessMode;
    wording(title,tablet?"Tablet display":active?"DeX connected":desktop?"Starting DeX":wifi?"Wireless DeX":"Samsung DeX");
    String line=Host.state;
    if(active)line=Host.videoSize+"  ·  "+Host.videoRate+" Mbps"+(wifi?"  ·  Wi-Fi":usbStatus())+(lockStatus.contains("unavailable")?lockStatus:"");
    else if(live&&startingShizuku)line="USB connected. Waiting for Shizuku…";
    else if(live&&!desktop)line=Host.panelNote.startsWith("Shizuku •")?Host.panelNote:"USB connected. Finish DeX setup below.";
    else if(!busy&&!Host.active&&(line.startsWith("Plug in")||line.equals("Stopped")||line.startsWith("Disconnected.")))
        line=tablet?"Connect your phone with a USB-C cable.":"Connect your tablet with a USB-C cable.";
    if(!busy&&!Host.active&&Wireless.paired(this)&&(line.startsWith("Connect your ")||line.startsWith("Plug in")))
        line="Paired for Wireless DeX. Use Wi-Fi or plug in USB-C.";
    if(armed()&&!busy&&!Host.active)line="Pair on both devices, then plug in USB-C within two minutes.";
    wording(status,wifi?line.replace("USB connected","Wi-Fi connected"):line);
    wording(primary,Host.active?"Disconnect":attempt!=null||preparingLauncher?"Cancel":busy?"Starting…":tablet?"Connect":"Connect DeX");
 }
 private long powerChecked;
 private String powerText="";
 private String usbStatus(){
    long now=SystemClock.elapsedRealtime();
    if(now<powerChecked)return powerText;
    powerChecked=now+3000;
    boolean tabletHost=Direct.accessory(getSystemService(android.hardware.usb.UsbManager.class))!=null;
    Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    int charge=battery==null?0:battery.getIntExtra(BatteryManager.EXTRA_STATUS,0);
    int plug=battery==null?0:battery.getIntExtra(BatteryManager.EXTRA_PLUGGED,0);
    String power=plug==BatteryManager.BATTERY_PLUGGED_WIRELESS?"Wireless power":
        plug==0?"No charging power":charge==BatteryManager.BATTERY_STATUS_FULL?"Battery full":
        charge==BatteryManager.BATTERY_STATUS_CHARGING?"Phone charging":"Power connected";
    powerText="\n"+(tabletHost?"Tablet hosts USB":"Phone hosts USB")+"  ·  "+power;
    return powerText;
 }
 void cancelAttempt(String message){
    preparingLauncher=false;
    ui.removeCallbacks(waitForUsbHelper);
    stopShizukuWait();
    assisted.reset();
    attempt=null;busy=false;Host.state=message;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);updateAction();
 }
 void begin(){begin(false);}
 void begin(boolean wifi){
    if(busy||watching||Host.active)return;
    wirelessMode=wifi;
    pairThisSession=!wifi&&armed();
    armedUntil=0;
    startFailed=false;
    page(false);
    if(!tablet){
        selectedQuality=quality.getSelectedItemPosition();
        selectedShape=shape.getSelectedItemPosition();
        independent=true;
        sendAudio=audio.isChecked();
    }
    busy=true;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if(!tablet && independent){
        if(rikka.shizuku.Shizuku.pingBinder()){
            preparingLauncher=true;
            Host.state="Preparing DeX…";
            updateAction();
            assisted.prepare();
            return;
        }
        if(autoStartup()&&requestShizuku()&&!wirelessMode&&preferTabletPower()&&(Direct.galaxyAttached(this)||Direct.accessory(getSystemService(android.hardware.usb.UsbManager.class))!=null)){
            preparingLauncher=true;
            Host.state="Preparing tablet USB control…";
            updateAction();
            ui.postDelayed(waitForUsbHelper,250);
            helperDeadline=SystemClock.elapsedRealtime()+8000;
            return;
        }
    }
    connectUsb();
 }
 private long helperDeadline;
 private final Runnable waitForUsbHelper=new Runnable(){
    public void run(){
        if(!preparingLauncher||isFinishing()||isDestroyed())return;
        if(resumed&&rikka.shizuku.Shizuku.pingBinder()){assisted.prepare();return;}
        if(SystemClock.elapsedRealtime()>=helperDeadline){launcherPrepared("");return;}
        ui.postDelayed(this,250);
    }
 };
 private boolean preferTabletPower(){
    return !tablet && getPreferences(MODE_PRIVATE).getBoolean("tabletPower",true);
 }
 private boolean autoStartup(){
    SharedPreferences p=getPreferences(MODE_PRIVATE);
    return p.getBoolean("startOnOpen",p.getBoolean("prepareShizuku",true));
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
    if(!tablet&&startupInfo!=null)startupInfo.setText(ShizukuStart.summary(this));
 }
 private void startOnOpen(){
    if(tablet||!resumed||busy||startingShizuku)return;
    SharedPreferences prefs=getPreferences(MODE_PRIVATE);
    boolean enabled=prefs.getBoolean("startOnOpen",prefs.getBoolean("prepareShizuku",true));
    if(!Startup.ManagerStart.onOpen(tablet,true,enabled,ShizukuStart.configured(this)))return;
    if(!rikka.shizuku.Shizuku.pingBinder())requestShizuku();
    else {managerStart.ready();startFailed=false;nextShizukuStart=0;}
 }
 boolean startingShizuku, startFailed;
 private boolean retryWhenOnline;
 private long checkNetwork;
 private void resumeStartup(){
    if(tablet || !resumed || !retryWhenOnline || !autoStartup() || startingShizuku)return;
    long now=SystemClock.elapsedRealtime();
    if(now<checkNetwork)return;
    checkNetwork=now+3000;
    if(!ShizukuStart.unmetered(this))return;
    retryWhenOnline=false;
    if(!rikka.shizuku.Shizuku.pingBinder())requestShizuku();
 }
 void stopShizukuWait(){
    ui.removeCallbacks(pollShizuku);
    startingShizuku=false;
    retryWhenOnline=false;
 }
 boolean requestShizuku(){
    if(startingShizuku)return true;
    if(!ShizukuStart.canRequest(this))return false;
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
            refreshStartupStatus();
            return;
        }
        if(!managerStart.pending(SystemClock.elapsedRealtime())){
            stopShizukuWait();
            startFailed=true;
            retryWhenOnline=!ShizukuStart.unmetered(Main.this);
            refreshStartupStatus();
            return;
        }
        ui.postDelayed(this,500);
    }
 };

 void launcherPrepared(String error){
    if(!preparingLauncher || isFinishing() || isDestroyed())return;
    preparingLauncher=false;
    if(!error.isEmpty())Toast.makeText(this,error,Toast.LENGTH_LONG).show();
    connectUsb();
 }
 private void connectUsb(){
    powerChecked=0;
    IPanelLauncher helper=preferTabletPower()?assisted.usbHelper():null;
    Startup a=new Startup();attempt=a;updateAction();
    if(wirelessMode){ready(a);return;}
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
                Startup.Step step=Direct.prepare(this,a,helper);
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
    Host.state=sendAudio?"Approve audio capture on this phone.":"Starting DeX…";updateAction();
    if(!sendAudio){startLink(RESULT_OK,null);return;}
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
    if(!sendAudio){audio.setChecked(false);getPreferences(MODE_PRIVATE).edit().putBoolean("askAudioOnConnect",false).apply();}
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
            audio.setChecked(false);
            getPreferences(MODE_PRIVATE).edit().putBoolean("askAudioOnConnect",false).apply();
            Toast.makeText(this,"Starting with phone audio. Enable audio in Session settings.",Toast.LENGTH_LONG).show();
            startLink(RESULT_OK,null);
        }else cancelAttempt("Screen sharing cancelled.");
        return;
    }
    startLink(c,d);
 }
 void startLink(int c,Intent d){
    busy=false;
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    Host.state=wirelessMode?"Starting wireless…":"Starting USB…";
    Intent service=new Intent(this,Host.class).putExtra("result",c)
            .putExtra("extraDetail",getPreferences(MODE_PRIVATE).getBoolean("extraDetail",true))
            .putExtra("wireless",wirelessMode).putExtra("pair",pairThisSession)
            .putExtra("saver",getPreferences(MODE_PRIVATE).getBoolean("saver",false))
            .putExtra("quality",getPreferences(MODE_PRIVATE).getBoolean("saver",false)?0:selectedQuality).putExtra("shape",selectedShape)
            .putExtra("audio",sendAudio).putExtra("independent",independent);
    if(d!=null)service.putExtra("data",d);
    try{startForegroundService(service);}catch(RuntimeException e){cancelAttempt("Could not start service • "+e);}
 }
 final Handler ui=new Handler(Looper.getMainLooper());
 final Runnable refresh=new Runnable(){
    public void run(){
        if(!watching){resumeStartup();autoConnect();updateAction();}
        Direct current=socket;
        if(watching && current!=null && current.stalled()){
            leave();Host.state=current.radio!=null?"Wireless stalled. Reconnect both devices.":"USB stalled. Reconnect and tap Connect on both devices.";
        }
        ui.postDelayed(this,300);
    }
 };
 protected void onResume(){
    super.onResume();resumed=true;
    refreshStartupStatus();
    startOnOpen();
    refresh.run();
 }
 protected void onPause(){
    resumed=false;assisted.pad.stop();ui.removeCallbacks(refresh);super.onPause();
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
 protected void onDestroy(){ui.removeCallbacks(waitForUsbHelper);stopShizukuWait();assisted.reset();attempt=null;disconnect();super.onDestroy();}
 void monitor(){
    watching=true;
    lastAudioPacket=0;
    speakerOutput=null;
    videoStats="";
    streamInfo="Connecting…";
    gpu=null;encoded=16f/9f;
    shadowMode=savedShadow();
    filterOn=getPreferences(MODE_PRIVATE).getBoolean("sharp",false);
    audioState="Phone audio by default. Use Session settings → Enable audio on the phone to share it.";
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(5894);
    matchRefresh(true);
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
    overlay.setText(wirelessMode?"Connecting to paired phone over Wi-Fi…":"Waiting for phone over USB…");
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
            Direct session=new Direct(wirelessMode?new Wireless(phoneAddress):null);
            owned=session; socket=session;
            Surface surface=h.getSurface();
            if(Build.VERSION.SDK_INT>=30){
                try{surface.setFrameRate(60f,Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);}
                catch(RuntimeException ignored){ /* only a hint */ }
            }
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
            long nextPing=0;
            while(socket==session){
                if(session.radio!=null&&SystemClock.elapsedRealtime()>=nextPing){
                    Wire.probe(session.out,id,System.nanoTime(),session.hotspotTrip.getAndSet(-1));
                    nextPing=SystemClock.elapsedRealtime()+(session.hotspot()?500:1000);
                }
                Wire.Touch t=queue.poll(500,java.util.concurrent.TimeUnit.MILLISECONDS);
                if(t==null&&session.hotspot())continue; // The next probe is also a heartbeat.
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
    matchRefresh(false);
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
    HotspotReader reader=null;
    UdpVideo.Receiver udp=null;
    java.util.concurrent.atomic.AtomicBoolean shown=new java.util.concurrent.atomic.AtomicBoolean();
    java.util.concurrent.atomic.AtomicReference<Exception> failure=new java.util.concurrent.atomic.AtomicReference<>();
    String stage=s.radio!=null?"Wireless DeX":"Opening USB";
    try(Direct session=s){
        try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}catch(SecurityException ignored){}
        s.open(this);
        stage="Waiting for phone • Check Connect and screen permission";
        progress(s,s.radio!=null?"Paired phone connected":"USB detected • waiting for phone\nCheck Connect and permission prompts on the phone.");
        s.ready(true);
        stage="Waiting for phone header";
        long id=Wire.AUDIO_PEER | (new java.security.SecureRandom().nextLong() & 0xffffffffffL) | 1L;
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        boolean conservative=prefs.getBoolean("safeDecoder",false);
        boolean pair=pairThisSession&&s.radio==null;
        pairThisSession=false;
        boolean nativeSize=!conservative && nativeDecoder();
        boolean quick=s.hotspot()&&!conservative&&prefs.getBoolean("quickHotspot",true);
        if(quick){
            try{quick=VideoDecoder.supports60(1600,nativeSize?1000:900);}
            catch(RuntimeException unsupported){quick=false;}
        }
        if(s.radio!=null&&prefs.getBoolean("udpVideo",false))s.out.writeInt(Wire.UDP);
        if(s.hotspot())s.out.writeInt(Wire.COMPACT);
        if(quick)Wire.quickHello(s.out,id,nativeSize);
        else Wire.hello(s.out,id,nativeSize,pair);
        DataInputStream in=s.in;
        if(pair){
            in.mark(16);
            int marker=in.readInt();in.reset();
            if(marker==Wire.OFFER)Wireless.pair(this,s,id,true);
            else Wireless.notice(this,"Update both devices to 1.26 and choose Pair on both.");
        }
        int[] size=Wire.readHeader(in,id);
        int w=size[0],h=size[1];
        trip=s.radio==null?"":"Wi-Fi round trip • measuring…\n";
        TripWindow recent=new TripWindow();
        writeTouches(s,id);
        stage="Decoder setup";
        streamInfo=w+" × "+h+" • H.264";
        Surface target=surface;
        boolean grain=s.radio!=null&&prefs.getBoolean("wifiGrain",true);
        if(!conservative && (filterOn || shadowMode!=0 || grain)){
            filter=new Upscale(filterOn,shadowMode,grain);
            filter.failed=()->{
                if(socket!=s)return;
                if(grain)prefs.edit().putBoolean("wifiGrain",false).apply();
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
            decoder=VideoDecoder.open(s,target,w,h,()->socket==s,conservative,meter);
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
        final boolean smooth=s.hotspot()&&prefs.getBoolean("hotspotPacing",true);
        if(s.hotspot())meter.track(smooth);
        rendering=new Thread(()->{
            try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);}catch(SecurityException ignored){}
            FramePacer pacer=new FramePacer();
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
                        // No second MediaCodec call in the normal single-frame case.
                        if(count==5 || (latest>=0 && !meter.mayHaveNewer()))break;
                        if(smooth&&latest>=0&&!meter.backedUp()&&!pacer.late(latestPts,System.nanoTime()))break;
                        o=codec.dequeueOutputBuffer(info,0);
                        if(o<0)break;
                    }
                    if(latest<0)continue;
                    // Use the tablet's clock for presentation. Phone uptime is unrelated.
                    long readyNs=System.nanoTime();
                    meter.output(latestPts,readyNs,false);
                    if(smooth){
                        long due=pacer.schedule(latestPts,readyNs,meter.backedUp());
                        long remaining=due-System.nanoTime();
                        if(remaining>0)java.util.concurrent.locks.LockSupport.parkNanos(remaining);
                        if(socket!=s||Thread.currentThread().isInterrupted())break;
                    }
                    long released=System.nanoTime();
                    codec.releaseOutputBuffer(latest,released);
                    meter.released(released);
                    if(!shown.getAndSet(true))progress(s,"");
                }
            }catch(Exception e){failure.set(e);s.close();}
        },"TabLink-render");
        rendering.start();
        if(s.hotspot())reader=new HotspotReader(in,id);
        Wire.Scratch storage=new Wire.Scratch();
        boolean lowDelayHeader=!conservative && prefs.getBoolean("fastHeader",true);
        headerInfo=lowDelayHeader?"Video header • waiting":"Video header • unchanged (low-delay off)";
        String panelStatus="";
        long lastSound=0,firstAudio=0;boolean silentNotice=false;
        final java.util.concurrent.atomic.AtomicBoolean received=new java.util.concurrent.atomic.AtomicBoolean();
        final long[] rate={SystemClock.elapsedRealtime(),0,0}; // sample start, bytes, pictures
        final MediaCodec input=decoder;
        final boolean measureFeed=reader!=null;
        // Used by one thread at a time: this loop for TCP, or the UDP feeder.
        final VideoFeed feed=(data,length,pts,flags,arrived)->{
            boolean picture=(flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0;
            rate[1]+=length;
            if(picture){rate[2]++;meter.received(pts,arrived);}
            long now=SystemClock.elapsedRealtime();
            long elapsed=now-rate[0];
            if(elapsed>=1000){
                videoStats=String.format(java.util.Locale.US,"Receiving %.1f Mbps • %.0f fps",
                        rate[1]*0.008/elapsed,rate[2]*1000.0/elapsed);
                rate[0]=now;rate[1]=0;rate[2]=0;
            }
            int idx;
            long until=SystemClock.elapsedRealtime()+3000;
            while((idx=input.dequeueInputBuffer(10000))<0){
                if(socket!=s)return;
                if(failure.get()!=null)throw failure.get();
                if(SystemClock.elapsedRealtime()>until)throw new IOException("Decoder input stalled");
            }
            if(measureFeed)meter.inputDelay(arrived,System.nanoTime());
            byte[] payload=data;
            int payloadLength=length;
            if(lowDelayHeader){
                SpsPatch.Result header=SpsPatch.apply(payload,payloadLength);
                payload=header.data;
                payloadLength=header.length;
                if(header.state==SpsPatch.ADDED)headerInfo="Video header • low-delay limit added";
                else if(header.state==SpsPatch.TIGHTENED)headerInfo="Video header • low-delay limit tightened";
                else if(header.state==SpsPatch.ALREADY && headerInfo.endsWith("waiting"))headerInfo="Video header • phone already sets low delay";
                else if(header.state==SpsPatch.UNREADABLE)headerInfo="Video header • unreadable, unchanged";
            }
            java.nio.ByteBuffer buf=input.getInputBuffer(idx);
            buf.clear();
            if(buf.remaining()<payloadLength)throw new IOException("Frame exceeds decoder capacity. Try 720p.");
            buf.put(payload,0,payloadLength);
            if(picture)meter.submit(pts,System.nanoTime());
            input.queueInputBuffer(idx,0,payloadLength,pts,flags);
            if(picture)received.set(true);
        };
        long start=SystemClock.elapsedRealtime();
        while(socket==s){
            stage=received.get()?"Reading video":"Waiting for first video packet";
            Wire packet=reader==null?new Wire(in,id,storage):reader.next();
            long arrived=reader==null?System.nanoTime():packet.arrivalNs;
            if(packet.flags==Wire.WRITE_TIME&&reader!=null){
                meter.writeTime(arrived,packet.pts);
                continue;
            }
            if(packet.flags==Wire.PONG&&s.radio!=null){
                long delta=arrived-packet.pts;
                if(delta>=0){
                    int ms=(int)Math.min(15000,Math.round(delta/1e6));
                    String mode="";
                    if(s.hotspot()&&Wire.hasFeedback(packet.data,packet.length)){
                        s.hotspotTrip.set(ms);
                        if(packet.data[2]!=0)mode="Hotspot • "+(packet.data[1]&255)+" Mbps target • "+
                                (packet.data[2]==1?"Auto":"Fixed")+"\n";
                    }
                    trip=mode+recent.add(ms)+"\n";
                }
                continue;
            }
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
                if(packet.pts==1)audioState="Sound check received. Check tablet media volume.";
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
            if(packet.flags==Wire.UDP_OFFER&&s.radio!=null&&udp==null){
                try{
                    udp=new UdpVideo.Receiver(s.radio.datagrams(),s.radio.peer(),packet.data);
                    final UdpVideo.Receiver link=udp;
                    udp.start(frame->{
                        meter.transport=link.assembler.summary();
                        feed.accept(frame.data,frame.data.length,frame.pts,
                                frame.key?MediaCodec.BUFFER_FLAG_KEY_FRAME:0,frame.arrivalNs);
                    },error->{failure.set(error);s.close();});
                }catch(IOException unavailable){
                    // The phone falls back to the secure connection when it hears nothing.
                    android.util.Log.i("TabLink","UDP unavailable",unavailable);
                }
                continue;
            }
            stage="Decoder input";
            if(packet.length>0)feed.accept(packet.data,packet.length,packet.pts,packet.flags,arrived);
            stage="Decoder output";
            if(failure.get()!=null)throw failure.get();
            if(!shown.get()&&SystemClock.elapsedRealtime()-start>15000){
                stage=received.get()?"Video arrived but decoder returned no picture":"Connected but no encoded frames";
                throw new IOException(panelStatus.isEmpty()?"Check host status":panelStatus);
            }
        }
    }catch(Exception e){
        String message=failure.get()!=null?"Decoder output\n"+failure.get():stage+"\n"+e;
        runOnUiThread(()->{
            if(socket!=s||isFinishing()||isDestroyed())return;
            leave();
            new AlertDialog.Builder(this).setTitle("TabLink 1.32").setMessage(message).setPositiveButton("OK",null).show();
        });
    }finally{
        if(udp!=null)udp.close();
        if(reader!=null)reader.close();
        if(playback!=null)playback.close();
        if(rendering!=null){
            rendering.interrupt();
            try{rendering.join(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }
        VideoDecoder.close(s);
        if(filter!=null)filter.close();}
 }
 @Override public void onBackPressed(){if(black!=null)blackout(false);else if(watching)leave();else if(options.getVisibility()==View.VISIBLE)page(false);else if(attempt!=null||preparingLauncher)cancelAttempt("Cancelled.");else super.onBackPressed();}
}
