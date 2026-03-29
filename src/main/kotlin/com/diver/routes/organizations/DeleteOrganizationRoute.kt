package com.diver.routes.organizations

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.deleteOrganization() {
    delete("/organizations/{orgId}") {
        Storage.deleteOrganization(call.parameters["orgId"]!!)
            ?: return@delete call.respond(HttpStatusCode.NotFound, "Organization not found")
        call.respond(HttpStatusCode.NoContent)
    }
}
