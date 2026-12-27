package com.tablink;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Tablet and phone at the same scale as the landing page header. */
final class DeviceMark extends View {
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    DeviceMark(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas canvas){
        canvas.save();
        canvas.scale(getWidth()/116f,getHeight()/78f);
        ink.setColor(0xff173c40);
        canvas.drawRoundRect(17,3,114,68,9,9,ink);
        ink.setColor(0xff74e2c8);
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(2.4f);
        canvas.drawRoundRect(17,3,114,68,9,9,ink);
        ink.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(45,57,87,60,2,2,ink);
        ink.setColor(0xff0b141c);
        canvas.drawRoundRect(0,15,39,78,10,10,ink);
        ink.setColor(0xffa6c1ce);
        ink.setStyle(Paint.Style.STROKE);
        canvas.drawRoundRect(2,19,35,76,6,6,ink);
        ink.setStyle(Paint.Style.FILL);
        canvas.drawCircle(18.5f,25,1.6f,ink);
        canvas.restore();
    }
}
