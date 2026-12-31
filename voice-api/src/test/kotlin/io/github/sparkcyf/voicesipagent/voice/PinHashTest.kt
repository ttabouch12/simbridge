package io.github.sparkcyf.voicesipagent.voice

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue

class PinHashTest {
    @Test fun `only the right pin matches`() {
        val h = PinHash.make("482913")
        assertTrue(PinHash.matches("482913", h))
        assertFalse(PinHash.matches("482914", h))
        assertFalse(PinHash.matches("", h))
        assertNotEquals(h, PinHash.make("482913"))   // fresh salt
    }

    @Test fun `a blank or damaged hash never matches`() {
        for (bad in listOf("", ":", "abc", "AAAA:AAAA", "a:b:c")) {
            assertFalse(PinHash.matches("", bad)); assertFalse(PinHash.matches("482913", bad))
        }
    }
}
