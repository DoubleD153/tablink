package com.tablink;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.provider.Settings;
import android.widget.Toast;

public final class GuardTile extends TileService {
    @Override public void onStartListening(){super.onStartListening();refresh();}
    private void refresh(){
        Tile tile=getQsTile();
        if(tile==null)return;
        boolean on=GameGuard.enabled();
        tile.setLabel("Game Guard");
        tile.setSubtitle(on?"Hold screen to exit":Host.connected?"Dim and block touch":"Connect TabLink first");
        tile.setState(on?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        tile.updateTile();
    }
    @Override public void onClick(){
        super.onClick();
        if(isLocked())return;
        if(!Host.connected || !Settings.canDrawOverlays(this)){
            Toast.makeText(this,"Connect TabLink and allow Appear on top on the phone.",Toast.LENGTH_LONG).show();
            return;
        }
        GameGuard.toggle();
        refresh();
    }
}
