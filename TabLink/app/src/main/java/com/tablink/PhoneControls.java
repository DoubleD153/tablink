package com.tablink;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;

final class PhoneControls {
    private final Main activity;
    private final SharedPreferences prefs;
    private final Button shizuku, repeat, rate, audio;
    private final TextView sound, consent;
    private ComponentName saved;
    private long nextCheck;

    PhoneControls(Main activity, LinearLayout box) {
        this.activity = activity;
        prefs = activity.getPreferences(Context.MODE_PRIVATE);
        shizuku = button(box, "Check Shizuku");
        shizuku.setOnClickListener(v -> {
            if (activity.startFailed && !Shizuku.pingBinder()) {
                new AlertDialog.Builder(activity).setTitle("Shizuku did not start")
                    .setMessage(ShizukuStart.help(activity))
                    .setPositiveButton("Retry",(d,w)->activity.requestShizuku())
                    .setNeutralButton("Open Shizuku",(d,w)->openShizuku())
                    .setNegativeButton("Cancel",null).show();
                return;
            }
            if (!Shizuku.pingBinder() && activity.requestShizuku())
                Toast.makeText(activity, "Starting Shizuku…", Toast.LENGTH_SHORT).show();
            else if (ShizukuStart.supported(activity)) ShizukuStart.edit(activity);
            else openShizuku();
        });
        repeat = button(box, "");
        loadGame();
        repeat.setOnClickListener(v -> {
            loadGame();
            if (saved == null) {
                Toast.makeText(activity, "Choose a game again", Toast.LENGTH_SHORT).show();
            } else if (Shizuku.pingBinder()) {
                activity.assisted.begin(saved, Host.panel, true);
            } else {
                openShizuku();
            }
        });
        consent = activity.label(box, "For audio, approve Android’s recording and screen sharing prompts. "
                + "Eligible media from other apps may also play on the tablet.", 14, 0xffbed1df);
        rate = button(box, "");
        rate.setOnClickListener(v -> chooseRate());
        sound = activity.label(box, "", 15, 0xffbed1df);
        audio = button(box, "");
        audio.setOnClickListener(v -> {
            if (Host.hasAudio()) Host.disableAudio();
            else activity.requestLiveAudio();
        });
    }

    private Button button(LinearLayout box, String title) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setText(title);
        box.addView(b);
        return b;
    }

    void loadGame() {
        saved = ComponentName.unflattenFromString(prefs.getString("lastGame", ""));
        if (saved == null) return;
        try {
            PackageManager pm = activity.getPackageManager();
            ActivityInfo info = pm.getActivityInfo(saved, 0);
            if (!info.exported || !info.enabled) saved = null;
            else repeat.setText("Play " + info.loadLabel(pm) + " • Game display");
        } catch (PackageManager.NameNotFoundException missing) {
            saved = null;
        }
    }

    boolean openShizuku() {
        Intent launch = activity.getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (launch == null) launch = new Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"));
        try {
            activity.startActivity(launch);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(activity, "Open the Shizuku app to start the service.", Toast.LENGTH_LONG).show();
            return false;
        }
        nextCheck = 0;
        return true;
    }

    private void chooseRate() {
        int[] targets = {4,8,18,28,40};
        String[] labels = new String[targets.length];
        int selected = -1;
        for (int i = 0; i < targets.length; i++) {
            labels[i] = targets[i] + " Mbps";
            if (targets[i] == Host.videoRate) selected = i;
        }
        new AlertDialog.Builder(activity).setTitle("Bitrate for this session")
                .setOnKeyListener((dialog,key,event)->activity.blockPad(event))
                .setSingleChoiceItems(labels, selected, (dialog,index) -> {
                    Host.changeRate(targets[index]);
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void setText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    void refresh(boolean live, boolean gaming) {
        boolean connected = Host.connected;
        boolean setup = !Host.active && !activity.busy;
        boolean needService = (setup && activity.second.isChecked()) || (live && !gaming);
        shizuku.setVisibility(needService ? VISIBLE : GONE);
        long now = SystemClock.elapsedRealtime();
        if (needService && now >= nextCheck) {
            boolean ready = Shizuku.pingBinder();
            setText(shizuku, activity.assisted.ready() ? "Shizuku • launcher ready" :
                    ready ? "Shizuku running" : activity.startingShizuku ? "Starting Shizuku…" :
                    activity.startFailed ? "Shizuku • retry or open" : !ShizukuStart.supported(activity) ? "Open Shizuku • start service" :
                    ShizukuStart.configured(activity) ? "Start Shizuku" : "Set up Shizuku start");
            shizuku.setEnabled(!ready && !activity.startingShizuku);
            nextCheck = now + 1500;
        }
        repeat.setVisibility(live && !gaming && saved != null ? VISIBLE : GONE);
        consent.setVisibility(setup && activity.audio.isChecked() ? VISIBLE : GONE);
        rate.setVisibility(connected ? VISIBLE : GONE);
        sound.setVisibility(connected ? VISIBLE : GONE);
        audio.setVisibility(connected ? VISIBLE : GONE);
        if (connected) {
            setText(rate, Host.videoSize + "  •  " + Host.videoRate + " Mbps  •  Change");
            setText(sound, Host.soundStatus);
            setText(audio, Host.hasAudio() ? "Turn audio off" : "Enable audio");
        }
    }
}
