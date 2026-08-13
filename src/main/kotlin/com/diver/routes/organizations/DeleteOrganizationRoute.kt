package com.diver.routes.organizations

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.deleteOrganization() {
    delete {
        if (!call.requireCapability(Role::canManageOrg, "delete this organization")) return@delete
        Storage.deleteOrganization(call.orgContext().orgId)
        call.respond(HttpStatusCode.NoContent)
    }
}
