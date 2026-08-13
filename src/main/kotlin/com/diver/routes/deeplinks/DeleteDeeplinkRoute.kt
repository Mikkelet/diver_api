package com.diver.routes.deeplinks

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.deleteDeeplink() {
    delete("/apps/{appId}/deeplinks/{deeplinkId}") {
        if (!call.requireCapability(Role::canWrite, "delete deeplinks")) return@delete
        val deeplink = Storage.getDeeplinkInOrg(
            call.parameters["deeplinkId"]!!,
            call.parameters["appId"]!!,
            call.orgContext().orgId,
        ) ?: return@delete call.respond(HttpStatusCode.NotFound, "Deeplink not found")
        Storage.deleteDeeplink(deeplink.id)
        call.respond(HttpStatusCode.NoContent)
    }
}
