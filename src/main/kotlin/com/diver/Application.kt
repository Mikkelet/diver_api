package com.diver

import com.diver.auth.API_KEY_AUTH
import com.diver.auth.TOKEN_AUTH
import com.diver.auth.apiKey
import com.diver.auth.configureTokenAuth
import com.diver.auth.requireOrgMembership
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
import com.diver.routes.apps.getLinkFiles
import com.diver.routes.apps.postApp
import com.diver.routes.apps.putApp
import com.diver.routes.deeplinks.deleteDeeplink
import com.diver.routes.deeplinks.getDeeplink
import com.diver.routes.deeplinks.getDeeplinks
import com.diver.routes.deeplinks.postDeeplink
import com.diver.routes.deeplinks.putDeeplink
import com.diver.routes.apikeys.deleteApiKey
import com.diver.routes.apikeys.getApiKeys
import com.diver.routes.apikeys.postApiKey
import com.diver.routes.imports.postImport
import com.diver.routes.imports.postImportLegacy
import com.diver.routes.members.deleteInvitation
import com.diver.routes.members.deleteMember
import com.diver.routes.members.getInvitations
import com.diver.routes.members.getMembers
import com.diver.routes.members.invitationRedemption
import com.diver.routes.members.postInvitation
import com.diver.routes.members.putMember
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json

fun main(args: Array<String>): Unit = io.ktor.server.netty.EngineMain.main(args)

fun Application.module() {
    DatabaseFactory.init(environment)
    configureTokenAuth()
    configureHttp()
    configureRouting()
}

/**
 * Split out from [module] so tests can assemble the same app with an injected
 * token verifier instead of one that fetches JWKS over the network.
 */
fun Application.configureHttp() {
    install(CORS) {
        allowHost("diver.mthy.dev", schemes = listOf("https"))
        allowHost("dev.diver.mthy.dev", schemes = listOf("https"))
        allowHost("localhost:3300")
        allowHost("localhost:5173")
        allowHost("localhost:3291")
        allowHeader(HttpHeaders.ContentType)
        // Without this the browser's preflight strips the bearer token and every
        // authenticated request fails CORS before it reaches a route.
        allowHeader(HttpHeaders.Authorization)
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
}

fun Application.configureRouting() {
    routing {
        get("/health") { call.respond(HttpStatusCode.OK, "ok") }

        // User tokens ONLY. These routes are about a person — "my organizations",
        // "make me an owner", "accept my invitation" — and have no meaning for a
        // CI key. Keeping them in their own authenticate block means a key gets a
        // clean 401 instead of reaching code that assumes a human.
        authenticate(TOKEN_AUTH) {
            getOrganizations()
            postOrganization()

            // Redemption sits outside the org scope: the invitee is not a member
            // yet, so requireOrgMembership() would 404 them. The token is the
            // capability; authentication supplies the subject to bind it to.
            invitationRedemption()
        }

        // Two authentication mechanisms, one authorization path: a CI key and a
        // user token both resolve to an OrgContext. Ktor tries each provider and
        // proceeds on the first success.
        authenticate(TOKEN_AUTH, API_KEY_AUTH) {
            // Everything below is scoped to a single organization. The
            // membership check lives on the route *prefix*, so any route added
            // inside these blocks inherits it and cannot forget it.
            //
            // The literal `by-slug` segment is declared first so it wins over
            // the `{orgId}` parameter for /organizations/by-slug/...
            route("/organizations/by-slug/{orgSlug}") {
                requireOrgMembership()

                getOrganizationBySlug()
                getAppBySlug()
            }

            route("/organizations/{orgId}") {
                requireOrgMembership()

                getOrganization()
                putOrganization()
                deleteOrganization()

                getMembers()
                putMember()
                deleteMember()

                getInvitations()
                postInvitation()
                deleteInvitation()

                getApiKeys()
                postApiKey()
                deleteApiKey()

                getApps()
                postApp()
                getApp()
                putApp()
                deleteApp()
                getLinkFiles()

                getDeeplinks()
                postDeeplink()
                putDeeplink()
                getDeeplink()
                deleteDeeplink()

                postImport()
            }

            // Deprecated: org/app in the body. Same checks, different shape.
            postImportLegacy()
        }
    }
}
