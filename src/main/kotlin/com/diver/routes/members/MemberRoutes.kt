package com.diver.routes.members

import com.diver.auth.displayName
import com.diver.auth.email
import com.diver.auth.orgContext
import com.diver.auth.requireCapability
import com.diver.auth.subject
import com.diver.models.Role
import com.diver.models.UpdateMemberRequest
import com.diver.storage.Storage
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

/** Anyone in the organization can see who else is in it — except CI keys. */
fun Route.getMembers() {
    get("/members") {
        if (!call.requireCapability(Role::canViewMembers, "view members")) return@get
        val orgId = call.orgContext().orgId
        // Cheap way to keep the viewer's own denormalized profile current.
        Storage.refreshMemberProfile(orgId, call.subject(), call.email(), call.displayName())
        call.respond(Storage.membersOf(orgId))
    }
}

/**
 * Changes a member's role. Owners may act on anyone; admins only on people
 * strictly junior to them, and only to junior roles — otherwise an admin could
 * promote themselves, which makes the distinction meaningless.
 */
fun Route.putMember() {
    put("/members/{subject}") {
        val context = call.orgContext()
        val targetSubject = call.parameters["subject"]!!

        if (!context.role.canManageMembers) {
            return@put call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot manage members.",
            )
        }

        val target = Storage.memberOf(context.orgId, targetSubject)
            ?: return@put call.respond(HttpStatusCode.NotFound, "Member not found")

        val req = call.receive<UpdateMemberRequest>()

        if (!context.role.outranks(target.role) || !context.role.outranks(req.role)) {
            return@put call.respond(
                HttpStatusCode.Forbidden,
                "Your role (${context.role}) cannot assign ${req.role} or modify a ${target.role}.",
            )
        }

        val ok = Storage.updateMemberRole(context.orgId, targetSubject, req.role)
        if (!ok) {
            return@put call.respond(
                HttpStatusCode.Conflict,
                "This is the organization's last owner; promote another owner first.",
            )
        }
        call.respond(HttpStatusCode.OK, Storage.memberOf(context.orgId, targetSubject)!!)
    }
}

/**
 * Removes a member. Doubles as "leave organization" — removing yourself is
 * always allowed, subject to the same last-owner rule.
 */
fun Route.deleteMember() {
    delete("/members/{subject}") {
        val context = call.orgContext()
        val targetSubject = call.parameters["subject"]!!
        val isSelf = targetSubject == call.subject()

        val target = Storage.memberOf(context.orgId, targetSubject)
            ?: return@delete call.respond(HttpStatusCode.NotFound, "Member not found")

        if (!isSelf) {
            if (!context.role.canManageMembers) {
                return@delete call.respond(
                    HttpStatusCode.Forbidden,
                    "Your role (${context.role}) cannot remove members.",
                )
            }
            if (!context.role.outranks(target.role)) {
                return@delete call.respond(
                    HttpStatusCode.Forbidden,
                    "Your role (${context.role}) cannot remove a ${target.role}.",
                )
            }
        }

        val ok = Storage.removeMember(context.orgId, targetSubject)
        if (!ok) {
            return@delete call.respond(
                HttpStatusCode.Conflict,
                if (isSelf) "You are the last owner; transfer ownership before leaving."
                else "This is the organization's last owner; promote another owner first.",
            )
        }
        call.respond(HttpStatusCode.NoContent)
    }
}
