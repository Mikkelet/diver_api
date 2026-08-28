package com.diver.routes.deeplinks

import com.diver.auth.orgContext
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getDeeplinks() {
    get("/apps/{appId}/deeplinks") {
        val orgId = call.orgContext().orgId
        val appId = call.parameters["appId"]!!
        // Confirms the app is in *this* org before listing anything under it.
        Storage.getAppInOrg(appId, orgId)
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")
        call.respond(Storage.deeplinksForAppInOrg(appId, orgId))
    }
}
