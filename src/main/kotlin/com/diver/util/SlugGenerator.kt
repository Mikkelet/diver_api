package com.diver.util

import com.github.slugify.Slugify
import java.security.SecureRandom

object SlugGenerator {
    private val slugify = Slugify.builder().lowerCase(true).build()
    private val random = SecureRandom()
    private const val SUFFIX_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private const val SUFFIX_LENGTH = 6

    fun generate(name: String, fallbackBase: String, slugExists: (String) -> Boolean): String {
        val base = slugify.slugify(name).ifEmpty { fallbackBase }
        var slug = "$base-${randomSuffix()}"
        while (slugExists(slug)) {
            slug = "$base-${randomSuffix()}"
        }
        return slug
    }

    private fun randomSuffix(): String = buildString(SUFFIX_LENGTH) {
        repeat(SUFFIX_LENGTH) { append(SUFFIX_ALPHABET[random.nextInt(SUFFIX_ALPHABET.length)]) }
    }
}
