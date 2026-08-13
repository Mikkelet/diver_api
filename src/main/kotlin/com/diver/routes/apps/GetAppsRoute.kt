package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.storage.Storage
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.getApps() {
    get("/apps") { call.respond(Storage.appsForOrg(call.orgContext().orgId)) }
}
