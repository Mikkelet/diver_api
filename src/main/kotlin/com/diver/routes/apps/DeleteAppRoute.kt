package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.deleteApp() {
    delete("/apps/{appId}") {
        if (!call.requireCapability(Role::canWrite, "delete apps")) return@delete
        val app = Storage.getAppInOrg(call.parameters["appId"]!!, call.orgContext().orgId)
            ?: return@delete call.respond(HttpStatusCode.NotFound, "App not found")
        Storage.deleteApp(app.id)
        call.respond(HttpStatusCode.NoContent)
    }
}
