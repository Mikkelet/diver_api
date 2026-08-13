package com.diver.models

import kotlinx.serialization.Serializable

/** A CI credential. The secret itself is never returned after creation. */
@Serializable
data class ApiKey(
    val id: String,
    val organizationId: String,
    /** When set, the key may only touch this one app. */
    val appId: String? = null,
    val name: String,
    val createdBy: String,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
)

@Serializable
data class CreateApiKeyRequest(
    val name: String,
    val appId: String? = null,
)

/** Returned once, at creation — [key] is never recoverable afterwards. */
@Serializable
data class CreatedApiKey(
    val apiKey: ApiKey,
    val key: String,
)
