package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getAppBySlug() {
    get("/apps/by-slug/{appSlug}") {
        val app = Storage.getAppBySlug(call.orgContext().orgId, call.parameters["appSlug"]!!)
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")
        call.respond(app)
    }
}
