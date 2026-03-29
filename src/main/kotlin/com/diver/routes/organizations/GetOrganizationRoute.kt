package com.diver.routes.organizations

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getOrganization() {
    get("/organizations/{orgId}") {
        val org = Storage.getOrganization(call.parameters["orgId"]!!)
            ?: return@get call.respond(HttpStatusCode.NotFound, "Organization not found")
        call.respond(org)
    }
}
