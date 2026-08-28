package com.diver.auth

import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Name of the API-key auth provider. */
const val API_KEY_AUTH = "api-key"

/**
 * Distinguishes a CI key from a JWT at a glance — in logs, in secret scanners,
 * and for the JWT provider, which simply fails to parse anything with it.
 */
const val API_KEY_PREFIX = "dk_"

/** What a valid CI key resolves to. */
data class ApiKeyPrincipal(
    val keyId: String,
    val organizationId: String,
    /** Non-null when the key is restricted to a single app. */
    val appId: String?,
)

private val secureRandom = SecureRandom()

fun newApiKey(): String {
    val bytes = ByteArray(32).also(secureRandom::nextBytes)
    return API_KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

fun hashApiKey(key: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }

/**
 * Authenticates `Authorization: Bearer dk_…`.
 *
 * Registered alongside the JWT provider so a single `authenticate(...)` block
 * accepts either. It deliberately raises **no challenge**: when both providers
 * fail, the JWT provider's challenge produces the 401.
 */
class ApiKeyAuthProvider internal constructor(config: Config) : AuthenticationProvider(config) {

    override suspend fun onAuthenticate(context: AuthenticationContext) {
        val header = context.call.request.headers[HttpHeaders.Authorization] ?: return
        if (!header.startsWith("Bearer ", ignoreCase = true)) return

        val raw = header.substring("Bearer ".length).trim()
        if (!raw.startsWith(API_KEY_PREFIX)) return

        val record = Storage.liveApiKeyByHash(hashApiKey(raw)) ?: return
        Storage.touchApiKey(record.id)

        context.principal(
            ApiKeyPrincipal(
                keyId = record.id,
                organizationId = record.organizationId,
                appId = record.appId,
            )
        )
    }

    class Config internal constructor(name: String) : AuthenticationProvider.Config(name)
}

fun AuthenticationConfig.apiKey(name: String) {
    register(ApiKeyAuthProvider(ApiKeyAuthProvider.Config(name)))
}
