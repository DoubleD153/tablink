package com.tablink;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.widget.EditText;

/** Asks a compatible Shizuku manager to start in the background, using the key it shows its owner. */
final class ShizukuStart {
    private static final String SHIZUKU="moe.shizuku.privileged.api";

    static boolean configured(Context c){return !key(c).isEmpty();}

    private static Intent target(Context c){
        Intent intent=new Intent(SHIZUKU+".START").setPackage(SHIZUKU);
        for(android.content.pm.ResolveInfo match:c.getPackageManager().queryBroadcastReceivers(intent,0)){
            android.content.pm.ActivityInfo info=match.activityInfo;
            if(info!=null && info.exported && info.enabled && SHIZUKU.equals(info.packageName))
                return intent.setClassName(info.packageName,info.name);
        }
        return null;
    }

    static boolean supported(Context c){return target(c)!=null;}

    static boolean backgroundAllowed(Context c) {
        return c.getPackageManager().checkPermission("android.permission.WRITE_SECURE_SETTINGS",SHIZUKU)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static boolean unmetered(Context c){
        android.net.ConnectivityManager cm=c.getSystemService(android.net.ConnectivityManager.class);
        try{
            android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps!=null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        }catch(RuntimeException unavailable){return true;}
    }
    static boolean canRequest(Context c){return configured(c)&&supported(c)&&backgroundAllowed(c);}
    static String action(Context c){
        if(!supported(c))return "Shizuku · manual start only";
        if(!configured(c))return "Set up Shizuku key";
        if(!backgroundAllowed(c))return "Shizuku needs permission";
        if(!unmetered(c))return "Check Wi-Fi for Shizuku";
        return "Start Shizuku";
    }
    static String summary(Context c){
        return rikka.shizuku.Shizuku.pingBinder()?"Shizuku is running":canRequest(c)&&unmetered(c)?
            "Automatic start configured":action(c);
    }
    static String startupStatus(Context c){
        String version;
        try{version=c.getPackageManager().getPackageInfo(SHIZUKU,0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException missing){return "Shizuku is missing. Automatic start requires a manager that supports automation, such as thedjchi/Shizuku."; }
        if(!supported(c))return "Shizuku "+version+" does not offer automatic start to TabLink. Open it to start manually, or review the compatible version. Changing managers can require pairing again.";
        String boot="Check in Shizuku";
        try{
            android.content.ComponentName receiver=new android.content.ComponentName(
                    SHIZUKU,"moe.shizuku.manager.receiver.BootCompleteReceiver");
            int state=c.getPackageManager().getComponentEnabledSetting(receiver);
            boot=state==android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED?"On":"Off";
        }catch(RuntimeException unavailable){ /* Manager may not expose component state. */ }
        return "Shizuku "+version+"\n"+(configured(c)?"Key saved":"Key missing or incomplete")+
            "\nBackground permission · "+(backgroundAllowed(c)?"Granted":"Missing")+
            "\nNetwork · "+(unmetered(c)?"Unmetered":"Metered or offline")+
            "\nStart on boot · "+boot+"\n\n"+help(c);
    }

    static String help(Context c){
        if(!supported(c))return "Start Shizuku in its manager.";
        if(!configured(c))return "In Shizuku, open View intents. Copy the Extras value, then choose Edit key here.";
        if(!backgroundAllowed(c))return "In Shizuku Settings, select Start on boot and follow the permission prompt there.";
        if(!unmetered(c))return "For wireless startup, connect to unmetered Wi-Fi. TabLink will check again while open.";
        return "Start once with Wireless debugging in Shizuku. If startup still fails, check Shizuku notifications and copy the current Extras key again.";
    }

    static boolean send(Context c){
        String key=key(c);
        if(key.isEmpty())return false;
        Intent intent=target(c);
        if(intent==null)return false;
        try{
            c.sendBroadcast(intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("auth",key));
            return true;
        }catch(SecurityException denied){return false;}
    }

    static void edit(Main c){
        AlertDialog.Builder dialog=new AlertDialog.Builder(c).setTitle("Start Shizuku from TabLink");
        if(configured(c))dialog.setNeutralButton("Forget key",(d,w)->{prefs(c).edit().remove("key").apply();c.automationChanged();});
        if(!supported(c)){
            dialog.setMessage("This Shizuku installation does not offer automation. Start it in Shizuku. In-app start requires a compatible manager such as thedjchi/Shizuku with automation enabled.")
                .setPositiveButton("OK",null).show();
            return;
        }
        EditText field=new EditText(c);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint("Paste the auth key");
        field.setSaveEnabled(false);
        field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        dialog.setMessage("After pairing Wireless debugging, open Control Shizuku with automation apps → View intents in Shizuku. Paste the auth value here. Turn on Start Shizuku when TabLink opens for automatic startup.")
                .setView(field).setNegativeButton("Cancel",null)
                .setPositiveButton("Save and start",(d,w)->{
                    String value=Startup.token(field.getText().toString());
                    if(value.isEmpty()){
                        android.widget.Toast.makeText(c,"Copy the 24-character Extras value, not the pairing code.",android.widget.Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs(c).edit().putString("key",value).apply();
                    c.automationChanged();
                    String result=rikka.shizuku.Shizuku.pingBinder()?"Shizuku running":
                        c.requestShizuku()?"Checking Shizuku…":help(c);
                    android.widget.Toast.makeText(c,result,android.widget.Toast.LENGTH_LONG).show();
                }).show();
    }

    private static android.content.SharedPreferences prefs(Context c){
        return c.getSharedPreferences("shizuku",Context.MODE_PRIVATE);
    }
    private static String key(Context c){return Startup.token(prefs(c).getString("key",""));}
}
