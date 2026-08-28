package com.diver.routes.members

import com.diver.auth.displayName
import com.diver.auth.email
import com.diver.auth.orgContext
import com.diver.auth.subject
import com.diver.models.CreateInvitationRequest
import com.diver.models.CreatedInvitation
import com.diver.models.Invitation
import com.diver.models.InvitationPreview
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlin.time.Duration.Companion.days

private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
private val INVITE_TTL = 7.days
private val secureRandom = SecureRandom()

private fun newToken(): String {
    val bytes = ByteArray(32).also(secureRandom::nextBytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** Tokens are stored hashed; only the invitee's link holds the raw value. */
internal fun hashToken(token: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(token.toByteArray())
        .joinToString("") { "%02x".format(it) }

fun Route.getInvitations() {
    get("/invitations") {
        val context = call.orgContext()
        if (!context.role.canManageMembers) {
            return@get call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot view invitations.",
            )
        }
        call.respond(Storage.pendingInvitations(context.orgId))
    }
}

/**
 * Creates an invitation and returns the raw token **once**. The caller (the
 * dashboard) turns it into a link; there is no mailer in this stack yet, so the
 * inviter copies it manually.
 */
fun Route.postInvitation() {
    post("/invitations") {
        val context = call.orgContext()
        if (!context.role.canManageMembers) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot invite people.",
            )
        }

        val req = call.receive<CreateInvitationRequest>()
        val email = req.email.trim().lowercase()
        if (!EMAIL_REGEX.matches(email)) {
            return@post call.respond(HttpStatusCode.BadRequest, "That email address looks invalid.")
        }
        // Same seniority rule as role changes: no inviting someone above yourself.
        if (!context.role.outranks(req.role)) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot invite a ${req.role}.",
            )
        }
        if (Storage.membersOf(context.orgId).any { it.email == email }) {
            return@post call.respond(HttpStatusCode.Conflict, "That person is already a member.")
        }

        val now = System.currentTimeMillis()
        val invitation = Invitation(
            id = UUID.randomUUID().toString(),
            organizationId = context.orgId,
            email = email,
            role = req.role,
            invitedBy = call.subject(),
            createdAt = now,
            expiresAt = now + INVITE_TTL.inWholeMilliseconds,
        )

        val token = newToken()
        Storage.createInvitation(invitation, hashToken(token))
        call.respond(HttpStatusCode.Created, CreatedInvitation(invitation, token))
    }
}

fun Route.deleteInvitation() {
    delete("/invitations/{invitationId}") {
        val context = call.orgContext()
        if (!context.role.canManageMembers) {
            return@delete call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot revoke invitations.",
            )
        }
        val removed = Storage.revokeInvitation(context.orgId, call.parameters["invitationId"]!!)
        if (!removed) return@delete call.respond(HttpStatusCode.NotFound, "Invitation not found")
        call.respond(HttpStatusCode.NoContent)
    }
}

/**
 * Invitation redemption. Deliberately **outside** the organization scope: the
 * caller is not a member yet, so `requireOrgMembership` would 404 them. The
 * token is the capability, and the caller must still be authenticated so we
 * have a subject to attach the membership to.
 */
fun Route.invitationRedemption() {
    // Preview, so the UI can say what you're joining before you commit.
    get("/invitations/{token}") {
        val (invitation, org) = Storage.liveInvitationByHash(hashToken(call.parameters["token"]!!))
            ?: return@get call.respond(HttpStatusCode.NotFound, "This invitation is invalid or has expired.")
        call.respond(
            InvitationPreview(
                organizationName = org.name,
                email = invitation.email,
                role = invitation.role,
                expiresAt = invitation.expiresAt,
            )
        )
    }

    post("/invitations/{token}/accept") {
        val (invitation, org) = Storage.liveInvitationByHash(hashToken(call.parameters["token"]!!))
            ?: return@post call.respond(HttpStatusCode.NotFound, "This invitation is invalid or has expired.")

        // Binding to the invited address stops a forwarded link from being
        // redeemed by whoever received it. Defence in depth: the token already
        // gates access, but links get pasted into group chats.
        val callerEmail = call.email()
        if (callerEmail == null || callerEmail != invitation.email) {
            return@post call.respond(
                HttpStatusCode.Forbidden,
                "This invitation was sent to ${invitation.email}. Sign in as that account to accept it.",
            )
        }

        val accepted = Storage.acceptInvitation(
            invitation = invitation,
            subject = call.subject(),
            email = callerEmail,
            displayName = call.displayName(),
        )
        if (!accepted) {
            return@post call.respond(HttpStatusCode.Conflict, "This invitation has already been used.")
        }
        call.respond(HttpStatusCode.OK, org)
    }
}
