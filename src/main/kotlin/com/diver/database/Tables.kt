package com.diver.database

import org.jetbrains.exposed.sql.Table

object Organizations : Table("organizations") {
    val id = varchar("id", 36)
    val name = varchar("name", 255)
    val slug = varchar("slug", 255).uniqueIndex()

    override val primaryKey = PrimaryKey(id)
}

object Apps : Table("apps") {
    val id = varchar("id", 36)
    val organizationId = varchar("organization_id", 36).references(Organizations.id)
    val name = varchar("name", 255)
    val slug = varchar("slug", 255).nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex("apps_org_slug_uq", organizationId, slug)
    }
}

object AppEnvironments : Table("app_environments") {
    val appId = varchar("app_id", 36).references(Apps.id)
    val key = varchar("key", 255)
    val value = varchar("value", 1024)

    override val primaryKey = PrimaryKey(appId, key)
}

object Deeplinks : Table("deeplinks") {
    val id = varchar("id", 36)
    val appId = varchar("app_id", 36).references(Apps.id)
    val name = varchar("name", 255).default("")
    val description = varchar("description", 1024).default("")
    val host = varchar("host", 1024)
    val path = varchar("path", 1024).default("")
    val fragment = varchar("fragment", 1024).default("")
    val imported = bool("imported").default(false)

    override val primaryKey = PrimaryKey(id)
}

object DeeplinkQueryParams : Table("deeplink_query_params") {
    val deeplinkId = varchar("deeplink_id", 36).references(Deeplinks.id)
    val key = varchar("key", 255)
    val type = varchar("type", 32) // "string", "boolean", "list"
    val required = bool("required").default(false)

    override val primaryKey = PrimaryKey(deeplinkId, key)
}
