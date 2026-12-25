# Settings and logs

EntryNav2-AA has no configuration file, and the service ignores environment variables. Each setting is a small file in
`/var/local/data/AA` on the data partition, so you never have to make the system writable to change one. Most files
only count when Android Auto starts. After a change, pick *Stop Android Auto* and then *Start Android Auto* in its menu.

Type the commands on this page in an SSH session on the head unit
([installation](INSTALLATION.md#step-1-copy-the-release-to-the-head-unit)). Most settings are on while their file exists, so
`touch` turns one on and `rm` turns it off:

```sh
touch /var/local/data/AA/kombi-off   # no arrows on the cluster or the head-up display
rm /var/local/data/AA/kombi-off      # arrows again
```

## Setting files

### Starting and logging

| File | While it exists |
|---|---|
| `autostart` | Android Auto starts when iDrive does. The *Start automatically* box in the menu creates and deletes it |
| `entry-direct` | The *Android Auto* row in *Media* goes straight to Android Auto and skips its menu |
| `maintenance` | The iDrive app and the service write [logs](#logs) |

### What the phone gets

| File | Effect |
|---|---|
| `vehicle` | Holds up to six lines: `model=…`, `series=…` (a code such as `F20`), `year=…`, `id=…` (a UUID), `side=left` or `side=right`, and `fuel=petrol` or `fuel=diesel`. The phone shows the model and year. With a series it shows the series code after the model, "M140i (F20)", or the series name, "1 Series (F20)", when there is no `model=`. It files its settings for the car under the ID, so give each car its own if one phone goes into two of them. The side tells Android Auto where the driver sits, and Maps uses the fuel for fuel stops. Without them the car is left-hand drive and takes petrol |
| `gps-telephone` | While it exists, the phone uses its own GPS and the car's position isn't sent |

### Picture, sound and connection

| File | Effect |
|---|---|
| `video-720` | A phone on the cable draws a 1280x720 picture and the head unit shows it pixel for pixel. Without the file a phone on the cable draws 1920x1080 and the head unit scales it down to the screen, which smooths the edges. A head unit that can't decode 1920x1080 drops back to 1280x720 by itself. A phone on Wi-Fi always draws 1280x720. Sizes are for the 1280x480 screen; [COMPATIBILITY.md](COMPATIBILITY.md#screen-sizes) has the others |
| `audio-wifi` | Settings for sound over Wi-Fi, which is on by default: music and announcements play through Android Auto on the car's speakers, and the cluster and Media/Radio tile show the song and album art ([details](#sound-over-wi-fi)). Each line is optional. Add `off` on a line to use Bluetooth instead. Read when the service starts |
| `select-bt-audio` | Without an `audio-wifi` file, use Bluetooth instead of sound over Wi-Fi. With sound over Bluetooth, the iDrive app switches iDrive's source to Bluetooth audio whenever Android Auto comes on screen ([details](#bluetooth-audio)). Read when the service starts |
| `usb` | A phone plugged into the car's USB port can run Android Auto too, an experiment ([details](#usb-cable-experimental)). Without the file the service leaves the USB bus alone |
| `wireless-off` | The cable is the only way in. Android Auto leaves the car's Bluetooth and Wi-Fi hotspot as they are. It needs `usb`. With `wireless-off` alone, Android Auto doesn't start |

### Cluster and head-up display

| File | While it exists |
|---|---|
| `kombi-off` | Android Auto sends nothing to the cluster or the head-up display |
| `kombi-single-maneuver` | The cluster gets only the next turn, not the whole route. This is for the X3 G01, whose cluster (software 146) rejects the full route and then shows no arrow at all. Read when the service starts |

### Files EntryNav2-AA writes

Leave these alone unless a section below says otherwise.

| File | What it holds |
|---|---|
| `flare-pin` | The PIN of the *Mini-AA* page as a salted hash, plus the count of wrong PINs in a row ([QR code](#mini-aa-qr-code)) |
| `install-record` | Written by `setup.sh`: the installed version, and whether it created the `Plugins` folder. Uninstalling only removes `Plugins` when this file says it made it |
| `app-guard` | The [crash guard](#crash-guard)'s count of short iDrive runs |

## USB cable (experimental)

> [!WARNING]
> The cable works in the reference car. Nobody has tried `wireless-off` in a car yet.

Some head units only have 2.4 GHz Wi-Fi, and Bluetooth shares that band. On those cars the wireless picture lags and
stutters. With the `usb` file, the service also offers Android Auto to a phone on one of the car's USB ports whenever no
phone is connected. Only the transport changes. The session, the picture, touch and the iDrive controller behave as
they do wirelessly. Sound uses sound over Wi-Fi when it is on (the default); calls stay on Bluetooth.

```sh
touch /var/local/data/AA/usb    # then Stop Android Auto and Start Android Auto
rm /var/local/data/AA/usb
```

Over a cable, the phone runs Android Auto in Android's accessory mode. This is how the service gets it there.

- **BMW's media program asks first.** It puts every Android phone into accessory mode for its own app link, within
  milliseconds of the phone appearing. While the `usb` file exists, the service adds a udev rule in
  `/run/udev/rules.d` that makes a new phone's device file in `/dev/bus/usb` readable by root alone. BMW's program
  doesn't run as root, so it can't reach the phone first. The rule ignores USB sticks and iPhones. It lives in memory,
  so a restart clears it, and the service removes it when it stops. While it's in place, BMW's own USB music from an
  Android phone doesn't work.
- **A phone that's already in accessory mode** gets a port reset, which returns it to its normal mode, and the service
  asks again as soon as it comes back. It tries this three times at most.
- **A phone can refuse.** On a PC this happened with the phone's USB setting on charging only. Each request knocks the
  phone off the bus for about a second, so the service waits 30 seconds before asking again. Right after a plug-in,
  or after a session on the cable, it retries up to three times 2 seconds apart instead, and unplugging the phone and
  plugging it back in clears the wait.
- **Bluetooth stays with the phone and iDrive.** The service doesn't tell the phone the car's Bluetooth address. Told
  it, Android Auto took the phone's Bluetooth over: the phone hid its own pairing code and waited for one from the
  car, and it didn't reconnect after its Bluetooth dropped. Pair through iDrive's new device screen as usual, cable in
  or not. Without Bluetooth, the cable still carries Android Auto, but there are no calls and no sound unless
  sound over Wi-Fi is on.
- While the cable is connecting a phone or carrying its session, the service doesn't send that phone to the Wi-Fi.

`wireless-off` makes the cable the only path. Android Auto then puts nothing on BMW's Bluetooth serial slot, so there's
nothing to give back at the end, and it doesn't switch the Wi-Fi hotspot on.

```sh
touch /var/local/data/AA/wireless-off    # needs the usb file; then Stop Android Auto and Start Android Auto
rm /var/local/data/AA/wireless-off
```

To walk through the cable steps by hand, build `evo-usb` with `make dev-tools` and copy it to `/tmp`. It isn't part of
an installation. `evo-usb list` prints what's on the bus. `evo-usb link` runs every step the service takes and then
hands the phone back. `evo-usb bluetooth AA:BB:CC:DD:EE:FF` prints the car's Bluetooth address, whether the car accepts
pairing right now, and whether that phone is paired.

## Sound over Wi-Fi

> [!WARNING]
> On by default. Works in the reference car. Try it parked, with the volume low.

Sound over Wi-Fi is on by default. The phone sends its music and announcements through Android Auto rather than
Bluetooth. The service mixes the two, turning the music down while an announcement plays, and plays the result through
the car's sound library. Calls stay on Bluetooth. The `audio-wifi` file changes the settings below; an empty file uses
the defaults. To use Bluetooth instead, put `off` on a line in the file, or, when the file does not exist, create
`select-bt-audio`. Flare Drive's "Sound through Android Auto" switch writes an empty file, which turns it on; its off
position deletes the file, which leaves sound over Wi-Fi on. Until Flare Drive writes `off` itself, turn it off in
Mini-AA with *Ton über WLAN* on the start screen, or in the standalone AA Sound Switch app in
`tools/aa-sound-switch/`. Both connect over SSH as root and write `off` or `on` while keeping the other lines. AA
Sound Switch asks for the head unit's address and root password without saving the password;
`bash tools/aa-sound-switch/build.sh` builds `artifacts/aa-sound-switch-1.0.apk`, which needs the Android SDK.

The car only plays a sound output once its audio manager has connected it to the speakers. Before the first sound of a
session, the service asks for that connection on the car's network, as BMW's CarPlay does for its music: route `0x315`,
the `entertainment` output. It gives the route back when the session ends or Android Auto stops. While the route is
ours, iDrive shows no Bluetooth audio selected, and the volume knob sets the level.

When sound over Wi-Fi is on as iDrive starts (the default), the iDrive app also handles the cluster and Media/Radio
tile for Android Auto's music (after changing the setting, restart the head unit once for this part to take effect):

- **Instrument cluster.** The cluster shows its media menu with the song title instead of "no active entertainment source" ([why](aa-media-source-re.md)).
- **Media/Radio tile.** iDrive's main menu Media/Radio tile shows the song, artist, album and album art instead of "Unknown artist / Unknown track".
- **Steering-wheel roller.** Roll down then push for the next track, or roll up then push for the previous one, within 4 seconds, whoever has the screen and outside calls. Once rolled, each push skips another track in that direction. Before a head unit restart, roll again before each push. With Bluetooth audio the roller is iDrive's, as before. The [wheel capture guide](wheel-media-capture.md) records the roller and button messages without changing the source.

Each line of the file is optional:

| Line | Meaning | Default |
|---|---|---|
| `off` / `on` | Use Bluetooth instead of sound over Wi-Fi, or turn sound over Wi-Fi on again | on |
| `pcm=…` | The sound output, named as in the head unit's `/etc/asound.conf` | `entertainment` |
| `route=…` | The route asked of the car's audio manager, in hex, or `0` for none | `315` with `entertainment`, else none |
| `gain=…` | Overall level, 0 to 100 % | 100 |
| `duck=…` | How much music is left during an announcement, 0 to 100 % | 30 |
| `prompt-pcm=…` | The output for announcements while Android Auto's music isn't playing | `carplay_alt` |
| `prompt-route=…` | Their route, in hex, or `0` to keep every announcement in the music's mix | `31a` with the defaults above, else `0` |

The service log shows the request: `asking the car's audio manager for route 0x315`, then `route 0x315 connected to the
speakers by the car's audio manager`, or why not. The output may refuse to open until the car has switched the route.

The car can refuse the route or take it back, for example as it switches its sound off and on again with the car. The
service then asks again while music plays:

- **Refused or unanswered.** Asked again at the next sound after 5 s, then 10, 20 and 40 s, then every minute. After
  8 failures in a row, it waits until the phone starts its music again.
- **Taken back.** The iDrive app tells the service which source iDrive plays (`carsource` in the log). If CarPlay's
  source, which the route makes current, stays current but loses its connection, the route is asked for again at once,
  or after the same pauses when it happens again within a minute. If another source took over, such as the radio
  chosen in iDrive, the route is asked for only once the phone starts its music again or Android Auto comes back on
  screen, so the radio keeps playing while its screen is shown.
- **Back on screen.** When you return to Android Auto from the radio, the route is asked for again even if the phone
  never stopped its music. The log shows `Android Auto on screen: route 0x315 asked again after another source`.
- **Granted but never played.** If the iDrive app hasn't seen CarPlay's source play 8 s after the car granted the
  route, that counts as a refusal.

If Android Auto is on screen with music waiting and the car has not granted the route and opened the output within
15 seconds, the service gives sound over Wi-Fi up for that run. It gives the route back and tells the phone its sound
is lost. The iDrive app switches iDrive's source to Bluetooth audio, and the next Android Auto session connects
without the Wi-Fi audio outputs, so its sound stays on Bluetooth. Stop and start Android Auto to reconnect with a
session that uses Bluetooth sound from its start. The log shows `sound over Wi-Fi not available after 15000 ms: route
0x315 given back, iDrive app switches to Bluetooth audio`. The playback thread runs at real-time priority
when the service runs as root (`playback thread: SCHED_RR priority 50`), against gaps from the car's short sound
buffer.

The log shows `the car took route 0x315 back`, `another source took over`, and each new request. The iDrive app's log
shows `iDrive's entertainment source is 0x…` as it changes. This part needs sound over Wi-Fi on as iDrive starts,
like the cluster below. Tested on PC only.

An announcement while Android Auto's music isn't playing, over the radio for example, doesn't take the music route,
which would stop the radio. It plays on its own output under route `0x31a`, as CarPlay plays Maps over the radio, so
the car lowers the radio for it instead. The route is asked for as the announcement starts, and the sound waits for the
car's answer, 3 s at most. It's given back a second after the last announcement. If the car refuses the route, the
announcements go into the music's mix for a minute. The log shows `prompt on PCM 'carplay_alt'`, the route's request
and answer, and `prompt route 0x31a given back`. Tested on PC only.

The phone may send ten messages of music, about 0.4 s, ahead of the service's answers. The service answers each one
once its sound has been played, as Google's own head unit does, so those ten wait in the car and the phone sends at
the speed the car plays. A pause of up to about 0.4 s on the Wi-Fi or the cable is then not heard. Announcements are
answered as they arrive, as before. The log tells what the music did:

| Line | Meaning |
|---|---|
| `media ran dry: nothing from the phone for 380 ms (gap 2 of this session)` | The music stopped for want of sound. A time near 400 ms or more is a link that stalled. A few milliseconds is a phone that sends slower than the car plays |
| `media plays again after 120 ms` | How long the gap lasted |
| `media: more than 1200 ms waited, the oldest 700 ms dropped` | The car's output stalled, and the music skipped ahead to catch up |
| `session ended: media … ms in (… ms lost, … gap(s), at most … ms waiting)` | The totals since the service started. `at most … ms waiting` is near 430 when the phone keeps its ten messages ahead |
| `media acked once played: … ack(s), … forced after 1000 ms unplayed, at most … unacked at once` | Forced answers mean the output took no sound for a second: the phone was answered anyway, so that its music never stops for good |

The first twenty gaps of a session are logged, then every twentieth. Tested on PC only.

`evo-sound` lists the outputs and plays a test tone, without asking for a route. Build it with `make dev-tools` and copy
it to `/tmp`. It isn't installed.

```sh
LD_LIBRARY_PATH=/usr/local/lib:/usr/lib:/lib /tmp/evo-sound list
LD_LIBRARY_PATH=/usr/local/lib:/usr/lib:/lib /tmp/evo-sound tone entertainment 6 5
```

`tools/car_sound_probe.sh <situation>` changes nothing. It records what the head unit declares and which outputs each
source opens. Run it once each for the radio, Bluetooth, CarPlay and a navigation announcement, then compare.

## Voice control and the radio

With Android Auto on screen, a short press of the steering-wheel voice button starts your phone's Assistant, as a
short press starts Siri with CarPlay. A long press stays iDrive's voice control, and with Android Auto off screen the
button behaves as before. The car's microphone goes to the phone when Android Auto asks for it. If another program
holds the microphone, the service asks again every 100 ms for up to 10 seconds; a capture that sends no sound for
2 seconds is closed, and after three silent failures in a row it rests until the next request.

"Hey Google" is handled by the phone, not the head unit. In the Google app, turn on Voice Match and allow the
Assistant while the phone is locked or connected to Android Auto. Without those phone settings the steering-wheel
button still starts the Assistant, but the phone does not listen for "Hey Google".

While Android Auto is on screen, the app keeps iDrive on its blank page. When the FM tuner changes frequency and
raises iDrive's station page (screen 523), or when sound plays over Wi-Fi and the car opens its Media/Radio list
(screen 20) as it grants Android Auto's music route, the app returns iDrive to the blank page at once, up to 4 times
in 10 seconds, so Android Auto stays visible. With sound over Bluetooth, the Media/Radio list is an ordinary iDrive
screen. Keys left to iDrive, such as MENU and MAP, still open iDrive's screens, and after 4 raised screens in
10 seconds Android Auto steps aside as it does for a key. While Android Auto is on screen, MEDIA opens Android Auto's
media app. If iDrive also opens its short list of sources (screen 2026) over the blank state, the app closes the list
with its own popup and returns to the blank state; if iDrive keeps the list for 2 seconds or more, Android Auto steps
aside for it like any popup. Returning to Android Auto asks for the music route again, so the radio stops when Android
Auto takes over, and announcements play over the radio on route `0x31a`.

## Bluetooth audio

> [!WARNING]
> The automatic source switch has been tested on a PC only.

When sound goes over Bluetooth, the car only plays Android Auto's sound while iDrive's source is Bluetooth audio. The
iDrive app picks that source for you whenever Android Auto comes on screen, including when you return to Android Auto
from the radio. It sends iDrive's own "mode player select" event for Bluetooth audio (focus ID 2270, player type 13)
to iDrive's event queue, just as choosing *Bluetooth audio* in the Media source list does. The app keeps hold of that
queue from the moment iDrive creates it.

- It happens once each time Android Auto comes on screen, and also when sound over Wi-Fi gives up while Android Auto
  is shown. During a call or in reverse the app waits, and after 2 minutes it gives up and leaves the source as it is.
- If iDrive's media app is in front, iDrive also opens its Bluetooth audio screen. For 2 seconds the app holds back
  iDrive leaving the Android Auto screen, the same way it does when NAV, MEDIA or COM opens an Android Auto app.
- If the phone's Bluetooth audio isn't connected yet, iDrive drops the current source and starts Bluetooth audio once
  it connects. It's silent until then.
- The app sends nothing if it didn't find iDrive's event queue when it started, or if `sendEvent` isn't at the address
  it had on `202306092158`. With logs on, `app.log` says which.

Sound uses Bluetooth when sound over Wi-Fi is off in the settings, when its sound library is missing, or after it was
given up for this run. With no `audio-wifi` file, the `select-bt-audio` file selects Bluetooth:

```sh
touch /var/local/data/AA/select-bt-audio    # with no audio-wifi file
rm /var/local/data/AA/select-bt-audio
printf 'off\n' > /var/local/data/AA/audio-wifi    # Bluetooth; delete the file to return to the default
touch /var/local/data/AA/maintenance    # logs, when needed
```

## Mini-AA QR code

> [!NOTE]
> This works in the reference car since 0.1.4. The PIN screen and the picture use parts of iDrive that no other app on
> this head unit uses. With logs on, the app's log records each step.

The Android Auto menu has a *Mini-AA* row above *Hilfe*. It asks for a PIN, then shows a QR code. Mini-AA scans
the code to join the car's Wi-Fi and find the head unit. The code keeps the `flaredrive://car` link scheme, so
Flare Drive can still scan it. The code holds the Wi-Fi name and password, read from wland's
`/tmp/wland/ap.conf`, and the head unit's address on `wlan0`. It never holds the root password. On first use you choose
a PIN of 4 to 8 digits and type it twice.

- The code disappears while the car moves (`driving.speedActual` at 3 km/h or more), and returns when it stops if the
  page is still open.
- Leaving the page forgets the code, so the next visit asks for the PIN again.
- Five wrong PINs in a row lock the page for a minute. Each wrong PIN after that doubles the wait, up to an hour. The
  count is kept in `flare-pin`, so a restart doesn't reset it, though the wait starts over from the restart.
- If the car's Wi-Fi is off, the page says so. wland switches the hotspot off some time after its last client leaves,
  and starting Android Auto switches it back on.

Forgot the PIN? Delete the file and open the row again to choose a new one:

```sh
rm /var/local/data/AA/flare-pin
```

## Logs

Without the `maintenance` file, EntryNav2-AA logs nothing, either to flash or to memory. To chase a fault, turn logs on,
make the fault happen again, copy the logs off, then turn them off.

```sh
touch /var/local/data/AA/maintenance
```

| Log | Where | Size |
|---|---|---|
| iDrive app | `/var/local/data/AA/app.log`, moved to `app.old.log` when it passes 512 KB | 512 KB per file, kept across restarts |
| Android Auto service | `/var/local/data/AA/service.log`, copied to `service.old.log` and emptied when it passes 1 MB | About 2 MB in all, kept across restarts |

To copy them to the PC:

```sh
scp root@169.254.1.0:/var/local/data/AA/app.log root@169.254.1.0:/var/local/data/AA/service.log .
```

To turn logs off and delete them:

```sh
rm -f /var/local/data/AA/maintenance /var/local/data/AA/app.log /var/local/data/AA/app.old.log \
    /var/local/data/AA/service.log /var/local/data/AA/service.old.log
```

## Crash guard

The app counts every iDrive start in `/var/local/data/AA/app-guard` the moment iDrive loads the library, before the app
even exists, so a crash between the two still counts. A start that loads the library twice counts once. If iDrive
restarts three times in a row, each within 2 minutes of loading the app, the app stays off and iDrive runs without it.
Two minutes without trouble clear the count.

The guard fails closed. If the app can't record a start because the data partition is full or read-only, it stays off,
since the guard could no longer stop it. Installing a new version resets the count.

To keep the app off without touching the system, create `app.disable` by hand. Once you've found the cause, turn the app
back on with:

```sh
rm -f /var/local/data/AA/app.disable /var/local/data/AA/app-guard
reboot
```

## Checking the installation

`setup.sh status` prints the version, the folders, whether iDrive has the app loaded and the crash guard's state. It
writes nothing.

```sh
sh /opt/aa/setup.sh status
```

The same checks by hand:

```sh
ls -la /opt/aa /opt/hmi/data/ro/Plugins/AAEntryNav /var/local/data/AA
grep -c libAAEntryNav /proc/$(pidof HmiMain3D)/maps   # above 0: iDrive has loaded the app
pidof evo-trial aa-entrynav                           # Android Auto is running
```
