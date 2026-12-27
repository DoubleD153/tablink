package com.tablink;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** Offers the newest GitHub release. Android verifies the signature and asks before installing. */
final class Updater {
    private static final String LATEST="https://api.github.com/repos/DoubleD153/tablink/releases/latest";
    private static boolean running;

    static void check(Activity activity,boolean asked){
        if(running)return;
        running=true;
        if(asked)toast(activity,"Checking for updates…");
        new Thread(()->{
            try{
                JSONObject release=new JSONObject(new String(read(LATEST),"UTF-8"));
                // Release tags are v<versionCode>.
                long latest=Long.parseLong(release.getString("tag_name").substring(1));
                long installed=activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(),0).getLongVersionCode();
                String apk=null;
                JSONArray assets=release.getJSONArray("assets");
                for(int i=0;i<assets.length();i++){
                    JSONObject asset=assets.getJSONObject(i);
                    if(asset.getString("name").endsWith(".apk"))apk=asset.getString("browser_download_url");
                }
                String url=apk,name=release.optString("name","a new version");
                activity.runOnUiThread(()->{
                    running=false;
                    if(activity.isFinishing()||activity.isDestroyed()||Host.active)return;
                    if(latest<=installed||url==null){
                        if(asked)toast(activity,"TabLink is up to date.");
                        return;
                    }
                    new AlertDialog.Builder(activity).setTitle("Update available").setMessage(name)
                            .setNegativeButton("Later",null)
                            .setPositiveButton("Update",(d,w)->install(activity,url)).show();
                });
            }catch(Exception e){
                activity.runOnUiThread(()->{
                    running=false;
                    if(asked)toast(activity,"Update check failed • "+e.getMessage());
                });
            }
        },"TabLink-update").start();
    }

    private static void install(Activity activity,String url){
        if(!activity.getPackageManager().canRequestPackageInstalls()){
            toast(activity,"Allow TabLink to install apps, then tap Check for updates again.");
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:"+activity.getPackageName())));
            return;
        }
        if(running)return;
        running=true;
        toast(activity,"Downloading update…");
        new Thread(()->{
            PackageInstaller installer=activity.getPackageManager().getPackageInstaller();
            int id=-1;
            try{
                byte[] apk=read(url);
                PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(activity.getPackageName());
                id=installer.createSession(params);
                try(PackageInstaller.Session session=installer.openSession(id)){
                    try(OutputStream out=session.openWrite("update",0,apk.length)){
                        out.write(apk);
                        session.fsync(out);
                    }
                    int flags=PendingIntent.FLAG_UPDATE_CURRENT
                            |(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
                    session.commit(PendingIntent.getBroadcast(activity,id,
                            new Intent(activity,InstallResult.class),flags).getIntentSender());
                }
            }catch(Exception e){
                if(id!=-1)try{installer.abandonSession(id);}catch(RuntimeException ignored){}
                activity.runOnUiThread(()->toast(activity,"Update failed • "+e.getMessage()));
            }finally{
                activity.runOnUiThread(()->running=false);
            }
        },"TabLink-download").start();
    }

    private static byte[] read(String address)throws IOException{
        HttpURLConnection link=(HttpURLConnection)new URL(address).openConnection();
        link.setConnectTimeout(10000);
        link.setReadTimeout(20000);
        try{
            int code=link.getResponseCode();
            if(code==404)throw new IOException("No public release found");
            if(code!=200)throw new IOException("Server returned "+code);
            try(InputStream in=link.getInputStream()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] block=new byte[16384];
                for(int n;(n=in.read(block))>0;){
                    bytes.write(block,0,n);
                    if(bytes.size()>50_000_000)throw new IOException("Download too large");
                }
                return bytes.toByteArray();
            }
        }finally{link.disconnect();}
    }

    private static void toast(Activity activity,String message){
        Toast.makeText(activity,message,Toast.LENGTH_LONG).show();
    }
}
