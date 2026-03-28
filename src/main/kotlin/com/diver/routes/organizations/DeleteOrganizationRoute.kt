package com.diver.routes.organizations

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.deleteOrganization() {
    delete("/organizations/{orgId}") {
        val removed = Storage.organizations.remove(call.parameters["orgId"])
            ?: return@delete call.respond(HttpStatusCode.NotFound, "Organization not found")
        val appIds = Storage.appsForOrg(removed.id).map { it.id }
        appIds.forEach { appId ->
            Storage.deeplinks.values.removeIf { it.appId == appId }
            Storage.apps.remove(appId)
        }
        call.respond(HttpStatusCode.NoContent)
    }
}
