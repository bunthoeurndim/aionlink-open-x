# AionLink shell implementation — guide for future AI agents

Read this before touching shell/Bank/Resume code. Owner: Naomi (Master B),
Samsung Galaxy S25 Ultra SM-S9280, Android 17, Chinese GAC Aion i60.
Her phone/car test is the only proof for device behaviour. Emulator/CI
green proves compilation/logic/UI only — never Samsung wireless
debugging, pairing, binder arrival/survival, ABA, or car behaviour.
Plain simple words to owner first; tell what you change + what it fixes
before every push; batch fixes into one build/one approval; check the
open-issues family before every build; never reuse a delivered build
number; bump versionCode+versionName together (`0.42.0.<code>-research`).

## What the shell is

AionLink's own shell-uid service (no Shizuku app). The app pairs itself
once with the phone's wireless-debugging adbd (key/cert in app-private
`files/shell-spike/`), connects over mDNS+TLS, and execs
`CLASSPATH=<apk> app_process /system/bin org.aionlink.open.ShellServiceMain <pkg>`
as uid 2000. That process creates `ShizukuAudioService` binder and
delivers it two ways: package broadcast `org.aionlink.open.SHELL_BINDER`
and direct provider call `content://<pkg>.shellbinder` (198). Binder
gives virtual display/mini-apps, sound route, touch, and grants
`WRITE_SECURE_SETTINGS` (needed to toggle wireless debugging).

Key files (all `android/app/src/main/kotlin/org/aionlink/open/`):
- `ShellService.kt` — start/ensureReady/Resume/dashboard, binder intake,
  Wi-Fi classification, blockers, launch proof, survival test.
- `ShellSpike.kt` — ADB manager, pairing key, exec/execSync/probe,
  fresh rediscovery, car-hotspot diagnose (206).
- `BankMode.kt` — wireless OFF/ON, persisted bank intent, manual override.
- `ShellPairing.kt` — 6-digit pairing flow (in-app code entry; never
  notification-only, never phone keyboard while driving).
- `MainActivity.kt` — Advanced Shell dashboard UI (Start/Resume,
  Bank Stop, Diagnose car hotspot, Upload diagnostics), Start progress.
- `ReportUploader.kt` — Save/Upload diagnostics to reports server;
  explicit Upload button with visible status (202). Never print keys.

## Proven workflow (owner-approved model, 2026-12-28)

1. **Start once on real Wi-Fi** (home or car hotspot infrastructure
   Wi-Fi): wireless debugging ON → ADB discover/connect → plain launch →
   binder RUNNING. Pairing key + settings grant persist across wireless
   OFF/ON, reboot, app update. Re-pair only after clear-data/uninstall
   or auth rejection. New Wi-Fi does not need re-pairing.
2. **Alive shell needs no Wi-Fi.** Wireless stays ON; driving away,
   Wi-Fi disconnect/reconnect do not kill it. Preview/car check shell
   first: shell ON → proceed, no Wi-Fi prerequisite, no wireless toggle.
3. **Bank Stop** (for ABA Mobile): persisted bank intent set BEFORE
   wireless OFF write → wireless debugging OFF → shell stops →
   ABA-safe. Auto-restart/Preview/car must NEVER flip wireless ON
   while bank intent is set (203; before that, binder-death handler
   re-enabled wireless ~5s after Bank ON, breaking ABA-safe).
   ABA detects wireless (and USB) debugging ON, not the shell itself
   (owner test 2026-12-25: USB+wireless OFF + shell on = ABA works).
4. **Resume**: explicit tap only. Wireless ON FIRST + verify
   `adb_wifi_enabled=1` (207; 206 manual result below) → wait for
   real Wi-Fi if none (cancellable, branch logged) → bounded
   probe `id` → start → verify RUNNING → bounded retries, visible
   step/elapsed, overall deadline, Bank Stop cancels incl. the
   Wi-Fi wait and writes wireless OFF (207).
   Mini-apps relaunch fresh (new virtual display); old display is gone.
5. **Restart needs suitable Wi-Fi once.** Home Wi-Fi is the known
   route. Car hotspot: see diagnosis below. No Wi-Fi + dead shell =
   degraded connect (picture/sound fallback), honest message, no
   endless retry.

## Proven dead / do-not-retry routes

- **Shell survival with wireless OFF: disproven.** Build 202 survival
  test, all variants FAIL: plain=no-binder, setsid-sleep=died,
  nohup-sleep=died, setsid-protect=died. Wireless OFF/adbd stop kills
  the plain-launched shell child. Do not claim survival; do not
  reintroduce wrappers as a fix without new device evidence.
- **tcpip pin-arm: kills binder.** 193 log: binder received → pin
  arming → adbd restart → binder died → 50s timeout. Removed 194,
  stale pin cleared, never used. Fixed port 5555 via setprop blocked
  by Samsung and killed shell (159). Pin-before-launch breaks the
  wireless session (190). Only revisit with explicit owner security
  approval + proof on a dead/idle shell first.
- **setsid/nohup detached launch: silent death.** 197/198 setsid
  launches added zero fresh lines to launch log — process never
  reached main; pid echo is false proof. Plain launch is primary
  (199). Proof = fresh `ShellServiceMain start` line in truncated
  launch log or binder, never pid alone. Stale launch-log lines once
  masqueraded as fresh evidence — always truncate+timestamp per launch.
- **Own hotspot / car P2P cannot start shell.** Android does not
  advertise wireless debugging over phone local-only hotspot (158)
  or ICCOA CarLink Wi-Fi Direct P2P (164, PORT_NOT_FOUND). Hotspot
  start removed 166 (also triggered system warning). Car P2P is for
  CarLink picture/sound/touch, not ADB discovery.
- **Native detached starter (Shizuku-style fork/setsid/cgroup):**
  proposed for 200, builder refused, no code changed. Do not route
  around a refusal; needs a different owner-approved approach.
  Shizuku differs: native starter, provider-only+permission,
  whitelist, observer re-delivery vs our one-shot plain launch.
- **Loopback exec read-to-EOF (187)** broke restart (stream-closed);
  **pin-before-shell (190)**, **restore-only part (191)**,
  **whole-shell restore to 178 (192)** all still failed owner phone
  until pin-arm itself was proven the killer (193→194).

## Failure families (check all, not one)

- Stale ADB connection trusted across wireless OFF/ON (205 Resume:
  `adb already connected` from pre-Bank session, probe hung ~4 min).
  Reset ADB manager on Bank Stop and Resume/Start attempt (206);
  never trust `isConnected` across a wireless toggle.
- Unbounded probe/retry with no deadline/cancel (205). Probe bounded
  ~25s, Start/Resume overall ~90s, visible elapsed/countdown,
  Bank Stop enabled as cancel while busy (206). Duration must be
  clear to owner: normally seconds; failing = bounded then honest stop.
- One `adbLock` serializing probe+launch+proof: proof-tail queued
  behind stuck exec (12s timeout, tail=null), fallback suppressed by
  `isExecRunning()` (205). Proof/dump must not queue (206
  `execSyncNoQueue`); fallback/retry not suppressed by stuck exec;
  lock acquisition bounded (`lockAdb` tryLock 8s + reset).
- Fresh rediscovery on failure (205): failure resets manager, next
  attempt fresh mDNS+TLS; stream output before close kept. 204
  retries reused dead connection: Stream closed x3, PORT_NOT_FOUND
  with Wi-Fi/wireless/pairing all OK.
- Healthy shell protection: never pkill/disconnect/reset while binder
  ping alive; stale/duplicate binder death must not clear healthy
  binder (197 identity check); receiver permanent (197); explicit
  component broadcast bypassed dynamic receiver → `setPackage` (196);
  provider direct-pull kept (198).
- Status truth: derive from live binder ping, not cached flags
  (192/193 contradictions). Dashboard shows Shell/Wireless/Wi-Fi/Bank.
- Wi-Fi classification: switch on ≠ connected ≠ validated ≠ P2P ≠
  own hotspot. `wifiDetail` logs all. Connected wlan WINS over
  P2P/hotspot presence (207): wlan+P2P both up classified
  P2P_ACTIVE in 206, hiding the connected wlan from Resume. Unvalidated car-hotspot Wi-Fi
  (`internetValidated=false`) can still carry ADB (below) — do not
  fast-fail on validation alone; fail on discovery result.
- Log evidence loss: shell log capped 30 evicted probe errors (205).
  Timestamp every line, cap 120 (206). Diagnostics must contain the
  deciding values; silent timeout = defect.
- Upload diagnostics: explicit button + status uploading→uploaded/
  failed-queued (202); queued report may arrive late (205). Verify
  on reports server; seen-count bookkeeping outside repo.
- Fresh install/clear-data: no grant/pairing + wireless OFF is a
  dead end needing Developer options + pair once on Wi-Fi. Surface
  plainly with in-app steps. Android 17 may auto-disable wireless
  debugging on untrusted networks; "Always allow on this network"
  trust popup appears when toggling wireless ON on that network.

## Car-hotspot diagnosis (build 205 evidence, 206 tool)

Owner car hotspot has no internet; phone connects but uses mobile
for internet. Trusting the network (Always allow) did NOT fix 205
Resume. Fresh log 2026-12-28 18:50 PNH proved: probe succeeded —
fresh rediscovery retry 2, `id` returned `uid=2000(shell)` on
192.168.43.124, `internetValidated=false`, wireless ON, key present.
So ADB discovery/connect CAN work on car hotspot; not purely
local-access blocked. Failure moved later: plain launch sent,
proof-tail exec timeout 12s, fallback/dump exec timeout 30s, no
binder in 50s, repeated on dashboard Start.

206 `Diagnose car hotspot` button (Advanced Shell dashboard):
gateway ping (local reachability), mDNS search
`_adb-tls-connect._tcp` ~12s (discovery/advertise), bounded `id`
probe, plain verdict separating: local blocked / discovery blocked /
ADB works but launch-binder stuck. There was NO such button in 205 —
never tell owner to tap a proposed feature before it ships.

## Performance / battery analysis (doc-only, 2026-12-28; no code change)

Evidence level: code inspection only. No mA/%-per-hour number below is
measured on the owner's phone — treat rankings as hypotheses and
measure before optimising (plan at end). Do not trade shell/mini-app
reliability (the hard-won part above) for unmeasured savings.

### Shell keep-alive power (idle, no mini-app, no car session)

- **Idle shell process itself: near-zero.** `ShellServiceMain` ends in
  `Looper.loop()` (blocked waiting for binder calls); there is no
  poll loop, timer, or wake lock in the idle shell. Cost is RAM for
  one app_process + binder registration, not CPU. Keeping the shell
  RUNNING all day is not, by itself, a battery problem.
- **Wireless debugging ON (required while shell must stay alive):**
  adbd listens + mDNS advertises on Wi-Fi. Expected small (radio is
  already associated; occasional multicast), but it also means the
  phone cannot use the deepest Wi-Fi power-save states as freely,
  and Android 17 trusted-network handling may wake adbd on network
  changes. Unmeasured; likely minor vs screen/radio baseline.
  Bank Stop (wireless OFF) removes this and the shell together.
- **What actually holds the CPU awake is wake locks, not the shell:**
  `AionLink:miniapp` PARTIAL_WAKE_LOCK (mini-app, below) and
  `AionLink:car-mode` (car session) prevent suspend. A partial wake
  lock with the screen off is the classic silent drain: CPU never
  sleeps even if nothing renders. Any "shell drains battery" report
  should first check which wake lock was held and for how long
  (`dumpsys power`), not the shell process.
- Auto-restart/backoff, probe, diagnose, survival test: bounded,
  user/auto triggered, seconds — negligible unless a restart loop
  regresses (197 guard: max 3, 5/15/30s backoff, bank-intent guard).
  A restart loop would show in shell log timestamps (206).

### Mini-app performance / battery (car session)

Ranked expected cost, biggest first:

1. **Car video encode + Wi-Fi Direct transport.** 1920x960p30
   hardware encode (relay bitrate, ~3.9 Mbps class; external
   headunit higher) + continuous P2P radio. This dwarfs shell and
   keep-alive thread costs. Existing mitigations: relay bitrate
   for car mode, thermal step-down (MODERATE 70% bitrate, SEVERE
   50% + half frames unless keep-full-fps). Static dashboard frames
   still encode/transport at stream rate — frame-repeat/static
   detection is the biggest theoretical saving, and the riskiest
   (latency, car decoder quirks); measure first.
2. **The mini-app itself rendering on the virtual display.**
   1920x960 surface; Maps navigation (GPS + tiles + 3D render) or
   video apps cost like running them on-screen, minus panel power.
   Phone screen OFF saves the panel, not the app/GPU/network.
3. **Parked/hidden mini-app keeps rendering.** `close()` parks the
   view (alpha 0, 1x1 off-screen) for instant return but does NOT
   pause the virtual display or the app: a parked Maps/video app
   can keep rendering/GPS/network at full rate behind the
   dashboard. Instant return vs battery is an owner trade-off;
   options if measured bad: park timeout then release display,
   or surface swap to a tiny size while parked (recreate churn +
   the 103 crush/black-box history make this delicate).
4. **Partial wake lock `AionLink:miniapp`, 4h timeout**, acquired
   only for car-connected mini-apps (`keepAlive=true`; Preview
   never), released on display release/disconnect. Necessary for
   screen-off rendering, but: (a) it blocks suspend for the whole
   session even if the app is idle/parked; (b) after 4h it expires
   silently while the display lives, and reuse (`startKeepAwake`
   with non-null expired lock) does not re-acquire — long-drive
   screen-off failure candidate, log before fixing.
5. **Keep-awake poll thread: negligible CPU, real wakefulness.**
   1s poll screen-off / 4s screen-on, two binder reads per tick —
   trivial arithmetic, but it runs inside the wake lock, so its
   cost is "CPU awake", already counted in (4). Slowing the poll
   saves ~nothing while the lock is held; do not micro-opt here.
6. **Touch injection: latency, not battery.** One new Thread +
   binder call per MotionEvent (drag = up to display refresh
   rate). Thread churn/GC can add touch latency/jank on the app
   process; a single-thread executor queue would be smoother.
   Battery impact expected negligible vs (1)-(3).
7. **Audio loopback writer thread** (shell sound): continuous PCM
   read/write while playing; small vs encode/radio, zero when
   stopped. Silence still streams PCM — silence-gating is a
   possible micro-saving, A/V-sync risk, measure first.
8. **One display only** (`miniDisplay` singleton, reuse same
   pkg+size): opening a second mini-app releases the first.
   Bounds GPU/memory cost to one app; the cost is relaunch time
   on switch, not battery. Display-id churn was fixed by reuse
   (145); recreating displays is the expensive path, avoid.

### Measurement plan (before any optimisation build)

Same route/duration, screen off, unplugged (charging hides drain
and adds heat), one variable at a time: (a) shell RUNNING idle,
wireless ON, no car; (b) Bank Stop wireless OFF baseline;
(c) car session dashboard only; (d) + Maps mini-app navigating;
(e) + Maps parked behind dashboard; (f) video mini-app.
Record: battery %/h, `dumpsys batterystats` wake-lock + CPU time
per uid (app vs shell 2000 vs Maps), `dumpsys power` wake locks,
thermal status log, shell log. (a) vs (b) prices shell+wireless
keep-alive; (d) vs (e) prices parked rendering; (c) prices
encode+transport. Only then pick a fix, one change, owner A/B.

## Tests / delivery checklist

- Unit: source-guard tests per build in
  `android/app/src/test/kotlin/org/aionlink/open/Shell*Test.kt`
  (e.g. `ShellResume206Test`). Add one per fix; update stale-string
  guards when wording changes (205 first run failed exactly that).
- Emulator: `EmulatorScreenshotTest` via GitHub Actions
  `emulator-screenshots.yml`, landscape+portrait, inspect PNGs,
  whole app not only changed screen. Blind spots: Samsung
  wireless/pairing/binder/ABA/Bank/Resume/car hotspot, real
  mini-apps, sound, car P2P/UIBC, virtual display.
- Build: GitHub Actions `build-apk.yml` on branch
  `feature/android-auto-theme` (PR #3; main/Latest stays 178 until
  owner phone/car proof + merge decision; Night Map default,
  Android Auto opt-in saved). Local builds effectively dead.
- Release: `release-apk.yml` dispatch run_id/tag/title, notes from
  CHANGELOG, mark pre-release, verify Latest still 178, exact APK
  asset filename + link opens (188 link 404 lesson; 190 asset name
  differed). Tag points at main; APK comes from branch run.
- CI watching: live log/summary pages freeze — reload job page
  directly if stuck >6 min, before telling owner it is still building.
- Push: `/opt/hatch/bin/github push-files --owner bunthoeurndim
  --repo aionlink-open-x --branch feature/android-auto-theme`,
  NUL-separated paths with trailing NUL; approval card cannot be
  bypassed by a standing grant — batch to need few cards.
- Handover: pass/fail/not-proven per checklist line, exact test
  steps + tap path, healthy signs (RUNNING, wireless ON, Preview
  shell-on), what only phone/car can prove. Owner test verdict
  overrides emulator/CI every time.

## 206 manual result (owner, 2026-12-28 evening)

206 Resume could sit in the Wi-Fi wait with wireless still OFF:
wlan (car hotspot) + car P2P both present classified
P2P_ACTIVE, so Resume waited for Wi-Fi it already had and
never reached the wireless-ON step; turning wireless ON
manually first was the workaround path. 207 makes that order
automatic (wireless ON + verify first, wlan+P2P = CONNECTED,
cancellable wait, branch logged every Resume/wait decision).
Phone proof of 207 Resume still pending — do not claim fixed
from emulator/CI.

## Open items after 207 (do not silently drop)

- Owner proof: home Start/Bank/Resume, car-hotspot Resume +
  Diagnose verdict, Cancel/Bank while busy incl. Wi-Fi wait,
  Upload diagnostics.
- Android Auto phone/car proof behind shell (Google/OSM panel,
  tap-focus/drag, rail, media/ReVanced, notifications Clear-local).
- Merge PR #3 only after owner confirms; then default-theme choice.
- A/V sync, Mirror UnionShare, blue overlay/touch first-entry,
  screen-off mini-app wake, music-pill layout — see memory/topic
  files; Preview passing never proves car mode.

## 208 log + 209 reactive/Stop/thermal (2026-12-28 night)

208 report 22:09 PNH: Bank Stop worked (wireless OFF at end),
screen stale — Before connecting setup list did not include
bank/wireless/shell in its remember keys, Turn on called
onCarConnected which silently refuses under bank intent,
duplicate status copies disagreed, cancel re-enabled Resume
while startInner proof/fallback kept running, flows overlapped
and ran past 90s, no clear Stop button. Shell launch pids
echoed, no start line, ps empty, binder timeout.

209: one flow state (beginFlow single-flight, flowBusy/
flowCancelling/elapsed/deadline) read on a 1s tick by Before
connecting, dashboard, Phone status, Bank button; duplicate
wireless rows merged, Turn on = explicit Resume, visible tap
status; clear Stop button; hard 90s watchdog + deadline checks
in wait/probe/attempt/startInner proof/fallback (1s cancel
checks), cancel settles (starting ends) before Resume;
launch exit code captured to aionlink-shell.exit, proof/dump
include ps+exit+log, one plain + one fallback, no duplicates.

Thermal (owner: phone hot minutes into car mini-app): audit —
encode already thermal-steps bitrate (MODERATE 70%, SEVERE
50% + half frames unless owner override), parked mini-app
already 1x1 off-screen, keep-awake poll 4s/1s, dashboard
blur layers static, media/speed polls 1s. Low-risk 209 only:
apply current thermal status at car start (listener waited
for change), mini-app wake lock re-acquire after 4h expiry,
thermalStatus/battery/temp/flow counters in diagnostics.
No fps/res/bitrate quality change without evidence; next
step is A/B batterystats with these counters in the log.

209 compile fix: closing brace inside a // comment
(ShellService resume wait) cascaded private-local/annotation/
recursive errors; watchThermal() between if/else branches
(CarModeDisplay). Both fixed, syntax-checked all sources.

209 launch root fix: hold ADB stream open ~15s after launch
(sleep in same shell session, fresh+fallback commands) until
binder/proof, so closing the stream cannot kill the shell
child before binder repeats finish; never reset/disconnect
ADB while launchSent (explicit Stop/Bank clears it first);
one launch only — fallback only on pid-dead proof at ~17s
(exit file or launched pid absent from ps), pid parsed from
echo and logged; ShellServiceMain logs start+pid BEFORE
Looper, catches Throwable, writes exit file + stderr stack.

210 (209 log root cause): shell died every ~20s exactly when
sleep-15 hold ended and stream closed; auto-restart counter
reset on every binder = infinite loop; second Resume proof
exec lock-busy reset killed launch (pid=0). Fix: launch stream
holds CONTINUOUSLY, heartbeat echo every 10s in launch session,
never expires while wireless ON (Bank/wireless OFF still kills
shell — alive forever means wireless ON, not survival OFF).
ShellSpike.execHold: lock only connect+open, release, read
lines live (pid parsed, heartbeat timestamp), stopHold closes
stream (Bank/Stop/failure/fallback). resetManager + lockAdb
never reset while launchSent/holdActive/running, incl. first.
Binder spam: duplicates counted, logged once; ShellServiceMain
stops repeat once provider ok. Restart cap: attempts reset
only after >120s alive, cap 3, backoff 5/15/30s, totalRestarts.
Blocker: READY if running, STARTING if starting/flowBusy, else
classify — no stale BINDER_TIMEOUT/STARTING.
Performance monitor PerfMonitor.kt: GREEN/YELLOW/RED, shell
alive/restarts/hold age, mini-app/car fps+bitrate+encode ms
(CarModeDisplay drain), relay frame drops, CPU /proc/self,
PSS memory, temp/thermal/battery, drain/10min, 10s history
ring in diagnostics + Advanced card. Read-only.


## 211 detach
210 log: Wi-Fi disconnect closed hold, shell died 8m54s. 211: plain launch reaches main, ShellServiceMain daemonize arg forks, setsid, forks again, stdio to launch log, protectSelf. Stream closes 2s. Fallback hold only if daemon no binder. Survival test variants + svc wifi disable/enable via binder execShell. Proof: Start, Wi-Fi off 2min, Preview/mini-app, Upload diagnostics detach211 lines.

## 211 emulator keep-alive test cases
EmulatorScreenshotTest.shellKeepAlive211 (fake binder + classifyWifi transitions): 1 Start Wi-Fi RUNNING, 2 Wi-Fi OFF binder alive Preview reuse + execShell no ADB, 3 Wi-Fi ON same shell reused, 4 Wi-Fi change P2P/hotspot alive, 5 Bank Stop intent/degraded, 6 Resume twice reuse, 7 Stop during Start settles deadline <=90s, 8 app reopen binder reused, 9 diagnostics/dashboard/perf proof lines. Emulator proves logic/state only; Samsung Wi-Fi-off daemon survival = phone proof (Start, Wi-Fi off 2min, Preview, Upload diagnostics).
