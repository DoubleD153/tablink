package com.tablink;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import rikka.shizuku.Shizuku;
import static android.view.View.*;

final class PhoneControls {
    private final Main activity;
    private final Button session;
    private long nextCheck;
    PhoneControls(Main activity, LinearLayout box) {
        this.activity=activity;
        session=activity.action(box,"Session settings",v->session());
    }

    private void session(){
        String audio=Host.hasAudio()?"Turn off audio":"Enable audio";
        new AlertDialog.Builder(activity).setTitle("DeX session")
            .setOnKeyListener((dialog,key,event)->activity.blockPad(event))
            .setItems(new String[]{"Video quality · "+Host.videoRate+" Mbps",audio},(d,i)->{
                if(i==0)chooseRate();
                else if(Host.hasAudio())Host.disableAudio();
                else activity.requestLiveAudio();
            }).setNegativeButton("Done",null).show();
    }

    void startup(){
        if(activity.startingShizuku || activity.startFailed || !ShizukuStart.canRequest(activity))setup();
        else if(!activity.requestShizuku())setup();
    }

    void setup(){
        boolean supported=ShizukuStart.supported(activity);
        AlertDialog.Builder dialog=new AlertDialog.Builder(activity).setTitle("Shizuku setup")
            .setMessage(ShizukuStart.startupStatus(activity))
            .setNeutralButton("Open Shizuku",(d,w)->openShizuku());
        if(supported){
            dialog.setNegativeButton("Edit key",(d,w)->ShizukuStart.edit(activity));
            if(!Shizuku.pingBinder() && !activity.startingShizuku && ShizukuStart.canRequest(activity))
                dialog.setPositiveButton("Start now",(d,w)->{activity.automationChanged();activity.requestShizuku();});
            else dialog.setPositiveButton("Done",null);
        }else{
            dialog.setNegativeButton("Close",null);
            dialog.setPositiveButton("Compatible version",(d,w)->open(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/thedjchi/Shizuku/releases/latest"))));
        }
        dialog.show();
    }

    private void openShizuku(){
        Intent launch=activity.getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if(launch==null)launch=new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/thedjchi/Shizuku/releases/latest"));
        open(launch);
    }
    private void open(Intent intent){
        try{activity.startActivity(intent);}
        catch(RuntimeException e){android.widget.Toast.makeText(activity,"Open Shizuku manually",android.widget.Toast.LENGTH_LONG).show();}
        nextCheck=0;
    }
    private void chooseRate() {
        int[] targets = Host.usingHotspot()?new int[]{0,4,8,18,28,40}:new int[]{4,8,18,28,40};
        int current=Host.automatic()?0:Host.videoRate;
        String[] labels = new String[targets.length];
        int selected = -1;
        for (int i = 0; i < targets.length; i++) {
            labels[i] = targets[i]==0?"Auto · hotspot":targets[i] + " Mbps";
            if (targets[i] == current) selected = i;
        }
        new AlertDialog.Builder(activity).setTitle("Bitrate for this session")
                .setOnKeyListener((dialog,key,event)->activity.blockPad(event))
                .setSingleChoiceItems(labels, selected, (dialog,index) -> {
                    Host.changeRate(targets[index]);
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }


    void refresh(boolean live,boolean desktop,Button service,Button dex){
        boolean ready=Shizuku.pingBinder();
        session.setVisibility(desktop && !activity.assisted.busy()?VISIBLE:GONE);
        dex.setVisibility(live && !desktop && ready && !activity.assisted.busy()?VISIBLE:GONE);
        boolean need=!ready && !desktop && (!activity.busy || live);
        service.setVisibility(need?VISIBLE:GONE);
        long now=SystemClock.elapsedRealtime();
        if(need && now>=nextCheck){
            String message=activity.startingShizuku?"Starting Shizuku…  ·  Details":
                activity.startFailed?"Shizuku needs attention":ShizukuStart.action(activity);
            if(!message.contentEquals(service.getText()))service.setText(message);
            nextCheck=now+1000;
        }
    }
}
