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

/**
 * An import is a snapshot of the app's routes, so the second run has to leave
 * the app looking like the second run — not like both runs merged.
 */
class ImportTest {

    private class Fixture(val owner: TestUser, val orgId: String, val appId: String)

    private suspend fun HttpClient.seed(): Fixture {
        val owner = TestUser.create("Owner")
        val orgId = post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }.str("id")
        val appId = post("/organizations/$orgId/apps") {
            asUser(owner); jsonBody("""{"name":"Checkout","environments":[{"name":"prod","scheme":"a"}]}""")
        }.str("id")
        return Fixture(owner, orgId, appId)
    }

    private suspend fun HttpClient.import(f: Fixture, routes: String) =
        post("/organizations/${f.orgId}/apps/${f.appId}/import") {
            asUser(f.owner)
            jsonBody("""{"org_id":"${f.orgId}","app_id":"${f.appId}","routes":$routes}""")
        }

    private suspend fun HttpClient.deeplinkNames(f: Fixture): List<String> =
        get("/organizations/${f.orgId}/apps/${f.appId}/deeplinks") { asUser(f.owner) }
            .json().jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
            .sorted()

    @Test
    fun `a re-import drops routes that vanished upstream`() = apiTest { client ->
        val f = client.seed()

        client.import(f, """[{"host":"a.co","path":"/one","name":"One"},{"host":"a.co","path":"/two","name":"Two"}]""")
        assertEquals(listOf("One", "Two"), client.deeplinkNames(f))

        // /two is gone from the source, /three is new.
        val second = client.import(f, """[{"host":"a.co","path":"/one","name":"One"},{"host":"a.co","path":"/three","name":"Three"}]""")
        assertEquals(HttpStatusCode.Created, second.status)
        assertEquals(2, second.json().jsonArray.size)
        assertEquals(listOf("One", "Three"), client.deeplinkNames(f))
    }

    @Test
    fun `an import leaves hand-made deeplinks alone`() = apiTest { client ->
        val f = client.seed()
        client.post("/organizations/${f.orgId}/apps/${f.appId}/deeplinks") {
            asUser(f.owner); jsonBody("""{"name":"ByHand","host":"h.co","queryParams":{}}""")
        }

        client.import(f, """[{"host":"a.co","path":"/one","name":"One"}]""")
        client.import(f, """[{"host":"a.co","path":"/two","name":"Two"}]""")

        assertEquals(listOf("ByHand", "Two"), client.deeplinkNames(f))
    }

    @Test
    fun `an empty import clears the previously imported routes`() = apiTest { client ->
        val f = client.seed()
        client.import(f, """[{"host":"a.co","path":"/one","name":"One"}]""")

        assertEquals(HttpStatusCode.Created, client.import(f, "[]").status)
        assertEquals(emptyList(), client.deeplinkNames(f))
    }

    @Test
    fun `imports of one app do not touch another app's routes`() = apiTest { client ->
        val f = client.seed()
        val otherAppId = client.post("/organizations/${f.orgId}/apps") {
            asUser(f.owner); jsonBody("""{"name":"Other","environments":[{"name":"prod","scheme":"b"}]}""")
        }.str("id")
        val other = Fixture(f.owner, f.orgId, otherAppId)

        client.import(other, """[{"host":"b.co","path":"/keep","name":"Keep"}]""")
        client.import(f, """[{"host":"a.co","path":"/one","name":"One"}]""")
        client.import(f, """[{"host":"a.co","path":"/two","name":"Two"}]""")

        assertEquals(listOf("Keep"), client.deeplinkNames(other))
    }
}
