package com.diver.routes.organizations

import com.diver.models.CreateOrganizationRequest
import com.diver.models.Organization
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.postOrganization() {
    post("/organizations") {
        val req = call.receive<CreateOrganizationRequest>()
        if (Storage.organizations.values.any { it.slug == req.slug }) {
            call.respond(HttpStatusCode.Conflict, "Slug already in use")
            return@post
        }
        val org = Organization(
            id = UUID.randomUUID().toString(),
            name = req.name,
            slug = req.slug,
        )
        Storage.organizations[org.id] = org
        call.respond(HttpStatusCode.Created, org)
    }
}
