package io.xflow.data.sync

import io.xflow.data.Canonicalizer
import io.xflow.data.Folder
import io.xflow.data.FolderFile
import io.xflow.data.Item
import io.xflow.data.Settings
import io.xflow.data.Store
import io.xflow.data.net.GitHubClient
import io.xflow.data.net.GitHubConfig
import io.xflow.data.net.GitHubException
import io.xflow.data.net.RefResponse
import io.xflow.data.net.RefResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.zip.ZipInputStream

/**
 * ADR 0002 / D5 的实现。
 *
 * 核心不变式：
 * - **一次推送只有一个 commit**（限流红线，见 ADR D7）。
 * - 拉取用条件请求，304 不计配额。
 * - 首次同步走 zipball 全量，避免 N 次 blob 请求打爆配额。
 * - 同 id 冲突走 LWW；时间戳相等时按 device 字典序决胜，保证两端结论一致。
 */
class SyncEngine(
    private val store: Store,
    private val settings: Settings,
    private val clientFactory: (GitHubConfig) -> GitHubClient = { GitHubClient(it) },
) {

    sealed interface Outcome {
        data object UpToDate : Outcome
        data class Synced(val pulled: Int, val pushed: Int) : Outcome
        data class Failure(val message: String) : Outcome
    }

    /** 同步入口：先拉后推，让本地改动 rebase 到最新 head 之上。 */
    suspend fun sync(): Outcome = withContext(Dispatchers.IO) {
        val config = settings.config()
            ?: return@withContext Outcome.Failure("还没配置仓库或 PAT")
        val client = clientFactory(config)
        try {
            val pulled = pull(client)
            val pushed = push(client)
            settings.lastSyncAt = Item.nowIso()
            if (pulled == 0 && pushed == 0) Outcome.UpToDate else Outcome.Synced(pulled, pushed)
        } catch (e: GitHubException) {
            Outcome.Failure(e.message ?: "GitHub 错误 ${e.status}")
        } catch (e: Exception) {
            Outcome.Failure(e.message ?: e.toString())
        }
    }

    /** 连通性测试：不写任何东西。返回 null 表示成功，否则是错误信息。 */
    suspend fun testConnection(): String? = withContext(Dispatchers.IO) {
        val config = settings.config() ?: return@withContext "还没配置仓库或 PAT"
        try {
            val repo = clientFactory(config).getRepo()
            val branch = repo.optString("default_branch").ifBlank { "main" }
            val visibility = if (repo.optBoolean("private")) "私有" else "公开"
            if (branch != settings.branch) "连通正常，但默认分支是 $branch（当前配置 ${settings.branch}）"
            else "连通正常：${repo.optString("full_name")}，$visibility，分支 $branch"
        } catch (e: Exception) {
            e.message ?: e.toString()
        }
    }

    // ---------------------------------------------------------------- 拉取

    private suspend fun pull(client: GitHubClient): Int {
        val etag = store.kv(KEY_ETAG)
        val ref = tryHead(client, etag) ?: return 0          // 空仓库

        if (ref.result is RefResult.NotModified) return 0

        val head = (ref.result as RefResult.Ok).sha
        val treeSha = client.getCommitTreeSha(head)
        val remote = client.getTree(treeSha)
            .filter { GitHubClient.isItemPath(it.path) || it.path == FolderFile.PATH }
            .associate { it.path to it.sha }

        val known = store.remoteBlobs()
        var applied = 0

        if (known.isEmpty() && remote.isNotEmpty()) {
            // 首次同步：1 个请求拿全量正文，而不是 remote.size 次 blob 请求
            applied = importZipball(client)
        } else {
            val changed = remote.filter { (path, sha) -> known[path] != sha }
            for ((path, sha) in changed) {
                val text = client.getBlobText(sha)
                if (path == FolderFile.PATH) {
                    // 收藏夹注册表：与书签同规则逐条 LWW，本地未推送的改动不被覆盖
                    if (applyRemoteFolderFile(text)) applied++
                } else {
                    val item = runCatching { Item.fromJson(text) }.getOrNull() ?: continue
                    if (applyRemote(item, sha)) applied++
                }
            }
            // 远端消失（被别的设备硬删）→ 本地跟着删，但保留未推送的改动
            val gone = known.keys - remote.keys
            if (gone.isNotEmpty()) {
                store.deleteLocalIfClean(gone.mapNotNull { it.idFromPath() })
            }
        }

        store.replaceRemoteBlobs(remote)
        store.setKv(KEY_HEAD, head)
        store.setKv(KEY_ETAG, ref.etag)
        return applied
    }

    /**
     * 合并一条远端条目。返回是否真的改动了本地。
     *
     * 本地没有未推送改动 → 直接覆盖。
     * 本地有未推送改动 → LWW；本地赢时**什么都不做**，让随后的 push 覆盖远端。
     */
    private suspend fun applyRemote(item: Item, blobSha: String): Boolean {
        val local = store.get(item.id)
        if (local == null) {
            store.upsert(item, dirty = false, blobSha = blobSha)
            return true
        }
        if (!local.dirty) {
            // 比序列化后的结果而不是原文本：远端可能是旧版客户端写的完整墓碑，
            // 本地会把它压成最小形式，直接比 raw 字符串会误判成“有变化”。
            if (local.updatedAt == item.updatedAt && local.toJson() == item.toJson()) return false
            store.upsert(item, dirty = false, blobSha = blobSha)
            return true
        }
        if (remoteWins(local, item)) {
            store.upsert(item, dirty = false, blobSha = blobSha)
            return true
        }
        return false
    }

    /** 时间戳相等时按 device 字典序决胜 —— 两端各自比较都会得出同一个赢家。 */
    private fun remoteWins(local: Item, remote: Item): Boolean {
        val l = parseInstant(local.updatedAt)
        val r = parseInstant(remote.updatedAt)
        if (l != null && r != null && l != r) return r.isAfter(l)
        if (local.updatedAt != remote.updatedAt) return remote.updatedAt > local.updatedAt
        return remote.device > local.device
    }

    /**
     * 合并远端收藏夹注册表（逐条 LWW，与书签同规则）。
     * 返回是否有任何一条真的改动了本地。
     */
    private suspend fun applyRemoteFolderFile(text: String): Boolean {
        val file = FolderFile.fromJson(text) ?: return false
        var applied = false
        for (remote in file.folders) {
            val local = store.folder(remote.id)
            val accept = when {
                local == null -> true
                !local.dirty ->
                    // 与条目同理：比序列化结果，避免重复覆盖
                    !(local.updatedAt == remote.updatedAt && local.toJson() == remote.toJson())
                else -> remoteWinsFolder(local, remote)
            }
            if (accept) {
                store.upsertFolder(remote, dirty = false)
                applied = true
            }
        }
        return applied
    }

    private fun remoteWinsFolder(local: Folder, remote: Folder): Boolean {
        val l = parseInstant(local.updatedAt)
        val r = parseInstant(remote.updatedAt)
        if (l != null && r != null && l != r) return r.isAfter(l)
        if (local.updatedAt != remote.updatedAt) return remote.updatedAt > local.updatedAt
        return false
    }

    // ---------------------------------------------------------------- 推送

    private suspend fun push(client: GitHubClient): Int {
        var attempt = 0
        while (true) {
            // 每一轮都重读 head：冲突重试和首次推送都依赖最新的远端状态
            val ref = tryHead(client, etag = null)
            val head = (ref?.result as? RefResult.Ok)?.sha

            // 空仓库：把本地全部推上去，作为首个 commit
            val dirty = if (head == null) store.all() else store.dirty()
            val allFolders = store.allFolders()
            // 收藏夹注册表跟着书签进同一个 commit（D7：一次推送一个 commit）。
            // 空仓库首次推送时哪怕没有 dirty 也要把注册表建出来。
            val pushFolders = store.hasDirtyFolders() || (head == null && allFolders.isNotEmpty())
            if (dirty.isEmpty() && !pushFolders) return 0

            val files = LinkedHashMap<String, String>()
            dirty.forEach { files[Canonicalizer.repoPathFor(it.id)] = it.toJson() }
            if (pushFolders) {
                files[FolderFile.PATH] = FolderFile.of(allFolders).toJson()
            }
            val itemCount = dirty.size

            try {
                val newTree = client.createTree(
                    baseTree = head?.let { client.getCommitTreeSha(it) },
                    files = files,
                )
                val message = if (itemCount > 0) {
                    "xflow: $itemCount item(s) from ${settings.device}"
                } else {
                    "xflow: folders from ${settings.device}"
                }
                val commit = client.createCommit(
                    message = message,
                    treeSha = newTree,
                    parents = if (head == null) emptyList() else listOf(head),
                )
                client.updateRef(commit)

                // 取一次新树拿到每个文件的 blob sha：
                // 否则下次拉取会把自己刚推上去的内容当成"远端变化"再下回来一遍。
                val tree = client.getTree(newTree)
                val idToSha = tree
                    .filter { GitHubClient.isItemPath(it.path) }
                    .mapNotNull { entry ->
                        val id = entry.path.idFromPath() ?: return@mapNotNull null
                        if (dirty.any { it.id == id }) id to entry.sha else null
                    }
                    .toMap()

                store.markClean(idToSha)
                if (pushFolders) {
                    store.markFoldersClean(tree.firstOrNull { it.path == FolderFile.PATH }?.sha)
                }
                store.setKv(KEY_HEAD, commit)
                store.setKv(KEY_ETAG, null)     // head 变了，旧 etag 作废
                return itemCount
            } catch (e: GitHubException) {
                // 另一台设备在这期间推过 → ref 非快进，重读 head 再试
                if (!e.isConflict || ++attempt >= MAX_PUSH_ATTEMPTS) throw e
                delay(300L shl attempt)
            }
        }
    }

    private fun tryHead(client: GitHubClient, etag: String?): RefResponse? =
        try {
            client.getRefHead(etag)
        } catch (e: GitHubException) {
            if (e.status == 409) null else throw e      // 409 = 仓库还没有任何 commit
        }

    /**
     * 手动清理墓碑：从仓库里**真正删掉**这些文件（ADR D6 的补充决定）。
     *
     * 仍然不做自动 GC：没有服务端就无法判定"所有设备都已经看到这条删除"。
     * 把判断权交给用户，同时用两个条件把风险压到最低：
     *  - 只清 `dirty = 0` 的墓碑（否则下次推送会把它重新建出来）
     *  - 只清比 [olderThanDays] 更早的（时间窗足够长，
     *    "另一台设备还有未推送改动"的窗口基本不可能还在）
     */
    suspend fun purgeDeleted(olderThanDays: Int = DEFAULT_PURGE_DAYS): Outcome =
        withContext(Dispatchers.IO) {
            val config = settings.config()
                ?: return@withContext Outcome.Failure("还没配置仓库或 PAT")
            val cutoff = Instant.now().minus(olderThanDays.toLong(), ChronoUnit.DAYS).toString()
            val tombstones = store.deletedOlderThan(cutoff)
            if (tombstones.isEmpty()) return@withContext Outcome.UpToDate

            try {
                val purged = pushDeletions(clientFactory(config), tombstones, olderThanDays)
                if (purged > 0) {
                    store.deleteLocal(tombstones.map { it.id })
                    settings.lastSyncAt = Item.nowIso()
                }
                Outcome.Synced(0, purged)
            } catch (e: GitHubException) {
                Outcome.Failure(e.message ?: "GitHub 错误 ${e.status}")
            } catch (e: Exception) {
                Outcome.Failure(e.message ?: e.toString())
            }
        }

    private suspend fun pushDeletions(
        client: GitHubClient,
        tombstones: List<Item>,
        olderThanDays: Int,
    ): Int {
        // content == null 在 Git 树里表示删除该路径
        val deletions: Map<String, String?> = tombstones.associate { tombstone ->
            Canonicalizer.repoPathFor(tombstone.id) to null
        }
        var attempt = 0
        while (true) {
            try {
                val ref = tryHead(client, etag = null)
                val head = (ref?.result as? RefResult.Ok)?.sha ?: return 0 // 空仓库，无文件可删
                val newTree = client.createTree(client.getCommitTreeSha(head), deletions)
                val commit = client.createCommit(
                    "xflow: purge ${deletions.size} tombstone(s) older than ${olderThanDays}d",
                    newTree,
                    listOf(head),
                )
                client.updateRef(commit)
                store.setKv(KEY_HEAD, commit)
                store.setKv(KEY_ETAG, null)
                return deletions.size
            } catch (e: GitHubException) {
                if (!e.isConflict || ++attempt >= MAX_PUSH_ATTEMPTS) throw e
                delay(300L shl attempt)
            }
        }
    }

    // ---------------------------------------------------------------- 首次全量

    private suspend fun importZipball(client: GitHubClient): Int {
        var n = 0
        client.downloadZipball().use { zip: ZipInputStream ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    // zipball 里的路径带仓库根目录前缀，只比文件名
                    if (entry.name.substringAfterLast('/') == FolderFile.PATH) {
                        applyRemoteFolderFile(String(zip.readBytes(), Charsets.UTF_8))
                    } else if (GitHubClient.isItemPath(entry.name)) {
                        val text = String(zip.readBytes(), Charsets.UTF_8)
                        val item = runCatching { Item.fromJson(text) }.getOrNull()
                        // 走统一的合并逻辑：本地有未推送改动时不能被全量倒入覆盖
                        if (item != null && applyRemote(item, blobSha = "")) n++
                    }
                }
                zip.closeEntry()
            }
        }
        return n
    }

    private fun parseInstant(s: String): Instant? = runCatching { Instant.parse(s) }.getOrNull()

    private fun String.idFromPath(): String? =
        substringAfterLast('/').removeSuffix(".json").takeIf { it.length == 12 }

    companion object {
        private const val KEY_HEAD = "sync.head"
        private const val KEY_ETAG = "sync.etag"
        private const val MAX_PUSH_ATTEMPTS = 5

        /** 墓碑默认保留 30 天。 */
        const val DEFAULT_PURGE_DAYS = 30
    }
}
