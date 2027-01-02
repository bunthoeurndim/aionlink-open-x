package org.aionlink.open;

import android.os.ParcelFileDescriptor;
import android.view.Surface;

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
    /** Build 100: exact last start error, empty when ok. */
    String lastError();
    /**
     * Build 82: create a TRUSTED virtual display on the given surface
     * and launch pkg onto it (mini-app). Only the shell-privileged
     * service may do this; a normal app is refused by Android.
     * Returns "displayId" on success, or "code|reason" on failure.
     */
    /** Build 108: keepAlive (partial wake lock, CPU only) is granted
     * only for car-connected mini-apps, never for phone previews. */
    String createMiniAppDisplay(in Surface surface, int width, int height, int dpi, String pkg, boolean keepAlive, boolean dexPresentation233);
    void releaseMiniAppDisplay();
    /** Build 87: inject a real multi-touch event on the mini-app display. */
    void injectTouch(int displayId, int action, in int[] ids, in float[] xs, in float[] ys, long downTime);
    /** Build 101: grant WRITE_SECURE_SETTINGS + RECORD_AUDIO appop. */
    String prepareBankMode(String pkg);
    /** Build 146: injectTouch with result for diagnostics (appended last). */
    String injectTouchResult(int displayId, int action, in int[] ids, in float[] xs, in float[] ys, long downTime);
    /** 211 shell exec via live binder, reuse no ADB. */
    String execShell(String cmd);
    /** 226: inject a key (BACK) on the mini display. */
    String injectKey(int displayId, int keyCode);
    /** 226: set DISPLAY_IME_POLICY_LOCAL + prefer Gboard; returns readback log. */
    String prepareKeyboard226(int displayId);
    /** 239: shell-service handshake (appended last). Returns
     *  "239 pid=<pid> stage=<last create stage>"; a stale shell
     *  process from an older build returns null/empty here, which
     *  is how the host knows to restart it instead of trusting a
     *  binder whose create transaction never dispatches (__28:
     *  create returned null in 1ms, every time). */
    String serviceInfo239();
}
