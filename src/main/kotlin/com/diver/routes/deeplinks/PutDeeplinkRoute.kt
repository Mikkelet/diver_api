package com.diver.routes.deeplinks

import com.diver.models.Deeplink
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putDeeplink() {
    put("/organizations/{orgId}/apps/{appId}/deeplinks/{deeplinkId}") {
        val appId = call.parameters["appId"]
            ?: return@put call.respond(HttpStatusCode.BadRequest, "Missing appId")
        val existing = Storage.getDeeplink(call.parameters["deeplinkId"]!!)
            ?.takeIf { it.appId == appId }
            ?: return@put call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        val req = call.receive<Deeplink>()
        val updated = existing.copy(
            name = req.name,
            description = req.description,
            fragment = req.fragment,
            host = req.host,
            path = req.path,
            queryParams = req.queryParams,
        )
        Storage.updateDeeplink(updated)
        call.respond(updated)
    }
}
