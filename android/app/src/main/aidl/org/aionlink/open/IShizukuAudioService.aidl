package org.aionlink.open;

import android.os.ParcelFileDescriptor;

/**
 * Build 80: the Shizuku user service. It runs in a shell-privileged
 * process, registers an audio-policy loopback mix (all media sound, or
 * only the given app uids) and writes the rerouted 48 kHz stereo PCM16
 * into the pipe the app hands it. The app encodes AAC from the pipe.
 */
interface IShizukuAudioService {
    /** uids empty = all media/game/unknown sound. Returns 0 or a negative error code. */
    int start(in int[] uids, in ParcelFileDescriptor writeEnd);
    void stop();
}
