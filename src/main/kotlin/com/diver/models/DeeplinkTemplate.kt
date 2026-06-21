package com.diver.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Deeplink(
    val id: String = "",
    val appId: String = "",
    val name: String,
    val description: String = "",
    // URI params, keyed by parameter name.
    val queryParams: Map<String, QueryParam>,
    val host: String,
    val path: String = "",
    val fragment: String = "",
    val imported: Boolean = false,
) {}

@Serializable
data class QueryParam(
    val type: QueryParamType,
    // Whether the caller must supply this parameter for the deeplink to resolve.
    val required: Boolean = false,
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