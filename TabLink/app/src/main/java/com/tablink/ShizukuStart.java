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

    static String startupStatus(Context c){
        if(!supported(c))return "This manager does not expose automatic start. Use Open Shizuku to start it manually.";
        String boot="Check in Shizuku";
        try{
            android.content.ComponentName receiver=new android.content.ComponentName(
                    SHIZUKU,"moe.shizuku.manager.receiver.BootCompleteReceiver");
            int state=c.getPackageManager().getComponentEnabledSetting(receiver);
            boot=state==android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED?"On":"Off";
        }catch(RuntimeException unavailable){ /* Manager may not expose component state. */ }
        return "Automation key • "+(configured(c)?"Saved":"Missing")+
            "\nBackground start permission • "+(backgroundAllowed(c)?"Granted":"Missing")+
            "\nStart on boot • "+boot+
            "\n\nIn Shizuku Settings, enable Start on boot and Watchdog. For wireless startup, start once using Wireless debugging and connect to unmetered Wi-Fi. Check Shizuku notifications if it needs permission.";
    }

    static String help(Context c){
        if(!supported(c))return "Start Shizuku in its manager.";
        if(!configured(c))return "Save the Shizuku automation key in TabLink Settings.";
        if(!backgroundAllowed(c))return "Shizuku needs its background start permission. Check the Shizuku notification and settings.";
        return "Check unmetered Wi-Fi, Wireless debugging, and the automation key. Start once in Shizuku using Wireless debugging.";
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
                    String value=field.getText().toString().trim().replaceFirst("^auth[:=] *","").trim();
                    if(value.isEmpty())return;
                    prefs(c).edit().putString("key",value).apply();
                    c.automationChanged();
                    String result=rikka.shizuku.Shizuku.pingBinder()?"Shizuku running":
                        c.requestShizuku()?"Checking Shizuku…":"Unable to request start";
                    android.widget.Toast.makeText(c,result,android.widget.Toast.LENGTH_LONG).show();
                }).show();
    }

    private static android.content.SharedPreferences prefs(Context c){
        return c.getSharedPreferences("shizuku",Context.MODE_PRIVATE);
    }
    private static String key(Context c){return prefs(c).getString("key","");}
}
