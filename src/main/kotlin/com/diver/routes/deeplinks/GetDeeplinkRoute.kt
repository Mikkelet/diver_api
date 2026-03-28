package com.diver.routes.deeplinks

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlin.collections.get

fun Route.getDeeplink() {
    get("/organizations/{orgId}/apps/{appId}/deeplinks/{deeplinkId}") {
        val appId = call.parameters["appId"]
            ?: return@get call.respond(HttpStatusCode.BadRequest, "Missing appId")
        val deeplink = Storage.deeplinks[call.parameters["deeplinkId"]]
            ?.takeIf { it.appId == appId }
            ?: return@get call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        call.respond(deeplink)
    }
}
