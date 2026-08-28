package com.diver

import com.diver.support.TestUser
import com.diver.support.apiTest
import com.diver.support.asUser
import com.diver.support.jsonBody
import com.diver.support.json
import com.diver.support.size
import com.diver.support.str
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Role seniority, last-owner protection, and the invitation lifecycle. */
class MembershipRulesTest {

    private suspend fun HttpClient.newOrg(owner: TestUser): String =
        post("/organizations") { asUser(owner); jsonBody("""{"name":"Acme"}""") }.str("id")

    /** Invites [who] and accepts as them, so they really join through the flow. */
    private suspend fun HttpClient.join(orgId: String, inviter: TestUser, who: TestUser, role: String) {
        val created = post("/organizations/$orgId/invitations") {
            asUser(inviter); jsonBody("""{"email":"${who.email}","role":"$role"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status, "invite failed: ${created.bodyAsText()}")
        val token = created.str("token")
        val accepted = post("/invitations/$token/accept") { asUser(who) }
        assertEquals(HttpStatusCode.OK, accepted.status, "accept failed: ${accepted.bodyAsText()}")
    }

    @Test
    fun `the last owner cannot be demoted or removed`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val orgId = client.newOrg(owner)

        assertEquals(
            HttpStatusCode.Conflict,
            client.put("/organizations/$orgId/members/${owner.subject}") {
                asUser(owner); jsonBody("""{"role":"ADMIN"}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Conflict,
            client.delete("/organizations/$orgId/members/${owner.subject}") { asUser(owner) }.status,
        )
    }

    @Test
    fun `demotion is allowed once a second owner exists`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val second = TestUser.create("Second")
        val orgId = client.newOrg(owner)
        client.join(orgId, owner, second, "OWNER")

        assertEquals(
            HttpStatusCode.OK,
            client.put("/organizations/$orgId/members/${owner.subject}") {
                asUser(owner); jsonBody("""{"role":"MEMBER"}""")
            }.status,
        )
    }

    @Test
    fun `a member cannot manage anyone`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val member = TestUser.create("Member")
        val orgId = client.newOrg(owner)
        client.join(orgId, owner, member, "MEMBER")

        val forbidden = listOf(
            client.put("/organizations/$orgId/members/${member.subject}") {
                asUser(member); jsonBody("""{"role":"OWNER"}""")
            },
            client.delete("/organizations/$orgId/members/${owner.subject}") { asUser(member) },
            client.post("/organizations/$orgId/invitations") {
                asUser(member); jsonBody("""{"email":"x@test.example","role":"MEMBER"}""")
            },
            client.get("/organizations/$orgId/invitations") { asUser(member) },
            client.get("/organizations/$orgId/api-keys") { asUser(member) },
        )
        forbidden.forEach { assertEquals(HttpStatusCode.Forbidden, it.status) }
    }

    @Test
    fun `an admin cannot touch owners or escalate itself`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val admin = TestUser.create("Admin")
        val orgId = client.newOrg(owner)
        client.join(orgId, owner, admin, "ADMIN")

        // Allowed: admins manage the ranks below them.
        assertEquals(
            HttpStatusCode.Created,
            client.post("/organizations/$orgId/invitations") {
                asUser(admin); jsonBody("""{"email":"junior@test.example","role":"MEMBER"}""")
            }.status,
        )

        // Refused: anything at or above their own rank.
        val refused = listOf(
            client.post("/organizations/$orgId/invitations") {
                asUser(admin); jsonBody("""{"email":"peer@test.example","role":"OWNER"}""")
            },
            client.put("/organizations/$orgId/members/${owner.subject}") {
                asUser(admin); jsonBody("""{"role":"MEMBER"}""")
            },
            client.delete("/organizations/$orgId/members/${owner.subject}") { asUser(admin) },
            client.put("/organizations/$orgId/members/${admin.subject}") {
                asUser(admin); jsonBody("""{"role":"OWNER"}""")
            },
        )
        refused.forEach { assertEquals(HttpStatusCode.Forbidden, it.status) }
    }

    @Test
    fun `anyone may leave, and loses access immediately`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val member = TestUser.create("Member")
        val orgId = client.newOrg(owner)
        client.join(orgId, owner, member, "MEMBER")

        assertEquals(1, client.get("/organizations") { asUser(member) }.size())
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/organizations/$orgId/members/${member.subject}") { asUser(member) }.status,
        )
        assertEquals(0, client.get("/organizations") { asUser(member) }.size())
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/organizations/$orgId") { asUser(member) }.status,
        )
    }

    @Test
    fun `an invitation is bound to the invited address`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val invitee = TestUser.create("Invitee")
        val stranger = TestUser.create("Stranger")
        val orgId = client.newOrg(owner)

        val token = client.post("/organizations/$orgId/invitations") {
            asUser(owner); jsonBody("""{"email":"${invitee.email}","role":"MEMBER"}""")
        }.str("token")

        // A forwarded link is useless to whoever received it.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/invitations/$token/accept") { asUser(stranger) }.status,
        )
        assertEquals(
            HttpStatusCode.OK,
            client.post("/invitations/$token/accept") { asUser(invitee) }.status,
        )
        // And it is single-use.
        assertEquals(
            HttpStatusCode.NotFound,
            client.post("/invitations/$token/accept") { asUser(invitee) }.status,
        )
    }

    @Test
    fun `re-inviting the same address replaces the outstanding link`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val orgId = client.newOrg(owner)

        val first = client.post("/organizations/$orgId/invitations") {
            asUser(owner); jsonBody("""{"email":"dup@test.example","role":"MEMBER"}""")
        }.str("token")
        val second = client.post("/organizations/$orgId/invitations") {
            asUser(owner); jsonBody("""{"email":"dup@test.example","role":"ADMIN"}""")
        }.str("token")

        assertEquals(HttpStatusCode.NotFound, client.get("/invitations/$first") { asUser(owner) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/invitations/$second") { asUser(owner) }.status)
        assertEquals(1, client.get("/organizations/$orgId/invitations") { asUser(owner) }.size())
    }

    @Test
    fun `the members list carries email and name without a cross-service call`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val orgId = client.newOrg(owner)

        val member = client.get("/organizations/$orgId/members") { asUser(owner) }
            .json().jsonArray.single().jsonObject

        assertEquals(owner.email, member["email"]!!.jsonPrimitive.content)
        assertEquals(owner.name, member["displayName"]!!.jsonPrimitive.content)
        assertEquals("OWNER", member["role"]!!.jsonPrimitive.content)
    }

    @Test
    fun `creating an organization makes exactly one owner`() = apiTest { client ->
        val owner = TestUser.create("Owner")
        val orgId = client.newOrg(owner)

        val members = client.get("/organizations/$orgId/members") { asUser(owner) }.json().jsonArray
        assertEquals(1, members.size)
        assertTrue(members.single().jsonObject["subject"]!!.jsonPrimitive.content == owner.subject)
    }
}
