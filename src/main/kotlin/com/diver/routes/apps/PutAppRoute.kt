package com.diver.routes.apps

import com.diver.models.App
import com.diver.models.CreateAppRequest
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putApp() {
    put("/organizations/{orgId}/apps/{appId}") {
        val orgId = call.parameters["orgId"]
            ?: return@put call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        val appId = call.parameters["appId"]
            ?: return@put call.respond(HttpStatusCode.BadRequest, "Missing appId")
        if (!Storage.organizationExists(orgId)) {
            return@put call.respond(HttpStatusCode.NotFound, "Organization not found")
        }
        val existing = Storage.getApp(appId)
            ?: return@put call.respond(HttpStatusCode.NotFound, "App not found")
        if (existing.organizationId != orgId) return@put call.respond(
            HttpStatusCode.NotFound,
            "App does not belong to this organization"
        )
        val req = call.receive<CreateAppRequest>()
        if (req.environments.isEmpty()) return@put call.respond(
            HttpStatusCode.BadRequest,
            "At least one environment is required"
        )
        if (req.name.isEmpty()) return@put call.respond(HttpStatusCode.BadRequest, "Missing name")
        val app = App(
            id = appId,
            organizationId = orgId,
            name = req.name,
            slug = existing.slug,
            environments = req.environments,
        )
        Storage.updateApp(app)
        call.respond(HttpStatusCode.OK, app)
    }
}
