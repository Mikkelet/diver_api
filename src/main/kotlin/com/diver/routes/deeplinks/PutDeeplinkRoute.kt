package com.diver.routes.deeplinks

import com.diver.models.CreateDeeplinkRequest
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.net.URI
import kotlin.collections.get

fun Route.putDeeplink() {
    put("/organizations/{orgId}/apps/{appId}/deeplinks/{deeplinkId}") {
        val appId = call.parameters["appId"]
            ?: return@put call.respond(HttpStatusCode.BadRequest, "Missing appId")
        val existing = Storage.deeplinks[call.parameters["deeplinkId"]]
            ?.takeIf { it.appId == appId }
            ?: return@put call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        val req = call.receive<CreateDeeplinkRequest>()
        val uri = URI(req.url)
        val updated = existing.copy(
            description = req.description ?: "",
            host = uri.host ?: "",
            fragment = uri.fragment ?: "",
            queryParams = uri.query?.split("&") ?: emptyList(),
        )
        Storage.deeplinks[updated.id] = updated
        call.respond(updated)
    }
}
