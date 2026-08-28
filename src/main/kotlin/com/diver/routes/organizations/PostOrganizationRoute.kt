package com.diver.routes.organizations

import com.diver.auth.displayName
import com.diver.auth.email
import com.diver.auth.subject
import com.diver.models.CreateOrganizationRequest
import com.diver.models.Organization
import com.diver.storage.Storage
import com.diver.util.SlugGenerator
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

/** Any authenticated user may create an organization; they become its owner. */
fun Route.postOrganization() {
    post("/organizations") {
        val req = call.receive<CreateOrganizationRequest>()
        if (req.name.isEmpty()) return@post call.respond(HttpStatusCode.BadRequest, "Missing name")
        val slug = SlugGenerator.generate(req.name, "org", Storage::slugExists)
        val org = Organization(
            id = UUID.randomUUID().toString(),
            name = req.name,
            slug = slug,
        )
        Storage.insertOrganizationWithOwner(org, call.subject(), call.email(), call.displayName())
        call.respond(HttpStatusCode.Created, org)
    }
}
