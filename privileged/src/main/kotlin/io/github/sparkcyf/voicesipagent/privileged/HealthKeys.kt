package io.github.sparkcyf.voicesipagent.privileged

/** Bundle keys returned by [IPrivilegedService.health]. */
object HealthKeys {
    const val UID = "uid"
    const val MANAGE_ONGOING_CALLS = "manage_ongoing_calls"
    const val COMPANION_OVERRIDE = "companion_override"
    const val INTERCEPTABLE = "pstn_interceptable"
    const val DOZE_ALLOWLISTED = "doze_allowlisted"
    const val DETAIL = "detail"
    const val DIRECT_AUDIO = "direct_audio"
    const val REDIRECT_AUDIO = "redirect_audio"
    const val LOCAL_SUPPRESSION = "local_suppression"
    const val AUDIO_DETAIL = "audio_detail"

    val BOOLEAN_KEYS = listOf(MANAGE_ONGOING_CALLS, COMPANION_OVERRIDE, INTERCEPTABLE, DOZE_ALLOWLISTED,
        DIRECT_AUDIO, REDIRECT_AUDIO, LOCAL_SUPPRESSION)
}

object CallAccess {
    const val AUTO = 0
    const val COMPANION = 1
    const val DIALER = 2

    fun effective(selected: Int, sdk: Int, holdsDialer: Boolean): Int = when (selected) {
        COMPANION -> if (holdsDialer) DIALER else COMPANION
        DIALER -> DIALER
        else -> if (holdsDialer || sdk == 30) DIALER else COMPANION
    }
}

object AudioMethod {
    const val AUTO = 0
    const val OFFICIAL = 1
    const val LEGACY = 2
    /**
     * Direct downlink, uplink through the HAL's in-call music stream, microphone muted at the HAL.
     * For Snapdragon phones where the other person can't hear the main phone with [LEGACY] (#29).
     */
    const val INCALL_MUSIC = 3
    /** Added to a method: the call is still dialing (early media); skip the in-call probes. */
    const val EARLY_FLAG = 0x100
}
