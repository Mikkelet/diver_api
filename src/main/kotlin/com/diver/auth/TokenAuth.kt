package com.diver.auth

import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.interfaces.JWTVerifier
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.response.*
import java.net.URI
import java.util.concurrent.TimeUnit

/** Name of the JWT auth provider; used by `authenticate(TOKEN_AUTH)`. */
const val TOKEN_AUTH = "diver-auth"

/**
 * Installs access-token verification.
 *
 * This service holds no credentials of any kind — it validates RS256 signatures
 * against the public JWKS that diver_auth publishes. Human users and CI callers
 * present the same kind of token and are verified the same way; the difference
 * between them is a *membership row*, not a second auth path.
 */
fun Application.configureTokenAuth(verifierOverride: JWTVerifier? = null) {
    val config = environment.config.config("auth")

    val issuer = config.property("issuer").getString().trimEnd('/')

    val audiences = config.propertyOrNull("audience")?.getString().orEmpty()
        .split(",").map { it.trim() }.filter { it.isNotEmpty() }

    // The issuer is the browser-facing URL, which this container often cannot
    // resolve; allow the JWKS fetch to target internal DNS instead.
    val jwksUrl = config.propertyOrNull("jwksUrl")?.getString()
        ?.takeIf { it.isNotBlank() }
        ?: "$issuer/.well-known/jwks.json"

    val jwkProvider by lazy {
        JwkProviderBuilder(URI(jwksUrl).toURL())
            .cached(10, 24, TimeUnit.HOURS)
            .rateLimited(10, 1, TimeUnit.MINUTES)
            .build()
    }

    install(Authentication) {
        apiKey(API_KEY_AUTH)

        jwt(TOKEN_AUTH) {
            // Tests inject a verifier built from a local keypair; production
            // fetches the public keys from diver_auth's JWKS.
            if (verifierOverride != null) {
                verifier(verifierOverride)
            } else {
                verifier(jwkProvider, issuer) {
                    acceptLeeway(3)
                    if (audiences.isNotEmpty()) {
                        withAnyOfAudience(*audiences.toTypedArray())
                    }
                }
            }
            validate { credential ->
                // A token without a subject can't be mapped to a membership.
                credential.payload.subject?.let { JWTPrincipal(credential.payload) }
            }
            challenge { _, _ ->
                call.respond(HttpStatusCode.Unauthorized, "Invalid or missing token")
            }
        }
    }
}

/** The authenticated caller's subject. Only valid inside `authenticate`. */
fun ApplicationCall.subject(): String =
    principal<JWTPrincipal>()?.subject
        ?: error("subject() called outside an authenticated route")

private fun ApplicationCall.claim(name: String): String? =
    principal<JWTPrincipal>()?.payload?.getClaim(name)
        ?.takeIf { !it.isNull && !it.isMissing }?.asString()

/** Email from the token, lowercased. Used to match invitations to the caller. */
fun ApplicationCall.email(): String? = claim("email")?.trim()?.lowercase()

/** Display name from the token, falling back to the username. */
fun ApplicationCall.displayName(): String? = claim("name") ?: claim("preferred_username")
