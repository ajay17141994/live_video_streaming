# LanCall

Android peer-to-peer video calls on a local Wi-Fi network or phone hotspot. One phone is the **host** and runs the signaling server inside the app. The other phone is the **guest**. After the WebRTC handshake, audio and video travel directly between the two devices.

There is no Firebase, Supabase, cloud API, or external Node/Python process. Signaling is a WebSocket server written in Kotlin and bound to the host phone. Media uses the WebRTC Android SDK through a Kotlin Turbo Module.

This project targets **Android only**. The iOS template from React Native is unused.

## What you need

- Node.js 22 or newer
- JDK 17 (the React Native 0.89 Android build uses this)
- Android SDK 37, build-tools, and platform-tools
- Two physical Android phones on the same Wi-Fi, or one phone sharing a hotspot and the other joined to it
- A USB cable (or `adb` over Wi-Fi) to install the app

```bash
cd LanCall
npm install
npm run android
```

`npm run android` installs the debug build and expects Metro (`npm start`) on the computer. For a build you can install with no computer attached, use the release APK below.

## Two-phone walkthrough

1. Install the same build on both phones.
2. Put both phones on one Wi-Fi network. If the router isolates clients from each other, use a hotspot from the host phone instead and join it from the guest.
3. On phone A, tap **Host a room**, then **Start room**. Leave that screen open. It shows a 6-character room code and an IP address such as `192.168.1.8:9090`.
4. On phone B, tap **Join a room**. Allow nearby-device access so the phone can scan for the host. Tap the discovered row, or type the IP, port, and room code, then tap **Connect**.
5. When the guest says it is in the room, tap **Start video call**. Allow the camera and microphone on both phones.
6. On the host, accept or decline the incoming call.
7. After accept, each phone shows the remote picture full-frame and the local camera in the corner. Mute, camera on/off, flip, and end are on the bar under the video.

## Architecture

```mermaid
flowchart LR
  subgraph hostPhone [Host phone]
    hostUi[React Native UI]
    hostModule[NativeLanCall Turbo Module]
    server[WebSocket signaling server]
    nsdReg[NSD registration]
    hostPc[WebRTC peer connection]
    hostUi --> hostModule
    hostModule --> server
    hostModule --> nsdReg
    hostModule --> hostPc
  end

  subgraph guestPhone [Guest phone]
    guestUi[React Native UI]
    guestModule[NativeLanCall Turbo Module]
    nsdScan[NSD discovery]
    socket[WebSocket client]
    guestPc[WebRTC peer connection]
    guestUi --> guestModule
    guestModule --> nsdScan
    guestModule --> socket
    guestModule --> guestPc
  end

  nsdScan -.->|mDNS on the LAN| nsdReg
  socket -->|ws://host:9090 JSON| server
  guestPc <-->|RTP audio and video, host ICE only| hostPc
```

The React Native layer is the product UI. It does not create peer connections or touch the camera. Those live in `CallEngine`, which is the Kotlin object the Turbo Module and the video view both talk to.

| Native method | What it does |
| --- | --- |
| `startLocalServer` / `stopLocalServer` | Binds and tears down the on-device WebSocket server, publishes NSD, shows the room code |
| `startDiscovery` / `stopDiscovery` | Browses `_lancall._tcp` and reports hosts |
| `connectToHost` / `disconnect` | Guest dials the host and joins the room code |
| `startVideoCall` | Guest asks the host to ring |
| `acceptCall` / `rejectCall` | Host answers or declines |
| `switchCamera` | Front / rear camera |
| `toggleMicrophone` / `toggleCamera` | Mute and camera privacy shutter |
| `endCall` | Either side hangs up and releases the capturer |
| `getSnapshot` | Current engine state, used when the UI subscribes |

Events come back on `onSessionEvent`. The video surfaces are the Fabric component `RtcVideoView` (`stream="local"` or `stream="remote"`).

## Signaling flow

No STUN or TURN server is configured. WebRTC gathers **host** candidates only (the phones' own LAN addresses). That is enough when both devices can address each other directly, and it keeps the demo off the public internet.

```mermaid
sequenceDiagram
  participant Guest
  participant Host
  Guest->>Host: join {roomId, deviceName}
  Host-->>Guest: joined
  Guest->>Host: call-invite
  Host-->>Guest: call-accept or call-reject
  Note over Guest,Host: Cameras start only after accept
  Guest->>Host: SDP offer
  Host-->>Guest: SDP answer
  Guest->>Host: ICE candidates
  Host->>Guest: ICE candidates
  Note over Guest,Host: RTP flows on the LAN
  Guest->>Host: call-end
```

Other messages: `resume` / `resume-ok` after a signaling socket drops mid-call, and `ice-restart` when ICE reports failure while the socket is still up. A guest that loses Wi-Fi retries the socket with backoff. The host keeps the room open for 20 seconds so the same call can renegotiate. After that the capturer is released.

The wire format is small JSON objects. The type field is one of `join`, `joined`, `join-rejected`, `call-invite`, `call-accept`, `call-reject`, `offer`, `answer`, `ice`, `call-end`, `resume`, `resume-ok`, `ice-restart`.

## Connection handling and lifecycle

- **Permissions.** The guest asks for nearby-device access (or location on Android 12 and below) before NSD. Camera and microphone are requested when a call is placed or accepted, not when the room opens. A denial surfaces in the UI with a link to system settings. The native side checks again and will not open the capturer without both grants.
- **Notifications and the foreground service.** Hosting and an active call start `LanCallService`. A call uses the camera and microphone foreground-service types so Android does not kill capture when the app is backgrounded. Hosting with nobody in a call uses the special-use type, because a LAN socket server is not a Bluetooth/USB connected device. If notifications are denied, the room still runs while the app is visible, and the UI says Android may stop it in the background.
- **Background and foreground.** `ProcessLifecycleOwner` records the transition. Coming back to the foreground restarts the camera capturer if a call is still up, which is what several devices need after the camera pipeline stalls in the background. The screen stays on during a call.
- **Audio interruptions.** The call requests voice-communication audio focus and turns on the speaker. Focus loss (a cellular call, for example) pauses remote audio. Focus gain turns it back on. Unplugging a headset returns audio to the speaker.
- **Unexpected disconnect.** A WebSocket close, not the Wi-Fi callback, decides that the peer is gone. The Wi-Fi callback only updates the status line, because a phone that is itself the hotspot often has no Wi-Fi client network. The guest retries five times. The host waits 20 seconds, then ends the call and releases the camera. ICE failure triggers at most two ICE restarts before the UI reports that media could not be restored.
- **Hangup and teardown.** `endCall` tells the other phone, disposes the peer connection, stops the capturer, releases the audio device module and audio focus, and drops the foreground service back to "hosting" or stops it. Sinks are removed before tracks are disposed. The shared EGL context stays alive so the next call can reuse it. `invalidate()` on the Turbo Module (a JS reload) shuts the engine down so a reload does not leak a camera.
- **One listener.** The module replaces the engine listener instead of adding another. NSD registration and discovery listeners are cleared before a new one is registered. Each peer connection has a generation token so late SDP callbacks from a disposed connection are ignored.
- **One guest.** A second socket is closed with "room occupied". A wrong room code is rejected and the socket is closed.

## Dependencies

| Dependency | Role |
| --- | --- |
| `react-native` 0.89.1 | UI runtime, New Architecture, Fabric, Turbo Modules |
| `react` 19.2 | UI |
| `react-native-safe-area-context` | Insets around the system bars |
| `io.github.webrtc-sdk:android` 150.7871.10 | Camera capturer, audio device, peer connection, video renderer |
| `org.java-websocket:Java-WebSocket` 1.5.7 | WebSocket server on the host and client on the guest |
| Android NSD (`NsdManager`) | Discover the host without typing an IP |
| `androidx.lifecycle:lifecycle-process` | Foreground and background callbacks |
| `androidx.core` | Notifications and `ContextCompat` |

Dev dependencies are the React Native 0.89 toolchain (TypeScript, Jest, Metro, ESLint). No Firebase, socket.io server, or third-party calling SDK.

## Build a test APK

The release build is signed with the debug keystore so it can be installed without a private release key. JavaScript is bundled into the APK, so Metro is not required on the phones.

```bash
cd android
./gradlew assembleRelease -PreactNativeArchitectures=arm64-v8a
```

The APK is written to:

```text
android/app/build/outputs/apk/release/app-release.apk
```

Install it on both phones:

```bash
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

`arm64-v8a` covers current phones. Add `armeabi-v7a` to that Gradle property for older 32-bit devices.

## Tests in this repo

```bash
npm test
```

Jest covers the UI session reducer (room start, discovery de-dupe, accept/reject, reconnect, idle snapshots). It does not open a camera. The two-device checks below have to be done on hardware.

## Hardware test list

- [ ] Host starts the local server and shows a room code plus IP
- [ ] Guest discovers the host, or connects by typing the IP and room code
- [ ] A wrong room code is rejected
- [ ] Guest places a call and the host sees an incoming screen
- [ ] Host can decline, and the guest is told
- [ ] Host can accept, and both sides show live video and hear audio
- [ ] Flip camera, mute, and camera off / on work during the call
- [ ] Either side can end the call, and the camera is released (the other phone can place another call)
- [ ] Turning Wi-Fi off mid-call shows reconnecting, and turning it back on restores the call
- [ ] Sending the app to the background and bringing it back does not drop the call
- [ ] Denying camera or microphone blocks the call and explains how to allow it
- [ ] A second guest cannot take over an occupied room

## Screen recording

A recording of a successful two-device call has to be captured on the phones. This environment has no Android device or emulator, so the recording is not in the repository. On the host phone, use the system screen recorder, place the call, show accept, both previews, mute, flip, and hangup, then stop the recorder.

## Known limitations

- **Same LAN only.** Without STUN or TURN, the phones must be able to reach each other's private addresses. Guest isolation on some routers blocks this even when both phones show the same Wi-Fi name. A hotspot avoids that.
- **No cellular or cross-network calls.** There is no relay by design.
- **IPv4 is preferred.** The address shown on the host is the Wi-Fi or hotspot IPv4 address. A VPN or virtual interface can occasionally win that selection.
- **One guest at a time.** The server accepts a single socket.
- **TCP ICE candidates are disabled** so LAN setup does not stall on TCP host candidates. Networks that block UDP will not connect.
- **Emulators are a poor test.** Most images have no real camera, and two emulators do not share a LAN the way two phones do.
- **Cleartext WebSocket.** Signaling uses `ws://` to a private IP. The manifest allows cleartext for that reason. There is no public server in the app.
- **Android only.** The Turbo Module and video view are Kotlin. iOS will not place a call.
- **Background capture depends on the foreground service.** If the user denies notifications, Android 13 and later can block that service, and the process may be frozen in the background.
- **NSD is best-effort.** Some OEM builds delay or drop mDNS. Manual IP entry is the fallback and uses the same room code.
- **Video starts at 720p and falls back** to 480p, then 320p, if the camera rejects the size. There is no screen sharing and no group call.
