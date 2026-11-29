# Changes

## 0.42.0.63-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

- Fix 1 — GNav (Naomi's screenshot 213859: Khmer "Open Google Maps app?" popup + tiles offset/misaligned): two causes, two fixes. (a) The popup: Google serves the *mobile* Maps site to the GNav WebView's mobile user agent, and the mobile site shows an app-open interstitial ("បើកកម្មវិធី Google ផែនទីឬ?" / "Open Google Maps app?") — a DOM overlay, so `shouldOverrideUrlLoading` alone cannot dismiss it. The WebView now sends a **desktop user agent** (Chrome 120 on Linux x86_64), so Google serves the desktop site, which has no app-open prompt. App-open links are still intercepted as a second layer: new pure `rewriteMapAppUrl()` (`DashboardBridgeData.kt`) rewrites `geo:` / `comgooglemaps://` / `google.navigation:` links into the Google Maps web page (centre `@lat,lng,15z`, search `/search/<q>`, directions `/dir/?api=1…`) and swallows `market://` / `tel:` / `sms:` / `mailto:` — nothing escapes to the Maps app. (b) The tile offset: `useWideViewPort`/`loadWithOverviewMode` were both true, so the desktop page laid out at a 980px overview zoom inside the view — now both false, the page lays out at the view's own CSS width. Geolocation grant (Google's blue dot) is kept. (c) Root cause behind BOTH the GNav offset and the YouTube cut-off: `StageOverlay.show()` added the stage origin to the **unscaled** design offset (`leftMargin = (stageX + x) * density`) while width/height were scaled — on the phone preview (fit scale ~0.43) every native view sat ~250px too far right and down and ran off the right edge. Margins are now `(stageX + x*s) * density` via pure `stageOverlayMargins()`; the build-62 verification claim (on-screen 106.67/86.67) was the *intended* math, not what the code did.
- Fix 2 — YouTube standalone + no Home pill overlap (Naomi's screenshot 213843: player black/empty, Trending cut off at the right edge, Home media pill overlapping the YouTube view): GNav and YouTube are now **standalone full-stage screens, like Weather** (Naomi: "displayed standalone like weather") — each takes the whole stage right of the rail (`stageViewRect()` now returns x=insetX, y=0, w=1920−insetX, h=stageH; the old 130px top inset and the measured bottom inset are gone), rail stays visible and tappable beside them, no dashboard Home pills/chrome floating over them. While YouTube is open the page adds `yt-open` and hides all Home chrome including the media pill (`visibility:hidden` rule); when YouTube is the current source the pill still shows "YouTube — [title]" and drives YouTube once back on Home (build 62 fix #4, unchanged). `gnav-native` is set only when the native GNav view actually opens, so the fallback message keeps its chrome. The empty player now says "Tap a video to play" instead of a black void. `hideGNav()`/`hideYouTubeScreen()` no longer call the bridge on every rail tap — only when the view is actually open (they were firing `gnavHide()`/`ytHide()` on every screen switch).
- Fix 3 — Media queue tap actually plays (Naomi's screenshot 213942: YT Music, tap still toasted "The phone can't start a queue item from here yet"): YT Music's MediaSession advertises Next/Prev but neither skip-to-queue-item nor play-from-media-id, so build 62's honest `false` was correct but useless. New fallback in `CarInfoListener.playQueueIndex()`: when the direct jump is unavailable, it **walks** the queue with `skipToNext`/`skipToPrevious` from the current index toward the target (pure plan `queueStepPlan()` in `DashboardBridgeData.kt`: direction + step count, null when unsupported/already there/out of range), re-locating the target by queue id and verifying the live active row after every step, bounded at 10 steps / 150 ms settle per step (~1.5 s max, on the bridge thread, not the UI thread) and stopping honestly if the session ignores a skip or the target leaves the queue. The tap now plays the track in YT Music; if the walk cannot reach it, the honest toast stays. The walk itself cannot run in JVM tests (needs a real MediaController) — the plan function is unit-tested against a YT Music-style session, and the shell is compile-verified.
- Dynamic fit (Naomi: "the size is not fit the viewing device. Shall we make it fit all devices screen size (dynamic)?"): this **reverses** the fixed-1920×960 viewpoint rule from v0.5.2. New default **"Fit screen"** mode: the stage keeps its 1920-wide design grid but its height follows the device — `stageH = 1920 × viewport aspect`, scale `s = box.w/1920` — so the stage fills the whole screen on any device (car 1920×960 → stage 1920×960, s=1, identical to the old car view; phone landscape 844×390 → stage 1920×887, s=0.44; phone portrait 390×844 → stage 1920×4155, s=0.203). Nothing reflows, nothing stretches, nothing is cut off. Honest limit in the code: on a portrait phone the text is small, as any landscape dashboard is — the mode guarantees fit, not a portrait redesign. **"Current screen"** mode keeps the old fixed 1920×960 viewpoint (scale = min(vw/1920, vh/960), letterboxed). Settings toggle ("Screen fit": Fit screen / Current screen, with a one-line description of each) switches live — re-fits immediately, re-sends the native GNav/YouTube rects — and persists in `nightmap.session.v1` (`settings.fitMode`, default `'fit'`).
- Test controls removed (Naomi: "remove the test on the menu"): the whole `#testPanel` div is gone (rail-style buttons, accent swatches, Clear route, Screen fit readout, Reset order, menu-order list, Close), the TEST rail button is gone, and the Settings screen is now the only place for rail style / accent / menu order. Stale "mock"/"test" wording cleaned up too: bridge strip id `bpMock` → `bpLive`, the "in this test" empty states (stations, calendar), the "cannot be opened from this preview" toast, the "preview call" comment. `NightMapTest` hooks stay (dev-only, invisible).
- Notifications act like real ones (Naomi: "for notification please make it act like a real one with alert (notify)"): a new arrival from the phone bridge now shows a **heads-up banner** over whatever screen is open — app icon tile (initials + app colour), app, sender, message, Open + ✕ — for 8 s, one at a time, queued. Open (or tapping the banner) opens the app on the phone like tapping the row; ✕ hides only the banner (notification stays in the list and on the badge). No banner while the Notifications screen is open (the new row landing at the top, highlighted, IS the alert) and none while a native GNav/YouTube view covers the stage (arrivals queue and appear when the driver returns to a dashboard screen). Real bug found by the harness, fixed in this build: `renderAlerts()` was only ever called from `showAlerts()`/pushes, so the first bridge push was itself the first render and its arrival was swallowed into the baseline (`notifKnown` null → no banner ever on the first arrival). The baseline is now established by a `renderAlerts()` call at load.
- Verified: JVM unit tests **69/69 locally** (53 previous + 16 new: `queueStepPlan` forward/backward/unsupported/already-there, YT Music-style session walk, `rewriteMapAppUrl` for geo/comgooglemaps/google.navigation/store+phone swallows/web passthrough, `stageOverlayMargins` incl. the build-62 screenshot numbers); jsdom harness `~/workspace/jsdom-test-63/build63-smoke.js` **54/54** (standalone full-stage GNav/YouTube rects at car size, yt-open hides the media pill, gnav-native hides the dashboard GNav chrome, dynamic fit math at car / phone landscape / phone portrait, fixed mode + session persistence + live toggle via the Settings buttons, notification banner show/Open/X/suppressed-on-alerts-screen/queued-during-YouTube, no test-panel elements, queue tap wiring); `node --check` clean on the extracted page script. Still needs Naomi's phone/car test: GNav with no app popup + aligned tiles, YouTube fitting fully with Trending visible and no pill overlap, queue tap playing the track in YT Music, the fit toggle on her phone, the notification banner on a real arrival. That test decides the merge to main.

## 0.42.0.62-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

- Fix 1a — Home direction now starts even when Ferrostar/Valhalla cannot route (Naomi: "Home can't start direction"): Valhalla is alive (verified live: status 200, real route POST 200 in 0.73s, CORS `*`), so the failure is inside the on-device Ferrostar/Valhalla path, not the endpoint. `startNextLeg` now races `FerrostarNav.routeTo` against a 15 s timeout (and stops Ferrostar first on timeout, so a late answer cannot draw a second route), then falls back to a direct OSRM route (`router.project-osrm.org`, verified live) drawn on the raw MapLibre map as a `nightmap-osrm-route` line in the app accent, with the maneuver card and ETA filled from the first OSRM step + duration/distance, and a 60 m arrival check in the 1 s GPS interval that advances to the next leg or clears the route. If Ferrostar never loads, the search → route flow goes straight to OSRM. Honest limit: the fallback has no turn-by-turn voice or live maneuver updates — the card shows the first instruction until arrival.
- Fix 1b — Home and Work can be edited (Naomi: "no way to edit Home and Work"): the saved-places rows now show **Edit** (when set) / **Set** (when unset) plus a **Here** button that sets Home/Work to the phone's GPS fix in one tap (no typing — the car virtual display has no keyboard; it refuses with a toast when there is no GPS fix instead of saving the Phnom Penh default) and a ✕ Clear when set. The search-pick Set flow is unchanged (works in the phone preview where a keyboard exists). Same `nightmap.places.v1` list as before, so existing saved places survive.
- Fix 1c — Map type now works (Naomi: "map type not working"): Road/Satellite/Both were a dead control in the car — `setBasemap` only toasted "not available in the car map yet" for sat/both, and `initMap` forced Road. The car `style.json` already carries an Esri satellite raster layer (`satellite`, index 1, below the vector layers), so `setBasemap` now actually toggles it: Road = raster hidden + vectors shown, Both = raster shown under roads/labels, Satellite = raster shown + vector style layers hidden (layer ids captured once from `map.getStyle()`, excluding `satellite`/`background`). Runtime layers (Ferrostar route, GPS dot, dest/stop pins) are never touched, so a live route stays visible in every mode. `initMap` now restores the saved mode instead of forcing Road.
- Fix 2 — GNav and YouTube fit the viewpoint (Naomi: "Google map too big, not fit the viewpoint"): build 61's `StageOverlay` laid native views out at the FITTED size (design × fit scale) in dp, but a native view renders its own content at native scale — Google's UI and the YouTube screen came out ~2× the dashboard's scale on the phone preview (dashboard text is drawn at design size and scaled down by `fit()`; the native view's text was drawn at fitted size and not scaled). The fix applies the v0.6.4 embed rule to native views: the page now passes the DESIGN rect (insetX, 130, DESIGN_W−insetX, DESIGN_H−130−bottomInset) plus the fit scale and the stage origin, and `StageOverlay` lays the view out at design size and scales it by `fit()` about the top-left corner (pivot 0,0). Verified by fitted-box math in jsdom, not by eye: at the car size (1280×640 CSS, s=0.667) the YouTube rect is (160,130,1760,830) design → on-screen (106.67,86.67,1173.33,553.33), and GNav (160,130,1760,650) → h 433.33 — exactly the old fitted footprints, now with Google rendering at the dashboard's own scale.
- Fix 3 — YouTube layout like the official app (Naomi: "YouTube layout" + "let add the same function as the official"): `YouTubeScreenView` is a full rewrite — NO "‹ Dashboard" back button (it is already inside the dashboard; the rail is the way back), search at top with suggestions/history dropdown, preset chips (Trending/Music/Kids songs/News/Cartoons) + Library, landscape two-pane (player left, Up next right) / portrait stacked, fullscreen toggle (player-only + floating exit button), and the player with built-in controls. Official functions added, all without a Google account: related videos under/next to the player (which also become the Next/Prev list), comments on a video (loaded on first expand), channel view (channel's videos via the extractor's channel tab), expandable video description, like/dislike counts shown (display-only), quality selection (DASH resolutions ≤ the video's, Auto default), playback speed 0.25–2×, search suggestions + search history kept locally on the phone, and a local Watch Later / liked list kept on the phone (SharedPreferences, `YouTubeLibrary`). Deliberately LEFT OUT, no dead buttons: Subscribe, posting comments/likes, and synced watch history / liked videos — all need a Google account, and there is no sign-in in this build, by design. New extractor APIs (`details()`, `comments()`, `channel()`, `suggestions()`) verified against the real NewPipeExtractor 0.27.1 jar before writing.
- Fix 4 — Home media pill and Media screen now drive YouTube (Naomi: "Home media control must work with YouTube"): the dashboard media system gains a third source — YouTube (via new bridge methods `ytNowPlaying()`/`ytPlayPause()`/`ytPause()`/`ytNext()`/`ytPrev()`/`ytSeek()`, backed by `YouTubeSession`, which now pauses phone media when a video starts and exposes position/duration/speed/quality/current list). When a video is loaded and the phone is not itself playing, the Home pill and Media screen show "YouTube — [title]" with the video thumbnail and drive the YouTube player — same pill, same transport (play/pause, next/prev through the related list, seek, progress). One source at a time, same rules as radio/phone (v0.7.0/61): starting a station pauses YouTube, starting phone music pauses YouTube, starting a video stops the stream and pauses the phone. A paused video still counts as the current source so the pill can resume it.
- Fix 5 — Queue tap plays the track (Naomi: "Music queue not selectable"): two layers of the same lie were found and fixed. (a) `CarInfoListener.playQueueIndex()` called `transportControls.skipToQueueItem(queueId)` and returned `true` unconditionally — but that call is fire-and-forget and many media apps do not implement it (the base `MediaSession.Callback.onSkipToQueueItem` is a no-op), so the tap was silently ignored while the function claimed success. It now checks `playbackState.actions` first (`queueJumpStrategy`: `ACTION_SKIP_TO_QUEUE_ITEM`, else `ACTION_PLAY_FROM_MEDIA_ID` + mediaId, else honest `false`) and returns the real answer. (b) The page wrapper `PhoneBridge.playIndex(i)` ignored the Kotlin boolean entirely and always returned `true`, so even a `false` read as success with no toast. It now returns the real boolean, and a refused tap toasts "That app can't start a queue item — use its own app to pick a track". `QueueTrack` now carries `mediaId` (filled from the session queue description) so the play-by-id fallback works.
- Verified: jsdom harness `~/workspace/jsdom-test-62/build62-smoke.js` **49/49** (design rects + scale/stage for GNav and YouTube, map modes toggling the satellite raster and vector layers, Ferrostar-rejects → OSRM fallback line + maneuver card + ETA, Home/Work Here/Set/Clear, YouTube pill + Media screen + phone takeover, queue tap with a refused and an accepted `playIndex`); JVM unit tests **53/53 locally** (41 previous + 12 new: `formatShortCount`, `YtVideo.uploaderUrl`, `YouTubeLibrary` encode/decode/toggle/history, `queueJumpStrategy`); the 8 core Kotlin files compile cleanly against the real media3 1.7.1 AARs + android-35 (hosts need CI — see PROGRESS). Still needs Naomi's phone/car test: direction actually starting in the car (Ferrostar or OSRM fallback), Home/Work edit, map modes, GNav at dashboard scale, YouTube official-style layout + functions, pill driving YouTube, queue tap against her real media app (Spotify etc. — whether it implements skip-to-queue-item decides if the tap works or the honest toast appears). That test decides the merge to main.

## 0.42.0.61-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

- Fix 1 — Home map off again (Naomi's screenshot 190115): the build-60 port had dropped the `.map-fixed` CSS rule, so `#mapFixed` was a static block, `fit()`'s left/top were ignored, and `#ferrostarMap` (absolute, inset 0, no positioned ancestor) sized to the viewport — the Ferrostar map painted full-bleed, cut at the top by the phone status bar. The rule is restored (`position:fixed; inset:0; z-index:0`, plus the `.map-fixed svg.schematic` rule), so `fit()`'s correction loop can now pass and the rendered map box equals the stage box. Verified in jsdom at phone-landscape (1180×540, scale 0.563) and car size (1280×640 CSS, scale 0.667): map box == stage-wrap box in both.
- Fix 2 — GNav stops framing Google (Naomi's screenshot 190122: `ERR_BLOCKED_BY_RESPONSE` on the `output=embed` iframe): the framed embed is gone entirely (`gnavSetFrame`/`gnavViewUrl` embed paths, `#gnavFrame`, `#gnavFixed`, the frame load listener, the dashboard's own place card that stood inside the frame). GNav now loads the FULL google.com/maps page in its own separate native WebView (`AppsWebView.createGnavWebView`: JavaScript on, DOM storage on, mobile user agent, NO JavascriptInterface — the bridge is never exposed to Google; WebViewClient rewrites `intent://` to https and keeps navigation in-view; WebChromeClient grants geolocation to google.com so Google draws its own real blue dot). The page passes the native view its rect (`stageViewRect`, re-sent from `fit()` while GNav is open): right of the rail, below the top chrome, above the bottom stack — the bottom inset is MEASURED from the rendered stack (~170 closed, ~610 with the Directions sheet open, fallbacks 180/630), so the sheet never hides under the view. URLs are the full-page forms: centre/Your location `/@<lat>,<lng>,14z`, search `/search/<place>`, directions `/dir/?api=1&origin=..&destination=..&travelmode=..` (two-wheeler → bicycling, as before). The Directions sheet closes on Go so the route is visible in the full rect; Google's own search box, blue dot, place cards and Directions are NOT duplicated in dashboard chrome. The dashboard keeps its Find-a-place pill, Directions sheet and Your-location pill, now calling `gnavNavigate(url)`. Live Google rendering in the new WebView cannot be tested from the sandbox — Naomi's phone re-test is the proof.
- Fix 3 — YouTube is its own dedicated rail menu again, EMBEDDED in the dashboard (Naomi: "can we have it display in the dashboard screen like the embedding approach?"): the native YouTube screen now sits inside the dashboard viewpoint — inset to the stage's viewable area (right of the rail, below the top chrome, at the 1920×960 design size scaled by `fit()`), rail visible and tappable beside it — NOT a full-screen takeover. Same rect-passing as GNav (`stageViewRect(0)` via the bridge; `fit()` re-sends while open, deduped when the rect has not moved). New `StageOverlay` class positions any native view from a page-passed rect (dp == CSS px) and only fires show/hide on real visibility transitions, so a reposition never re-attaches the player or reloads the page. New rail order (recorded): Home, GNav, Media, YouTube, Phone, Weather, Nearby Places, Apps & Web (middle), Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings pinned last — YouTube after Media, with its own play-triangle-in-rounded-rect icon (not the generic play icon). The YouTube tile inside Apps & Web is removed (tile, APPS entry, `appsOpen` branch). Leaving YouTube (any other rail tap, or the screen's "‹ Dashboard" back) hides it via `ytHide()`; audio keeps playing while hidden, as before. The YouTube playback fix from build 60 is untouched (progressive + video-only streams, DASH manifests via `YoutubeOtfDashManifestCreator`, `media3-exoplayer-dash:1.7.1`) and the 41 JVM tests still pass — but playback itself is still NOT confirmed: Naomi has not confirmed the Lady Gaga video plays, her phone re-test is still the proof.
- Parity check (Naomi, top priority: "the behavior of the dashboard in AionLink is not the same [as] the one from dashboard git"): systematic side-by-side of `drive-dashboard-staging/index.html` (v0.7.9) vs the car `dashboard.html` — function diff (221 web vs 210 car, only Leaflet-gesture vs Ferrostar replacements differ), ID diff (identical except `map`/`mapAttr` vs `ferroCore`/`ferrostarMap`), full script diff, mock-vs-real bridge shapes. Four port gaps found and fixed in this build: **G4** `dial()` returned Unit, so the page always toasted "Couldn't open the phone dialer" even though ACTION_DIAL fired — now returns Boolean; **G5** `mediaPlayIndex` did not exist on the real bridge, so tapping a Media queue row did nothing — now `CarInfoListener.playQueueIndex()` via `skipToQueueItem(queueId)`; **G6** the route line was Ferrostar's hardcoded bundle blue (#3478f6), not the app accent — `syncRouteColor()` now repaints the `route` layer in the accent on route start, trip events and accent change; **G7** stops were only listed, never routed — legs now chain (stops in order, then destination) through `routeTo`, advancing on Ferrostar `Complete` events. Documented as INTENDED differences (not gaps): Ferrostar/MapLibre engine vs Leaflet+Esri (native pan/zoom/two-finger twist+pinch; Road-only map mode — no satellite style in the bundle; no route alternates — `routeTo` takes one destination); real bridge vs mock (real GPS/media/notifications/calls/calendar, no fake data); native YouTube vs Materialious; real dialer vs fake in-app call screen. Full difference table in `docs/PROGRESS.md`.
- Verified: `node --check` clean; new jsdom harness (`/tmp/jsdom-test/build61-smoke.js`, fake real bridge + fake FerrostarNav/MapLibre map) **58/58** — Fix 1 geometry at both sizes, YouTube rail + embedded rect + fit re-send dedupe, GNav full-page URLs + sheet shrink/restore + hide on leave, queue tap → `mediaPlayIndex(1)`, route colour repaint, leg chaining through two `Complete` events; `StageOverlay.kt` compiles clean against the real android-35 jar; the seven edited Kotlin files compile with no new errors vs the build-60 baseline (only the pre-existing missing-androidx/media3/coroutines errors of the sandbox — CI is the definitive compile proof); **41/41 JVM unit tests pass locally**. Still needs Naomi's phone/car test: live Google Maps rendering + blue dot in the new GNav WebView, YouTube playback with sound, the embedded insets on the real car screen, Ferrostar rendering + Valhalla legs with real stops — that test decides the merge to main.

## 0.42.0.60-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

- Full Night Map dashboard, not Home-only: build 59's `dashboard.html` was Home-only (the other rail screens toasted "coming in a later build"), which is what Naomi found when she tested it. Build 60 ports the whole web preview (drive-dashboard v0.7.9, all 14 screens — Home, GNav, Media, Phone, Weather, Nearby Places, Apps & Web, Radio & Podcasts, Notifications, Voice, Calendar, Phone Status, Settings) into `assets/carhome/dashboard.html`, wired to the real DashboardBridge. Home keeps the real Ferrostar map (bundle + `style.json` already in carhome); the other screens come from the preview. No mock bridge is bundled or used in the car build — the preview's mock data (fake track, fake GPS speed, fake notifications/calls/events, fake volume) is gone with it, and every screen degrades honestly where the real bridge has no data yet. The old Apps launcher (`index.html`, YouTube tile to youtube.com/tv, "Parked only") is replaced by a redirect to `dashboard.html`; it had no callers anyway — the car loads `dashboard.html` via `AppsWebView.dashboardUrl()` (local HTTP server, file:// fallback).
- Real bridge for every menu (new `DashboardBridge` methods, `CarInfoListener` captures phone notifications now): notifications from the phone (bounded list, newest first, dismiss/clear also cancel on the phone; `CarModeDisplay` pushes `PhoneBridge._push('notifications')` on change), recent calls from CallLog, calendar events from CalendarContract, phone media volume (AudioManager STREAM_MUSIC), the media-session queue when the app shares one, and the curated Featured radio stations (Groove Salad, Night Drive/Fluid, BBC World Service, two NPR Up First episodes — real stream URLs, played by the dashboard's own `<audio>` element). Manifest gains `READ_CALL_LOG` + `READ_CALENDAR` (methods return `[]` without them; no runtime-permission flow yet). Also fixed `openApp(pkg)` to return Boolean — the page checks it, so notification taps previously always read as "cannot be opened".
- Phone calls are real now: tapping a favourite/recent/dialled number opens the phone dialer (ACTION_DIAL) and the dashboard never shows its fake in-app call screen; call audio stays on the phone / car Bluetooth hands-free. The "calls stay in this preview — no real call" notes are gone.
- YouTube playback fix (Naomi, build 59: search works, "Die With A Smile" said "No playable stream"): the extractor never read `videoOnlyStreams`, so the video-only + audio merge could never fire — it now maps progressive + video-only streams, and reads stream content via `getContent()` (the old `getUrl()` is null for DASH/OTF streams). OTF streams get a DASH manifest generated on-device (`YoutubeOtfDashManifestCreator`); ExoPlayer plays DASH via a new `media3-exoplayer-dash` dependency, capped at 720p. Failures now surface YouTube's real reason (bot-gate "confirm you're not a bot", age/private/geo/premium/paid) instead of the generic "No playable stream". Honest limit: no real stream URL for that video could be resolved from this machine (JVM networking is blocked here), so the phone re-test is the proof — and if the video is bot-gated or SABR-only (extractor 0.27.1 has no SABR support), it still will not play, but it will now say why.
- YouTube is no longer stuck vertical: the native screen relayouts to a two-pane landscape view (player left, results right) on the car display and when the phone rotates; the phone preview requests sensor-landscape while YouTube is up and restores on hide (`AppsPreviewActivity` now has `configChanges` so rotation no longer recreates the activity and drops the view). The YouTube rail item from build 59 is gone — YouTube is a tile inside Apps & Web again, matching the approved rail order.
- Verified: 40/40 jsdom assertions on the ported dashboard with a fake real bridge (every screen opens, Media/queue/volume, Phone recents + dial, Notifications + badge, Calendar, Radio stations, YouTube tile calls `ytShow`, map fails honestly at 12 s without Ferrostar); `node --check` clean; all `$('id')` references resolve. 41/41 JVM unit tests pass locally (22 YouTube incl. 12 new DASH/error cases, 19 bridge-data incl. station list, queue shaping, calendar shaping); YouTube extractor/session/view compile cleanly against the real media3 1.7.1 AARs including exoplayer-dash. Two port bugs found and fixed in testing: `fit()` still sized the deleted Leaflet square, and `initMap()` never retried once the deferred Ferrostar bundle arrived (now retries every 500 ms, honest failure at 12 s). Live Ferrostar rendering, Valhalla routing, voice guidance, real notifications/calls/calendar/queue on the phone, and YouTube playback with sound still need Naomi's phone/car test — that test decides the merge to main.

## 0.42.0.59-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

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
## 0.42.0.57-research — 2026-11-29 (branch feature/native-youtube — NOT on main)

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
