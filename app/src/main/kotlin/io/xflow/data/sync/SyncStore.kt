package io.xflow.data.sync

import io.xflow.data.Folder
import io.xflow.data.Item

/**
 * `SyncEngine` 需要的存储能力。
 *
 * 生产实现是 `io.xflow.data.Store`；单测用内存实现。
 * 只列同步真正用到的操作，避免把整个 Store 的 API 都暴露给同步层。
 */
interface SyncStore {
    suspend fun kv(key: String): String?
    suspend fun setKv(key: String, value: String?)

    suspend fun remoteBlobs(): Map<String, String>
    suspend fun replaceRemoteBlobs(paths: Map<String, String>)

    suspend fun get(id: String): Item?
    suspend fun upsert(item: Item, dirty: Boolean, blobSha: String? = null)
    suspend fun all(): List<Item>
    suspend fun dirty(): List<Item>
    suspend fun markClean(idToSha: Map<String, String>)
    suspend fun deleteLocalIfClean(ids: Collection<String>)
    suspend fun deleteLocal(ids: Collection<String>)

    suspend fun allFolders(): List<Folder>
    suspend fun folder(id: String): Folder?
    suspend fun upsertFolder(folder: Folder, dirty: Boolean)
    suspend fun hasDirtyFolders(): Boolean
    suspend fun markFoldersClean(collectionsSha: String?)

    suspend fun deletedOlderThan(cutoffIso: String, limit: Int = 2000): List<Item>

    /** 只清空本地镜像（items/folders/remote_blobs/pending_meta/同步游标），保留设置和本地 UI 偏好。 */
    suspend fun resetLocalMirror()
}
