package com.diver.models

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertTrue

class QueryParamSerializationTest {

    // Mirror the production config: encodeDefaults is left at its default (false).
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    @Test
    fun `required is serialized even when false`() {
        val out = json.encodeToString(QueryParam(type = QueryParamType.String, required = false))
        assertTrue(out.contains("\"required\""), "required missing from: $out")
    }

    @Test
    fun `required is serialized inside a deeplink`() {
        val deeplink = Deeplink(
            name = "Search",
            host = "search",
            queryParams = mapOf("term" to QueryParam(QueryParamType.String, required = true)),
        )
        val out = json.encodeToString(deeplink)
        assertTrue(out.contains("\"required\": true"), "required:true missing from: $out")
    }
}
