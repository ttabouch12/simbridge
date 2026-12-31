package io.github.sparkcyf.voicesipagent.sip

/** Stable identifiers for the status messages sent by SimBridge Gateway. */
enum class GatewayAlertKind(val id: String) {
    DAILY_REPORT("daily-report"),
    POWER_DISCONNECTED("power-disconnected"),
    LOW_BATTERY("low-battery"),
    RESTART("restart"),
    SHIZUKU("shizuku"),
    DATA_LIMIT("data-limit"),
    UPDATE("update"),
    SERVICE("service"),
    OTHER("other");

    companion object {
        fun fromId(id: String?): GatewayAlertKind? = entries.firstOrNull { it.id == id }
    }
}
