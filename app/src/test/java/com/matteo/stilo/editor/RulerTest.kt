package com.matteo.stilo.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulerTest {
    @Test
    fun coordinateLungoIlBordo() {
        val r = Ruler(100f, 200f, 40f)
        r.turnTo(90f)
        assertEquals(50f, r.along(100f, 250f), 1e-3f)
        assertEquals(-10f, r.across(110f, 250f), 1e-3f)
        assertArrayEquals(floatArrayOf(110f, 250f), r.point(50f, -10f), 1e-3f)
        r.turnTo(33f)
        val p = r.point(70f, 40f)
        assertEquals(70f, r.along(p[0], p[1]), 1e-3f)
        assertEquals(40f, r.across(p[0], p[1]), 1e-3f)
    }

    @Test
    fun laPennaSegueIlBordoVicino() {
        val r = Ruler(0f, 0f, 40f)
        assertEquals(40f, r.edge(500f, 47f, 10f))
        assertEquals(-40f, r.edge(-300f, -33f, 10f))
        assertNull("al centro sposta il righello", r.edge(10f, 5f, 10f))
        assertNull("lontano scrive libera", r.edge(10f, 60f, 10f))
        assertTrue(r.contains(10f, 39f))
        assertFalse(r.contains(10f, 41f))
    }

    @Test
    fun ruotaAScatti() {
        val r = Ruler(0f, 0f, 40f)
        assertTrue(r.turnTo(43.8f))
        assertEquals(45f, r.degrees, 0f)
        assertFalse("già a 45", r.turnTo(46f))
        r.turnTo(37.3f)
        assertEquals(37f, r.degrees, 0f)
        r.turnTo(-30.4f)
        assertEquals(330f, r.degrees, 0f)
        assertEquals("sale verso destra", 30, r.angle)
    }

    @Test
    fun angoloTraDueRette() {
        val r = Ruler(0f, 0f, 40f)
        r.turnTo(-20f)
        r.resetZero()
        assertEquals(0, r.angle)
        r.turnTo(-57f)
        assertEquals(37, r.angle)
        r.turnTo(-20f)
        r.resetZero()
        assertEquals("di nuovo dall'orizzontale", 20, r.angle)
    }
}
