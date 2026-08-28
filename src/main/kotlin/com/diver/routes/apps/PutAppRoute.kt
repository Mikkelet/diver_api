package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.App
import com.diver.models.CreateAppRequest
import com.diver.models.Role
import com.diver.models.normalizedEnvironments
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putApp() {
    put("/apps/{appId}") {
        if (!call.requireCapability(Role::canWrite, "edit apps")) return@put
        val orgId = call.orgContext().orgId
        val appId = call.parameters["appId"]!!
        val existing = Storage.getAppInOrg(appId, orgId)
            ?: return@put call.respond(HttpStatusCode.NotFound, "App not found")
        val req = call.receive<CreateAppRequest>()
        if (req.environments.isEmpty()) return@put call.respond(
            HttpStatusCode.BadRequest,
            "At least one environment is required"
        )
        if (req.name.isEmpty()) return@put call.respond(HttpStatusCode.BadRequest, "Missing name")
        val environments = req.environments.normalizedEnvironments()
        val app = App(
            id = appId,
            organizationId = orgId,
            name = req.name,
            slug = existing.slug,
            environments = environments,
        )
        Storage.updateApp(app)
        call.respond(HttpStatusCode.OK, app)
    }
}
