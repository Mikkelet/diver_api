package com.diver.models

import kotlinx.serialization.Serializable

@Serializable
data class App(
    val id: String,
    val organizationId: String,
    val name: String,
    val slug: String,
    val environments: Map<String, String>,
    val deeplinksCount: Long = 0
)

@Serializable
data class CreateAppRequest(
    val name: String,
    val environments: Map<String, String>
)
