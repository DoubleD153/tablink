# TabLink USB 1.18

## Changes in 1.18
On the phone, enable Extend screen and Start Shizuku when TabLink opens. Save the automation key from thedjchi/Shizuku. App launch and USB connection share a single start request for up to 60 seconds. To start after a reboot, use Open Shizuku for boot settings and enable Start on boot and Watchdog in the manager. TabLink shows whether the key is saved and checks the manager's background start permission and boot setting. Stock Shizuku still needs a manual start.

While the DeX display is starting or active, TabLink ignores controller input delivered to its phone menus. Touch still works. If the phone has focus, tap the tablet to return focus to DeX.

## Changes in 1.17
On the tablet, tap ⋮ → Shadow detail during playback. Natural (default) gently smooths grain in dark regions. Deep darkens them further. Compare with Off on the same scene. The grayscale reference is drawn by the tablet outside the video, so its first block shows the darkest black your screen can display. For the lowest latency select Off, disable GPU sharpening and reconnect. Compatibility mode skips both GPU filters.

The phone requests BT.709 limited-range SDR for AVC, with automatic fallback to the previous configuration. Bright scenes keep their original levels. No previous video frames are blended.

## Changes in 1.16
With an automation key, USB setup and Shizuku startup run together. If startup fails, tap Shizuku → Retry or Open. The external manager is still required. The thedjchi fork needs its background start permission and a successful manual start using Wireless debugging.

With independent lock enabled, TabLink requests a screen wake lock for the new tablet display group only. Check the phone status for the result. This can increase battery use. Samsung may still suspend playback. The encoder uses the previous one-second keyframe interval again. For 1920 × 1200 on a Tab A9+, choose 16:10, Sharp or Maximum, and leave Battery saver off.

## Lock and Shizuku start
Before connecting, enable **Keep tablet active when phone locks** in phone Settings. Start DeX or Game display, then press the phone's side button. The tablet can remain accessible to anyone nearby. Android or Samsung may decline this mode or suspend the display. Blackout is a visual fallback only. Mirroring and audio capture can stop on lock. The optional foreground controller relay stops on lock, so use native controller input.

With [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku), pair Wireless debugging once and copy the automation auth value from View intents. Use Settings → Shizuku auto-start key → Save and start. Leave Prepare Shizuku on Connect enabled. Stock Shizuku requires starting in the manager when stopped.

The optional controller relay prioritizes recent stick positions when Android falls behind. Button, D-pad and trigger transitions retain their order. DeX uses native Android input. For fastest visual response, use 60 fps with Battery saver off.

## Automatic connection
Plug in the cable and open TabLink on both devices. Each connects without tapping Connect. After Stop or Cancel, tap Connect or replug the cable.

## Automatic DeX
With Extend screen on and Shizuku running, DeX starts once the tablet connects and the phone screen blacks out (hold to wake). If Shizuku stops and comes back, DeX starts again. Turn this off under Settings.

## Battery
On the phone, check Battery saver before connecting (30 fps, Balanced bitrate). Once connected, Black out phone screen keeps the stream running at minimum brightness; hold to wake. Lower the tablet brightness too.

## Updates
The app checks GitHub releases at launch, and from Settings > Check for updates. This needs a public repository and the TABLINK_KEYSTORE_B64 Actions secret, so that every release is signed with the same key. Releases are published from main. Raise versionCode for each release.

## DeX on the tablet (experimental)
Needs a phone on One UI 8 or later, with Shizuku running. Turn on Extend screen, connect both devices, then tap Start DeX on tablet on the phone. Use a Bluetooth mouse or keyboard paired to the phone. Touching the tablet controls DeX or the Shizuku game display (not Standard Extend). Tap the ⋮ corner button for picture size, details and disconnect.
Install 1.1 on both devices. Use a trusted direct data cable, both devices unlocked, USB tethering off. Transfers are not encrypted. Start with a low tablet media volume.

## Mirror
On the phone check Send game and media audio if desired. Direct decoding and Fast quality are the defaults. Enable GPU upscale + sharpen on the tablet before connecting if preferred. Tap Connect on both devices and accept the Android prompts. Tap the image for Full, Zoom or Fit. GPU mode interpolates and sharpens the image in one pass. It may add latency. Detail increases bitrate and device load. Try Balanced for stutter or Fast for minimum load.

## Game Guard on the phone
In mirror mode, choose Game Guard and grant Appear on top to TabLink USB. Return and choose Game Guard again to add the optional tile. After connecting and starting a game, use the phone Quick Settings tile, then close Quick Settings. Alternatively press Game Guard in the connected phone app, choose Start in 15 seconds and open the game. Hold anywhere near the middle of the phone display for two seconds to restore normal touch. Turning off the tile or stopping the stream also removes the overlay.

This is an accidental touch guard. It keeps the phone unlocked. Never leave it unattended. Locking the phone ends Android capture. The overlay requests dimming and screen wake while streaming without changing global settings or taking gamepad focus. Android may ignore brightness requests or hide overlays in certain apps. Keep the controller paired to the phone. Keep system navigation accessible. If necessary lock the phone to stop sharing.

On the tablet hold the picture to see decoder turnaround averaged over the last completed group of 30 rendered frames, plus a session count of skipped decoded frames. This excludes input, game, encoding, transfer, upscaling and physical display time.

## Sound
Android requires recording permission on the phone for playback capture. The microphone is not used. Other eligible playback may also be sent. The phone can still play audio. In the connected phone app tap Test tablet sound to send a brief tone over USB even with capture off. Long-press the picture to check the received audio. If no tone is audible check media volume and Bluetooth, or turn on Prefer tablet speakers in tablet settings before connecting. If you hear the tone but receive silence, check phone and game volume and try a different app. Some apps block capture.

## Extend screen
Update both devices. On the phone select Extend screen, leave audio off, and select Fast. On the tablet leave GPU sharpening off. Tap Connect on each device and keep the phone app visible. When audio is off, Extend uses the USB foreground service and a separate Android display. Turning on sound requires screen capture consent for playback audio. Mirroring still uses Android screen capture.

1. Look for the color strip and running clock. This test picture is an Android Presentation shown on the phone’s virtual display. It travels through the same encoder and USB link as games. Check the encoded frame count on the phone. A rising count does not by itself confirm that the tablet is displaying content.
2. Tap Test app launch. Look for App launch confirmed and the display number on the tablet. It verifies TabLink’s test activity. Android can still block other apps. Use Show test picture to check the link again. Hide the test picture to uncover a running app.
3. Tap Open app on tablet and pick a game. Stop a previous phone instance first if Android keeps reusing it. Apps can return to the phone, refuse a secondary screen or retain controller focus there. If the screen stays black, report both devices’ status, including frame count and which test worked. Protected content can appear black. Disable Extend for mirroring.

Extend uses a public own-content presentation display when available. A private fallback can limit external app launches. Keep sensitive apps closed. It does not provide Samsung DeX or inject input. Standard HD is the default. Optional 16:10 is under phone Settings.

| Preset | Standard HD | Optional 16:10 |
|---|---|---|
| Detail | 1920 × 1080 | 1920 × 1200 |
| Balanced | 1920 × 1080 | 1600 × 1000 |
| Fast | 1280 × 720 | 1280 × 800 |

## Checks
Use JDK 17, Gradle 8.9 and Android SDK 35. Run gradle assembleDebug in TabLink.
    
    javac -d out app/src/main/java/com/tablink/{DecodeStats,AudioProbe,ScreenScale,Wire,Startup}.java tests/*.java
    for t in Test ScaleTest AudioTest ConnectTest PanelTest StatsTest ExtendTest; do java -ea -cp out com.tablink.$t; done

These local checks do not exercise Android hardware.
