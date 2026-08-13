package com.diver.auth

import com.diver.models.Membership
import com.diver.models.Organization
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.util.*

/** The organization this request is scoped to, plus the caller's role in it. */
data class OrgContext(
    val organization: Organization,
    val membership: Membership,
    /** Set when a CI key restricted this request to a single app. */
    val restrictedToAppId: String? = null,
) {
    val orgId: String get() = organization.id
    val role: Role get() = membership.role
}

private val OrgContextKey = AttributeKey<OrgContext>("OrgContext")

/**
 * Requires that the caller is a member of the organization named by this route's
 * `{orgId}` or `{orgSlug}` path parameter, and publishes the resolved
 * [OrgContext] for handlers underneath.
 *
 * Call this **once on a route group**, not per handler. Everything mounted below
 * inherits the check, so adding a route can't accidentally skip it — which is
 * the failure mode this design exists to prevent.
 *
 * Non-members get **404, not 403**: a 403 would confirm the organization exists,
 * turning slug lookups into an enumeration oracle.
 */
fun Route.requireOrgMembership() {
    // Must be the Call phase, not Plugins: Authentication itself runs during
    // Plugins, so an interceptor there sees a null principal and rejects
    // everyone. Parent-route Call interceptors still run before child handlers.
    intercept(ApplicationCallPipeline.Call) {
        val orgId = call.parameters["orgId"]
        val orgSlug = call.parameters["orgSlug"]

        // A CI key already names its organization, so there is no membership to
        // look up — but it must be the organization this route is addressing.
        val apiKey = call.principal<ApiKeyPrincipal>()
        val subject = call.principal<JWTPrincipal>()?.subject

        val context = when {
            apiKey != null -> Storage.orgContextForApiKey(apiKey, orgId, orgSlug)
            subject != null && orgId != null -> Storage.orgContextById(orgId, subject)
            subject != null && orgSlug != null -> Storage.orgContextBySlug(orgSlug, subject)
            subject != null -> error("requireOrgMembership() on a route without {orgId} or {orgSlug}")
            else -> {
                call.respond(HttpStatusCode.Unauthorized, "Invalid or missing credentials")
                return@intercept finish()
            }
        }

        if (context == null) {
            call.respond(HttpStatusCode.NotFound, "Organization not found")
            return@intercept finish()
        }

        // An app-scoped key must not reach a different app's routes.
        val appId = call.parameters["appId"]
        if (context.restrictedToAppId != null && appId != null && appId != context.restrictedToAppId) {
            call.respond(HttpStatusCode.NotFound, "App not found")
            return@intercept finish()
        }

        call.attributes.put(OrgContextKey, context)
    }
}

/** The resolved organization scope. Only valid below [requireOrgMembership]. */
fun ApplicationCall.orgContext(): OrgContext =
    attributes.getOrNull(OrgContextKey)
        ?: error("orgContext() used on a route without requireOrgMembership()")

/**
 * Responds 403 and returns false when the caller's role lacks [capability].
 *
 * Unlike membership, 403 is correct here: the caller already knows the org
 * exists, so refusing loudly leaks nothing and is far easier to debug.
 */
suspend fun ApplicationCall.requireCapability(
    capability: (Role) -> Boolean,
    action: String,
): Boolean {
    if (capability(orgContext().role)) return true
    respond(HttpStatusCode.Forbidden, "Your role (${orgContext().role}) cannot $action.")
    return false
}
