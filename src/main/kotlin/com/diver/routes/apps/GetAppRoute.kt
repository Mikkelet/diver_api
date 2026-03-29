package com.diver.routes.apps

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getApp() {
    get("/organizations/{orgId}/apps/{appId}") {
        val orgId = call.parameters["orgId"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        val app = Storage.getApp(call.parameters["appId"]!!)
            ?.takeIf { it.organizationId == orgId }
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")
        call.respond(app)
    }
}
