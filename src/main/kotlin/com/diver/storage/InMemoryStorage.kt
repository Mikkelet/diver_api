package com.diver.storage

import com.diver.auth.ApiKeyPrincipal
import com.diver.auth.OrgContext
import com.diver.database.*
import com.diver.models.AndroidIdentity
import com.diver.models.ApiKey
import com.diver.models.App
import com.diver.models.Deeplink
import com.diver.models.Environment
import com.diver.models.IosIdentity
import com.diver.models.Invitation
import com.diver.models.Membership
import com.diver.models.Organization
import com.diver.models.QueryParam
import com.diver.models.QueryParamType
import com.diver.models.Role
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.SqlExpressionBuilder.greater
import org.jetbrains.exposed.sql.SqlExpressionBuilder.inList
import org.jetbrains.exposed.sql.SqlExpressionBuilder.isNull
import org.jetbrains.exposed.sql.transactions.transaction

object Storage {

    // ── Membership ─────────────────────────────────────────────

    /**
     * Every organization the subject can see. This replaces the old
     * "list all organizations" query — the join *is* the authorization.
     */
    fun organizationsForSubject(subject: String): List<Organization> = transaction {
        (Organizations innerJoin OrganizationMembers)
            .selectAll()
            .where { OrganizationMembers.subject eq subject }
            .map { it.toOrganization() }
    }

    /** Resolves org + the subject's membership, or null if they aren't a member. */
    fun orgContextById(orgId: String, subject: String): OrgContext? = transaction {
        (Organizations innerJoin OrganizationMembers)
            .selectAll()
            .where { (Organizations.id eq orgId) and (OrganizationMembers.subject eq subject) }
            .map { it.toOrgContext() }
            .singleOrNull()
    }

    /** Slug variant, for the `by-slug` lookups the dashboard navigates with. */
    fun orgContextBySlug(slug: String, subject: String): OrgContext? = transaction {
        (Organizations innerJoin OrganizationMembers)
            .selectAll()
            .where { (Organizations.slug eq slug) and (OrganizationMembers.subject eq subject) }
            .map { it.toOrgContext() }
            .singleOrNull()
    }

    fun membersOf(organizationId: String): List<Membership> = transaction {
        OrganizationMembers.selectAll()
            .where { OrganizationMembers.organizationId eq organizationId }
            .map { it.toMembership() }
    }

    fun memberOf(organizationId: String, subject: String): Membership? = transaction {
        OrganizationMembers.selectAll()
            .where {
                (OrganizationMembers.organizationId eq organizationId) and
                        (OrganizationMembers.subject eq subject)
            }
            .map { it.toMembership() }
            .singleOrNull()
    }

    /** Keeps the viewer's own denormalized profile fresh when they open the list. */
    fun refreshMemberProfile(
        organizationId: String,
        subject: String,
        email: String?,
        displayName: String?,
    ) {
        transaction {
            OrganizationMembers.update({
                (OrganizationMembers.organizationId eq organizationId) and
                        (OrganizationMembers.subject eq subject)
            }) {
                it[OrganizationMembers.email] = email
                it[OrganizationMembers.displayName] = displayName
            }
        }
    }

    /**
     * Changes a member's role, refusing if it would remove the last owner.
     *
     * The count and the write share one transaction on purpose: a read-then-write
     * lets two concurrent demotions each see two owners and leave zero, which
     * orphans the organization beyond recovery.
     */
    fun updateMemberRole(organizationId: String, subject: String, role: Role): Boolean = transaction {
        if (wouldStrandOrganization(organizationId, subject, newRole = role)) return@transaction false
        OrganizationMembers.update({
            (OrganizationMembers.organizationId eq organizationId) and
                    (OrganizationMembers.subject eq subject)
        }) { it[OrganizationMembers.role] = role.name } > 0
    }

    /** Removes a member, refusing if they are the last owner. */
    fun removeMember(organizationId: String, subject: String): Boolean = transaction {
        if (wouldStrandOrganization(organizationId, subject, newRole = null)) return@transaction false
        OrganizationMembers.deleteWhere {
            (OrganizationMembers.organizationId eq organizationId) and
                    (OrganizationMembers.subject eq subject)
        } > 0
    }

    /** True when the change would leave the organization with no owner at all. */
    private fun wouldStrandOrganization(
        organizationId: String,
        subject: String,
        newRole: Role?,
    ): Boolean {
        val target = OrganizationMembers.selectAll()
            .where {
                (OrganizationMembers.organizationId eq organizationId) and
                        (OrganizationMembers.subject eq subject)
            }
            .map { Role.parse(it[OrganizationMembers.role]) }
            .singleOrNull() ?: return false

        if (target != Role.OWNER) return false
        if (newRole == Role.OWNER) return false

        val owners = OrganizationMembers.selectAll()
            .where {
                (OrganizationMembers.organizationId eq organizationId) and
                        (OrganizationMembers.role eq Role.OWNER.name)
            }
            .count()
        return owners <= 1
    }

    // ── API keys ───────────────────────────────────────────────

    /** Resolves a presented key, ignoring revoked ones. */
    fun liveApiKeyByHash(keyHash: String): ApiKey? = transaction {
        ApiKeys.selectAll()
            .where { (ApiKeys.keyHash eq keyHash) and ApiKeys.revokedAt.isNull() }
            .map { it.toApiKey() }
            .singleOrNull()
    }

    fun touchApiKey(id: String) {
        transaction {
            ApiKeys.update({ ApiKeys.id eq id }) { it[lastUsedAt] = System.currentTimeMillis() }
        }
    }

    /**
     * Builds the scope for a CI key.
     *
     * A key already names its organization, so there is no membership lookup —
     * but it must match the organization the route addresses, otherwise a key
     * for org A could act on org B. Mismatches return null, which the caller
     * turns into a 404 exactly as it does for a non-member.
     */
    fun orgContextForApiKey(
        principal: ApiKeyPrincipal,
        orgId: String?,
        orgSlug: String?,
    ): OrgContext? = transaction {
        val org = when {
            orgId != null -> Organizations.selectAll().where { Organizations.id eq orgId }
            orgSlug != null -> Organizations.selectAll().where { Organizations.slug eq orgSlug }
            else -> return@transaction null
        }.map { it.toOrganization() }.singleOrNull() ?: return@transaction null

        if (org.id != principal.organizationId) return@transaction null

        OrgContext(
            organization = org,
            membership = Membership(
                organizationId = org.id,
                subject = "apikey:${principal.keyId}",
                role = Role.IMPORTER,
            ),
            restrictedToAppId = principal.appId,
        )
    }

    fun apiKeysFor(organizationId: String): List<ApiKey> = transaction {
        ApiKeys.selectAll()
            .where { (ApiKeys.organizationId eq organizationId) and ApiKeys.revokedAt.isNull() }
            .map { it.toApiKey() }
    }

    fun createApiKey(apiKey: ApiKey, keyHash: String) {
        transaction {
            ApiKeys.insert {
                it[id] = apiKey.id
                it[organizationId] = apiKey.organizationId
                it[appId] = apiKey.appId
                it[name] = apiKey.name
                it[ApiKeys.keyHash] = keyHash
                it[createdBy] = apiKey.createdBy
                it[createdAt] = apiKey.createdAt
            }
        }
    }

    /** Soft-revoke, so `last_used_at` survives for an audit trail. */
    fun revokeApiKey(organizationId: String, id: String): Boolean = transaction {
        ApiKeys.update({
            (ApiKeys.id eq id) and
                    (ApiKeys.organizationId eq organizationId) and
                    ApiKeys.revokedAt.isNull()
        }) { it[revokedAt] = System.currentTimeMillis() } > 0
    }

    // ── Organizations ──────────────────────────────────────────

    fun slugExists(slug: String): Boolean = transaction {
        Organizations.selectAll().where { Organizations.slug eq slug }.count() > 0
    }

    /**
     * Creates the organization and its first owner atomically.
     *
     * These must not be two transactions: a failure between them leaves an
     * organization nobody is a member of, which — by the rules above — nobody
     * can see, manage, or delete.
     */
    fun insertOrganizationWithOwner(
        org: Organization,
        ownerSubject: String,
        ownerEmail: String?,
        ownerDisplayName: String?,
    ) {
        transaction {
            Organizations.insert {
                it[id] = org.id
                it[name] = org.name
                it[slug] = org.slug
            }
            OrganizationMembers.insert {
                it[organizationId] = org.id
                it[subject] = ownerSubject
                it[role] = Role.OWNER.name
                it[email] = ownerEmail
                it[displayName] = ownerDisplayName
                it[createdAt] = System.currentTimeMillis()
            }
        }
    }

    // ── Invitations ────────────────────────────────────────────

    fun pendingInvitations(organizationId: String): List<Invitation> = transaction {
        OrganizationInvitations.selectAll()
            .where {
                (OrganizationInvitations.organizationId eq organizationId) and
                        OrganizationInvitations.acceptedAt.isNull()
            }
            .map { it.toInvitation() }
    }

    /**
     * Creates an invitation, replacing any outstanding one for the same email so
     * re-inviting refreshes the link instead of leaving two live tokens.
     */
    fun createInvitation(invitation: Invitation, tokenHash: String) {
        transaction {
            OrganizationInvitations.deleteWhere {
                (OrganizationInvitations.organizationId eq invitation.organizationId) and
                        (OrganizationInvitations.email eq invitation.email) and
                        OrganizationInvitations.acceptedAt.isNull()
            }
            OrganizationInvitations.insert {
                it[id] = invitation.id
                it[organizationId] = invitation.organizationId
                it[email] = invitation.email
                it[role] = invitation.role.name
                it[invitedBy] = invitation.invitedBy
                it[OrganizationInvitations.tokenHash] = tokenHash
                it[createdAt] = invitation.createdAt
                it[expiresAt] = invitation.expiresAt
            }
        }
    }

    fun revokeInvitation(organizationId: String, invitationId: String): Boolean = transaction {
        OrganizationInvitations.deleteWhere {
            (OrganizationInvitations.id eq invitationId) and
                    (OrganizationInvitations.organizationId eq organizationId)
        } > 0
    }

    /** Looks up a live (unaccepted, unexpired) invitation by token hash. */
    fun liveInvitationByHash(tokenHash: String): Pair<Invitation, Organization>? = transaction {
        (OrganizationInvitations innerJoin Organizations)
            .selectAll()
            .where {
                (OrganizationInvitations.tokenHash eq tokenHash) and
                        OrganizationInvitations.acceptedAt.isNull() and
                        (OrganizationInvitations.expiresAt greater System.currentTimeMillis())
            }
            .map { it.toInvitation() to it.toOrganization() }
            .singleOrNull()
    }

    /**
     * Redeems an invitation into a membership, atomically.
     *
     * Two transactions here would let a double-clicked accept create the
     * membership twice or mark the invite used without granting access.
     * Returns false if the invitation was consumed in the meantime.
     */
    fun acceptInvitation(
        invitation: Invitation,
        subject: String,
        email: String?,
        displayName: String?,
    ): Boolean = transaction {
        val claimed = OrganizationInvitations.update({
            (OrganizationInvitations.id eq invitation.id) and
                    OrganizationInvitations.acceptedAt.isNull()
        }) { it[acceptedAt] = System.currentTimeMillis() }

        if (claimed == 0) return@transaction false

        val already = OrganizationMembers.selectAll()
            .where {
                (OrganizationMembers.organizationId eq invitation.organizationId) and
                        (OrganizationMembers.subject eq subject)
            }
            .empty().not()

        if (already) {
            // Already a member — accepting is a no-op rather than a downgrade.
            return@transaction true
        }

        OrganizationMembers.insert {
            it[organizationId] = invitation.organizationId
            it[OrganizationMembers.subject] = subject
            it[role] = invitation.role.name
            it[OrganizationMembers.email] = email
            it[OrganizationMembers.displayName] = displayName
            it[createdAt] = System.currentTimeMillis()
        }
        true
    }

    fun updateOrganization(org: Organization) {
        transaction {
            Organizations.update({ Organizations.id eq org.id }) {
                it[name] = org.name
                it[slug] = org.slug
            }
        }
    }

    fun deleteOrganization(id: String): Boolean {
        return transaction {
            // Cascade: delete deeplinks → app_environments → apps
            val appIds = Apps.selectAll().where { Apps.organizationId eq id }.map { it[Apps.id] }
            if (appIds.isNotEmpty()) {
                DeeplinkQueryParams.deleteWhere {
                    deeplinkId inList
                            Deeplinks.selectAll().where { Deeplinks.appId inList appIds }.map { it[Deeplinks.id] }
                }
                Deeplinks.deleteWhere { appId inList appIds }
                AppEnvironmentCertFingerprints.deleteWhere { appId inList appIds }
                AppEnvironments.deleteWhere { appId inList appIds }
            }
            Apps.deleteWhere { organizationId eq id }
            OrganizationMembers.deleteWhere { organizationId eq id }
            Organizations.deleteWhere { Organizations.id eq id } > 0
        }
    }

    // ── Apps ───────────────────────────────────────────────────
    //
    // Every lookup takes the organization id. That's not defensive repetition:
    // it makes "fetch an app without knowing whose it is" unrepresentable, so a
    // future route physically cannot read across the tenant boundary.

    fun getAppInOrg(appId: String, organizationId: String): App? = transaction {
        Apps.selectAll()
            .where { (Apps.id eq appId) and (Apps.organizationId eq organizationId) }
            .map { it.toApp() }
            .singleOrNull()
    }

    fun getAppBySlug(organizationId: String, slug: String): App? = transaction {
        Apps.selectAll()
            .where { (Apps.organizationId eq organizationId) and (Apps.slug eq slug) }
            .map { it.toApp() }
            .singleOrNull()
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
            writeEnvironments(app.id, app.environments)
        }
    }

    fun updateApp(app: App) {
        transaction {
            Apps.update({ Apps.id eq app.id }) {
                it[name] = app.name
                it[slug] = app.slug
            }
            AppEnvironmentCertFingerprints.deleteWhere { appId eq app.id }
            AppEnvironments.deleteWhere { appId eq app.id }
            writeEnvironments(app.id, app.environments)
        }
    }

    /** Replaces an app's environments wholesale. Call inside a transaction. */
    private fun writeEnvironments(app: String, environments: List<Environment>) {
        environments.forEachIndexed { index, env ->
            AppEnvironments.insert {
                it[appId] = app
                it[key] = env.name
                it[value] = env.scheme
                it[linkDomain] = env.linkDomain
                it[androidPackageName] = env.android?.packageName
                it[iosTeamId] = env.ios?.teamId
                it[iosBundleId] = env.ios?.bundleId
                it[position] = index
            }
            env.android?.sha256CertFingerprints?.forEach { digest ->
                AppEnvironmentCertFingerprints.insert {
                    it[appId] = app
                    it[environmentKey] = env.name
                    it[fingerprint] = digest
                }
            }
        }
    }

    fun deleteApp(id: String): Boolean {
        return transaction {
            // Cascade: delete deeplink query params → deeplinks → environments
            val deeplinkIds = Deeplinks.selectAll().where { Deeplinks.appId eq id }.map { it[Deeplinks.id] }
            if (deeplinkIds.isNotEmpty()) {
                DeeplinkQueryParams.deleteWhere { deeplinkId inList deeplinkIds }
            }
            Deeplinks.deleteWhere { appId eq id }
            AppEnvironmentCertFingerprints.deleteWhere { appId eq id }
            AppEnvironments.deleteWhere { appId eq id }
            Apps.deleteWhere { Apps.id eq id } > 0
        }
    }

    // ── Deeplinks ──────────────────────────────────────────────
    //
    // Joined up to Apps so the organization is checked in SQL. The previous
    // routes only compared `deeplink.appId` and never verified that the app
    // belonged to the organization in the path — the org segment was decorative.

    fun getDeeplinkInOrg(deeplinkId: String, appId: String, organizationId: String): Deeplink? =
        transaction {
            (Deeplinks innerJoin Apps)
                .selectAll()
                .where {
                    (Deeplinks.id eq deeplinkId) and
                            (Deeplinks.appId eq appId) and
                            (Apps.organizationId eq organizationId)
                }
                .map { it.toDeeplink() }
                .singleOrNull()
        }

    fun deeplinksForAppInOrg(appId: String, organizationId: String): List<Deeplink> = transaction {
        (Deeplinks innerJoin Apps)
            .selectAll()
            .where { (Deeplinks.appId eq appId) and (Apps.organizationId eq organizationId) }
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

    /**
     * Replaces the app's imported deeplinks with [deeplinks]: an import is a
     * snapshot of the app's routes, so a route deleted upstream has to vanish
     * here too instead of lingering from the previous run.
     *
     * Hand-made deeplinks (`imported = false`) are left alone, and the whole
     * swap is one transaction so a failed import can't leave the app empty.
     */
    fun replaceImportedDeeplinks(appId: String, deeplinks: List<Deeplink>): List<Deeplink> =
        transaction {
            val stale = Deeplinks.selectAll()
                .where { (Deeplinks.appId eq appId) and (Deeplinks.imported eq true) }
                .map { it[Deeplinks.id] }
            if (stale.isNotEmpty()) {
                DeeplinkQueryParams.deleteWhere { deeplinkId inList stale }
                Deeplinks.deleteWhere { Deeplinks.id inList stale }
            }
            deeplinks.forEach { upsertDeeplink(it) }
            deeplinks
        }

    // ── Row mappers ────────────────────────────────────────────

    private fun ResultRow.toOrganization() = Organization(
        id = this[Organizations.id],
        name = this[Organizations.name],
        slug = this[Organizations.slug],
    )

    private fun ResultRow.toMembership() = Membership(
        organizationId = this[OrganizationMembers.organizationId],
        subject = this[OrganizationMembers.subject],
        role = Role.parse(this[OrganizationMembers.role]),
        email = this[OrganizationMembers.email],
        displayName = this[OrganizationMembers.displayName],
        createdAt = this[OrganizationMembers.createdAt],
    )

    private fun ResultRow.toApiKey() = ApiKey(
        id = this[ApiKeys.id],
        organizationId = this[ApiKeys.organizationId],
        appId = this[ApiKeys.appId],
        name = this[ApiKeys.name],
        createdBy = this[ApiKeys.createdBy],
        createdAt = this[ApiKeys.createdAt],
        lastUsedAt = this[ApiKeys.lastUsedAt],
    )

    private fun ResultRow.toInvitation() = Invitation(
        id = this[OrganizationInvitations.id],
        organizationId = this[OrganizationInvitations.organizationId],
        email = this[OrganizationInvitations.email],
        role = Role.parse(this[OrganizationInvitations.role]),
        invitedBy = this[OrganizationInvitations.invitedBy],
        createdAt = this[OrganizationInvitations.createdAt],
        expiresAt = this[OrganizationInvitations.expiresAt],
    )

    private fun ResultRow.toOrgContext() = OrgContext(
        organization = toOrganization(),
        membership = toMembership(),
    )

    private fun ResultRow.toApp(): App {
        val appId = this[Apps.id]
        val fingerprints = AppEnvironmentCertFingerprints
            .selectAll()
            .where { AppEnvironmentCertFingerprints.appId eq appId }
            .orderBy(AppEnvironmentCertFingerprints.fingerprint)
            .groupBy({ it[AppEnvironmentCertFingerprints.environmentKey] }) {
                it[AppEnvironmentCertFingerprints.fingerprint]
            }
        val envs = AppEnvironments.selectAll()
            .where { AppEnvironments.appId eq appId }
            .orderBy(AppEnvironments.position, SortOrder.ASC)
            .map { row -> row.toEnvironment(fingerprints) }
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

    private fun ResultRow.toEnvironment(fingerprintsByEnv: Map<String, List<String>>): Environment {
        val key = this[AppEnvironments.key]
        val packageName = this[AppEnvironments.androidPackageName]
        val teamId = this[AppEnvironments.iosTeamId]
        val bundleId = this[AppEnvironments.iosBundleId]
        return Environment(
            name = key,
            scheme = this[AppEnvironments.value],
            linkDomain = this[AppEnvironments.linkDomain],
            android = packageName?.let {
                AndroidIdentity(
                    packageName = it,
                    sha256CertFingerprints = fingerprintsByEnv[key].orEmpty(),
                )
            },
            // Both halves are needed to form an app ID, so a half-filled row
            // yields no identity rather than an unusable one.
            ios = if (teamId != null && bundleId != null) IosIdentity(teamId, bundleId) else null,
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
