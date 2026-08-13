package com.diver.database

import org.jetbrains.exposed.sql.Table

object Organizations : Table("organizations") {
    val id = varchar("id", 36)
    val name = varchar("name", 255)
    val slug = varchar("slug", 255).uniqueIndex()

    override val primaryKey = PrimaryKey(id)
}

/**
 * Who may see and act within an organization.
 *
 * [subject] is an OIDC subject; there is deliberately no foreign key, because
 * users live in diver_auth's database. Apps and deeplinks carry no membership
 * of their own — they inherit scope by joining up through
 * `apps.organization_id`, which keeps the organization the single authorization
 * boundary.
 */
object OrganizationMembers : Table("organization_members") {
    val organizationId = varchar("organization_id", 36).references(Organizations.id)
    val subject = varchar("subject", 128)
    val role = varchar("role", 32)

    // Denormalized from the token so the members list doesn't need a
    // cross-service profile lookup. See the note on the Membership model.
    val email = varchar("email", 320).nullable()
    val displayName = varchar("display_name", 255).nullable()

    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(organizationId, subject)

    init {
        // Drives "list the organizations I belong to", the hottest query here.
        index(false, subject)
    }
}

/**
 * Pending invitations, keyed by email because the invitee usually has no
 * account yet — and therefore no subject to make a membership from.
 * Redemption converts one of these into an [OrganizationMembers] row.
 */
object OrganizationInvitations : Table("organization_invitations") {
    val id = varchar("id", 36)
    val organizationId = varchar("organization_id", 36).references(Organizations.id)
    val email = varchar("email", 320)
    val role = varchar("role", 32)
    val invitedBy = varchar("invited_by", 128)

    /**
     * SHA-256 of the link secret. The raw token exists only in the invite URL —
     * a database dump must not hand out live credentials to join organizations.
     */
    val tokenHash = varchar("token_hash", 64).uniqueIndex()

    val createdAt = long("created_at")
    val expiresAt = long("expires_at")
    val acceptedAt = long("accepted_at").nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        index(false, organizationId)
    }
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

/**
 * A named environment of an app. [key] is its name and [value] its custom URL
 * scheme — both predate https deeplinks, hence the generic column names.
 *
 * The platform identity columns are nullable because an environment only needs
 * them to generate verification files; a scheme-only environment never will.
 */
object AppEnvironments : Table("app_environments") {
    val appId = varchar("app_id", 36).references(Apps.id)
    val key = varchar("key", 255)
    val value = varchar("value", 1024)

    /** Bare host for https App Links / Universal Links. */
    val linkDomain = varchar("link_domain", 253).nullable()

    val androidPackageName = varchar("android_package_name", 255).nullable()
    val iosTeamId = varchar("ios_team_id", 32).nullable()
    val iosBundleId = varchar("ios_bundle_id", 255).nullable()

    /** Preserves the order the environments were authored in. */
    val position = integer("position").default(0)

    override val primaryKey = PrimaryKey(appId, key)
}

/**
 * Signing certificate digests for an environment's Android build.
 *
 * Its own table because one build is commonly reachable under several
 * certificates (debug key, upload key, Play App Signing key), and assetlinks.json
 * has to list every one of them.
 *
 * There is no foreign key to [AppEnvironments]: Exposed can't express one
 * against a composite key, so rows are cascaded by hand alongside the
 * environments they belong to.
 */
object AppEnvironmentCertFingerprints : Table("app_environment_cert_fingerprints") {
    val appId = varchar("app_id", 36).references(Apps.id)
    val environmentKey = varchar("environment_key", 255)
    val fingerprint = varchar("fingerprint", 95)

    override val primaryKey = PrimaryKey(appId, environmentKey, fingerprint)
}

/**
 * Machine credentials for CI. Scoped to one organization, optionally narrowed
 * to a single app.
 *
 * Only the SHA-256 of the key is stored; the raw value is shown once at
 * creation. A key authenticates as `IMPORTER` and flows through the same
 * membership check as a person — one authorization path, two ways to prove who
 * you are.
 */
object ApiKeys : Table("api_keys") {
    val id = varchar("id", 36)
    val organizationId = varchar("organization_id", 36).references(Organizations.id)

    /** When set, the key may only touch this app. */
    val appId = varchar("app_id", 36).references(Apps.id).nullable()

    val name = varchar("name", 120)
    val keyHash = varchar("key_hash", 64).uniqueIndex()
    val createdBy = varchar("created_by", 128)
    val createdAt = long("created_at")
    val lastUsedAt = long("last_used_at").nullable()
    val revokedAt = long("revoked_at").nullable()

    override val primaryKey = PrimaryKey(id)

    init {
        index(false, organizationId)
    }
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
