package com.diver.routes.deeplinks

import com.diver.auth.orgContext
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getDeeplink() {
    get("/apps/{appId}/deeplinks/{deeplinkId}") {
        val deeplink = Storage.getDeeplinkInOrg(
            call.parameters["deeplinkId"]!!,
            call.parameters["appId"]!!,
            call.orgContext().orgId,
        ) ?: return@get call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        call.respond(deeplink)
    }
}
