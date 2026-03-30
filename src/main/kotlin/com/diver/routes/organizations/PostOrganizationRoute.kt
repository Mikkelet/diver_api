package com.diver.routes.organizations

import com.diver.models.CreateOrganizationRequest
import com.diver.models.Organization
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.apache.commons.text.CaseUtils
import java.util.UUID

fun Route.postOrganization() {
    post("/organizations") {
        val req = call.receive<CreateOrganizationRequest>()
        val slug = CaseUtils.toCamelCase(req.name, false, ' ', '-', '_')
            .replace(Regex("([a-z])([A-Z])"), "$1-$2")
            .lowercase()
        if (Storage.slugExists(slug)) {
            call.respond(HttpStatusCode.Conflict, "Slug already in use")
            return@post
        }
        val org = Organization(
            id = UUID.randomUUID().toString(),
            name = req.name,
            slug = slug,
        )
        Storage.insertOrganization(org)
        call.respond(HttpStatusCode.Created, org)
    }
}
