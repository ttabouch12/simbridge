package io.github.sparkcyf.voicesipagent.privileged;

import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;

/**
 * Runs as the shell user (uid 2000) via Shizuku. Deliberately narrow: no generic command
 * execution is exposed to the app process.
 */
interface IPrivilegedService {
    /** Shizuku's UserService teardown hook; the code is fixed by Shizuku. */
    void destroy() = 16777114;

    int getUid() = 1;

    /**
     * Idempotent: appops, Doze allowlist, runtime grants, and the Telecom companion override, which
     * is added when [takeover] is true and removed otherwise. Returns health().
     */
    Bundle setup(String packageName, boolean takeover) = 2;

    /** Keys: see HealthKeys. */
    Bundle health(String packageName) = 3;

    /**
     * Opens the call-audio tap (only valid while a call is ACTIVE) and returns the app end of a
     * SOCK_SEQPACKET pair: each packet is one 20 ms frame of mono PCM16LE at sampleRate. Reads deliver
     * downlink (far end), writes are injected into the uplink. Closing either end stops the tap.
     * method: 0 = auto, 1 = official interception API, 2 = legacy VOICE_DOWNLINK/TYPE_TELEPHONY.
     * sampleRate: 8000 or 16000; failures are reported without retrying at a different rate.
     */
    ParcelFileDescriptor openCallAudio(int method, int sampleRate) = 4;

    void closeCallAudio() = 5;

    /** One-line counters for the current/last tap. */
    String audioStats() = 6;

    /**
     * Silences local call output (true) or restores our changes. Redirection taps use audio mode;
     * direct taps mute the voice-call stream. Telecom manages microphone mute separately.
     * Muting requires an open tap; tap close attempts restoration. Returns observed state/failures.
     */
    String setLocalOutputMuted(boolean muted) = 7;

    /** Selected call access: 0 automatic, 1 companion, 2 default dialer. Never requests a role. */
    Bundle setupCallAccess(String packageName, boolean takeover, int callAccess) = 8;

    /** Observed dialer holder and call state for the owning app's Android user. */
    Bundle dialerState() = 9;

    /** Explicit acquisition; refuses if the holder changed or Telecom has a call. */
    Bundle becomeDefaultDialer(String expectedHolder) = 10;

    /** Explicit restoration; only changes the role while this app still holds it. */
    Bundle restoreDefaultDialer(String previousHolder) = 11;

    /**
     * Companion power profile (fixed command set, never arbitrary shell). on=true records the
     * current values and applies the saver profile, returning the recorded state as JSON;
     * on=false restores from [savedState] and returns "". Extra lines go to the log.
     */
    String setCompanionPowerMode(boolean on, String packageName, String savedState) = 12;

    /** Quiet companion mode (no sound / vibration / screen wake per flags); returns state JSON for restore. */
    String setQuietMode(boolean on, int flags, String savedState) = 13;

    /** Remote-control action from the main phone: mobile-data, hotspot, sms-role, role-holder. Returns a short result. */
    String remoteAction(String action, String arg) = 14;

    /**
     * Ad blocking for hotspot devices: creates a test network SimBridge owns and makes the hotspot
     * use it as upstream. Returns the TUN the app forwards. Closed when [lifeline] dies.
     */
    ParcelFileDescriptor openRouterTunnel(IBinder lifeline) = 15;

    /** Undoes openRouterTunnel: the hotspot goes back to the normal mobile connection. */
    void closeRouterTunnel() = 16;
}
