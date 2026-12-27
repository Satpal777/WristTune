# WristTune

WristTune is a Wear OS remote for iPhone music and incoming calls. The watch app is **Bluetooth-only**. It connects directly over Bluetooth Low Energy (BLE) and has no Internet permission or network client. Audio stays on the phone and its selected output. Music controls use Apple Media Service (AMS) and incoming calls use Apple Notification Center Service (ANCS). The optional SwiftUI app adds Apple Music search and its own playback queue.

AMS does not send cover art. The red-and-white racing curb on Now Playing is a procedural Canvas graphic drawn on the watch. WristTune bundles no raster images or fonts and never looks up artwork online. Catalog searches go over BLE to the optional iPhone companion, which handles Apple Music access.

## Screenshots

Captured from the real app running on the Wear OS emulator (large round, 454 × 454), with no iPhone connected.

<p align="center">
  <img src="docs/screenshots/now-playing.png" width="220" alt="Now Playing screen with the procedural racing-curb artwork and playback controls">
  <img src="docs/screenshots/volume.png" width="220" alt="Volume screen with the tachometer ring and no reported level">
  <img src="docs/screenshots/connection.png" width="220" alt="Connection screen showing Disconnected and Scan nearby">
</p>

**Hardware status** — Bonding, AMS availability, call controls and vibration, layout and rotary input on a physical watch, background survival, and the iPhone target still need hardware testing. This project does not provide Galaxy Wearable setup for iOS. [Samsung requires a compatible Android phone to set up a Watch4](https://www.samsung.com/us/support/answer/ANS10003455/). Start with an already provisioned watch. The BLE accessory connection below is separate from that setup.

## Capabilities and limits

| Feature | Without an iPhone app | With WristTune Companion | Platform limit |
| --- | --- | --- | --- |
| Incoming caller, Answer and Decline | ANCS | Same | Requires notification sharing. iOS determines which actions are available |
| Current player, title, artist, album, time and volume | AMS | Same | The active app chooses what it reports |
| Previous, play/pause, next, volume, shuffle, repeat | AMS when supported | Same | iOS forwards commands to the active player |
| Skip, like, dislike | Shown only when announced | Same | AMS skip has no seconds argument. The ±15s labels are nominal and the player chooses the jump |
| Queue position and size | AMS | Same | A player may omit either attribute |
| Up Next titles and artists | Unavailable | Next 20 entries from Companion playback | AMS has no list. Public MusicKit offers no full enumeration of the Music app's system queue |
| Search catalog or personal library | Unavailable | Up to 10 songs per query | Requires Apple Music access. Catalog use needs connectivity |
| Play a result or add it next | Unavailable | Changes Companion's queue | Cannot edit arbitrary third-party players' queues |
| Exact relative seek, full system Up Next mirroring, control of unadvertised commands | Unavailable | Unavailable through these interfaces | Outside this protocol |

## Build and test the watch

Use JDK 21, Android SDK platform 35, build tools 34.0.0 and 35.0.0, and current platform tools. The minimum OS is Android 11 (API 30), the baseline for the Galaxy Watch4. The wrapper pins Gradle 8.13, Android Gradle Plugin 8.7.3 and Kotlin 2.0.21. The app uses platform Views, Bluetooth APIs, Android's JSON classes and Kotlin stdlib. Its dependencies block is empty.

From the repository root in the prepared environment, run

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/workspace/android-sdk
export PATH="$ANDROID_HOME/platform-tools:$PATH"
./gradlew assembleDebug --offline
./gradlew testDebugUnitTest --offline
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. The second command runs `checkDebugUnitTestProtocols`, a plain JVM main from [src/test](app/src/test/java/dev/wristtune/ProtocolChecks.kt). Look for eleven PASS lines and BUILD SUCCESSFUL. An assertion failure exits nonzero. The Android JUnit discovery step itself says NO-SOURCE because these checks use no JUnit runner.

Offline builds need a locally available wrapper distribution and cached plugins, compiler and Android tools. The wrapper can download Gradle before processing `--offline` on a new machine. Populate those caches first if working elsewhere. Set `sdk.dir` in an untracked `local.properties` or use `ANDROID_HOME`. The offline configuration uses Gradle's bundled Kotlin 2.0.21 jars and compiler annotations to fill gaps in the prepared cache. ABI snapshotting is disabled because its optional compiler implementation is absent. Compiler tools stay out of the APK.

Gradle needs writable cache and Android user directories. This development sandbox also disallows even loopback sockets. Validation here used a writable temporary copy of the caches, the preinstalled Gradle distribution, and a temporary in-process Gradle launcher adjustment to avoid daemon and file-lock notification sockets. The sandbox also lacks cached `lint-gradle:31.7.3`. A temporary Gradle init script runs the installed Android SDK lint CLI in offline fatal-only mode against the generated release lint model instead. These accommodations are outside the repo. On a normal workstation, cache the matching Gradle lint plugin along with the build tools before building offline.

### Signed release

Keep the signing properties and keystore outside the checkout. Gradle reads `/workspace/wristtune-keys/keystore.properties` by default. To use another location, pass `-PreleaseProps=/absolute/path/to/keystore.properties`. The file must define `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. A relative `storeFile` resolves beside that file. Keep credentials out of command arguments and logs. The debug build needs no release key.

```sh
./gradlew clean assembleRelease assembleDebug testDebugUnitTest --offline
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose app/build/outputs/apk/release/app-release.apk
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Release disables debugging, runs R8 optimization and shrinks resources. Retain `app/build/outputs/mapping/release/mapping.txt` privately with each release for decoding crash traces. Updates require the same signing key. A debug installation signed with a different key must be uninstalled first, which clears app-local settings.

## Performance & security

- A manual, balanced BLE scan lasts up to 10 seconds on the visible Connection screen. Only connectable devices appear. Filtering by service UUID would hide iPhones that omit AMS or Companion from their advertisements. Bluetooth off suspends reconnect attempts until the adapter turns on.
- Now Playing estimates progress locally once per second only during visible, moving playback. The UI batches changes, reuses device rows and stops refreshing on pause or display sleep. The watch holds no wake locks. The user-requested foreground connection can continue while the screen is off.
- Only the launcher activity is exported. The service is private and notification actions use immutable intents. The watch has no Internet permission, disables backups and excludes phone preferences from device transfer. API 30 uses location for discovery only. Newer systems use Nearby devices with `neverForLocation`.
- Diagnostics stay in memory and omit addresses, device names and song data. Android parses bounded Companion replies on a worker with a fixed schema. The iPhone requires encrypted characteristics and explicit approval of one subscribed watch. Confirm pairing on both devices and approve only your own watch. Battery life and radio behavior still need measurements on hardware.

## Install on a Galaxy Watch4 over Wi-Fi

1. Connect the computer and watch to the same trusted Wi-Fi network. Avoid guest networks that isolate clients. Keep the watch awake.
2. On the watch open **Settings → About watch → Software information**. Tap **Software version** seven times until developer mode is enabled. Wording varies by One UI Watch version.
3. Go back to **Settings → Developer options**. Enable **ADB debugging** and **Wireless debugging**. Allow the Wi-Fi network when prompted.
4. Open **Wireless debugging → Pair new device**. Use the displayed pairing IP and port with `adb pair`. Enter the temporary code at the prompt. Return to the Wireless debugging page for the **connection** IP and port. They often differ. Replace both sample endpoints below.

```sh
adb pair 192.168.1.50:37123
adb connect 192.168.1.50:40211
adb devices -l
adb -s 192.168.1.50:40211 install -r app/build/outputs/apk/debug/app-debug.apk
```

With only the watch connected, `adb install -r app/build/outputs/apk/debug/app-debug.apk` also works. On older firmware with only **Debug over Wi-Fi**, connect to the displayed endpoint directly and accept the authorization dialog. Recheck the port after any network change. When finished, run `adb disconnect 192.168.1.50:40211` and turn debugging off. See [Android's Wear OS wireless debugging guide](https://developer.android.com/training/wearables/get-started/debug-wifi).

## Connect the iPhone

1. Enable Bluetooth on both devices. Unlock the iPhone, keep **Settings → Bluetooth** open and start media playback. If using Companion, grant it Bluetooth and Apple Music access and keep it in the foreground for discovery.
2. Open WristTune on the watch. In **Connection**, choose **Grant access**. Android 12+ asks for Nearby devices (scan and connect). Android 11 (API 30) requires fine location and may need the Location switch on. Android 13+ also offers notification permission for the foreground service. If previously denied, use app settings.
3. Select a bonded phone or tap **Scan nearby** for a 10-second scan. The list includes connectable BLE advertisers. A device with the custom service gets a Companion label. Select only your phone and confirm matching pairing prompts on both devices. The watch connects directly to a bonded phone, waits for an in-progress bond, or starts pairing for a new selection. The API 35 SDK exposes only `createBond()`. [Android 11 uses automatic transport selection for bonding](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android11-release/core/java/android/bluetooth/BluetoothDevice.java#1156). WristTune explicitly requests `TRANSPORT_LE` for the GATT connection.
4. Wait for **AMS connected**, then tap **Now Playing**. If using Companion, approve the subscribing watch on the phone before searching. Only approve a request immediately after initiating the connection. A BLE name or address alone cannot prove identity.
5. For incoming calls, allow notification sharing with the bonded watch. On the iPhone, check **Settings → Bluetooth → ⓘ** next to the watch and enable **Share System Notifications** if offered. Reconnect WristTune after changing access. AMS works independently of notification sharing.
6. Swipe left through **Now Playing → Up Next → Volume → Search → Connection**. Swipe right to return one page. The dots show your position. Back returns to Now Playing from any other screen.

## Incoming calls

Keep WristTune connected to the bonded iPhone. When iOS shares an incoming call, the watch gives two short pulses every few seconds if vibration is available. The Pit Radio face replaces the current page while WristTune is visible and the display is on. It also shows a call already ringing when you open WristTune or reconnect. The app never wakes the screen or launches itself in the background.

Tap **Answer** or **Decline** to send the corresponding action to the iPhone. Each button appears only when iOS offers that action. Call audio stays on the iPhone or its selected output, such as AirPods. WristTune closes the face immediately, so check the phone if the Bluetooth command fails. **Back** silences the watch and returns to the previous page without sending an action. When neither action is available, **Dismiss** does the same. Vibration also stops on either action, call removal, disconnection or service shutdown.

**Privacy.** ANCS sends notification events across categories. WristTune ignores non-call events and requests only the title and subtitle of incoming calls. It uses the title as caller text with the subtitle as a fallback. Missing details show as **Unknown caller**. Caller names, numbers and notification text stay in memory and are never saved to preferences or written to diagnostics.

## Using the five screens

- **Now Playing** shows the watch clock, circuit artwork, title, artist and elapsed time. The red bezel arc tracks progress when duration is available. Tap Previous, Play/Pause or Next, or turn the bezel or crown for volume. Swipe up for queue position, shuffle, repeat, supported skip and rating actions, full track and album details, duration and page shortcuts.
- **Up Next** shows a view-only snapshot of the companion queue. The first upcoming track has a red badge. Scroll below the list for **Refresh**.
- **Volume** shows the AMS percentage and a red tachometer. A dash and unlit ticks mean the phone has not reported a level. Tap **−** or **+**, or turn the bezel or crown.
- **Search** uses the companion. Enter a song or artist and choose **Catalog** or **Library**. Tap **Play** or **Play next** on a result. Start horizontal page swipes outside the text field.
- **Connection** manages permissions, pairing, scans, the saved phone and diagnostics. The bezel scrolls this screen, Up Next and Search.

**Disconnect** stops retries and the foreground service. **Connect** uses the saved selection. **Forget phone** clears the app selection. Android has no public unbond API on these targets. Remove the bond in system Bluetooth settings on both devices when needed, and use **Forget watch** on the companion to revoke its approval.

### Troubleshooting

- An iPhone may advertise without a name, rotate private addresses or fail to advertise a connectable peripheral at all. A Bluetooth settings page alone cannot ensure BLE visibility. Try a previously bonded entry, rescan close to the phone, or open Companion in the foreground to advertise its identifiable service. Basic AMS operation still depends on iOS accepting the watch as an accessory.
- Scroll to **Diagnostics** on Connection for the latest 60 events, newest first. Check bonding, discovery, MTU, subscription errors, commands and retry delays. If the bond has gone stale, remove it on both sides and pair again. If the companion was launched after discovery, disconnect and reconnect to refresh services.
- Apple can withdraw AMS. Start playback and check the active player. A missing service, empty metadata or disabled buttons may reflect iOS or player support. A successful command write only confirms forwarding.
- A connected-device foreground service maintains the link while the activity is off screen. On Samsung firmware check Battery, **Sleeping apps**, Deep sleeping apps and battery optimization where available. Remove WristTune from sleep lists or allow unrestricted background use if reconnects stop. UI names vary. Force-stop, reboot or vendor power management can still interrupt the connection. Reopen WristTune and connect again.
- After a watch request timeout, check the phone before repeating a playback action. The action may have completed even if its reply was lost.

## Architecture

```text
Wear OS (central, GATT client)                      iPhone (peripheral, GATT server)
 MainActivity + scrollable platform Views
    | bind / observe           | 1 s while playing and visible
 WatchService ---------------- NowPlaying snapshot
    | discovery, bond, selected address, retry timer
 GattSession + GattQueue   <------ BLE ------>   iOS AMS <--> active media app
    | commands, entity updates, attribute reads
    +-- AncsClient         <------ BLE ------>   iOS ANCS (incoming calls)
    +-- CompanionClient    <------ BLE ------>   Peripheral.swift
          Frames.kt                              Frames.swift
                                                      |
                                                 MusicBridge.swift
                                                      |
                                            MusicKit ApplicationMusicPlayer
```

- [UI](app/src/main/java/dev/wristtune/ui) uses platform views. [PlayerFace](app/src/main/java/dev/wristtune/ui/PlayerFace.kt) scales a 454-unit layout to the smaller screen dimension. It draws the progress ring separately from the accessible buttons and text. The list viewport uses a centered square with sides 68% of the round display diameter. The [Volume page](app/src/main/java/dev/wristtune/ui/VolumePage.kt) shares the same face layout and draws 40 ticks across a 240° arc. The watch clock updates at minute boundaries only while visible. A separate playback ticker updates elapsed time and the progress ring without polling the phone.
- [BLE](app/src/main/java/dev/wristtune/ble) keeps the session in a started foreground service of type `connectedDevice`. A broadcast receiver follows bond and adapter state. A dropped connection closes the old GATT object and retries after 2, 4, 8, 16, 32 and then 60 seconds, resetting after a minute of stable connection. Each new connection discovers services and enables the CCCDs and AMS subscriptions again. Pairing cancellation stops attempts.
- Android may recreate a running foreground service after process death (`START_STICKY`). A restart with no intent requires a saved request to stay connected, a valid phone address and radio permissions. It can resume an existing bond or wait for pairing in progress. Only an explicit connection request can initiate pairing. Disconnect, Forget and terminal errors clear the restart request.
- GATT is Bluetooth's service/characteristic model. Think of a characteristic as an addressable value with read, write or push semantics. The watch discovers services, enables local notification routing and writes each remote Client Characteristic Configuration Descriptor (CCCD). It repeats setup on reconnect and watches for service changes. The same main Handler serializes UI state and GATT callbacks. The queue checks session, operation type and target before advancing. A connection attempt times out after 35 seconds. A 15-second operation timeout discards the session to avoid treating a late reply as a new one.
- [Protocol](app/src/main/java/dev/wristtune/protocol) contains Android-independent parsers and framing. The watch stores the selected phone's name and address in private preferences. The phone stores one approved central identifier. Search handles, fragments, music metadata and diagnostics are in memory. No watch network permission, analytics SDK or developer token exchange is needed.

## Incoming call protocol

[Ancs.kt](app/src/main/java/dev/wristtune/protocol/Ancs.kt) follows Apple's [ANCS specification](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleNotificationCenterServiceSpecification/Specification/Specification.html) and [flag and action tables](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleNotificationCenterServiceSpecification/Appendix/Appendix.html). Each connection subscribes to Data Source before Notification Source when available. Category 1 includes incoming calls replayed with PreExisting (`0x04`). Positive (`0x08`) enables Answer and negative (`0x10`) enables Decline. One attribute request at a time reads up to 64 title bytes and 48 subtitle bytes. Including headers, the complete response fits in 123 bytes. Missing ANCS leaves music features available.

## Apple Media Service wire format

UUIDs, operations, field order, flags, state values, modes and command IDs were checked against Apple's [AMS specification](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleMediaService_Reference/Specification/Specification.html) and [reference tables](https://developer.apple.com/library/archive/documentation/CoreBluetooth/Reference/AppleMediaService_Reference/Appendix/Appendix.html).

| Object | UUID | Use |
| --- | --- | --- |
| AMS | `89D3502B-0F36-433A-8EF4-C502AD55F8DC` | Primary service |
| Remote Command | `9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2` | Write one command byte, receive supported IDs |
| Entity Update | `2F7CABCE-808D-411F-9A0C-BB92BA96C102` | Write subscriptions with response, receive attribute updates |
| Entity Attribute | `C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7` | Write selector, then read full value |
| CCCD | `00002902-0000-1000-8000-00805F9B34FB` | Write hex `01 00` for notifications or `02 00` for indications |
| Generic Attribute / Service Changed | `1801` / `2A05` in the Bluetooth base UUID | Rediscover after service changes |

All IDs below are single unsigned bytes in decimal. After enabling notifications, write one `[entity, attr, ...]` packet per entity. A new list for that entity replaces the previous list.

| Entity | Subscription bytes | Attribute meanings in ID order |
| --- | --- | --- |
| Player 0 | `00 00 01 02` | 0 name, 1 playback info, 2 volume (0–1) |
| Queue 1 | `01 00 01 02 03` | 0 zero-based index, 1 count, 2 shuffle, 3 repeat |
| Track 2 | `02 00 01 02 03` | 0 artist, 1 album, 2 title, 3 duration in seconds |

Updates are `[entity, attribute, flags, ...UTF-8 bytes]`. Bit 0 signals truncation. Display partial text safely and withhold incomplete numbers. Write `[entity, attribute]` to Entity Attribute. Only after a successful selector write, read the full UTF-8 value without a header. The two operations stay adjacent because the selector changes the next read. A newer notification supersedes a pending full read. Unknown entities and attributes are ignored.

Playback info is the string `state,rate,elapsedSeconds`. States 0–3 are paused, playing, rewinding and fast-forwarding. At receipt the watch records monotonic milliseconds. While moving, it uses `elapsedSeconds + rate × (nowMs - receivedMs) / 1000`, bounded below by zero and above by known duration. Pause freezes the display. Queue index is displayed one-based. Both mode fields use 0 off, 1 one, 2 all.

Remote Command notifications replace the whole supported set, with one ID per byte and no count. The watch writes one of the following IDs. It prefers toggle and falls back to explicit play or pause. Optional actions stay hidden until advertised.

| ID | Command | ID | Command |
| --- | --- | --- | --- |
| 0 | Play | 7 | Advance repeat |
| 1 | Pause | 8 | Advance shuffle |
| 2 | Toggle play/pause | 9 | Skip forward |
| 3 | Next track | 10 | Skip backward |
| 4 | Previous track | 11 | Like |
| 5 | Volume up | 12 | Dislike |
| 6 | Volume down | 13 | Bookmark (recognized, no dedicated button) |

## Companion protocol v1

Companion publishes a second primary service on the same iPhone. Both characteristics require encryption. The central must subscribe to Response and receive user approval on the phone before writing. The watch considers Companion connected after the response CCCD succeeds. Unapproved writes fail with an ATT authorization error.

| Object | UUID | Direction |
| --- | --- | --- |
| Service | `D6897F21-C8F6-47CE-94DB-C586C72F1E47` | Advertised by iPhone |
| Request | `D6897F22-C8F6-47CE-94DB-C586C72F1E47` | Watch writes with response |
| Response | `D6897F23-C8F6-47CE-94DB-C586C72F1E47` | Phone notifies only the approved central |

### Framing

1. Encode a single JSON object in UTF-8, no BOM, newline delimiter or compression. The frame decoder accepts 1–16,384 bytes. Companion accepts flat requests up to 2,048 bytes. Replies use at most three nested containers (object, array, item). Only one request is outstanding. Both directions use the same framing.
2. Each characteristic value starts with a **two-byte little-endian** unsigned header. Bits 0–14 are a zero-based fragment sequence. Bit 15 is set only on the last fragment. The rest is at least one payload byte. No length prefix, checksum or padding. A one-fragment message begins with hex `00 80`. A three-fragment message uses `00 00`, `01 00`, `02 80` in order.
3. Use a maximum value length of `min(512, ATT_MTU - 3)` on the watch and `min(512, central.maximumUpdateValueLength)` on iOS. Subtract two more bytes for the header. Default ATT MTU 23 carries 18 JSON bytes per fragment. Watch requests MTU 247 and uses the actual negotiation result. Split bytes, never characters. A JSON empty object is hex `00 80 7B 7D` (framing example only).
4. Sequence zero discards any unfinished message. Require consecutive sequence numbers, discard invalid or oversized input, and reset on disconnect. Decode UTF-8 only after the final fragment. Invalid requests can fail at ATT level. For notifications, iOS retains an unsent fragment when CoreBluetooth reports backpressure and resumes from it when ready.
5. The watch generates a fresh UUID string in `id` and waits up to 30 seconds for a matching response. It ignores other IDs. A new request can supersede abandoned work. No automatic replay of playback operations. An ATT write acknowledgement confirms fragment receipt only.

### JSON contract

Fields are case-sensitive. Every request has string `id` and `op`. Search requires `source` equal to `catalog` or `library` and a nonblank `q` of at most 100 UTF-16 code units. Play actions require `song`, an opaque string handle from the last successful search. Handles expire on another successful search, disconnect or iOS process restart. Queue entry IDs are display identifiers and cannot be played as search handles.

```json
{"id":"00000000-0000-4000-8000-000000000001","op":"queue"}
{"id":"00000000-0000-4000-8000-000000000002","op":"search","source":"catalog","q":"Blue"}
{"id":"00000000-0000-4000-8000-000000000003","op":"search","source":"library","q":"Blue"}
{"id":"00000000-0000-4000-8000-000000000004","op":"play","song":"483A794A-034B-4457-B10E-3104B0F971F7"}
{"id":"00000000-0000-4000-8000-000000000005","op":"next","song":"483A794A-034B-4457-B10E-3104B0F971F7"}
```

Each line above and below is a separate message. Replies echo `id` and contain a boolean `ok`. A successful queue or search contains an ordered `items` array, possibly empty, of string `id`, `title`, and `artist`. The watch accepts at most 20 items per reply, IDs up to 256 UTF-16 units, and displays up to 180 units per title, artist or error. A successful action needs no additional fields. Failure contains a human-readable `error`.

```json
{"id":"00000000-0000-4000-8000-000000000001","ok":true,"items":[]}
{"id":"00000000-0000-4000-8000-000000000003","ok":true,"items":[{"id":"483A794A-034B-4457-B10E-3104B0F971F7","title":"Blue","artist":"Example Artist"}]}
{"id":"00000000-0000-4000-8000-000000000004","ok":true}
{"id":"00000000-0000-4000-8000-000000000005","ok":false,"error":"Result expired. Search again."}
```

## Build WristTune Companion on iPhone

This part requires a Mac with Xcode (16 or newer recommended), signing credentials, and a physical iPhone running iOS 16+. The supplied [Xcode project](ios/WristTune.xcodeproj/project.pbxproj) has no packages. It has not been compiled or signed in this Linux workspace.

1. For Apple Music API catalog access, use a team enrolled in the **paid Apple Developer Program**. A free Personal Team alone is insufficient for this service. The watch-only AMS path needs no developer account. MusicKit framework availability, developer authorization, and the listener's Apple Music subscription are separate. Full catalog playback generally requires an active listener subscription and a playable item. See [developer token requirements](https://developer.apple.com/documentation/applemusicapi/generating-developer-tokens).
2. Register a unique explicit bundle ID in Certificates, Identifiers & Profiles. Under **App Services**, enable [MusicKit](https://developer.apple.com/help/account/services/musickit/). Open `ios/WristTune.xcodeproj`, select the WristTune target, set the identical bundle ID and choose the signing team. Leave automatic signing on. [MusicKit for Swift obtains developer tokens automatically](https://developer.apple.com/documentation/musickit/using-automatic-token-generation-for-apple-music-api). Do not embed a private key.
3. Check the supplied Info.plist usage descriptions and **Background Modes → Acts as a Bluetooth LE accessory** (`bluetooth-peripheral`) and audio playback (`audio`). Run on the iPhone, allow Bluetooth, tap **Allow Apple Music access** and keep the app open during initial discovery. The iOS simulator cannot validate this link.
4. Pair and subscribe from the watch, then tap **Approve watch** on the phone. If needed, retry **Refresh** or **Search** after approval. Try **Play** on one result and **Play next** on another. Return to Up Next to check the second song.

### Which Up Next?

Apple's [SystemMusicPlayer.queue](https://developer.apple.com/documentation/musickit/systemmusicplayer/queue) returns [MusicPlayer.Queue](https://developer.apple.com/documentation/musickit/musicplayer/queue). That public interface exposes the current entry and insertion, but no collection of upcoming system entries. [ApplicationMusicPlayer.Queue](https://developer.apple.com/documentation/musickit/applicationmusicplayer/queue-swift.class) adds an enumerable `entries` collection. WristTune therefore uses `ApplicationMusicPlayer.shared` throughout the companion. A queue request returns entries after the current item, or the first entries when none is current. **Play** replaces the companion queue with the chosen song and starts playback. **Play next** inserts just after the current entry, or seeds an empty queue without starting playback. Now Playing always reflects whichever player iOS reports through AMS, so it can differ from the companion's queue.

The peripheral manager uses a stable restoration identifier and reuses restored characteristics and subscribers. iOS can wake it for BLE events, but background advertising omits the local name and moves service UUIDs into an iOS-specific overflow area. Android may miss them. Reopen the app after a force-quit or for discovery. Restoration does not preserve incomplete requests or in-memory search results. See [Apple's Core Bluetooth background guide](https://developer.apple.com/library/archive/documentation/NetworkingInternetWeb/Conceptual/CoreBluetooth_concepts/CoreBluetoothBackgroundProcessingForIOSApps/PerformingTasksWhileYourAppIsInTheBackground.html).
