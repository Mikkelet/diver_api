package com.diver.routes.deeplinks

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getDeeplinks() {
    get("/organizations/{orgId}/apps/{appId}/deeplinks") {
        val appId = call.parameters["appId"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing appId")
        if (!Storage.apps.containsKey(appId)) {
            return@get call.respond(HttpStatusCode.NotFound, "App not found")
        }
        call.respond(Storage.deeplinksForApp(appId))
    }
}
