package com.diver

import com.diver.support.TestUser
import com.diver.support.apiTest
import com.diver.support.asUser
import com.diver.support.json
import com.diver.support.jsonBody
import com.diver.support.str
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End-to-end cover for https deeplinks: the platform identity an environment
 * carries has to survive the round trip through Postgres — a fingerprint list
 * lives in its own table — and come back out as the two verification files.
 */
class HttpsDeeplinkTest {

    private val fingerprint =
        "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99"

    private fun environmentJson(name: String = "Production") = """
        {
          "name": "$name",
          "scheme": "acme://",
          "linkDomain": "https://Links.Acme.com/",
          "android": {
            "packageName": "com.acme.app",
            "sha256CertFingerprints": ["${fingerprint.lowercase()}"]
          },
          "ios": { "teamId": "abcde12345", "bundleId": "com.acme.app" }
        }
    """.trimIndent()

    private suspend fun HttpClient.seed(owner: TestUser, environments: String): Pair<String, String> {
        val orgId = post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }.str("id")
        val appId = post("/organizations/$orgId/apps") {
            asUser(owner); jsonBody("""{"name":"Checkout","environments":[$environments]}""")
        }.str("id")
        return orgId to appId
    }

    @Test
    fun `an environment keeps its link domain and identity across a round trip`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val (orgId, appId) = client.seed(owner, environmentJson())

        val env = client.get("/organizations/$orgId/apps/$appId") { asUser(owner) }
            .json().jsonObject["environments"]!!.jsonArray.single().jsonObject

        assertEquals("acme", env["scheme"]!!.jsonPrimitive.content)
        assertEquals("links.acme.com", env["linkDomain"]!!.jsonPrimitive.content)

        val android = env["android"]!!.jsonObject
        assertEquals("com.acme.app", android["packageName"]!!.jsonPrimitive.content)
        assertEquals(
            listOf(fingerprint),
            android["sha256CertFingerprints"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("ABCDE12345", env["ios"]!!.jsonObject["teamId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `an https-only environment needs no scheme`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val (orgId, appId) = client.seed(
            owner,
            """{"name":"Web","linkDomain":"links.acme.com"}""",
        )

        val env = client.get("/organizations/$orgId/apps/$appId") { asUser(owner) }
            .json().jsonObject["environments"]!!.jsonArray.single().jsonObject

        // Encoded even though it is empty: clients read the field unconditionally.
        assertEquals("", env["scheme"]!!.jsonPrimitive.content)
        assertEquals("links.acme.com", env["linkDomain"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a malformed fingerprint is refused at the door`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val orgId = client.post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }.str("id")

        val response = client.post("/organizations/$orgId/apps") {
            asUser(owner)
            jsonBody(
                """
                {"name":"Checkout","environments":[{
                  "name":"Production","scheme":"acme",
                  "android":{"packageName":"com.acme.app","sha256CertFingerprints":["AB:CD"]}
                }]}
                """.trimIndent()
            )
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `editing an app can drop an identity again`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val (orgId, appId) = client.seed(owner, environmentJson())

        client.put("/organizations/$orgId/apps/$appId") {
            asUser(owner)
            jsonBody("""{"name":"Checkout","environments":[{"name":"Production","scheme":"acme"}]}""")
        }

        val env = client.get("/organizations/$orgId/apps/$appId") { asUser(owner) }
            .json().jsonObject["environments"]!!.jsonArray.single().jsonObject

        assertNull(env["android"])
        assertNull(env["linkDomain"])
    }

    @Test
    fun `link files are generated from the environment and the app's deeplinks`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val (orgId, appId) = client.seed(owner, environmentJson())
        client.post("/organizations/$orgId/apps/$appId/deeplinks") {
            asUser(owner)
            jsonBody("""{"name":"Product","host":"product","path":"/:id","queryParams":{}}""")
        }

        val bundle = client
            .get("/organizations/$orgId/apps/$appId/environments/Production/link-files") { asUser(owner) }
            .json().jsonObject

        assertEquals("links.acme.com", bundle["linkDomain"]!!.jsonPrimitive.content)
        val files = bundle["files"]!!.jsonArray.map { it.jsonObject }
        assertEquals(setOf("assetlinks.json", "apple-app-site-association"), files.map { it["filename"]!!.jsonPrimitive.content }.toSet())

        val android = files.single { it["platform"]!!.jsonPrimitive.content == "android" }
        assertEquals(
            "https://links.acme.com/.well-known/assetlinks.json",
            android["url"]!!.jsonPrimitive.content,
        )
        assertTrue(android["content"]!!.jsonPrimitive.content.contains(fingerprint))

        val apple = files.single { it["platform"]!!.jsonPrimitive.content == "ios" }
        val content = apple["content"]!!.jsonPrimitive.content
        assertTrue(content.contains("ABCDE12345.com.acme.app"))
        assertTrue(content.contains("/product/*"), "expected the deeplink's https path pattern in:\n$content")
    }

    @Test
    fun `link files for an unknown environment are a 404`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val (orgId, appId) = client.seed(owner, environmentJson())

        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/organizations/$orgId/apps/$appId/environments/Staging/link-files") { asUser(owner) }.status,
        )
    }
}
