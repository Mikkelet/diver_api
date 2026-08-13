package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.App
import com.diver.models.CreateAppRequest
import com.diver.models.Role
import com.diver.models.normalizedEnvironments
import com.diver.storage.Storage
import com.diver.util.SlugGenerator
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.postApp() {
    post("/apps") {
        if (!call.requireCapability(Role::canWrite, "create apps")) return@post
        val orgId = call.orgContext().orgId
        val req = call.receive<CreateAppRequest>()
        if (req.environments.isEmpty()) return@post call.respond(HttpStatusCode.BadRequest, "At least one environment is required")
        if (req.name.isEmpty()) return@post call.respond(HttpStatusCode.BadRequest, "Missing name")
        // Throws IllegalArgumentException on a malformed scheme, link domain or
        // platform identity; StatusPages turns that into a 400 with the message.
        val environments = req.environments.normalizedEnvironments()
        val slug = SlugGenerator.generate(req.name, "app") { candidate ->
            Storage.appSlugExistsInOrg(orgId, candidate)
        }
        val app = App(
            id = UUID.randomUUID().toString(),
            organizationId = orgId,
            name = req.name,
            slug = slug,
            environments = environments,
        )
        Storage.insertApp(app)
        call.respond(HttpStatusCode.Created, app)
    }
}
