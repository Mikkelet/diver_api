package com.diver.routes.apps

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlin.collections.get

fun Route.deleteApp() {
    delete("/organizations/{orgId}/apps/{appId}") {
        val orgId = call.parameters["orgId"]
            ?: return@delete call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        val app = Storage.apps[call.parameters["appId"]]
            ?.takeIf { it.organizationId == orgId }
            ?: return@delete call.respond(HttpStatusCode.NotFound, "App not found")
        Storage.deeplinks.values.removeIf { it.appId == app.id }
        Storage.apps.remove(app.id)
        call.respond(HttpStatusCode.NoContent)
    }
}
