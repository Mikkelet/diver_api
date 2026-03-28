package com.diver.routes.deeplinks

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlin.collections.get

fun Route.deleteDeeplink() {
    delete("/organizations/{orgId}/apps/{appId}/deeplinks/{deeplinkId}") {
        val appId = call.parameters["appId"]
            ?: return@delete call.respond(HttpStatusCode.BadRequest, "Missing appId")
        Storage.deeplinks[call.parameters["deeplinkId"]]
            ?.takeIf { it.appId == appId }
            ?: return@delete call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        Storage.deeplinks.remove(call.parameters["deeplinkId"])
        call.respond(HttpStatusCode.NoContent)
    }
}
