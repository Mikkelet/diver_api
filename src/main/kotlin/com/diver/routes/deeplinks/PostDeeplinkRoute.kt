package com.diver.routes.deeplinks

import com.diver.models.Deeplink
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.postDeeplink() {
    post("/organizations/{orgId}/apps/{appId}/deeplinks") {
        val appId = call.parameters["appId"]
            ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing appId")
        if (!Storage.apps.containsKey(appId)) {
            return@post call.respond(HttpStatusCode.NotFound, "App not found")
        }
        val req = call.receive<Deeplink>()
        Storage.deeplinks[req.id] = req
        call.respond(HttpStatusCode.Created, req)
    }
}