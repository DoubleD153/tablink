package com.tablink;
import android.app.Activity;
import android.os.Bundle;
public final class Welcome extends Activity {
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        int actual=getWindowManager().getDefaultDisplay().getDisplayId();
        if(actual<=0||actual!=Host.panel){
            Host.panelNote="Android redirected the test to the phone.";
            finish();return;
        }
        Host.panelNote="Test app opened on display "+actual+". Choose a game on the phone.";
        setContentView(PanelScreen.card(this,"App launch confirmed","Android opened this test app on display "+actual));
    }
}
