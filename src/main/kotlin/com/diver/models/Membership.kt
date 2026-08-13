package com.diver.models

import kotlinx.serialization.Serializable

/**
 * What a subject may do within one organization.
 *
 * Kept deliberately small — the capability accessors below are the only place
 * policy lives, so a route never compares role names itself.
 */
@Serializable
enum class Role {
    OWNER,
    ADMIN,
    MEMBER,

    /** Machine callers (CI service accounts). Read + import, nothing else. */
    IMPORTER;

    /** Create/update/delete apps and deeplinks. */
    val canWrite: Boolean
        get() = this == OWNER || this == ADMIN || this == MEMBER

    /** Push routes through the import endpoint. */
    val canImport: Boolean
        get() = canWrite || this == IMPORTER

    /** Rename or delete the organization itself. */
    val canManageOrg: Boolean
        get() = this == OWNER

    /** Invite, remove, and re-role other people — subject to [outranks]. */
    val canManageMembers: Boolean
        get() = this == OWNER || this == ADMIN

    /**
     * See the roster. Excluded for IMPORTER because that role is how CI keys
     * authenticate, and a build credential has no business reading colleagues'
     * email addresses.
     */
    val canViewMembers: Boolean
        get() = this != IMPORTER

    /** Seniority, used to stop admins escalating themselves or touching owners. */
    val rank: Int
        get() = when (this) {
            OWNER -> 3
            ADMIN -> 2
            MEMBER -> 1
            IMPORTER -> 0
        }

    /**
     * Whether this role may act on [other]. Owners may act on anyone (including
     * other owners); everyone else must be strictly senior, so an admin can
     * neither demote an owner nor promote anyone to admin.
     */
    fun outranks(other: Role): Boolean = this == OWNER || rank > other.rank

    companion object {
        fun parse(raw: String): Role =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEMBER
    }
}

/**
 * A subject's membership in one organization.
 *
 * [email] and [displayName] are denormalized copies captured from the caller's
 * token when the membership is created, refreshed for the viewer whenever they
 * load the members list. Profiles really live in diver_auth — but the invite
 * flow already puts emails in this database by necessity, so a synchronous
 * cross-service call on every members page render would buy little. They may
 * lag if someone renames themselves in diver_auth.
 */
@Serializable
data class Membership(
    val organizationId: String,
    /** OIDC subject. Users live in diver_auth, so this is an opaque id here. */
    val subject: String,
    val role: Role,
    val email: String? = null,
    val displayName: String? = null,
    val createdAt: Long = 0,
)

/** A pending invitation. The raw token is never returned after creation. */
@Serializable
data class Invitation(
    val id: String,
    val organizationId: String,
    val email: String,
    val role: Role,
    val invitedBy: String,
    val createdAt: Long,
    val expiresAt: Long,
)

@Serializable
data class CreateInvitationRequest(
    val email: String,
    val role: Role = Role.MEMBER,
)

/**
 * Returned once, at creation. [token] is the only time the raw value exists
 * outside the invitee's link — the database stores just its hash.
 */
@Serializable
data class CreatedInvitation(
    val invitation: Invitation,
    val token: String,
)

/** What an invitee sees before accepting, so they know what they're joining. */
@Serializable
data class InvitationPreview(
    val organizationName: String,
    val email: String,
    val role: Role,
    val expiresAt: Long,
)

@Serializable
data class UpdateMemberRequest(val role: Role)
