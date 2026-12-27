# TabLink USB 1.19

TabLink connects a Samsung phone to a tablet over USB-C. The main screen starts DeX automatically when USB and the authorized Shizuku service are both ready. If needed, select Connect DeX on the phone and Connect on the tablet. The tablet waits on a connection screen while the phone prepares DeX.

## Phone setup
In TabLink, open Settings → Shizuku setup before connecting. If the manager only supports manual start, use Open Shizuku or review the compatible manager link. TabLink cannot silently replace another app or grant it permissions.

With [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku), pair and start once using Wireless debugging. Set up Start on boot in the manager and follow its permission prompt. In View intents copy the 24-character Extras value. Enter it in TabLink using Edit key and enable Start Shizuku when TabLink opens. The key stays local. The manager handles wireless debugging and may change debugging settings. On wireless startup its worker can wait for unmetered Wi-Fi.

TabLink checks the service, the key format, the manager's background permission and network status. A saved key can still be stale. Check manager notifications if startup stalls. If the manager starts late, TabLink checks again while connected and automatically continues into DeX. Tap the tablet to focus DeX. Phone menu controls ignore controller input during DeX.

## Settings
The previous launcher, mirror, relay and test controls are removed from the menu. Picture and audio preferences are preserved. Session settings on the connected phone let you change bitrate and audio. Hold the black screen to wake it. Blackout is cosmetic. Keep tablet active when phone locks allows anyone near the tablet to use it. Samsung may suspend the display or stop captured audio.

On the tablet, use ⋮ → Shadow detail to compare Off, Natural and Deep. Select Off and disable sharpening before connecting for direct display. Compatibility mode skips GPU processing.

Disconnect before using Settings → Check for updates. Update both devices.
 
## Checks
Use JDK 17, Gradle 8.9 and Android SDK 35. Run gradle assembleDebug in TabLink.
    
    javac -d out app/src/main/java/com/tablink/{DecodeStats,AudioProbe,ScreenScale,Wire,Startup}.java tests/*.java
    for t in Test ScaleTest AudioTest ConnectTest PanelTest StatsTest ExtendTest; do java -ea -cp out com.tablink.$t; done

These local checks do not exercise Android hardware.
