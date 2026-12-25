<div align="center">
  <img src="hmiapp/res/aa_content_preview_549x484.png" width="150" alt="Android Auto icon">
  <h1>EntryNav2-AA</h1>
  <p>Android Auto for BMW iDrive and MINI, with the Mini-AA companion app.</p>
  <p>
    <a href="https://github.com/daMustermann/EntryNav2-AA/releases"><img src="https://img.shields.io/github/v/release/daMustermann/EntryNav2-AA?include_prereleases&amp;display_name=tag&amp;sort=semver" alt="Latest release"></a>
    <a href="https://github.com/daMustermann/EntryNav2-AA/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/daMustermann/EntryNav2-AA/ci.yml" alt="CI status"></a>
    <a href="LICENSE.md"><img src="https://img.shields.io/badge/licence-PolyForm%20Noncommercial%201.0.0-blue" alt="Licence: PolyForm Noncommercial 1.0.0"></a>
  </p>
</div>

EntryNav2-AA adds Android Auto to BMWs and MINIs with the **EntryNav2** head unit, the one with CarPlay over Wi-Fi. It's
tried on the 1280×480 screen and sizes the picture for 800×480, 800×400, 1440×540 and 1920×720 screens too. NBT Evo,
ID7 and MGU units are different systems and can't run it. Start it from iDrive's *Media* menu and your phone connects
over the car's own Bluetooth and Wi-Fi, or over a USB cable. It adds two folders to the head unit and leaves BMW's
files as they are.

The car screens and the companion app are in German. The repository holds both the Android Auto programs and the
**Mini-AA** Android app that updates them.

> [!WARNING]
> EntryNav2-AA is experimental, and installing it changes the head unit's system. Install it with the car parked,
> entirely at your own risk. The authors accept no responsibility for any damage to your car or loss of its warranty.

## Updating with Mini-AA

Mini-AA guides you through each step on your phone, in German, with pictures and short text. It checks GitHub for the
newest EntryNav2-AA release and installs it on the car over the car's Wi-Fi. A new Android Auto release does not need
a new app build.

1. Park the car and open Mini-AA. The app checks GitHub and downloads the new release over mobile data.
2. In iDrive, open *Media*, *Android Auto*, *Mini-AA* and scan the QR code with the app.
3. Mini-AA connects to the head unit over SSH with the built-in root password. If your car has another password, tap
   *Passwort ändern*.
4. Tap the install button. The app copies the release over SSH and runs `setup.sh install`.
5. Tap *Auto neu starten*. If that fails, hold the on/off knob on the radio for about 30 seconds until the screen
   turns black.

The app carries one release archive inside it. If GitHub is not reachable, it installs that archive instead. On the
start screen, *Ton über WLAN einstellen* turns sound over Wi-Fi on or off without SSH. On a car that runs 0.1.9 or
older, Mini-AA asks you to update first because those versions ignore the `off` line. The
[installation guide](docs/INSTALLATION.md#updating) describes each screen, the manual fallback and the restart checks,
and the [CHANGELOG](CHANGELOG.md) lists what changed in each release.

## Releasing a new Android Auto version

The repository `daMustermann/EntryNav2-AA` must exist on GitHub before the first release. Create it once and push this
repository to it. After that, each release needs only these steps:

1. Raise `VERSION` and write the notes under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md), following
   [docs/release-notes.md](docs/release-notes.md). `publish_github.py` uses the version's own section when present,
   and the Unreleased section otherwise.
2. Run `bash toolchain/tc.sh make -j4 all hmiapp test-arm-all` and `python3 tools/verify_arm.py` with the backup of
   the car's system.
3. Run `python3 tools/package_release.py`. It writes `artifacts/entrynav2-aa-<version>-armhf.tar` and its `.sha256`.
4. Run `python3 tools/publish_github.py`. It creates the GitHub release `v<version>` in
   `daMustermann/EntryNav2-AA` with the archive, its checksum and the notes, and marks test and beta versions as
   pre-releases.
5. On the phone, open Mini-AA with mobile data. The next check offers the new release and installs it on the car.

`bash mini-aa/build.sh` builds `artifacts/mini-aa-1.0.apk` with the archive inside it. Run it after
`package_release.py` when the bundled fallback archive should change, or when the app itself changes. The app uses
the GitHub repository `daMustermann/EntryNav2-AA` ([UpdateClient.java](mini-aa/src/dev/entrynav2/miniaa/UpdateClient.java));
another repository can be given with `--repo OWNER/REPO` to `publish_github.py` only if the app's address is changed
to match.

<details>
<summary><b>Installing by hand</b></summary>

You need an ENET cable, a PC with an SSH client and the head unit's root password. Mini-AA has the default root
password built in; for the manual steps, enter your car's password.

1. Back up the car's system with `tools/backup_headunit.sh`. It only reads.
2. Copy `artifacts/entrynav2-aa-<version>-armhf.tar` to the head unit's `/tmp` and unpack it.
3. Run `sh setup.sh check`. It checks that the car has what EntryNav2-AA needs and writes nothing.
4. Run `sh setup.sh install`, then restart the head unit with `reboot`.
5. On iDrive, open *Media*, *Android Auto*, *Start Android Auto*.

| On the head unit | |
|---|---|
| `sh /opt/aa/setup.sh status` | What is installed, and whether its files are intact |
| `sh /opt/aa/setup.sh uninstall` | Removes it. Settings and logs in `/var/local/data/AA` stay, and `--purge` deletes them |

The [installation guide](docs/INSTALLATION.md) has every step in full, what each check looks at, and how to recover.

</details>

## What it does

Your phone finds the car over Bluetooth and gets the details of its Wi-Fi hotspot, the one CarPlay uses. Android Auto
then runs over that Wi-Fi and fills iDrive's screen.

- You start and stop it under *Media*, *Android Auto*, and can have it start along with iDrive.
- It answers to the car's own controls: the iDrive controller and its buttons, the touch screen, and the steering wheel
  buttons. While Android Auto is on screen, a short press of the steering-wheel voice button starts your phone's
  Assistant, as a short press starts Siri with CarPlay; a long press stays iDrive's voice control. With sound over
  Wi-Fi, MEDIA brings Android Auto back on its media app from any iDrive screen, and rolling the steering-wheel roller
  then pushing it changes track.
- Calls and the Assistant hear you through the car's microphone, and maps take their position from the car's GPS.
  "Hey Google" is detected by the phone: turn on Voice Match in the Google app and allow the Assistant while the phone
  is locked or connected to Android Auto.
- Sound plays through Android Auto by default: music on the car's speakers with the volume knob, announcements over
  the radio turn it down rather than stop it, and the cluster and Media/Radio tile show the current song and album art.
  Returning to Android Auto from the radio switches the car's sound back to it. While sound plays over Wi-Fi, Android
  Auto stays on screen when the FM tuner raises iDrive's station page, or when the car opens its Media/Radio list as it
  takes the music route. If the car does not take the audio route, the service gives it up and switches to Bluetooth
  audio; the next Android Auto session uses Bluetooth.
- Android Auto's next turn also shows in the instrument cluster and the head-up display, on cars whose cluster takes
  it over the car's network, such as the G20 and the X3 G01. F-series clusters don't show it yet.
- The phone is told the car's model, series and year, and which side the driver sits, from the `vehicle` file in the
  [settings guide](docs/MAINTENANCE.md).

### Experimental, off until you switch it on

Each one is a file in `/var/local/data/AA` on the head unit. The [settings guide](docs/MAINTENANCE.md) lists every
file, and how to turn on the logs.

| Feature | File |
|---|---|
| Android Auto over a **USB cable**, with calls on the car's Bluetooth | `usb` |
| **Wireless off**, so only the cable works and the car's Bluetooth and Wi-Fi are left alone | `wireless-off` |
| **Bluetooth audio** instead of the default sound over Wi-Fi | `select-bt-audio`, or `off` in `audio-wifi` |

## Repository layout

| Folder | What it holds |
|---|---|
| `core/` | The car's side of the Android Auto protocol, with no BMW code |
| `platform/` | The Android Auto service and the EntryNav2 hardware side: picture, inputs, Bluetooth, Wi-Fi, sound, cluster |
| `hmiapp/` | The iDrive app `libAAEntryNav.so`, with its German screens, texts and images |
| `mini-aa/` | The German companion Android app for updating the car and changing sound over Wi-Fi from a phone |
| `tools/` | The supervisor, `setup.sh`, the release scripts and the check scripts |
| `tests/` | PC tests, ARM tests run under QEMU, and fixtures |

## Building it yourself

You need Docker for the ARM build. The build links the ARM programs against a copy of the car's system, which
`tools/backup_headunit.sh` makes. That copy holds BMW files and never goes into git.

| Command | What it does |
|---|---|
| `git config core.hooksPath .githooks` | Once. Before each push to `main`, checks for secrets and runs `verify_arm.py` |
| `docker build -t entrynav2-tc:4.7 toolchain` | Once. Builds the cross compiler |
| `make check` | Style, content checks and the PC tests, as CI runs them |
| `python3 tools/verify_arm.py` | The ARM programs against the car's libraries, their tests under QEMU, and the release checks |
| `python3 tools/package_release.py` | The release archive, after `verify_arm.py` |
| `bash mini-aa/build.sh` | Builds `artifacts/mini-aa-1.0.apk` with the release archive built in; run `package_release.py` first; needs the Android SDK |
| `python3 tools/publish_github.py` | Creates the GitHub release with the archive, checksum and notes; needs the `gh` CLI |

CI can't hold the copy of the car's system, so it runs only `make check`. The pre-push hook runs `verify_arm.py` on
the commit pushed to `main`, and `tools/verify_tests.py` makes sure every test runs in one or the other.

[ARCHITECTURE.md](docs/ARCHITECTURE.md) shows how the programs fit together, and [CONTRIBUTING.md](CONTRIBUTING.md)
says what a change needs.

## Credits and licence

EntryNav2-AA is a renamed fork of [AA-EntryNav](https://github.com/CallMeLewis/AA-EntryNav) by CallMeLewis, which
started from entry-aad by Jiraiya43, now
[EntryNav2-Android-Auto](https://github.com/Jiraiya43/EntryNav2-Android-Auto), a port of
[Supra-iDrive6-Android-Auto](https://github.com/Sq00ky/Supra-iDrive6-Android-Auto) by Sq00ky. [NOTICE.md](NOTICE.md)
says which files hold their code.

EntryNav2-AA is under the [PolyForm Noncommercial License 1.0.0](LICENSE.md): you can use, change and share it for
any noncommercial purpose, but not sell it. EntryNav2-AA comes with no warranty.

EntryNav2-AA is an independent project. It is not made or endorsed by BMW, MINI or Google. BMW, MINI and iDrive are
trademarks of BMW AG. Android and Android Auto are trademarks of Google LLC.
