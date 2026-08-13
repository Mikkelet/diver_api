package com.diver.routes.organizations

import com.diver.auth.orgContext
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getOrganization() {
    // Membership was resolved by the enclosing scope; reaching here means access.
    get { call.respond(call.orgContext().organization) }
}
