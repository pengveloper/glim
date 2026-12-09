package com.glim.relay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutTest {
    private fun run(xs: List<Double>): List<Cut.Say> { val c = Cut(); return xs.map { c.feed(it) } }

    @Test fun pauseAfterSpeechSends() {
        val a = run(List(30) { 2000.0 } + List(5) { 50.0 })
        assertEquals(Cut.Say.SEND, a.last()); assertTrue(a.dropLast(1).all { it == Cut.Say.KEEP })
    }

    @Test fun silenceIsDropped() { assertEquals(Cut.Say.DROP, run(List(15) { 10.0 }).last()) }

    @Test fun longSpeechIsCut() {
        val c = run(List(70) { 3000.0 })
        assertEquals(69, c.indexOf(Cut.Say.SEND))
    }

    @Test fun shortPhraseKeepsGathering() { assertTrue(run(List(10) { 2000.0 } + List(6) { 50.0 }).all { it == Cut.Say.KEEP }) }
}
