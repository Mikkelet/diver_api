package com.diver.routes.deeplinks

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.Deeplink
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putDeeplink() {
    put("/apps/{appId}/deeplinks/{deeplinkId}") {
        if (!call.requireCapability(Role::canWrite, "edit deeplinks")) return@put
        val existing = Storage.getDeeplinkInOrg(
            call.parameters["deeplinkId"]!!,
            call.parameters["appId"]!!,
            call.orgContext().orgId,
        ) ?: return@put call.respond(HttpStatusCode.NotFound, "Deeplink not found")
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
