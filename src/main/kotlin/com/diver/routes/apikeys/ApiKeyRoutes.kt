package com.diver.routes.apikeys

import com.diver.auth.hashApiKey
import com.diver.auth.newApiKey
import com.diver.auth.orgContext
import com.diver.auth.subject
import com.diver.models.ApiKey
import com.diver.models.CreateApiKeyRequest
import com.diver.models.CreatedApiKey
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

/**
 * Managing CI keys is an owner/admin job — the same people who manage members,
 * since a key is just another way into the organization.
 */
private suspend fun io.ktor.server.application.ApplicationCall.requireKeyManager(verb: String): Boolean {
    val role = orgContext().role
    if (role.canManageMembers) return true
    respond(HttpStatusCode.Forbidden, "Your role ($role) cannot $verb API keys.")
    return false
}

fun Route.getApiKeys() {
    get("/api-keys") {
        if (!call.requireKeyManager("view")) return@get
        call.respond(Storage.apiKeysFor(call.orgContext().orgId))
    }
}

/**
 * Mints a key and returns it **once**. Only the hash is stored, so a lost key
 * is replaced rather than recovered.
 */
fun Route.postApiKey() {
    post("/api-keys") {
        if (!call.requireKeyManager("create")) return@post
        val orgId = call.orgContext().orgId

        val req = call.receive<CreateApiKeyRequest>()
        if (req.name.isBlank()) {
            return@post call.respond(HttpStatusCode.BadRequest, "Give the key a name.")
        }

        // An app-scoped key must name an app in *this* organization.
        req.appId?.let { appId ->
            Storage.getAppInOrg(appId, orgId)
                ?: return@post call.respond(HttpStatusCode.NotFound, "App not found")
        }

        val apiKey = ApiKey(
            id = UUID.randomUUID().toString(),
            organizationId = orgId,
            appId = req.appId,
            name = req.name.trim(),
            createdBy = call.subject(),
            createdAt = System.currentTimeMillis(),
        )

        val raw = newApiKey()
        Storage.createApiKey(apiKey, hashApiKey(raw))
        call.respond(HttpStatusCode.Created, CreatedApiKey(apiKey, raw))
    }
}

fun Route.deleteApiKey() {
    delete("/api-keys/{keyId}") {
        if (!call.requireKeyManager("revoke")) return@delete
        val revoked = Storage.revokeApiKey(call.orgContext().orgId, call.parameters["keyId"]!!)
        if (!revoked) return@delete call.respond(HttpStatusCode.NotFound, "API key not found")
        call.respond(HttpStatusCode.NoContent)
    }
}
