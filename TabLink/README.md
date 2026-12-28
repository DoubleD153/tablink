# TabLink 1.32

## Wireless DeX preview
Existing 1.26 pairings carry over. For a new pair, follow the USB steps below. For subsequent connections start Wireless DeX on both devices without plugging in.

## Hotspot delivery
The hotspot reader uses three reusable packet slots, including the one being processed. This lets the network read continue during short decoder input waits without discarding H.264 references. Exact silence travels as a marker which the tablet unpacks into the original 10 ms block. Quiet nonzero samples stay intact.

In Stream details, phone send measures the time to write a video frame, including waiting on the stream writer. Tablet feed measures from packet completion through decoder input buffer acquisition. The five-second peaks help locate a slowdown but are not measurements of end-to-end controller lag.

## Hotspot motion
Smooth hotspot motion is enabled by default on the tablet. It schedules decoded frames using the source frame intervals with up to 14 ms of extra planned wait. When frames fall well behind, the tablet can discard stale decoded pictures. Disable the setting and reconnect to compare. In faster hotspot mode the phone requests keyframes every three seconds to reduce periodic traffic bursts.

Stream details reports maximum frame gaps over five seconds. Source uses encoder presentation timestamps, arrival uses complete video packets read by the tablet, and release measures when decoded pictures are sent to the surface. These stages include application scheduling. They cannot measure the game's internal frame rate or the physical display. Skips over five seconds are separate from the session total.

## Hotspot performance
Choose Hotspot on the tablet. Faster hotspot video defaults on for compatible hardware. It caps the stream at 1600 × 900 or 1600 × 1000, keeps smaller profiles intact and starts at up to 16 Mbps. Turn it off in tablet Settings and reconnect for full resolution. Compatibility mode skips this optimization.

Auto reduces bitrate after repeated slow readings and restores it gradually up to the selected quality. It can now reach 8 Mbps under congestion, or stay at 4 Mbps for Fast. The phone requests a smaller socket send buffer during hotspot sessions. USB and Use IP retain their fixed rates. Stream round trip includes application queueing and shows the latest, average and peak over up to 20 samples. It is separate from tablet decoder timing.

On the phone use Session settings → Video quality to select a fixed rate or return to Auto · hotspot. Reconnecting resets this override.

## Experimental UDP video
On the tablet enable Settings → Experimental UDP video, then reconnect. Update both devices. Only video moves to UDP. Pairing, keys, touch and audio stay on TLS, and video falls back to TLS if UDP can't connect within two seconds. The phone sends a fresh AES-256-GCM key over TLS for each session. One lost datagram in each group of eight is rebuilt from parity (about 12% more data). Other losses are requested again. A frame still incomplete after about 80 ms is abandoned: the picture holds until a requested keyframe arrives, and Auto bitrate steps down once. Stream details reports repaired, re-asked and breaks.

This helps when delay comes from TCP waiting for a lost packet. It can't remove pauses in the Wi-Fi radio itself.

## Wireless picture
With Extra wireless detail enabled on the phone, Sharp starts at 40 Mbps and Game at 28 Mbps. Battery saver and the other quality levels retain their rates. If Wi-Fi struggles, disable Extra wireless detail or lower the live bitrate in Session settings.

On the tablet use ⋮ → Shadow detail → Reduce wireless grain to compare the filter on the current scene. It uses only the current frame. Compatibility mode bypasses it. For direct wireless display, disable grain reduction, sharpening and shadow cleanup.

## First pairing

Update both devices. With USB disconnected, select **Pair wireless via USB → Pair** on each, then connect them directly within two minutes. Check for the paired notice on both. End the session and unplug. To replace a pairing use Settings → Forget wireless pairing on both devices.

Start Shizuku, enable the phone hotspot (prefer 5 GHz), and join it from the tablet. Start **Wireless DeX** on the phone, then **Wireless DeX → Hotspot** on the tablet. Alternatively join the same private Wi-Fi and use **Use IP** with the phone's displayed Wi-Fi address. Guest network isolation can block connections. Only private IPv4 is supported.

The phone listens on TCP 48577 for up to 90 seconds when explicitly started. The tablet tries for about 25 seconds. Devices exchange public certificates only over the trusted cable. TLS 1.3 requires both peer certificates to match those pins. The tablet's Stream details shows the latest application round trip, including queueing, separately from decoder time. It does not measure controller-to-screen latency.

## USB

TabLink connects a Samsung phone to a tablet over USB-C. The main screen starts DeX automatically when USB and the authorized Shizuku service are both ready. If needed, select Connect DeX on the phone and Connect on the tablet. The tablet waits on a connection screen while the phone prepares DeX.

## Automatic video and audio
DeX video starts independently of Android screen capture. Audio stays on the phone by default, including after updating from an earlier version. For tablet audio, tap Session settings → Enable audio on the phone and approve Android's recording and sharing prompts. To request audio every time, enable Ask to stream audio on connect.

## Display and performance
The stream is SDR. The tablet checks the active display for supported HDR types in Settings and Stream details. This is a capability check only.

Try Game in the phone's picture quality list with Battery saver off. At 16:10 this sends 1600 × 1000 at 18 Mbps instead of 1920 × 1200. At 16:9 Game uses 1280 × 720. The previous presets are unchanged. For the first hardware decoder attempt, the tablet requests extra processing capacity at supported sizes and sends an additional runtime low latency hint. Video FPS stays at 60 or 30.

## Decoder latency
The tablet prefers hardware AVC decoders that advertise low latency at the negotiated size and 60 fps. It requests low latency, uses decode order where supported for TabLink's no-B-frame stream, and falls back to the existing decoder setup if configuration fails. Compatibility mode keeps Android's standard decoder selection.

Open ⋮ → Stream details on the tablet during gameplay. The decoder line reports the requested mode, not a guarantee that a driver honors it. Average and p95 cover the last 120 measured, non-skipped pictures from decoder input submission to output selection. They exclude USB transfer, GPU filtering and display scanout. Compare the same scene and video settings. A lower p95 means fewer long decode delays near the slow end of the sample.

The tablet also edits the H.264 header so the decoder knows no picture arrives out of order and does not need to hold any back. Stream details shows whether the header needed the change. If it says the phone already sets low delay, no difference is expected. Turn off Low-delay video header in the tablet's settings to compare. Compatibility mode skips it.

While the stream is on screen the tablet asks for a 60 Hz display mode, so 60 fps video is not shown at uneven intervals on a 90 Hz panel. Stream details shows the rate Android is actually using. The normal setting returns after disconnecting.

## USB defaults and power
Update both devices and unlock them before connecting. Select TabLink and Always or Use by default in Android's USB prompt if available. Android may ask again when switching to accessory mode. Only choose a default when connecting the intended pair. Samsung mobile and Android accessory USB product IDs can also match other devices. If a USB prompt never appears, try opening TabLink manually on both screens. Android controls the chooser and which defaults are remembered.

On the phone, Settings → Prefer tablet as USB host and charger is on by default. When an authorized Shizuku helper is available during setup, TabLink requests that the phone receive power and act as the USB peripheral. It does not change the system-wide USB mode. Unsupported or denied role swaps fall back to the original video path. The phone's connected screen reports host direction and battery status. A low charging current may not cover the power consumed by DeX. If necessary, open the USB notification on the tablet and select USB controlled by → This device, then Charge connected device if offered. Reconnect if the stream stops.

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
    
    javac -d out app/src/main/java/com/tablink/{DecodeStats,AudioProbe,ScreenScale,Wire,Startup,VideoProfile,SpsPatch,UdpVideo}.java tests/*.java
    for t in Test ScaleTest AudioTest ConnectTest PanelTest StatsTest ExtendTest QualityTest TouchTest HeaderTest UdpTest; do java -ea -cp out com.tablink.$t; done

These local checks do not exercise Android hardware.
