package com.diver.routes.organizations

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getOrganizationBySlug() {
    get("/organizations/by-slug/{orgSlug}") {
        val slug = call.parameters["orgSlug"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing orgSlug")
        val org = Storage.getOrganizationBySlug(slug)
            ?: return@get call.respond(HttpStatusCode.NotFound, "Organization not found")
        call.respond(org)
    }
}
