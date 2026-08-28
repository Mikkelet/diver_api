package com.diver.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * Normalization is what stands between a value pasted out of `keytool` or a
 * browser address bar and a verification file that Google and Apple will
 * accept, so it's pinned here rather than left to the UI.
 */
class EnvironmentTest {

    private val fingerprint =
        "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"

    @Test
    fun `a scheme keeps its name whether or not the separator was pasted with it`() {
        listOf("myapp", "myapp:", "myapp://").forEach { raw ->
            assertEquals("myapp", Environment(name = "Prod", scheme = raw).normalized().scheme)
        }
    }

    @Test
    fun `a link domain is reduced to a bare lowercase host`() {
        val env = Environment(name = "Prod", linkDomain = "HTTPS://Links.Example.com/").normalized()
        assertEquals("links.example.com", env.linkDomain)
    }

    @Test
    fun `a link domain with a path or a port is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            Environment(name = "Prod", linkDomain = "links.example.com/app").normalized()
        }
        assertFailsWith<IllegalArgumentException> {
            Environment(name = "Prod", linkDomain = "links.example.com:8443").normalized()
        }
    }

    @Test
    fun `an environment addressable by neither scheme nor domain is rejected`() {
        assertFailsWith<IllegalArgumentException> { Environment(name = "Prod").normalized() }
    }

    @Test
    fun `an empty link domain reads as absent, not as a domain`() {
        assertNull(Environment(name = "Prod", scheme = "myapp", linkDomain = "  ").normalized().linkDomain)
    }

    @Test
    fun `fingerprints are uppercased and colon-grouped however they were pasted`() {
        val bare = fingerprint.replace(":", "").lowercase()
        val env = Environment(
            name = "Prod",
            scheme = "myapp",
            android = AndroidIdentity("com.example.app", listOf(bare, fingerprint.lowercase(), "")),
        ).normalized()

        // Both spellings are the same certificate, so only one entry survives.
        assertEquals(listOf(fingerprint), env.android!!.sha256CertFingerprints)
    }

    @Test
    fun `a truncated fingerprint is rejected rather than shipped`() {
        assertFailsWith<IllegalArgumentException> {
            Environment(
                name = "Prod",
                scheme = "myapp",
                android = AndroidIdentity("com.example.app", listOf("AA:BB:CC")),
            ).normalized()
        }
    }

    @Test
    fun `an Apple team id is uppercased and validated`() {
        val env = Environment(
            name = "Prod",
            scheme = "myapp",
            ios = IosIdentity(teamId = "abcde12345", bundleId = "com.example.app"),
        ).normalized()
        assertEquals("ABCDE12345", env.ios!!.teamId)

        assertFailsWith<IllegalArgumentException> {
            Environment(name = "Prod", scheme = "myapp", ios = IosIdentity("SHORT", "com.example.app")).normalized()
        }
    }

    @Test
    fun `an invalid package name is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            Environment(
                name = "Prod",
                scheme = "myapp",
                android = AndroidIdentity("not a package", listOf(fingerprint)),
            ).normalized()
        }
    }

    @Test
    fun `environment names must be unique, case-insensitively`() {
        assertFailsWith<IllegalArgumentException> {
            listOf(
                Environment(name = "Prod", scheme = "a"),
                Environment(name = "prod", scheme = "b"),
            ).normalizedEnvironments()
        }
    }
}
