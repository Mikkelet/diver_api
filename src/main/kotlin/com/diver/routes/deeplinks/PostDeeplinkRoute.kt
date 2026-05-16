package com.diver.routes.deeplinks

import com.diver.models.Deeplink
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.postDeeplink() {
    post("/organizations/{orgId}/apps/{appId}/deeplinks") {
        try {
            val appId = call.parameters["appId"]
                ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing appId")
            if (!Storage.appExists(appId)) {
                return@post call.respond(HttpStatusCode.NotFound, "App not found")
            }
            val req = call.receive<Deeplink>()
            val deeplink = req.copy(
                id = UUID.randomUUID().toString(),
                appId = appId)
            Storage.insertDeeplink(deeplink)
            call.respond(HttpStatusCode.Created, deeplink)
        } catch (e: Exception) {
            e.printStackTrace()
            call.respond(HttpStatusCode.NotFound, "Unknown error")
        }
    }
}
