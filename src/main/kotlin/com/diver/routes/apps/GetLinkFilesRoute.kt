package com.diver.routes.apps

import com.diver.auth.orgContext
import com.diver.linkfiles.LinkFiles
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

/**
 * The Digital Asset Links and apple-app-site-association files for one
 * environment, generated from its platform identity and the app's deeplinks.
 *
 * Authenticated and read-only. Diver does not host these files: both platforms
 * fetch them from `https://<link domain>/.well-known/…`, so they have to be
 * served by whoever owns the domain. This endpoint exists so the dashboard can
 * show exactly what to upload there.
 */
fun Route.getLinkFiles() {
    get("/apps/{appId}/environments/{environment}/link-files") {
        val orgId = call.orgContext().orgId
        val appId = call.parameters["appId"]!!
        val environmentName = call.parameters["environment"]!!

        val app = Storage.getAppInOrg(appId, orgId)
            ?: return@get call.respond(HttpStatusCode.NotFound, "App not found")

        val environment = app.environments.firstOrNull { it.name == environmentName }
            ?: return@get call.respond(HttpStatusCode.NotFound, "Environment '$environmentName' not found")

        val deeplinks = Storage.deeplinksForAppInOrg(appId, orgId)
        call.respond(LinkFiles.generate(environment, deeplinks))
    }
}
