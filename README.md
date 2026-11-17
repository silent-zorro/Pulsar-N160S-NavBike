# Nav Bike

Google Maps turn-by-turn on the Bajaj Pulsar N160 S instrument cluster, over Bluetooth LE.

Nav Bike replaces Bajaj Ride Connect's Mappls navigation. It reads the navigation notification from Google Maps on your phone and sends each turn to the cluster. It can also drive calls, music, alerts and the cluster's ○ button.

> Unofficial project. It isn't affiliated with or endorsed by Bajaj Auto. It only writes the frames Ride Connect itself sends, and it never touches the cluster's firmware-update service.

## Tested on

| | |
|---|---|
| Bike | 2026 Pulsar N160 S (4V, colour LCD), cluster firmware 00.00.01, hardware 00.00.02 |
| Phone | POCO F6, Android 16 (AOSP build), Google Maps 26.x |
| Min Android | 11 (API 30) |

Other Pulsars that pair with Ride Connect probably use the same protocol, but only the N160 S has been tested.

## Features

**Navigation**
- Turn arrows, the distance to the next turn, the remaining distance, the ETA and a text line, all read from Google Maps' navigation notification.
- The arrow blinks within 100 m of the turn, as it does in Ride Connect.
- Optional smooth distance countdown between Maps updates, using GPS speed.
- Optional arrow learning: Nav Bike learns Maps' arrow picture from clear instructions and uses it when the text is vague.
- Lane and keep alerts ("KEEP RIGHT - FLYOVER") before a split. The alert distance is configurable, and so is whether it applies to keep, fork, ramp and merge only or to every turn.
- The bottom display while navigating can show the arrival time, the distance left, both alternating, the song, or the cluster's own text.
- "Navigate home" starts Maps navigation to a saved address.

**Calls**
- The caller name shows for phone (SIM) calls and **WhatsApp calls** (regular and Business).
- Answer, reject or hang up from the ○ button.
- Missed calls are counted on the cluster.
- Optional SMS quick reply when you reject a SIM call.

**Music and the ○ button**
- Shows the song from any media app.
- The ○ button is configurable per situation (incoming call, ongoing call, music playing, music paused, idle) and per gesture (1, 2 or 3 taps, or a 3 s hold). The defaults:
  - 1 tap: answer the call, or play/pause.
  - Hold while playing: next song.
  - Hold while paused: previous song.
  - Hold on a call: reject or hang up.

**Messages and alerts**
- Standing message: your own text in the caller-name area while connected and not navigating, shown for 10 s, 30 s, 1 min, 5 min or always.
- Notifications from apps you pick are sent as cluster alerts. On the N160 S an alert only lights an icon, never text.
- Text my location: texts a Google Maps link to your current location to a saved number, from a ○ rule or the app icon's long-press menu.

**Modes**
- **Full:** Nav Bike is the cluster's only phone app (heartbeat, calls, music, alerts, buttons).
- **Nav only:** Nav Bike sends turn-by-turn only, and Ride Connect can stay connected for everything else.

## Limitations of the N160 S cluster

These were found by testing on the bike and can't be fixed in the app:

- **The ○ button only reaches the phone while the cluster shows an incoming call.** For music and idle control, Nav Bike shows its text as a borrowed incoming call. That's why a call icon appears next to the song, standing message, ETA and lane alerts.
- **Quick double taps don't work.** The cluster drops a second tap within about 1.2 s. 2 and 3 taps only register with about 1.5 s between taps, and setting them makes every single tap wait about 2 s. That's why holds are the defaults.
- **Text only appears in the caller-name area.** The top display shows distances only.
- **No ferry, ferry-train or wrong-way arrows.** These are sent as "straight".
- **The cluster reads the caller name when a call starts**, so a text change needs a short "call ended" gap. Live values such as the ETA and distance update in place.
- **Only the Classic (55-byte) status frame is used.** The newer 89-byte frame makes the cluster drop the first letter of the name.

## Setup

1. Build and install the app (see below).
2. Open Nav Bike, go to **Settings → Permissions** and grant everything listed:
   - Bluetooth
   - Notification access (to read Maps, WhatsApp calls and alerts)
   - Phone, call log and contacts
   - Answer calls
   - SMS
   - Location
   - Notifications
3. Set the app's battery usage to **Unrestricted** (App info → Battery). Otherwise Android may stop it in the background.
4. Pair the bike once, through Ride Connect or Android's Bluetooth settings. Nav Bike connects to the first paired device named `PULSAR…`, or to the one you choose under **Settings → Bike → Choose paired bike**.
5. Under **Settings → Mode**, pick **Full** or **Nav only**. In Full mode, keep Ride Connect closed so button presses aren't handled twice.
6. Start navigation in Google Maps. The cluster shows the arrow within about a second.

## Build

Requires Android Studio with its bundled JDK 17+. Uses AGP 9.5 with built-in Kotlin and Compose Material 3.

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest
```

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

- The debug build installs as **Nav Bike Debug** (`com.rahulgorai.navbike.debug`) next to the release app.
- The release build (`./gradlew assembleRelease`) is minified with R8 and signed with the debug key; use your own signing config for distribution.

### Logs

The app keeps a rolling log on the phone (1 MB, then rotated to `navbike.log.1`). It's also visible under **Test → Activity log**. To read it from a computer:

```bash
adb shell run-as com.rahulgorai.navbike.debug cat files/navbike.log
```

## Project layout

```
app/src/main/java/com/rahulgorai/navbike/
├── MapsNotificationListener.kt  Reads Maps navigation, WhatsApp calls and app alerts
├── ble/ClusterLink.kt           GATT connection, write queue, TBT/heartbeat tickers, button polling
├── protocol/                    Frame encoders: TbtFrame (48 B turn frame), ClusterFrames (status, alerts, music, button)
├── maps/                        Maps notification parser, manoeuvre parser, arrow learning, lane text
├── cluster/                     Button routing (ControlRouter, OButton), DisplayDriver, standing message, lane alerts, ETA/distance
├── phone/                       Call monitor, WhatsApp calls (VoipCalls), media, location, status heartbeat
├── data/                        Settings and ○ button rules
├── service/RideService.kt       Foreground service that keeps the link alive
└── ui/                          Compose screens: Ride, Features, Test, Settings
```

## Protocol notes

Reverse-engineered from Ride Connect 1.11.80 and checked against Bluetooth HCI captures.

- **Service:** `0010676e-6972-6565-6e69-676e4543544f`
- **Characteristics** (same suffix, prefix shown):

| Prefix | Purpose |
|---|---|
| `0110` | Turn-by-turn, 48 bytes: arrow code (+32 to blink), step and remaining distance, ETA, roundabout exit, text, checksum |
| `0210` | Status heartbeat, Classic 55 bytes: volume, call state, battery, caller name at byte 20/21 |
| `0310` | Missed call |
| `0410` | Alerts |
| `0510` | Playlist |
| `0610` | Media |
| `0a10` | Button state, read by polling: byte 1 tap (toggles), byte 2 hold |

- **Button polling:** every 150 ms while a call display is up, otherwise every 700 ms.
- **Tap auto-reset:** the cluster resets the tap byte about 2.3 s after a tap. Nav Bike ignores that reset rather than counting it as a press.
- **Do not write to `f000ffd0`.** It's TI's firmware-update service (OAD).

Frame layouts are documented at the top of `protocol/TbtFrame.kt` and `protocol/ClusterFrames.kt`.
