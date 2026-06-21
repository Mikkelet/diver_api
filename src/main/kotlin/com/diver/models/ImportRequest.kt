package com.diver.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ImportRequest(
    @SerialName("org_id") val orgId: String,
    @SerialName("app_id") val appId: String,
    val routes: List<ImportRoute>,
)

@Serializable
data class ImportRoute(
    val host: String,
    val path: String = "",
    val name: String = "",
    val description: String = "",
    val query: List<ImportQueryParam> = emptyList(),
)

@Serializable
data class ImportQueryParam(
    val name: String,
    val type: QueryParamType,
    val required: Boolean = false,
)
