package com.diver.support

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.diver.configureHttp
import com.diver.configureRouting
import com.diver.auth.configureTokenAuth
import com.diver.database.DatabaseFactory
import io.ktor.client.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.config.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.sql.DriverManager
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.UUID

/**
 * Shared database connection and signing key for the whole test run.
 *
 * These are integration tests: they run the real routing, the real membership
 * interceptor and real SQL against real PostgreSQL, because the behaviour under
 * test *is* the interaction between them. Only the JWKS fetch is stubbed.
 *
 * Testcontainers would be tidier, but it cannot negotiate with Docker 29.x, so
 * the database is supplied by URL instead: `docker compose up -d db` locally, or
 * a service container in CI.
 */
object TestStack {

    const val ISSUER = "http://test-issuer"
    const val AUDIENCE = "diver-api"

    private val dbUrl: String =
        System.getenv("TEST_DB_URL") ?: "jdbc:postgresql://localhost:5433/diver_test"
    private val dbUser: String = System.getenv("TEST_DB_USER") ?: "mikkelthygesen"
    private val dbPassword: String = System.getenv("TEST_DB_PASSWORD") ?: "postgres"

    /** Fails with instructions rather than a stack trace nobody can act on. */
    fun requireDatabase() {
        try {
            DriverManager.getConnection(dbUrl, dbUser, dbPassword).close()
        } catch (e: Exception) {
            throw IllegalStateException(
                """
                Cannot reach the test database at $dbUrl

                Start it with:   docker compose up -d db
                Or point elsewhere: TEST_DB_URL / TEST_DB_USER / TEST_DB_PASSWORD
                """.trimIndent(),
                e,
            )
        }
    }

    private val keyPair by lazy {
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }

    private val algorithm: Algorithm by lazy {
        Algorithm.RSA256(keyPair.public as RSAPublicKey, keyPair.private as RSAPrivateKey)
    }

    /** Stands in for the JWKS fetch — same algorithm, no network. */
    val verifier: com.auth0.jwt.interfaces.JWTVerifier by lazy {
        JWT.require(algorithm).withIssuer(ISSUER).withAudience(AUDIENCE).build()
    }

    /** Mints a token exactly as diver_auth would. */
    fun tokenFor(subject: String, email: String, name: String): String {
        val now = System.currentTimeMillis()
        return JWT.create()
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE)
            .withSubject(subject)
            .withClaim("email", email)
            .withClaim("name", name)
            .withIssuedAt(Date(now))
            .withExpiresAt(Date(now + 900_000))
            .sign(algorithm)
    }

    fun config() = MapApplicationConfig(
        "database.url" to dbUrl,
        "database.driver" to "org.postgresql.Driver",
        "database.user" to dbUser,
        "database.password" to dbPassword,
        "auth.issuer" to ISSUER,
        "auth.audience" to AUDIENCE,
        "auth.jwksUrl" to "",
        "bootstrap.ownerSubject" to "",
    )

    /** Wipes state between tests so ordering can never matter. */
    fun truncateAll() {
        DriverManager.getConnection(dbUrl, dbUser, dbPassword).use { conn ->
            conn.createStatement().execute(
                """
                TRUNCATE TABLE deeplink_query_params, deeplinks,
                               app_environment_cert_fingerprints, app_environments,
                               api_keys, apps, organization_invitations,
                               organization_members, organizations
                RESTART IDENTITY CASCADE
                """.trimIndent()
            )
        }
    }
}

/** A signed-in person, as the tests think of them. */
data class TestUser(val subject: String, val email: String, val name: String) {
    val token: String get() = TestStack.tokenFor(subject, email, name)

    companion object {
        fun create(name: String) = TestUser(
            subject = UUID.randomUUID().toString(),
            email = "${name.lowercase()}@test.example",
            name = name,
        )
    }
}

/**
 * Boots the real application against the shared container, with the JWKS fetch
 * swapped for a local verifier. Everything else — routing, the membership
 * interceptor, storage — is exactly the production wiring.
 */
fun apiTest(block: suspend ApplicationTestBuilder.(client: HttpClient) -> Unit) = testApplication {
    TestStack.requireDatabase()
    environment { config = TestStack.config() }
    application {
        DatabaseFactory.init(environment)
        configureTokenAuth(TestStack.verifier)
        configureHttp()
        configureRouting()
    }
    val json = createClient {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    // The app has to start before the schema exists, so truncate after boot.
    json.get("/health")
    TestStack.truncateAll()
    block(json)
}

// ── Request helpers ────────────────────────────────────────

fun HttpRequestBuilder.asUser(user: TestUser) {
    header(HttpHeaders.Authorization, "Bearer ${user.token}")
}

fun HttpRequestBuilder.withKey(key: String) {
    header(HttpHeaders.Authorization, "Bearer $key")
}

fun HttpRequestBuilder.jsonBody(raw: String) {
    contentType(ContentType.Application.Json)
    setBody(raw)
}

suspend fun HttpResponse.json(): JsonElement = Json.parseToJsonElement(bodyAsText())

suspend fun HttpResponse.str(field: String): String =
    json().jsonObject[field]!!.jsonPrimitive.content

suspend fun HttpResponse.size(): Int = json().jsonArray.size
