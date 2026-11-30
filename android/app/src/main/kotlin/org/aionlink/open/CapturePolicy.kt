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
fun captureNeeded(mode: ProjectionMode, hasGrant: Boolean, audioPermitted: Boolean): Boolean = when {
    hasGrant -> false
    mode == ProjectionMode.MIRROR -> true
    // Dashboard video needs no grant, but its AionLink audio is playback
    // capture, which needs one — and the RECORD_AUDIO permission, without
    // which asking would be pointless.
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
 * Mirror mutes whenever its stream starts, as before. Car mode mutes only
 * when AionLink capture audio will actually flow: muting a grant-less
 * dashboard session silenced the car too, because its Bluetooth audio
 * follows the phone's media volume — that was the "connected but no sound"
 * on reconnect, not just missing capture audio.
 */
fun shouldMutePhone(carMode: Boolean, withAudio: Boolean, audioFromBridge: Boolean): Boolean =
    if (!carMode) true else withAudio && !audioFromBridge
