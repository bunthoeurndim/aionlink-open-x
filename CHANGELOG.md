## 0.42.0.247-research — 2027-01-02

- Screen-off car image off until unlock (owner Build 246: screen off = image off, waking screen locked does not help, unlock does; audio untested; diagnostics __4). Evidence: __4 is Build 246 pure DeX car (display 224, avSync246 videoDelayMs=900, AAC_SHIZUKU_ALL), touches only while panel interactive (21:22 unlocked, 21:35 locked=true physicalInteractive=true, virtualState=2), imageWatchdog246 no-access-unit stalls throughout (3-33s), and NO keep246/decors245/caption245/dexHome245 lines exported at all. Root causes (proven code): keep proof lived in single-slot lastErr overwritten by caption245 every 4s and never exported, MiniAppLog held only 40 lines so touches evicted create/decors/caption proof; SCREEN_OFF receiver was decors-only (243) so nothing reset the DeX group timer at lock; poke-woke/power latches were session-permanent and power latch could false-set when the owner woke the panel during decors/refocus, killing recovery until unlock. 247: forced display-scoped userActivity poke at SCREEN_OFF instant (latch-gated, no dim lock/wake key), poke latch expires with a userActivity-only retry every 60s panel-off (power request stays latched; latch clears if retry recovers with panel off), power latch only when the power request actually ran, keep247 ring of last 16 keep/screen events exported via serviceInfo + host247 diagnostics probe, caption watchdog notes only when it acts, MiniAppLog 40->160 lines, imageWatchdog246 logs panelInteractive247/keyguardLocked247. 245 caption/locked-taskbar/Home, 246 video delay, Standard separation, wheel, split, media-stop, size, non-Samsung guard, Lite/Mirror unchanged. Handshake requires 247 shell. CI/emulator/Samsung/car proof pending; owner test screen off 5+ min image/touch/taskbar alive panel off, wake locked still alive, diagnostics keep247/host247/imageWatchdog246 prove stage.

## 0.42.0.246-research — 2027-01-02

- A/V sync via sender-side video delay (owner: audio still delayed ~1s; diagnostics __3 is Build 244 car, AAC_SHIZUKU_ALL, avOffsetMs=-1650, wfd_audio_latency=476, AAC frames flowing, Standard session after a pure-DeX session). Root cause: audio PTS already 1.65s in the past yet sound still ~1s late, so the receiver clamps/ignores past audio PTS and plays on arrival plus its own buffer -- a stronger negative offset cannot help. 246 holds each car video access unit 900ms in a bounded FIFO (VideoDelay246, 16MB flush-to-catch-up, close drops held frames) before the streamer, PTS shifted +900ms so released frames carry arrival-time PTS/PCR; audio flows immediately, offset unchanged -1650ms. Car Dashboard/DeX with AAC only; Lite (external headunit) and Mirror untouched. Log: avSync246 videoDelayMs=900. Trade-off: car picture/touch feedback lags ~0.9s; if sync is fixed but lag is too much, next step is a toggle or media-only delay. Also screen-off car image gone after a while (owner, same session; diagnostics __3 itself captured no screen-off transition -- touches 18:51 virtualState=2 physicalInteractive=true unlocked, perf videoFps ~29.9 to export, no keep lines exported): 243 removed the routine panel-off userActivity poke together with the 241 dim lock that kept the panel on, so nothing reset the public DeX display-group inactivity timer and the group dozed after a while, and the single panel-woke latch then blocked userActivity recovery too. 246 restores display-scoped userActivity panel-off only (5s DeX/10s Standard, no dim/bright lock) with its own poke-woke-panel latch (panel interactive within 1.5s of a poke stops pokes for the session), doze recovery userActivity gated by that latch only (requestDisplayPower keeps its latch), keep246 panel=off/virtualState/latches proof every 15s panel-off plus in serviceInfo, and an encoder imageWatchdog246 (no access unit >3s despite repeat-previous-frame = producer stall; log + keyframe request, Dashboard/DeX only, Lite untouched). Panel must stay off; if pokes wake it the latch logs keep246 poke-woke-panel. Handshake requires 246 shell. CI/emulator/Samsung/car proof pending.

## 0.42.0.245-research — 2027-01-02

- DeX caption/title bar restored to proven Build 241 behaviour (owner: previous version had it; 2027-01-02 13:57 car photo Build 241 pure DeX YT Music window WITH caption bar minimize/pop-out/fullscreen/close, log __32 display 195 decors=no-api; 243 __1 and 244 __2/Preview screenshot caption absent). Regression introduced in 243: DeX API37 flags gained SHOULD_SHOW_SYSTEM_DECORATIONS 512 alongside ALLOWS_CONTENT_MODE_SWITCH 131072 -- content-mode-switch/desktop is ignored with the decors flag, so OneUI gave taskbar-from-decors but no desktop caption. 245 restores exact 233-241 DeX flags (131072, no 512 on API37; 512 pre-37 only), runtime decors245 route + caption watchdog retained for locked taskbar/task-mode proof. Also: (owner Build 244 Preview screenshot: pure DeX, taskbar/bottom menu visible, YouTube window centred with NO caption/title bar, move/drag still not working; diagnostics __2). Evidence: log is Build 244, pure DeX displays 211/212, decors243=no-api on BOTH creates despite taskbar visible in screenshot (creation flag 512 alone), caption244 override=1 dexOn=1, split243 windowing=freeform freeform=1 desktop=1 nonResizable=1, touch inject=true dexMoves243 up to 89, keyguard unlocked -- so decors were NEVER set by 244 IWM route and caption absence is not task-mode alone; the window is inset/rounded but captionless. Root cause (mechanism proven, exact task mode unproven without log): that app was launched from the DeX launcher/taskbar, so 244 freeform ActivityOptions in launchMiniApp never applied; AOSP caption decor requires task windowingMode=FREEFORM (5), and Samsung gives launcher tasks fullscreen/pop-up mode on this virtual display. Preview also has no keep loop (keepAlive=false), so nothing re-asserted task mode. 245: decors lookup now tries ServiceManager declared methods, WindowManagerGlobal.getWindowManagerService, and WindowManager object hierarchy/interfaces, logging decors245=route-*/stage binder=/sm-/wmglobal: so failure names its stage; caption watchdog thread while a DeX display lives (Preview + car) enumerates tasks on the display via IActivityTaskManager getTasks, forces non-home/systemui tasks with mode!=5 to freeform via setTaskWindowingMode(taskId,5,false), logs caption245 display= task= pkg= mode= bounds= forced5 per task; mode-5 (incl. user-maximized) tasks left alone; DeX mini-app launch also gets inset launch bounds. Standard separation, locked taskbar, wheel, split moves, -1650ms unchanged. Handshake requires 245 shell.  Also car DeX locked bottom menu + Home button (owner photos 18:32: locked taskbar nav cluster only, centre/status hidden, unlocked full; Gallery no caption on 244; Home does nothing): DeX drops DEVICE_DISPLAY_GROUP 32768 (ALWAYS_UNLOCKED only valid outside default/device group; Standard flags unchanged, 241 caption flags kept), decors routes now validated by shouldShow+insecureKeyguard readbacks with direct IWindowManager binder-transaction fallback (route-binder-transact), taskbarHide245 setting readbacks logged, mouse sequence corrected DOWN-PRESS-MOVE-RELEASE-UP, and DeX Home nav-zone tap intercepted in shell to moveTaskToFront the launcher task (explicit HOME component / generic intent fallback, dexHome245 logged). Risk: 32768 drop unproven on Samsung (display persistence/caption watch), secure-keyguard SystemUI may still gate taskbar centre despite readbacks true. CI/emulator/Samsung/car proof pending; owner test Preview DeX open YouTube/Maps from taskbar, caption bar appears within ~4s, drag/min/max/split, export diagnostics (caption245 lines prove task mode stage).

## 0.42.0.244-research — 2027-01-02

- Standard mini-app completely separated from DeX (owner car photo + diagnostics: Standard rail + Maps mini-app with full DeX taskbar at mini bottom; log is Build 241, display 204, dex=false, presentation237=standard windowing1=ok, decors=standard-off237). Root cause: Standard display was still created with SHOULD_SHOW_SYSTEM_DECORATIONS (512, added 230 for Gboard; pre-230 Standard had none), so One UI spawned status/taskbar at creation, and deleting DeX globals after creation cannot unspawn it; restore also only forced dex_on/force_desktop off, leaving enable_freeform_support/enable_non_resizable_multi_window/taskbar_* restored to a saved "1". 244: Standard flags carry no 512 (private/NEVER_BLANK retained, DeX branch unchanged 512+131072), decors explicitly set OFF via IWindowManager before launch and in keyboard prepare (decors244=iwm-off shouldShow=false readback), Standard deletes every DeX/desktop global enableDex233 writes with settings readbacks logged (presentation244=standard ... dexOn=/desktop=/freeform=/taskbar=), non-Samsung still no settings/windowing writes. Trade-off: Standard Gboard may not show without decors (never proven working, mInputShown=false); pure DeX keeps decors/taskbar/split/wheel exactly as 243. Also DeX caption/title bar (owner: DeX app window has no title bar, can't move/minimize/maximize; diagnostics __1 is Build 243 pure DeX displays 207-209, split243 windowing=freeform freeform=1 desktop=1 nonResizable=1, but decors243=no-api on every create/re-assert): 243 IWindowManager lookup silently fell through (getService/declaredMethods only), so decors were never set, and override_desktop_mode_features was never enabled; caption decor needs decors + desktop active + freeform/resizeable task. 244: IWM lookup tries getService/checkService and interface+public+declared methods with stage logged, enableDex sets override_desktop_mode_features=1 (deleted again in Standard separation), DeX mini-app launch requests freeform windowing mode 5, caption244 override=/dexOn= readbacks logged. Also locked-screen DeX bottom menu/taskbar still hidden (owner; __32 locked=true decors=no-api, __1 unlocked also no-api, so decors were never set in either state): setSystemDecors now also calls IWindowManager setShouldShowWithInsecureKeyguard (DeX true / Standard false, insecureKeyguard244= readback; the CAN_SHOW_WITH_INSECURE_KEYGUARD virtual flag is private-only and mutually exclusive with PUBLIC DeX), screen off/on/user-present re-asserts repeat at +0.8s/+3.3s against keyguard/SystemUI teardown race, wake/keep-loop re-asserts are forced not throttled, and flags244=/group244= are logged (ALWAYS_UNLOCKED only valid outside default display group). Handshake requires 244 shell. CI/emulator/Samsung/car proof pending.

## 0.42.0.243-research — 2027-01-02

- DeX taskbar hidden screen-off + panel kept on (owner 241 car test, diagnostics __32 + car photo: wheel key works in DeX, NEXT dispatched ok=true route=mediaSession; bottom DeX menu/taskbar hidden when screen off, phone screen kept on). Evidence: log is Build 241, pure DeX display 195, virtualState=2, physicalInteractive=true + keyguard locked on every touch, displayWakeLock241=disabled-session(panel-woke), dexDecors241 windowing5=ok decors=no-api. Root causes: 241 decors re-assert called hidden WindowManager methods that are filtered on Samsung API37 (decors=no-api = changed nothing), API37 DeX flags had ALLOWS_CONTENT_MODE_SWITCH without SHOULD_SHOW_SYSTEM_DECORATIONS, and 241 dim wake lock + routine userActivity at screen-off/keep-loop woke/kept the panel on (latch then disabled the lock, pokes continued). 243: decors set via IWindowManager binder directly with shouldShow/hasNavBar readbacks (decors243=iwm-set), DeX flags carry decors 512 alongside content-switch, dim wake lock removed entirely, no wake-group/userActivity at screen-off or in keep loop (decors-only re-assert), userActivity/requestDisplayPower only to recover a dozed group (state!=ON) and latched off if panel ever wakes, handshake requires 243 shell. Wheel 242 dispatch and -1650ms audio retained. Also DeX side-by-side/split (owner: desktop mode, can't make apps side-by-side): entry is taskbar/titlebar drag-to-edge, but taskbar was hidden (decors=no-api, above), 213 MOVE coalescing dropped the drag path/dwell, and 237 mouse injection sent DOWN/MOVE/UP with no BUTTON_PRESS/RELEASE that desktop windowing drag/snap keys on. 243: pure DeX posts every MOVE in order (Standard coalescing unchanged, dexMoves243 logged on UP), mouse sequence adds BUTTON_PRESS before DOWN and BUTTON_RELEASE after UP/CANCEL, enableDex readbacks logged split243 windowing/freeform/desktop/nonResizable. CI/emulator/Samsung/car proof pending; test DeX connect, screen off (panel must stay off, taskbar visible, touch works), diagnostics decors243/screenOff243/userActivity243/virtualState/physicalInteractive prove.

## 0.42.0.242-research — 2027-01-02

- Wheel key in DeX (owner: wheel key doesn't work in DeX, afraid Standard broken too; diagnostics __31). Evidence: __31 is Build 240 (header/perf 240, avOffsetMs=-650, no 241 lines -- 241 screen-off/taskbar/audio fixes were not in that log), three pure-DeX car sessions, and NO wheel frame arrived in any of them: UIBC keys=0, car keys=0, no CONTROL method 12 (custom_key_event) in the frame histogram/events, no UIBC type2 key, CONTROL decryption failures=0, touch applied=304. So handleWheelKey/dedupe/dispatch never ran. Code audit: ProjectionSession wheel path is byte-identical 234->241 and handle/dedupe/dispatch unchanged from owner-proven 229 (232 only MOVE counting, 234 only DeX audio route); Standard wheel code is not broken by 233-241. Car-side forwarding in pure DeX (or presses while AionLink not car-foreground) is the unproven cause. 242: connect log "wheel242 listening CONTROL12+UIBC" (no wheel-key line after a press = car did not forward), dispatch to the playing MediaSession directly via notification-listener enumeration (224 pattern) with pkg/state logged, pure-DeX display key injection only when no session took it (never both), AudioManager fallback kept, Lite bridge + dedupe + route log unchanged, handshake requires 242 shell. CI/emulator/car proof pending; test DeX and Standard with music playing, press next/prev/middle, wait 5s, export -- wheel-key/wheel242 lines prove which stage fails.

## 0.42.0.241-research — 2027-01-02

- DeX screen-off/taskbar + A/V sync (owner 240 car test, diagnostics __30: pure DeX display 189 on car, not Preview; panel-off touches 11:29:21-24 virtualState=4 DOZE_SUSPEND physicalInteractive=false inject=true dropped, image/touch off; panel wake 11:29:29 virtualState=2 touch works but DeX footer/taskbar+menus hidden until unlock; sound ~1s late with avOffsetMs=-650, wfd_audio_latency=476, AAC frames flowing). Root causes: public DeX display has no private NEVER_BLANK and 5s userActivity + requestDisplayPower(STATE_UNKNOWN)=false did not hold its power group; decors/taskbar were only asserted at create, so One UI/keyguard teardown at screen off/on left them hidden until unlock; audio offset had not covered the residual ~1s. 241: display-scoped dim wake lock acquired only after panel off (released panel-on/unlock/release, disabled for session if it ever wakes panel, no wake key/ACQUIRE_CAUSES_WAKEUP), stronger wake poll, DeX decors+windowing re-assert on screen off/on/user-present and throttled panel-off (no relaunch over app/Recents), keyguard state logged in touch/keep lines, audio PTS offset -650ms -> -1650ms, handshake requires 241 shell. CI/emulator/Samsung/car proof pending; diagnostics screenOff241/displayWakeLock241/dexDecors241/keyguard241/avOffsetMs=-1650 prove.

## 0.42.0.239-research — 2027-01-02

## 0.42.0.240-research — 2027-01-02

- Mini-app/DeX create regression fix (owner 239 test, diagnostics __29 + screenshots: DeX and Standard Maps both "code -17 RuntimeException: No data directory found for package android"). Root cause proven by comparing working 236: Build 237 persisted saved DeX settings via SharedPreferences API inside the shell service, whose context is the system context (package "android", no data directory), so it throws -- and restoreDex233() runs inside releaseMiniAppDisplay(), which every fresh create calls first, so every mini/DeX create threw in 1-4ms before any display existed. 236 returned early on an empty in-memory map and never touched prefs; 237/238 let the exception escape the binder call (empty reply, code -14 in 238); 239's Throwable catch named it -17 and its handshake proved the shell was fresh 239 (stale-shell hypothesis disproven). 240: saved DeX settings persist to a shell-owned file (/data/local/tmp/aionlink-dex-saved240.txt), all persistence/restore paths are try/catch Throwable and can never fail a create/release, 237 forced-off and 238 non-Samsung guard kept, handshake now requires a 240 shell (239 shell restarts once), create stage preserved on throw. CI/emulator/Samsung proof pending; diagnostics host240 shell info=240 + create raw=<id>| prove.

- Shell handshake / empty-reply self-heal (owner 238 test, diagnostics __28 + screenshots: DeX and Standard Maps both "code -14 empty reply from shell service", Standard error text clipped off both screen edges). Evidence: every create returned null in 1-6ms while prepareBankMode on the same binder worked and the shell reported RUNNING -- the create transaction never dispatched to the 238 implementation; stale shell process from an older build (shell survives app updates) is the strong hypothesis, exact binder identity unproven. 239: new appended AIDL serviceInfo239() handshake -- host logs shell version/pid/create-stage before create, restarts a stale own shell once and retries on the fresh binder (code -18 if restart fails), probes stage/lastError and retries once on an empty reply even from a fresh shell; create wrapper catches Throwable and always returns code|reason (-17) with stage tracking, never an empty reply. Error placeholder text now wraps inside the mini rect (StaticLayout) and Preview status pills cap at 90% screen width; rotation-transient portrait rects no longer churn hosts. CI/emulator/Samsung proof pending; diagnostics host239 shell info=/stale own shell/retry raw= prove.

## 0.42.0.238-research — 2027-01-02

- Non-Samsung DeX guard completed (owner question: are DeX functions disabled on non-Samsung?). Audit: toggle + DeX display-size row hidden, enabled() false even with copied pref, Preview/car Standard, mouse/forced-audio/decors only via gated pure DeX -- but 237 Standard cleanup (standard237/restoreDex233, also on display release) still deleted dex_on_external_display and force_desktop_mode_on_external_displays and wrote windowing mode 1 on any device, which could clobber a non-Samsung user's own desktop-mode setting. 238: dexSettingsAllowed238() Samsung gate inside the shell service -- enableDex233/restoreDex233/standard237 return early on non-Samsung (no settings write/delete, no windowing write; log presentation238=standard non-samsung dex-cleanup-skipped), and createMiniAppDisplay forces dex=false on non-Samsung even if a caller passes true. Samsung Standard restore and DeX behaviour unchanged. CI/emulator proof pending.

- DeX Preview stuck / Standard -13 fix (owner 237 test, diagnostics __27 + screenshots: Preview stuck on "Opening Samsung DeX...", left and re-entered, then Standard Maps/YT Music all failed code -13 with empty reason and hardcoded "Maps" name). Root causes: pure-DeX Preview opened while own shell was still starting and MiniAppHost fell through to a Shizuku bind that silently never connects (nothing retried when shell arrived 2s later); shell-service execShell had no timeout and read stdout before stderr, so one hung settings/wm/dumpsys blocked the create binder call forever with no watchdog/error; leaving Preview released/raced the still-blocked create (create/release unsynchronized), and the next Standard creates failed with an empty-reason -13 that diagnostics could not explain. 238: host waits up to 20s for own shell (code -16 if not ready), 25s create watchdog (code -15, late reply logged + display released), empty shell reply is code -14, raw reply + elapsed always logged (host238 create begin/end), error names the real app; execShell bounded 4s with merged stream/capped reader/kill; create/release serialized on miniLock238; create path skips dumpsys input_method diagnostic (toolbar Keyboard keeps it); host close releases async off the UI thread and clears stale perf miniAppPkg. Non-Samsung guard above kept. CI/emulator/Samsung proof pending; diagnostics host238/preview238/execShell238 timeout prove.

## 0.42.0.237-research — 2027-01-02

- Display size / DeX Preview fixes (owner 236 Preview test + diagnostics __26 + screenshot: size and DeX size did nothing in Preview, DeX Back/Recents buttons dead, Recents/desktop stayed over chosen app, Standard mini-app still showed DeX taskbar). Root causes: size was next-connect only and running Preview host/dashboard never recreated, and One UI can ignore virtual-display dpi; DeX taskbar is mouse UI but injection was finger-touch; DeX settings restore was in-memory only, so dex_on_external_display leaked across shell restarts into Standard. 237: size applies in Preview on return (pure DeX host recreated, Standard dashboard scaled + mini-apps reopen), density forced per-display via wm density with readback log (density237), pure DeX injects mouse + primary button (Standard stays finger), key events carry keyboard source, Standard restores pre-DeX (persisted DeX settings restore, forced off if leaked, fullscreen windowing mode 1, no decors at create). CI/emulator/Samsung proof pending; diagnostics preview237/density237/presentation237=standard/dex237 prove.

## 0.42.0.236-research — 2027-01-01

- Preview pure DeX standalone (owner 234 Preview test: Standard Preview still showed DeX inside dashboard, no DeX standalone). Root cause: 234 pure DeX was car-only; AppsPreviewActivity always built Standard dashboard/rail and embedded mini-apps, so toggle ON had no Preview effect and leftover DeX desktop/settings could appear in mini rect. 236: toggle ON (Samsung only) Preview opens pure full-screen DeX surface only — no dashboard WebView, rail, AssistiveTouch or embedded mini-apps; touch injected via shell host queue scaled to 1920x960, Android Back injects BACK into DeX, double-Back exits Preview. Toggle OFF Preview is Standard dashboard exactly as before, embedded mini-apps always dex=false, and Standard creation restores any saved DeX settings first. DeX settings now apply for pure Preview too and restore on release. CI/emulator/Samsung proof pending; diagnostics preview236 pure-dex / presentation236=standard prove.

## 0.42.0.235-research — 2027-01-01

- Display size Small/Normal/Zoomed (owner: car screen is wide, dynamic rule DeX Small, Standard Normal, override saved per mode). Density only (Small 180dpi = 0.75x, more content; Normal 240dpi proven default; Zoomed 300dpi = 1.25x, bigger text/touch targets); pixel size and touch mapping unchanged. Two selectors on the main screen (Standard always, Samsung DeX Samsung-only), each mode remembers its own size, changes apply next connection / next mini-app open. Applies to Standard dashboard + embedded/Preview mini-apps and pure DeX display. Shell reuse identity now includes dpi, so a size change recreates the mini/DeX display instead of reusing the old density. Diagnostics displaySize235 lines prove. CI/emulator/car proof pending.

## 0.42.0.234-research — 2027-01-01

- Pure Samsung DeX screen (owner 233 test: DeX inside Dashboard mini rect went off-screen switching Home/mini-app, multitask/Recents stuck; owner direction: DeX toggle ON = separate pure DeX screen, OFF = Standard as before). Root cause: 233 created the DeX desktop on the embedded mini-app surface (sub-rect right of rail), so dashboard Home/mini switching resized/recreated/hid that surface, and create/reuse/watchdog relaunched the mini app over DeX Recents. 234: toggle ON (Samsung only) = CarModeDisplay creates NO dashboard Presentation/WebView/rail/AssistiveTouch; one DeX display directly on the encoder surface at full car frame, DeX home launched once, reuse/watchdog/keyboard never relaunch over Recents, car touch injected 1:1 full-frame via shell host queue, car Back key injects BACK into DeX, exit by disconnect or toggle off + reconnect. Toggle OFF = Standard dashboard/mini-apps exactly as before; embedded mini-apps (Dashboard/Preview) never enable DeX. Lite/Mirror unchanged. CI/emulator/car proof pending; diagnostics dex234 pure DeX / path=dex-home234 / reuse+dex234-no-relaunch prove. Audio/touch/screen-off parity: pure DeX forces shell ALL audio route when shell ready (arbitrary DeX drawer apps would miss APPS-mode chosen list; same media/game/unknown/guidance/sonification/voice usages as Standard, late-shell switch included); touch uses same host queue + injectTouchResult screen-off preflight as Standard mini-apps, wake refocus skips sentinel relaunch (OWN_FOCUS, never yank out of app/Recents); public DeX group poked every 5s panel-off (no private NEVER_BLANK) + SCREEN_OFF poke, panel stays off.

## 0.42.0.233-research — 2027-01-01

- Samsung DeX in Dashboard + screen-off mini touch + panel always-on (owner 232 test: touch still dead screen-off, phone screen stayed on for the image, Samsung DeX appeared in mini-app then disappeared). Root causes: 230 private display + STEAL_TOP_FOCUS_DISABLED let DeX appear but not persist and stopped mini display taking top focus after lock; SCREEN_BRIGHT display wake lock + userActivity poke every 10s always kept Samsung panel on, then panel-woke latch disabled all recovery. 233: Samsung-only DeX presentation toggle (default OFF = Standard private mini-app; ON = DeX beta), mini display uses public desktop/DeX flag set only when toggle on (API 37 ALLOWS_CONTENT_MODE_SWITCH, system manages decors/launcher; older OWN_CONTENT_ONLY+system decorations; TRUSTED/OWN_DISPLAY_GROUP/ALWAYS_UNLOCKED/OWN_FOCUS/DEVICE_DISPLAY_GROUP, no steal-focus-disabled); Dashboard car session with toggle on enables DeX (freeform windowing mode 5, system decors readback, desktop/freeform globals + dex_on_external_display + taskbar recents, previous values saved and restored on release; Preview per-display only). Panel: bright lock and group wake-up removed, userActivity poke only while panel off (SCREEN_OFF receiver pokes at lock), CPU partial lock only. Touch: screen-off DOWN preflight refocus after 2s (was 20s), latch gates power request only never refocus. Trade-off only in DeX mode: public display loses private NEVER_BLANK; Standard keeps it. Screen-off survival relies on own display group + always-unlocked + panel-off pokes. CI/emulator/car proof pending; diagnostics dex233/screenOff233/touch lines prove.

## 0.42.0.232-research — 2027-01-01

- Swipe lag (owner video, vertical paging follows finger late, weak snap): MOVE injection is now ASYNC instead of WAIT_FOR_RESULT -- waiting blocked the single ordered touch queue per MOVE, coalescing dropped most swipe samples. DOWN/UP keep WAIT for refusal/recovery. Hidden-API reflection (setDisplayId/getDisplayId/injectInputEvent) cached instead of getMethod() per MOVE; touch thread raised to URGENT_DISPLAY priority; UIBC MOVE events no longer do 2-3 Compose StateFlow copies on the main thread per event (counters flush on DOWN/UP). Remaining floor: 30fps car video + encode/decode latency. CI/emulator/car proof pending.

## 0.42.0.231-research — 2027-01-01

- Full map button fix: native Full-map/Split pill sits inside the mini-app rect, but car touch DOWN there latched to the mini-app (only AssistiveTouch was excluded), so the pill click never fired. DOWN inside pill bounds now goes to root dispatch; click logged (aaMapButton231).
- A/V sync: mini-app sound reported 0.5-1 s late vs picture. Audio PTS offset -150 ms (build 108, capture age only) -> -650 ms total, adding the receiver's ~476 ms audio buffer (wfd_audio_latency, previously uncompensated); low end of reported error to avoid sound going early. Diagnostics show avOffsetMs=-650. Car proof pending: if still late next -900 ms, if early -450 ms.
- Google Maps AI route black screen (Home + GNav): asking Gemini/Assistant can leave mini display with no resumed activity. Watchdog every 5s checks display topResumedActivity; relaunch+refocus mini app only when none, other top activity logged and left alone (watchdog231). Note 230 private never-blank display may already fix doze-black; watchdog covers task-moved black. CI/emulator/car proof pending.

## 0.42.0.230-research — 2027-01-01

- Screen-off mini-app smooth: mini virtual display is now PRIVATE (no public flag) so AOSP grants FLAG_NEVER_BLANK; before, public display blanked/dozed at first lock (image+touch off until panel woke once). Display-scoped userActivity poke now runs every 10s always (not only panel-off) so mini group timer is never stale at lock; ACTION_SCREEN_OFF receiver wakes mini group instantly; keep loop polls 1s/500ms; panel-woke latch window tightened 3s->1s stamped before wake. No wake key, panel stays off. CI/emulator/car proof pending. Keyboard show fix: mini display now sets SHOULD_SHOW_SYSTEM_DECORATIONS (512) -- without it AOSP forbids IME on the virtual display even with IME policy LOCAL (229 log policyAfter=0, Gboard default, field tap showed nothing); Keyboard also re-asserts decors, refocuses mini app, logs dumpsys input_method. Status/nav decors may appear on mini display.

## 0.42.0.229-research — 2027-01-01

- Wheel keys: removed 226 middle long-press Back; restore 222 immediate dispatch for all media keys. AssistiveTouch Back remains.

# Changes

## 0.42.0.228-research — 2027-01-01

AssistiveTouch restyled to match Apple's actual look (owner
screenshots): floating button is concentric rings (dark
translucent outer circle, grey ring, white centre dot); menu is
a dark translucent rounded square with no cell boxes -- each
action is a white line icon over a small label (Back / Home /
Keyboard / Close), icons canvas-drawn (no glyphs/emoji, car
pipeline safe). Behaviour unchanged from 227: drag, edge snap,
idle fade, tap menu, outside tap closes. Static patch,
CI/emulator/car proof pending.

## 0.42.0.227-research — 2027-01-01

AssistiveTouch-style floating button replaces the 226 bottom
toolbar bar, which covered too much of the mini-app. Small
translucent circular button (64dp) floats over embedded and
fullscreen mini-apps (car + Preview): drag it anywhere, it snaps
to the nearest edge on release, fades to 40% opacity when idle,
and one tap opens a compact Back/Home/Keyboard/Close menu grid
(scale/fade from the button); tapping outside or choosing an
action closes it. Position persists across car/Preview. Keyboard
unchanged from 226: shell prepareKeyboard226 sets IME policy
LOCAL + Gboard, tapping the app's text field raises Gboard on
the car/mini display, never the phone; this is testable in
Preview when the shell is ready (open a mini-app, tap Keyboard,
then tap a text field). Static patch, CI/emulator/car proof
pending.

## 0.42.0.226-research — 2027-01-01

Floating mini-app toolbar + native keyboard + wheel Back.
Owner: mini-apps need Back out of fullscreen, no keyboard;
floating menu AND wheel middle long-press; keyboard must NOT be
on the phone (safety), Gboard preferred on dashboard + mini-app.
226: MiniToolbar226 (Back/Home/Keyboard/Close, auto-collapse to
handle in 5s) over embedded mini-apps (car + Preview) and as the
fullscreen mini Presentation (replaces Dashboard pill). Back =
shell injectKey KEYCODE_BACK on the mini display. Wheel middle
(85) short press = play/pause (held until UP), long press
>=600ms = Back, media suppressed. Keyboard: AOSP shows IME
locally only on a TRUSTED display with DISPLAY_IME_POLICY_LOCAL;
default is FALLBACK = phone. Shell prepareKeyboard226 sets
policy LOCAL via hidden WindowManager + readback log, enables/
sets Gboard if installed (previous default logged). Mini display
already trusted; dashboard display now tries TRUSTED+OWN_GROUP+
OWN_FOCUS with fallback to proven flags, and its Keyboard button
refuses unless readback policyAfter=0 (never phone fallback).
Shell cannot fabricate the mini-app's IME client: Keyboard
re-asserts policy/Gboard, tapping the app's text field raises
Gboard on the car. CI/emulator/car proof pending; diagnostics
keyboard226 policyBefore/After + imeBefore/gboard lines prove it.

## 0.42.0.225-research — 2027-01-01

Screen-off mini touch, take 2. 223 log: virtualState=4
(DOZE_SUSPEND) inject=true dropped, state=2 works;
requestDisplayPower(STATE_UNKNOWN)=false (reset only, cannot
wake) and userActivity is ignored while dozing. 225: periodic
display-scoped userActivity every 15s while panel off + virtual
ON (before doze), wakeUpWithDisplayId group wake in preflight
with panel-woke latch, display lock re-acquire. Fix Build223Test
compile (screenOffPreflight224). CI/emulator/car proof pending.

## 0.42.0.224-research — 2027-01-01

Owner rule: car disconnect stops all media players; music must not
keep playing through the phone. Root cause: session end restored
phone volume with no pause anywhere. 224: on real session end
(all modes: user Stop, car-closed, network lost, expiry), before
volume restore, pause internal YouTube/local players and every
active MediaSession (via CarInfoListener), fallback
KEYCODE_MEDIA_PAUSE (never play/pause toggle), second pass at
1.2 s for focus-regain resume, cancelled by reconnect. Idle stop
and mode switch never pause. Pause keeps position for next drive.
Static patch, CI/emulator/phone/car proof pending.

## 0.42.0.223-research — 2027-01-01

222 owner car test: wheel keys and sound work, mini-app touch
still dead while the phone screen is off. Root cause (code-proven
defects, no new diagnostics): keep-alive held only a partial wake
lock (CPU), nothing held the mini display's own power group, and
213 requestDisplayPower fill-by-type could pass boolean false
(power OFF) or STATE_ON (out of contract). 223: display-scoped
screen wake lock for the mini group (no ACQUIRE_CAUSES_WAKEUP),
exact requestDisplayPower signatures (boolean true / STATE_UNKNOWN
reset), display-scoped userActivity, screen-off DOWN preflight
wake+refocus before injection, shared panel-woke latch reset per
session, STEAL_TOP_FOCUS_DISABLED, touch latch target object,
Preview keepAlive=false, DOWN/UP inject logging. Panel must stay
off; if a poke wakes it, latch disables pokes for the session.
Static patch, CI/emulator/phone/car proof pending; not
hardware-verified yet.

## 0.42.0.222-research — 2026-12-31

Car 221: touch/overlay fine, sound not to car. Root cause proven:
213 allowPrivilegedPlaybackCapture(true) on 48 kHz stereo mix;
Android caps privileged capture at 16 kHz mono, AudioMix.build()
threw, AAC frames=0, Bluetooth fallback. 222: privileged OFF,
48 kHz stereo kept, voiceCommunicationCaptureAllowed on rule
builder (was wrong class), exception-proof attempt chain ending
pre-213 usages, SERVICE_VERSION 222. Wheel: 18:49 press after
18:46 snapshot, absent by construction; logging now decrypt-failed,
unknown any category, per-method cap, histogram/last-50 non-heartbeat.
Light emulator sampling fix (WebView origin+DPR). Static patch,
CI/emulator/phone/car proof pending; not hardware-verified yet.

## 0.42.0.221-research — 2026-12-30

220 owner log: car-size Maps 572 ready, touch inject=true, normal
navigate-away; Preview 573 ready then surface destroyed vis=0.
Root cause (hypothesis): bringToFront fight mini vs Full-map pill
(~1x/s pill reports reordering root) + no self-heal. 221: no
bringToFront in raise, pill reports deduped, bounded surface heal,
timestamped MiniAppLog + Preview lifecycle logs. Add mini-app:
loading spinner/skeletons/progress, double-tap guard, error/retry,
timeouts. Light mode: AA theme light overrides (rail/media/body),
System via phone uiMode bridge, native Preview/car chrome themed,
no Preview reload on phone dark toggle. Emulator: preview mini
pixels, light221-aa, mini-pick loading. Static patch, CI/emulator/
phone/car proof pending; not hardware-verified yet.

## 0.42.0.220-research — 2026-12-30

Preview mini-app still black on 219: diagnostics show host
ready raised (zIndex 12/13, elevation 4, mediaOverlay, ready,
surfaceValid) immediately followed by surface destroyed with
wanted=true, vis=0. Root cause: 219 re-called
setZOrderMediaOverlay(true) in open() and on host-ready;
changing SurfaceView z-order after surface creation destroys
the surface. It is now set once in init (before attach) only;
open/host-ready raise via elevation + bringToFront
(raiseAboveDashboard), pills stay above at elevation 12 in
Preview and car (same MiniAppSurfaceView). New emulator test
previewMiniSurface220 (existing EmulatorScreenshotTest class,
run by emulator-screenshots workflow on android/** pushes):
fake shell service draws magenta into the real surface in
AppsPreviewActivity, asserts host ready, no surface destroyed
after ready, visible+ready, magenta non-black screenshot pixel,
close/reopen ready. Emulator cannot prove shell trusted
virtual display/Maps frame production (no shell/Maps there);
it proves surface lifecycle + compositing. Static patch,
emulator/phone/car proof pending; not hardware-verified yet.

## 0.42.0.219-research — 2026-12-30

Preview mini-app black rect (218 owner test: vis=0 VISIBLE,
alpha 1, rect 989x2068, ready, surfaceValid, host 546, Maps
launched, nothing visible; Full map pill and music card fine).
Hypothesis: default SurfaceView layer sits behind the window
and the hardware-accelerated dashboard WebView composited over
it; repeated fit() re-opens also churned host displays
(544->545->546, 1px size jitter) rebinding the same surface.
Mini surface now setZOrderMediaOverlay(true) + elevation 4 on
init/open/host-ready with bringToFront; native pills (Full
map/Back/Home) elevation 12 stay above it in Preview and car.
Surface generation tracking: rebind exactly once per recreated
surface (created/changed callbacks), same-surface re-open does
not rebind, 1-2px size jitter no longer kills the host.
Diagnostics audit now logs parent z-index/child count,
elevation, translationZ, surface/bound generation. Parking,
touch gating, placeholder and RESUMED overlay handshake
unchanged. Static patch, phone/car proof pending; not
hardware-verified yet.

## 0.42.0.218-research — 2026-12-29

Preview mini-app not launching: host display alive (id 537,
error null, touch inject ok) but surface destroyed/invisible —
the hide state (INVISIBLE/GONE, alpha 0, 1x1 parked off-screen)
was not restored on re-open. StageOverlay.show() now validates
the actual view (visibility/alpha/translation/scale/rect)
before its same-placement early return, and
MiniAppSurfaceView.open() force-restores VISIBLE, alpha 1 and
the last shown rect itself. Hide now also close()s the view
(wanted=false) in Preview and car, so clickable arms only when
the host result makes it ready again — no stale-ready. Parking,
touch gating, placeholder, z-order and the RESUMED-first
overlay handshake unchanged. Open/close/surface/host-result
now log visibility/alpha/rect. Static patch, phone/car proof
pending; not hardware-verified yet.

## 0.42.0.217-research — 2026-12-29

Preview fix: 215 mini-app GONE hide destroyed the surface,
Maps host/display churned (510->521) with code -12 launch
refusals. Hide/close now INVISIBLE + 1x1 off-screen parking
only, host kept alive. Non-clickable gating, opaque
placeholder, z-order and RESUMED-first overlay handshake
unchanged. Phone/car proof pending.

## 0.42.0.216-research — 2026-12-29

Steering-wheel keys via ICCOA CONTROL method 12
CUSTOM_KEY_EVENT (Chinese Touareg implementation verified
2026-12-29; Bluetooth disconnects during ICCOA projection,
so Bluetooth cannot carry wheel keys while CarLink is up).
Protobuf decode action/keycode/meta/timestamp; next 87,
previous 88, play/pause 85, play 126, pause 127 dispatched
to Lite bridge or active media session (mini-app music),
DOWN/UP pairs preserved, metaState forwarded. UIBC type-2
key fallback kept; same press on both paths deduped
(250 ms DOWN window). Every method-12 frame and unknown
CONTROL methods (bounded) logged decoded in diagnostics —
one drive proves whether the i60 sends wheel keys at all.
Non-media keycodes logged, not dispatched, until proven.
Phone/car proof pending; not hardware-verified yet.

## 0.42.0.215-research — 2026-12-29

Dark-blue transparent overlay, touch dead, image normal,
random, in ALL modes (Dashboard/Lite/Mirror) — attack both
layers, proof pending on phone/car (static patch, not yet
hardware-verified; do not claim fixed until owner drive).

Car-side ICCOA touch layer (primary; Lite/Mirror have no
AionLink view, so this layer is the car's): handshake retries
are now state-driven — RESUMED immediately on invoke_app and
notify_car_to_foreground, bounded retries 1s/2s/4s/8s only
while no UIBC event since the trigger, stop on first UIBC.
The build-154 video-clock PAUSED-first cycles are removed
(they wasted themselves before invoke arrived and could pause
an already-active layer); PAUSED->RESUMED remains once, only
as last resort after RESUMED retries exhaust with no UIBC
ever. Invoke reply now logs its decoded state; a PAUSED echo
is overridden with RESUMED unless the car explicitly
backgrounded us. app_state_changed ACKs are tracked by
sequence with latency, and sent logging fires after the write
completes (queued != delivered != accepted).

Dashboard mini-app surface (secondary): not clickable and
touch returns false until host displayId>0 and ready, with an
opaque "Opening app…" placeholder in the rect instead of a
transparent touch-swallowing layer; car touch latches to the
mini surface only when ready. hideKeepAlive/close now set
visibility=GONE plus parking, with no early-return trust in
bookkeeping; close/release removeView dead surfaces. Mini
surfaces are inserted below the pills (no bringToFront
fight); StageOverlay.hide() also disarms clickable/alpha.

Diagnostics: overlay-state transition timestamps
(invoke/foreground/RESUMED/ACK/first-UIBC) and an
overlay-audit dump (view tree z/visibility/alpha/clickable/
rect + mini host + handshake state) on connect, first touch,
and no-UIBC-10s-after-invoke — one drive should now show
which layer blocked.

Verification: static patch only, no Gradle run in the patch
environment; CI build + owner phone/car test required.
SurfaceView GONE keep-alive risk is called out in the patch
notes with a parking-only fallback if return-to-Maps breaks.

## 0.42.0.214-research — 2026-12-29

Merge to main: Android Auto theme branch (Builds 179-213)
merged as Build 214, owner-tested on phone/car in 213
("seem everything is fine", 2026-12-29). Same code as 213
plus version bump and performance label; no reinstall
needed if already on 213, install 214 to be on main.

What landed since main Build 178:

- Android Auto home theme (179-186, 208): split map/media,
  tap-to-focus animated panels, full-map/split, prototype
  rail with labels, Google Maps contained in map panel,
  OSM panel geometry, media card blurred-art background,
  symmetric controls, emulator screenshot tests in CI.
- Own shell hardening (187-207): pin/loopback routes tried
  and removed after they killed the binder; plain launch,
  binder broadcast + provider direct-pull, one truth for
  shell state, persisted Bank intent (Bank ON = wireless
  OFF for ABA, only explicit Resume turns wireless back
  ON), shell dashboard Start/Resume/Bank Stop with visible
  progress, fresh ADB rediscovery, cancellable Resume,
  reactive state + Stop + 90s deadline.
- Shell survival + performance (209-212): continuous hold,
  auto-restart cap/backoff, performance monitor
  GREEN/YELLOW/RED with history, then native starter
  daemonizing before the JVM (212) — owner drive proved
  shell alive 24649s (~6.8h), restarts=0, Wi-Fi
  disconnected.
- Touch, voice, performance (213): screen-off touch with
  phone panel staying OFF, dynamic car-frame to display
  touch mapping for any screen size, ordered mini-app
  touch queue, Maps navigation-guidance voice to car,
  VoIP call voice attempted with fallback (cellular
  telephony downlink is not capturable, not claimed),
  mini-app 30fps cap, encoder static repeat, thermal
  ladder from LIGHT, graphical expandable performance
  card (bars + sparklines).

Verification: owner tested 213 on phone/car and approved
merge. 214 itself is a version bump on that code; main CI
build + release verification still required after merge.

## 0.42.0.213-research — 2026-12-29

Screen-off touch, dynamic touch mapping, Maps voice, performance
(owner diagnostics 2026-12-29, Build 212: shell alive 24649s,
inject=false display=503 screen off, CPU 55-101%, thermal 2).
Touch: inject waits for result, logs display state + physical
interactive; on DOWN inject=false, refocus mini-app + request
virtual-display power only (guarded: disabled for session if
physical panel wakes), retry once — phone screen stays OFF, no
wake key. Dynamic mapping: car touch frame (declared 1920x972)
rescaled to actual encoded/display size (1920x960 or any
negotiated size) before dashboard/mini-app dispatch; mini rect
rounded not truncated; mini touch events now ordered on one
queue with MOVE coalescing (thread-per-event reordered scroll).
Audio ALL: + navigation guidance + sonification usages with
privileged playback capture (Maps voice to car); voice-
communication usages attempted for VoIP call voice, automatic
fallback without them if policy registration denied. Cellular
telephony downlink is not a capturable player — not claimed.
Performance: mini-app surface capped 30fps, encoder static
repeat 2 frame intervals, thermal ladder starts at LIGHT
(85%/60%/50% bitrate), perf card graphical bars + sparklines,
expandable/collapsed to save screen space. Phone/car proof
pending: screen-off Maps touch/scroll, guidance voice, call
voice, battery/thermal drive. Not yet hardware-verified.

## 0.42.0.212-research — 2026-12-29

Native shell starter: 211 fork-after-JVM daemonize killed binder
after 0s (owner diagnostics 2026-12-29, Wi-Fi still connected).
212 daemonizes before JVM like Shizuku: C starter
(lib aionlink_shell_starter.so, NDK/CMake, extracted via
extractNativeLibs + legacy jniLibs packaging) forks, setsid,
forks, redirects stdio to launch log, closes inherited adbd
fds, ignores SIGHUP, execs app_process ShellServiceMain.
daemonize211 removed; protect kept. Starter missing falls back
to plain launch + continuous hold. Survival test: starter212
Wi-Fi off 120s vs plain-hold. Phone proof pending: shell READY,
Wi-Fi off/disconnected 2min, Preview/car mini-app + sound,
wireless OFF, Bank/ABA. Not yet hardware-verified.

## 0.42.0.211-research — 2026-12-29

Shell detach Wi-Fi disconnect: ShellServiceMain self-daemonize
fork+setsid+fork, stdio log, protect signals/cgroup; launch
stream closes in 2s (no continuous hold default, hold fallback
only). Binder reuse protected, execShell via live binder,
survival variants daemonize/double-fork/setsid-redirect/plain-
hold with Wi-Fi off/on test. Perf GREEN only shell alive,
mini-app pkg wired. Phone proof pending Wi-Fi off 2min.

## 0.42.0.210-research — 2026-12-29

Shell alive + performance monitor (209 log: shell died every
~20s exactly when the 15s hold stream ended, auto-restart loop
forever, second Resume launch killed by first lock-busy reset,
binder spam flooded log, stale blocker labels). Launch stream
now holds CONTINUOUSLY with 10s heartbeat while wireless ON
(never expires; wireless OFF/Bank still stops shell), ADB lock
released after open so proof/Stop run beside hold, reset
forbidden during launch/hold incl. first lock-busy, binder
duplicates counted/logged once and repeat stops on provider
confirm, auto-restart cap 3 with backoff (attempts reset only
after 120s alive), blocker READY/STARTING from live state.
Performance monitor (Advanced + diagnostics history):
GREEN/YELLOW/RED, shell alive/restarts/hold heartbeat,
mini-app + car video fps/bitrate/encode ms, frame drops, CPU,
memory, temp/thermal, battery drain/10min, 10s history.
Read-only, no quality change. Emulator verifies logic/UI;
Samsung shell-alive/heat is phone/car proof.

## 0.42.0.209-research — 2026-12-28

Reactive shell state + Stop + thermal counters (208 log:
Bank Stop worked, Before connecting stale until kill/reopen,
Turn on silently blocked by Bank intent, Start/Resume ran
past 90s with no clear Stop). One flow state read every
second by Before connecting / dashboard / Phone status /
Bank button; duplicate wireless rows merged, Turn on =
explicit Resume with visible status. Single-flight flow,
clear Stop button, hard 90s deadline incl. background
proof/fallback/retry, cancel settles before Resume.
Launch diagnostics capture exit code + ps + stderr log,
one plain + one fallback, no duplicate retries.
Thermal: current thermal status applied at car start,
wake lock re-acquired after 4h expiry, thermal/battery
counters in diagnostics. No encode quality change.
Emulator verifies UI/logic; Samsung Bank/Resume/heat is
phone/car proof.

## 0.42.0.208-research — 2026-12-28

Android Auto media = approved prototype style (split / focus /
full): sharp thumbnail in its normal place + same thumbnail
blurred/saturated as card background with dark scrim deepest
behind text/controls, thumbnail light edge + soft layered
shadow + top highlight, white title / 82% artist / 68% meta
with subtle text shadow, symmetric two-row controls
(prev/play/next, shuffle/like/repeat equal pills), white
progress on translucent track, art crossfade on song change.
Full map button on map panel (native pill above Google
mini-app surface, HTML pill for OSM), Split/back returns to
split; Google centre-tap focus workaround kept. Real
MediaSession/ReVanced + local music data only. Emulator
verifies layout/animation both orientations; Samsung/car
Google surface, ReVanced art and touch are phone/car proof.

## 0.42.0.207-research — 2026-12-28

Resume order fix (206 manual result: Resume sat in Wi-Fi
wait with wireless still OFF; wlan + car P2P both up was
classified P2P_ACTIVE, hiding the connected wlan).
Resume now turns wireless debugging ON first and verifies
adb_wifi_enabled=1 before any Wi-Fi wait, logs which
branch it took, and the Wi-Fi wait is cancellable (Bank
Stop cancels the wait and writes wireless OFF). Wi-Fi
classification: connected wlan wins over P2P/hotspot
presence. Emulator verifies logic/UI only; Samsung
Resume on car hotspot is phone proof.

## 0.42.0.206-research — 2026-12-28

Resume stuck fix + car-hotspot diagnose (205 log: ADB id
answered on car hotspot, shell launch/proof then hung,
Bank Stop disabled while busy, no cancel/countdown).
Advanced Shell dashboard adds Diagnose car hotspot
(gateway ping, mDNS ADB search, id probe, plain result),
visible elapsed/countdown, Bank Stop always enabled as
cancel. ADB manager reset on Bank Stop and Resume start
(no stale pre-Bank connection); probe bounded ~25s,
Start/Resume overall deadline ~90s with honest failure;
proof/dump no longer queue behind a stuck exec, fallback
launch not suppressed by stuck exec; shell log lines
timestamped, cap raised so errors survive diagnostics.
Emulator verifies logic/UI only; Samsung car-hotspot
Resume is phone proof.

## 0.42.0.205-research — 2026-12-28

Fresh ADB rediscovery retries (204 log: Wi-Fi connected,
wireless ON, pairing present, yet Stream closed x3 and
PORT_NOT_FOUND — retries reused a dead ADB connection).
Failure now resets the ADB manager so the next attempt does
fresh mDNS rediscovery + TLS connect; exec/execSync/probe
retry once on the fresh manager, serialized so concurrent
calls cannot close each other's streams; stream output
received before close is kept. Blocker wording corrected:
Wi-Fi may already be connected, keep wireless ON, tap
Start / Resume again, Upload diagnostics if repeats.
Emulator verifies logic only; Samsung Start is phone proof.

## 0.42.0.204-research — 2026-12-28

Shell dashboard (owner flow): Advanced card shows Shell
RUNNING/STOPPED/STARTING, Wireless ON/OFF, Wi-Fi
connected/none, Bank ON/OFF, with Start / Resume shell
(one click, auto), Bank Stop, Upload diagnostics. Start:
alive = nothing; dead = wait for real Wi-Fi (ask connect
home/car Wi-Fi, auto-continue when connected, 3 min),
wireless ON, probe/start, verify RUNNING, retry 3x.
Bank Stop: bank intent + wireless OFF, shell stops,
ABA-safe, auto paths cannot flip wireless ON. Resume
after bank now waits for Wi-Fi automatically instead of
failing, intent kept while waiting. Alive shell needs no
Wi-Fi (drive away keeps running, wireless stays ON).
Emulator verifies status/logic only; Samsung dashboard/
bank/resume is phone proof.

## 0.42.0.203-research — 2026-12-28

Bank intent + verified Resume (owner workflow: Bank ON =
wireless OFF for ABA, Resume = wireless ON + shell restart).
Critical fix: binder-death auto-restart used to turn wireless
back ON ~5s after Bank ON at home, silently breaking ABA-safe.
Persisted bank intent set before wireless OFF; death handler,
ensureReady (Preview/car/checklist) and car connect/disconnect
never flip wireless ON while intent set — only explicit Resume.
Resume prechecks grant + real Wi-Fi (intent kept on failure),
wireless ON, probe id, start, verify RUNNING, whole-cycle
retry 3x, visible step progress. Restart still needs real
Wi-Fi once; mini-apps relaunch fresh. Emulator verifies
state/logic only; Samsung bank/resume is phone proof.

## 0.42.0.202-research — 2026-12-28

Upload diagnostics button with visible status (owner request):
same anonymized text as Save diagnostics, status uploading ->
uploaded ✓ time / failed-queued, explicit tap uploads even if
auto toggle OFF; Muse fetches log from reports server for
every investigation, no file send needed. Survival finish fix:
201 test hung forever in unbounded execSync readText (STARTED
only, no variant result); execSync now bounded (timeout=null,
logged), survival saves running=<variant> progress before each
step, done message points to Upload diagnostics. Wireless kept
ON unchanged. Emulator verifies status/persistence shape only;
Samsung survival + upload receipt are phone/server proof.

## 0.42.0.201-research — 2026-12-28

Survival results persisted: 200 diagnostics lost PASS/FAIL
(in-memory shell log capped 30 lines, duplicate binder lines
evicted them; Wi-Fi lost mid-test). Each variant result now
saved immediately, diagnostics shows Shell survival results
(201) with saved time, Advanced shows last result on open,
incomplete test still recorded. Wireless kept ON unchanged.
Emulator verifies summary/persistence shape only; Samsung
survival remains phone proof.

## 0.42.0.200-research — 2026-12-28

Keep wireless ON for now (owner decision): 199 connected once
then wireless OFF killed shell. Auto wireless-OFF removed from
ensureReady, car connect/disconnect and checklist; manual Bank
OFF warns shell will stop. Trade-off: ABA may block while
wireless ON. Advanced Shell survival test: plain / direct
setsid+sleep / nohup+sleep / setsid+Java signal-ignore+cgroup,
each fresh log -> binder -> wireless OFF -> 10s ping ->
PASS/FAIL logged, wireless restored ON, shell restarted.
Emulator verifies command/logic only; Samsung survival is
phone proof, one tap + Save diagnostics.

## 0.42.0.199-research — 2026-12-28

Plain launch primary again (deep check vs official docs:
197/198 setsid launches added zero lines to launch log —
process never reached main; old log lines misread as fresh).
Launch log truncated+timestamped per launch, proof check:
fresh start line within ~4s or one fallback variant launch;
pid echo alone no longer counts as launched. Diagnostics dump
takeLast (newest lines kept), ps grep app_process too, exact
launch command logged. Provider direct-pull (198) kept, will
finally be exercised. Emulator verifies command/logic only;
Samsung proof: Start shell progress -> RUNNING -> Preview.

## 0.42.0.198-research — 2026-12-28

Binder direct-pull fallback (197: shell sent binder broadcast
x5, receiver silent, action/package/export all matched).
Shell process now also calls exported ShellBinderProvider
(content://<pkg>.shellbinder, method binder) with binder in
extras — direct binder IPC to app process, no broadcast
delivery. Single onBinderReceived intake for provider +
broadcast, source logged in diagnostics. Emulator verifies
provider/intake shape only; Samsung binder arrival is phone
proof: Start shell RUNNING -> Preview shell-on.
Start shell button now shows visible background progress
(elapsed seconds, disabled while starting, RUNNING label).

## 0.42.0.197-research — 2026-12-28

Shell family audit fix (196: shell RUNNING, then binder died when
wireless turned OFF, auto-restart loop). Detached launch now
setsid (new session, survives adbd stop) with plain fallback in
the same command and stderr to the launch log; no pkill on fresh
start (killed healthy/launching shell); one launch only, retry
only if exec never launched a process (duplicates' deaths killed
the healthy binder); binder dedupe — first healthy binder kept,
stale binder death ignored; receiver permanent for app lifetime;
no ADB probe/disconnect after wireless OFF; Bank settings written
only on change; auto-restart backoff 5/15/30s, cap 3, wireless
recovery on real Wi-Fi; wireless restart guarded while starting.
Emulator verifies command/logic only; Samsung wireless-off shell
survival is phone proof: RUNNING -> Preview shell-on -> wireless
+ Wi-Fi OFF -> Preview shell-on again.

## 0.42.0.196-research — 2026-12-28

Binder broadcast now package-targeted, not explicit-component:
explicit component bypassed the dynamic receiver, so if the
manifest receiver was blocked the binder never arrived (195:
plain pid started, binder timeout). Receiver logs every
broadcast; on timeout diagnostics dump shell process + launch
log tail. Emulator verifies command/dump shape only; Samsung
binder arrival is phone proof.

## 0.42.0.195-research — 2026-12-28

Plain shell launch first: nohup/setsid wrapper echoed detached and
died silently on Samsung (189 diag: plain launch started the shell
main and sent binder, detached never did; 194 binder never arrived
after fresh clear-data + pair). Launch is now plain
CLASSPATH app_process in background, stdout/stderr to
/data/local/tmp/aionlink-shell.log, pid echoed and logged; exec
reads its ADB stream to EOF like spike id instead of never reading;
stale-kill cannot match its own shell cmdline (class name built
from parts); binder broadcast repeated 0/1.5/3/6/10s with markers
in the launch log. Emulator can verify command construction and
stream reading logic only — Samsung binder arrival is phone proof.

## 0.42.0.194-research — 2026-12-28

Remove tcpip pin-arm entirely: arming restarted adbd and killed
the just-received shell binder (owner log: binder received, pin
arming, binder died, 50s timeout, setup popup). Detached shell
stays alive wireless/Wi-Fi off; restart after reboot/death needs
real Wi-Fi once. Stale saved pin cleared, loopback restart paths
removed, healthy = status RUNNING + Preview shell on.

## 0.42.0.193-research — 2026-12-27

One truth for shell state: ShellService.isRunning() (live binder
ping) drives phone status, sound status and Preview. Preview polls
that truth every second, so banner/loading clear and dashboard
refreshes when shell arrives late instead of sticking on Shell OFF
while Start shell says already running.

## 0.42.0.192-research — 2026-12-27

Restore whole shell path to proven 178 exactly (ShellService,
ShellSpike, ShellPairing byte-identical to main/178; BankMode was
already identical). Removes 186-191 pin/loopback/pair-once/launch
changes that broke shell start (diag30-32, diag23/24). Android Auto
theme and all non-shell work kept unchanged.

## 0.42.0.191-research — 2026-12-27

Restore 178 proven shell order: launch via normal wireless ADB
first, binder catch, no pin-before-shell (190 tcpip restart broke
loopback/binder, diag23). Existing pin reused only. Binder
receiver logs every broadcast. Pair-once retained.

## 0.42.0.190-research — 2026-12-27

Permanent shell: pair once (no pairing notification when key present),
pin adbd BEFORE shell launch only (never pin-arm a running shell,
diag30-32 regression), binder broadcast x5 + receiver always on,
shell reuse wireless/Wi-Fi off, ABA wireless off after shell.

## 0.42.0.189-research — 2026-12-27

Detached shell launch binder fix (diag32): spike connect+id works,
detached echo prints, binder never arrives, stderr went to
/dev/null so app_process death was invisible. Launch now logs to
/data/local/tmp/aionlink-shell.log with ShellServiceMain markers
(start/binder/broadcast/stack), plain app_process fallback at 12s
(no nohup/setsid), binder timeout dumps ps + launch log into
diagnostics, normal exec reads stream to EOF like spike.
Emulator loopback calls bounded: execLoopback overall timeout
(45s default, 15s test) + disconnect unblock, dedupe retained,
so hung adbd auth cannot block completion assert.

## 0.42.0.188-research — 2026-12-27

Shell loopback Stream-closed root fix (diag31): concurrent
execLoopback calls (pin thread, start, waiter retries) each
disconnected the shared ADB manager mid-read, so every attempt
failed IOException:Stream closed and the pin was cleared while
the port was still listening. All loopback exec now serialized
+ deduped in-flight, stream read tolerant of CLSE-after-output,
pin cleared only when port truly dead. Emulator ADB shell logic
test inside GitHub emulator (tolerant reader, dedupe, loopback
attempt logged; Samsung binder still phone-proven only).

## 0.42.0.187-research — 2026-12-27

Shell pin-arm binder death fix (diag30): loopback exec now reads
stream to EOF (openStream alone never proved command ran);
pin thread restarts shell via loopback immediately instead of
queueing behind 50s single-flight waiter; waiter polls 500ms,
retries 4s via fresh pin, max 25s; binder receiver stays
registered. Preview/car shell-on after pin-arm.

## 0.42.0.186-research — 2026-12-27

AA OSM panel offset/black gap root fix: clip-path px were unscaled
viewport px on map layer (188px vs design 188xscale) — panel too
far right, map centre in right half. Map layer now sized to panel
rect in fit() (aaMapRect design coords x scale, landscape+portrait,
focus animated via rAF refit), fills panel, rounded corners.

## 0.42.0.185-research — 2026-12-27

AA: OSM selected shows inside map panel (clipped), Google tap-focus
root fix (reportAaFocus/reportHomeTheme missing from JS bridge
wrapper — native never knew media focused / theme not reported);
rail no longer eats menu pages (content offset past 176 rail);
home panels fill vertical (AA fit-height, 12px insets, map rect
uncapped); local music reloads library when empty + single
localPlayIndex signature; notification Open button removed,
Clear all clears AionLink only, never phone notifications.
Phone page AA geometry explicit by ID (left 200, 12 insets) —
#phoneScreen left:0 beat .sub-screen rule (emulator subLeft=0).

## 0.42.0.184-research — 2026-12-27

AA fixes (Naomi screenshots): prototype-size consistent rail
(176 wide, 72 icon box, 20 labels); Google map first tap focuses
map when media focused (drag replays to Google); media panel
wider 36/56/30% unsquished; NO OSM background in AA (dark/Google
only, search pill hidden). Diagnostics family: focus reported to
native, shell grant bad-pkg fixed (shell context package).

## 0.42.0.183-research — 2026-12-27

Rail label test root cause: stage transform scale made rect
height 8px vs design font 17px (all labels 'bad'); assert now
uses design-unit clientHeight + scrollWidth truncation check.
Long rail labels wrap fully instead of ellipsis truncation.

## 0.42.0.182-research — 2026-12-27

Android Auto rail labels fully visible: rail buttons no longer
flex-shrink below content height (labels clipped half height);
label line-height 1.4, icon/label flex-none. Emulator asserts
every rail label height vs font size + scrollHeight.

## 0.42.0.181-research — 2026-12-27

Android Auto prototype parity: Google Maps mini-app contained
in map panel only (was full-stage covering media, Naomi
screenshot), rect animates with tap-focus; prototype solid rail
with labels, active blue tint + dot; split/media/full/menus/
settings/animation landscape+portrait. Emulator fake-surface
covering test + screenshots before delivery.

## 0.42.0.180-research — 2026-12-27

Android Auto theme fix: choosing Home theme applies immediately
and returns Home (179 only restyled the media pill, hidden under
Google-home and covered by Settings, so nothing appeared to
happen); theme logged in diagnostics; CarModeDisplayTest touch
call updated so emulator screenshot tests compile; loopback
cleartext allowed (127.0.0.1 only) — emulator showed dashboard
blocked ERR_CLEARTEXT_NOT_PERMITTED. Emulator
screenshots landscape/portrait checked before delivery; phone/car
proof pending. Restored missing notification Open button (#nbOpen)
whose absence crashed dashboard JS and killed theme/settings
wiring; banner listeners null-guarded; regression test asserts
every addEventListener target exists. Map tap-focus handler added
(prototype: tap map focuses map, media shrinks animated; drag/pan
does not trigger). Responsive split 65/35, portrait bottom-sheet stack, shuffle/like/repeat panel controls, compact shell banner, animation mid-width test. Full Media second-tap: emulator screenshot showed page open but queue clipped right in portrait and assert raced async JS callback; player card now shrinks, portrait stacks queue below, test waits callback latch. Visual no-clipping
pass: Preview root padded by system-bar/cutout insets (dashboard +
shell banner no longer draw under nav bar — landscape repeat/time
and portrait banner clipped in emulator shots); full Media stacks
by orientation media query too; emulator right-edge asserts for
panel/repeat/time and full-Media card/queue/source tabs, landscape
and portrait.

## 0.42.0.179-research — 2026-12-26

Android Auto home theme (branch feature/android-auto-theme):
Settings Home theme choice, Night Map default and saved;
Android Auto splits map/media, tap media focuses with animated
resize, tap again opens full Media page. Reuses existing rail,
MediaSession, mini-app, notification, shell and settings bridges;
shell-fail fallback unchanged. Emulator + phone/car proof pending.

## 0.42.0.178-research — 2026-12-26

Shell loading: Preview full-screen spinner "Shell connecting…
please wait", dashboard held until shell ready or 20s timeout
then degraded banner. Car manual/auto connect same notice +
progress, connect held until shell ready/timeout. Phone/car
proof pending.

## 0.42.0.177-research — 2026-12-26

Preview auto shell: Preview always auto-connects and verifies
shell (connect + id internally, no manual Shell spike click), any
Wi-Fi state via loopback pin; dashboard refreshes when shell
arrives so mini-apps work without reopening. Same auto-verify on
car manual/auto connect. Phone/car proof pending.

## 0.42.0.176-research — 2026-12-26

Car connect manual/auto first ensures shell running and wireless
debugging connecting before/with car connect; loopback pin start
needs no Wi-Fi prerequisite. Shell retry never kills starting/
healthy shell (detached retry only). Phone/car proof pending.

## 0.42.0.175-research — 2026-12-26

Shell binder fix: loopback exec ok but binder timed out (174 log).
Fresh start kills stale ShellServiceMain from older APK before
launch, binder receiver re-registered dynamically, binder sent to
explicit receiver twice, stale tcpip pin cleared (old boot/invalid
or loopback failure, then normal exec fallback). Phone proof pending.

## 0.42.0.174-research — 2026-12-26

Crash fix: 4 reports NetworkOnMainThreadException in
WfdSource.triggerPause from main Handler in
ProjectionSession.onAuthenticated. Trigger PAUSE/PLAY/SETUP now
dispatch to background thread, all failures guarded/logged, never
crash. Family audit: RTSP run/keepalive/close, control heartbeat/
close, RTP TCP + datagram senders guard RuntimeException too.
Crash reports now include build versionName + versionCode.
Phone/car proof pending.

## 0.42.0.173-research — 2026-12-26

Music pill layout/style fix: bottom strip 118→198px and map rect
shrinks to match (strip below map, never over route); pill 174px,
big centred title/artist, album-art bg, route top-left, green
progress dot/times, spaced SVG like/prev/play/next/shuffle.
Root progress/art stuck: stale gArt/gFrom refs threw every second;
now direct media position/duration with live extrapolation + art.
Google/OSM parity controls. Phone/car proof pending.

## 0.42.0.172-research — 2026-12-26

Google home music pill redesigned like owner screenshot: rounded pill,
album-art background, output route top-left, title/artist, green
progress with times + tap seek, like/prev/play/next/shuffle.
Next/prev/play/seek refresh active MediaSession first (mini-app
session was stale) and fall back to media-button events when
skipToNext is unsupported; like via session custom action/rating,
shuffle via existing mode command. OSM pill shares same controls.
Phone/car proof pending.

## 0.42.0.171-research — 2026-12-26

Mini-app screen-off root fix: removed KEYCODE_WAKEUP injection and
wakeUpWithDisplayId/userActivity power pokes (build 162) that woke
the physical Samsung panel while phone was off. Virtual display
(own display group/always unlocked/own focus) renders independently;
partial wake lock holds CPU only. If virtual display itself is
not ON, request power for that display id only, auto-disable for
session if physical panel turns on after it, all logged. QA matrix
unit tests screen on/off x virtual on/off. Phone/car proof pending:
mini-app Preview/car, screen off, panel stays dark, touch works.

## 0.42.0.170-research — 2026-12-26

Owner workflow: shell running with wireless+Wi-Fi, then wireless+Wi-Fi
off, shell keeps running, car/Preview still work. Shell process now
detached (nohup/background) so adbd/stream death cannot SIGHUP it.
Loopback watchdog: fresh ADB manager + 5 retries with backoff, full
exception chain/stack logged (was IOException:null). Bank/wireless
write failure no longer holds Preview/start; shell grants
WRITE_SECURE_SETTINGS on binder; wireless setup uses embedded shell
not absent Shizuku. Workflow matrix unit tests. Phone/car proof pending.

## 0.42.0.169-research — 2026-12-26

TCP pin route: shell binder dies on Wi-Fi disconnect AND wireless
debugging off (owner 168 logs), so once shell is alive on real
Wi-Fi AionLink issues adb tcpip equivalent on a random high port,
persists it per boot, and watchdog restarts shell via
127.0.0.1:port with no Wi-Fi/mDNS. Security note in checklist/
diagnostics: unencrypted ADB listener on all interfaces until
reboot, authorized key still required. Bank label renamed
"Wireless debugging OFF (ABA-safe)"; checklist shell row shows
pin state. Phone-only proof: Wi-Fi start shell, pin armed log,
Wi-Fi off, Preview/car shell restarts via loopback.

## 0.42.0.168-research — 2026-12-26

Preview opens anyway, shell on or off: shell checked first, off = degraded dashboard with plain status banner (no modal, no Wi-Fi blocker/hold), shell starts in parallel only on real Wi-Fi. Start shell/checklist audited same no-hold family (checklist rows already non-blocking). Crash fix: SecurityException (Do Not Disturb) guarded on every phone volume mute/restore stream. Phone-only proof: Preview Wi-Fi disconnected shell on/off, DND volume restore.

## 0.42.0.167-research — 2026-12-25

Fresh-install pairing fix: Pair button and checklist Pair shell now open an in-app dialog with clear steps and a 6-digit PIN field — notification reply is optional backup only (fresh installs often deny notifications, so PIN entry never appeared). Pairing discovery starts without jumping to Settings; Open Developer options button inside dialog; submit validates code/port with plain errors; success starts shell automatically. Notification permission requested on pair open but not required. Phone-only proof: fresh install pair flow, wrong/expired code message, shell starts after pair.

## 0.42.0.166-research — 2026-12-25

Bank mode redesign (owner test: shell running + USB/wireless
debugging both OFF = ABA works, shell stays; wireless ON = ABA
blocks): Bank ON = wireless debugging OFF (USB stays OFF), never
stops shell; car connect/Bank OFF turns wireless ON only when
shell dead. Checklist/labels/diagnostics updated. Local hotspot
start removed entirely (proven useless, triggered Android
turn-off-hotspot warning); AionLink never starts a hotspot.
Auto + manual connect never hold for Wi-Fi/wireless/Bank/shell
prerequisites: every state proceeds directly to car P2P, shell
starts in background on real Wi-Fi, path logged.
Static patch + JVM tests; phone/car proof pending.

## 0.42.0.165-research — 2026-12-25

Stop wasting 50 s retrying ADB wireless debugging over car Wi-Fi
Direct alone: Build 164 car diagnostics (`aionlink-diagnostics_(16)-e98kdm.txt`)
verified `P2P_ACTIVE` (`p2p-wlan0-0`) was detected, hotspot was skipped,
and `adb_wifi_enabled` toggled `1 -> 0 -> 1` cleanly, yet Android
`adbd` still did not advertise mDNS (`PORT_NOT_FOUND` after 50 s).
`ShellService` now includes `P2P_ACTIVE` in `noNetworkBlocker()`, stops
toggling `adb_wifi_enabled` on `P2P_ACTIVE`, and skips the 50 s retry
loop when no infrastructure Wi-Fi (`wlan0`) is connected. Updated
road-mode and checklist messages to state honestly that a real Wi-Fi
network (or hotspot AP) is required once to start a dead shell, and the
running shell stays alive on the road unless Bank mode stops it. Static
patch + JVM tests; not yet hardware-verified on device/car.

## 0.42.0.164-research — 2026-12-25

Merge `fix/p2p-wireless-restart` (builds 161–163) with its logic intact:
P2P detection via NetworkInterface, wireless-debugging restart race fix,
screen-off mini-app wake. Additions: (1) gate fix — shell dead + no real
Wi-Fi (OFF or ON_NO_CONNECTION) goes road mode directly with no shell
blocker message; connect held only when real Wi-Fi exists but setup is
broken. (2) Touch cycle root fix — PAUSED/RESUMED writes ran on the main
thread and threw NetworkOnMainThreadException (every cycle sent=false in
owner log while foreground resends worked); writes now run on a background
thread and log the real failure reason. (3) Car touch accessibility prompt
also on car connect when off (throttled), not only after update.
Not yet hardware-verified: road P2P shell start, first-entry touch, sound
switch — parked-car test decides.

## 0.42.0.163-research — 2026-12-24

Fix car P2P not detected during road-route shell start: Build 160
diagnostics (`route=P2P_SOURCE`) proved Android omits the live car
Wi-Fi Direct interface from `ConnectivityManager.allNetworks`, so
`ShellService.wifiState()` reported `p2pCar=false` / `ON_NO_CONNECTION`,
skipped `restartWirelessDebugging`, and started a conflicting local-only
hotspot (`FAILED reason=2`). `ShellService` now falls back to
`NetworkInterface` (UP `p2p*` or verified `P2pConnector.activeP2pInterface`
with a non-loopback, non-link-local IPv4), logs `p2pIface`/`p2pSrc`,
guards `ProjectionSession.onAuthenticated()` from cutting short an
in-flight wireless restart, uses `!isRunning()` before restarting, cancels
the hotspot 10 s timeout on `onStarted()`, and avoids overlapping
`ShellSpike.exec()` retries in `startInner()`. JVM tests added; static
patch, not yet hardware-verified on device/car (whether Android 17 `adbd`
advertises mDNS over `p2p-*` after the restart remains to be tested in
the parked car).

## 0.42.0.162-research — 2026-12-24

Allow mini-apps to stay awake when the phone screen is off
without waking the physical screen: `ShizukuAudioService` now
injects `KEYCODE_WAKEUP` targeted at the mini-app's own
`displayId` (> 0) via `InputManager.injectInputEvent` (which
shell UID holds `INJECT_EVENTS` for) when `!interactive` and
the mini display leaves `STATE_ON`, isolates `IPowerManager`
reflection calls so a `SecurityException` does not skip wakeup or
`userActivity`, and polls every 1 s while the phone screen is
off. Static patch, not yet hardware-verified on device/car.

## 0.42.0.161-research — 2026-12-24

Fix P2P/hotspot wireless debugging restart race: when
`ShellService.ensureWifiOrHotspot` toggles `adb_wifi_enabled`
(1 -> 0 -> 1.5s -> 1) so `adbd` re-advertises on the car Wi-Fi
Direct (P2P) or hotspot interface, `onReady()` / `finish()` now
wait for the toggle to restore `adb_wifi_enabled=1` instead of
firing immediately while wireless debugging is still off. JVM
simulation tests added in `ShellWirelessRestartTest`; static
patch, not yet hardware-verified on device/car.

## 0.42.0.160-research — 2026-12-24

Road-port arm removed: owner log proved Samsung blocks
setprop service.adb.tcp.port and the arm attempt's adbd
restart killed the running shell. Running shell is now
protected — never restarted on Wi-Fi loss, Preview or car
connect; only Bank ON stops it, with a warning log. Road
route: shell dead + no Wi-Fi no longer holds the car —
connect proceeds, shell starts over car Wi-Fi Direct
(wireless-debugging restart + discovery on P2P), and the
late-shell watcher switches sound to the car. Preview and
phone screens with no Wi-Fi connection fail fast with the
exact blocker instead of a 50 s hotspot wait (Android
blocks wireless debugging over local hotspot, proven
156-159). Checklist text updated; diagnostics no longer
mention the road port.

## 0.42.0.159-research — 2026-12-24

Road shell start with no Wi-Fi (owner: connect car on the
road). Android blocks adbd advertising over local-only
hotspot (proven 156-158), so two routes now: (1) while the
shell is alive on real Wi-Fi or car P2P, AionLink arms a
fixed ADB TCP port (service.adb.tcp.port=5555, adbd restart;
shell auto-restarts via localhost if the restart kills it).
Every later shell start tries 127.0.0.1:5555 first — no
Wi-Fi, hotspot or mDNS needed. The port resets on reboot
and re-arms on the next successful shell start; Bank ON
stops adbd so the listener dies with it, property kept and
re-armed on Bank OFF, all logged. (2) Car P2P route: shell
not ready but car Wi-Fi Direct connected restarts wireless
debugging so adbd advertises on the P2P network, shell
starts, and the late-shell watcher (now 120s) switches
sound to the car. Preview, Connect, Start shell, checklist
and Bank share this path; diagnostics show road-port state
and which route connected.

## 0.42.0.158-research — 2026-12-24

Shell over local hotspot: owner log proved Wi-Fi on with no
connection, hotspot started OK, wireless debugging on and
paired, yet adbd mDNS discovery timed out (PORT_NOT_FOUND) —
adbd only advertises on the network that existed when it
started, and never re-advertised on the new hotspot interface.
Now AionLink restarts wireless debugging (adb_wifi_enabled
off/on, permission already granted for Bank mode) right after
the local hotspot starts or when a manual hotspot is already
up — never during car Wi-Fi Direct or connected Wi-Fi — with
a 50s binder wait and repeated discovery attempts, each
logged. If adbd still does not advertise over local-only
hotspot, the blocker text says plainly that connecting to
real Wi-Fi once is the reliable path. Preview, Connect,
Start shell and Bank share this path.

## 0.42.0.157-research — 2026-12-23

Shell blocker diagnosis: hotspot started OK but the shell
binder timed out, and no log said why — ADB exec swallowed
every exception. Now every shell start logs Developer
options, adb_wifi_enabled value, pairing key state, adbd
mDNS discovery/connect result and the exact blocker
(wireless off / unpaired / port not found / binder timeout)
to diagnostics and the connect checklist. Manual hotspot AP
(wlan with IP while Wi-Fi switch OFF) no longer misread as
connected Wi-Fi. Unpaired blocker auto-opens the re-pair
flow on phone screens (Preview/Start/checklist), never
during car connect; checklist button becomes Pair shell.

## 0.42.0.156-research — 2026-12-23

Wi-Fi/hotspot root fix: build 155 counted any p2p interface
as a live car session, so with Wi-Fi on but no connection the
local hotspot never fired in Preview and the shell binder
timed out. State now comes from ConnectivityManager: real
Wi-Fi network = connected, p2p network with IPv4 = car
session, reservation/ap = hotspot; Wi-Fi off or
on-unconnected starts local hotspot, never during car
Wi-Fi Direct / connected Wi-Fi / hotspot. Every shell start
logs Wi-Fi switch/connected/IP/internet-validated, classifier
and hotspot result/failure reason (incl. 10s no-callback) to
diagnostics and the connect checklist. Preview, Connect,
Start shell and Bank ON all share this path.

## 0.42.0.155-research — 2026-12-23

Mini-app no longer pops over dashboard pages: Google home
mini-app only shows on Home (retry timers + Settings home-map
toggle re-showed Maps over Settings), every page switch hides
mini-apps, parked surface shrinks 1x1 off-screen (SurfaceView
alpha/translation alone did not hide it in Preview); restore
on return, Preview + car. Wi-Fi on but no connection now
counts as no Wi-Fi: shell start uses local hotspot fallback
instead of binder timeout; real Wi-Fi, car Wi-Fi Direct and
running hotspot still skip hotspot. Checklist Wi-Fi row
shows on/no-connection state.

## 0.42.0.154-research — 2026-12-23

Touch family: first car entry auto-cycles PAUSED→RESUMED
(simulates exit/enter, max 5, logged) until UIBC touch
events arrive — no manual exit/enter for blue overlay.
Connect screen: live pending checklist (Bank, wireless
debugging, shell pairing, sound, Bluetooth/BLE, Wi-Fi,
Car touch) each with fix button, shown while connecting;
wait-ready gate unchanged. Notifications: banner shows
real app icon (initials fallback only); Clear all/badge/
read-aloud from 152 kept. Crash: Preview shell dialog
guarded against closed screen + dismissed on destroy,
YouTube dialogs guarded, identical crash upload deduped.

## 0.42.0.153-research — 2026-12-23

Light/dark fixed in Preview and car: WebView algorithmic
darkening disabled (Preview follows phone night mode, car
display does not — it repainted the light theme dark),
display mode persisted in native prefs shared by Preview
and car (localStorage is per-origin), color-scheme set.
All dashboard+phone settings audited in both Preview and
car paths (same page, same bridge, same prefs).

## 0.42.0.152-research — 2026-12-23

Notification Clear all works: rows hide and badge resets
immediately, each key cancelled individually plus cancel-all,
cleared keys suppressed if apps re-post them, listener rebind
requested if disconnected. Google-home music card is now the
same card as OSM (art, source chip, progress, times, play
state) in the strip below the map; google-home chrome
self-heals if lost on mini-app return. All settings audited:
dead Auto-mute and Read-notifications-aloud toggles now work
(native mute setting + phone TTS), Settings resyncs language/
home-map on open, Bank/report labels refresh on resume.

## 0.42.0.151-research — 2026-12-23

Owner rule: WAIT everything ready before connecting.
Car connect and Preview gate on shell running + wireless
debugging + pairing + sound route, showing each waiting
step; Bank ON turns OFF first; only then BLE/P2P/video
(Preview: dashboard). Not ready = held, no late shell
start after video. Safety: shell ready late still switches
sound to shell/car, route transitions logged.

## 0.42.0.150-research — 2026-12-23

Blue overlay root fix: car declares uibc_encrypted=true but
M4 reply omitted it (reference echoes it; car sink logs
"Source do not support uibc encprted"), so touch layer could
stay disabled with video playing. M4 now echoes it; UIBC raw
bytes/decrypt failures in diagnostics. Shell start no longer
starts hotspot while car Wi-Fi Direct is up (no "Turn off
Wi-Fi Direct?" popup). Stale "not paired" shell label fixed.

## 0.42.0.149-research — 2026-12-23

Blue transparent overlay / touch dead on connect (Dashboard,
Lite and Mirror): re-send app RESUMED handshake on car
foreground and once if no UIBC touch events 4s after video
start, with handshake state in diagnostics. UIBC server now
accepts reconnects instead of one connection per session.
Declared touch frame recorded in every mode.

## 0.42.0.148-research — 2026-12-23

Preview works like Connect car, without the car: same shell
check/start sequence (setup popup + Developer options button),
dashboard, mini-apps with keep-alive, music/Google home.
Only BLE/Wi-Fi Direct/video-to-car are skipped. Preview mode
logged in diagnostics. Start shell button, Connect and Preview
share one pre-check: Bank mode, Developer options, Wireless
debugging, hotspot/Wi-Fi, binder wait, pairing hint, popup.

## 0.42.0.147-research — 2026-12-23

Hotspot/shell sequence: shell starts first (single-flight, no
concurrent retries), local hotspot released before car Wi-Fi
Direct connect — no "turn off Mobile Hotspot?" fight, no binder
timeout x4. Mini-app screen-off like Android Auto: while car
connected and phone screen off, only the mini display is kept
awake (partial wake lock + per-display wake/userActivity);
phone screen stays asleep. Released on disconnect. Screen
state logged in diagnostics (KEEP line).

## 0.42.0.146-research — 2026-12-23

Mini-app touch after launch / leave-and-return stuck fix: the
service holds one mini display, so opening another app released
the first and returning touched a dead display. Re-show now
re-asks the service (reuse + refocus, or recreate), launch is
repeated once to give input focus, and touch injection result
is logged in diagnostics. Shell start check: if Developer
options or Wireless debugging is off, a popup explains the
steps with an Open Developer options button instead of a
silent retry loop.

## 0.42.0.145-research — 2026-12-23

Mini-app launch -12 retry: when the shell-context launch is
refused ("package=android does not belong to uid=2000"), retry
once through the shell-identity context, then the activity-task
manager; the launch path used is logged in diagnostics. Same
app at same size reuses its existing display instead of
creating a new one each open. Google home music card: iOS
frosted-glass style, long titles ellipsize and never cover
the controls.

## 0.42.0.144-research — 2026-12-23

Semi-auto report upload: Save diagnostics also uploads the same
anonymized log to reports.bunthoeurn-dim.site; a crash saves a
report that uploads on next start. Queue retries when offline.
Advanced-options toggle (default ON) disables uploading.
No location or personal data beyond existing diagnostics.

## 0.42.0.143-research — 2026-12-22 (merged to main)

Embedded AionLink shell merged to main: notification pairing,
own shell service for sound/mini-apps, Bank mode (wireless
debugging only, developer options stay on), hotspot fallback
when no Wi-Fi, Dashboard-only shell pre-check (Lite no
shell/share, Mirror share only), notification logos, home
rail focus and Google home-map retry.

## 0.42.0.142-research — 2026-12-22 (branch embedded-shell)

Home rail focused on launch; Google home map retries instead of
flipping to OSM, Back to Home restores it.

## 0.42.0.141-research — 2026-12-22 (branch embedded-shell)

Removed manual pairing port/code UI.

## 0.42.0.140-research — 2026-12-22 (branch embedded-shell)

Notification groups show real app logo; alert Open button removed.

## 0.42.0.139-research — 2026-12-22 (branch embedded-shell)

Shell pre-check Dashboard only; Lite/Mirror no shell,
Mirror keeps share-screen. Connect mode logging.

## 0.42.0.138-research — 2026-12-22 (branch embedded-shell)

Pre-connect shell check on Connect.

## 0.42.0.137-research — 2026-12-22 (branch embedded-shell)

README: embedded shell + Bank mode documented.

## 0.42.0.136-research — 2026-12-22 (branch embedded-shell)

Dead shell binder cleared via linkToDeath + ping;
fixes DeadObjectException mini-app -13.

## 0.42.0.135-research — 2026-12-22 (branch embedded-shell)

No Wi-Fi: local-only hotspot for shell start, released
after. General Android API.

## 0.42.0.134-research — 2026-12-22 (branch embedded-shell)

Bank mode only toggles wireless debugging; developer
options stay on so reconnect works.

## 0.42.0.133-research — 2026-12-22 (branch embedded-shell)

Blocked mini-app no longer leaves invisible overlay
blocking dashboard touches.

## 0.42.0.132-research — 2026-12-22 (branch embedded-shell)

Mini-app shell wording; notification bridge sends
source-app icon.

## 0.42.0.131-research — 2026-12-22 (branch embedded-shell)

Car connect auto-starts own shell with retries (no
Shizuku start); shell stops before Bank ON wireless
off; phone status precedence fix.

## 0.42.0.130-research — 2026-12-22 (branch embedded-shell)

Fix Media Phone tab blank after Local tab hid body.

## 0.42.0.129-research — 2026-12-22 (branch embedded-shell)

Shell status in phone status; app logo as large
icon in pairing notifications.

## 0.42.0.128-research — 2026-12-22 (branch embedded-shell)

Polish: Bank OFF auto-starts own shell (no Shizuku
redirect), shell wording in menus, app logo in
pairing notification.

## 0.42.0.127-research — 2026-12-21 (branch embedded-shell)

Own shell service counts as READY everywhere
(preview/mini-app/sound gates no longer demand Shizuku).

## 0.42.0.126-research — 2026-12-21 (branch embedded-shell)

Phase 3: sound + mini-apps prefer own shell service
(Shizuku fallback); Bank ON stops own shell service.

## 0.42.0.125-research — 2026-12-21 (branch embedded-shell)

Pass system context to shell service (sound -1 fix).

## 0.42.0.124-research — 2026-12-21 (branch embedded-shell)

Phase 2: own shell-uid service via app_process,
binder broadcast back to app, sound test through it.

## 0.42.0.123-research — 2026-12-21 (branch embedded-shell)

Pairing works; connect probe retries 5x with delay
after pairing (stream closed on first attempt).

## 0.42.0.122-research — 2026-12-21 (branch embedded-shell)

Pairing replicated from Shizuku AdbPairingService
pattern: foreground service, port in reply intent.

## 0.42.0.121-research — 2026-12-21 (branch embedded-shell)

Pairing code via service PendingIntent; pairing port
persisted so process death cannot lose it.

## 0.42.0.120-research — 2026-12-21 (branch embedded-shell)

Use libadb AdbMdns (own-host filtering) for pairing
port discovery; notification confirms code receipt.

## 0.42.0.119-research — 2026-12-21 (branch embedded-shell)

Detect pairing-code dialog via mDNS and re-notify
"Pairing code detected" ready for code entry.

## 0.42.0.118-research — 2026-12-21 (branch embedded-shell)

Pairing fix: Wi-Fi multicast lock for mDNS discovery,
receiver waits up to 30s for pairing port and updates
notification immediately (no stuck loading spinner).

## 0.42.0.117-research — 2026-12-21 (branch embedded-shell)

Shizuku-style pairing: tap Pair, Wireless debugging settings
open, pairing port auto-discovered via mDNS, 6-digit code
entered in the notification, then auto-connect + id probe.
Manual port+code kept as fallback.

## 0.42.0.116-research — 2026-12-21 (branch embedded-shell)

Embedded-shell spike phase 1: AionLink pairs itself with the
phone's wireless-debugging adbd (libadb-android + Conscrypt),
auto-connects, and runs `id` to prove shell uid without the
Shizuku app. Research: docs/EMBEDDED_SHELL_RESEARCH.md.
Not on main; Shizuku path unchanged.

## 0.42.0.115-research — 2026-12-21

Shizuku start on Bank OFF retries: the first START broadcast
could arrive before wireless debugging/adbd was ready and fail
silently, leaving a manual Start tap. The broadcast now
retries over ~16 s until the Shizuku binder answers.

## 0.42.0.114-research — 2026-12-21

Apps & Web grid scrolls: with many mini-apps added the tile grid
overflowed the fixed full-screen page with no scroll, so lower
apps were unreachable. The grid is now a flex child with
overflow-y:auto and touch pan-y.

## 0.42.0.113-research — 2026-12-21

Bank mode no longer flips ON when there was no car session:
stop() is also called on app switch/background and idle Stop,
and flipping Bank ON there turned wireless debugging off and
killed Shizuku whenever AionLink was opened or left
(owner screen recording). Bank ON now only follows a real
car session ending.

## 0.42.0.112-research — 2026-12-21

AionLink now starts Shizuku itself: Bank OFF (manual) and car
connect send Shizuku's automation START broadcast
(ManualStartReceiver) after turning wireless debugging on.
Start on boot does not restart Shizuku on a wireless-debugging
toggle (owner-verified on build 111). Bank ON still stops
Shizuku so ABA Mobile allows; manual dynamic override unchanged.

## 0.42.0.111-research — 2026-12-21

Bank mode final form, owner-verified: ABA Mobile detects the
running Shizuku server itself as screen sharing (blocks with
Shizuku running even after AionLink force-stop; works once
Shizuku stops). Bank ON therefore turns wireless debugging off,
stopping Shizuku; car connect turns wireless debugging back on
and Shizuku auto-starts (Start on boot ON). Automatic/manual
dynamic control unchanged. Build 110's keep-wireless-on state
kept Shizuku alive but ABA still blocked.

## 0.42.0.110-research — 2026-12-21

Bank mode correction: ON no longer turns wireless debugging off
(that stopped adbd and killed the running Shizuku — owner-verified
on build 109). Bank ON is now developer options + USB debugging
off, wireless debugging on, nothing shared; ABA Mobile allows
that state (owner-verified). Automatic on/off and manual dynamic
override unchanged.

## 0.42.0.109-research — 2026-12-20

Bank mode is automatic: ON by default (debugging/developer options
off, so ABA Mobile sees a clean phone while the already-running
Shizuku stays alive), OFF automatically when the car connects
(wireless debugging back on, USB stays off), and back ON when the
car disconnects, after sharing surfaces close. A manual tap is a
dynamic override that holds until the next car connect/disconnect.
Bank state is read back from real settings and writes are verified.

## 0.42.0.108-research — 2026-12-20

Shizuku sound A/V sync: audio PTS is shifted 150 ms earlier to
compensate capture-path age (sink buffer, mix, pipe) that read-time
stamping ignored, and the sink buffer returns to max(min, 8192)
instead of double. Build 107 car test: sound worked with no share
ask, small sync offset reported; connection drops were receiver
network loss, not an app crash. Sync offset needs car tuning. Mini-app keep-awake no longer pokes
the power manager every second (that woke the locked phone
screen); a partial wake lock keeps CPU/process alive while the
phone screen sleeps and the mini-app keeps running. Keep-alive is
granted only to car-connected mini-apps (not phone previews) and
is released on disconnect/close, including close-during-create.

## 0.42.0.107-research — 2026-12-20

Shizuku sound: verify startRecording() actually entered the recording
state (new -7 failure with diagnostics instead of a bare AUDIO_IN_FIN),
writer thread records sink read errors, pipe EOF is enriched with the
service error, and closing a capture no longer races its own EOF into
a spurious failure. Diagnostics export carries the last Shizuku sound
error. Verified on device 2026-12-20: sound test OK, 245 frames
captured; car test same evening: Shizuku sound started with no
share-screen ask and captured peaks.

## 0.42.0.106-research — 2026-12-20

Shizuku sound sink now presents shell attribution (build 105 identity
swap was a no-op); distinct Shizuku service tags for sound/mini-app/
Bank mode; Bank-mode bind unbinds; sound-test failure message is no
longer overwritten; pipe fd no longer leaked on failed starts.
On-device test 2026-12-20: start() succeeded (shell-attribution sink
created, fixing build 105's failure) but capture ended AUDIO_IN_FIN;
fixed in build 107.

## 0.42.0.105-research — 2026-12-20

Sound shell identity attribution fix.

## 0.42.0.104-research — 2026-12-20

Stealth (renamed) Shizuku support.

## 0.42.0.103-research — 2026-12-20

Sound RECORD_AUDIO grant, mini-app size-change recreate.

## 0.42.0.102-research — 2026-12-20

Locked-phone mini-app wake fix.

## 0.42.0.101-research — 2026-12-20

Bank mode button, Shizuku sound shell context.

## 0.42.0.100-research — 2026-12-20

Fix Shizuku sound start (addMixRule), exact error in diagnostics.

## 0.42.0.99-research — 2026-12-19

Rail touch in car, mini-app stays awake when phone locked.

## 0.42.0.98-research — 2026-12-19

Modal mini-app picker, black band fix, close mini-app.

## 0.42.0.97-research — 2026-12-19

Picker design A frosted grid; hide system and non-resizable apps.

## 0.42.0.96-research — 2026-12-19

Real app logos, pin mini-apps to rail, drag to reorder.

## 0.42.0.95-research — 2026-12-19

Dynamic mini-apps: scan phone apps, pick favorites in Apps. Music thumbnail on Google home.

## 0.42.0.94-research — 2026-12-19

GNav bottom box hidden, Google home uses OSM template cards, mini-apps landscape-locked.

## 0.42.0.93-research — 2026-12-19

Hidden mini-apps park off-screen: no touch blocking, no black card.

## 0.42.0.92-research — 2026-12-19

Mini-app box sized exactly to its area (fitted layout, no oversize
scaled surface): fixes black box and blocked touches around it.

## 0.42.0.91-research — 2026-12-19

Mini-app events now in diagnostics export. Car: mini-app forced to
front, car touch routed straight to it.

## 0.42.0.90-research — 2026-12-19

Settings: Home map OpenStreetMap/Google choice. Google home waits for
a ready screen size (black-box fix). ReVanced back beside the left
menu. Maps and YouTube mini-apps stay alive hidden, no reload on return.

## 0.42.0.89-research — 2026-12-19

Home map choice saved on the phone and restored on Home. Google home:
map and strip as separate sections, no rail background, no card
backgrounds, music controls on the strip. ReVanced YouTube takes the
full stage including over the left menu.

## 0.42.0.88-research — 2026-12-19

Home map toggle: OpenStreetMap or Google Maps mini-app with small
weather/music/clock cards in a strip under the map. Shizuku checked
first; without it Home stays OpenStreetMap and Nav uses web GNav.
New Apps tile: YouTube app (ReVanced) mini-app, hint if not installed.

## 0.42.0.87-research — 2026-12-19

Google Maps mini-app replaces GNav, with the left menu visible.

- The Nav screen and the Google Maps app tile now open the real Google Maps app embedded in the dashboard stage, like YouTube — rail menu stays on the left, in preview and in the car. The GNav web view is retired.
- Touch is injected through Shizuku as real input: live, multi-finger (pinch works), no gesture replay lag.
- Preview hides the phone status bar (Wi-Fi/battery icons) over the dashboard.
- Needs Shizuku running + granted and Car touch on, as before.

## 0.42.0.86-research — 2026-12-19

Mini-app works — now fit the screen and live touch.

- Build 85 proved it: real Google Maps inside the dashboard preview. This build centers the car-shaped mini-app screen on the phone (no black strip on the right).
- Touch is live now: drag and pinch follow your finger instead of landing when you lift it.
- Same preview test, then the same tile in the car.

## 0.42.0.85-research — 2026-12-19

Mini-app: fix the launch argument order for Android 17.

- Build 84 created the screen as shell, but the launch put its arguments in the wrong slots for Android 17's newer hidden signature. Now each slot is filled by type, so it matches whatever signature the phone has.
- Same preview test: Preview the dashboard → Apps & Web → Google Maps app (Shizuku running + granted, Car touch on).

## 0.42.0.84-research — 2026-12-19

Mini-app: create the screen as shell too.

- Build 83's exact error: "packageName must match the owner uid" — Android would not create the trusted screen wearing AionLink's name while running as shell. The screen is now created as shell, matching the shell launch from build 83.
- Same preview test: Preview the dashboard → Apps & Web → Google Maps app (Shizuku running + granted, Car touch on). Screenshot the status line if it still refuses.

## 0.42.0.83-research — 2026-12-19

Mini-app: launch Maps as shell.

- Build 82 created the trusted screen but Android refused the launch (code -12): it was launched wearing AionLink's name. Now the Shizuku service launches as the shell itself, the way scrcpy does, with a second hidden-API route behind it.
- If both routes refuse, the status line shows Android's exact reason — screenshot it for Muse.
- Same preview test: Preview the dashboard → Apps & Web → Google Maps app (Shizuku running + granted, Car touch on).

## 0.42.0.82-research — 2026-12-18

Mini-app fix: Google Maps via Shizuku (build 81 was refused by Android).

- Build 81's Maps tile showed the dashboard with a stuck layer: Android does not let a normal app launch another app on a screen it created. Now the Shizuku service creates a trusted screen and launches Maps onto it — the same way scrcpy's new-display mode works.
- Test in preview first: Preview the dashboard → Apps & Web → Google Maps app. Shizuku must be installed, started, and granted (turn on the Shizuku sound toggle once). If it is not ready, the tile now says why and leaves the dashboard touchable.
- In the car the same tile opens Maps on the car screen; the dashboard detaches while Maps is up and returns with the ‹ Dashboard pill. Touch needs Car touch accessibility on, and lands when you lift your finger.

## 0.42.0.81-research — 2026-12-18

Mini-app test: the real Google Maps app on the dashboard screen.

- Apps & Web gains a "Google Maps app" tile. It launches the installed Google Maps onto AionLink's own screen (the car display, or the preview's copy of it) — a real app inside the dashboard, like a super-app page. A small "‹ Dashboard" pill returns.
- Test it without the car: "Preview the dashboard on this phone" → Apps & Web → Google Maps app. Touch (tap, drag, pinch) is replayed through the Car touch accessibility service, the same path car touches take, so Car touch must be on.
- Honest limits: some apps refuse a second screen or show black; typing inside Maps uses whatever keyboard Android puts on that screen, not the car keyboard. If Maps refuses, the preview says so on screen.

## 0.42.0.80-research — 2026-12-18

Optional Shizuku sound route, designed with the owner the same evening:

- New setting "Sound via Shizuku". When Shizuku is installed, running and allowed, turning it on removes the share-screen ask for sound (mirror still asks, for the picture). If Shizuku is missing or stopped, the setting shows a hint and connections keep working exactly as before.
- Two saved choices while it is on: ALL phone sounds to the car with the phone silent, or only chosen apps (pick from a list, e.g. YouTube Music) to the car while everything else keeps playing on the phone speaker. No echo either way — the sound is rerouted, not copied, so the phone is not volume-muted.
- If Shizuku sound cannot start mid-connection, the session falls back by itself: share-screen capture if a grant is held, otherwise Bluetooth.
- Diagnostics export now records the sound-route setting, mode, chosen-app count and Shizuku state.

## 0.42.0.79-research — 2026-12-18

One-line fix, found from the build-78 car test the same evening:

- Dashboard sound really comes through AionLink now. Build 77 restored the share ask and the grant, but the capture itself still only started in Mirror mode — so a granted Dashboard session played through Bluetooth and the phone never muted. Capture now starts in Dashboard too, and the phone mutes completely while it flows.

## 0.42.0.78-research — 2026-12-18

Five fixes from the build-76 car test, each checked before building:

- Place names on the Home map from further out: major places from zoom 12, shop/building names from zoom 14 (was 13/15, so at driving zoom almost nothing showed). The names were in the map data all along — verified in a real Phnom Penh tile.
- Nearby Places works again: the old places service (Overpass) refuses or times out from this app, so categories now query Nominatim inside a box around the GPS fix — the same service the name search uses, verified answering in about a second.
- Voice control works: the car screen's browser has no speech recognition, so the phone listens instead (Android SpeechRecognizer, English or Khmer by dashboard language) and the command runs on the car screen. Tap the mic, speak, done.
- Light mode is light everywhere: the side menu, sub-screens, Media, Phone, Weather and call screens stayed black with dark text; they now follow the light skin like the rest.
- A keyboard on the car screen: tap any search box (Home, GNav, Nearby, Radio, web address) and a Gboard-style keyboard with big keys slides up on the car display — English and Khmer layouts, numbers row. No typing on the phone while driving.

## 0.42.0.77-research — 2026-12-18

Owner's reversal of the build-76 sound choice, same evening it was tested:

- Dashboard asks for screen share again, on every connection, and its sound comes through AionLink capture instead of Bluetooth. Android still cancels the permission when a session ends, so the dialog returns on each reconnect — that trade is now chosen knowingly, in return for the phone staying silent.
- Mirror asks fresh on every connection too: a grant prepared earlier and never used no longer lets it connect silently — the held grant is released when a new connection starts, so the system dialog always appears.
- Phone muted completely in Dashboard and Mirror (media, notification, ring, system; alarm and calls untouched), restored on disconnect. The one exception: if the dashboard share is declined, sound falls back to Bluetooth and the phone is not muted, because Bluetooth follows the phone volume and muting would silence the car.
- A grant answered late still joins a running dashboard stream mid-session, as before build 76.
- Everything else from build 76 stays: pill removed, ADiGO clearance, POI labels, pinch zoom, blue-dot follow, kids-video fallback, load-more, queue walk, mode lock, diagnostics.

## 0.42.0.76-research — 2026-12-16

Ten fixes from Naomi's build-75 test report and her 2026-12-16 photo/notes:

- Dashboard sound is Bluetooth now (her choice): the dashboard never asks for the screen-share dialog on reconnect — that ask was only for capture audio. Mirror still asks (it needs the grant for video + sound); Lite never did. Pair the phone's Bluetooth media to the car for dashboard sound.
- AionLink's back/home pill is removed — the car's own ADiGO pill already does back/close. The dashboard moves clear of the ADiGO pill on the car screen: rail icons start below it, sub-screens and the Home search pill drop under it. Phone/web preview unchanged.
- Shop and building names on the Home map: POI labels (shops, restaurants, places) added to both map styles, zoom-gated — major places from z13, everything named from z15, Latin + Khmer names like the place labels.
- Two-finger zoom works: the car always sent both fingers, but the dashboard injection forwarded only the first. All pointers now reach the dashboard as real multi-touch (live pinch on the Home map and GNav); mirror replays a pinch as a two-stroke gesture when the last finger lifts.
- Blue dot no longer gets lost while driving: follow used to pause silently on any map drag/rotate and never resume. The pause is now visible (centre button dims) and follow resumes by itself 15 s after the last map touch. A stale GPS fix greys the dot instead of freezing it blue.
- Kids videos get a third chance: extractor, then WEB, then the ANDROID client. Every fallback outcome is logged to the diagnostics export, so the next test shows which client refused and how. Honest limit: the ANDROID client could not be verified from the sandbox (HTTP 400 on every video from this egress); her phone decides.
- Suggestions load more: the load-more seed walks back through the list for a video whose details load (a made-for-kids last item used to kill it silently), and dead seeds are remembered for the chain.
- Phone-queue tap: the Next/Prev walk tracks its own position instead of re-deriving it from a session that won't say its row — the first step used to land and the walk still aborted with a toast.
- Phone muted completely in Mirror and Lite: media, notification, ring and system streams to zero (alarm and calls untouched), restored on disconnect, crash-safe. The dashboard never mutes — Bluetooth sound follows the phone volume.
- Mode locked while connected: the other projection modes are disabled until disconnect.
- Diagnostics identify themselves: GPS fix state (toggle, providers, fix age), local-music last error + current track, dashboard display mode, and the fallback log join the export.

## 0.42.0.75-research — 2026-12-06

Display mode for the car dashboard — Light / Dark / System, in Settings (replacing the dead Day skin toggle):

- Light skin: the whole dashboard re-skins through the same CSS variables (panels, cards, text, rail, Settings, Media, Radio, Phone, Weather, Nearby, notifications). Dark stays the default — today's Night Map. The choice is saved with the other dashboard prefs and applies instantly, no reconnect needed.
- System follows the phone: it watches the phone's light/dark setting and switches live, map included.
- The map goes light too: a light MapLibre style (style-light.json, same 48 layers and ids as the dark style, colours flipped) switches with the theme, and the Road/Satellite/Both choice survives the switch. GNav's Google embed can't be re-themed, so it stays as Google serves it.
- Careful bits: the switch never happens mid-navigation (a style reload would drop the live route line) — the UI switches at once and the map follows when the trip ends. Accent colours keep their hues; accent text uses the deep shade on light surfaces. The dark chips that sit over photos or Google's map (weather forecast rows, GNav sheet) stay dark with light text.
- Honest limit: System mode relies on the WebView reporting the phone's theme — if her Samsung reports it differently, System will sit on one skin; the car test decides.

## 0.42.0.74-research — 2026-12-06

Four YouTube fixes from Naomi's car test of build 73, plus two diagnostics items from that test's export:

- Kid videos play: the extractor's VisionOS client refuses made-for-kids videos (reproduced live — Cocomelon and Baby Shark both UNPLAYABLE, a normal video fine). When the extractor refuses a video, the app now retries it with a full WEB player response (description, counts and streams from the same call) — the fallback only runs for videos that already fail, so it cannot break anything that plays today. Honest limit: the WEB client could not be verified from the sandbox (YouTube gates WEB-family player calls from this machine even for a normal video), so the car test decides whether it works on her phone; related videos stay empty for a fallback video until the `next` fetch is added.
- Pill Next/Prev no longer die at the ends: Next at the end of a list loads the next batch instead of stopping (and plays its first item), Prev on the first video of a session stays a real dead end — and the pill's buttons now grey out when there is nothing in that direction (the bridge reports hasNext/hasPrev). The pill log also records hasNext/hasPrev, so the next export shows what the pill saw.
- Endless Up Next: scrolling to the bottom of the queue loads the next batch — the last video's related list, re-ranked with the local watch history, minus anything already shown — and the scroll position is kept, so the user stays put. A batch that adds nothing new marks the chain exhausted until a new video plays.
- In-player Next/Prev: the PlayerView's own controller buttons now work — they were hidden by media3 for a single-item player, so the screen forces them visible when the session can step that way and wires them to the session's Next/Prev (re-applied on every state change, since the controller re-hides them on timeline updates).
- Pill log keeps 30 lines (was 10 — the YouTube moment scrolled out of the window before the export was taken) and the phone source is now labelled "phone" in the log instead of "".
- Car touch reminder: app updates silently switch the Car touch accessibility service off, so the first launch on a new version now asks once — a dialog with a button straight to Accessibility settings — when the service is off. A dismissed prompt never nags twice for the same build (the home screen's Car touch setup row still shows the missing step).

## 0.42.0.73-research — 2026-12-06

Six fixes from Naomi's car test of build 72:

- Home pill vs YouTube: the pill's wiring reads correct, so the build adds proof instead of another guess — every pill decision change (which source won, and the YouTube/phone states behind it) is now logged to the diagnostics export, and one bad bridge read can no longer freeze the pill (the render is wrapped, so a throw is logged instead of killing the 1 s poll until the next page load). The next car test shows exactly where the pill breaks, if it still does.
- Wi-Fi prompt: when the Wi-Fi gate blocks a connection, the app now asks — a dialog with "Turn on Wi-Fi" on the home screen, and a notification if the app is in the background (re-asked on resume, once per blocked connection, cleared when answered).
- Entire-screen-only share: dashboard and mirror now ask the system for the whole display directly (Android 14+), so the share dialog offers entire screen only — no more "single app" choice, and the notice no longer tells her to pick it.
- Phone mute: the muted volume is now saved synchronously (like brightness and rotation), so a session that ends with the process still restores the volume on the next start; the home screen also shows "phone is muted now for this session" while the mute is active.
- Local music: the library now drops recordings and voice chats by path (WhatsApp voice notes, Recordings, Voice Recorder, call recordings — Samsung flags them IS_MUSIC=1, so the old filter let them in); album covers decode sampled to ~1024 px so a huge embedded cover can't crash the app; and when the audio permission was declined, the button opens the app's settings page instead of re-asking a dialog that will never show again.
- Map blue dot: geolocation is now explicitly enabled on the GNav WebView, the app asks for the location permission once when the dashboard opens, and the location feed re-reads the last-known fix so the launch shows the current location at once instead of waiting for the first live fix.

## 0.42.0.72-research — 2026-12-02

- Local music: the dashboard now plays audio files actually on the phone (MP3/FLAC in Music/Downloads) through its own player, fully offline. The Media screen lists the phone's audio library (title, artist, album, duration) with real transport, repeat and shuffle — the player's own modes, always readable.
- Phone / Local switcher: the Media screen has a Phone | Local source switcher at the top. The Home pill shows whichever source owns the sound, labelled "Phone — [track]" vs "Local — [track]". One source at a time (now four: phone session, radio stream, YouTube, local) — tapping Local pauses the phone session and starts/resumes local; tapping Phone pauses local and resumes the phone session. Each side remembers its place (track + position), and the last chosen source + last local track/position survive reloads.
- Honest limits: local music plays only real audio files on the phone — it cannot play other apps' offline downloads (Spotify/YouTube Music downloads are locked inside those apps). Files without embedded art show the track-initial tile, never a borrowed cover. Permission is asked once, with a clear in-app explanation and an honest empty state when denied or when no files exist.
- Lite share fix: in Lite mode the home screen no longer shows the "Prepare audio via AionLink (optional)" button or its hint — Lite needs no capture at all, its sound comes from the bridge. The share notice now also names the mode ("Dashboard mode" / "Mirror mode") so it is clear why the app is asking. The share gate itself is unchanged — it already never fires for Lite.

## 0.42.0.71-research — 2026-12-01

- Home pill vs YouTube: the pill now reflects and controls YouTube while a video plays — the YouTube session reports play/pause state (including playWhenReady and ended) to the page, so the pill shows the video with live progress, and Play/Pause/Next/Prev on it drive the video. Starting phone music or radio stops YouTube, and vice versa.
- Share-then-connect gate: the app now asks for screen share FIRST and waits until the share choice is finished (granted, declined, or a 120 s timeout) before starting the connection — one prompt per connection, never a loop. When the gate requested the share, the share stops automatically when the car connection drops.
- Wi-Fi gate: the app checks Wi-Fi before any connect work (connecting to the car needs direct Wi-Fi) and says so plainly on the connection screen when Wi-Fi is off, with a way to open Wi-Fi settings.
- Map + speed while driving: location now comes from GPS and network together (freshest fix wins), the car-mode service runs as a location foreground service so updates keep flowing while driving, and the page stays put with no fix (speed shows -- instead of jumping home).

## 0.42.0.70-research — 2026-12-01 (merged to main — PR #1, merge commit 5fd2683)

First release from main since build 58. It brings the whole `feature/native-youtube` line (builds 57–70) onto main: the native YouTube screen and the Night Map dashboard, both tested in the car build by build. The detailed per-build notes for 57–68 follow below; builds 69–70 are covered here (no separate per-build sections were written for them).

- Native YouTube, inside the dashboard — search, Trending, DASH-first playback, quality / speed / subtitles, background audio that keeps playing across menus, and the Home pill driving YouTube like music and radio, one source at a time.
- Night Map dashboard — Ferrostar Home with live navigation, GNav (real Google Maps in its own view), dynamic screen fit (Settings → "Screen fit": Fit screen / Current screen), session persistence, and a notification banner on new arrivals.
- Dashboard audio fix — sound now follows the MediaProjection grant whether you pick "single app" or "entire screen", or share the screen before connecting; the share also stops automatically on disconnect.
- Music page redesign — big now-playing card, "Next composition" and "Up next" queue, with real repeat and shuffle through the bridge.
- English / Khmer toggle — Settings → Language, English is the default, Khmer only on your pick, with the Khmer font bundled so it renders on the car screen.
- YouTube Home rebuilt to the approved mockup grid — cards with duration / LIVE badges, channel avatar + title + channel below each thumbnail, category chips on top, bottom tab bar, plus the new Shorts viewer.
- Honest note: the swipe-to-fullscreen crash fix is hardened (the switch now waits until your finger leaves the screen), but its true root cause is still unproven without a logcat — if it crashes again, a logcat taken right after the crash would settle it.


## 0.42.0.68-research — 2026-11-30 (merged to main 2026-12-01 — PR #1)

- Fix 1 — Dashboard mode carries no audio or voice from phone to car (Naomi, build 67, voice call): the "two options" are Android's own MediaProjection chooser ("single app" / "entire screen"), and the connection legitimately starts before she picks — the car drives PLAY timing and the dialog is async, so there is no mode-picker race to fix. The bug is that audio never follows the grant, in all three cases she tried. Root causes, found by reading the code: (A1) LATE GRANT — `ProjectionSession.play()` created `TsRtpStreamer(send, audio = withAudio)`, where `withAudio` is false until the grant exists at PLAY time; `TsRtpStreamer.onAudioFrame` silently drops every frame when created with `audio=false`, and `pmt()` omits the AAC stream entry. Build 66's `onCaptureGranted()` then started AudioCapture into that streamer and muted the phone — capture ran, phone muted, car heard nothing (the PMT never advertised AAC). (A2) PRE-SHARE DESTROYED AT AUTH — `ProjectionSession.onAuthenticated()` calls `stop(null)` (the only null-reason caller; all real session ends pass a non-null reason), and `stop()` called `ProjectionService.stop(context)` unconditionally, destroying a pre-started share; then `MainActivity.requestCaptureIfNeeded()` read `ProjectionService.projection != null` — stale/non-null after the async service stop, or consumed by a previous stream — so `captureNeeded()` returned false, no fresh prompt, PLAY found no grant, and the stream had no AAC. Fixes: new pure `streamerAudioRequested()` (`CapturePolicy.kt`) — AAC requested AND (bridge OR permission) — so the streamer is audio-capable from PLAY even before the grant lands (a silent AAC PID with no frames yet is harmless); `play()` creates the streamer with it instead of `withAudio`; `stop()` only stops the service when `reason != null`, so a pre-started share survives auth and PLAY takes it, while every real session end still stops the share; `requestCaptureIfNeeded()` uses `ProjectionService.captureReady` (`projection != null && !consumed`) instead of `projection != null`, so a consumed/stale projection no longer suppresses the prompt. A "Choose Entire screen" hint was added to the capture guide and notification (single-app share captures only that app's sound; entire-screen captures all playback audio). Voice-call audio (USAGE_VOICE_COMMUNICATION) is not capturable by third-party apps — a platform limit, not a bug in this build. Verified: JVM (2 new `streamerAudioRequested` tests) + the ordering re-read against `TsRtpStreamer`/`ProjectionService`/`ProjectionSession`/`MainActivity`; the live result needs her car test in all three cases.
- Fix 2 — YouTube swipe fullscreen never fires (Naomi, build 67): build 67 attached `setOnTouchListener` to `exo_content_frame` and classified only on ACTION_UP, tested only as a pure function. Root cause, verified against the media3-ui 1.7.1 AAR (layouts are plain-text XML; bytecode via `javap`): `exo_content_frame` (`AspectRatioFrameLayout`) is never clickable — no `android:clickable` in `exo_player_view.xml`, PlayerView never calls setClickable/setOnClickListener/setOnTouchListener on it, and AspectRatioFrameLayout adds no touch handling. Android's `View.dispatchTouchEvent` only invokes an `OnTouchListener` on a clickable view, and even a clickable frame would lose the stream to its clickable surface child, which claims ACTION_DOWN first. Fix: new private `GesturePlayerView : PlayerView` in `YouTubeScreenView.kt`, overriding `dispatchTouchEvent` to feed every event to the gesture detector + swipe tracker before `super.dispatchTouchEvent` (sees every event before any child; all existing behaviour preserved); `attachPlayerGestures()` / `trackSwipe()` / `swipeDownX/Y` deleted. New pure `PlayerSwipeTracker` (`YouTubePlaybackPolicy.kt`, Android-free): fires the moment the drag crosses the threshold on MOVE, falls back to classifying on UP, resets on UP/CANCEL, exactly one swipe per gesture. This also revives tap/double-tap, which were fed from the same dead listener. Verified: JVM (5 new tracker tests — down→move→up through the actual tracker, not just the classifier) + the touch path traced from PlayerView down to the handler; the feel on a real touchscreen needs her phone test.
- New 3 — Music redesign port (web v0.8.0 → car): the redesigned Media screen was never ported — the car still showed the build-60 Media. Ported by merge, not wholesale replace (the car keeps its YouTube one-source integration staging lacks): big now-playing card (large album art, title/artist, waveform progress with elapsed/total + tap to seek, volume), "Next composition" cards (next two queue tracks with play buttons), "Up next" ranked list (number, title, artist, duration, PLAYING marker, See all / Show less past 5), wired to the real bridge (getMedia/getQueue/transport/volume, one-source rules, radio banner). Repeat/shuffle are now REAL native bridge methods: `getRepeatMode/setRepeatMode/getShuffleMode/setShuffleMode` (`DashboardBridge.kt` + `CarInfoListener.setRepeatMode/setShuffleMode`) — the framework `PlaybackState` API does NOT exist (verified against platform android.jar API 35 and 36 and the androidx.media 1.7.0 AAR: no REPEAT_MODE_*/SHUFFLE_MODE_* constants, no ACTION_SET_REPEAT_MODE, no getRepeatMode(), no TransportControls.setRepeatMode()), so writes go through the compat custom action (`android.support.v4.media.session.action.SET_REPEAT_MODE` / `...SET_SHUFFLE_MODE`) via the framework controller's `sendCustomAction`, honored by MediaSessionCompat sessions (YT Music, Spotify, most music apps) and silently ignored by pure-framework sessions; reads are impossible (the compat token's extra binder isn't on a framework token), so the page shows the last mode the dashboard set (NONE until set, reset on session change) and greys the buttons out with no session or no support — never a faked state. Album art is now the LARGEST bitmap the session offers (was downscaled to 240px; now capped at 1024px on the longest side) plus the iTunes hi-res cover lookup for the exact track+artist (600px, exact match required, cached per track; the car's WebView reaches it — verified in the jsdom run, where the lookup degrades cleanly with no cover). Verified: jsdom harness `~/workspace/jsdom-test-61/build68-smoke.js` **32/32** (see below) + JVM (4 new DashboardBridgeData tests: largest art, art scale, repeat/shuffle cycle, English default).
- New 4 — Khmer toggle port (web v0.8.1 → car): Settings "Language" card, English/ខ្មែរ switch, live re-render, persisted choice, proper names stay English, Noto Sans Khmer bundled at `carhome/fonts/noto-sans-khmer.woff2` (+ OFL.txt) so Khmer renders on the car screen. English is the DEFAULT (fresh install / no saved choice → English; Khmer only on her explicit pick, then persisted — `resolveLanguage()` + JVM test). Khmer text is SMALLER to fit (her pick — keep names showing, not icons-only): rail labels, buttons, pills, queue rows and sub-titles shrink in `html[lang="km"]` rules; wrapping + taller line-height + pinned toggles stay as fallbacks. Two real bugs caught by the jsdom harness before delivery: (a) the i18n node walker cached once at first call, before the rail existed — the rail never translated; the car's walker is now incremental (re-walks every apply, adds only unseen nodes, never re-records an already-translated node as its own English source); (b) `setLang` walked BEFORE rebuilding, so rebuilt screens came out English — the car rebuilds first, then walks (staging's renderers call `t()` at render time, so its order works there; the car's use plain English strings). A saved Khmer choice now paints Khmer on first load, not only after a toggle (load-end repaint: rebuild, then walk-and-translate). Native YouTube chrome follows the same toggle: `refreshLanguage()` (called from `show()` and live from the dashboard switch via a new `DashboardBridge.onLanguageChanged` callback, posted to main by both hosts) re-texts the Search button, preset chips, Library chip, description toggle and the "Up next" header — but ONLY the five strings with an exact dictionary entry ("Search", "Show less", "Music", "News", "Up next"; pure `youtubeChrome()` in `DashboardBridgeData.kt`, JVM-tested); every other native string stays English, no translation invented. Verified: jsdom **32/32** (English default, Khmer switch repaints rail + headings live and persists via `setLanguage`, saved-Khmer first load paints Khmer with no toggle, track titles stay English, greyed-out buttons with no bridge support) + JVM (1 new `youtubeChrome` test) + `node --check` clean on the extracted page script.
- Verified: JVM **150/150 locally** (138 build-67 + 12 new: 2 streamerAudioRequested, 5 PlayerSwipeTracker, 4 DashboardBridgeData incl. largest art / art scale / repeat-shuffle cycle / English default, 1 youtubeChrome); the 10 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (only the pre-existing `calculateSignalLevel` deprecation warning); hosts compile shows only the pre-existing sandbox errors — 261 vs a 258 baseline re-run on the build-67 commit in a clean worktree (the +3 are the same lifecycle-supertype gap firing at one new `runOnUiThread` call site in `AppsPreviewActivity`; zero errors in `DashboardBridge.kt` / `YouTubeScreenView.kt` / `DashboardBridgeData.kt`, zero at any edited line for any other reason; CI is the definitive compile proof). jsdom harness `~/workspace/jsdom-test-61/build68-smoke.js` **32/32**, 0 page errors (media renders, repeat off→all→one with badge, shuffle on, queue tap passes `(index, currentHint)`, Khmer live + first-load, honest grey-out). Still needs Naomi's phone/car test — that is the proof for: Dashboard audio in all three cases (single-app share, entire-screen share, pre-started share), swipe up/down on a real touchscreen, repeat/shuffle against YT Music, and Khmer fit on the car screen. That test decides the merge to main. The Lady Gaga video playing with sound is STILL unconfirmed.

## 0.42.0.67-research — 2026-11-30 (merged to main 2026-12-01 — PR #1)

- Fix 1 — Home still cannot control YouTube + YouTube doesn't stop for music/radio (Naomi, build 66): audio focus was broken both ways despite build 64's claim. Root causes, found by reading the whole chain (session → bridge → page) instead of reproducing live: (A) the page's takeover was a ONE-SHOT edge (`phone starts && !phoneWasPlayingLastPoll`) behind a 1 s grace that re-armed on EVERY buffering flap — ExoPlayer's `isPlaying` goes false while a video re-buffers, so `ytStartAt` reset, and a phone start whose first poll landed inside a grace window was swallowed forever (`bmWasPlaying` was already true on the next poll, so the edge could never fire again). A phone start between polls, a swallowed edge, or a phone app ignoring the pause all left both sources playing. (B) There was NO native enforcement at all — the page's 1 s poll was the only thing that paused YouTube, and `playVideo()`'s one-shot `CarInfoListener.pause()` was the only thing that paused the phone. (C) The pill trusted the `ytOwned` flag unconditionally, so a paused video kept owning the pill while the phone actively played something else. (D) `CarInfoListener.refreshSessions()` picked the FIRST playing session with no package filter — the dashboard WebView's own `<audio>` element (Radio) surfaces its own media session while a stream plays, so `getMedia()` could report the stream as phone music. Fixes, in two layers that agree: native — new pure `YouTubeFocusGate` (`YouTubePlaybackPolicy.kt`): the video's start timestamp is set on a real start/resume and NEVER moves on buffering flaps; the phone's start is stamped only on a genuine false→true transition (a phone already playing at video start is stamped AT the start, so it never takes the sound back); a phone start after the video pauses YouTube once the 1 s grace has passed (a start inside the grace is deferred to the watchdog tick, never dropped); a phone that ignored the pause at video start gets it re-issued, bounded to twice, 2 s apart, per video; the gate is fed by the phone session's own state-change callback (`CarInfoListener.onPhonePlaybackStarted`, invoked from `publishMedia()` on a false→true transition) AND re-evaluated on the session's 1 s watchdog tick; every YouTube start (controller play, pill, screen) pauses the phone via the Player.Listener, and `play()` re-asserts the gate clock. Page — the takeover is now LEVEL-based after the grace (not one-shot), the "already playing at video start" exemption lapses the moment the phone goes idle (a later start is a genuine takeover), the video start is only re-captured for a different video or when YouTube doesn't own the sound (a buffering flap resuming the same video never re-arms the grace), and a paused video yields the pill to the phone while a re-buffering video keeps it — `ytNowPlaying()` now also returns `isBuffering` so the page can tell them apart. `chooseSessionIndex()` (`DashboardBridgeData.kt`) picks the first playing NON-OWN session (else the first non-own session), so the dashboard's own Radio stream is never read back as phone music. `ytCurrent()` is now the live state: a playing or buffering video always owns the pill/Media screen; a paused video owns them only while YouTube still owns the sound and the phone isn't playing something else. Verified with the exact conditions the build-64 harness missed: jsdom harness `~/workspace/jsdom-test-67/build67-smoke.js` **34/34** with REAL timing (phone reporting playing throughout, phone starting inside the grace, buffering flap mid-takeover, stale→idle→restart) + JVM **138/138 locally** (see below). Still needs her phone/car test — that is the proof for the live path (a real phone session + a real ExoPlayer).
- Fix 2 — YouTube Next does nothing even with "Up next" on screen (Naomi, build 66): the screen points the list at the playing video's RELATED videos, and the extractor's related list does NOT contain the current video itself — so the old `indexOfFirst { it.id == cur.id }` returned -1 and both the Next step and the transport's enabled state gave up. Fixes: pure `nextListIndex()`/`prevListIndex()` (`YouTubePlaybackPolicy.kt`) — a video not in the list steps Next to the list's FIRST item (that is what "Up next" means) and Prev to nothing; plus a pure `YouTubeNavStack` (ids only, cap 50) in the session, so Prev goes back to the video before this one and Next-after-Prev returns to it, and history steps work even after the video left the rendered list (the session remembers the last 100 played videos by id). `playNext()`/`playPrev()` try history first, then the list; `hasNext()`/`hasPrev()` drive the transport buttons from the same math; the page already called `ytNext()`/`ytPrev()` and toasted honestly on `false` ("No next video in this list") — that wiring was correct and is now exercised. Verified: JVM (not-in-list → Next=0 / Prev=null, advance/stop at the end, empty/single lists, nav-stack round-trip + forward-trail forgotten on a new video + same-video replay pushes nothing) + jsdom (pill Next calls `ytNext`; a refused Next shows the toast and only then).
- Fix 3 — YouTube fullscreen isn't full screen + duplicate exit (Naomi, build 66): `setFullscreen(true)` only filled the view's own StageOverlay rect (right of the rail, with the root's 20dp/16dp padding and the search bar + chips still above the player) — the rail stayed visible beside it. And THREE fullscreen controls existed: the PlayerView controller's own button (wired in build 64), the options-row "Fullscreen" button (enter-only) and the "Exit fullscreen" overlay button (exit-only). Fixes: the host now expands the view to the WHOLE display on fullscreen — the full stage (0, 0, stageW, stageH) in the car, the whole phone screen in the preview — derived from the last page rect (the YouTube rect is the standalone full-stage rect right of the rail, so the stage is x + w wide and h tall, same fit scale and origin); the view's own `relayout()` fullscreen branch also hides the header, chips, status and suggestions and zeroes the root padding, so nothing but the player shows; the back/home pill is hidden in the car while fullscreen and restored on exit; a fit() re-send while fullscreen re-applies the fullscreen rect instead of shrinking the view back; Android back exits fullscreen first (official-app behaviour) in both hosts; `hide()` exits fullscreen first so a hidden view never comes back fullscreen. Both custom buttons are deleted — the PlayerView controller's own fullscreen button is the ONE toggle (its icon is kept in step with the state via `setFullscreenButtonState`). Verified by the same fitted-box math as build 62's fix (at car size the fullscreen rect is the whole 1920×960 stage; exit restores the rail-side rect) + local compile; the visual result needs her phone/car test.
- New 4 — Swipe gestures on the player (Naomi, build 66): swipe UP in the middle of the player enters fullscreen; swipe DOWN in the middle of the screen while in fullscreen exits it. Implemented on the PlayerView's content frame (`R.id.exo_content_frame` — verified against the real media3-ui 1.7.1 AAR: PlayerView uses click listeners, not touch listeners, and PlayerControlView has no touch handling of its own, so the frame sees every surface tap while the controller's buttons and seek bar consume their own touches; the listener never consumes, so the controller's own tap-to-show still works). Pure `classifyPlayerSwipe()`: the swipe must start in the centre 20%–80% of the player both ways, travel at least 80dp, and be clearly vertical (vertical travel beats horizontal by 1.5×) — so a horizontal scrub, a tap, and the related-list scroll (outside the frame entirely) never read as a swipe. A brief "Swipe up for fullscreen" hint shows once, the first time a video plays (`YouTubeLibrary.swipeHintShown()` / `markSwipeHintShown()`, SharedPreferences — she sees it exactly once).
- New 5 — Double-tap seek, like the official app (Naomi, build 66): double-tap the LEFT side of the player seeks back 10 s, double-tap the RIGHT side seeks forward 10 s, with the on-screen "−10s" / "+10s" feedback fading out after a beat; a double-tap in the middle 20% toggles play/pause like a single tap. Pure `doubleTapZone()` (outer 40% each side seek, middle 20% centre) + `doubleTapSeekTarget()` (±10 s, clamped to [0, duration]). Single tap still toggles play/pause via `GestureDetector.onSingleTapConfirmed` — the detector's own double-tap timeout separates single from double, so a double-tap never also toggles. Verified: JVM (zones, clamping at 0 and at the duration, unknown duration) + the gesture wiring compile-verified; the feel on a real touchscreen needs her phone test.
- Verified: JVM unit tests **138/138 locally** (112 previous + 26 new: focus gate — phone-after-video pauses, start-inside-grace deferred, buffering flap doesn't re-arm, stale phone never pauses, ignored-pause retry bounded to 2, retry budget resets per video, stop-then-start is a new takeover, forget-on-end, no pause without a video; list index — not-in-list Next=0/Prev=null, advance/stop, empty/single; nav stack — round-trip, forward-trail forgotten, same-video replay, clear; gestures — swipe up/down/ignored cases, double-tap zones, seek clamping; session picking — playing non-own wins, own-only → null, paused fallback, all-own → null); the 10 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (only the pre-existing `calculateSignalLevel` deprecation warning; host files show only the pre-existing sandbox errors — missing lifecycle AARs, other Gradle modules not in the compile set, app `R` — none on the edited lines and none naming any build-67 symbol; CI is the definitive compile proof); jsdom harness `~/workspace/jsdom-test-67/build67-smoke.js` **34/34** (stale-phone pill ownership + transport, genuine takeover after a stale start, takeover inside the grace deferred, buffering flap, paused-video yield, playing-video ownership, Next success/refusal toast, pill hidden while YouTube is open), 0 page errors; `node --check` clean on the extracted page script. Two real bugs were caught by the local verification before delivery: (a) `playerGestureListener` was declared after the `init` block that uses it (kotlinc: "must be initialized") — moved before `init`; (b) the focus gate's retry budget leaked across videos (`noteYouTubeStarted` never reset it) — reset per video. Three more were caught while writing the harness: the page's stale exemption never lapsed (fixed: lapses on idle), the flap-resume re-captured the video start (fixed: only for a different video or when YouTube doesn't own the sound), and the yield fired during buffering (fixed: `isBuffering` in `ytNowPlaying()` + yield/ownership guards). Still needs Naomi's phone/car test — that is the proof for: Home pill driving YouTube while the phone session reports playing, YouTube stopping when phone music/radio starts (and the phone stopping when a video starts), Next/Prev through "Up next", true fullscreen with one toggle, swipe up/down, double-tap ±10 s with feedback. That test decides the merge to main. The Lady Gaga video playing with sound is STILL unconfirmed.

## 0.42.0.66-research — 2026-11-30 (merged to main 2026-12-01 — PR #1)

- Fix 1 — Back/close pill sits over the dashboard map (Naomi, build 65, car photo): the photographed `[X | ←]` pill is the CAR head unit's own floating back/close control, not AionLink's — decisive evidence: the identical pill appears in the pre-build-58 mirror-mode photo (build 58 changed AionLink's pill gravity, shape and glyphs, so a matching pill cannot be AionLink's), AionLink's overlay was a `TYPE_ACCESSIBILITY_OVERLAY` window added through the phone's `WindowManager` (default display = the phone, so it cannot appear on the car's virtual display in dashboard mode), and its `⌂` text glyph can never render as a thin X. What build 66 does anyway, so AionLink's own controls are never misplaced again: back/home move in-tree into `CarDashboardView` as a normal child view (`carButtonsPill`) — right edge, above the map controls (`END|BOTTOM`, rightMargin 16dp, bottomMargin 320dp; the literal bottom-right corner is the speed card's spot and the map controls stack above it to ~448px from the bottom), small, vector icons (`ic_car_back` / `ic_car_home` / `ic_car_close`, Material Icons paths) instead of text glyphs, press dims, and a × that hides it for the session; Back goes through the accessibility service's global back else the dashboard's own back handling, Home opens the car launcher else the dashboard Home. The system-overlay window path (`TouchInjectionService.showCarButtons()` / `hideCarButtons()`, plus its `ProjectionSession` calls) is deleted; mirror mode relies on the car's own pill plus the existing UIBC back-key path. The `homeOverlay` "⌂ Home" text becomes a vector icon + "Home" label for the same glyph reason. Elimination test for Naomi: if the `[X|←]` pill persists after build 66, it is definitively the car's (check the car's CarLink settings); AionLink cannot move it.
- Fix 2 — YouTube settings panel won't disappear + raw HTML description + "Paused" with a spinner (Naomi, build 65, car photo): (a) the stuck Speed/Audio panel is ExoPlayer's built-in PlayerView settings popup — a window-level `PopupWindow` that does not dismiss on gear re-tap or outside tap in the car. Verified against the real media3-ui 1.7.1 AAR: there is no public `setShowSettingsButton`, `displaySettingsWindow` is private, and the gear view id `exo_settings` exists. Build 65 only dismissed the custom `AlertDialog` pickers, which is why the panel survived. Fix: hide the gear button (`playerView.findViewById(androidx.media3.ui.R.id.exo_settings)?.visibility = GONE`) in `show()` and via `post{}` in init; Speed / quality / subtitles stay on the app's own `AlertDialog` buttons, which dismiss on choice, outside tap and back. (b) Description: YouTube sends HTML and the screen set it raw, so the car showed the markup (`<a href="https://www.youtube.com/hashtag/gmengz">#GMENGZ</a> …`). New pure `stripHtmlToPlainText()` in `YouTubePlaybackPolicy.kt` (tags dropped, `<br>`/`</p>` → newline, entities incl. numeric/hex decoded, whitespace collapsed; links keep only their visible text) applied to video and channel descriptions. (c) "Paused" with a loading spinner: `renderNowPlaying()` wrote "Paused" whenever `!isPlaying`, including while BUFFERING — and it creates a tap-play-twice loop, because tapping play while loading toggles `playWhenReady` true→false and pauses the player. New three-state status (Playing / "Loading…" when `YouTubeSession.isBuffering` / Paused). The background gate is unchanged and now test-pinned for the car: `carDashboardActive=true` + `appBackgrounded=true` → `mayAutoPlay()=true`, so a tapped video auto-plays in the car.
- Fix 3 — Car app icon is a plain blue square with a small "P" (Naomi, build 65, car photo): the car reads its icon from the phone's `appDetail()` response, NOT from the launcher icon resources. `ICON_PNG_BASE64` in `CarAppMessages.kt` decoded to a 48×48 PNG whose 2,304 pixels are all identical RGB (33,150,243) = #2196F3 — a flat blue square. Fix: replaced with a 48×48 Lanczos resize of the real logo (`docs/assets/aionlink-open-x.png`), 1,766 bytes, 472 distinct colours, centre pixel (16,98,119), visually verified as the A + road + car + link logo at 48×48; size kept at 48×48, the size the car's parser is proven to accept. The small "P" badge is the head unit's own and may remain. The launcher resources themselves were already correct (`mipmap-xxxhdpi/ic_launcher_foreground.png`, 432×432, same logo on navy).
- Fix 4 — Dashboard sound missing after reconnect + share stays on (Naomi, added while build 66 was in CI): after she disconnects, the phone's screen share stays ON, and on reconnect the dashboard connects fine but has NO sound; stopping the share and starting it again before connecting fixes it. Two root causes, both in the session lifecycle: (1) `stopStream()` closed the audio capture but never stopped `ProjectionService` — the MediaProjection stayed alive with its grant already consumed, so the next connection's `takeProjection()` returned null and dashboard audio never started (dashboard video needs no grant, so the picture worked). (2) The phone was muted for the session even without capture audio, and the car's Bluetooth audio follows the phone's media volume — so the car was silent, not just missing AionLink audio. Fixes: `ProjectionSession.stop()` stops the `ProjectionService` unconditionally on session end (silent; the service's `onDestroy()` stops the projection and resets the consumed flag — NOT in `stopStream()`, so a mode switch keeps the grant for the next PLAY); `requestCaptureIfNeeded()` now also asks for dashboard audio (mirror video as before; Lite never — its sound comes from the Open Headunit bridge; dashboard asks only when RECORD_AUDIO is granted, since capture cannot start without it), one prompt per connection through the existing build-55 mechanism, plus a single notification ("Car sound needs one tap") when the app is in the background, since the dialog cannot launch then — tapping it opens the app and the dialog appears; a grant landing after PLAY starts `AudioCapture` into the running stream (`onCaptureGranted()`, wired through the `ProjectionService.observation` flow) and mutes the phone then; car mode mutes only when capture audio actually flows (`shouldMutePhone()`), so an ungranted reconnect still has sound via the car's Bluetooth. Honest limit: Android grants capture only through the system dialog — one tap per grant, zero-tap auto-share is impossible, and a stopped grant's token is dead (no API re-grants silently, not even from a foreground service with the mediaProjection type). If she never grants, the car still has sound via Bluetooth with the phone unmuted.

## 0.42.0.65-research — 2026-11-30 (merged to main 2026-12-01 — PR #1)

- Fix 1 — YouTube player stays on top after switching menus (Naomi, build 64): root cause was a guard, not a missing hide. `hideYouTubeScreen()` / `hideGnav()` only called the bridge when the page's own `yt-open` / `gnav-open` class was set, and `onRailTap` only called them for non-YouTube / non-GNav taps — so whenever the class and the native view disagreed (Android back hid the view without telling the page; a re-fit re-sent a rect), the native hide was skipped and the YouTube view (or its settings/quality/subtitle pickers, which are window-level `AlertDialog`s, not children of the view) stayed on top of every other menu. Fixes: the page hides are now unconditional — every rail tap calls `hideYouTubeScreen()` / `hideGnav()` (and `closeAllScreens()` does too), the bridge call goes out even when the class is already gone; `YouTubeScreenView.hide()` / `release()` dismiss any open picker dialogs and hide the PlayerView controller, so nothing visual survives a menu switch; Android back in the phone preview now routes through the page (`NightMapTest.railTap('home')`) instead of hiding the native view directly, so page and native state stay in sync. Audio keeps playing in the background, unchanged. Verified in jsdom: open YouTube, drop the `yt-open` class, tap Media — `ytHide` still fires; same for GNav.
- Fix 2 — GNav login redirect with no way back (Naomi, build 64): two halves. (a) Stop the redirect: build 63's desktop user-agent was a prime suspect, but the login wall is also what Google serves when the request looks like a fresh desktop session hitting an account-gated path — the fix intercepts navigation: `AppsWebView`'s WebViewClient now overrides login URLs (`accounts.google.com`, `google.com/signin*` and `/ServiceLogin*`, pure `isGoogleLoginUrl()`) and bounces to the last good Maps URL (`lastGoodMapsUrl`, the URL GNav last successfully opened) instead of loading the sign-in page; after 3 bounces in a row it falls back to the embed (`output=embed` view of the same coordinates) so the map always shows something. The desktop UA and geolocation grant stay. Honest limit: no interception can be proven from this sandbox (google.com is blocked here) — the back path below is the guaranteed escape, and Naomi's phone test decides whether the bounce is needed at all. (b) Always a way back: a native "‹ Back" pill sits at the bottom-left of the GNav rect in both hosts (`CarModeDisplay` + `AppsPreviewActivity`, same pattern as the existing car-back pill — hidden unless GNav is actually open, positioned from the fitted rect) and calls `NightMapTest.railTap('home')`, which closes GNav through the bridge and shows Home; Android back now does the same (car `key` handler, which was a no-op, and the phone preview's back callback, which hid the view directly and left the page thinking GNav was still open). Verified by a login-page-state test: from a sign-in URL, the back pill still returns Home.
- Fix 3 — Home map does not centre while driving + GPS speed dead (Naomi, build 64): two separate root causes. (a) Centre: the page's 1 s `updateLocMarker()` only moved the blue dot and called `FerrostarNav.setLocation` — it NEVER re-centred the map; `centerOnLocation()` ran only on a manual centre-button tap, so after any pan the map stayed where the driver left it. New follow mode, matching the web preview's behaviour: follow is ON by default; while on, the 1 s GPS tick eases the map back onto the fix whenever the centre is more than ~120 m away (`followTick()`, `easeTo` with a centre-offset so the dot sits above the bottom chrome); a hand drag (Ferrostar `dragstart` / `rotate`) pauses follow, and the centre button resumes it; while Ferrostar is navigating, Ferrostar owns the camera and follow does not fight it. (b) Speed: `renderSpeed()` reads `loc.speedKmh` from `PhoneBridge.getLocation()`, but native `DashboardBridge.getLocation()` only filled speed from `Location.hasSpeed()` — missing on stale last-known fixes, which is what the phone usually returns — so the card showed nothing. New pure `speedKmhFromFixes()`: when `hasSpeed()` is false, speed is computed from consecutive fixes (haversine distance / elapsed time, km/h), rejected when the jump is implausible (> 400 km/h, a fix error) or there is no elapsed time; a stationary phone reads 0 km/h, not blank. The 1 s poll interval is unchanged. Verified: jsdom (follow ON by default, eases onto the fix when far, drag pauses, no re-centre while paused, centre resumes, speed card shows the bridge speed) + JVM (100 m in 10 s → 36 km/h; 10 km in 1 s → null; stationary → 0).
- Fix 4 — Music queue tap still does not play the track (Naomi, build 64): the build-63 walk failed before its first step on a real YT Music session, three ways. (a) `currentQueueIndex` returned null when YT Music reported neither an active queue id nor a media id matching the current track — and `playQueueIndex` gave up on a null start instead of walking. The page now passes its rendered current row as a hint (`mediaPlayIndex(i, currentHint)`), `resolveQueueStart(session, hint)` prefers the session, falls back to the hint, and only gives up when both are missing; a title-match fallback re-locates the current row when the session's metadata is stale. (b) The fixed 150 ms settle was shorter than YT Music's async session update, so the walk checked the live row before the app had moved and stopped at step one. Each step now waits for the active row to actually change (up to 800 ms) before the next step. (c) No last resort: if the walk cannot reach the track, the page now opens that track in the YT Music app itself (`ytMusicOpenTrack`, media id is the video id; only when the id looks like a YouTube video id) instead of the toast. The walk still caps at 10 steps / ~1.5 s max on the bridge thread. Verified: JVM (start resolution, YT Music-style session, `queueStepPlan`) + jsdom (queue tap calls `mediaPlayIndex` with the tapped index AND the playing-row hint). The walk itself still cannot run in JVM tests (needs a real MediaController) — her YT Music tap is the proof.
- Fix 5 — YouTube suggestions like the official app (Naomi, build 64): there was no watch history at all (`YouTubeLibrary` had Watch Later / liked / search history only). New local watch history on the phone, no account: every video start records to `watchHistory` (SharedPreferences, most recent first, deduped, capped at 50) via `YouTubeLibrary.pushWatched()`; the player ranks the extractor's related videos with pure `rankRelated()` — same channel as a watched video +3 (most recent ×2), shared topic words +1 each, already-watched videos sunk to the end — and the "Up next" list shows a "Because you watched …" section naming the watched video that drove the ranking (or "Recommended for you" when the ranking came from the playing video's own related list); Trending gains a "Recommended for you" strip from the most recent watched video's related videos, and Library gains a Watch history section with a Clear button. Empty sections say plainly "No watch history yet — videos you watch will appear here" (and the same for an empty history list), never fake history. Verified by test, as asked: watch video A, then video B's related list reflects A — JVM (`watchingChangesTheRanking`: no history keeps the extractor's order with no because-line; after watching A, the same-channel related video floats to the top with `becauseVideo == A`; watched videos sink; topic words match across titles) + `pushWatched` dedupe/cap tests. The live related-videos fetch itself still needs her phone (extractor network calls are blocked from this sandbox).
- Verified: JVM unit tests **103/103 locally** (93 previous + 10 new: `isGoogleLoginUrl` login/consent/maps cases, `speedKmhFromFixes` 36 km/h / implausible-jump / stationary-0, `resolveQueueStart` session-vs-hint, `isYouTubeVideoId` shape, `rankRelated` watch-changes-ranking / watched-sinks / topic-words, `pushWatched` dedupe/cap); the 10 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (host files show only the pre-existing sandbox errors — missing lifecycle AARs, other Gradle modules not in the compile set — none on the edited lines; CI is the definitive compile proof); jsdom harness `~/workspace/jsdom-test-65/build65-smoke.js` **16/16** (unconditional ytHide/gnavHide with the page class dropped, follow mode on/ease/drag-pause/no-recentre/centre-resume, speed card, queue tap with index + hint), 0 page errors; build-63 harness re-run **53/54** — the one failure is its `gnavHide === 1` exact-count check, which build 65 intentionally supersedes (hides are now unconditional on every rail tap, so the count is 4; the view still hides and the `gnav-native` class still drops — the build-65 harness asserts the new contract). `node --check` clean on the extracted page script. Still needs Naomi's phone/car test — that is the proof for: no YouTube visual lingering on menu switch (incl. an open quality/subtitle picker), GNav never trapping on a login page + Back working from it, Home map following while driving + live GPS speed, queue tap playing the tapped YT Music track, "Up next" changing with watch history + the "Because you watched" section. That test decides the merge to main.


- Fix 1 — YouTube stalls at ~9 s (Naomi, build 63): root cause is not the manifest — the generated OTF DASH manifests are structurally sound (static, timescale 1000, SegmentTimeline in ms). Build 63's `pickPlaybackSources` preferred a **progressive (muxed) video URL**, fetched open-ended by ExoPlayer's `ProgressiveMediaSource`. Measured behaviour (Ytube docs, July 2026): googlevideo paces open-ended progressive requests to roughly the media bitrate, and InnerTube `/player` URLs stop at about 1 MB without a PO token — ~1 MB of 360p progressive video is ~8–9 s. The player burns the first burst, the buffer runs dry, and it sits in BUFFERING forever; a seek opens a NEW request at the new position and gets a fresh burst — exactly the reported symptom. The picker is now **DASH-first** (`YouTubeExtractor.pickPlaybackSources`: DASH video-only + URL audio, then DASH video-only + DASH audio, then DASH progressive manifest, then URL pairs, progressive muxed last resort only), because DASH segments are bounded per-segment requests, not throttled the same way. Second layer: `YouTubeSession` had no error handling and no buffering watchdog, so any stall was permanent until a manual seek. New pure `YouTubePlaybackPolicy`: a 1 s watchdog + `onPlayerError` recovery that **re-resolves fresh streams and rebuilds the source at the live position (never 0)**, max 3 attempts per video, then an honest "Video stopped … — tap play to retry" message; a healthy-playback note replenishes the budget, and a paused video's clock re-baselines so it gets its full 5 s. Honest limit: the ~9 s mechanism was established from external measurements plus code reading, not a live reproduction from this sandbox (JVM TCP through the egress proxy is blocked and `curl` to youtube.com is flaky) — a JVM probe was written and compiled but cannot run here, so Naomi's phone/car test is the proof for the live path. The JVM tests model the mechanism (stall at 9 s → recovery resumes at 9 s, not 0).
- Fix 2 — Home pill does not reflect or control YouTube (Naomi, build 63): the bridge chain was intact (`ytNowPlaying()`/`ytPlayPause()`/`ytNext()`/`ytPrev()`/`ytSeek()` all callable, `YouTubeSession.nowPlaying`/`isPlaying` wired) — the bug was in the page's source-selection logic plus the Kotlin pause being fire-and-forget. Two layers of the same mistake: `ytCurrent()` returned false whenever the phone media session reported `isPlaying=true` (a level check, not an event), and `renderMediaFromBridge`'s takeover check fired on the same level — so it paused YouTube ~1 s after every start whenever the phone session still reported playing, and the veto kept the pill on the phone track forever. Why the phone session still reports playing: `CarInfoListener.pause()` was fire-and-forget (`transportControls.pause()` to a controller only re-chosen on session-change events — stale controller possible, and an app can ignore the pause), and `publishMedia()` only updates on callbacks, so `mediaPlaying` can stay true indefinitely. Fixes: the page now tracks `ytOwned` (set when YouTube starts playing, cleared when no video / on a real takeover / on a deliberate `ytPause()` for another source) and the takeover is **edge-triggered** — YouTube is paused only when the phone session STARTS playing a different track while YouTube owns the sound; a pre-existing/stale phone "playing" state no longer pauses YouTube or vetoes the pill. `ytCurrent()`/`currentMedia()` now delegate to that ownership. `CarInfoListener.pause()` now calls `refreshSessions()` first (re-choose the live session before sending the pause) and only pauses when the state is PLAYING. The build-62/63 jsdom harnesses never caught this: their fake bridge had `phonePlaying=false` by default. New build-64 harness drives a fake bridge with the phone steadily reporting a different playing track and asserts the pill shows "YouTube — [title]" with live progress, its buttons call the `yt*` methods (not the phone session), the Media screen does the same, no `ytPause` is issued, and a genuine phone start still takes over.
- Fix 3 — YouTube stops when the app is minimized, keeps playing inside the dashboard (Naomi, while build 64 was in progress): `YouTubeSession` gains a pure `YouTubeBackgroundGate` — `pauseOnAppBackground()` pauses a playing video when the app leaves the foreground and records that it did, `onAppForegrounded()` clears the state and resumes nothing (no surprise sound on reopen), and a video finishing load while backgrounded prepares paused (`playWhenReady = gate.mayAutoPlay()`). The phone preview (`AppsPreviewActivity.onStop`/`onStart`) reports its own backgrounding. The car carve-out: the car dashboard lives on a virtual display driven from a background service, so phone activities stopping mid-drive (e.g. screen off) must NOT stop the car screen's audio — `CarDashboardView` sets `carDashboardActive=true` on init and clears it on release, and the gate is a no-op while a car dashboard is live. Hiding the YouTube screen for another menu never goes through the activity lifecycle, so in-dashboard audio keeps playing as before.
- Fix 4 — Full official YouTube player controls (Naomi: "doesn't have full control like official YouTube app. Ex: Fullscreen, quality and subtitle..."): audit of the build-62 player, with every gap fixed so each control REALLY works. **Quality was broken as a switch**: `availableQualities()` derived options from the single picked stream and `setQuality()` only moved a `DefaultTrackSelector` size cap — on a single-representation generated DASH manifest (or a progressive stream) that changes nothing. It now re-picks from the retained stream lists (`lastVideoStreams`/`lastAudioStreams`) and rebuilds the source at the current position, with a same-source early-out; options are the real heights ≤720, highest first. **Fullscreen**: the custom button worked, but the PlayerView styled controller's own fullscreen button was unwired (media3 only acts on it when a click listener is set) — now wired to the same `setFullscreen()` toggle. **Subtitles were missing entirely**: `StreamInfo.getSubtitles()` is now read (verified against the real NewPipeExtractor 0.27.1 jar — `SubtitlesStream` with content URL, `MediaFormat` VTT/TTML/SRT, timedtext srv tracks), side-loaded onto the video `MediaItem` for both DASH and progressive paths, with a "Subtitles: Off/…" button opening a language picker (one track per language, VTT > TTML > SRT, human over auto-captions, timedtext srv/json rewritten to `fmt=vtt`), applied live via the track selector with no rebuild. **Next/Prev were missing on the player screen itself** (PlayerView hides its next/prev buttons for a single-item player): a new transport row has ‹ Prev / Next › wired to the related-videos list. **Volume was missing on the player screen**: a Vol slider in the same row drives `YouTubeSession.setVolume` (0–1, applied to the player). Already working and verified: playback speed (`PlaybackParameters`), seek bar with times (PlayerView controller), play/pause (controller + pill), related-videos list ("Up next", which is also the Next/Prev list). Account-only features (subscriptions, posting likes/comments, synced history) stay out, as before.
- Verified: JVM unit tests **93/93 locally** (54 YouTube suites — picker DASH-first order, stall policy incl. resume-at-9 s / 3-try budget / paused-clock re-baseline / healthy-playback replenish, background gate incl. car-dashboard carve-out / no auto-resume / idempotence, quality choices, subtitle selection incl. timedtext→vtt rewrite — + 39 `DashboardBridgeData`/`StageOverlay` suites); the 8 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (host files show only the pre-existing sandbox errors — missing lifecycle AARs, other Gradle modules not in the compile set — none on the edited lines; CI is the definitive compile proof); jsdom harness `~/workspace/jsdom-test-64/build64-smoke.js` **23/23** (stale-phone pill ownership, pill/Media transport calling the `yt*` methods, no spurious `ytPause`, genuine phone-start takeover, paused-video resume, no-video fallback, pill hidden while YouTube is open); build-63 harness re-run **54/54** (no page regression); `node --check` clean on the extracted page script. Still needs Naomi's phone/car test — that is the proof for: video playing through past 9 s untouched, pill driving YouTube while the phone session reports playing, YouTube stopping on minimize and NOT auto-resuming on return, quality actually switching streams, subtitles appearing on a captioned video, Next/Prev/volume/fullscreen on the player. That test decides the merge to main.

## 0.42.0.63-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Fix 1 — GNav (Naomi's screenshot 213859: Khmer "Open Google Maps app?" popup + tiles offset/misaligned): two causes, two fixes. (a) The popup: Google serves the *mobile* Maps site to the GNav WebView's mobile user agent, and the mobile site shows an app-open interstitial ("បើកកម្មវិធី Google ផែនទីឬ?" / "Open Google Maps app?") — a DOM overlay, so `shouldOverrideUrlLoading` alone cannot dismiss it. The WebView now sends a **desktop user agent** (Chrome 120 on Linux x86_64), so Google serves the desktop site, which has no app-open prompt. App-open links are still intercepted as a second layer: new pure `rewriteMapAppUrl()` (`DashboardBridgeData.kt`) rewrites `geo:` / `comgooglemaps://` / `google.navigation:` links into the Google Maps web page (centre `@lat,lng,15z`, search `/search/<q>`, directions `/dir/?api=1…`) and swallows `market://` / `tel:` / `sms:` / `mailto:` — nothing escapes to the Maps app. (b) The tile offset: `useWideViewPort`/`loadWithOverviewMode` were both true, so the desktop page laid out at a 980px overview zoom inside the view — now both false, the page lays out at the view's own CSS width. Geolocation grant (Google's blue dot) is kept. (c) Root cause behind BOTH the GNav offset and the YouTube cut-off: `StageOverlay.show()` added the stage origin to the **unscaled** design offset (`leftMargin = (stageX + x) * density`) while width/height were scaled — on the phone preview (fit scale ~0.43) every native view sat ~250px too far right and down and ran off the right edge. Margins are now `(stageX + x*s) * density` via pure `stageOverlayMargins()`; the build-62 verification claim (on-screen 106.67/86.67) was the *intended* math, not what the code did.
- Fix 2 — YouTube standalone + no Home pill overlap (Naomi's screenshot 213843: player black/empty, Trending cut off at the right edge, Home media pill overlapping the YouTube view): GNav and YouTube are now **standalone full-stage screens, like Weather** (Naomi: "displayed standalone like weather") — each takes the whole stage right of the rail (`stageViewRect()` now returns x=insetX, y=0, w=1920−insetX, h=stageH; the old 130px top inset and the measured bottom inset are gone), rail stays visible and tappable beside them, no dashboard Home pills/chrome floating over them. While YouTube is open the page adds `yt-open` and hides all Home chrome including the media pill (`visibility:hidden` rule); when YouTube is the current source the pill still shows "YouTube — [title]" and drives YouTube once back on Home (build 62 fix #4, unchanged). `gnav-native` is set only when the native GNav view actually opens, so the fallback message keeps its chrome. The empty player now says "Tap a video to play" instead of a black void. `hideGNav()`/`hideYouTubeScreen()` no longer call the bridge on every rail tap — only when the view is actually open (they were firing `gnavHide()`/`ytHide()` on every screen switch).
- Fix 3 — Media queue tap actually plays (Naomi's screenshot 213942: YT Music, tap still toasted "The phone can't start a queue item from here yet"): YT Music's MediaSession advertises Next/Prev but neither skip-to-queue-item nor play-from-media-id, so build 62's honest `false` was correct but useless. New fallback in `CarInfoListener.playQueueIndex()`: when the direct jump is unavailable, it **walks** the queue with `skipToNext`/`skipToPrevious` from the current index toward the target (pure plan `queueStepPlan()` in `DashboardBridgeData.kt`: direction + step count, null when unsupported/already there/out of range), re-locating the target by queue id and verifying the live active row after every step, bounded at 10 steps / 150 ms settle per step (~1.5 s max, on the bridge thread, not the UI thread) and stopping honestly if the session ignores a skip or the target leaves the queue. The tap now plays the track in YT Music; if the walk cannot reach it, the honest toast stays. The walk itself cannot run in JVM tests (needs a real MediaController) — the plan function is unit-tested against a YT Music-style session, and the shell is compile-verified.
- Dynamic fit (Naomi: "the size is not fit the viewing device. Shall we make it fit all devices screen size (dynamic)?"): this **reverses** the fixed-1920×960 viewpoint rule from v0.5.2. New default **"Fit screen"** mode: the stage keeps its 1920-wide design grid but its height follows the device — `stageH = 1920 × viewport aspect`, scale `s = box.w/1920` — so the stage fills the whole screen on any device (car 1920×960 → stage 1920×960, s=1, identical to the old car view; phone landscape 844×390 → stage 1920×887, s=0.44; phone portrait 390×844 → stage 1920×4155, s=0.203). Nothing reflows, nothing stretches, nothing is cut off. Honest limit in the code: on a portrait phone the text is small, as any landscape dashboard is — the mode guarantees fit, not a portrait redesign. **"Current screen"** mode keeps the old fixed 1920×960 viewpoint (scale = min(vw/1920, vh/960), letterboxed). Settings toggle ("Screen fit": Fit screen / Current screen, with a one-line description of each) switches live — re-fits immediately, re-sends the native GNav/YouTube rects — and persists in `nightmap.session.v1` (`settings.fitMode`, default `'fit'`).
- Test controls removed (Naomi: "remove the test on the menu"): the whole `#testPanel` div is gone (rail-style buttons, accent swatches, Clear route, Screen fit readout, Reset order, menu-order list, Close), the TEST rail button is gone, and the Settings screen is now the only place for rail style / accent / menu order. Stale "mock"/"test" wording cleaned up too: bridge strip id `bpMock` → `bpLive`, the "in this test" empty states (stations, calendar), the "cannot be opened from this preview" toast, the "preview call" comment. `NightMapTest` hooks stay (dev-only, invisible).
- Notifications act like real ones (Naomi: "for notification please make it act like a real one with alert (notify)"): a new arrival from the phone bridge now shows a **heads-up banner** over whatever screen is open — app icon tile (initials + app colour), app, sender, message, Open + ✕ — for 8 s, one at a time, queued. Open (or tapping the banner) opens the app on the phone like tapping the row; ✕ hides only the banner (notification stays in the list and on the badge). No banner while the Notifications screen is open (the new row landing at the top, highlighted, IS the alert) and none while a native GNav/YouTube view covers the stage (arrivals queue and appear when the driver returns to a dashboard screen). Real bug found by the harness, fixed in this build: `renderAlerts()` was only ever called from `showAlerts()`/pushes, so the first bridge push was itself the first render and its arrival was swallowed into the baseline (`notifKnown` null → no banner ever on the first arrival). The baseline is now established by a `renderAlerts()` call at load.
- Verified: JVM unit tests **69/69 locally** (53 previous + 16 new: `queueStepPlan` forward/backward/unsupported/already-there, YT Music-style session walk, `rewriteMapAppUrl` for geo/comgooglemaps/google.navigation/store+phone swallows/web passthrough, `stageOverlayMargins` incl. the build-62 screenshot numbers); jsdom harness `~/workspace/jsdom-test-63/build63-smoke.js` **54/54** (standalone full-stage GNav/YouTube rects at car size, yt-open hides the media pill, gnav-native hides the dashboard GNav chrome, dynamic fit math at car / phone landscape / phone portrait, fixed mode + session persistence + live toggle via the Settings buttons, notification banner show/Open/X/suppressed-on-alerts-screen/queued-during-YouTube, no test-panel elements, queue tap wiring); `node --check` clean on the extracted page script. Still needs Naomi's phone/car test: GNav with no app popup + aligned tiles, YouTube fitting fully with Trending visible and no pill overlap, queue tap playing the track in YT Music, the fit toggle on her phone, the notification banner on a real arrival. That test decides the merge to main.

## 0.42.0.62-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Fix 1a — Home direction now starts even when Ferrostar/Valhalla cannot route (Naomi: "Home can't start direction"): Valhalla is alive (verified live: status 200, real route POST 200 in 0.73s, CORS `*`), so the failure is inside the on-device Ferrostar/Valhalla path, not the endpoint. `startNextLeg` now races `FerrostarNav.routeTo` against a 15 s timeout (and stops Ferrostar first on timeout, so a late answer cannot draw a second route), then falls back to a direct OSRM route (`router.project-osrm.org`, verified live) drawn on the raw MapLibre map as a `nightmap-osrm-route` line in the app accent, with the maneuver card and ETA filled from the first OSRM step + duration/distance, and a 60 m arrival check in the 1 s GPS interval that advances to the next leg or clears the route. If Ferrostar never loads, the search → route flow goes straight to OSRM. Honest limit: the fallback has no turn-by-turn voice or live maneuver updates — the card shows the first instruction until arrival.
- Fix 1b — Home and Work can be edited (Naomi: "no way to edit Home and Work"): the saved-places rows now show **Edit** (when set) / **Set** (when unset) plus a **Here** button that sets Home/Work to the phone's GPS fix in one tap (no typing — the car virtual display has no keyboard; it refuses with a toast when there is no GPS fix instead of saving the Phnom Penh default) and a ✕ Clear when set. The search-pick Set flow is unchanged (works in the phone preview where a keyboard exists). Same `nightmap.places.v1` list as before, so existing saved places survive.
- Fix 1c — Map type now works (Naomi: "map type not working"): Road/Satellite/Both were a dead control in the car — `setBasemap` only toasted "not available in the car map yet" for sat/both, and `initMap` forced Road. The car `style.json` already carries an Esri satellite raster layer (`satellite`, index 1, below the vector layers), so `setBasemap` now actually toggles it: Road = raster hidden + vectors shown, Both = raster shown under roads/labels, Satellite = raster shown + vector style layers hidden (layer ids captured once from `map.getStyle()`, excluding `satellite`/`background`). Runtime layers (Ferrostar route, GPS dot, dest/stop pins) are never touched, so a live route stays visible in every mode. `initMap` now restores the saved mode instead of forcing Road.
- Fix 2 — GNav and YouTube fit the viewpoint (Naomi: "Google map too big, not fit the viewpoint"): build 61's `StageOverlay` laid native views out at the FITTED size (design × fit scale) in dp, but a native view renders its own content at native scale — Google's UI and the YouTube screen came out ~2× the dashboard's scale on the phone preview (dashboard text is drawn at design size and scaled down by `fit()`; the native view's text was drawn at fitted size and not scaled). The fix applies the v0.6.4 embed rule to native views: the page now passes the DESIGN rect (insetX, 130, DESIGN_W−insetX, DESIGN_H−130−bottomInset) plus the fit scale and the stage origin, and `StageOverlay` lays the view out at design size and scales it by `fit()` about the top-left corner (pivot 0,0). Verified by fitted-box math in jsdom, not by eye: at the car size (1280×640 CSS, s=0.667) the YouTube rect is (160,130,1760,830) design → on-screen (106.67,86.67,1173.33,553.33), and GNav (160,130,1760,650) → h 433.33 — exactly the old fitted footprints, now with Google rendering at the dashboard's own scale.
- Fix 3 — YouTube layout like the official app (Naomi: "YouTube layout" + "let add the same function as the official"): `YouTubeScreenView` is a full rewrite — NO "‹ Dashboard" back button (it is already inside the dashboard; the rail is the way back), search at top with suggestions/history dropdown, preset chips (Trending/Music/Kids songs/News/Cartoons) + Library, landscape two-pane (player left, Up next right) / portrait stacked, fullscreen toggle (player-only + floating exit button), and the player with built-in controls. Official functions added, all without a Google account: related videos under/next to the player (which also become the Next/Prev list), comments on a video (loaded on first expand), channel view (channel's videos via the extractor's channel tab), expandable video description, like/dislike counts shown (display-only), quality selection (DASH resolutions ≤ the video's, Auto default), playback speed 0.25–2×, search suggestions + search history kept locally on the phone, and a local Watch Later / liked list kept on the phone (SharedPreferences, `YouTubeLibrary`). Deliberately LEFT OUT, no dead buttons: Subscribe, posting comments/likes, and synced watch history / liked videos — all need a Google account, and there is no sign-in in this build, by design. New extractor APIs (`details()`, `comments()`, `channel()`, `suggestions()`) verified against the real NewPipeExtractor 0.27.1 jar before writing.
- Fix 4 — Home media pill and Media screen now drive YouTube (Naomi: "Home media control must work with YouTube"): the dashboard media system gains a third source — YouTube (via new bridge methods `ytNowPlaying()`/`ytPlayPause()`/`ytPause()`/`ytNext()`/`ytPrev()`/`ytSeek()`, backed by `YouTubeSession`, which now pauses phone media when a video starts and exposes position/duration/speed/quality/current list). When a video is loaded and the phone is not itself playing, the Home pill and Media screen show "YouTube — [title]" with the video thumbnail and drive the YouTube player — same pill, same transport (play/pause, next/prev through the related list, seek, progress). One source at a time, same rules as radio/phone (v0.7.0/61): starting a station pauses YouTube, starting phone music pauses YouTube, starting a video stops the stream and pauses the phone. A paused video still counts as the current source so the pill can resume it.
- Fix 5 — Queue tap plays the track (Naomi: "Music queue not selectable"): two layers of the same lie were found and fixed. (a) `CarInfoListener.playQueueIndex()` called `transportControls.skipToQueueItem(queueId)` and returned `true` unconditionally — but that call is fire-and-forget and many media apps do not implement it (the base `MediaSession.Callback.onSkipToQueueItem` is a no-op), so the tap was silently ignored while the function claimed success. It now checks `playbackState.actions` first (`queueJumpStrategy`: `ACTION_SKIP_TO_QUEUE_ITEM`, else `ACTION_PLAY_FROM_MEDIA_ID` + mediaId, else honest `false`) and returns the real answer. (b) The page wrapper `PhoneBridge.playIndex(i)` ignored the Kotlin boolean entirely and always returned `true`, so even a `false` read as success with no toast. It now returns the real boolean, and a refused tap toasts "That app can't start a queue item — use its own app to pick a track". `QueueTrack` now carries `mediaId` (filled from the session queue description) so the play-by-id fallback works.
- Verified: jsdom harness `~/workspace/jsdom-test-62/build62-smoke.js` **49/49** (design rects + scale/stage for GNav and YouTube, map modes toggling the satellite raster and vector layers, Ferrostar-rejects → OSRM fallback line + maneuver card + ETA, Home/Work Here/Set/Clear, YouTube pill + Media screen + phone takeover, queue tap with a refused and an accepted `playIndex`); JVM unit tests **53/53 locally** (41 previous + 12 new: `formatShortCount`, `YtVideo.uploaderUrl`, `YouTubeLibrary` encode/decode/toggle/history, `queueJumpStrategy`); the 8 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (hosts need CI — see PROGRESS). Still needs Naomi's phone/car test: direction actually starting in the car (Ferrostar or OSRM fallback), Home/Work edit, map modes, GNav at dashboard scale, YouTube official-style layout + functions, pill driving YouTube, queue tap against her real media app (Spotify etc. — whether it implements skip-to-queue-item decides if the tap works or the honest toast appears). That test decides the merge to main.

## 0.42.0.61-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Fix 1 — Home map off again (Naomi's screenshot 190115): the build-60 port had dropped the `.map-fixed` CSS rule, so `#mapFixed` was a static block, `fit()`'s left/top were ignored, and `#ferrostarMap` (absolute, inset 0, no positioned ancestor) sized to the viewport — the Ferrostar map painted full-bleed, cut at the top by the phone status bar. The rule is restored (`position:fixed; inset:0; z-index:0`, plus the `.map-fixed svg.schematic` rule), so `fit()`'s correction loop can now pass and the rendered map box equals the stage box. Verified in jsdom at phone-landscape (1180×540, scale 0.563) and car size (1280×640 CSS, scale 0.667): map box == stage-wrap box in both.
- Fix 2 — GNav stops framing Google (Naomi's screenshot 190122: `ERR_BLOCKED_BY_RESPONSE` on the `output=embed` iframe): the framed embed is gone entirely (`gnavSetFrame`/`gnavViewUrl` embed paths, `#gnavFrame`, `#gnavFixed`, the frame load listener, the dashboard's own place card that stood inside the frame). GNav now loads the FULL google.com/maps page in its own separate native WebView (`AppsWebView.createGnavWebView`: JavaScript on, DOM storage on, mobile user agent, NO JavascriptInterface — the bridge is never exposed to Google; WebViewClient rewrites `intent://` to https and keeps navigation in-view; WebChromeClient grants geolocation to google.com so Google draws its own real blue dot). The page passes the native view its rect (`stageViewRect`, re-sent from `fit()` while GNav is open): right of the rail, below the top chrome, above the bottom stack — the bottom inset is MEASURED from the rendered stack (~170 closed, ~610 with the Directions sheet open, fallbacks 180/630), so the sheet never hides under the view. URLs are the full-page forms: centre/Your location `/@<lat>,<lng>,14z`, search `/search/<place>`, directions `/dir/?api=1&origin=..&destination=..&travelmode=..` (two-wheeler → bicycling, as before). The Directions sheet closes on Go so the route is visible in the full rect; Google's own search box, blue dot, place cards and Directions are NOT duplicated in dashboard chrome. The dashboard keeps its Find-a-place pill, Directions sheet and Your-location pill, now calling `gnavNavigate(url)`. Live Google rendering in the new WebView cannot be tested from the sandbox — Naomi's phone re-test is the proof.
- Fix 3 — YouTube is its own dedicated rail menu again, EMBEDDED in the dashboard (Naomi: "can we have it display in the dashboard screen like the embedding approach?"): the native YouTube screen now sits inside the dashboard viewpoint — inset to the stage's viewable area (right of the rail, below the top chrome, at the 1920×960 design size scaled by `fit()`), rail visible and tappable beside it — NOT a full-screen takeover. Same rect-passing as GNav (`stageViewRect(0)` via the bridge; `fit()` re-sends while open, deduped when the rect has not moved). New `StageOverlay` class positions any native view from a page-passed rect (dp == CSS px) and only fires show/hide on real visibility transitions, so a reposition never re-attaches the player or reloads the page. New rail order (recorded): Home, GNav, Media, YouTube, Phone, Weather, Nearby Places, Apps & Web (middle), Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings pinned last — YouTube after Media, with its own play-triangle-in-rounded-rect icon (not the generic play icon). The YouTube tile inside Apps & Web is removed (tile, APPS entry, `appsOpen` branch). Leaving YouTube (any other rail tap, or the screen's "‹ Dashboard" back) hides it via `ytHide()`; audio keeps playing while hidden, as before. The YouTube playback fix from build 60 is untouched (progressive + video-only streams, DASH manifests via `YoutubeOtfDashManifestCreator`, `media3-exoplayer-dash:1.7.1`) and the 41 JVM tests still pass — but playback itself is still NOT confirmed: Naomi has not confirmed the Lady Gaga video plays, her phone re-test is still the proof.
- Parity check (Naomi, top priority: "the behavior of the dashboard in AionLink is not the same [as] the one from dashboard git"): systematic side-by-side of `drive-dashboard-staging/index.html` (v0.7.9) vs the car `dashboard.html` — function diff (221 web vs 210 car, only Leaflet-gesture vs Ferrostar replacements differ), ID diff (identical except `map`/`mapAttr` vs `ferroCore`/`ferrostarMap`), full script diff, mock-vs-real bridge shapes. Four port gaps found and fixed in this build: **G4** `dial()` returned Unit, so the page always toasted "Couldn't open the phone dialer" even though ACTION_DIAL fired — now returns Boolean; **G5** `mediaPlayIndex` did not exist on the real bridge, so tapping a Media queue row did nothing — now `CarInfoListener.playQueueIndex()` via `skipToQueueItem(queueId)`; **G6** the route line was Ferrostar's hardcoded bundle blue (#3478f6), not the app accent — `syncRouteColor()` now repaints the `route` layer in the accent on route start, trip events and accent change; **G7** stops were only listed, never routed — legs now chain (stops in order, then destination) through `routeTo`, advancing on Ferrostar `Complete` events. Documented as INTENDED differences (not gaps): Ferrostar/MapLibre engine vs Leaflet+Esri (native pan/zoom/two-finger twist+pinch; Road-only map mode — no satellite style in the bundle; no route alternates — `routeTo` takes one destination); real bridge vs mock (real GPS/media/notifications/calls/calendar, no fake data); native YouTube vs Materialious; real dialer vs fake in-app call screen. Full difference table in `docs/PROGRESS.md`.
- Verified: `node --check` clean; new jsdom harness (`/tmp/jsdom-test/build61-smoke.js`, fake real bridge + fake FerrostarNav/MapLibre map) **58/58** — Fix 1 geometry at both sizes, YouTube rail + embedded rect + fit re-send dedupe, GNav full-page URLs + sheet shrink/restore + hide on leave, queue tap → `mediaPlayIndex(1)`, route colour repaint, leg chaining through two `Complete` events; `StageOverlay.kt` compiles clean against the real android-35 jar; the seven edited Kotlin files compile with no new errors vs the build-60 baseline (only the pre-existing missing-androidx/media3/coroutines errors of the sandbox — CI is the definitive compile proof); **41/41 JVM unit tests pass locally**. Still needs Naomi's phone/car test: live Google Maps rendering + blue dot in the new GNav WebView, YouTube playback with sound, the embedded insets on the real car screen, Ferrostar rendering + Valhalla legs with real stops — that test decides the merge to main.

## 0.42.0.60-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Full Night Map dashboard, not Home-only: build 59's `dashboard.html` was Home-only (the other rail screens toasted "coming in a later build"), which is what Naomi found when she tested it. Build 60 ports the whole web preview (drive-dashboard v0.7.9, all 14 screens — Home, GNav, Media, Phone, Weather, Nearby Places, Apps & Web, Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings) into `assets/carhome/dashboard.html`, wired to the real DashboardBridge. Home keeps the real Ferrostar map (bundle + `style.json` already in carhome); the other screens come from the preview. No mock bridge is bundled or used in the car build — the preview's mock data (fake track, fake GPS speed, fake notifications/calls/events, fake volume) is gone with it, and every screen degrades honestly where the real bridge has no data yet. The old Apps launcher (`index.html`, YouTube tile to youtube.com/tv, "Parked only") is replaced by a redirect to `dashboard.html`; it had no callers anyway — the car loads `dashboard.html` via `AppsWebView.dashboardUrl()` (local HTTP server, file:// fallback).
- Real bridge for every menu (new `DashboardBridge` methods, `CarInfoListener` captures phone notifications now): notifications from the phone (bounded list, newest first, dismiss/clear also cancel on the phone; `CarModeDisplay` pushes `PhoneBridge._push('notifications')` on change), recent calls from CallLog, calendar events from CalendarContract, phone media volume (AudioManager STREAM_MUSIC), the media-session queue when the app shares one, and the curated Featured radio stations (Groove Salad, Night Drive/Fluid, BBC World Service, two NPR Up First episodes — real stream URLs, played by the dashboard's own `<audio>` element). Manifest gains `READ_CALL_LOG` + `READ_CALENDAR` (methods return `[]` without them; no runtime-permission flow yet). Also fixed `openApp(pkg)` to return Boolean — the page checks it, so notification taps previously always read as "cannot be opened".
- Phone calls are real now: tapping a favourite/recent/dialled number opens the phone dialer (ACTION_DIAL) and the dashboard never shows its fake in-app call screen; call audio stays on the phone / car Bluetooth hands-free. The "calls stay in this preview — no real call" notes are gone.
- YouTube playback fix (Naomi, build 59: search works, "Die With A Smile" said "No playable stream"): the extractor never read `videoOnlyStreams`, so the video-only + audio merge could never fire — it now maps progressive + video-only streams, and reads stream content via `getContent()` (the old `getUrl()` is null for DASH/OTF streams). OTF streams get a DASH manifest generated on-device (`YoutubeOtfDashManifestCreator`); ExoPlayer plays DASH via a new `media3-exoplayer-dash` dependency, capped at 720p. Failures now surface YouTube's real reason (bot-gate "confirm you're not a bot", age/private/geo/premium/paid) instead of the generic "No playable stream". Honest limit: no real stream URL for that video could be resolved from this machine (JVM networking is blocked here), so the phone re-test is the proof — and if the video is bot-gated or SABR-only (extractor 0.27.1 has no SABR support), it still will not play, but it will now say why.
- YouTube is no longer stuck vertical: the native screen relayouts to a two-pane landscape view (player left, results right) on the car display and when the phone rotates; the phone preview requests sensor-landscape while YouTube is up and restores on hide (`AppsPreviewActivity` now has `configChanges` so rotation no longer recreates the activity and drops the view). The YouTube rail item from build 59 is gone — YouTube is a tile inside Apps & Web again, matching the approved rail order.
- Verified: 40/40 jsdom assertions on the ported dashboard with a fake real bridge (every screen opens, Media/queue/volume, Phone recents + dial, Notifications + badge, Calendar, Radio stations, YouTube tile calls `ytShow`, map fails honestly at 12 s without Ferrostar); `node --check` clean; all `$('id')` references resolve. 41/41 JVM unit tests pass locally (22 YouTube incl. 12 new DASH/error cases, 19 bridge-data incl. station list, queue shaping, calendar shaping); YouTube extractor/session/view compile cleanly against the real media3 1.7.1 AARs including exoplayer-dash. Two port bugs found and fixed in testing: `fit()` still sized the deleted Leaflet square, and `initMap()` never retried once the deferred Ferrostar bundle arrived (now retries every 500 ms, honest failure at 12 s). Live Ferrostar rendering, Valhalla routing, voice guidance, real notifications/calls/calendar/queue on the phone, and YouTube playback with sound still need Naomi's phone/car test — that test decides the merge to main.

## 0.42.0.59-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Night Map dashboard moves into AionLink (branch only, nothing merged): the car dashboard is now the Ferrostar Home from the drive-dashboard project — dark map-first Home at 1920x960, real Ferrostar navigation engine + OpenFreeMap dark style (`style.json`), Valhalla routing, voice guidance — replacing the light dashboard in `assets/carhome/dashboard.html`. The Ferrostar bundle in the repo was replaced with the current one from drive-dashboard (sha256 `207c9f0c…`), `style.json` added, and the 10 weather photos added under `assets/carhome/weather/`. The old Apps launcher (`index.html`) and old Leaflet map (`map.html`) are untouched.
- Wired to the real DashboardBridge (no mock bridge in the app file): phone status/battery, GPS speed and location (fed into Ferrostar once a second), media session (title/artist/album art/progress/seek on the Home media rectangle), Open-Meteo weather pill with the 10 condition photos. The bridge strip reads "BRIDGE LIVE". In the phone preview an ✕ button in the rail exits (Android back also exits).
- Rail is the approved order — Home, GNav, Media, Phone, Weather, Nearby Places, Apps & Web, Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, YouTube, Settings — with Messages removed. YouTube is a rail item here (Apps & Web does not exist yet in the app) and opens the native YouTube screen with no parked lock (YouTube while driving is allowed). Only Home is a real screen in this build: the other rail items honestly toast "coming in a later build" and return to Home. The Ferrostar standalone this was adapted from is Home-only — the other 13 screens still live in the web preview and need a port (see docs/PROGRESS.md).
- Session persistence (subset, same key/shape as the web preview, `nightmap.session.v1`): app colour and left-menu style survive restarts. Map position/zoom persistence is not in this build (FerrostarNav exposes no getter; follow-up).
- Honest fallbacks: if the live map is not running, a search no longer paints fake maneuver/ETA numbers — it says the route is unavailable. Verified in jsdom with a fake real-bridge (18/18 assertions: rail, bridge values, YouTube tap calls ytShow, session save/restore, preview exit, schematic fallback when WebGL is absent). Live Ferrostar rendering, Valhalla routing and voice guidance still need the parked-car test — none of that was verifiable from this machine.
- Rebased onto main at build 58 first, so this build also carries the restyled back/home pill (bottom-right). The native YouTube search fix from build 58 is in here too (search "Khmer" now returns real results).

## 0.42.0.58-research — 2026-11-29

- Car back/home buttons restyled and moved: the floating back + home pill (the accessibility service's car buttons, shown during mirror and dashboard sessions) was two plain text buttons stacked vertically on flat black rectangles, sitting over the Home tile. It is now one small horizontal rounded pill at the bottom-right corner, clear of the rail: back (←) on the left, home (⌂, opens the car launcher) on the right, a thin divider between them, same dark as the dashboard's ⌂ Home overlay, and a press dims its button briefly. Same two actions, same show/hide triggers (session start / stop), only the look and the place changed. Version is 58, not 57 — the native-YouTube branch already uses 57, so main skips it to avoid two different builds sharing a version number.
- Fixed native YouTube search returning "No results." (build 57, tested on the phone: searching "Khmer" showed an empty list with no error). Root cause, verified live against YouTube's InnerTube API: the extractor's search/trending/stream calls are POSTs with a JSON body and `Content-Type: application/json` in the request headers, but our OkHttpDownloader hardcoded `application/x-www-form-urlencoded` as the body media type — OkHttp overwrites the Content-Type header with the body's media type, so YouTube answered HTTP 400 "Precondition check failed". The extractor's lenient parser swallowed that short error JSON into an empty list, so the screen showed "No results." instead of an error. The downloader now sends the Content-Type the extractor asked for (falling back to form-urlencoded only when none was asked for), sends a browser User-Agent when the request carries none, and throws on HTTP >= 400 so a failed search reaches the screen's honest "Search failed" state instead of a silent empty list. Same bug would also have broken playback (stream URLs come from the same kind of POST), so this fix covers that too.
- Tests: 3 new JVM unit tests (10 total) — Content-Type selection, a localhost end-to-end check that a JSON POST actually goes out as application/json with the JSON body intact, and HTTP 400 surfacing as an exception. They run without YouTube access. Live search/trending/playback still need the phone/car re-test.
- The dashboard media pill still does not reflect YouTube playback (follow-up from build 57).
## 0.42.0.57-research — 2026-11-29 (merged to main 2026-12-01 — PR #1)

- Native YouTube screen inside Dashboard (branch only, nothing merged): the YouTube tile now opens a native player instead of loading youtube.com in a frame — YouTube refuses framing, and the Materialious instance (black page, then 503) and Piped (page loads, results never load) both failed. NewPipeExtractor v0.27.1 (GPLv3, same as this repo) is only a data pipe: search, trending and stream URLs from the phone itself, no account, no Google API key, no sign-in, no server. Playback is ExoPlayer (Media3), progressive stream capped at 720p, video-only + audio-only merge as fallback.
- Jumping between menus keeps the audio: the player lives in a shared YouTubeSession, not in the screen. The native screen sits beside the dashboard rail on the car (104dp left margin), so the rail stays tappable; any rail jump hides the screen and the audio keeps playing, and the YouTube tile brings the video back where it left off. In the phone preview the screen is full-screen with its own "‹ Dashboard" button and Android back hides it first. No parked lock on this screen: YouTube while driving is allowed (owner's rule, 2026-11-25) — the tile now routes before the parked-only lock, and the tile no longer says "parked-only" for YouTube.
- The car has no keyboard, so the screen opens on Trending and has preset chips (Music, Kids songs, News, Cartoons) that search without typing; typing works in the phone preview. Search results show title, uploader, duration and thumbnail; tapping one plays it.
- Mirror, Dashboard and Lite connection modes are untouched; no changes to CarLink streaming, QUICK reconnect or the mode picker. The dashboard media pill does not yet reflect YouTube playback (it still reads the phone media session) — follow-up.
- Tests: 7 new JVM unit tests for the extractor-agnostic logic (stream picking, duration formatting, URL parsing). Live extraction, playback with sound, menu-jump audio and the in-car test still need the phone/car.

## 0.42.0.56-research — 2026-11-28

- Media pill no longer covers the top bar: the pill is fixed, and at `top:14px` it sat over the phone-status bar while music played, hiding the phone name, the "via Bridge" text, the signal and most of the Wi-Fi. It now sits at `top:88px`, below the top bar (body top padding 26px + ~49px bar height ≈ 75px). The expanded player is unchanged — it is a deliberate overlay when opened by tapping.
- A failed connection now says why on the home screen: when the local check or the Wi-Fi Direct join fails before any session (leftover Wi-Fi Direct group, Android not delivering the P2P identity within 10 s, missing permission, Wi-Fi off), the app used to keep showing "Checking local Wi-Fi Direct..." forever with no PIN dialog and no error. The network-error handler now shows the failure message in the connection notice and marks the attempt blocked, so the owner can fix it and tap Find my car again. This covers the silent case only — the code-dialog case and a drop mid-drive already had their own handling. Clearing the stale prepared connection also lets the next auto-reconnect scan run instead of cancelling the episode.

## 0.42.0.55-research — 2026-11-24

- Button press animation, and the green flash on tap is gone: the green overlay was the Android WebView's default tap highlight (our CSS never set a green `:active` background) — `-webkit-tap-highlight-color: transparent` turns it off, and every tappable now has one short press animation (scale .95–.96 + slight dim, 0.12 s). Rail buttons, tiles, chips, search-go, media buttons, keys, dark buttons, web-view buttons, segmented buttons, island pill.
- Fixed left rail: the icon rail is pinned like Android Auto's sidebar (sticky, full height) — only the content column scrolls.
- Responsive layout: the right column is now fluid (`minmax(280px,348px)` instead of a fixed 348px) and a breakpoint around 1100px stacks it below the main content, so the weather/date/speed cards stay inside at any screen size. The ≥1180px car layout (3-column photo layout) is unchanged at car size.
- Smoother scrolling: `scroll-behavior: smooth` on the page and the local views, `-webkit-overflow-scrolling: touch`. The clock tick and media progress updates already touch single elements by id, so no full-page layout per frame. This does NOT fix the scroll jelly — that is the video pipeline frame rate (the known bottleneck), and page-side work cannot fix it.
- App/web view chrome removed: the web view's top bar (Home / Back / URL box / Close) and the description paragraphs under each local page (including Navigation) are gone — they ate space. The rail Home button is the way back (the rail stays visible in the web view). The native ⌂ Home overlay for the dashboard browser stays. `setUrlBar()` is now a guarded no-op.
- YouTube is the real page now: the tile opens https://www.youtube.com as a full page in the dashboard browser (top-level navigation, mobile user agent, bridge removed first), not the one-video IFrame embed. The parked-only confirm still gates it once per session. The embed player, its 4-video picker and all IFrame code are removed. In the pure browser preview (no native bridge) it falls back to the frame.
- Ferrostar map fixed — the lavender blank was not a broken map: MapLibre's demo style has no streets at all, just country shapes, and Cambodia is painted lavender, so a working map at zoom 13 over Phnom Penh looked exactly like the screenshot. The style is now OpenFreeMap Liberty (real streets + labels, no key, verified: 111 layers, 23 road layers). The bundle was rebuilt from the same vite config (2,345,659 bytes, sha256 `69c0fb1446eddab68f87df61e028ae8e7358def0f7963bba3d66181d986775c5`).
- Navigation page: the status line (`#navStatus`) moved above the map so it is always visible, and the map is resized once more after layout (`requestAnimationFrame`) in case it started at 0 size. The error reporting (ferrostar-error → status line) is unchanged.
- Auto-mute on connect (new toggle in Advanced options, default ON): when a dashboard or mirror session starts, the phone's media volume is saved and set to 0; when the session ends — stop, disconnect, drop, error, any exit path — it is restored. Lite is excluded (the phone is already silent there). While muted, phone apps play no sound either. Diagnostics export shows the toggle state.
- Semi-auto screen share (mirror only): when a mirror-mode session authenticates and no capture grant exists, the app opens the system capture dialog by itself — one tap on the dialog instead of finding the Prepare button. If the app is in the background when the session authenticates, the request waits until the app is resumed. The dialog still needs one tap every time (Android privacy gate); zero-tap auto-share is impossible. Dashboard video needs no capture, so this is mirror only.
- Known limits: mirror-mode car sound still needs a car test to confirm the audio capture does not follow the speaker volume; scroll jelly is the video frame rate, not the page; voice guidance unproven in this WebView; Valhalla demo server fair-use limits (FOSSGIS `X-Client-Id` + notification still pending); search untypeable in the car. Before the car test, check the fixed map in the phone preview first (the nav view should show Phnom Penh streets there); route + maneuver card still need the parked-car test.

## 0.42.0.54-research — 2026-11-24

- Fixed the dashboard not loading in the preview ("not found"): the app asked the local server for `/carhome/dashboard.html`, but the server's root already is `carhome/`, so it looked for `carhome/carhome/dashboard.html` and answered 404. The dashboard URL is now `/dashboard.html`; the Ferrostar bundle resolves the same way (it is a relative reference from the page).

## 0.42.0.53-research — 2026-11-24

- Local HTTP server for the dashboard: the page is no longer a `file://` page. A tiny server inside the app (`DashboardHttpServer`, standard library only, no new dependency) serves `assets/carhome/` over `http://127.0.0.1:18765` (next ports up to +10 if it is busy, loopback only, GET + HEAD, no listing). This is the fix for both preview-test failures: a `file://` page sends no HTTP `Referer`, which is why YouTube refused the embed with error 153, and the Ferrostar ES module never loaded from `file://` — with a real http origin the embed carries a Referer and the module loads like a normal web page. The server starts when the dashboard WebView is created and stops when the dashboard closes (reference-counted, so a second dashboard or a double create cannot leak it or break it); if every port is busy the `file://` page is the fallback.
- Google Maps tile removed: the Maps tile is gone from the app grid and the start page, and the Google Maps embed code is gone with it. The destination search and the category chips (ATM, Restaurants, Hotels, Gas stations) now open the OpenStreetMap navigation view and search there (Nominatim) — tap a result to route to it. The rail navigation button and the home navigation card open the same view.
- Ferrostar navigation kept: the live turn-by-turn view from build 52 stays exactly as it was (Valhalla demo server, preset chips, big maneuver card, voice guidance) — the local server is what should make its module load this time. `ferrostar-bundle.js` stays in the app's files, now loaded over http.
- YouTube unchanged: same IFrame API player, same 4-video picker, same parked-only confirm — only the page origin changed, which is what the player needed.
- Known limits: voice guidance is unproven in this WebView; the Valhalla demo server is a courtesy service with fair-use limits — FOSSGIS asks published apps to notify them and send an identifying header (follow-up, not built yet); search is untypeable in the car (chips and presets work; typing works in the phone preview).

## 0.42.0.52-research — 2026-11-23

- Preview top bar gone: the phone preview no longer has the native Back / Preview / Close row taking space — the WebView fills the whole screen. One ✕ exit button sits at the bottom of the dashboard page's left rail and only appears in the phone preview (the bridge reports `isPreview`); in the car there is no exit button. Android back still finishes the preview.
- YouTube on the IFrame API: the player is now a real YouTube player object instead of raw iframe src swaps — it reports its real play state (Playing / Paused / Buffering / Ended) and says why when a video fails (not found, embedding blocked by the owner, …). Same 4-video picker and the same parked-only confirm.
- Live navigation with Ferrostar: the limited OpenStreetMap embed tile is replaced by a real turn-by-turn navigation view — Ferrostar (open source, BSD) bundled into the dashboard's own files, routing on the free keyless Valhalla demo server, MapLibre map, GPS fed by the phone bridge (no WebView geolocation prompt). Preset destination chips (Airport, Central Market, Riverside, Independence Monument) plus Nominatim search, and a big car-sized next-maneuver card (next turn, distance, remaining distance + ETA) fed by `onTripStateChange`. Voice guidance is on (web Speech Synthesis — unproven in this WebView, see limits). Google Maps tile stays for browsing.
- Dashboard browser: sites that refuse to load inside a frame (Instagram, Uber, TikTok) can now open as the WebView's main document — the bridge is removed first (`removeJavascriptInterface`), so it is never exposed to a third-party page, and a small native ⌂ Home overlay (car dashboard and phone preview) brings the dashboard back and re-adds the bridge. The fallback page's "Try loading here again" is now "Open in dashboard browser". Login and typing work in the phone preview; in the car there is still no keyboard.
- Dynamic Island media pill: when music starts, a small white pill slides in at the top (track + play/pause) instead of the Media page opening by itself — tap it to expand to a mini-player with seek, it auto-shrinks ~10 s after a pause, and it never navigates away. The full Media page stays reachable from the rail music icon or the pill.
- Weather page, Google-Weather-style: the weather tile now opens a full page from one Open-Meteo call — Now hero (big temperature, condition, feels-like, today high/low), 24-hour strip, 10-day list with tap-for-detail, and condition cards (wind, humidity, UV, pressure, sunrise/sunset). Data: Open-Meteo, no key.
- Known limits: voice guidance is unproven in this WebView; the Ferrostar bundle loads as an ES module from a file:// page (needs the `allowUniversalAccessFromFileURLs` setting, already on since build 50 — unproven on the device until the preview test); search is untypeable in the car (chips and presets work; typing works in the phone preview); frame-refusing sites use the dashboard browser instead of the iframe; the Valhalla demo server is a courtesy service with fair-use limits — FOSSGIS asks published apps to notify them and send an identifying header (follow-up, not built yet).

## 0.42.0.51-research — 2026-11-23

- New web dashboard replaces the native dashboard: the light widget layout from the design (left icon rail, destination search + chips, app grid, big clock, GPS speed gauge, date, weather, Now Playing). It is a single local page (`assets/carhome/dashboard.html`, no server) shown on the car screen by one WebView.
- Phone bridge: the dashboard reads live phone data through a native bridge that only the local dashboard page can see — battery %, charging, Wi-Fi, mobile, Bluetooth, GPS speed, the track playing on the phone (title, artist, album art, position) with play / pause / skip / seek, and the Maps or Waze navigation instruction. When music starts playing, the Media page opens by itself. The bridge never touches the car session.
- GPS speed: the gauge uses the phone's GPS (new location permission, asked once from Advanced options or when the preview opens; without it the gauge shows --). Trip time, distance and average speed accumulate from GPS while driving and reset from the dashboard.
- YouTube stays parked-only: video tiles ask once per dashboard session to confirm the car is parked, in the page itself. Sites that refuse to load inside a frame (TikTok, Instagram, X, …) offer to open the real app on the phone instead.
- Preview on the phone now shows the new dashboard (same page, same bridge, same GPS speed) — Advanced options, "Preview the new dashboard on this phone (no car needed)". The old Apps launcher page is superseded by the dashboard's app grid; its files stay in the repo unused.
- Known limits: the search box has no keyboard on the car (the chips work by tap; typing works in the phone preview); fullscreen video is not supported yet (videos play inline); a Maps link that leaves the embed view can show an error inside the frame instead of opening the Maps app.

## 0.42.0.50-research — 2026-11-23

- Dashboard web apps fixed after the first preview test: YouTube now loads with a TV user agent, so youtube.com/tv shows the TV interface instead of redirecting to youtube.com; Google Maps stays in the WebView (its redirect to the Maps app is rewritten to the plain web address); the weather tile is now a live Open-Meteo card for Phnom Penh instead of the plain-text wttr.in page.
- Maps is now two tiles: a Leaflet + OpenStreetMap page centred on Phnom Penh (no account, no key, drag to pan, + / − to zoom) and Google Maps.
- Preview top bar: the note is shortened to "Preview" so it no longer wraps in portrait.

## 0.42.0.49-research — 2026-11-23

- Dashboard Apps launcher: a "▦ Apps" button on the dashboard opens a web launcher on the car screen, with tiles for YouTube, Maps, and Weather. Tap a tile and that web app opens full-screen; Home returns to the launcher, Close returns to the dashboard. YouTube asks once per session to confirm the car is parked.
- Preview on the phone: Advanced options has "Preview the dashboard web apps on this phone (no car needed)" — the same launcher and the same WebView settings, shown on the phone so it can be tried without the car. Touch, keyboard, and pinch work in the preview; on the car, taps and drag-scroll work, with no keyboard and no pinch.
- The launcher is a single local page (`assets/carhome/index.html`, no server); the WebView has JavaScript and storage on and no bridge to the phone, so the pages cannot touch anything on the phone. Spotify is not a tile yet — it needs a login typed in, and there is no keyboard on the car. Sound is the usual dashboard deal: the car's Bluetooth by default, AAC via CarLink if "Prepare audio via AionLink" was tapped.

## 0.42.0.48-research — 2026-11-18

- Reduce bass clipping (toggle in Advanced options): the audio is attenuated by 3 dB before AAC encoding, on both the mirror and Android Auto paths, so heavy bass no longer breaks up on the car's CarLink sound. Flip it on during a bass-heavy song and compare — the toggle itself is the test; turn the car volume up a notch to compensate.
- Check for updates: Advanced options checks GitHub Releases for a newer build (also once a day when the app opens, never during a drive) and shows "Update available" with a link to the release page. Nothing downloads or installs by itself.
- Dashboard: the media card now shows the album art and a track progress bar.

## 0.42.0.47-research — 2026-11-17

- Auto-reconnect after a drop: if a live session ends unexpectedly (network error, the car closes it, or the P2P link drops), the app retries by itself with QUICK (no code), max 3 attempts (right away, +15 s, +45 s), then falls back to the car watch. Never on a user Stop.
- Diagnostics export shows "Auto-reconnect: attempt N of 3 / idle".

## 0.42.0.46-research — 2026-11-17

- Rebrand to AionLink Open X: new name and logo (original A mark with the X blended into the road, a small i60 SUV, and the chain link over the car), new launcher icon on all densities. Package name unchanged (`org.aionlink.open.lab`), so settings and QUICK keys are kept.

## 0.42.0.45-research — 2026-11-17

- The car watch survives the car ending a session, a missed auto-scan, and the 10-minute alert cooldown; it restarts itself in all of those cases.
- AAC audio bitrate raised from 128 kbps to 256 kbps.
- Advanced options offers an "Allow full-screen alerts" button when the permission is not granted, and the diagnostics export shows the last car-found alert.

## 0.42.0.44-research — 2026-11-16

- The car watch restarts itself when the app opens while idle, when a session ends, and after an app update (it used to stay dead until the toggle was touched again).

## 0.42.0.43-research — 2026-11-16

- Every build now carries its version in the file name (`aionlink-open-x-0.42.0.<code>-research.apk`) so builds can be tracked.

## 0.42.0-research — 2026-11-10–16

- Simplified home and advanced screens; OpenHeadunit Lite as the Android Auto path.
- Quick reconnect without the code (QUICK): the first connection saves a long-term key for the car, later connections skip the code dialog. Proven in the car on 2026-11-16 — the i60 accepts QUICK.
- Car watch and projection mode picker: the app watches in the background for the car and notifies when it is near; the home screen picks Mirror, Dashboard, or Lite for the next connection (Lite default).
- Steering-wheel media keys: the car's UIBC key events go over the bridge to Android Auto (mirror/dashboard: to the phone's media session). The car was later found to send no presses at all (2026-11-17) — a car firmware limitation, not an app gap.
- Full-screen alert: when the watch finds the car, the notification opens the app by itself (needs the full-screen alert permission and the screen off or locked).
- The code dialog only appears on the PIN path, and closing it no longer kills a live QUICK session.
- The 5277 head-unit server probe was removed: it parked the Android Auto server and broke video (0 frames) on the next Lite connection.
- Wi-Fi lock held while the car link is up, to reduce P2P drops.
- Full-bitrate video in car mode (11 Mbps instead of the 3.9 Mbps relay bitrate).
- "Keep 30 fps when hot" toggle: at thermal SEVERE the bitrate still halves, but the frame rate stays at 30 fps.

## 0.41.0-research — 2026-11-08

- With Open Headunit as the source, Android Auto sound reaches AionLink through the bridge (PCM pipe) and is sent to the car in AAC; it no longer plays on the phone and needs no audio capture.
- The local test reports the KiB received through the bridge, the AAC frames, and the peak.
- Requires Open Headunit with `patches/open-headunit/bridge-audio.patch`. Verified only on the phone, without the AION.

## 0.40.0-research — 2026-11-07

- Captured audio reports its level every 5 s or when it goes silent, to tell whether Open Headunit sound reaches the car.
- Not verified with the AION; not installed: the shared signing key is missing on this PC.

## 0.35.0-research — 2026-11-06

- Car mode: AionLink's own panel (clock, music with controls, Maps/Waze navigation) sent to the car without screen capture, for use with the phone off.
- Car touch straight to the panel; foreground service during the session.
- Button to open Android Auto with Open Headunit (self mode) and bring it to the car in mirror mode.

## 0.34.0-research — 2026-11-06

- Sharper picture: encodes at the resolution the car requests (1920x960) with proportional bitrate (11 Mbps).
- “Image quality” button to fall back to the compatible 1280x720 mode if the car needs it.
- The screen-off probe runs in a foreground service, at 1920x960, with battery and temperature.
- Optional signing with `android/keystore.properties` and a race fix when closing RTSP.

## 0.28.0-research — 2026-11-03

- Own launcher with the apps the owner chooses, opened when AionLink is tapped in the car; can be turned off to share the screen only.
- Back and home buttons over the shared screen, for use from the car touch.
- Optional landscape during projection, restored when it ends or after an unexpected close.
- Still screen sharing: the phone must be on and unlocked. Not verified with the AION.

## 0.27.0-research — 2026-11-03

- The accessibility button warns if touch is inactive, and the log shows whether touches arrive with no active service.
- The probe compares the virtual-display view with direct drawing, with the phone locked.
- 0.26 confirmed on the AION about 30 frames/s and better streaming, as the owner reports; 0.27 not verified with the AION.

## 0.26.0-research — 2026-11-03

- The encoder is limited to the negotiated fps and requests low latency, to avoid the frame queue in the car.
- Optional minimum brightness during projection, restored when it ends or after an unexpected close.
- Diagnostics add frames/s, slow writes, per-session battery, and screen on/off.
- Local probe to tell whether an own display stays alive with the phone locked.
- 0.25 confirmed on the AION projection and touch, as the owner reports; 0.26 not verified with the AION.

## 0.25.0-research — 2026-11-02

- `AppStateChanged` is sent as `SEND_SYNC`, the only type the car's parser accepts; it used to go as `SEND`.
- The log adds the car's ACKs and the sent `AppStateChanged` with its fields.
- 0.24 confirmed on the AION the "AionLink" icon and methods 4 and 30 when tapped, followed by a close in about 65 ms; 0.25 not verified with the AION.

## 0.24.0-research — 2026-11-02

- Unsolicited notices from 0.23 removed: the AION closed the session 84 ms after `AppStateChanged`.
- With automatic AUTH, the connection does not start if capture is not ready, and each capture permission is good for a single connection.
- 0.24 not verified with the AION.

## 0.23.0-research — 2026-11-02

- After the car reads the app details, the phone sends once `AppStateChanged` (STARTED, show) and `NotifyMirrorState` (BACK_TO_FOREGROUND).
- The app uses id 2; `AppStateChanged` leaves the timestamp at 0, because the SDK player compares it with the video time.
- 0.22 confirmed on the AION mode 4 and reading the app list, but no picture; 0.23 not verified with the AION.

## 0.22.0-research — 2026-11-02

- AUTH also declares mode 4 (`APP_FULLSCREEN_CAST`), the only one the AION reports, due to the "integrated desktop screen casting" error.
- CONTROL answers the app list, its details, and `InvokeApp` with a single own app representing the phone mirror.
- 0.21 confirmed on the AION the error text and `workModes=4`; 0.22 not verified with the AION.

## 0.21.0-research — 2026-11-02

- On receiving `disconnect` (method 23) from the car, video and channels stop; it used to be ignored.
- Method 4 (car in foreground) requests a key frame.
- Car configuration request (method 24), with limited export and no Bluetooth address.
- Diagnostics log the car's messages and RTSP requests with timestamps, without content, plus the other M3 parameters.
- 0.20 confirmed on the AION RTP over TCP and `PLAYING`, but no picture; 0.21 not verified with the AION.

## 0.20.0-research — 2026-11-02

- RTSP no longer stalls at M3 when the receiver picks `RTP/AVP/TCP;unicast`.
- Video and audio over TCP: the phone connects to the `client_port` and frames with a 16-bit length.
- `server_port` always as the pair `15550-15551`; interleaved `SETUP` answers 461.
- Diagnostics export `wfd_client_rtp_ports`; not verified with the AION.

## 0.19.0-research — 2026-10-30

- Vehicle touch: UIBC server (4321), observed JSON, and gestures via an accessibility service.
- Phone audio captured (AudioPlaybackCapture) and sent as AAC inside the Wi-Fi Display stream.
- Passive encrypted MEDIA (57229) and SENSOR (57239) listeners; M4 declares UIBC and prefers AAC.
- No LPCM, pinch, or microphone; not verified with the AION.

## 0.18.0-research — 2026-10-30

- Phone CONTROL channel (57219) with bodies encrypted by the session key, heartbeat, and ACK.
- Own Wi-Fi Display source: RTSP M1–M7, MPEG-TS/RTP, and H.264 video from MediaProjection.
- Listeners open before AuthConfirm; button to authorize screen capture.
- No audio, touch (UIBC), or SENSOR; not verified with the AION.

## 0.17.0-research — 2026-10-30

- AUTH request with a positive sequence and workModes 257 observed on Samsung.
- HKDF-SHA256 derivation of the session key and sending of the encrypted AuthConfirm.

## 0.4.0-research — 2026-10-22

- Android USB/AOA module with detection, explicit permission, and descriptor open/close.
- Log of the ICCOA/CarLink accessory observed on Samsung and CarWith, without privileged permissions.
- Original incremental multiplexed reader with limits and six synthetic tests.
- Optional experimental start of RTSP/UIBC channels from static evidence, with no simulated session.
- Distinction between USB power, ADB/charging, host devices, and the AOA accessory.
- USB and Bluetooth available separately; no Bluetooth role imposed that is still unknown.

## 0.3.0-research — 2026-10-22

- Real GATT connection to the owner-selected BLE and service discovery.
- Recognition of UnionShare and metadata of known characteristics, without reading/writing values.
- Timeout, cancellation, protection against stale callbacks, and automatic link close.
- Explicit connect action and inspection result kept separate from the ICCOA session.
- Initial screen probe and Stop button on the S25; 23 automated tests passing.
- Target receiver clarified by the owner: ICCOA CarLink and Huawei Car; not CarbitLink.

## 0.2.0-research — 2026-10-22

- ADB reading of logs retained by UID and analysis of installed Samsung Auto 3.1.04.10.
- Documented OEM failure diagnosis; comparison of Samsung/Xiaomi/OPPO/CarLife routes.
- Static UCar header specification and an own offline reader with CRC and limits.
- BLE hints by observed UUID, without claiming compatibility or a session.
- Export with transport, signal, connectability, allowlisted UUIDs, and timestamps.
- Protection against BLE callbacks from earlier searches; button consistent with an active search.
- 6 Python tests and 14 JVM tests; APK built and updated via ADB on the S25.

## 0.1.0-research — 2026-10-21

- Local SHA-256 inventory, public signature, manifest, resources, DEX, and libraries.
- Apktool/JADX automation with logs and hash-separated outputs.
- Search with path/line/term indexes and metadata comparison.
- ELF inspection via NDK LLVM, without loading libraries.
- Modular Android Kotlin base, StateFlow, tests, Compose, and Bluetooth discovery.
- Unverified AION profile and exportable diagnostics without names or addresses.
- Documentation of limits, evidence, and stationary test procedure.

