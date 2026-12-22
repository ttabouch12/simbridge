package io.github.sparkcyf.voicesipagent.telephony

import io.github.sparkcyf.voicesipagent.voice.MediaPort

/** An open cellular audio tap. */
interface CallAudioHandle {
    val port: MediaPort
    fun close()
}

/**
 * Supplies cellular call audio once a call is ACTIVE. Implemented by the privileged (Shizuku)
 * layer; kept as an interface so telephony has no dependency on how audio is obtained.
 */
fun interface CallAudioOpener {
    /** True when the tap mutes the microphone itself, so Telecom's mute must stay off. */
    val mutesMicrophone: Boolean get() = false

    /** Throws if audio is unavailable; [onLost] fires if the tap dies mid-call. */
    fun open(onLost: (String) -> Unit): CallAudioHandle

    /**
     * Audio of an outgoing call that is still dialing (operator messages before answer). The tap
     * skips its in-call checks; it is closed and reopened with [open] once the call is answered.
     */
    fun openEarly(onLost: (String) -> Unit): CallAudioHandle = open(onLost)
}
