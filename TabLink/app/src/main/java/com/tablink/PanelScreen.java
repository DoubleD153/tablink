package com.tablink;

import android.app.Presentation;
import android.content.Context;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import android.graphics.Color;

// A display-local window, independent of Android's cross-display activity policy.
final class PanelScreen extends Presentation {
    PanelScreen(Context c,Display display){super(c,display,android.R.style.Theme_Material_NoActionBar_Fullscreen);}
    static View card(Context c,String title,String sub){
        LinearLayout box=new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xff091923);
        TextView brand=new TextView(c);
        brand.setText("TABLINK   /   USB");
        brand.setLetterSpacing(.14f);
        brand.setTextSize(15);
        brand.setTextColor(0xff70e4c9);
        box.addView(brand);
        TextView heading=new TextView(c);
        heading.setGravity(Gravity.CENTER);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(32);
        heading.setText(title);
        box.addView(heading);
        TextView detail=new TextView(c);
        detail.setText(sub);detail.setGravity(Gravity.CENTER);
        detail.setTextColor(0xffbed1df);detail.setTextSize(17);
        box.addView(detail);
        LinearLayout strip=new LinearLayout(c);
        int dp=Math.round(c.getResources().getDisplayMetrics().density);
        for(int color:new int[]{0xff56d8bb,0xff65abea,0xffbc9af7,0xffffbd64,0xfffc8777}){
            View block=new View(c);block.setBackgroundColor(color);
            strip.addView(block,new LinearLayout.LayoutParams(52*dp,5*dp));
        }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.setMargins(0,18*dp,0,10*dp);box.addView(strip,lp);
        TextClock time=new TextClock(c);time.setTextColor(0xffbed1df);
        time.setFormat12Hour("h:mm:ss a");time.setFormat24Hour("HH:mm:ss");
        time.setTextSize(19);box.addView(time);
        return box;
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        setContentView(card(getContext(),"Extended screen ready","Choose Open app on tablet on your phone"));
        getWindow().setLayout(-1,-1);
    }
}
