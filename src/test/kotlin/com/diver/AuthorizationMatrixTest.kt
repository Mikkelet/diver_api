package com.diver

import com.diver.support.TestUser
import com.diver.support.apiTest
import com.diver.support.asUser
import com.diver.support.jsonBody
import com.diver.support.size
import com.diver.support.str
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The regression test this codebase most needs.
 *
 * Authorization lives on the `/organizations/{orgId}` route prefix, which makes
 * it impossible for a handler to *forget* the check — but not impossible for a
 * future route to be mounted outside that block. [orgScopedRoutes] is the guard
 * against that: add a route to the app, add it here, and a mistake shows up as a
 * failing test rather than as one tenant reading another's data.
 */
class AuthorizationMatrixTest {

    private data class Route(val method: HttpMethod, val path: String, val body: String? = null)

    /**
     * Every route that must be invisible to a non-member.
     *
     * **Keep this in sync with `Application.configureRouting()`.** A route added
     * inside an org-scoped block and not listed here is untested, not safe.
     */
    private fun orgScopedRoutes(orgId: String, slug: String, appId: String, deeplinkId: String) = listOf(
        Route(HttpMethod.Get, "/organizations/$orgId"),
        Route(HttpMethod.Put, "/organizations/$orgId", """{"name":"Renamed"}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId"),

        Route(HttpMethod.Get, "/organizations/$orgId/members"),
        Route(HttpMethod.Put, "/organizations/$orgId/members/someone", """{"role":"OWNER"}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId/members/someone"),

        Route(HttpMethod.Get, "/organizations/$orgId/invitations"),
        Route(HttpMethod.Post, "/organizations/$orgId/invitations", """{"email":"x@test.example","role":"MEMBER"}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId/invitations/whatever"),

        Route(HttpMethod.Get, "/organizations/$orgId/api-keys"),
        Route(HttpMethod.Post, "/organizations/$orgId/api-keys", """{"name":"stolen"}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId/api-keys/whatever"),

        Route(HttpMethod.Get, "/organizations/$orgId/apps"),
        Route(HttpMethod.Post, "/organizations/$orgId/apps", """{"name":"X","environments":[{"name":"a","scheme":"b"}]}"""),
        Route(HttpMethod.Get, "/organizations/$orgId/apps/$appId"),
        Route(HttpMethod.Put, "/organizations/$orgId/apps/$appId", """{"name":"X","environments":[{"name":"a","scheme":"b"}]}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId/apps/$appId"),
        Route(HttpMethod.Get, "/organizations/$orgId/apps/$appId/environments/prod/link-files"),

        Route(HttpMethod.Get, "/organizations/$orgId/apps/$appId/deeplinks"),
        Route(HttpMethod.Post, "/organizations/$orgId/apps/$appId/deeplinks", """{"name":"N","host":"h.co","queryParams":{}}"""),
        Route(HttpMethod.Get, "/organizations/$orgId/apps/$appId/deeplinks/$deeplinkId"),
        Route(HttpMethod.Put, "/organizations/$orgId/apps/$appId/deeplinks/$deeplinkId", """{"name":"N","host":"h.co","queryParams":{}}"""),
        Route(HttpMethod.Delete, "/organizations/$orgId/apps/$appId/deeplinks/$deeplinkId"),

        Route(HttpMethod.Post, "/organizations/$orgId/apps/$appId/import", """{"org_id":"$orgId","app_id":"$appId","routes":[]}"""),

        // Slug lookups matter most: slugs are guessable in a way UUIDs are not.
        Route(HttpMethod.Get, "/organizations/by-slug/$slug"),
        Route(HttpMethod.Get, "/organizations/by-slug/$slug/apps/by-slug/checkout"),
    )

    private suspend fun HttpClient.seed(owner: TestUser): Triple<String, String, String> {
        val org = post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }
        val orgId = org.str("id")
        val slug = org.str("slug")
        val app = post("/organizations/$orgId/apps") {
            asUser(owner); jsonBody("""{"name":"Checkout","environments":[{"name":"prod","scheme":"acme"}]}""")
        }
        val appId = app.str("id")
        val deeplink = post("/organizations/$orgId/apps/$appId/deeplinks") {
            asUser(owner); jsonBody("""{"name":"Cart","host":"acme.co","path":"/cart","queryParams":{}}""")
        }
        return Triple(orgId, slug, "$appId|${deeplink.str("id")}")
    }

    @Test
    fun `every org-scoped route is 404 for a non-member`() = apiTest { client ->
        val alice = TestUser.create("Alice")
        val bob = TestUser.create("Bob")
        val (orgId, slug, ids) = client.seed(alice)
        val (appId, deeplinkId) = ids.split("|")

        val leaks = mutableListOf<String>()
        for (route in orgScopedRoutes(orgId, slug, appId, deeplinkId)) {
            val response = client.request(route.path) {
                method = route.method
                asUser(bob)
                route.body?.let { jsonBody(it) }
            }
            if (response.status != HttpStatusCode.NotFound) {
                leaks += "${route.method.value} ${route.path} -> ${response.status}"
            }
        }

        assertTrue(leaks.isEmpty(), "Non-member reached ${leaks.size} route(s):\n" + leaks.joinToString("\n"))
    }

    @Test
    fun `every org-scoped route is 401 without a token`() = apiTest { client ->
        val alice = TestUser.create("Alice")
        val (orgId, slug, ids) = client.seed(alice)
        val (appId, deeplinkId) = ids.split("|")

        val open = mutableListOf<String>()
        for (route in orgScopedRoutes(orgId, slug, appId, deeplinkId)) {
            val response = client.request(route.path) {
                method = route.method
                route.body?.let { jsonBody(it) }
            }
            if (response.status != HttpStatusCode.Unauthorized) {
                open += "${route.method.value} ${route.path} -> ${response.status}"
            }
        }

        assertTrue(open.isEmpty(), "Unauthenticated caller reached ${open.size} route(s):\n" + open.joinToString("\n"))
    }

    @Test
    fun `the owner can reach everything a non-member cannot`() = apiTest { client ->
        // Guards against the matrix passing because the routes simply 404 for
        // everyone — a broken test that looks green.
        val alice = TestUser.create("Alice")
        val (orgId, slug, ids) = client.seed(alice)
        val (appId, _) = ids.split("|")

        assertEquals(HttpStatusCode.OK, client.get("/organizations/$orgId") { asUser(alice) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/organizations/$orgId/apps") { asUser(alice) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/organizations/by-slug/$slug") { asUser(alice) }.status)
        assertEquals(
            HttpStatusCode.OK,
            client.get("/organizations/$orgId/apps/$appId/deeplinks") { asUser(alice) }.status,
        )
    }

    @Test
    fun `listing organizations only returns your own`() = apiTest { client ->
        val alice = TestUser.create("Alice")
        val bob = TestUser.create("Bob")
        client.seed(alice)

        assertEquals(1, client.get("/organizations") { asUser(alice) }.size())
        assertEquals(0, client.get("/organizations") { asUser(bob) }.size())
    }
}
