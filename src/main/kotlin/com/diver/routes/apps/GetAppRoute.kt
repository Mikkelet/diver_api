package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getApp() {
    get("/apps/{appId}") {
        val app = Storage.getAppInOrg(call.parameters["appId"]!!, call.orgContext().orgId)
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")
        call.respond(app)
    }
}
