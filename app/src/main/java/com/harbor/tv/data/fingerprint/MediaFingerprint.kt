package com.harbor.tv.data.fingerprint

import java.security.MessageDigest
import java.util.Locale

object MediaFingerprint {

    private val extensionRegex = Regex(
        """(?i)\.(?:mkv|mp4|m4v|avi|ts|m2ts|mts|webm|mov|mpg|mpeg|wmv|flv|iso|vob|ogv|3gp|divx|asf|rmvb|srt|ass|ssa|vtt|sub)$"""
    )
    private val separatorRegex = Regex("""[^a-z0-9]+""")
    private val slashRegex = Regex("""/+""")

    fun forUpnp(
        serverUdn: String,
        title: String,
        fileSizeBytes: Long,
        objectId: String = "",
    ): String {
        val base = "upnp|${serverUdn.trim().lowercase(Locale.ROOT)}|${normalizeTitle(title)}|$fileSizeBytes"
        val canonical = if (fileSizeBytes <= 0L && objectId.isNotBlank()) "$base|${objectId.trim()}" else base
        return sha256Hex(canonical)
    }

    fun forPath(
        sourceType: String,
        sourceId: String,
        relativePath: String,
        fileSizeBytes: Long,
    ): String {
        val canonical = "${sourceType.trim().lowercase(Locale.ROOT)}|${sourceId.trim()}|${normalizePath(relativePath)}|$fileSizeBytes"
        return sha256Hex(canonical)
    }

    fun normalizeTitle(raw: String): String {
        val noExt = raw.trim().replace(extensionRegex, "")
        return noExt
            .lowercase(Locale.ROOT)
            .replace(separatorRegex, " ")
            .trim()
    }

    fun normalizePath(raw: String): String {
        return raw.trim()
            .replace('\\', '/')
            .replace(slashRegex, "/")
            .trim('/')
            .lowercase(Locale.ROOT)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val i = b.toInt() and 0xFF
                if (i < 0x10) append('0')
                append(i.toString(16))
            }
        }
    }
}
