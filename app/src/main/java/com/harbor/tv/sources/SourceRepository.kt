package com.harbor.tv.sources

import androidx.room.withTransaction
import com.harbor.tv.data.db.ExcludedLibraryItemDao
import com.harbor.tv.data.db.HarborDatabase
import com.harbor.tv.data.db.LibraryContentType
import com.harbor.tv.data.db.LibraryFolderDao
import com.harbor.tv.data.db.LibraryFolderEntity
import com.harbor.tv.data.db.MediaItemDao
import com.harbor.tv.data.db.MediaItemEntity
import com.harbor.tv.data.db.MediaItemWithDetails
import com.harbor.tv.data.db.MediaKind
import com.harbor.tv.data.db.MediaSourceDao
import com.harbor.tv.data.db.MediaSourceEntity
import com.harbor.tv.data.db.MetadataDao
import com.harbor.tv.data.db.MetadataEntity
import com.harbor.tv.data.db.PlaybackStateDao
import com.harbor.tv.data.db.PlaybackStateEntity
import com.harbor.tv.data.db.PlaylistDao
import com.harbor.tv.data.db.PlaylistEntryEntity
import com.harbor.tv.data.db.SourceType
import com.harbor.tv.data.fingerprint.MediaFingerprint
import com.harbor.tv.metadata.FilenameParser
import com.harbor.tv.sources.smb.SmbClientManager
import com.harbor.tv.sources.upnp.ContentDirectoryClient
import com.harbor.tv.sources.upnp.DidlVideoItem
import com.harbor.tv.sources.upnp.SsdpDiscoveryClient
import com.harbor.tv.sources.upnp.SubtitleResource
import com.harbor.tv.sources.upnp.UpnpDevice
import com.harbor.tv.sources.usb.UsbStorageBrowser
import com.harbor.tv.util.suspendRunCatching
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI

sealed interface BrowseNode {
    data class Folder(
        val id: String,
        val name: String,
        val childCount: Int? = null,
    ) : BrowseNode

    data class VideoFile(
        val item: MediaItemWithDetails,
    ) : BrowseNode
}

class SourceRepository(
    sourceDao: MediaSourceDao,
    itemDao: MediaItemDao,
    folderDao: LibraryFolderDao,
    metadataDao: MetadataDao,
    playbackStateDao: PlaybackStateDao,
    playlistDao: PlaylistDao,
    excludedDao: ExcludedLibraryItemDao,
    private val ssdpClient: SsdpDiscoveryClient,
    private val contentDirectoryClient: ContentDirectoryClient,
    private val smbClientManager: SmbClientManager,
    private val usbBrowser: UsbStorageBrowser,
    private val databaseProvider: (() -> HarborDatabase)? = null,
) {
    private val fallbackSourceDao: MediaSourceDao = sourceDao
    private val fallbackItemDao: MediaItemDao = itemDao
    private val fallbackFolderDao: LibraryFolderDao = folderDao
    private val fallbackMetadataDao: MetadataDao = metadataDao
    private val fallbackPlaybackStateDao: PlaybackStateDao = playbackStateDao
    private val fallbackPlaylistDao: PlaylistDao = playlistDao
    private val fallbackExcludedDao: ExcludedLibraryItemDao = excludedDao

    private val sourceDao: MediaSourceDao get() = databaseProvider?.invoke()?.mediaSourceDao() ?: fallbackSourceDao
    private val itemDao: MediaItemDao get() = databaseProvider?.invoke()?.mediaItemDao() ?: fallbackItemDao
    private val folderDao: LibraryFolderDao get() = databaseProvider?.invoke()?.libraryFolderDao() ?: fallbackFolderDao
    private val metadataDao: MetadataDao get() = databaseProvider?.invoke()?.metadataDao() ?: fallbackMetadataDao
    private val playbackStateDao: PlaybackStateDao get() = databaseProvider?.invoke()?.playbackStateDao() ?: fallbackPlaybackStateDao
    private val playlistDao: PlaylistDao get() = databaseProvider?.invoke()?.playlistDao() ?: fallbackPlaylistDao
    private val excludedDao: ExcludedLibraryItemDao get() = databaseProvider?.invoke()?.excludedLibraryItemDao() ?: fallbackExcludedDao

    private suspend inline fun <T> inTransaction(crossinline block: suspend () -> T): T {
        val db = databaseProvider?.invoke()
        return if (db != null) db.withTransaction { block() } else block()
    }

    private val json = Json

    suspend fun scanUpnpServers(): List<MediaSourceEntity> {
        val discovered = ssdpClient.discoverMediaServers()
        val now = System.currentTimeMillis()
        val entities = discovered.map { dev ->
            val raw = dev.toEntity(now)
            val existingMac = sourceDao.getById(raw.id)?.macAddress.orEmpty()
            raw.copy(macAddress = existingMac)
        }
        for (entity in entities) {
            sourceDao.upsert(entity)
        }
        return entities
    }

    suspend fun addUpnpServerByUrl(url: String, macAddress: String = ""): Result<MediaSourceEntity> = suspendRunCatching {
        val dev = contentDirectoryClient.probeServer(url)
            ?: error("No UPnP ContentDirectory server found at $url")
        val raw = dev.toEntity(System.currentTimeMillis())
        val normalizedMac = if (macAddress.isNotBlank()) {
            WakeOnLanClient.normalizeMac(macAddress) ?: error("Invalid MAC address format")
        } else {
            sourceDao.getById(raw.id)?.macAddress.orEmpty()
        }
        val entity = raw.copy(macAddress = normalizedMac)
        sourceDao.upsert(entity)
        entity
    }

    suspend fun addOrUpdateSmbSource(
        id: String?,
        name: String,
        host: String,
        shareName: String,
        username: String,
        password: String,
        domain: String = "",
        port: Int = 445,
        macAddress: String = "",
    ): Result<MediaSourceEntity> {
        val normalizedMac = if (macAddress.isNotBlank()) {
            WakeOnLanClient.normalizeMac(macAddress) ?: return Result.failure(IllegalArgumentException("Invalid MAC address"))
        } else {
            ""
        }
        val entityId = id ?: "smb:${host.trim().lowercase()}:${shareName.trim().lowercase()}"
        val existingSource = sourceDao.getById(entityId)
        val preservedMac = normalizedMac.ifBlank { existingSource?.macAddress.orEmpty() }
        val preservedRootPath = existingSource?.rootPath.orEmpty()
        val entity = MediaSourceEntity(
            id = entityId,
            type = SourceType.SMB,
            name = name.ifBlank { "$host/$shareName" },
            host = host.trim(),
            port = port,
            shareName = shareName.trim(),
            username = username.trim(),
            password = password,
            domain = domain.trim(),
            rootPath = preservedRootPath,
            macAddress = preservedMac,
            lastSeenEpoch = System.currentTimeMillis(),
        )
        return smbClientManager.testConnection(entity).map {
            sourceDao.upsert(entity)
            entity
        }
    }

    suspend fun pinSmbFolderAsSource(
        parentSource: MediaSourceEntity,
        folderRelativePath: String,
        displayName: String,
    ): Result<MediaSourceEntity> {
        val cleanRoot = folderRelativePath.replace('\\', '/').trim('/')
        if (cleanRoot.isBlank()) {
            return Result.failure(IllegalArgumentException("Root folder is already a source"))
        }
        val normalizedKey = MediaFingerprint.normalizePath(cleanRoot)
        // Hash nested folder path so entityId never contains '/' (which breaks smb://<sourceId>/<relPath> parsing)
        val keyHash = MediaFingerprint.sha256Hex(normalizedKey).take(12)
        val entityId = "smb:${parentSource.host.trim().lowercase()}:${parentSource.shareName.trim().lowercase()}:$keyHash"
        val resolvedName = displayName.trim().ifBlank { cleanRoot.substringAfterLast('/') }
        val entity = parentSource.copy(
            id = entityId,
            name = resolvedName,
            rootPath = cleanRoot,
            lastSeenEpoch = System.currentTimeMillis(),
        )
        return smbClientManager.listDirectory(entity, cleanRoot).map {
            sourceDao.upsert(entity)
            entity
        }
    }

    suspend fun renameSmbFile(
        source: MediaSourceEntity,
        oldItem: MediaItemEntity,
        newFileName: String,
    ): Result<String> {
        val result = smbClientManager.renameEntry(
            source = source,
            oldRelativePath = oldItem.relativePath,
            newBaseName = newFileName,
            isDirectory = false,
        )
        val newRelPath = result.getOrElse { return Result.failure(it) }
        val newUri = SmbClientManager.buildSmbUri(source.id, newRelPath)
        val newTitle = newFileName.trim().substringBeforeLast('.')
        val newFingerprint = MediaFingerprint.forPath(
            sourceType = SourceType.SMB,
            sourceId = source.id,
            relativePath = newRelPath,
            fileSizeBytes = oldItem.fileSizeBytes,
        )
        val newParent = newRelPath.substringBeforeLast('/', "")
        migrateItemRecord(
            oldFingerprint = oldItem.fingerprint,
            newFingerprint = newFingerprint,
            newUri = newUri,
            newObjectId = newRelPath,
            newParentId = newParent,
            newRelativePath = newRelPath,
            newTitle = newTitle,
        )
        return Result.success(newRelPath)
    }

    suspend fun renameSmbFolder(
        source: MediaSourceEntity,
        oldRelativePath: String,
        newFolderName: String,
    ): Result<String> {
        val normOld = oldRelativePath.replace('\\', '/').trim('/')
        val result = smbClientManager.renameEntry(
            source = source,
            oldRelativePath = normOld,
            newBaseName = newFolderName,
            isDirectory = true,
        )
        val newPrefix = result.getOrElse { return Result.failure(it) }

        inTransaction {
            // Update library folder marks at or below this folder
            folderDao.getBySource(source.id).forEach { lf ->
                val normFolderId = lf.folderId.replace('\\', '/').trim('/')
                if (normFolderId == normOld || normFolderId.startsWith("$normOld/")) {
                    val updatedId = SmbClientManager.rewritePrefixPath(normFolderId, normOld, newPrefix)
                    val updatedPath = if (normFolderId == normOld) {
                        val parentLabel = lf.folderPath.substringBeforeLast(" / ", "")
                        val newLeaf = newPrefix.substringAfterLast('/')
                        if (parentLabel.isBlank()) newLeaf else "$parentLabel / $newLeaf"
                    } else {
                        val oldLeaf = normOld.substringAfterLast('/')
                        val newLeaf = newPrefix.substringAfterLast('/')
                        lf.folderPath.replace(" / $oldLeaf / ", " / $newLeaf / ")
                    }
                    folderDao.delete(lf.sourceId, lf.folderId)
                    folderDao.upsert(lf.copy(folderId = updatedId, folderPath = updatedPath))
                }
            }

            // Update any pinned SMB sources whose rootPath matches or lives inside oldRelativePath
            sourceDao.getAll().filter {
                it.type == SourceType.SMB &&
                    it.host.equals(source.host, ignoreCase = true) &&
                    it.shareName.equals(source.shareName, ignoreCase = true) &&
                    it.rootPath.isNotBlank()
            }.forEach { pinned ->
                val normRoot = pinned.rootPath.replace('\\', '/').trim('/')
                if (normRoot == normOld || normRoot.startsWith("$normOld/")) {
                    val updatedRoot = SmbClientManager.rewritePrefixPath(normRoot, normOld, newPrefix)
                    val updatedName = if (normRoot == normOld) newPrefix.substringAfterLast('/') else pinned.name
                    sourceDao.upsert(pinned.copy(rootPath = updatedRoot, name = updatedName))
                }
            }

            // Migrate descendant media_items and their metadata/playback/playlists/exclusions
            val affectedItems = itemDao.getBySourceAndPathPrefix(source.id, normOld)
            for (child in affectedItems) {
                val newChildRel = SmbClientManager.rewritePrefixPath(child.relativePath, normOld, newPrefix)
                val newChildParent = newChildRel.substringBeforeLast('/', "")
                val newChildFp = MediaFingerprint.forPath(
                    sourceType = SourceType.SMB,
                    sourceId = child.sourceId,
                    relativePath = newChildRel,
                    fileSizeBytes = child.fileSizeBytes,
                )
                migrateItemRecordUnwrapped(
                    oldFingerprint = child.fingerprint,
                    newFingerprint = newChildFp,
                    newUri = SmbClientManager.buildSmbUri(child.sourceId, newChildRel),
                    newObjectId = newChildRel,
                    newParentId = newChildParent,
                    newRelativePath = newChildRel,
                    newTitle = child.title,
                )
            }
        }
        return Result.success(newPrefix)
    }

    suspend fun deleteSmbFile(source: MediaSourceEntity, item: MediaItemEntity): Result<Unit> {
        val res = smbClientManager.deleteFile(source, item.relativePath)
        if (res.isFailure) return res
        inTransaction {
            itemDao.deleteByFingerprint(item.fingerprint)
            metadataDao.deleteByFingerprint(item.fingerprint)
            playbackStateDao.deleteByFingerprint(item.fingerprint)
            playlistDao.removeEntriesByFingerprint(item.fingerprint)
            excludedDao.deleteByFingerprint(item.fingerprint)
        }
        return Result.success(Unit)
    }

    suspend fun deleteSmbFolder(source: MediaSourceEntity, relativePath: String): Result<Unit> {
        val normOld = relativePath.replace('\\', '/').trim('/')
        val res = smbClientManager.deleteDirectory(source, normOld)
        if (res.isFailure) return res

        inTransaction {
            val affectedItems = itemDao.getBySourceAndPathPrefix(source.id, normOld)
            val fps = affectedItems.map { it.fingerprint }
            if (fps.isNotEmpty()) {
                fps.chunked(500).forEach { chunk ->
                    itemDao.deleteByFingerprints(chunk)
                    metadataDao.deleteByFingerprints(chunk)
                    playbackStateDao.deleteByFingerprints(chunk)
                    playlistDao.removeEntriesByFingerprints(chunk)
                }
                fps.forEach { excludedDao.deleteByFingerprint(it) }
            }
            folderDao.getBySource(source.id).forEach { lf ->
                val normFolderId = lf.folderId.replace('\\', '/').trim('/')
                if (normFolderId == normOld || normFolderId.startsWith("$normOld/")) {
                    folderDao.delete(lf.sourceId, lf.folderId)
                }
            }
        }
        return Result.success(Unit)
    }

    private suspend fun migrateItemRecord(
        oldFingerprint: String,
        newFingerprint: String,
        newUri: String,
        newObjectId: String,
        newParentId: String,
        newRelativePath: String,
        newTitle: String,
    ) = inTransaction {
        migrateItemRecordUnwrapped(
            oldFingerprint = oldFingerprint,
            newFingerprint = newFingerprint,
            newUri = newUri,
            newObjectId = newObjectId,
            newParentId = newParentId,
            newRelativePath = newRelativePath,
            newTitle = newTitle,
        )
    }

    private suspend fun migrateItemRecordUnwrapped(
        oldFingerprint: String,
        newFingerprint: String,
        newUri: String,
        newObjectId: String,
        newParentId: String,
        newRelativePath: String,
        newTitle: String,
    ) {
        val existingItem = itemDao.getByFingerprint(oldFingerprint)
        if (existingItem != null) {
            val updated = existingItem.copy(
                fingerprint = newFingerprint,
                objectId = newObjectId,
                parentId = newParentId,
                uri = newUri,
                title = newTitle,
                normalizedTitle = MediaFingerprint.normalizeTitle(newTitle),
                relativePath = newRelativePath,
            )
            if (oldFingerprint != newFingerprint) {
                itemDao.deleteByFingerprint(oldFingerprint)
            }
            itemDao.upsert(updated)
        }
        if (oldFingerprint != newFingerprint) {
            metadataDao.getByFingerprint(oldFingerprint)?.let { md ->
                metadataDao.deleteByFingerprint(oldFingerprint)
                metadataDao.upsert(md.copy(fingerprint = newFingerprint))
            }
            playbackStateDao.getByFingerprint(oldFingerprint)?.let { ps ->
                playbackStateDao.deleteByFingerprint(oldFingerprint)
                playbackStateDao.upsert(ps.copy(fingerprint = newFingerprint))
            }
            val playlistEntries = playlistDao.getEntriesByFingerprint(oldFingerprint)
            if (playlistEntries.isNotEmpty()) {
                playlistDao.removeEntriesByFingerprint(oldFingerprint)
                playlistDao.upsertEntries(playlistEntries.map { it.copy(fingerprint = newFingerprint) })
            }
            excludedDao.getByFingerprint(oldFingerprint)?.let { ex ->
                excludedDao.deleteByFingerprint(oldFingerprint)
                excludedDao.upsert(ex.copy(fingerprint = newFingerprint, relativePath = newRelativePath))
            }
        }
    }

    suspend fun updateSourceMacAddress(sourceId: String, macAddress: String): Result<MediaSourceEntity> = suspendRunCatching {
        val source = sourceDao.getById(sourceId) ?: error("Source not found")
        val normalized = if (macAddress.isBlank()) {
            ""
        } else {
            WakeOnLanClient.normalizeMac(macAddress) ?: error("Invalid MAC address (expected AA:BB:CC:DD:EE:FF)")
        }
        val updated = source.copy(macAddress = normalized)
        sourceDao.upsert(updated)
        updated
    }

    suspend fun registerSafTree(uriString: String, label: String): MediaSourceEntity {
        val entity = MediaSourceEntity(
            id = "saf:${uriString.hashCode()}",
            type = SourceType.USB,
            name = label.ifBlank { "USB / SAF Folder" },
            treeUri = uriString,
            lastSeenEpoch = System.currentTimeMillis(),
        )
        sourceDao.upsert(entity)
        return entity
    }

    suspend fun browseFolder(
        source: MediaSourceEntity,
        folderIdOrPath: String,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
        persistToLibrary: Boolean = false,
    ): List<BrowseNode> {
        return when (source.type) {
            SourceType.UPNP -> browseUpnpFolder(
                source = source,
                objectId = folderIdOrPath.ifBlank { "0" },
                forceMediaType = forceMediaType,
                showTitleHint = showTitleHint,
                seasonHint = seasonHint,
                persistToLibrary = persistToLibrary,
            )
            SourceType.SMB -> browseSmbFolder(
                source = source,
                relativeDir = folderIdOrPath.ifBlank { source.rootPath },
                forceMediaType = forceMediaType,
                showTitleHint = showTitleHint,
                seasonHint = seasonHint,
                persistToLibrary = persistToLibrary,
            )
            SourceType.USB -> browseUsbFolder(
                source = source,
                pathOrUri = folderIdOrPath.ifBlank { source.treeUri.ifBlank { source.baseUrl } },
                forceMediaType = forceMediaType,
                showTitleHint = showTitleHint,
                seasonHint = seasonHint,
                persistToLibrary = persistToLibrary,
            )
            else -> emptyList()
        }
    }

    suspend fun indexLibraryFolder(folder: LibraryFolderEntity): List<MediaItemEntity> {
        val source = sourceDao.getById(folder.sourceId) ?: return emptyList()
        val rootFolderName = folder.folderPath.substringAfterLast('/').trim()
        val items = indexFolderWithContentType(
            source = source,
            folderIdOrPath = folder.folderId,
            contentType = folder.contentType,
            rootFolderName = rootFolderName,
        )
        folderDao.updateLastScanned(folder.sourceId, folder.folderId, System.currentTimeMillis())
        return items
    }

    suspend fun indexFolderWithContentType(
        source: MediaSourceEntity,
        folderIdOrPath: String,
        contentType: String,
        rootFolderName: String = "",
    ): List<MediaItemEntity> {
        val forceType = when (contentType) {
            LibraryContentType.MOVIES -> MediaKind.MOVIE
            LibraryContentType.TV_SHOWS -> MediaKind.EPISODE
            else -> null
        }
        val maxDepth = when {
            contentType == LibraryContentType.MOVIES && source.type == SourceType.UPNP -> 0
            contentType == LibraryContentType.MOVIES -> 2
            else -> 4
        }

        val collected = mutableListOf<MediaItemEntity>()
        suspend fun walk(
            path: String,
            folderName: String,
            depth: Int,
            currentShowHint: String?,
            currentSeasonHint: Int?,
        ) {
            if (depth > maxDepth) return
            val effectiveForce = if (contentType == LibraryContentType.AUTO && currentSeasonHint != null && currentShowHint != null) {
                MediaKind.EPISODE
            } else {
                forceType
            }
            val nodes = browseFolder(
                source = source,
                folderIdOrPath = path,
                forceMediaType = effectiveForce,
                showTitleHint = currentShowHint,
                seasonHint = currentSeasonHint,
                persistToLibrary = true,
            )
            for (node in nodes) {
                when (node) {
                    is BrowseNode.VideoFile -> collected += node.item.item
                    is BrowseNode.Folder -> {
                        if (depth >= maxDepth) continue
                        val lowerName = node.name.trim().lowercase()
                        if (contentType == LibraryContentType.MOVIES &&
                            (lowerName == "extras" || lowerName == "featurettes" || lowerName == "sample" || lowerName == "behind the scenes")
                        ) {
                            continue
                        }
                        val seasonDirNum = extractSeasonFolderNumber(node.name)
                        val isSeasonDir = seasonDirNum != null || isSpecialsFolder(node.name)
                        val nextShowHint = when {
                            contentType == LibraryContentType.MOVIES -> null
                            isSeasonDir -> currentShowHint ?: cleanFolderShowTitle(folderName)
                            else -> cleanFolderShowTitle(node.name)
                        }
                        val nextSeasonHint = seasonDirNum ?: currentSeasonHint
                        walk(
                            path = node.id,
                            folderName = node.name,
                            depth = depth + 1,
                            currentShowHint = nextShowHint,
                            currentSeasonHint = nextSeasonHint,
                        )
                    }
                }
            }
        }
        walk(
            path = folderIdOrPath,
            folderName = rootFolderName,
            depth = 0,
            currentShowHint = null,
            currentSeasonHint = null,
        )
        return collected
    }

    suspend fun indexFolderRecursive(
        source: MediaSourceEntity,
        folderIdOrPath: String,
        maxDepth: Int = 4,
    ): List<MediaItemEntity> {
        val marked = folderDao.get(source.id, folderIdOrPath)
        if (marked != null) {
            return indexLibraryFolder(marked)
        }
        val collected = mutableListOf<MediaItemEntity>()
        suspend fun walk(path: String, depth: Int) {
            if (depth > maxDepth) return
            val nodes = browseFolder(source, path, persistToLibrary = true)
            for (node in nodes) {
                when (node) {
                    is BrowseNode.VideoFile -> collected += node.item.item
                    is BrowseNode.Folder -> walk(node.id, depth + 1)
                }
            }
        }
        walk(folderIdOrPath, 0)
        return collected
    }

    private suspend fun toVideoNodes(
        entities: List<MediaItemEntity>,
        persistToLibrary: Boolean,
    ): List<BrowseNode.VideoFile> {
        if (entities.isEmpty()) return emptyList()
        val activeEntities = if (persistToLibrary) {
            val excluded = excludedDao.getAll()
            val excludedFps = excluded.map { it.fingerprint }.toHashSet()
            val excludedPaths = excluded
                .filter { it.sourceId.isNotBlank() && it.relativePath.isNotBlank() }
                .map { it.sourceId to MediaFingerprint.normalizePath(it.relativePath) }
                .toHashSet()
            val filtered = entities.filterNot { entity ->
                entity.fingerprint in excludedFps ||
                    (entity.sourceId to MediaFingerprint.normalizePath(entity.relativePath)) in excludedPaths
            }
            if (filtered.isNotEmpty()) {
                // Preserve existing dateAddedEpoch so re-scanning a folder doesn't reset Recently Added order
                val existingEpochs = HashMap<String, Long>(filtered.size)
                filtered.map { it.fingerprint }.chunked(500).forEach { chunk ->
                    @Suppress("USELESS_CAST")
                    val existing = (itemDao.getByFingerprints(chunk) as List<MediaItemEntity>?) ?: emptyList()
                    for (row in existing) {
                        existingEpochs[row.fingerprint] = row.dateAddedEpoch
                    }
                }
                val toUpsert = filtered.map { entity ->
                    val oldEpoch = existingEpochs[entity.fingerprint]
                    if (oldEpoch != null && oldEpoch > 0L) entity.copy(dateAddedEpoch = oldEpoch) else entity
                }
                itemDao.upsertAll(toUpsert)
                toUpsert
            } else {
                filtered
            }
        } else {
            entities
        }

        if (activeEntities.isEmpty()) return emptyList()

        // Batch-load metadata & playback states (chunked by 500 to stay below SQLite variable limit).
        // Fall back to per-item getByFingerprint if a dynamic-proxy unit test returns null for batch methods.
        val fps = activeEntities.map { it.fingerprint }
        val metaMap = HashMap<String, MetadataEntity>(fps.size)
        val playMap = HashMap<String, PlaybackStateEntity>(fps.size)
        var batchMetaSupported = true
        var batchPlaySupported = true

        fps.chunked(500).forEach { chunk ->
            if (batchMetaSupported) {
                @Suppress("USELESS_CAST")
                val batch = metadataDao.getByFingerprints(chunk) as List<MetadataEntity>?
                if (batch == null) {
                    batchMetaSupported = false
                } else {
                    for (m in batch) metaMap[m.fingerprint] = m
                }
            }
            if (batchPlaySupported) {
                @Suppress("USELESS_CAST")
                val batch = playbackStateDao.getByFingerprints(chunk) as List<PlaybackStateEntity>?
                if (batch == null) {
                    batchPlaySupported = false
                } else {
                    for (p in batch) playMap[p.fingerprint] = p
                }
            }
        }

        return activeEntities.map { entity ->
            val meta = if (batchMetaSupported) metaMap[entity.fingerprint] else metadataDao.getByFingerprint(entity.fingerprint)
            val play = if (batchPlaySupported) playMap[entity.fingerprint] else playbackStateDao.getByFingerprint(entity.fingerprint)
            BrowseNode.VideoFile(
                MediaItemWithDetails(
                    item = entity,
                    metadata = meta,
                    playbackState = play,
                ),
            )
        }
    }

    private suspend fun browseUpnpFolder(
        source: MediaSourceEntity,
        objectId: String,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
        persistToLibrary: Boolean = false,
    ): List<BrowseNode> {
        val device = UpnpDevice(
            udn = source.udn,
            friendlyName = source.name,
            modelName = "",
            baseUrl = source.baseUrl,
            controlUrl = source.controlUrl,
            locationUrl = "${source.baseUrl}/rootDesc.xml",
        )
        val result = contentDirectoryClient.browseAll(device, objectId)
        val now = System.currentTimeMillis()
        val entities = result.items.map {
            it.toEntity(
                source = source,
                now = now,
                forceMediaType = forceMediaType,
                showTitleHint = showTitleHint,
                seasonHint = seasonHint,
            )
        }
        val folders = result.containers.map { c ->
            BrowseNode.Folder(id = c.id, name = c.title, childCount = c.childCount)
        }
        val videos = toVideoNodes(entities, persistToLibrary)
        return folders + videos
    }

    suspend fun discoverSidecarsForItem(item: MediaItemEntity): List<SubtitleResource> = suspendRunCatching {
        val source = sourceDao.getById(item.sourceId) ?: return@suspendRunCatching emptyList()
        val videoName = item.relativePath.substringAfterLast('/').ifBlank { "${item.title}.mkv" }
        when (source.type) {
            SourceType.SMB -> {
                val entries = smbClientManager.listDirectory(source, item.parentId).getOrThrow()
                val siblingFiles = entries.filter { !it.isDirectory }
                    .map { it.name to SmbClientManager.buildSmbUri(source.id, it.relativePath) }
                val videoCount = entries.count { !it.isDirectory && UsbStorageBrowser.isVideoFile(it.name) }
                val direct = UsbStorageBrowser.matchingSidecarSubtitles(videoName, siblingFiles)
                val subsDir = entries.firstOrNull {
                    it.isDirectory && (it.name.equals("Subs", ignoreCase = true) || it.name.equals("Subtitles", ignoreCase = true))
                }
                val fromSubDir = if (subsDir != null) {
                    val subEntries = smbClientManager.listDirectory(source, subsDir.relativePath).getOrDefault(emptyList())
                    val subFiles = subEntries.filter { !it.isDirectory }
                        .map { it.name to SmbClientManager.buildSmbUri(source.id, it.relativePath) }
                    UsbStorageBrowser.matchingSidecarSubtitles(
                        videoName = videoName,
                        siblingFiles = subFiles,
                        matchAllInSubfolder = videoCount <= 1,
                    )
                } else {
                    emptyList()
                }
                (direct + fromSubDir).distinctBy { it.url }
            }
            SourceType.USB -> {
                val dir = item.parentId.ifBlank { source.treeUri.ifBlank { source.baseUrl } }
                val rootPrefix = if (dir.startsWith("content://")) "" else source.baseUrl
                val entries = usbBrowser.listDirectory(dir, rootPrefix = rootPrefix)
                val siblingFiles = entries.filter { !it.isDirectory }.map { it.name to it.uriString }
                val videoCount = entries.count { !it.isDirectory && UsbStorageBrowser.isVideoFile(it.name) }
                val direct = UsbStorageBrowser.matchingSidecarSubtitles(videoName, siblingFiles)
                val subsDir = entries.firstOrNull {
                    it.isDirectory && (it.name.equals("Subs", ignoreCase = true) || it.name.equals("Subtitles", ignoreCase = true))
                }
                val fromSubDir = if (subsDir != null) {
                    val subDirTarget = subsDir.localPath ?: UsbStorageBrowser.resolveLocalPath(subsDir.uriString)
                    val subEntries = usbBrowser.listDirectory(subDirTarget, rootPrefix = rootPrefix)
                    val subFiles = subEntries.filter { !it.isDirectory }.map { it.name to it.uriString }
                    UsbStorageBrowser.matchingSidecarSubtitles(
                        videoName = videoName,
                        siblingFiles = subFiles,
                        matchAllInSubfolder = videoCount <= 1,
                    )
                } else {
                    emptyList()
                }
                (direct + fromSubDir).distinctBy { it.url }
            }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    private suspend fun browseSmbFolder(
        source: MediaSourceEntity,
        relativeDir: String,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
        persistToLibrary: Boolean = false,
    ): List<BrowseNode> {
        val entries = smbClientManager.listDirectory(source, relativeDir).getOrThrow()
        val siblingFiles = entries.filter { !it.isDirectory }
            .map { it.name to SmbClientManager.buildSmbUri(source.id, it.relativePath) }

        val folders = entries.filter { it.isDirectory }.map {
            BrowseNode.Folder(id = it.relativePath, name = it.name)
        }

        val now = System.currentTimeMillis()
        val videoEntities = entries.filter { !it.isDirectory && UsbStorageBrowser.isVideoFile(it.name) }
            .map { entry ->
                val uri = SmbClientManager.buildSmbUri(source.id, entry.relativePath)
                val sidecars = UsbStorageBrowser.matchingSidecarSubtitles(entry.name, siblingFiles)
                buildFileMediaItem(
                    sourceType = SourceType.SMB,
                    sourceId = source.id,
                    parentId = relativeDir,
                    uri = uri,
                    filename = entry.name,
                    relativePath = entry.relativePath,
                    sizeBytes = entry.sizeBytes,
                    sidecarsJson = json.encodeToString(sidecars),
                    now = now,
                    forceMediaType = forceMediaType,
                    showTitleHint = showTitleHint,
                    seasonHint = seasonHint,
                )
            }

        val videos = toVideoNodes(videoEntities, persistToLibrary)
        return folders + videos
    }

    private suspend fun browseUsbFolder(
        source: MediaSourceEntity,
        pathOrUri: String,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
        persistToLibrary: Boolean = false,
    ): List<BrowseNode> {
        val rootPrefix = if (pathOrUri.startsWith("content://")) "" else source.baseUrl
        val entries = usbBrowser.listDirectory(pathOrUri, rootPrefix = rootPrefix)
        val siblingFiles = entries.filter { !it.isDirectory }.map { it.name to it.uriString }

        val folders = entries.filter { it.isDirectory }.map {
            BrowseNode.Folder(
                id = it.localPath ?: UsbStorageBrowser.resolveLocalPath(it.uriString),
                name = it.name,
            )
        }

        val now = System.currentTimeMillis()
        val videoEntities = entries.filter { !it.isDirectory && UsbStorageBrowser.isVideoFile(it.name) }
            .map { entry ->
                val sidecars = UsbStorageBrowser.matchingSidecarSubtitles(entry.name, siblingFiles)
                buildFileMediaItem(
                    sourceType = SourceType.USB,
                    sourceId = source.id,
                    parentId = pathOrUri,
                    uri = entry.uriString,
                    filename = entry.name,
                    relativePath = entry.relativePath,
                    sizeBytes = entry.sizeBytes,
                    sidecarsJson = json.encodeToString(sidecars),
                    now = now,
                    forceMediaType = forceMediaType,
                    showTitleHint = showTitleHint,
                    seasonHint = seasonHint,
                )
            }

        val videos = toVideoNodes(videoEntities, persistToLibrary)
        return folders + videos
    }

    private fun DidlVideoItem.toEntity(
        source: MediaSourceEntity,
        now: Long,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
    ): MediaItemEntity {
        val parsed = FilenameParser.parse(title)
        val resolved = resolveClassification(
            rawName = title,
            parsed = parsed,
            forceMediaType = forceMediaType,
            showTitleHint = showTitleHint,
            seasonHint = seasonHint,
        )
        val fp = MediaFingerprint.forUpnp(
            serverUdn = source.udn.ifBlank { source.id },
            title = title,
            fileSizeBytes = sizeBytes,
            objectId = id,
        )
        return MediaItemEntity(
            fingerprint = fp,
            sourceId = source.id,
            objectId = id,
            parentId = parentId,
            uri = videoUrl,
            title = title,
            normalizedTitle = MediaFingerprint.normalizeTitle(title),
            mediaType = resolved.mediaType,
            durationMs = durationMs,
            fileSizeBytes = sizeBytes,
            resolution = parsed.resolution.ifBlank { resolution },
            videoCodec = parsed.videoCodec,
            audioCodec = parsed.audioCodec,
            hdrFormat = parsed.hdrFormat,
            container = mimeType.substringAfter('/'),
            showKey = resolved.showKey,
            seasonNumber = resolved.seasonNumber,
            episodeNumber = resolved.episodeNumber,
            parsedTitle = resolved.parsedTitle,
            parsedYear = parsed.year,
            thumbUrl = thumbUrl,
            sidecarSubtitlesJson = json.encodeToString(subtitleTracks),
            dateAddedEpoch = now,
            relativePath = id,
        )
    }

    private fun buildFileMediaItem(
        sourceType: String,
        sourceId: String,
        parentId: String,
        uri: String,
        filename: String,
        relativePath: String,
        sizeBytes: Long,
        sidecarsJson: String,
        now: Long,
        forceMediaType: String? = null,
        showTitleHint: String? = null,
        seasonHint: Int? = null,
    ): MediaItemEntity {
        val parsed = FilenameParser.parse(filename)
        val resolved = resolveClassification(
            rawName = filename,
            parsed = parsed,
            forceMediaType = forceMediaType,
            showTitleHint = showTitleHint,
            seasonHint = seasonHint,
        )
        val fp = MediaFingerprint.forPath(
            sourceType = sourceType,
            sourceId = sourceId,
            relativePath = relativePath,
            fileSizeBytes = sizeBytes,
        )
        return MediaItemEntity(
            fingerprint = fp,
            sourceId = sourceId,
            objectId = relativePath,
            parentId = parentId,
            uri = uri,
            title = filename.substringBeforeLast('.'),
            normalizedTitle = MediaFingerprint.normalizeTitle(filename),
            mediaType = resolved.mediaType,
            durationMs = 0L,
            fileSizeBytes = sizeBytes,
            resolution = parsed.resolution,
            videoCodec = parsed.videoCodec,
            audioCodec = parsed.audioCodec,
            hdrFormat = parsed.hdrFormat,
            container = filename.substringAfterLast('.', "").lowercase(),
            showKey = resolved.showKey,
            seasonNumber = resolved.seasonNumber,
            episodeNumber = resolved.episodeNumber,
            parsedTitle = resolved.parsedTitle,
            parsedYear = parsed.year,
            thumbUrl = "",
            sidecarSubtitlesJson = sidecarsJson,
            dateAddedEpoch = now,
            relativePath = relativePath,
        )
    }

    private data class ResolvedClassification(
        val mediaType: String,
        val parsedTitle: String,
        val showKey: String,
        val seasonNumber: Int?,
        val episodeNumber: Int?,
    )

    private fun resolveClassification(
        rawName: String,
        parsed: com.harbor.tv.metadata.ParsedMediaName,
        forceMediaType: String?,
        showTitleHint: String?,
        seasonHint: Int?,
    ): ResolvedClassification {
        val cleanHint = showTitleHint?.trim()?.takeIf { it.isNotBlank() }
        val mediaType = when (forceMediaType) {
            MediaKind.EPISODE -> MediaKind.EPISODE
            MediaKind.MOVIE -> MediaKind.MOVIE
            else -> if (parsed.isEpisode || cleanHint != null) MediaKind.EPISODE else MediaKind.MOVIE
        }
        return if (mediaType == MediaKind.EPISODE) {
            val looksGenericEpisodeOnly = parsed.title.isBlank() ||
                parsed.title.matches(Regex("""(?i)^(S\d{1,2}\s*E\d+.*|\d{1,2}x\d+.*|episode\s*\d+.*|part\s*\d+.*)$""")) ||
                parsed.title.none { it.isLetter() }
            val chosenShowTitle = when {
                !parsed.isEpisode && cleanHint != null -> cleanHint
                looksGenericEpisodeOnly && cleanHint != null -> cleanHint
                parsed.title.isNotBlank() -> parsed.title
                cleanHint != null -> cleanHint
                else -> rawName.substringBeforeLast('.')
            }
            val showKey = chosenShowTitle.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
            val fallbackEp = Regex("""(?:^|\D)(\d{1,3})(?:\D|$)""").find(rawName.substringBeforeLast('.'))?.groupValues?.getOrNull(1)?.toIntOrNull()
            ResolvedClassification(
                mediaType = MediaKind.EPISODE,
                parsedTitle = chosenShowTitle,
                showKey = showKey,
                seasonNumber = parsed.season ?: seasonHint ?: 1,
                episodeNumber = parsed.episode ?: fallbackEp,
            )
        } else {
            ResolvedClassification(
                mediaType = MediaKind.MOVIE,
                parsedTitle = parsed.title,
                showKey = "",
                seasonNumber = null,
                episodeNumber = null,
            )
        }
    }

    private fun cleanFolderShowTitle(folderName: String): String {
        val trimmed = folderName.trim()
        if (trimmed.isBlank()) return ""
        return FilenameParser.parse(trimmed).title.ifBlank { trimmed }
    }

    private fun extractSeasonFolderNumber(folderName: String): Int? {
        val match = Regex("""(?i)^(?:season|series|s)[\s._-]*(\d{1,2})$""").find(folderName.trim())
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun isSpecialsFolder(folderName: String): Boolean {
        return folderName.trim().equals("specials", ignoreCase = true)
    }

    private fun UpnpDevice.toEntity(now: Long): MediaSourceEntity {
        val parsedUri = runCatching { URI(baseUrl) }.getOrNull()
        return MediaSourceEntity(
            id = "upnp:$udn",
            type = SourceType.UPNP,
            name = friendlyName,
            udn = udn,
            host = parsedUri?.host.orEmpty(),
            port = parsedUri?.port?.takeIf { it > 0 } ?: 80,
            baseUrl = baseUrl,
            controlUrl = controlUrl,
            lastSeenEpoch = now,
        )
    }
}
