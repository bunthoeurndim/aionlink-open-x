<p align="center">
  <img src="docs/assets/aionlink-open-x.png" alt="AionLink Open X icon" width="160" />
</p>

<h1 align="center">AionLink Open X</h1>

<p align="center">
  <strong>Android Auto and your phone's screen in a GAC AION with ICCOA CarLink.</strong><br />
  An independent, open-source Android client. No root, no manufacturer apps.
</p>

<p align="center">
  <a href="LICENSE"><img alt="GPL v3 or later license" src="https://img.shields.io/badge/licencia-GPL--3.0--or--later-22c55e?style=flat-square" /></a>
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.1.20-7f52ff?style=flat-square&amp;logo=kotlin&amp;logoColor=white" />
  <img alt="Android 10 or later" src="https://img.shields.io/badge/Android-10%2B-3ddc84?style=flat-square&amp;logo=android&amp;logoColor=white" />
  <img alt="Version 0.42.0.247 research" src="https://img.shields.io/badge/version-0.42.0.247--research-1f5fd1?style=flat-square" />
  <a href="docs/PROGRESS.md"><img alt="Experimental status" src="https://img.shields.io/badge/estado-experimental-f59e0b?style=flat-square" /></a>
</p>

<p align="center">
  <a href="#what-it-does">What it does</a> ·
  <a href="#status">Status</a> ·
  <a href="#using-it">Using it</a> ·
  <a href="#building">Building</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#documentation">Documentation</a>
</p>

---

## What it does

The GAC AION i60 only offers **ICCOA CarLink**, a Chinese projection protocol
that international phones do not include. AionLink Open X implements the phone
side of that protocol and brings four presentations to the car:

- **Lite — Android Auto**, via [OpenHeadunit Lite](#openheadunit-lite).
  Lite needs OpenHeadunit Lite installed first and Android Auto's head unit
  server started; it needs neither screen sharing nor AionLink's shell.
- **Mirror — the phone screen**, with screen sharing, touch and sound.
  Mirror needs screen sharing, but not AionLink's shell.
- **Dashboard — AionLink's own panel**: rail, Home map + media, GNav,
  Media/Radio/Podcast, Apps & Web, Notifications, light/dark and
  English/Khmer. Dashboard uses screen sharing plus AionLink's embedded
  shell for mini-apps and car sound.
- **Samsung DeX presentation (beta, Samsung only, Build 234)**: an opt-in
  toggle replaces the Dashboard with a separate, pure, full-screen DeX
  desktop — no AionLink rail. Toggle off keeps Standard Dashboard exactly
  as before. On non-Samsung devices DeX is fully disabled (toggle/size
  hidden) and, since Build 238, DeX/desktop settings cleanup is also
  skipped, so a user's own desktop-mode setting is never touched. Build 238 also bounds shell-service commands (4s timeout), serializes mini/DeX display create/release, waits for the own shell instead of hanging on "Opening...", and reports create timeouts/empty replies with distinct codes (-14/-15/-16) and the real app name. Build 239 adds a shell-service version handshake and wrapped error text. Build 247 forces a display-scoped poke at screen-off, expires the poke latch with a 60s retry, and exports a keep247 proof ring after the car image still died at screen-off until unlock. Build 246 delays car video 900ms sender-side for A/V sync after audio still ran ~1s late at -1650ms offset (receiver clamps past audio PTS). Build 246 also restores the panel-off display-group userActivity poke (own panel-wake latch, no dim lock) after the car image went gone a while after screen-off, with keep246/imageWatchdog246 proof logs. Build 245 restores proven 241 DeX caption flags, adds a DeX caption watchdog (launcher-launched DeX apps forced to freeform), validated decors routes for the locked-screen taskbar, and a DeX Home-button fallback (launcher task to front). Build 244 separates Standard from DeX completely (Standard display created without system-decors flag, decors explicitly off, all DeX globals deleted in Standard) and fixes the DeX caption/title bar (robust IWindowManager decors lookup after 243 logged decors=no-api, desktop-windowing override on in DeX only, freeform launch for DeX mini-apps). Build 243 fixes DeX taskbar decors via IWindowManager and stops keeping the phone panel on screen-off (dim lock/routine userActivity removed). Build 242 strengthens steering-wheel media dispatch (playing MediaSession first, DeX-display injection fallback, forwarding logged) after a DeX log showed no wheel frame reaching the app. Build 241 holds the DeX display group while the phone panel is off, re-asserts DeX taskbar decorations across lock/wake/unlock, and moves car audio offset to -1650ms after the owner still heard ~1s late at -650ms. Build 240 fixes a regression from 237: saved DeX settings were persisted through SharedPreferences on the shell service's system context (no data directory), which threw on every mini-app/DeX create; they now persist to a shell-owned file and cleanup can never fail an open. DeX is new: Build 233 proved DeX can appear, but embedded in
  the mini-app area it went off-screen and Recents got stuck, so 234 moves
  it to its own full-frame display. Car proof is still pending (see
  [Status](#status)).

Dashboard features include:

- **Mini-apps**: run installed phone apps (Google Maps, ReVanced YouTube, or
  any app you pick) beside the rail, with real logos, pin-to-rail, drag
  reorder, keep-alive return, long-press to close, Add Mini-app loading
  state, and touch mapped dynamically to the picture. An Apple
  AssistiveTouch-style floating button (drag, edge snap, idle fade) opens
  Back / Home / Keyboard / Close over embedded and full-screen mini-apps.
- **Embedded shell (no Shizuku required)**: AionLink pairs once with its own
  wireless debugging (in-app PIN or notification code), then runs its own
  shell-uid (2000) service, daemonized by a native starter before the JVM,
  for mini-apps, touch injection, keyboard policy and car sound. A running
  shell survives Wi-Fi disconnect (owner-proven for hours); starting a dead
  shell still needs real Wi-Fi once. Shizuku remains only a legacy fallback.
- **Bank mode**: resting state keeps wireless debugging **off** so bank apps
  such as ABA Mobile open (ABA blocks while wireless debugging / a Shizuku
  server is running); connecting to the car or tapping Resume turns wireless
  debugging on only when the shell is dead. Developer options stay on.
  Bank mode only presents a clean phone when nothing is actually being
  shared — it never hides live screen sharing from a bank app.
- **Car sound**: shell audio capture at 48 kHz stereo (media, guidance and
  other usages; no share prompt), steering-wheel next / previous /
  play-pause, media paused automatically when the car disconnects, and an
  audio/video sync offset tuned from owner testing (sound was 0.5–1 s late;
  Build 231 moved the offset to −650 ms, car confirmation pending).
- **Native keyboard (in progress)**: Keyboard sets the mini display's IME
  policy to LOCAL and prefers Gboard, so tapping a text field should raise
  Gboard on the car screen, never the phone. Policy readback is proven
  (`policyAfter=0`); Gboard actually appearing is still being verified
  (Build 230 added the system-decorations flag the IME needs).
- **Quick reconnect**: after the first pairing, later connections skip the
  code — the phone keeps a stored key for the car and proves it instead of
  asking for a PIN. Auto-reconnect after an unexpected drop retries with
  QUICK up to 3 times.
- **Car watch and mode picker**: the app watches in the background for the
  car and notifies when it is near; the home screen picks the projection
  mode for the next connection.
- **Performance monitor**: expandable graphical card (CPU, temperature,
  fps, bitrate, encode time, memory, battery, shell uptime) with a thermal
  ladder that lowers load when the phone heats up.

```text
Galaxy S25 Ultra                                              GAC AION i60
┌────────────────────────────┐   Wi-Fi Direct + ICCOA    ┌──────────────────┐
│ Android Auto               │                           │                  │
│   ↓ (head unit server,     │   H.264 video 1920x960    │  CarLink         │
│      local)                │ ────────────────────────► │  screen          │
│ OpenHeadunit Lite          │   AAC audio 48 kHz        │                  │
│   ↓ surface + audio        │                           │                  │
│ AionLink Open X ───────────┼──◄────── touches (UIBC) ───┤                  │
└────────────────────────────┘                           └──────────────────┘
```

Reference vehicle: **GAC AION i60 REEV Platinum** (ADiGO unit, firmware
`GAC_T51_IDC_S003_260310_0742921_R`). Reference phone: international **Samsung
Galaxy S25 Ultra** with Android 17.

<p align="center">
  <img src="docs/assets/screenshots/aionlink-probe.png" alt="AionLink Open X home screen" width="300" />
  &nbsp;&nbsp;
  <img src="docs/assets/screenshots/openheadunit-lite.png" alt="OpenHeadunit Lite screen" width="300" />
</p>

## Status

**Current situation (2027-01-01).** Build **234**
(`0.42.0.234-research`, commit `bbb4aae`, pure Samsung DeX presentation)
passed CI and the GitHub emulator and was released as **Latest**; its car
test is still pending. Build **235** is included in this push: display size
Small / Normal / Zoomed (DeX defaults Small, Standard defaults Normal,
override saved per mode). Its CI, emulator run, release and car test follow
this push — check the [Releases page](https://github.com/bunthoeurndim/aionlink-open-x/releases)
for the build marked Latest before installing. Every build gets a GitHub
release with release notes; the per-build history is in
[CHANGELOG.md](CHANGELOG.md) and [docs/RELEASE_NOTES.md](docs/RELEASE_NOTES.md).

Each row says **how** it was checked: in the car, only on the phone, in the
GitHub emulator, or by owner report. "Implemented" means code-complete with
CI/emulator proof where stated — not car-proven.

| Feature | Status | Evidence |
|---|---|---|
| ICCOA session: BLE, Wi-Fi Direct, AUTH, CONTROL, RTSP | ✅ Works | On the AION since 0.25 |
| Mirror 1920x960 at 30 fps with AAC audio | ✅ Works | On the AION with 0.34; phone not muted |
| Mirror touch | 🟡 Partial | Taps outside the middle strip can drop in portrait; "Car touch" accessibility service must be on |
| Android Auto via OpenHeadunit Lite | ✅ Works | Video, audio, touch and reconnection proven in the car (build 45 onwards) |
| Quick reconnect without the code (QUICK) | ✅ Works | Proven in the car 2026-11-16/17; failure falls back to the PIN dialog |
| Auto-reconnect after a drop | 🟡 Implemented | QUICK retries (max 3); real-drop car test still open |
| Car watch and projection mode picker | 🟡 Partial | Watch notifies and restarts after disconnect/update/restart; auto-open needs full-screen alert permission |
| Dashboard (rail, Home map + media, light/dark, Add Mini-app loading) | ✅ Works | Owner phone/car tested through Builds 220–221 (Preview, light mode, loading accepted 2026-12-30) |
| Mini-apps (Maps/ReVanced/picked apps) via embedded shell | ✅ Works | Own shell, no Shizuku needed; Preview mini-surface proven in emulator (220) and on phone (221) |
| Embedded shell survival | ✅ Works | Native starter daemonizes before JVM (212); owner drives: shell alive ~6.8 h and later 28.7 h, Wi-Fi disconnected, restarts=0 |
| Shell restart without Wi-Fi | ❌ Not possible so far | Dead shell needs real Wi-Fi once: wireless debugging does not advertise over cellular, local hotspot or car Wi-Fi Direct (proven 164/165); Samsung blocks the legacy TCP port arm (160) |
| Bank mode / ABA | ✅ Works | Bank ON = wireless debugging OFF (shell may stay alive; ABA opens), developer options stay on; Resume on real Wi-Fi |
| Car sound (shell capture) | ✅ Works | 48 kHz stereo to car proven Build 222 (213's privileged-capture regression fixed); guidance voice included, cellular call voice not capturable |
| Steering-wheel next / previous / play-pause | ✅ Works | CONTROL custom-key events proven in car Build 222; 226 long-press Back broke it and was removed in 229 (keys work again, owner-confirmed); Back is on AssistiveTouch |
| Media stops on car disconnect | 🟡 Implemented | Build 224 pauses all players on real session end; car proof pending |
| AssistiveTouch button/menu | ✅ Works | Apple-style rings + menu (227/228), owner screenshots; drag/snap/idle fade |
| Native Gboard keyboard on car | 🟡 In progress | IME policy LOCAL proven (`policyAfter=0`, Gboard default) but keyboard did not appear (229 log); 230 added system decorations + refocus — appearance still to confirm |
| Full-map button | 🟡 Implemented | 231 fixed touch latch eating the pill tap; car proof pending |
| Maps AI (Gemini) route black screen | 🟡 Implemented | 231 watchdog relaunches mini-app only when no resumed activity; car proof pending |
| A/V sync | 🟡 Implemented | Sound 0.5–1 s late (owner); 231 offset −650 ms; car proof pending (next −900 / −450 ms) |
| Swipe smoothness | 🟡 Implemented | 232 async MOVE injection (was WAIT, dropping samples); 30 fps video floor remains; car proof pending |
| Mini-app image + touch with phone screen off | 🟡 In progress | Still failing on 232 owner test (first lock image off, touch dropped; panel stayed on). 230 private never-blank display + 233 panel/refocus fixes + 234 parity work are implemented; smooth first-lock behaviour is **not yet owner-proven** |
| Samsung DeX presentation | 🧪 Beta, implemented | 233: DeX appeared inside Dashboard but off-screen/Recents stuck (owner screenshot). 234: pure full-screen DeX, no rail, forced car audio, screen-off parity — CI/emulator passed, released Latest; car proof pending |
| Display size Small / Normal / Zoomed | 🟡 Implemented | Build 235 included in this push; defaults DeX Small / Standard Normal, override saved per mode; CI/emulator/release/car proof pending |
| Performance monitor | ✅ Works | Graphical expandable card, thermal ladder (213/214); phone still runs hot on long drives (thermal level 2 seen) |
| Wired USB/AOA connection | 🧪 Experimental | No authentication with the AION |

Known gaps: no beta release yet (car-test gate still open — screen-off
mini-app behaviour is the main blocker); release notes for Builds 165 and
175 are missing from the Releases page (their fixes shipped inside later
builds); Shizuku removal (phase 4) not done; Media/Local empty states and
main-thread binder blocking still open.

No compatibility with other vehicles or phones is claimed. Published versions
are research builds (`-research`).

## Using it

Download the latest APK from the [Releases page](https://github.com/bunthoeurndim/aionlink-open-x/releases) — no sign-in needed. OpenHeadunit Lite has its own [releases](https://github.com/bunthoeurndim/open-headunit/releases) in its fork.

### Apps you need

| App | Needed for | Link |
|---|---|---|
| **AionLink Open X** | Everything | [Releases](https://github.com/bunthoeurndim/aionlink-open-x/releases) |
| **OpenHeadunit Lite** | Android Auto mode only | [Releases](https://github.com/bunthoeurndim/open-headunit/releases) |
| **Android Auto** | Lite mode only (head unit server) | Preinstalled / Play Store |
| **Shizuku** | **Not required** — legacy fallback only; AionLink runs its own embedded shell. Note bank apps block while a Shizuku server runs | [Official Shizuku](https://shizuku.rikka.app/) |
| **Google Maps / ReVanced YouTube** | Optional mini-apps | Play Store / your own install |

Dashboard and Mirror modes need only AionLink. Mini-apps and car sound use
AionLink's own embedded shell: pair once (in-app PIN or the notification
code from Wireless debugging settings), with real Wi-Fi connected. After
that a running shell survives Wi-Fi disconnect; only restarting a dead
shell needs real Wi-Fi again. Some bank apps refuse to run while wireless
debugging or a Shizuku server is running ("screen sharing detected") — that
is what Bank mode is for: resting state keeps wireless debugging off, and
connecting to the car turns it back on only if the shell is dead.

1. **AionLink Open X** (`org.aionlink.open.lab`), built from this repository.
2. **OpenHeadunit Lite** (`org.aionlink.headunit.lite`), built from the `main`
   branch of [our Open Headunit fork](https://github.com/bunthoeurndim/open-headunit),
   which carries the AionLink surface bridge and touch tracing.
3. **Both signed with the same key.** The bridge between them uses the
   `signature` permission
   `org.aionlink.headunit.lite.permission.AIONLINK_SURFACE`; with different
   keys, Android does not let them talk to each other. Install Lite first, as
   it is the one that defines that permission. Lite shares neither package nor
   permissions with full Open Headunit: both can be installed, and AionLink
   only uses Lite.
4. **Android Auto** with developer mode on. In its settings, menu ⋮ →
   **Start head unit server**. Repeat after every Android Auto update and
   every phone restart.

### First time on a phone

Open **AionLink Open X**. If something is missing, the **Before connecting**
card shows it with a button to fix it:

- **Bluetooth and nearby devices**: to find the car and create its Wi-Fi Direct network.
- **Car touch**: the accessibility service that applies the car screen's
  touches. Android may turn it off when the app updates; if that happens, the
  card reappears.
- **OpenHeadunit Lite** installed.

Open **OpenHeadunit Lite** once, read and accept the safety notice, and grant
the permissions. From then on it works in the background; there is nothing to
configure.

### Connect

1. With the car **parked**, open CarLink on the car screen.
2. In AionLink Open X tap **Find my car** and then **Connect** next to the receiver.
3. Enter the code the car shows (first pairing only — later connections skip
   it; see [Reconnecting without the code](#reconnecting-without-the-code-quick)).
4. Android Auto appears on the car screen. You can turn off the phone screen.

In mirror mode, tap **Prepare screen and audio capture** before connecting,
or the car closes the session about 10 s in.

### Reconnecting without the code (QUICK)

The first connection with a code creates a long-term key for the car on the
phone and stores the car's key. From the second connection on, the app
connects without showing the code dialog. If the car rejects the saved key,
the app deletes it and asks for the code exactly as before — the fallback is
the normal flow, not an error. The diagnostics export shows how many saved
keys the phone holds (`Quick connect: saved keys=N`). Proven in the car: the
Aion receiver accepts a saved key from AionLink — the second and later
connections skip the code (verified 2026-11-16 and 2026-11-17).

### Car watch and projection mode

- **Car watch** (Advanced options → Automatic connection): the app watches in
  the background for the car's ICCOA advertisement and notifies when it is
  near. Tapping the notification opens the app, prepares the connection, and
  opens the code dialog with automatic AUTH pre-checked. The notification
  opens the app by itself only when the full-screen alert permission is
  granted (Advanced options offers the button when it is not) and the phone
  screen is off or locked; with the phone awake, Android shows a banner
  instead. The watch resumes after a disconnect, an app update, and a phone
  restart.
- **Projection mode** (home screen): Mirror, Dashboard, or Lite is the
  default for the next connection (Lite is the default). Switching mode in
  the middle of a session stops only the video stream; the new mode applies
  when the car next sends PLAY, with no new PIN.
- **Samsung DeX presentation (beta)** (main screen, Samsung only, default
  off, Build 234): when on, the next Dashboard connection is a pure
  full-screen DeX desktop instead of the rail Dashboard — open apps from
  the DeX drawer/taskbar, sound goes through the car, and you exit by
  disconnecting or turning the toggle off and reconnecting. When off,
  Standard Dashboard is unchanged. Display size (main screen, Build 235):
  Small / Normal / Zoomed, defaulting Small for DeX and Normal for
  Standard, with the override saved per mode and applied on the next
  connection / mini-app open.

Mirror and panel modes, image quality, car-free tests, the USB connection, and
diagnostics export are under **Advanced options and diagnostics**.

> **Safety:** do not handle the phone or the app while driving. New tests are
> done with the car parked.

## Building

### Requirements

- Windows with Android Studio (its JDK, in `jbr`) and the Android SDK.
- Python 3 for the analysis tools and tests.

Pinned versions: **Gradle 8.13**, **AGP 8.9.1**, **Kotlin and Compose 2.1.20**,
minSdk 29, compile/target SDK 35.

GitHub Actions also builds the Open X debug APK automatically on every push and
pull request (`.github/workflows/build-apk.yml`): it runs the Python and JVM
unit tests, then builds AionLink Open X and uploads it as the
`aionlink-open-x-apk` artifact. The build is signed with the shared key (see
below), so it installs over the app already on the phone; the workflow
verifies the APK carries that key.

### AionLink Open X

```powershell
git clone https://github.com/bunthoeurndim/aionlink-open-x.git
cd aionlink-open-x\android
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
./gradlew.bat testDebugUnitTest :app:assembleDebug :app:lintDebug -PaionlinkLab
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Open X is the only variant: AionLink Open was the same code with a different
package name (`org.aionlink.open`), kept only so its author could test without
overwriting his daily app. The `scripts/Build-Android.ps1` script runs the
tests and lint and copies the APK to `artifacts/builds/`.

**Shared signing.** So that APKs from different PCs update the same installed
app, create `android/keystore.properties` (never committed to Git) with
`storeFile`, `storePassword`, `keyAlias`, and `keyPassword`. Use that same key
for OpenHeadunit Lite. The GitHub builds use the same key from repository
secrets (`ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`); keep a copy of the keystore and its passwords — losing them
means uninstalling before any update.

### OpenHeadunit Lite

```powershell
git clone https://github.com/bunthoeurndim/open-headunit.git
cd open-headunit
./gradlew.bat :app:assembleLiteDebug
```

GitHub Actions also builds and re-signs Lite on every push to `main`
(`.github/workflows/build-lite-apk.yml`) and uploads the
`openheadunit-lite-apk` artifact.

The `lite` variant lives in `app/src/lite/` of the fork. The same change is
saved here as a patch:
[patches/open-headunit/openheadunit-lite.patch](patches/open-headunit/openheadunit-lite.patch).

## OpenHeadunit Lite

An edition of [Open Headunit](https://github.com/andreknieriem/open-headunit)
(AGPL-3.0) dedicated to AionLink Open X. It installs alongside the full app:

- **Fixed settings** on every start: standalone mode only, 1080p, H.264, 30 fps,
  landscape, audio to AionLink.
- **A single screen**: status, safety notice, permissions, and stop session.
- **Surface bridge**: AionLink hands it its encoder surface and an audio pipe.
  Lite decodes Android Auto directly into it and returns 48 kHz PCM, with no
  virtual display or system privileges.
- **Fast reconnection**: on reconnecting it forces a full frame and the picture
  returns in ~1.6 s.
- **Touch tracing**: every bridge touch is logged (log tag `OPENHU`), so a tap
  test in the car shows whether a tap was dropped at the gate, rejected by the
  mapper, or delivered to Android Auto.
- **Lighter**: arm64-v8a only, Spanish and English, with no launcher,
  navigation, or USB features.

AionLink includes no Open Headunit code and does not manage Android Auto
authentication; it only talks to the `org.aionlink.headunit.lite` package
through the documented bridge, never to full Open Headunit.

## How it works

```text
android/
├── app/                   Screen, projection session, bridge to OpenHeadunit Lite
├── core/                  Session states
├── protocol-api/          Manufacturer-independent contracts
├── protocol-iccoa/        ICCOA AUTH: HKDF, AES-GCM, and UCar frames
├── transport-bluetooth/   BLE discovery and initial exchange
├── transport-wifi/        Wi-Fi Direct, AUTH, and encrypted CONTROL channel
├── transport-usb/         Experimental AOA
├── projection/            Wi-Fi Display source: RTSP, MPEG-TS/RTP, UIBC
└── vehicle-profiles/      Profiles and evidence per vehicle
```

1. **Discovery and linking.** BLE finds the ICCOA receiver; the Wi-Fi Direct
   network is formed with the car's code.
2. **Authentication.** AUTH over TCP with a derived session key (ECDH +
   HKDF-SHA256) and an AES-GCM-encrypted confirmation.
3. **Control.** Encrypted CONTROL channel with heartbeats and MEDIA/SENSOR
   servers.
4. **Video and audio.** The car negotiates Wi-Fi Display over RTSP. AionLink
   encodes H.264 at the car's resolution (1920x960) and AAC-LC, and sends them
   in MPEG-TS over RTP.
5. **Touch.** The car sends UIBC: Android Auto via the Lite bridge, the phone
   screen via accessibility (Mirror), or shell injection into the mini-app /
   DeX virtual display (Dashboard / DeX; MOVE events inject asynchronously
   so swipes keep their samples). Steering-wheel media keys arrive as
   encrypted CONTROL custom-key events and are dispatched to the active
   media session.

Version-by-version explanation in [docs/protocol-research/](docs/protocol-research/).

## Reproducible research

Research APKs are obtained separately and kept **local only** (`extracted/`
and `analysis/` are excluded from Git). The repository contains its own
automation and finding reports; it does not redistribute manufacturer apps or
code.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/Prepare-Tools.ps1
python scripts/analyze_apks.py
python scripts/inspect_native.py
python scripts/generate_reports.py
```

See [tool usage](docs/troubleshooting/TOOLS.md) and the
[research policy](docs/legal/REVERSE_ENGINEERING_POLICY.md).

## Development roadmap

- [x] BLE discovery, Wi-Fi Direct link, and ICCOA AUTH with the AION.
- [x] Phone projection at 1920x960 with audio and touch, verified on the AION.
- [x] Android Auto via OpenHeadunit Lite, with audio, touch and reconnection.
- [x] Quick reconnect without the code, verified in the car.
- [x] Dashboard with rail, Home map + media, light/dark, mini-apps.
- [x] Embedded shell (own pairing, native starter, survival across Wi-Fi
  disconnect) — Shizuku no longer required.
- [x] Bank mode that coexists with ABA Mobile.
- [x] Car sound, steering-wheel media keys, AssistiveTouch, performance
  monitor.
- [x] Samsung DeX presentation toggle; pure full-screen DeX (Build 234,
  car proof pending).
- [ ] Smooth mini-app image + touch from the first screen lock.
- [ ] Gboard visibly appearing on the car display.
- [x] Display size Small / Normal / Zoomed (Build 235, car proof pending).
- [ ] Beta release after the car-test gate passes.
- [ ] Remove the Shizuku dependency entirely (phase 4).
- [ ] Measure consumption and stability on long trips.
- [ ] Full wired connection.

## Documentation

| Guide | Contents |
|---|---|
| [Changelog](CHANGELOG.md) | Per-build changes, newest first (current) |
| [Release notes](docs/RELEASE_NOTES.md) | Every-build release rule and pending releases |
| [Progress](docs/PROGRESS.md) | Early per-version log (ends at Build 74) |
| [Tests](docs/TESTING.md) | Automated and hardware verification |
| [Architecture](docs/architecture/SYSTEM_ARCHITECTURE.md) | Modules, states, and limits |
| [AUTH 0.17](docs/protocol-research/AUTH_CONFIRM_017.md) | Sequence, workModes, session key, and AuthConfirm |
| [Projection 0.18](docs/protocol-research/PROJECTION_018.md) | Encrypted CONTROL, Wi-Fi Display, TS/RTP, and capture |
| [Touch and audio 0.19](docs/protocol-research/TOUCH_AUDIO_019.md) | UIBC via accessibility, AAC, MEDIA/SENSOR |
| [RTP over TCP 0.20](docs/protocol-research/RTP_TCP_020.md) | M3 block and the car's sink |
| [Sharpness 0.34](docs/protocol-research/QUALITY_PROBE_034.md) | Car resolution, bitrate, and screen-off |
| [Car mode 0.35](docs/protocol-research/CAR_MODE_035.md) | Own panel and first path to Android Auto |
| [Open Headunit 0.36](docs/protocol-research/OPEN_HEADUNIT_DISPLAY_036.md) | Virtual display and why the surface bridge replaced it |
| [ICCOA research](docs/protocol-research/ICCOA_RESEARCH.md) | Static evidence and protocol model |
| [UCar format](docs/protocol-research/UCAR_OBSERVED_FORMAT.md) | Observed frame header |
| [Open questions](docs/protocol-research/OPEN_QUESTIONS.md) | Uncertainties and next experiments |
| [Compatibility](docs/compatibility/VEHICLES.md) | Verified vehicles and features |

## Contributing

Reproducible reports with version, steps, and observed result are useful,
separating facts, inferences, and hypotheses.

```powershell
python -m unittest discover -s tests/unit -v
./scripts/Build-Android.ps1
```

Do not attach proprietary APKs, decompiled code, keys, tokens, VINs, Bluetooth
addresses, or screenshots with personal data. Anonymize logs before sharing
them.

## Credits

AionLink Open X is based on [codepdbh/aionlink-open](https://github.com/codepdbh/aionlink-open),
the experimental ICCOA CarLink client for the GAC AION, distributed under
GPL-3.0-or-later. This fork translates the app to English and adds: quick
reconnect without the code, auto-reconnect after a drop, car watch and mode
picker, steering-wheel media keys, a Wi-Fi lock for the car link,
full-bitrate video in car mode, AAC audio at 256 kbps, and Lite touch tracing
support.

OpenHeadunit Lite is based on [codepdbh/open-headunit](https://github.com/codepdbh/open-headunit),
itself a variant of [Open Headunit](https://github.com/andreknieriem/open-headunit)
by andreknieriem and mikereidis (AGPL-3.0). This fork adds the AionLink surface
bridge, touch tracing, and bridge media keys.

## License and independence

AionLink's original code is distributed under **[GPL-3.0-or-later](LICENSE)**.
OpenHeadunit Lite is a variant of Open Headunit and keeps its **AGPL-3.0**
license in its own repository. The icon is by the project's author.

Independent project, with no affiliation to GAC, AION, Samsung, Google, ICCOA,
or Open Headunit. Android Auto is a trademark of Google LLC. ICCOA CarLink
must not be confused with CarLife, Carlinkit, Android Auto, or Apple CarPlay.
