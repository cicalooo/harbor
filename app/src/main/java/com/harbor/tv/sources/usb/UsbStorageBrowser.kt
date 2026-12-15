package com.harbor.tv.sources.usb

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import androidx.documentfile.provider.DocumentFile
import com.harbor.tv.sources.upnp.SubtitleResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class UsbVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String?,
    val treeUri: String?,
    val isRemovable: Boolean,
)

data class UsbFileEntry(
    val name: String,
    val uriString: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val localPath: String? = null,
)

class UsbStorageBrowser(private val context: Context) {

    fun listVolumes(savedTreeUris: List<String> = emptyList()): List<UsbVolumeInfo> {
        val result = mutableListOf<UsbVolumeInfo>()
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        if (storageManager != null) {
            for (vol in storageManager.storageVolumes) {
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
                if (dir != null && dir.canRead()) {
                    val label = vol.getDescription(context)?.takeIf { it.isNotBlank() }
                        ?: if (vol.isRemovable) "USB Drive" else "Internal Storage"
                    val id = vol.uuid ?: if (vol.isPrimary) "primary" else dir.absolutePath
                    result += UsbVolumeInfo(
                        id = "usb:$id",
                        label = label,
                        rootPath = dir.absolutePath,
                        treeUri = null,
                        isRemovable = vol.isRemovable,
                    )
                }
            }
        }

        // Also scan /storage/* mount points if readable on Android TV
        File("/storage").listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.canRead() &&
                dir.name != "emulated" && dir.name != "self" &&
                result.none { it.rootPath == dir.absolutePath }
            ) {
                result += UsbVolumeInfo(
                    id = "usb:${dir.name}",
                    label = "USB (${dir.name})",
                    rootPath = dir.absolutePath,
                    treeUri = null,
                    isRemovable = true,
                )
            }
        }

        // Persisted SAF tree URIs
        val persisted = context.contentResolver.persistedUriPermissions.map { it.uri.toString() }
        val allTrees = (savedTreeUris + persisted).distinct()
        for (treeStr in allTrees) {
            val doc = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(treeStr)) }.getOrNull()
            if (doc != null && doc.canRead()) {
                result += UsbVolumeInfo(
                    id = "saf:${treeStr.hashCode()}",
                    label = doc.name ?: "SAF Folder",
                    rootPath = null,
                    treeUri = treeStr,
                    isRemovable = true,
                )
            }
        }

        return result
    }

    suspend fun listDirectory(pathOrUri: String, rootPrefix: String = ""): List<UsbFileEntry> =
        withContext(Dispatchers.IO) {
            if (pathOrUri.startsWith("content://")) {
                listSafDirectory(Uri.parse(pathOrUri), rootPrefix)
            } else {
                val resolvedPath = resolveLocalPath(pathOrUri)
                val resolvedRoot = if (rootPrefix.isBlank()) resolvedPath else resolveLocalPath(rootPrefix)
                listFileDirectory(File(resolvedPath), resolvedRoot)
            }
        }

    private fun listFileDirectory(dir: File, rootPrefix: String): List<UsbFileEntry> {
        // Throw (not empty) for an unplugged drive, so rescans never prune its library rows
        val children = dir.listFiles() ?: throw IOException("Cannot read folder ${dir.path}")
        return children
            .filter { !it.name.startsWith(".") }
            .map { file ->
                val rel = file.absolutePath.removePrefix(rootPrefix).trimStart('/')
                UsbFileEntry(
                    name = file.name,
                    uriString = Uri.fromFile(file)?.toString() ?: file.toURI().toString(),
                    relativePath = rel.ifBlank { file.name },
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    localPath = file.absolutePath,
                )
            }
            .sortedWith(compareByDescending<UsbFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun listSafDirectory(uri: Uri, prefix: String): List<UsbFileEntry> {
        val doc = DocumentFile.fromTreeUri(context, uri)
            ?: DocumentFile.fromSingleUri(context, uri)
            ?: throw IOException("Cannot open folder $uri")
        if (!doc.exists() || !doc.canRead()) throw IOException("Cannot read folder $uri")
        return doc.listFiles()
            .filter { !it.name.isNullOrBlank() && !it.name!!.startsWith(".") }
            .map { child ->
                val name = child.name.orEmpty()
                val rel = if (prefix.isBlank()) name else "$prefix/$name"
                UsbFileEntry(
                    name = name,
                    uriString = child.uri.toString(),
                    relativePath = rel,
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isFile) child.length() else 0L,
                )
            }
            .sortedWith(compareByDescending<UsbFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    companion object {
        private val videoExtensions = setOf(
            "mkv", "mp4", "m4v", "avi", "ts", "m2ts", "webm", "mov", "mpg", "mpeg", "wmv",
        )
        private val subtitleExtensions = setOf("srt", "ass", "ssa", "vtt")
        private val subtitleFlagWords = setOf(
            "forced", "sdh", "hi", "cc", "default", "signs", "songs", "sub", "subs", "full",
        )
        private val langTokenRegex = Regex("""^[a-z]{2,3}(?:-[a-z0-9]{2,4})?$""")
        private val regionSubtagRegex = Regex("""^(?:[a-z]{2}|[a-z]{4}|\d{3})$""")

        /**
         * Safely decodes `file://` URIs (including percent-encoded spaces/punctuation like `%20`)
         * back into a local filesystem path. Passes plain paths through unchanged.
         */
        fun resolveLocalPath(pathOrUri: String): String {
            if (!pathOrUri.startsWith("file:", ignoreCase = true)) return pathOrUri
            val androidPath = runCatching { Uri.parse(pathOrUri).path }.getOrNull()
            if (!androidPath.isNullOrBlank()) return androidPath
            val javaPath = runCatching { File(java.net.URI(pathOrUri)).absolutePath }.getOrNull()
            if (!javaPath.isNullOrBlank()) return javaPath
            return runCatching {
                java.net.URLDecoder.decode(pathOrUri.removePrefix("file://"), Charsets.UTF_8.name())
            }.getOrDefault(pathOrUri.removePrefix("file://"))
        }

        fun isVideoFile(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in videoExtensions

        fun isSubtitleFile(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in subtitleExtensions

        fun matchingSidecarSubtitles(
            videoName: String,
            siblingFiles: List<Pair<String, String>>, // (filename, uri)
            matchAllInSubfolder: Boolean = false,
        ): List<SubtitleResource> {
            val videoStem = videoName.substringBeforeLast('.').lowercase()
            return siblingFiles.mapNotNull { (name, uri) ->
                if (!isSubtitleFile(name)) return@mapNotNull null
                val subStem = name.substringBeforeLast('.').lowercase()
                val matchesVideo = subStem == videoStem ||
                    subStem.startsWith("$videoStem.") ||
                    subStem.startsWith("${videoStem}_") ||
                    subStem.startsWith("$videoStem-")
                if (!matchesVideo && !matchAllInSubfolder) return@mapNotNull null

                val suffix = if (matchesVideo) {
                    subStem.removePrefix(videoStem).trim('.', '_', '-', ' ')
                } else {
                    subStem
                }
                val rawTokens = suffix.split('.', '_', ' ').map { it.trim() }.filter { it.isNotBlank() }
                // Split hyphenated flag compounds (e.g. "en-sdh", "eng-forced") while keeping BCP-47 region tags ("pt-br", "zh-hans")
                val tokens = buildList {
                    for (tok in rawTokens) {
                        val parts = tok.split('-').filter { it.isNotBlank() }
                        if (parts.size == 2 &&
                            parts[0].length in 2..3 &&
                            parts[0] !in subtitleFlagWords &&
                            parts[1] !in subtitleFlagWords &&
                            regionSubtagRegex.matches(parts[1])
                        ) {
                            add(tok)
                        } else if (parts.size > 1) {
                            addAll(parts)
                        } else {
                            add(tok)
                        }
                    }
                }
                val lang = tokens.firstOrNull { tok ->
                    tok !in subtitleFlagWords && langTokenRegex.matches(tok)
                }.orEmpty()
                val tags = buildList {
                    if (tokens.any { it == "forced" }) add("Forced")
                    if (tokens.any { it == "sdh" || it == "hi" || it == "cc" }) add("SDH")
                }
                val ext = name.substringAfterLast('.', "").lowercase()
                val mime = when (ext) {
                    "ass", "ssa" -> "text/x-ssa"
                    "vtt" -> "text/vtt"
                    else -> "application/x-subrip"
                }
                val label = when {
                    lang.isNotBlank() && tags.isNotEmpty() ->
                        "${lang.uppercase()} (${tags.joinToString(", ")})"
                    tags.isNotEmpty() -> "$name (${tags.joinToString(", ")})"
                    else -> name
                }
                SubtitleResource(
                    url = uri,
                    mimeType = mime,
                    language = lang,
                    label = label,
                )
            }
        }
    }
}
