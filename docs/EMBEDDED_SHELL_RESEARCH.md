# Embedded shell service — research (branch: embedded-shell)

Date: 2026-12-21. Status: research only, no code yet. Main stays on Shizuku.

## Question
Can AionLink provide Shizuku's core function itself, so there is no
separate Shizuku app to start?

## Short answer
Yes, in principle. An app cannot grant itself shell privilege, but it
can do what Shizuku does: pair with the phone's own wireless-debugging
adbd once, then connect to adbd on localhost and start its own
shell-uid (2000) service process. After that, sound capture and
mini-app display run in that process exactly as they run in the
Shizuku user service today; only the transport changes.

## How it works
1. One-time pairing (Android 11+ wireless debugging): user opens
   Developer options > Wireless debugging > Pair device with pairing
   code, enters the 6-digit code + pairing port in AionLink.
   Protocol: SPAKE2 key exchange over TLS 1.3, PeerInfo exchange.
   AionLink stores its RSA key/cert; pairing survives reboots unless
   Android revokes it.
2. Connect: adbd advertises _adb-tls-connect._tcp via mDNS with a
   rotating port. AionLink discovers it (NsdManager), opens TLS ADB
   connection authenticated by the paired key.
3. Start service: over the ADB shell channel, run our starter, e.g.
   CLASSPATH=<apk> app_process / org.aionlink.open.ShellServiceMain
   (same technique as Shizuku/scrcpy server). The process runs as
   shell uid, registers a binder (via a content-provider / socket
   handshake back to the app, as Shizuku does).
4. Bank mode unchanged: Bank ON stops the service + wireless
   debugging off (ABA clean); Bank OFF / car connect re-enables
   wireless debugging, reconnects, restarts service automatically.
   No Start tap, no third-party app.

## Library options
- MuntashirAkon/libadb-android 3.1.1 (JitPack): pure Java, covers
  BOTH pairing (SPAKE2+HKDF+AES-GCM) and TLS connect (A_STLS).
  Dual-licensed GPL-3.0-or-later OR Apache-2.0 — compatible with
  this repo's GPL-3.0-or-later. Needs Conscrypt
  (org.conscrypt:conscrypt-android, ~2-4 MB/ABI) + spake2-android
  JNI + bcprov. Battle-tested in App Manager; no upstream security
  audit (its README says so) — pin version, review before release.
  Precedent: other apps replaced Shizuku with this exact stack and
  verified pair->connect->shell on-device (Android 16).
- flyfishxu/Kadb (Kotlin Multiplatform): pairing + shell + mDNS
  artifacts, newer/less proven on-device for self-pairing.
- mobile-dev-inc/dadb: clean connect API, pairing long missing.
- Bundled adb binary (LADB style): heavy, brittle, licensing of
  AOSP binary; rejected.

Recommendation: libadb-android 3.1.1 + Conscrypt, behind a single
ShellBridge entry point; no other module speaks ADB protocol.

## What changes in AionLink
- New: pairing wizard UI, key storage (app-private), mDNS discovery,
  ADB connect/retry, starter invocation, binder handshake.
- Reused as-is: ShizukuAudioService logic (sink, mini display,
  keep-alive) becomes ShellService logic; AIDL surface can stay.
- Removed eventually: Shizuku API dependency, manager detection,
  START broadcast retries (Builds 112/115), stealth-package handling.
- BankMode: same settings flips; start/stop now ours.

## Risks / unknowns (need device proof)
- Pairing UX on API 37: code+port transcription, notification entry
  like Shizuku, or split-screen. Ports rotate; mDNS must work on
  car Wi-Fi Direct network / no Wi-Fi — wireless debugging usually
  needs a Wi-Fi network; car connect may not have one. TEST FIRST:
  does adbd stay reachable on loopback with Wi-Fi off / Wi-Fi Direct?
- ABA: shell process running is still detectable in principle;
  Bank ON must stop it (already the design). No hiding.
- Key revocation / pairing expiry behaviour on Pixel API 37.
- Conscrypt size + 16 KB page-size native libs.
- Conflict if user also runs Shizuku/LADB (ADB client families can
  fight); we would be the only client once Shizuku is removed.
- Security: stored ADB key = shell access for whoever extracts it;
  keep in app-private storage, never log, loopback only.

## Phased plan
1. Spike (this branch): pairing wizard + connect + `id` shell probe,
   log uid=2000(shell). No feature migration.
2. Starter + binder handshake; port sound capture; A/B vs Shizuku.
3. Port mini-app display; Bank mode start/stop ours.
4. Remove Shizuku dependency; update docs/release notes.

Gate: phase 1 must prove pair+connect+shell on Natasha's phone
(API 37), including Wi-Fi-off / car-network case, before phase 2.
