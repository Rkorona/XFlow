package io.xflow.data.sync

import io.xflow.data.Folder
import io.xflow.data.Item

/** 推送成功的一条条目快照：只有本地 rev 仍等于 [rev] 时才清 dirty。 */
data class CleanItem(val id: String, val rev: Long, val sha: String)

/** 推送成功的收藏夹快照；`rev` 用于避免清掉推送期间的新改动。 */
data class CleanFolder(val id: String, val rev: Long)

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

    /**
     * 条件写：expectedRev 为 null 表示“仅当不存在时插入”，否则仅当当前 rev 相同时覆盖。
     * 拉取合并时用它避免覆盖合并期间用户刚写入的新改动。
     */
    suspend fun upsertIfVersion(
        item: Item,
        expectedRev: Long?,
        dirty: Boolean,
        blobSha: String? = null,
    ): Boolean

    suspend fun all(): List<Item>
    suspend fun dirty(): List<Item>
    suspend fun markClean(marks: List<CleanItem>)
    suspend fun deleteLocalIfClean(ids: Collection<String>)
    suspend fun deleteLocal(ids: Collection<String>)

    suspend fun allFolders(): List<Folder>
    suspend fun folder(id: String): Folder?
    suspend fun upsertFolder(folder: Folder, dirty: Boolean)
    suspend fun upsertFolderIfVersion(folder: Folder, expectedRev: Long?, dirty: Boolean): Boolean
    suspend fun hasDirtyFolders(): Boolean
    suspend fun markFoldersClean(marks: List<CleanFolder>, collectionsSha: String?)

    suspend fun deletedOlderThan(cutoffIso: String, limit: Int = 2000): List<Item>

    /** 只清空本地镜像（items/folders/remote_blobs/pending_meta/同步游标），保留设置和本地 UI 偏好。 */
    suspend fun resetLocalMirror()
}
