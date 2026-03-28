package com.diver.models

import kotlinx.serialization.Serializable

@Serializable
data class Organization(
    val id: String,
    val name: String,
    val slug: String,
)

@Serializable
data class CreateOrganizationRequest(
    val name: String,
    val slug: String,
)
