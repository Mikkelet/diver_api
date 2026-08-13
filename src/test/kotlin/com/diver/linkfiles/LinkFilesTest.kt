package com.diver.linkfiles

import com.diver.models.AndroidIdentity
import com.diver.models.Deeplink
import com.diver.models.Environment
import com.diver.models.IosIdentity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The generated files are contracts with Google and Apple, not with us: a
 * misspelled key or a path pattern that doesn't match the app's own routes
 * fails silently at install time, months after the mistake. These tests pin the
 * exact shape of both documents.
 */
class LinkFilesTest {

    private val fullEnvironment = Environment(
        name = "Production",
        scheme = "acme",
        linkDomain = "links.acme.com",
        android = AndroidIdentity(
            packageName = "com.acme.app",
            sha256CertFingerprints = listOf("AA:BB:CC", "DD:EE:FF"),
        ),
        ios = IosIdentity(teamId = "ABCDE12345", bundleId = "com.acme.app"),
    )

    private fun deeplink(name: String, host: String, path: String = "") =
        Deeplink(name = name, host = host, path = path, queryParams = emptyMap())

    private fun parse(content: String) = Json.parseToJsonElement(content)

    @Test
    fun `assetlinks names the package and every fingerprint`() {
        val bundle = LinkFiles.generate(fullEnvironment, emptyList())
        val file = bundle.files.single { it.platform == "android" }

        assertEquals("assetlinks.json", file.filename)
        assertEquals("https://links.acme.com/.well-known/assetlinks.json", file.url)
        assertEquals("application/json", file.contentType)

        val target = parse(file.content).jsonArray.single().jsonObject
        assertEquals(
            "delegate_permission/common.handle_all_urls",
            target["relation"]!!.jsonArray.single().jsonPrimitive.content,
        )
        val app = target["target"]!!.jsonObject
        assertEquals("android_app", app["namespace"]!!.jsonPrimitive.content)
        assertEquals("com.acme.app", app["package_name"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("AA:BB:CC", "DD:EE:FF"),
            app["sha256_cert_fingerprints"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `apple app id is team id then bundle id`() {
        val bundle = LinkFiles.generate(fullEnvironment, listOf(deeplink("Cart", "cart")))
        val file = bundle.files.single { it.platform == "ios" }

        assertEquals("apple-app-site-association", file.filename)
        assertEquals("https://links.acme.com/.well-known/apple-app-site-association", file.url)

        val details = parse(file.content)
            .jsonObject["applinks"]!!.jsonObject["details"]!!.jsonArray.single().jsonObject
        assertEquals(
            "ABCDE12345.com.acme.app",
            details["appIDs"]!!.jsonArray.single().jsonPrimitive.content,
        )
    }

    @Test
    fun `path params become wildcards and the host leads the path`() {
        val deeplinks = listOf(
            deeplink("Product", "product", "/:id"),
            deeplink("Settings", "settings"),
            deeplink("Order line", "order", "/:orderId/line/:lineId"),
        )

        val patterns = componentsOf(LinkFiles.generate(fullEnvironment, deeplinks))

        assertEquals(listOf("/order/*/line/*", "/product/*", "/settings"), patterns)
    }

    @Test
    fun `two templates that resolve to one URL pattern are listed once`() {
        val deeplinks = listOf(
            deeplink("Product by id", "product", "/:id"),
            deeplink("Product by slug", "product", "/:slug"),
        )

        assertEquals(listOf("/product/*"), componentsOf(LinkFiles.generate(fullEnvironment, deeplinks)))
    }

    @Test
    fun `an app with no deeplinks claims every path, and says so`() {
        val bundle = LinkFiles.generate(fullEnvironment, emptyList())

        assertEquals(listOf("*"), componentsOf(bundle))
        assertTrue(bundle.warnings.any { it.contains("no deeplinks") })
    }

    @Test
    fun `a missing identity produces a warning instead of an unusable file`() {
        val bundle = LinkFiles.generate(
            Environment(name = "Dev", scheme = "acme.dev", linkDomain = "dev.acme.com"),
            listOf(deeplink("Cart", "cart")),
        )

        assertTrue(bundle.files.isEmpty())
        assertTrue(bundle.warnings.any { it.contains("Android package name") })
        assertTrue(bundle.warnings.any { it.contains("Team ID") })
    }

    @Test
    fun `without a link domain the files still generate but have nowhere to live`() {
        val bundle = LinkFiles.generate(fullEnvironment.copy(linkDomain = null), emptyList())

        assertEquals(2, bundle.files.size)
        assertTrue(bundle.files.all { it.url == null })
        assertNull(bundle.linkDomain)
        assertTrue(bundle.warnings.any { it.contains("No link domain") })
    }

    @Test
    fun `an Android build with no fingerprint is called out`() {
        val bundle = LinkFiles.generate(
            fullEnvironment.copy(android = AndroidIdentity("com.acme.app", emptyList())),
            emptyList(),
        )

        assertTrue(bundle.warnings.any { it.contains("fingerprints") })
    }

    private fun componentsOf(bundle: LinkFileBundle): List<String> =
        parse(bundle.files.single { it.platform == "ios" }.content)
            .jsonObject["applinks"]!!.jsonObject["details"]!!.jsonArray.single().jsonObject["components"]!!
            .jsonArray.map { it.jsonObject["/"]!!.jsonPrimitive.content }
}
