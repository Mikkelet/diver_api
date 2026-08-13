package com.diver.models

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * One named build of an app — dev, staging, production — and the two ways its
 * deeplinks can be addressed.
 *
 * [scheme] and [linkDomain] deliberately coexist. A custom scheme
 * (`myapp://product/42`) always opens the app but can't be typed into a browser
 * or sent through a mail client; an https App Link / Universal Link
 * (`https://links.example.com/product/42`) survives both, but only after the
 * platform has verified the domain against the app. Most teams ship both during
 * a migration, so an environment may carry either or both — at least one is
 * required.
 *
 * [android] and [ios] are what the verification files are generated from, and
 * they hang off the environment rather than the app because flavors differ in
 * exactly these fields: `com.example.app.dev` signed with a debug certificate is
 * a different app to Android than `com.example.app`.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Environment(
    val name: String,
    // Defaulted so a request may omit it, but always encoded: clients index
    // straight into `scheme`, and the global encodeDefaults=false would
    // otherwise drop the field for an https-only environment.
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val scheme: String = "",
    /** Bare host for https deeplinks, e.g. `links.example.com`. */
    val linkDomain: String? = null,
    val android: AndroidIdentity? = null,
    val ios: IosIdentity? = null,
)

/** Identifies the Android build to Digital Asset Links. */
@Serializable
data class AndroidIdentity(
    val packageName: String,
    /**
     * Signing certificate digests, colon-separated uppercase hex.
     *
     * A list, not a single value, because a build is usually reachable under
     * more than one certificate: the local debug key, the upload key, and — when
     * Play App Signing is on — the key Google re-signs with. Omitting any one of
     * them silently breaks verification for the builds signed with it.
     */
    val sha256CertFingerprints: List<String> = emptyList(),
)

/** Identifies the iOS build to the apple-app-site-association file. */
@Serializable
data class IosIdentity(
    /** Apple Developer Team ID — the prefix of the app ID. */
    val teamId: String,
    val bundleId: String,
)

private val SCHEME_RE = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*$")
private val HOST_LABEL_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")
private val PACKAGE_RE = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
private val TEAM_ID_RE = Regex("^[A-Z0-9]{10}$")
private val BUNDLE_ID_RE = Regex("^[A-Za-z0-9][A-Za-z0-9.-]*$")
private val HEX64_RE = Regex("^[0-9A-F]{64}$")

/**
 * Returns this environment with every field in the shape the generated files
 * need, or throws [IllegalArgumentException] — which the API maps to 400.
 *
 * Normalizing on the way in (rather than at render time) means the stored value
 * is already the value that goes in assetlinks.json, so a fingerprint pasted
 * from `keytool` in lowercase can't produce a file that fails verification for
 * reasons nobody can see by reading it.
 */
fun Environment.normalized(): Environment {
    val name = name.trim()
    require(name.isNotEmpty()) { "Environment name is required" }

    // Tolerate "myapp://" and "myapp:" — that's how schemes appear in manifests
    // and Info.plist, so it's what people paste.
    val scheme = scheme.trim().removeSuffix("://").removeSuffix(":")
    require(scheme.isEmpty() || SCHEME_RE.matches(scheme)) {
        "Environment '$name': '$scheme' is not a valid URL scheme"
    }

    val linkDomain = linkDomain?.let { normalizeLinkDomain(it, name) }

    require(scheme.isNotEmpty() || linkDomain != null) {
        "Environment '$name' needs a URL scheme, an https link domain, or both"
    }

    return Environment(
        name = name,
        scheme = scheme,
        linkDomain = linkDomain,
        android = android?.normalized(name),
        ios = ios?.normalized(name),
    )
}

/**
 * Accepts what people actually paste — a full URL, a trailing slash, mixed case
 * — and reduces it to the bare host the platforms fetch the file from.
 */
private fun normalizeLinkDomain(raw: String, envName: String): String? {
    // Lowercased first so an uppercase "HTTPS://" is still recognised as a
    // scheme rather than surviving into the host and failing validation.
    val host = raw.trim()
        .lowercase()
        .removePrefix("https://")
        .removePrefix("http://")
        .trimEnd('/')
    if (host.isEmpty()) return null

    require(!host.contains('/')) {
        "Environment '$envName': link domain must be a bare host without a path (got '$raw')"
    }
    require(!host.contains(':')) {
        "Environment '$envName': link domain must not carry a port — App Links and Universal Links are fetched over 443 (got '$raw')"
    }
    val labels = host.split('.')
    require(labels.size >= 2 && labels.all { HOST_LABEL_RE.matches(it) }) {
        "Environment '$envName': '$raw' is not a valid domain name"
    }
    return host
}

private fun AndroidIdentity.normalized(envName: String): AndroidIdentity {
    val pkg = packageName.trim()
    require(PACKAGE_RE.matches(pkg)) {
        "Environment '$envName': '$packageName' is not a valid Android package name"
    }
    return AndroidIdentity(
        packageName = pkg,
        // Deduplicated because a repeated fingerprint is always a paste
        // accident, and Google's verifier reads the list literally.
        sha256CertFingerprints = sha256CertFingerprints
            .mapNotNull { normalizeFingerprint(it, envName) }
            .distinct(),
    )
}

/** Accepts `AA:BB:…` in any case, or the bare 64-hex form some tools print. */
private fun normalizeFingerprint(raw: String, envName: String): String? {
    val compact = raw.filterNot { it.isWhitespace() }.uppercase()
    if (compact.isEmpty()) return null

    val hex = compact.replace(":", "")
    require(HEX64_RE.matches(hex)) {
        "Environment '$envName': '$raw' is not a SHA-256 certificate fingerprint " +
            "(expected 32 colon-separated hex pairs)"
    }
    return hex.chunked(2).joinToString(":")
}

private fun IosIdentity.normalized(envName: String): IosIdentity {
    val teamId = teamId.trim().uppercase()
    val bundleId = bundleId.trim()
    require(TEAM_ID_RE.matches(teamId)) {
        "Environment '$envName': '${this.teamId}' is not an Apple Team ID (10 alphanumeric characters)"
    }
    require(BUNDLE_ID_RE.matches(bundleId)) {
        "Environment '$envName': '${this.bundleId}' is not a valid bundle identifier"
    }
    return IosIdentity(teamId = teamId, bundleId = bundleId)
}

/** Validates a whole set of environments, rejecting duplicates by name. */
fun List<Environment>.normalizedEnvironments(): List<Environment> {
    require(isNotEmpty()) { "At least one environment is required" }
    val normalized = map { it.normalized() }
    val duplicate = normalized.groupBy { it.name.lowercase() }.entries.firstOrNull { it.value.size > 1 }
    require(duplicate == null) { "Duplicate environment name '${duplicate!!.value.first().name}'" }
    return normalized
}
