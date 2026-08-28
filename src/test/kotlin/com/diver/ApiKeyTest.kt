package com.diver

import com.diver.support.TestUser
import com.diver.support.apiTest
import com.diver.support.asUser
import com.diver.support.jsonBody
import com.diver.support.json
import com.diver.support.str
import com.diver.support.withKey
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * CI keys are a second *authentication* mechanism on the same *authorization*
 * path. These tests pin both halves: that a key gets in, and that it gets no
 * further than an IMPORTER should.
 */
class ApiKeyTest {

    private class Fixture(val owner: TestUser, val orgId: String, val appId: String, val otherAppId: String)

    private suspend fun HttpClient.seed(): Fixture {
        val owner = TestUser.create("Owner")
        val orgId = post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }.str("id")
        val appId = post("/organizations/$orgId/apps") {
            asUser(owner); jsonBody("""{"name":"Checkout","environments":[{"name":"prod","scheme":"a"}]}""")
        }.str("id")
        val otherAppId = post("/organizations/$orgId/apps") {
            asUser(owner); jsonBody("""{"name":"Other","environments":[{"name":"prod","scheme":"b"}]}""")
        }.str("id")
        return Fixture(owner, orgId, appId, otherAppId)
    }

    private suspend fun HttpClient.mintKey(f: Fixture, appId: String? = null): String {
        val body = if (appId == null) """{"name":"CI"}""" else """{"name":"CI","appId":"$appId"}"""
        return post("/organizations/${f.orgId}/api-keys") { asUser(f.owner); jsonBody(body) }.str("key")
    }

    @Test
    fun `a key can import and read, but not write or manage`() = apiTest { client ->
        val f = client.seed()
        val key = client.mintKey(f)

        assertEquals(
            HttpStatusCode.Created,
            client.post("/organizations/${f.orgId}/apps/${f.appId}/import") {
                withKey(key)
                jsonBody("""{"org_id":"${f.orgId}","app_id":"${f.appId}","routes":[{"host":"a.co","path":"/x","name":"X"}]}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.OK,
            client.get("/organizations/${f.orgId}/apps/${f.appId}/deeplinks") { withKey(key) }.status,
        )

        val forbidden = listOf(
            client.post("/organizations/${f.orgId}/apps/${f.appId}/deeplinks") {
                withKey(key); jsonBody("""{"name":"N","host":"h.co","queryParams":{}}""")
            },
            // A build credential has no business reading colleagues' addresses.
            client.get("/organizations/${f.orgId}/members") { withKey(key) },
            client.get("/organizations/${f.orgId}/api-keys") { withKey(key) },
            client.delete("/organizations/${f.orgId}") { withKey(key) },
        )
        forbidden.forEach { assertEquals(HttpStatusCode.Forbidden, it.status) }
    }

    @Test
    fun `a key cannot reach person-only routes`() = apiTest { client ->
        val f = client.seed()
        val key = client.mintKey(f)

        // These live in their own authenticate block precisely so a key gets a
        // clean 401 rather than reaching code that assumes a human.
        assertEquals(HttpStatusCode.Unauthorized, client.get("/organizations") { withKey(key) }.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/organizations") { withKey(key); jsonBody("""{"name":"Sneaky"}""") }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.post("/invitations/anything/accept") { withKey(key) }.status,
        )
    }

    @Test
    fun `an app-scoped key cannot touch another app`() = apiTest { client ->
        val f = client.seed()
        val key = client.mintKey(f, appId = f.appId)

        assertEquals(
            HttpStatusCode.Created,
            client.post("/organizations/${f.orgId}/apps/${f.appId}/import") {
                withKey(key); jsonBody("""{"org_id":"${f.orgId}","app_id":"${f.appId}","routes":[]}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.post("/organizations/${f.orgId}/apps/${f.otherAppId}/import") {
                withKey(key); jsonBody("""{"org_id":"${f.orgId}","app_id":"${f.otherAppId}","routes":[]}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/organizations/${f.orgId}/apps/${f.otherAppId}/deeplinks") { withKey(key) }.status,
        )
    }

    @Test
    fun `a key from one organization cannot act on another`() = apiTest { client ->
        val a = client.seed()
        val key = client.mintKey(a)

        val other = TestUser.create("Other")
        val otherOrg = client.post("/organizations") {
            asUser(other); jsonBody("""{"name":"Rival"}""")
        }.str("id")

        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/organizations/$otherOrg/apps") { withKey(key) }.status,
        )
    }

    @Test
    fun `revocation takes effect on the next request`() = apiTest { client ->
        val f = client.seed()
        val created = client.post("/organizations/${f.orgId}/api-keys") {
            asUser(f.owner); jsonBody("""{"name":"CI"}""")
        }.json().jsonObject

        val key = created["key"]!!.jsonPrimitive.content
        val keyId = created["apiKey"]!!.jsonObject["id"]!!.jsonPrimitive.content

        assertTrue(key.startsWith("dk_"), "keys should be recognisable at a glance")
        assertEquals(HttpStatusCode.OK, client.get("/organizations/${f.orgId}/apps") { withKey(key) }.status)

        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/organizations/${f.orgId}/api-keys/$keyId") { asUser(f.owner) }.status,
        )
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/organizations/${f.orgId}/apps") { withKey(key) }.status,
        )
    }

    @Test
    fun `an unknown key is rejected`() = apiTest { client ->
        val f = client.seed()
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/organizations/${f.orgId}/apps") { withKey("dk_not-a-real-key") }.status,
        )
    }
}
