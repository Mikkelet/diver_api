package com.diver.routes.organizations

import com.diver.models.CreateOrganizationRequest
import com.diver.models.Organization
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.putOrganization() {
    put("/organizations/{orgId}") {
        val orgId = call.parameters["orgId"]
            ?: return@put call.respond(HttpStatusCode.BadRequest, "Missing orgId")
        val existingOrg = Storage.getOrganization(orgId)
            ?: return@put call.respond(HttpStatusCode.NotFound, "Organization not found")
        val req = call.receive<CreateOrganizationRequest>()
        if (req.name.isEmpty()) return@put call.respond(HttpStatusCode.BadRequest, "Missing name")
        val org = Organization(
            id = existingOrg.id,
            name = req.name,
            slug = existingOrg.slug,
        )
        Storage.updateOrganization(org)
        call.respond(HttpStatusCode.OK, org)
    }
}
