package org.aionlink.open

/**
 * Build 66 — when a car session needs a screen-capture grant, and when the
 * phone is muted for it. Pure, so the JVM tests cover it.
 *
 * Android only grants screen capture through the system dialog (one tap per
 * grant). A MediaProjection stays usable while it is alive, but once it is
 * stopped its token is dead — a fresh consent is needed, and no API re-grants
 * silently, not even from a foreground service with the mediaProjection type.
 * So the app stops the share when the session ends and asks once, at
 * authentication, for the next connection.
 */
fun captureNeeded(
    mode: ProjectionMode,
    hasGrant: Boolean,
    audioPermitted: Boolean,
    route: SoundRoute = SoundRoute.SHARE_SCREEN,
): Boolean = when {
    hasGrant -> false
    // Mirror video is the phone screen itself: the grant is needed for
    // the picture whatever route the sound takes.
    mode == ProjectionMode.MIRROR -> true
    // Build 80: with Shizuku sound the dashboard needs no share grant
    // at all — its picture is its own, its sound is the loopback.
    mode == ProjectionMode.DASHBOARD && !routeNeedsShareForSound(route) -> false
    // Build 77: the owner reversed the build-76 Bluetooth choice -- the
    // dashboard asks for a share grant again, so its sound is AionLink
    // playback capture and the phone can mute completely. The grant is
    // still per-connection (Android kills it at session end), so the
    // dialog returns on every reconnect, knowingly. Without the
    // RECORD_AUDIO permission asking would be pointless.
    mode == ProjectionMode.DASHBOARD -> audioPermitted
    // LITE: the sound comes from the Open Headunit bridge, no capture.
    else -> false
}

/**
 * Build 68 — whether the RTP streamer must be created audio-capable. The
 * car asks for AAC in PLAY, but the capture grant can land AFTER PLAY (the
 * owner is still looking at the system "single app / entire screen" chooser
 * while the car already connected). Build 67 created the streamer with
 * `audio = withAudio`, which is false until the grant exists — so when the
 * grant landed late, [ProjectionSession.onCaptureGranted] started capture
 * into a streamer whose [TsRtpStreamer.onAudioFrame] silently drops every
 * frame and whose PMT never advertises AAC: capture ran, the phone was
 * muted, and the car heard nothing. The streamer must be audio-capable
 * from PLAY whenever the car asked for AAC and capture audio COULD flow
 * (permission granted, or the Open Headunit bridge) — whether or not the
 * grant has landed yet. A silent AAC PID with no frames yet is harmless;
 * a video-only streamer can never gain audio mid-stream.
 */
fun streamerAudioRequested(audioCodecIsAac: Boolean, audioPermitted: Boolean, audioFromBridge: Boolean): Boolean =
    audioCodecIsAac && (audioFromBridge || audioPermitted)

/**
 * Build 77: the phone mutes completely (every stream but alarm and
 * voice call -- see ProjectionSession.mutePhoneForSession) in mirror
 * and Lite whenever the stream starts, and in the dashboard when
 * AionLink capture audio will actually flow. A dashboard session
 * whose share was declined falls back to Bluetooth, which follows
 * the phone's media volume -- muting it would silence the car too
 * (the build-66 "connected but no sound" lesson), so that one case
 * stays unmuted.
 */
fun shouldMutePhone(mode: ProjectionMode, captureAudioFlowing: Boolean): Boolean =
    mode != ProjectionMode.DASHBOARD || captureAudioFlowing

/**
 * Build 71, issue 3 — the Wi-Fi gate before a car connection. Connecting
 * to the car needs direct Wi-Fi (Wi-Fi Direct P2P), but the app used to
 * start the whole connection and only fail afterwards, inside
 * P2pConnector.prepare ("Turn on Wi-Fi to prepare the link"), with no
 * clear state on the connection screen. The gate runs before ANY connect
 * work: Wi-Fi off means "do not attempt", with a plain-language notice
 * and a way to open Wi-Fi settings. Pure, so the JVM tests cover it.
 */
enum class WifiGate { READY, WIFI_OFF }

fun wifiGateState(wifiEnabled: Boolean): WifiGate =
    if (wifiEnabled) WifiGate.READY else WifiGate.WIFI_OFF

/**
 * Build 71, issue 2 — the share-then-connect gate. The app must ask for
 * screen share FIRST and WAIT until the owner finishes the share choice
 * (grants or declines) before it starts connecting to the car. Before
 * build 71 the connect was triggered from the car-found alert / the
 * auto-connect watch with no gate at all: the car drove PLAY timing
 * while the MediaProjection chooser was still open, and the connection
 * was already live before she had picked "single app" or "entire
 * screen". The gate fires exactly when [captureNeeded] says a grant is
 * missing and the gate has not already released or been declined for
 * this attempt. One prompt per connection: a decline releases the gate
 * (the connection proceeds without capture — dashboard video needs
 * none, audio falls back to Bluetooth) and the auth-time prompt is
 * suppressed for the rest of that attempt, so it never re-asks; a
 * 120 s timeout releases it too, so a missed dialog can never brick
 * auto-connect. Zero-tap auto-share is still impossible — Android
 * grants capture only through the system dialog — what this fixes is
 * the WAITING: the connect does not start until the share choice is
 * finished. Pure, so the JVM tests cover it.
 */
fun shareGateNeeded(
    mode: ProjectionMode,
    hasGrant: Boolean,
    audioPermitted: Boolean,
    gateReleased: Boolean,
    declinedThisAttempt: Boolean,
    route: SoundRoute = SoundRoute.SHARE_SCREEN,
): Boolean =
    !gateReleased && !declinedThisAttempt && captureNeeded(mode, hasGrant, audioPermitted, route)
