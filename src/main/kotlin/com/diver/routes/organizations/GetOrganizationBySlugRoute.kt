package com.diver.routes.organizations

import com.diver.auth.orgContext
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getOrganizationBySlug() {
    get { call.respond(call.orgContext().organization) }
}
