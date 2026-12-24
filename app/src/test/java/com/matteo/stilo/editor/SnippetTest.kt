package com.matteo.stilo.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnippetTest {
    @Test
    fun shortTextStaysWhole() {
        val s = Snippet.of("Two waves\nmeet here", "WAVES")!!
        assertEquals(listOf("Two ", "waves", " meet here"), listOf(s.before, s.match, s.after))
    }

    @Test
    fun longTextIsCutBetweenWords() {
        val words = (1..200).joinToString(" ") { "parola$it" }
        val s = Snippet.of(words, "parola100")!!
        assertTrue(s.before.startsWith("… parola"))
        assertTrue(s.after.endsWith(" …"))
        val inside = (s.before.removePrefix("… ") + s.match + s.after.removeSuffix(" …")).trim().split(" ")
        assertTrue(inside.all { it.matches(Regex("parola\\d+")) })
        assertEquals((inside.first().drop(6).toInt()..inside.last().drop(6).toInt()).map { "parola$it" }, inside)
    }

    @Test
    fun aWordWithoutSpacesDoesNotBreak() {
        val s = Snippet.of("a".repeat(500) + "x" + "b".repeat(500), "x")!!
        assertEquals("x", s.match)
    }

    @Test
    fun missingOrEmptyQuery() {
        assertNull(Snippet.of("ciao", "mare"))
        assertNull(Snippet.of("ciao", ""))
    }
}
