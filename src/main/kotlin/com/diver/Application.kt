package com.diver

import com.diver.database.DatabaseFactory
import com.diver.routes.organizations.deleteOrganization
import com.diver.routes.organizations.getOrganization
import com.diver.routes.organizations.getOrganizationBySlug
import com.diver.routes.organizations.getOrganizations
import com.diver.routes.organizations.postOrganization
import com.diver.routes.organizations.putOrganization
import com.diver.routes.apps.deleteApp
import com.diver.routes.apps.getApp
import com.diver.routes.apps.getAppBySlug
import com.diver.routes.apps.getApps
import com.diver.routes.apps.postApp
import com.diver.routes.apps.putApp
import com.diver.routes.deeplinks.deleteDeeplink
import com.diver.routes.deeplinks.getDeeplink
import com.diver.routes.deeplinks.getDeeplinks
import com.diver.routes.deeplinks.postDeeplink
import com.diver.routes.deeplinks.putDeeplink
import com.diver.routes.imports.postImport
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

fun Application.module() {
    DatabaseFactory.init(environment)

    install(CORS) {
        allowHost("diver.mthy.dev", schemes = listOf("https"))
        allowHost("dev.diver.mthy.dev", schemes = listOf("https"))
        allowHost("localhost:3300")
        allowHost("localhost:5173")
        allowHost("localhost:3291")
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
    }

    install(ContentNegotiation) {
        json(Json { prettyPrint = true; ignoreUnknownKeys = true })
    }

    install(StatusPages) {
        exception<IllegalArgumentException> { call, cause ->
            call.respond(HttpStatusCode.BadRequest, cause.message ?: "Bad request")
        }
        exception<Throwable> { call, cause ->
            println(cause.message ?: "Unknown error")
            call.respond(HttpStatusCode.InternalServerError, cause.message ?: "Internal error")
        }
    }

    routing {
        // -- Organizations --
        getOrganizations()
        postOrganization()
        getOrganization()
        getOrganizationBySlug()
        putOrganization()
        deleteOrganization()

        // -- Apps--
        getApps()
        postApp()
        getApp()
        getAppBySlug()
        putApp()
        deleteApp()

        // -- Deeplinks--
        getDeeplinks()
        postDeeplink()
        getDeeplink()
        putDeeplink()
        deleteDeeplink()

        // -- Import --
        postImport()
    }
}
