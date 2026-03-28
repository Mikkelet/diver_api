package com.diver.routes.organizations

import com.diver.storage.Storage
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getOrganizations() {
    get("/organizations") {
        call.respond(Storage.organizations.values.toList())
    }
}
