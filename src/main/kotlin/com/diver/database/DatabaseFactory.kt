package com.diver.database

import com.diver.models.Role
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.*
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.transactions.transaction

object DatabaseFactory {

    /**
     * Guards against a second connection pool. Production calls [init] once, but
     * tests build the application repeatedly against one database and would
     * otherwise exhaust Postgres' connection limit.
     */
    private var connected = false

    fun init(environment: ApplicationEnvironment) {
        if (connected) return
        val config = environment.config.config("database")
        val url = config.property("url").getString()
        val user = config.property("user").getString()
        val password = config.property("password").getString()
        val driver = config.property("driver").getString()

        val hikariConfig = HikariConfig().apply {
            jdbcUrl = url
            driverClassName = driver
            username = user
            this.password = password
            maximumPoolSize = 10
            isAutoCommit = false
            transactionIsolation = "TRANSACTION_REPEATABLE_READ"
            validate()
        }

        Database.connect(HikariDataSource(hikariConfig))
        connected = true

        transaction {
            SchemaUtils.createMissingTablesAndColumns(
                Organizations,
                OrganizationMembers,
                OrganizationInvitations,
                Apps,
                AppEnvironments,
                AppEnvironmentCertFingerprints,
                ApiKeys,
                Deeplinks,
                DeeplinkQueryParams,
            )
        }

        backfillOwnerlessOrganizations(environment)
    }

    /**
     * Adopts organizations that predate the membership table.
     *
     * Without this, every organization created before this release becomes
     * invisible to everyone — memberless means unreachable by design. Set
     * `BOOTSTRAP_OWNER_SUBJECT` to an OIDC subject once per environment; it is
     * idempotent and does nothing when every organization already has a member.
     */
    private fun backfillOwnerlessOrganizations(environment: ApplicationEnvironment) {
        val subject = environment.config
            .propertyOrNull("bootstrap.ownerSubject")?.getString()
            ?.takeIf { it.isNotBlank() }
            ?: return

        transaction {
            val claimed = Organizations
                .selectAll()
                .map { it[Organizations.id] }
                .filter { orgId ->
                    OrganizationMembers
                        .selectAll()
                        .where { OrganizationMembers.organizationId eq orgId }
                        .empty()
                }

            val now = System.currentTimeMillis()
            claimed.forEach { orgId ->
                OrganizationMembers.insert {
                    it[organizationId] = orgId
                    it[OrganizationMembers.subject] = subject
                    it[role] = Role.OWNER.name
                    it[createdAt] = now
                }
            }

            if (claimed.isNotEmpty()) {
                println("[bootstrap] Assigned ${claimed.size} ownerless organization(s) to $subject")
            }
        }
    }
}
