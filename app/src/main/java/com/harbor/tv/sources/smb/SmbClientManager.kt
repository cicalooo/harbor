package com.harbor.tv.sources.smb

import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.util.suspendRunCatching
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumSet
import java.util.concurrent.TimeUnit

data class SmbEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
)

class SmbClientManager {

    private val config: SmbConfig = SmbConfig.builder()
        .withTimeout(15, TimeUnit.SECONDS)
        .withSoTimeout(20, TimeUnit.SECONDS)
        .withMultiProtocolNegotiate(true)
        .build()

    /**
     * Shared SMBClient for short-lived metadata/browsing/thumbnail operations.
     * Reuses SMBJ's internal thread pool and per-host Connection cache instead of allocating
     * a fresh client & thread pool on every directory listing.
     */
    val sharedClient: SMBClient by lazy { SMBClient(config) }

    /** Dedicated SMBClient for long-running video streaming sessions (`SmbDataSource`). */
    fun createClient(): SMBClient = SMBClient(config)

    fun buildAuth(source: MediaSourceEntity): AuthenticationContext {
        return if (source.username.isBlank()) {
            AuthenticationContext.anonymous()
        } else {
            AuthenticationContext(
                source.username,
                source.password.toCharArray(),
                source.domain.ifBlank { null },
            )
        }
    }

    private inline fun <T> withDiskShare(source: MediaSourceEntity, block: (DiskShare) -> T): T {
        val port = source.port.takeIf { it > 0 } ?: 445
        val auth = buildAuth(source)
        var lastError: Throwable? = null
        // Retry once if a pooled Connection went stale (e.g. NAS slept or closed idle socket)
        repeat(2) { attempt ->
            try {
                val conn = sharedClient.connect(source.host, port)
                return conn.authenticate(auth).use { session ->
                    (session.connectShare(source.shareName) as DiskShare).use { share ->
                        block(share)
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                if (attempt == 0) {
                    runCatching { sharedClient.connect(source.host, port).close(true) }
                }
            }
        }
        throw lastError ?: IllegalStateException("SMB share operation failed")
    }

    suspend fun testConnection(source: MediaSourceEntity): Result<List<SmbEntry>> =
        listDirectory(source, "")

    suspend fun listDirectory(source: MediaSourceEntity, relativeDir: String): Result<List<SmbEntry>> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val cleanDir = relativeDir.replace('/', '\\').trim('\\')
                withDiskShare(source) { share ->
                    share.list(cleanDir)
                        .asSequence()
                        .filter { it.fileName != "." && it.fileName != ".." }
                        .map { info ->
                            val isDir = EnumWithValue.EnumUtils.isSet(
                                info.fileAttributes,
                                FileAttributes.FILE_ATTRIBUTE_DIRECTORY,
                            )
                            val rel = if (cleanDir.isBlank()) {
                                info.fileName
                            } else {
                                "${cleanDir.replace('\\', '/')}/${info.fileName}"
                            }
                            SmbEntry(
                                name = info.fileName,
                                relativePath = rel,
                                isDirectory = isDir,
                                sizeBytes = info.endOfFile,
                            )
                        }
                        .sortedWith(compareByDescending<SmbEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                        .toList()
                }
            }
        }

    fun writeFile(source: MediaSourceEntity, remotePath: String, localFile: File) {
        val cleanPath = remotePath.replace('/', '\\').trim('\\')
        withDiskShare(source) { share ->
            share.openFile(
                cleanPath,
                EnumSet.of(AccessMask.GENERIC_WRITE),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null,
            ).use { smbFile ->
                smbFile.outputStream.use { out ->
                    localFile.inputStream().use { input -> input.copyTo(out) }
                    out.flush()
                }
            }
        }
    }

    fun readFileTo(source: MediaSourceEntity, remotePath: String, destFile: File) {
        val cleanPath = remotePath.replace('/', '\\').trim('\\')
        withDiskShare(source) { share ->
            share.openFile(
                cleanPath,
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { smbFile ->
                smbFile.inputStream.use { input ->
                    destFile.outputStream().use { out -> input.copyTo(out) }
                }
            }
        }
    }

    suspend fun deleteFile(source: MediaSourceEntity, relativePath: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val cleanPath = relativePath.replace('/', '\\').trim('\\')
                require(cleanPath.isNotBlank()) { "Cannot delete empty file path" }
                withDiskShare(source) { share ->
                    share.rm(cleanPath)
                }
            }
        }

    suspend fun deleteDirectory(source: MediaSourceEntity, relativePath: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            suspendRunCatching {
                val cleanPath = relativePath.replace('/', '\\').trim('\\')
                require(cleanPath.isNotBlank()) { "Cannot delete root share" }
                withDiskShare(source) { share ->
                    share.rmdir(cleanPath, true)
                }
            }
        }

    suspend fun renameEntry(
        source: MediaSourceEntity,
        oldRelativePath: String,
        newBaseName: String,
        isDirectory: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        suspendRunCatching {
            val cleanName = validateSmbEntryName(newBaseName).getOrThrow()
            val normalizedOld = oldRelativePath.replace('\\', '/').trim('/')
            require(normalizedOld.isNotBlank()) { "Cannot rename root share" }
            val newRelSlash = buildSiblingRelativePath(normalizedOld, cleanName)
            if (newRelSlash == normalizedOld) return@suspendRunCatching newRelSlash

            val oldSmb = normalizedOld.replace('/', '\\')
            val newSmb = newRelSlash.replace('/', '\\')

            withDiskShare(source) { share ->
                if (share.fileExists(newSmb) || share.folderExists(newSmb)) {
                    error("An item named \"$cleanName\" already exists")
                }
                val entry = if (isDirectory) {
                    share.openDirectory(
                        oldSmb,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    )
                } else {
                    share.openFile(
                        oldSmb,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                        null,
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        null,
                    )
                }
                entry.use { openEntry ->
                    openEntry.rename(newSmb, false)
                }
            }
            newRelSlash
        }
    }

    companion object {
        private val forbiddenCharsRegex = Regex("""[/\\:*?"<>|]""")

        fun validateSmbEntryName(rawName: String): Result<String> = runCatching {
            val trimmed = rawName.trim()
            require(trimmed.isNotBlank()) { "Name cannot be blank" }
            require(trimmed != "." && trimmed != "..") { "Invalid name \"$trimmed\"" }
            require(!forbiddenCharsRegex.containsMatchIn(trimmed)) {
                "Name cannot contain / \\ : * ? \" < > |"
            }
            trimmed
        }

        fun buildSiblingRelativePath(oldRelativePath: String, newBaseName: String): String {
            val cleanOld = oldRelativePath.replace('\\', '/').trim('/')
            val parent = cleanOld.substringBeforeLast('/', "")
            val cleanNew = newBaseName.trim('/')
            return if (parent.isBlank()) cleanNew else "$parent/$cleanNew"
        }

        fun rewritePrefixPath(path: String, oldPrefix: String, newPrefix: String): String {
            val normPath = path.replace('\\', '/').trim('/')
            val normOld = oldPrefix.replace('\\', '/').trim('/')
            val normNew = newPrefix.replace('\\', '/').trim('/')
            if (normOld.isBlank()) return normPath
            return when {
                normPath == normOld -> normNew
                normPath.startsWith("$normOld/") -> "$normNew/${normPath.removePrefix("$normOld/")}"
                else -> normPath
            }
        }

        fun buildSmbUri(sourceId: String, relativePath: String): String {
            val safeSourceId = sourceId.replace("/", "%2F")
            val clean = relativePath.trimStart('/')
            return "smb://$safeSourceId/$clean"
        }

        fun parseSmbUri(uriString: String): Pair<String, String>? {
            if (!uriString.startsWith("smb://")) return null
            val rest = uriString.removePrefix("smb://")
            val slash = rest.indexOf('/')
            if (slash <= 0) return null
            val sourceId = rest.substring(0, slash).replace("%2F", "/", ignoreCase = true)
            val path = rest.substring(slash + 1)
            return sourceId to path
        }
    }
}
