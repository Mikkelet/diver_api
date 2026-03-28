package com.diver.models

import kotlinx.serialization.Serializable

@Serializable
data class App(
    val id: String,
    val organizationId: String,
    val name: String,
    val environments: Map<String, String>
)

@Serializable
data class CreateAppRequest(
    val name: String,
    val environments: Map<String, String>
)
