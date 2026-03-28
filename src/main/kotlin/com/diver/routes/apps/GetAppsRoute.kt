package com.diver.routes.apps

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getApps() {
    get("/organizations/{orgId}/apps") {
        val orgId = call.parameters["orgId"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        if (!Storage.organizations.containsKey(orgId)) {
            return@get call.respond(HttpStatusCode.NotFound, "Organization not found")
        }
        call.respond(Storage.appsForOrg(orgId))
    }
}
