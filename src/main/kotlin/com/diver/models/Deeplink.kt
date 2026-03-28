package com.diver.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Deeplink(
    val id: String,
    val appId: String,
    val description: String,
    // URI params
    val queryParams: Map<String, QueryParamType>,
    val host: String,
    val fragment: String,
) {}

@Serializable
data class CreateDeeplinkRequest(
    val name: String,
    val url: String,
    val description: String? = null,
)

@Serializable()
enum class QueryParamType {
    @SerialName("string")
    String(),

    @SerialName("boolean")
    Boolean(),

    @SerialName("list")
    List();

    companion object {
    }
}