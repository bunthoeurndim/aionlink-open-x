package org.aionlink.open

/**
 * Build 80 — sound route choice. Pure, so the JVM tests cover it.
 *
 * Two ways phone sound reaches the car:
 *  - SHARE_SCREEN (the original): the system share dialog grants playback
 *    capture of ALL media sound; the phone is muted completely so the
 *    copy on the speaker does not echo. One tap on every connection.
 *  - SHIZUKU: a user service running with shell privileges registers an
 *    audio-policy loopback mix. Matching playback is REROUTED to the
 *    loopback (not copied), so no share dialog and no phone mute: in
 *    ALL mode every media/game/unknown stream goes to the car; in APPS
 *    mode only the chosen apps do and the rest keeps playing on the
 *    phone speaker.
 *
 * The toggle only takes effect while Shizuku is installed, running and
 * has granted AionLink permission; otherwise the route falls back to
 * SHARE_SCREEN for that connection (the saved choice is kept, so it
 * works again once Shizuku is back — e.g. after a phone restart).
 */
enum class SoundRoute { SHARE_SCREEN, SHIZUKU_ALL, SHIZUKU_APPS }

enum class ShizukuSoundMode { ALL, APPS }

fun effectiveSoundRoute(useShizuku: Boolean, mode: ShizukuSoundMode, shizukuReady: Boolean): SoundRoute = when {
    !useShizuku || !shizukuReady -> SoundRoute.SHARE_SCREEN
    mode == ShizukuSoundMode.ALL -> SoundRoute.SHIZUKU_ALL
    else -> SoundRoute.SHIZUKU_APPS
}

/**
 * Whether this route still needs the share-screen grant for SOUND.
 * Mirror video always needs the grant for the picture itself; that is
 * [captureNeeded]'s job, not this function's.
 */
fun routeNeedsShareForSound(route: SoundRoute): Boolean = route == SoundRoute.SHARE_SCREEN

/**
 * Phone volume mute per route. The loopback reroutes matching sound
 * away from the speaker, so muting would only silence the apps the
 * owner wants to hear on the phone (APPS) or the ringtone (ALL).
 * Share-screen capture is a copy, so it keeps the complete mute.
 */
fun routeMutesPhone(route: SoundRoute): Boolean = route == SoundRoute.SHARE_SCREEN

/** Saved app-picker selection: package names, one per line. */
fun encodeSoundApps(packages: Collection<String>): String =
    packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted().joinToString("\n")

fun decodeSoundApps(saved: String?): Set<String> =
    saved?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

/**
 * Build 213: usages the shell loopback mix matches in ALL mode.
 * MEDIA/GAME/UNKNOWN alone left Google Maps guidance
 * (USAGE_ASSISTANCE_NAVIGATION_GUIDANCE) on the phone speaker.
 * Guidance/sonification are matched by usage on the loopback rule;
 * privileged playback capture is NOT used (222: Android caps it at
 * 16 kHz mono, which broke the 48 kHz stereo mix in 213-221).
 * Voice-communication usages are the
 * VoIP-call attempt (WhatsApp etc. play remote voice as
 * USAGE_VOICE_COMMUNICATION) and need voice-capture allowance +
 * CAPTURE_VOICE_COMMUNICATION_OUTPUT — service falls back to
 * [includeVoice]=false if registration is denied. Cellular
 * telephony downlink is NOT a player stream and is not in this
 * list / not capturable this way.
 */
fun shellAudioUsages(includeVoice: Boolean): IntArray =
    if (includeVoice) intArrayOf(
        android.media.AudioAttributes.USAGE_MEDIA,
        android.media.AudioAttributes.USAGE_GAME,
        android.media.AudioAttributes.USAGE_UNKNOWN,
        android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
        android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION,
        android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
    else intArrayOf(
        android.media.AudioAttributes.USAGE_MEDIA,
        android.media.AudioAttributes.USAGE_GAME,
        android.media.AudioAttributes.USAGE_UNKNOWN,
        android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
        android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)

/** 222: one registration attempt. privileged is always false at
 * 48 kHz stereo (platform cap 16 kHz / 1 channel). */
data class AudioAttempt(val includeVoice: Boolean, val guidance: Boolean, val privileged: Boolean = false)
fun audioAttemptPlan(allMode: Boolean): List<AudioAttempt> =
    if (allMode) listOf(AudioAttempt(true,true), AudioAttempt(false,true), AudioAttempt(false,false))
    else listOf(AudioAttempt(true,true), AudioAttempt(false,true))
fun privilegedFormatLegal(sampleRate: Int, channels: Int, bytesPerSample: Int): Boolean =
    sampleRate <= 16000 && channels <= 1 && bytesPerSample <= 2
fun shellAudioUsages222(attempt: AudioAttempt): IntArray =
    if (!attempt.guidance) intArrayOf(
        android.media.AudioAttributes.USAGE_MEDIA,
        android.media.AudioAttributes.USAGE_GAME,
        android.media.AudioAttributes.USAGE_UNKNOWN)
    else shellAudioUsages(attempt.includeVoice)
