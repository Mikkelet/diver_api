package com.diver.routes.organizations

import com.diver.auth.subject
import com.diver.storage.Storage
import io.ktor.server.response.*
import io.ktor.server.routing.*

/**
 * Lists only the organizations the caller belongs to. The membership join is
 * the authorization — there is no "all organizations" query any more.
 */
fun Route.getOrganizations() {
    get("/organizations") {
        call.respond(Storage.organizationsForSubject(call.subject()))
    }
}
