package com.diver.routes.apps

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getAppBySlug() {
    get("/organizations/by-slug/{orgSlug}/apps/by-slug/{appSlug}") {
        val orgSlug = call.parameters["orgSlug"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing orgSlug")
        val appSlug = call.parameters["appSlug"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing appSlug")
        val org = Storage.getOrganizationBySlug(orgSlug)
            ?: return@get call.respond(HttpStatusCode.NotFound, "Organization not found")
        val app = Storage.getAppBySlug(org.id, appSlug)
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")
        call.respond(app)
    }
}
