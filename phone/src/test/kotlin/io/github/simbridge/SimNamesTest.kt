package io.github.simbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimNamesTest {
    private fun info(slot: Int, name: String = "", carrier: String = "", number: String = "", roaming: Boolean = false) =
        SimInfo(slot, name, carrier, 4, -80, "LTE", roaming, number)
    private fun one(name: String, carrier: String) = SimNames.labels(listOf(SimCard(1, name, carrier)))[1]

    @Test
    fun aMeaningfulNameWinsOverTheCarrier() {
        assertEquals("Work SB", one("Work", "Turkcell"))
        assertEquals("İş hattı SB", one("İş hattı", "Turkcell"))
    }

    @Test
    fun genericNamesFallBackToTheCarrier() {
        for (n in listOf("", "  ", "SIM 1", "SIM1", "sim 2", "SİM 1", "SIM-1", "CARD 1", "Card 01", "eSIM", "SIM card 1", "Turkcell", "TURKCELL", "1"))
            assertEquals("name '$n'", "Turkcell SB", one(n, "Turkcell"))
        assertEquals("SIM 1 SB", one("CARD 1", ""))
    }

    @Test
    fun shortCarrierNamesAreKept() {
        assertEquals("3 SB", one("3", "3"))
        assertEquals("O2 SB", one("SIM 1", "O2"))
    }

    @Test
    fun twoSimsWithTheSameLabelAreToldApart() {
        assertEquals(mapOf(1 to "Turkcell …34 SB", 2 to "Turkcell …78 SB"),
            SimNames.labels(listOf(SimCard(1, "SIM 1", "Turkcell", "+905321111134"), SimCard(2, "SIM 2", "TURKCELL", "+905321111178")))
                .mapValues { it.value.replace("TURKCELL", "Turkcell") })
        assertEquals("no numbers: the slot", mapOf(1 to "Turkcell 1 SB", 2 to "Turkcell 2 SB"),
            SimNames.labels(listOf(SimCard(1, "", "Turkcell"), SimCard(2, "", "Turkcell"))))
        assertEquals("same last digits: the slot", mapOf(1 to "Turkcell 1 SB", 2 to "Turkcell 2 SB"),
            SimNames.labels(listOf(SimCard(1, "", "Turkcell", "05321111134"), SimCard(2, "", "Turkcell", "05322222234"))))
        assertEquals(mapOf(1 to "Turkcell SB", 2 to "Vodafone SB"),
            SimNames.labels(listOf(SimCard(1, "SIM 1", "Turkcell"), SimCard(2, "SIM 2", "Vodafone"))))
    }

    @Test
    fun theUsersNameIsShownAsTyped() {
        val a = SimCard(1, "", "Turkcell"); val b = SimCard(2, "", "Vodafone")
        assertEquals(mapOf(1 to "Mum", 2 to "Vodafone SB"), SimNames.labels(listOf(a, b), listOf(SimAlias(a, "Mum"))))
        assertEquals("both named the same", mapOf(1 to "Mum 1", 2 to "Mum 2"),
            SimNames.labels(listOf(a, b), listOf(SimAlias(a, "Mum"), SimAlias(b, "mum"))).mapValues { it.value.replace("mum", "Mum") })
    }

    @Test
    fun typedNamesAreCleaned() {
        assertEquals("My SIM", SimNames.clean("  My\n\tSIM\u0000\u202E "))
        assertEquals(20, SimNames.clean("x".repeat(50)).length)
        assertEquals("an emoji isn't cut in half", "x".repeat(19), SimNames.clean("x".repeat(19) + "\uD83D\uDE00"))
        assertEquals("", SimNames.clean("\u0007 \n"))
    }

    @Test
    fun aNameFollowsItsSim() {
        val alias = listOf(SimAlias(SimCard(1, "", "Turkcell", "+905321111134"), "Mum"))
        assertEquals("other slot, number written differently", "Mum", SimNames.labels(listOf(SimCard(2, "", "Turkcell", "05321111134")), alias)[2])
        assertEquals("another number", "Turkcell SB", SimNames.labels(listOf(SimCard(1, "", "Turkcell", "05329999999")), alias)[1])
        val noNumber = listOf(SimAlias(SimCard(1, "SIM 1", "Turkcell"), "Mum"))
        assertEquals("another carrier", "Vodafone SB", SimNames.labels(listOf(SimCard(1, "SIM 1", "Vodafone")), noNumber)[1])
        assertEquals("not in slot 2", "Turkcell SB", SimNames.labels(listOf(SimCard(2, "SIM 2", "Turkcell")), noNumber)[2])
    }

    @Test
    fun roamingAndNoServiceKeepTheCarrier() {
        val home = SimNames.remember(emptyList(), listOf(info(1, "SIM 1", "Turkcell")), 0)
        assertEquals("Turkcell", SimNames.remember(home, listOf(info(1, "SIM 1", "Orange F", roaming = true)), 1).single().carrier)
        assertEquals("Turkcell", SimNames.remember(home, listOf(info(1, "SIM 1", "")), 1).single().carrier)
        assertEquals("a new SIM", "Vodafone", SimNames.remember(home, listOf(info(1, "SIM 1", "Vodafone")), 1).single().carrier)
    }

    @Test
    fun aMissingSimStaysForAWhile() {
        val both = SimNames.remember(emptyList(), listOf(info(1, "", "Turkcell"), info(2, "", "Vodafone")), 1000)
        assertEquals("nothing reported", both, SimNames.remember(both, emptyList(), 2000))
        val less = SimNames.remember(both, listOf(info(1, "", "Turkcell")), 2000)
        assertEquals(listOf(0L, 2000L), less.map { it.goneAt })
        assertEquals("back again", both, SimNames.remember(less, listOf(info(1, "", "Turkcell"), info(2, "", "Vodafone")), 3000))
        assertEquals(1, SimNames.remember(less, listOf(info(1, "", "Turkcell")), 2000 + SimNames.GRACE_MS).size)
        val single = SimNames.remember(emptyList(), listOf(info(1, "", "Turkcell")), 0)
        assertEquals("the only SIM moved", listOf(2), SimNames.remember(single, listOf(info(2, "", "Turkcell")), 1).map { it.slot })
    }

    @Test
    fun everySimHasOneAccountAndTheFirstKeepsThePlainOne() {
        assertEquals("one SIM, any slot", listOf(0, 0), listOf(SimNames.accountOf(1, listOf(1)), SimNames.accountOf(2, listOf(2))))
        assertEquals(listOf(0, 2), listOf(1, 2).map { SimNames.accountOf(it, listOf(1, 2)) })
        assertEquals("slots don't have to start at 1", listOf(0, 3), listOf(2, 3).map { SimNames.accountOf(it, listOf(3, 2)) })
        assertEquals("SIM not known", 0, SimNames.accountOf(0, listOf(1, 2)))
        assertEquals("no SIMs known", 0, SimNames.accountOf(2, emptyList()))
    }

    @Test
    fun meaningfulNames() {
        assertTrue(SimNames.meaningful("Turkcell 2", "Turkcell"))
        assertFalse(SimNames.meaningful("SIM", "Turkcell"))
    }
}
