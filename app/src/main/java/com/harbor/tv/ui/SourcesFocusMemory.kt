package com.harbor.tv.ui

/**
 * Pure helper functions for tracking and restoring focused subfolder IDs inside Files & Sources.
 */
object SourcesFocusMemory {
    fun folderKey(sourceId: String, folderId: String): String = "$sourceId::$folderId"

    fun recordChild(
        memory: Map<String, String>,
        sourceId: String,
        parentFolderId: String,
        childId: String,
    ): Map<String, String> = memory + (folderKey(sourceId, parentFolderId) to childId)

    fun resolveRestoreChildId(
        pendingRestoreNodeId: String?,
        memory: Map<String, String>,
        sourceId: String,
        folderId: String,
    ): String? = pendingRestoreNodeId ?: memory[folderKey(sourceId, folderId)]
}
