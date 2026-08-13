package com.diver.linkfiles

import com.diver.models.Deeplink
import com.diver.models.Environment
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One verification file, rendered exactly as it must be served.
 *
 * [content] is a string rather than structured JSON on purpose: it is what the
 * dashboard copies and what the user uploads, so whitespace and key order are
 * part of the artifact, not a rendering detail decided later by a UI.
 */
@Serializable
data class LinkFile(
    val platform: String,
    val filename: String,
    /** Where the platform fetches it from, relative to the link domain. */
    val path: String,
    /** Absolute URL, or null when the environment has no link domain yet. */
    val url: String?,
    val contentType: String,
    val content: String,
)

/** Everything the dashboard needs to show an environment's https link setup. */
@Serializable
data class LinkFileBundle(
    val environment: String,
    val linkDomain: String?,
    val files: List<LinkFile>,
    /** Reasons a file is missing or would fail verification as configured. */
    val warnings: List<String>,
)

/**
 * Renders the two files an https deeplink needs to be claimed by an app:
 * Android's Digital Asset Links (`assetlinks.json`) and Apple's
 * `apple-app-site-association`.
 *
 * Diver only generates them — hosting stays with whoever owns the domain, since
 * both platforms fetch them from the link domain itself and no third party can
 * stand in for it.
 */
object LinkFiles {

    private const val ANDROID_PATH = "/.well-known/assetlinks.json"
    private const val APPLE_PATH = "/.well-known/apple-app-site-association"

    /** Both files are served as JSON — Apple's despite having no extension. */
    private const val CONTENT_TYPE = "application/json"

    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun generate(environment: Environment, deeplinks: List<Deeplink>): LinkFileBundle {
        val files = mutableListOf<LinkFile>()
        val warnings = mutableListOf<String>()

        if (environment.linkDomain == null) {
            warnings += "No link domain set for '${environment.name}'. " +
                "Add one to serve these files and to build https deeplinks."
        }

        val android = environment.android
        if (android == null) {
            warnings += "No Android package name set for '${environment.name}', so assetlinks.json cannot be generated."
        } else {
            if (android.sha256CertFingerprints.isEmpty()) {
                warnings += "'${environment.name}' has no SHA-256 certificate fingerprints. " +
                    "Android will reject the file until at least one is listed."
            }
            files += file(
                platform = "android",
                filename = "assetlinks.json",
                path = ANDROID_PATH,
                domain = environment.linkDomain,
                body = assetLinks(android.packageName, android.sha256CertFingerprints),
            )
        }

        val ios = environment.ios
        if (ios == null) {
            warnings += "No Apple Team ID and bundle identifier set for '${environment.name}', " +
                "so apple-app-site-association cannot be generated."
        } else {
            val components = pathComponents(deeplinks)
            if (components.isEmpty()) {
                warnings += "'${environment.name}' has no deeplinks yet, so the file claims every path on the domain."
            }
            files += file(
                platform = "ios",
                filename = "apple-app-site-association",
                path = APPLE_PATH,
                domain = environment.linkDomain,
                body = appleAppSiteAssociation("${ios.teamId}.${ios.bundleId}", components),
            )
        }

        return LinkFileBundle(
            environment = environment.name,
            linkDomain = environment.linkDomain,
            files = files,
            warnings = warnings,
        )
    }

    private fun file(
        platform: String,
        filename: String,
        path: String,
        domain: String?,
        body: JsonElement,
    ) = LinkFile(
        platform = platform,
        filename = filename,
        path = path,
        url = domain?.let { "https://$it$path" },
        contentType = CONTENT_TYPE,
        content = json.encodeToString(JsonElement.serializer(), body),
    )

    private fun assetLinks(packageName: String, fingerprints: List<String>): JsonArray =
        buildJsonArray {
            addJsonObject {
                putJsonArray("relation") { add("delegate_permission/common.handle_all_urls") }
                putJsonObject("target") {
                    put("namespace", "android_app")
                    put("package_name", packageName)
                    putJsonArray("sha256_cert_fingerprints") {
                        fingerprints.forEach { add(it) }
                    }
                }
            }
        }

    /**
     * The modern (iOS 13+) `details` shape. The legacy `paths` array is
     * deliberately not emitted: it is ignored wherever `components` is
     * understood, and iOS 12 is long out of support.
     */
    private fun appleAppSiteAssociation(appId: String, components: List<PathComponent>) =
        buildJsonObject {
            putJsonObject("applinks") {
                putJsonArray("details") {
                    addJsonObject {
                        putJsonArray("appIDs") { add(appId) }
                        putJsonArray("components") {
                            val entries = components.ifEmpty { listOf(PathComponent("*", "All paths")) }
                            entries.forEach { component ->
                                addJsonObject {
                                    put("/", component.pattern)
                                    if (component.comment.isNotEmpty()) put("comment", component.comment)
                                }
                            }
                        }
                    }
                }
            }
        }

    private data class PathComponent(val pattern: String, val comment: String)

    /**
     * Turns deeplink templates into Apple path patterns.
     *
     * A template's host is the first path segment of its https form — the same
     * mapping the dashboard uses to build `https://domain/host/path` — and each
     * `:param` becomes `*`, because the file matches URLs, not routes.
     *
     * Sorted by pattern so the generated file only changes when the routes do,
     * not when someone reorders them.
     */
    private fun pathComponents(deeplinks: List<Deeplink>): List<PathComponent> =
        deeplinks
            .map { PathComponent(httpsPathPattern(it), it.name.trim()) }
            .distinctBy { it.pattern }
            .sortedBy { it.pattern }

    private fun httpsPathPattern(deeplink: Deeplink): String {
        val host = deeplink.host.trim().trim('/')
        val path = deeplink.path.trim().removePrefix("/")
        val joined = listOf(host, path).filter { it.isNotEmpty() }.joinToString("/")
        return "/" + joined.replace(Regex(":[A-Za-z_][A-Za-z0-9_]*"), "*")
    }
}
