package com.diver.routes.deeplinks

import com.diver.models.CreateDeeplinkRequest
import com.diver.models.Deeplink
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.net.URI
import java.util.UUID

fun Route.postDeeplink() {
    post("/organizations/{orgId}/apps/{appId}/deeplinks") {
        val appId = call.parameters["appId"]
            ?: return@post call.respond(HttpStatusCode.BadRequest, "Missing appId")
        if (!Storage.apps.containsKey(appId)) {
            return@post call.respond(HttpStatusCode.NotFound, "App not found")
        }
        val req = call.receive<CreateDeeplinkRequest>()
        val uri = URI(req.url)
        val deeplink = Deeplink(
            id = UUID.randomUUID().toString(),
            appId = appId,
            description = req.description ?: "",
            host = uri.host ?: "",
            fragment = uri.fragment ?: "",
            queryParams = uri.query?.split("&") ?: emptyList(),
        )
        Storage.deeplinks[deeplink.id] = deeplink
        call.respond(HttpStatusCode.Created, deeplink)
    }
}
