package com.diver.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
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

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class QueryParam(
    val type: QueryParamType,
    // Whether the caller must supply this parameter for the deeplink to resolve.
    // @EncodeDefault forces this into the JSON even when false; without it the
    // global encodeDefaults=false setting would omit the field at its default.
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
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