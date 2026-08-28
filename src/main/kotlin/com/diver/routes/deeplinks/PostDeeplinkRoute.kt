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
import java.util.UUID

fun Route.postDeeplink() {
    post("/apps/{appId}/deeplinks") {
        if (!call.requireCapability(Role::canWrite, "create deeplinks")) return@post
        val appId = call.parameters["appId"]!!
        Storage.getAppInOrg(appId, call.orgContext().orgId)
            ?: return@post call.respond(HttpStatusCode.NotFound, "App not found")
        val req = call.receive<Deeplink>()
        val deeplink = req.copy(id = UUID.randomUUID().toString(), appId = appId)
        Storage.insertDeeplink(deeplink)
        call.respond(HttpStatusCode.Created, deeplink)
    }
}
