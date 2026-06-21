package com.diver.routes.imports

import com.diver.models.Deeplink
import com.diver.models.ImportRequest
import com.diver.models.QueryParam
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.util.UUID

fun Route.postImport() {
    post("/import") {
        val req = call.receive<ImportRequest>()

        if (req.orgId.isBlank()) {
            return@post call.respond(HttpStatusCode.BadRequest, "Missing org_id")
        }
        if (req.appId.isBlank()) {
            return@post call.respond(HttpStatusCode.BadRequest, "Missing app_id")
        }
        if (!Storage.organizationExists(req.orgId)) {
            return@post call.respond(HttpStatusCode.NotFound, "Organization not found")
        }
        val app = Storage.getApp(req.appId)
            ?: return@post call.respond(HttpStatusCode.NotFound, "App not found")
        if (app.organizationId != req.orgId) {
            return@post call.respond(HttpStatusCode.BadRequest, "App does not belong to organization")
        }

        val inserted = req.routes.map { route ->
            val deeplink = Deeplink(
                id = deterministicDeeplinkId(req.appId, route.host, route.path),
                appId = req.appId,
                name = route.name,
                description = route.description,
                host = route.host,
                path = route.path,
                queryParams = route.query.associate { it.name to QueryParam(it.type, it.required) },
                imported = true,
            )
            Storage.upsertDeeplink(deeplink)
            deeplink
        }

        call.respond(HttpStatusCode.Created, inserted)
    }
}

private fun deterministicDeeplinkId(appId: String, host: String, path: String): String {
    val input = "$appId|$host|$path".toByteArray(Charsets.UTF_8)
    return UUID.nameUUIDFromBytes(input).toString()
}
