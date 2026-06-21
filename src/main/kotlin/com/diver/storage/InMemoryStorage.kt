package com.diver.storage

import com.diver.database.*
import com.diver.models.App
import com.diver.models.Deeplink
import com.diver.models.Organization
import com.diver.models.QueryParam
import com.diver.models.QueryParamType
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.transactions.transaction

object Storage {

    // ── Organizations ──────────────────────────────────────────

    fun getAllOrganizations(): List<Organization> = transaction {
        Organizations.selectAll().map { it.toOrganization() }
    }

    fun getOrganization(id: String): Organization? = transaction {
        Organizations.selectAll().where { Organizations.id eq id }
            .map { it.toOrganization() }
            .singleOrNull()
    }

    fun getOrganizationBySlug(slug: String): Organization? = transaction {
        Organizations.selectAll().where { Organizations.slug eq slug }
            .map { it.toOrganization() }
            .singleOrNull()
    }

    fun organizationExists(id: String): Boolean = transaction {
        Organizations.selectAll().where { Organizations.id eq id }.count() > 0
    }

    fun slugExists(slug: String): Boolean = transaction {
        Organizations.selectAll().where { Organizations.slug eq slug }.count() > 0
    }

    fun insertOrganization(org: Organization) {
        transaction {
            Organizations.insert {
                it[id] = org.id
                it[name] = org.name
                it[slug] = org.slug
            }
        }
    }

    fun updateOrganization(org: Organization) {
        transaction {
            Organizations.update({ Organizations.id eq org.id }) {
                it[name] = org.name
                it[slug] = org.slug
            }
        }
    }

    fun deleteOrganization(id: String): Organization? {
        return transaction {
            val org = getOrganization(id) ?: return@transaction null
            // Cascade: delete deeplinks → app_environments → apps
            val appIds = Apps.selectAll().where { Apps.organizationId eq id }.map { it[Apps.id] }
            if (appIds.isNotEmpty()) {
                DeeplinkQueryParams.deleteWhere {
                    deeplinkId inList
                            Deeplinks.selectAll().where { Deeplinks.appId inList appIds }.map { it[Deeplinks.id] }
                }
                Deeplinks.deleteWhere { appId inList appIds }
                AppEnvironments.deleteWhere { appId inList appIds }
            }
            Apps.deleteWhere { organizationId eq id }
            Organizations.deleteWhere { Organizations.id eq id }
            org
        }
    }

    // ── Apps ───────────────────────────────────────────────────

    fun getApp(id: String): App? = transaction {
        Apps.selectAll().where { Apps.id eq id }
            .map { it.toApp() }
            .singleOrNull()
    }

    fun getAppBySlug(organizationId: String, slug: String): App? = transaction {
        Apps.selectAll()
            .where { (Apps.organizationId eq organizationId) and (Apps.slug eq slug) }
            .map { it.toApp() }
            .singleOrNull()
    }

    fun appExists(id: String): Boolean = transaction {
        Apps.selectAll().where { Apps.id eq id }.count() > 0
    }

    fun appSlugExistsInOrg(organizationId: String, slug: String): Boolean = transaction {
        Apps.selectAll()
            .where { (Apps.organizationId eq organizationId) and (Apps.slug eq slug) }
            .count() > 0
    }

    fun appsForOrg(organizationId: String): List<App> = transaction {
        Apps.selectAll().where { Apps.organizationId eq organizationId }
            .map { it.toApp() }
    }

    fun insertApp(app: App) {
        transaction {
            Apps.insert {
                it[id] = app.id
                it[organizationId] = app.organizationId
                it[name] = app.name
                it[slug] = app.slug
            }
            app.environments.forEach { (key, value) ->
                AppEnvironments.insert {
                    it[appId] = app.id
                    it[AppEnvironments.key] = key
                    it[AppEnvironments.value] = value
                }
            }
        }
    }

    fun updateApp(app: App) {
        transaction {
            Apps.update({ Apps.id eq app.id }) {
                it[name] = app.name
                it[slug] = app.slug
            }
            AppEnvironments.deleteWhere { appId eq app.id }
            app.environments.forEach { (key, value) ->
                AppEnvironments.insert {
                    it[appId] = app.id
                    it[AppEnvironments.key] = key
                    it[AppEnvironments.value] = value
                }
            }
        }
    }

    fun deleteApp(id: String): App? {
        return transaction {
            val app = getApp(id) ?: return@transaction null
            // Cascade: delete deeplink query params → deeplinks → environments
            val deeplinkIds = Deeplinks.selectAll().where { Deeplinks.appId eq id }.map { it[Deeplinks.id] }
            if (deeplinkIds.isNotEmpty()) {
                DeeplinkQueryParams.deleteWhere { deeplinkId inList deeplinkIds }
            }
            Deeplinks.deleteWhere { appId eq id }
            AppEnvironments.deleteWhere { appId eq id }
            Apps.deleteWhere { Apps.id eq id }
            app
        }
    }

    // ── Deeplinks ──────────────────────────────────────────────

    fun getDeeplink(id: String): Deeplink? = transaction {
        Deeplinks.selectAll().where { Deeplinks.id eq id }
            .map { it.toDeeplink() }
            .singleOrNull()
    }

    fun deeplinksForApp(appId: String): List<Deeplink> = transaction {
        Deeplinks.selectAll().where { Deeplinks.appId eq appId }
            .map { it.toDeeplink() }
    }

    fun insertDeeplink(deeplink: Deeplink) {
        transaction {
            Deeplinks.insert {
                it[id] = deeplink.id
                it[appId] = deeplink.appId
                it[name] = deeplink.name
                it[description] = deeplink.description
                it[host] = deeplink.host
                it[fragment] = deeplink.fragment
                it[path] = deeplink.path
                it[imported] = deeplink.imported
            }
            deeplink.queryParams.forEach { (key, param) ->
                DeeplinkQueryParams.insert {
                    it[deeplinkId] = deeplink.id
                    it[DeeplinkQueryParams.key] = key
                    it[DeeplinkQueryParams.type] = param.type.name.lowercase()
                    it[DeeplinkQueryParams.required] = param.required
                }
            }
        }
    }

    fun updateDeeplink(deeplink: Deeplink) {
        transaction {
            Deeplinks.update({ Deeplinks.id eq deeplink.id }) {
                it[name] = deeplink.name
                it[description] = deeplink.description
                it[host] = deeplink.host
                it[fragment] = deeplink.fragment
                it[path] = deeplink.path
                it[imported] = deeplink.imported
            }
            DeeplinkQueryParams.deleteWhere { deeplinkId eq deeplink.id }
            deeplink.queryParams.forEach { (key, param) ->
                DeeplinkQueryParams.insert {
                    it[deeplinkId] = deeplink.id
                    it[DeeplinkQueryParams.key] = key
                    it[DeeplinkQueryParams.type] = param.type.name.lowercase()
                    it[DeeplinkQueryParams.required] = param.required
                }
            }
        }
    }

    fun deleteDeeplink(id: String): Boolean = transaction {
        DeeplinkQueryParams.deleteWhere { deeplinkId eq id }
        Deeplinks.deleteWhere { Deeplinks.id eq id } > 0
    }

    fun upsertDeeplink(deeplink: Deeplink) {
        transaction {
            val exists = Deeplinks.selectAll().where { Deeplinks.id eq deeplink.id }.count() > 0
            if (exists) updateDeeplink(deeplink) else insertDeeplink(deeplink)
        }
    }

    // ── Row mappers ────────────────────────────────────────────

    private fun ResultRow.toOrganization() = Organization(
        id = this[Organizations.id],
        name = this[Organizations.name],
        slug = this[Organizations.slug],
    )

    private fun ResultRow.toApp(): App {
        val appId = this[Apps.id]
        val envs = AppEnvironments.selectAll().where { AppEnvironments.appId eq appId }
            .associate { it[AppEnvironments.key] to it[AppEnvironments.value] }
        val deeplinksCount = Deeplinks.selectAll().where { Deeplinks.appId eq appId }.count()
        return App(
            id = appId,
            organizationId = this[Apps.organizationId],
            name = this[Apps.name],
            slug = this[Apps.slug].orEmpty(),
            environments = envs,
            deeplinksCount = deeplinksCount,
        )
    }

    private fun ResultRow.toDeeplink(): Deeplink {
        val dlId = this[Deeplinks.id]
        val params = DeeplinkQueryParams.selectAll().where { DeeplinkQueryParams.deeplinkId eq dlId }
            .associate {
                it[DeeplinkQueryParams.key] to QueryParam(
                    type = QueryParamType.valueOf(it[DeeplinkQueryParams.type].replaceFirstChar { c -> c.uppercase() }),
                    required = it[DeeplinkQueryParams.required],
                )
            }
        return Deeplink(
            id = dlId,
            appId = this[Deeplinks.appId],
            name = this[Deeplinks.name],
            description = this[Deeplinks.description],
            host = this[Deeplinks.host],
            fragment = this[Deeplinks.fragment],
            queryParams = params,
            path = this[Deeplinks.path],
            imported = this[Deeplinks.imported],
        )
    }
}
