package com.diver.routes.apps

import com.diver.models.App
import com.diver.models.CreateAppRequest
import com.diver.storage.Storage
import com.diver.util.SlugGenerator
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.postApp() {
    post("/organizations/{orgId}/apps") {
        val orgId = call.parameters["orgId"]
            ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        if (!Storage.organizationExists(orgId)) {
            return@post call.respond(HttpStatusCode.NotFound, "Organization not found")
        }
        val req = call.receive<CreateAppRequest>()
        if (req.environments.isEmpty()) return@post call.respond(HttpStatusCode.BadRequest, "At least one environment is required")
        if (req.name.isEmpty()) return@post call.respond(HttpStatusCode.BadRequest, "Missing name")
        val slug = SlugGenerator.generate(req.name, "app") { candidate ->
            Storage.appSlugExistsInOrg(orgId, candidate)
        }
        val app = App(
            id = UUID.randomUUID().toString(),
            organizationId = orgId,
            name = req.name,
            slug = slug,
            environments = req.environments,
        )
        Storage.insertApp(app)
        call.respond(HttpStatusCode.Created, app)
    }
}
