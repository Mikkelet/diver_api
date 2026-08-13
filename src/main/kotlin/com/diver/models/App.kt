package com.diver.models

import kotlinx.serialization.Serializable

@Serializable
data class App(
    val id: String,
    val organizationId: String,
    val name: String,
    val slug: String,
    // Ordered: the dashboard shows environments as tabs, and a set that
    // reshuffles between page loads is disorienting.
    val environments: List<Environment>,
    val deeplinksCount: Long = 0
)

@Serializable
data class CreateAppRequest(
    val name: String,
    val environments: List<Environment>
)
