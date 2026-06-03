package com.diver.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SlugGeneratorTest {

    private val neverExists: (String) -> Boolean = { false }

    @Test
    fun `slugifies a plain name and appends a 6-char suffix`() {
        val slug = SlugGenerator.generate("Acme Corp", "org", neverExists)
        assertTrue(
            Regex("^acme-corp-[a-z0-9]{6}$").matches(slug),
            "expected acme-corp-<6 chars>, got: $slug",
        )
    }

    @Test
    fun `strips special characters`() {
        val slug = SlugGenerator.generate("Acme & Co.!?", "org", neverExists)
        val base = slug.substringBeforeLast("-")
        assertFalse(base.contains("&"), "base should not contain '&': $base")
        assertFalse(base.contains("."), "base should not contain '.': $base")
        assertFalse(base.contains("!"), "base should not contain '!': $base")
        assertFalse(base.contains("?"), "base should not contain '?': $base")
        assertTrue(base.startsWith("acme"), "base should start with 'acme': $base")
    }

    @Test
    fun `normalizes unicode diacritics`() {
        val slug = SlugGenerator.generate("Naïve Café", "org", neverExists)
        val base = slug.substringBeforeLast("-")
        assertEquals("naive-cafe", base)
    }

    @Test
    fun `lowercases mixed-case input`() {
        val slug = SlugGenerator.generate("HELLO World", "org", neverExists)
        assertEquals(slug, slug.lowercase(), "slug should be entirely lowercase: $slug")
    }

    @Test
    fun `falls back to provided base when input is empty`() {
        val slug = SlugGenerator.generate("", "org", neverExists)
        assertTrue(
            Regex("^org-[a-z0-9]{6}$").matches(slug),
            "expected org-<6 chars>, got: $slug",
        )
    }

    @Test
    fun `falls back to provided base when input has no slug-safe characters`() {
        val slug = SlugGenerator.generate("!!!@@@###", "app", neverExists)
        assertTrue(
            Regex("^app-[a-z0-9]{6}$").matches(slug),
            "expected app-<6 chars>, got: $slug",
        )
    }

    @Test
    fun `regenerates suffix on collision`() {
        val collisions = mutableListOf<String>()
        var calls = 0
        val finalSlug = SlugGenerator.generate("acme", "org") { candidate ->
            calls++
            if (calls <= 2) {
                collisions += candidate
                true
            } else {
                false
            }
        }
        assertEquals(3, calls, "should have probed 3 candidates before settling")
        assertFalse(finalSlug in collisions, "final slug must differ from collided ones")
        collisions.forEach { collided ->
            assertNotEquals(collided, finalSlug)
            assertTrue(collided.startsWith("acme-"))
        }
    }

    @Test
    fun `produces unique suffixes across consecutive calls`() {
        val slugs = (1..50).map { SlugGenerator.generate("acme", "org", neverExists) }
        // With 36^6 ≈ 2.1B possibilities, 50 samples should virtually always be unique.
        assertEquals(slugs.size, slugs.toSet().size, "expected all 50 slugs to be unique")
    }

    @Test
    fun `keeps the base stable across calls`() {
        val slugs = (1..10).map { SlugGenerator.generate("My Org Name", "org", neverExists) }
        slugs.forEach { slug ->
            assertTrue(slug.startsWith("my-org-name-"), "unexpected base in: $slug")
        }
    }
}
