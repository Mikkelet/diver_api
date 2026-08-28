package com.diver.routes.imports

import com.diver.auth.ApiKeyPrincipal
import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.auth.subject
import com.diver.models.Deeplink
import com.diver.models.ImportRequest
import com.diver.models.QueryParam
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

/**
 * Imports routes for one app. Mounted inside the organization scope, so a CI
 * service account reaches it through the *same* membership check as a human —
 * its OIDC subject simply has an `IMPORTER` row in `organization_members`.
 *
 * One authorization path for machines and people is the whole point: two paths
 * is how one of them ends up wrong.
 */
fun Route.postImport() {
    post("/apps/{appId}/import") {
        if (!call.requireCapability(Role::canImport, "import routes")) return@post
        val orgId = call.orgContext().orgId
        val appId = call.parameters["appId"]!!

        Storage.getAppInOrg(appId, orgId)
            ?: return@post call.respond(HttpStatusCode.NotFound, "App not found")

        val req = call.receive<ImportRequest>()
        call.respond(HttpStatusCode.Created, importRoutes(appId, req))
    }
}

/**
 * Deprecated shape that carries org/app in the body instead of the path, kept
 * so existing builder pipelines don't break the day this ships. It now requires
 * a token and re-uses the same membership + capability checks.
 *
 * Remove once the builders send `POST /organizations/{orgId}/apps/{appId}/import`.
 */
fun Route.postImportLegacy() {
    post("/import") {
        val req = call.receive<ImportRequest>()
        if (req.orgId.isBlank()) return@post call.respond(HttpStatusCode.BadRequest, "Missing org_id")
        if (req.appId.isBlank()) return@post call.respond(HttpStatusCode.BadRequest, "Missing app_id")

        // Resolve the scope from whichever credential was presented. Both land
        // on the same OrgContext, so the checks below are identical either way.
        val apiKey = call.principal<ApiKeyPrincipal>()
        val context = (
                if (apiKey != null) Storage.orgContextForApiKey(apiKey, req.orgId, null)
                else Storage.orgContextById(req.orgId, call.subject())
                ) ?: return@post call.respond(HttpStatusCode.NotFound, "Organization not found")

        if (context.restrictedToAppId != null && context.restrictedToAppId != req.appId) {
            return@post call.respond(HttpStatusCode.NotFound, "App not found")
        }

        if (!context.role.canImport) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot import routes.",
            )
        }

        Storage.getAppInOrg(req.appId, context.orgId)
            ?: return@post call.respond(HttpStatusCode.NotFound, "App not found")

        call.respond(HttpStatusCode.Created, importRoutes(req.appId, req))
    }
}

/**
 * An import is a full snapshot of the app's routes, not a patch: every
 * previously imported deeplink is dropped first so routes that disappeared
 * upstream disappear here too. Deeplinks created by hand are untouched.
 */
private fun importRoutes(appId: String, req: ImportRequest): List<Deeplink> {
    val deeplinks = req.routes.map { route ->
        Deeplink(
            id = deterministicDeeplinkId(appId, route.host, route.path),
            appId = appId,
            name = route.name,
            description = route.description,
            host = route.host,
            path = route.path,
            queryParams = route.query.associate { it.name to QueryParam(it.type, it.required) },
            imported = true,
        )
    }
    return Storage.replaceImportedDeeplinks(appId, deeplinks)
}

private fun deterministicDeeplinkId(appId: String, host: String, path: String): String {
    val input = "$appId|$host|$path".toByteArray(Charsets.UTF_8)
    return UUID.nameUUIDFromBytes(input).toString()
}
