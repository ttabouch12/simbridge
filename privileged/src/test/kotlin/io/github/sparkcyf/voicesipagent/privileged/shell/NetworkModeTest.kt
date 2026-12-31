package io.github.sparkcyf.voicesipagent.privileged.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkModeTest {
    private fun mode(s: String) = RemoteActions.networkMode(s)

    @Test fun readsNames() {
        assertEquals("4g", mode("GPRS|EDGE|UMTS|HSDPA|HSUPA|HSPA|LTE|HSPA+|GSM|LTE_CA\n"))   // Galaxy A56
        assertEquals("4g-no2g", mode("UMTS|HSDPA|HSUPA|HSPA|LTE|HSPA+|LTE_CA"))
        assertEquals("5g", mode("GPRS|EDGE|LTE|GSM|NR"))
        assertEquals("3g", mode("GPRS|UMTS|GSM"))
        assertEquals("2g", mode("GPRS|EDGE|GSM"))
        assertEquals("?", mode("UNKNOWN"))
    }

    @Test fun readsBitMasks() {
        assertEquals("4g", mode("1001101001110000111"))
        assertEquals("4g-no2g", mode("1000100001110000100"))
        assertEquals("5g", mode("11001101001110000111"))
    }
}
