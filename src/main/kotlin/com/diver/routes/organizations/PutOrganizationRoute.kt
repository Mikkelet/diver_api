package com.diver.routes.organizations

import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.models.CreateOrganizationRequest
import com.diver.models.Organization
import com.diver.models.Role
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putOrganization() {
    put {
        if (!call.requireCapability(Role::canManageOrg, "rename this organization")) return@put
        val existing = call.orgContext().organization
        val req = call.receive<CreateOrganizationRequest>()
        if (req.name.isEmpty()) return@put call.respond(HttpStatusCode.BadRequest, "Missing name")
        val org = Organization(id = existing.id, name = req.name, slug = existing.slug)
        Storage.updateOrganization(org)
        call.respond(HttpStatusCode.OK, org)
    }
}
