package com.tablink;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.widget.EditText;

/** Asks the thedjchi Shizuku fork to start in the background, using the key it shows its owner. */
final class ShizukuStart {
    private static final String SHIZUKU="moe.shizuku.privileged.api";

    static boolean configured(Context c){return !key(c).isEmpty();}

    static boolean send(Context c){
        String key=key(c);
        if(key.isEmpty())return false;
        c.sendBroadcast(new Intent(SHIZUKU+".START").setPackage(SHIZUKU)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("auth",key));
        return true;
    }

    static void edit(Context c){
        EditText field=new EditText(c);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint("Paste the auth key");
        field.setText(key(c));
        new AlertDialog.Builder(c).setTitle("Start Shizuku from TabLink")
                .setMessage("In the thedjchi Shizuku app, find Control Shizuku with automation apps, tap View intents, and copy the Extras value.")
                .setView(field).setNegativeButton("Cancel",null)
                .setPositiveButton("Save",(d,w)->prefs(c).edit().putString("key",field.getText().toString().trim()).apply())
                .show();
    }

    private static android.content.SharedPreferences prefs(Context c){
        return c.getSharedPreferences("shizuku",Context.MODE_PRIVATE);
    }
    private static String key(Context c){return prefs(c).getString("key","");}
}
