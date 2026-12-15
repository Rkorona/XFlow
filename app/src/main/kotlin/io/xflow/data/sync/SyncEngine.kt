package io.xflow.data.sync

import io.xflow.data.Canonicalizer
import io.xflow.data.Folder
import io.xflow.data.FolderFile
import io.xflow.data.Item
import io.xflow.data.SyncRecord
import io.xflow.data.net.GitHubClient
import io.xflow.data.net.GitHubConfig
import io.xflow.data.net.GitHubException
import io.xflow.data.net.RefResponse
import io.xflow.data.net.RefResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.zip.ZipInputStream

/**
 * ADR 0002 / D5 的实现。
 *
 * 核心不变式：
 * - **一次推送只有一个 commit**（限流红线，见 ADR D7）。
 * - 拉取用条件请求，304 不计配额。
 * - 首次同步走 zipball 全量；大增量也走 zipball，避免 N 次 blob 请求打爆 5000/h。
 * - 同 id 冲突走 LWW；时间戳相等时按 device 字典序决胜，保证两端结论一致。
 * - `sync()` / `purgeDeleted()` 共用一把互斥锁：WorkManager、防抖推送、元数据抓取
 *   收尾都可能同时进同步层，不能靠调用方自觉。
 */
class SyncEngine(
    private val store: SyncStore,
    private val settings: SyncSettings,
    private val clientFactory: (GitHubConfig) -> SyncClient = { GitHubClient(it) },
) {

    sealed interface Outcome {
        data object UpToDate : Outcome
        data class Synced(val pulled: Int, val pushed: Int) : Outcome
        data class Failure(
            val message: String,
            val status: Int? = null,
            val rateLimitReset: Long? = null,
        ) : Outcome
    }

    /** 串行化所有会读写 ref 的操作；Store 自己的锁只保护单次 SQL，不保护整个同步事务。 */
    private val syncMutex = Mutex()

    /** 同步入口：先拉后推，让本地改动 rebase 到最新 head 之上。 */
    suspend fun sync(): Outcome = syncMutex.withLock {
        withContext(Dispatchers.IO) { syncLocked() }
    }

    /**
     * 从仓库重建本地镜像：先推完本地改动（失败就中止），再清空本地缓存全量拉取。
     * 整个过程持有同步锁，避免后台 Worker 在「清空」和「重拉」之间插进来。
     */
    suspend fun rebuildFromRepo(): Outcome = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val first = syncLocked()
            if (first is Outcome.Failure) return@withContext first
            // 同步期间用户/元数据 worker 可能又写了；此时清空会丢新改动，宁可取消。
            if (store.dirty().isNotEmpty() || store.hasDirtyFolders()) {
                return@withContext failRecord(null, "同步期间又有本地改动，已取消重建")
            }
            store.resetLocalMirror()
            syncLocked()
        }
    }

    private suspend fun syncLocked(): Outcome {
        val config = settings.config()
            ?: return failRecord(null, "还没配置仓库或 PAT")
        val client = clientFactory(config)
        return try {
            val start = resolveHead(client, config)
            val pulled = pull(client, start)
            val pushed = push(
                client = client,
                config = config,
                initialHead = pulled.head ?: start.sha,
                forceFullPush = start.fullPush,
            )
            val at = Item.nowIso()
            settings.lastSyncAt = at
            settings.lastSyncRecord = SyncRecord(
                at = at,
                ok = true,
                pulled = pulled.applied,
                pushed = pushed,
            )
            if (pulled.applied == 0 && pushed == 0) {
                Outcome.UpToDate
            } else {
                Outcome.Synced(pulled.applied, pushed)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: GitHubException) {
            failRecord(e.status, friendly(e, config), e.rateLimitReset)
        } catch (e: Exception) {
            failRecord(null, readable(e))
        }
    }

    /** 连通性测试：不写任何东西。返回 null 表示成功，否则是错误信息。 */
    suspend fun testConnection(): String? = withContext(Dispatchers.IO) {
        val config = settings.config() ?: return@withContext "还没配置仓库或 PAT"
        try {
            val client = clientFactory(config)
            val repo = client.getRepo()
            val default = repo.optString("default_branch").ifBlank { "main" }
            val canPush = repo.optJSONObject("permissions")?.optBoolean("push") ?: true
            if (!canPush) {
                return@withContext "能读到仓库，但 PAT 没有写权限；需要 Contents: Read and write"
            }
            val current = client.getRef(config.branch)
            val defaultSha = if (default == config.branch) current else client.getRef(default)
            val visibility = if (repo.optBoolean("private")) "私有" else "公开"
            when {
                current != null ->
                    "连通正常：${repo.optString("full_name")}，$visibility，分支 ${config.branch} 已就绪"
                defaultSha != null ->
                    "连通正常：默认分支是 $default；首次同步会创建 ${config.branch} 并接上现有提交"
                else ->
                    "连通正常：仓库是空的；首次同步会自动初始化"
            }
        } catch (e: GitHubException) {
            friendly(e, config)
        } catch (e: Exception) {
            readable(e)
        }
    }

    // ---------------------------------------------------------------- 拉取

    private data class PullResult(val applied: Int, val head: String?)

    private suspend fun pull(client: SyncClient, start: Head): PullResult {
        if (start.pullFirst) store.setKv(KEY_ETAG, null)
        // 304 不计配额：head 用上轮缓存的 sync.head，不必再发 ref 请求。
        if (start.notModified) return PullResult(0, start.sha)

        val head = start.sha
        val etag = if (start.pullFirst) null else start.etag
        val snapshot = client.getTree(client.getCommitTreeSha(head))

        // 仓库大到 GitHub 截断 tree 时，条目列表是不完整的：
        // 既不能据此判断"远端删了哪些文件"，也数不清变更，直接走 zipball 全量。
        if (snapshot.truncated) {
            val (applied, unreadable) = importZipball(client, head)
            store.setKv(KEY_HEAD, head)
            store.setKv(KEY_ETAG, etagIfComplete(unreadable == 0, etag))
            return PullResult(applied, head)
        }

        val remote = snapshot.entries
            .filter { GitHubClient.isItemPath(it.path) || it.path == FolderFile.PATH }
            .associate { it.path to it.sha }

        val known = store.remoteBlobs()
        val changed = remote.filter { (path, sha) -> known[path] != sha }
        var applied = 0

        // 解析失败的远端条目：既不写进 remoteBlobs，也不确认这一轮的 etag。
        var unreadable = 0
        // null = 这一轮不确认哪些 blob 已经同步过（保持原样，下次重试）
        var confirmedBlobs: Map<String, String>? = remote

        if (remote.isNotEmpty() && (known.isEmpty() || changed.size > ZIPBALL_THRESHOLD)) {
            // 首次全量 / 另一台设备刚导入一大批：1 个请求拿全量，
            // 而不是 N 次 getBlob（N 大时直接撞 5000/h 主限额）。
            val result = importZipball(client, head)
            applied = result.first
            unreadable = result.second
            // zipball 不告诉我们哪个文件坏了，整轮只能不确认
            if (unreadable > 0) confirmedBlobs = null
        } else {
            val bad = mutableSetOf<String>()
            for ((path, sha) in changed) {
                val text = client.getBlobText(sha)
                if (path == FolderFile.PATH) {
                    // 收藏夹注册表：与书签同规则逐条 LWW，本地未推送的改动不被覆盖。
                    // 解析失败和坏条目一样不能确认 etag，否则注册表损坏会永久静默。
                    when (applyRemoteFolderFile(text)) {
                        null -> bad += path
                        true -> applied++
                        false -> {}
                    }
                } else {
                    val item = runCatching { Item.fromJson(text) }.getOrNull()
                    if (item == null) {
                        // 坏 JSON（别的客户端写坏/半截写入）不能当成"已同步"：
                        // 记进 remoteBlobs 的话，下次它的 sha 就是 known，这条在这台设备上
                        // 永远不再重试 = 静默丢失。留空让下一次同步重新拉它。
                        bad += path
                        continue
                    }
                    when (applyRemote(item, sha)) {
                        ApplyOutcome.APPLIED -> applied++
                        ApplyOutcome.UNCHANGED -> {}
                        ApplyOutcome.RETRY -> bad += path
                    }
                }
            }
            unreadable = bad.size
            // 读不懂的 path 不进 known（下次仍是 changed）
            confirmedBlobs = remote - bad
        }

        // 远端消失（被别的设备硬删）→ 本地跟着删，但保留未推送的改动。
        // 只在 tree 完整时做；truncated 分支已经在上面提前返回了。
        val gone = known.keys - remote.keys
        if (gone.isNotEmpty()) {
            store.deleteLocalIfClean(gone.mapNotNull { it.idFromPath() })
        }

        confirmedBlobs?.let { store.replaceRemoteBlobs(it) }
        store.setKv(KEY_HEAD, head)
        store.setKv(KEY_ETAG, etagIfComplete(unreadable == 0, etag))
        return PullResult(applied, head)
    }

    /**
     * 这一轮有读不懂的远端条目时**不确认 etag**，下次同步才会真的重拉一次。
     *
     * 只在 known 里剔除那个 path 是不够的：下一次请求带的是同一个 etag，GitHub 直接
     * 304，连 tree 都不读，坏条目就再也修不回来了。代价是每轮多一次 ref + tree 读
     * （不产生 commit，不烧内容创建配额），换来"远端修好之后条目自己回来"。
     */
    private fun etagIfComplete(complete: Boolean, etag: String?): String? =
        if (complete) etag else null

    /**
     * 合并一条远端条目（ADR 0010）。
     *
     * 内容仍然整条 LWW；状态（收藏/已读/笔记/高亮）逐字段 LWW。
     * 本地状态字段更新时保留本地值并标脏，下一次推送把本地状态带上去。
     */
    private enum class ApplyOutcome { APPLIED, UNCHANGED, RETRY }

    private suspend fun applyRemote(item: Item, blobSha: String): ApplyOutcome {
        // 拉取合并是“读-算-写”。用 rev 条件写重试：如果期间用户又编辑了条目，
        // 本次写入失败，重新读取并合并，而不是把新改动覆盖掉。
        repeat(MAX_MERGE_ATTEMPTS) {
            val local = store.get(item.id)
            if (local == null) {
                if (store.upsertIfVersion(item, expectedRev = null, dirty = item.sourceRepaired, blobSha = blobSha)) {
                    return ApplyOutcome.APPLIED
                }
                return@repeat
            }
            val merged = mergeRemote(local, item)
            if (!merged.changed && local.dirty == merged.dirty) return ApplyOutcome.UNCHANGED
            if (store.upsertIfVersion(merged.item, local.rev, merged.dirty, blobSha)) {
                return ApplyOutcome.APPLIED
            }
        }
        return ApplyOutcome.RETRY
    }

    private data class MergeResult(val item: Item, val dirty: Boolean, val changed: Boolean)

    private fun mergeRemote(local: Item, remote: Item): MergeResult {
        val mergedState = local.state.merge(remote.state)
        val contentRemoteWins = remoteWins(local, remote)
        // 远端墓碑赢了删除，但本机仍保留条目正文（回收站恢复/撤销时还要用）。
        // 墓碑序列化仍然是 minimalTombstone，不会把正文推回仓库。
        val tombstoneWins = contentRemoteWins && remote.deleted
        val base = if (contentRemoteWins) remote else local
        val localStateWins = !tombstoneWins && mergedState != remote.state
        val merged = if (tombstoneWins) {
            base.copy(
                url = if (local.deleted) base.url else local.url,
                title = local.title ?: base.title,
                excerpt = local.excerpt ?: base.excerpt,
                cover = local.cover ?: base.cover,
                favicon = local.favicon ?: base.favicon,
                tags = if (local.tags.isNotEmpty()) local.tags else base.tags,
                collections = if (local.collections.isNotEmpty()) local.collections else base.collections,
                rawJson = if (!local.deleted && local.rawJson.isNotBlank()) local.rawJson else base.rawJson,
                state = mergedState,
                linkHealth = local.linkHealth,
                linkCheckedAt = local.linkCheckedAt,
                linkCode = local.linkCode,
            )
        } else {
            base.copy(
                state = mergedState,
                linkHealth = local.linkHealth,
                linkCheckedAt = local.linkCheckedAt,
                linkCode = local.linkCode,
            )
        }
        val same = local.updatedAt == merged.updatedAt && local.deleted == merged.deleted &&
            local.toJson() == merged.toJson()
        val dirty = when {
            tombstoneWins -> false
            // 本地有未推送内容：远端内容赢了就清 dirty，否则继续推。
            local.dirty -> !contentRemoteWins || localStateWins
            // 本地状态比远端新：需要把状态推上去。
            localStateWins -> true
            // 本地内容更新（例如时钟偏移导致远端反而旧）：保留本地并推。
            !contentRemoteWins && local.updatedAt != remote.updatedAt -> true
            else -> remote.sourceRepaired
        }
        return MergeResult(merged, dirty, !same)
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
     * 返回：null = 文件不可解析；true/false = 是否真的改动了本地。
     */
    private suspend fun applyRemoteFolderFile(text: String): Boolean? {
        val file = FolderFile.fromJson(text) ?: return null
        var applied = false
        var retry = false
        for (remote in file.folders) {
            var done = false
            var tries = 0
            while (!done && tries < MAX_MERGE_ATTEMPTS) {
                tries++
                val local = store.folder(remote.id)
                val accept = when {
                    local == null -> true
                    // 与条目同理：比序列化结果，避免重复覆盖
                    !local.dirty ->
                        !(local.updatedAt == remote.updatedAt && local.toJson() == remote.toJson())
                    else -> remoteWinsFolder(local, remote)
                }
                if (!accept) {
                    done = true
                    continue
                }
                if (store.upsertFolderIfVersion(remote, local?.rev, dirty = false)) {
                    applied = true
                    done = true
                }
            }
            if (!done) retry = true
        }
        return if (retry) null else applied
    }

    private fun remoteWinsFolder(local: Folder, remote: Folder): Boolean {
        val l = parseInstant(local.updatedAt)
        val r = parseInstant(remote.updatedAt)
        if (l != null && r != null && l != r) return r.isAfter(l)
        if (local.updatedAt != remote.updatedAt) return remote.updatedAt > local.updatedAt
        return false
    }

    // ---------------------------------------------------------------- 推送

    private data class Head(
        val sha: String,
        /** 空仓库刚初始化：本地所有条目都要推，而不是只推 dirty。 */
        val fullPush: Boolean = false,
        /** 分支刚从一个已有分支接出来：先拉一次，别让新分支上的历史变成"远端有本地无"。 */
        val pullFirst: Boolean = false,
        /** 本次 ref 响应的 etag（304 时沿用旧值，无需再请求）。 */
        val etag: String? = null,
        /** 条件请求命中 304：远端自上次以来无变化，直接用缓存的 head。 */
        val notModified: Boolean = false,
    )

    private suspend fun push(
        client: SyncClient,
        config: GitHubConfig,
        initialHead: String,
        forceFullPush: Boolean,
    ): Int {
        var head = initialHead
        var fullPush = forceFullPush
        var attempt = 0
        while (true) {
            val dirty = if (fullPush) store.all() else store.dirty()
            val allFolders = store.allFolders()
            val pushFolders = fullPush || store.hasDirtyFolders()
            if (dirty.isEmpty() && !pushFolders) return 0

            val files = LinkedHashMap<String, String>()
            dirty.forEach { files[Canonicalizer.repoPathFor(it.id)] = it.toJson() }
            if (pushFolders) {
                files[FolderFile.PATH] = FolderFile.of(allFolders).toJson()
            }
            val itemCount = dirty.size

            try {
                val newTree = client.createTree(
                    baseTree = client.getCommitTreeSha(head),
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
                    parents = listOf(head),
                )
                client.updateRef(commit)

                // 取一次新树拿到每个文件的 blob sha：
                // 否则下次拉取会把自己刚推上去的内容当成"远端变化"再下回来一遍。
                val snapshot = client.getTree(newTree)
                val idToSha = if (!snapshot.truncated) {
                    snapshot.entries
                        .filter { GitHubClient.isItemPath(it.path) }
                        .mapNotNull { entry ->
                            val id = entry.path.idFromPath() ?: return@mapNotNull null
                            if (dirty.any { it.id == id }) id to entry.sha else null
                        }
                        .toMap()
                } else {
                    // 极端大的仓库拿不到完整 tree；先清 dirty，下次拉取再校正 sha。
                    dirty.associate { it.id to "" }
                }

                // 只清 rev 仍与推送快照一致的 dirty：推送期间用户刚做的编辑要留下来。
                val cleanMarks = dirty.map { pushed ->
                    CleanItem(pushed.id, pushed.rev, idToSha[pushed.id] ?: "")
                }
                store.markClean(cleanMarks)
                if (pushFolders) {
                    store.markFoldersClean(
                        allFolders.map { CleanFolder(it.id, it.rev) },
                        snapshot.entries.firstOrNull { it.path == FolderFile.PATH }?.sha,
                    )
                }
                store.setKv(KEY_HEAD, commit)
                store.setKv(KEY_ETAG, null)     // head 变了，旧 etag 作废
                // 只有收藏夹变化时也要让上层知道"确实推了东西"，否则会被误报为"已是最新"。
                return itemCount + if (pushFolders) 1 else 0
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: GitHubException) {
                // 另一台设备在这期间推过 → ref 非快进，重读 head 再试
                if (!e.isConflict || ++attempt >= MAX_PUSH_ATTEMPTS) throw e
                // 关键：重试前先拉一次。`collections.json` 是整文件覆盖，
                // 只重读 head 而不合并远端注册表，会把另一台设备刚建的收藏夹冲掉。
                store.setKv(KEY_ETAG, null)
                val freshResp = tryHead(client, etag = null)
                val fresh = (freshResp?.result as? RefResult.Ok)
                    ?.let { Head(it.sha, etag = freshResp.etag) }
                    ?: ensureHead(client, config)
                val merged = try {
                    pull(client, fresh)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
                head = merged?.head ?: fresh.sha
                fullPush = false
                delay(300L shl attempt)
            }
        }
    }

    /**
     * 拿到一个可用的 head：正常分支直接返回；空仓库用 Contents API 建首个 commit；
     * 有提交但配置的分支不存在时，从默认分支接一个 ref 出来。
     */
    private fun ensureHead(client: SyncClient, config: GitHubConfig): Head {
        client.getRef(config.branch)?.let { return Head(it) }

        val repo = client.getRepo()
        val canPush = repo.optJSONObject("permissions")?.optBoolean("push") ?: true
        if (!canPush) {
            throw GitHubException(
                403,
                null,
                "PAT 只有读权限，无法初始化仓库；需要 Contents: Read and write",
            )
        }

        val default = repo.optString("default_branch").ifBlank { "main" }
        if (default != config.branch) {
            client.getRef(default)?.let { sha ->
                // 分支不存在但仓库有历史：从默认分支接一个同名 ref，不产生额外 commit。
                client.createRef(config.branch, sha)
                return Head(sha, pullFirst = true)
            }
        }

        // 空仓库：Contents API 是唯一能写"第一个 commit"的入口。
        val bootstrapBranch = default.ifBlank { config.branch }
        val sha = client.createInitialCommit(
            branch = bootstrapBranch,
            path = "README.md",
            content = "# XFlow data\n\nThis repository is managed by XFlow.\n",
        )
        if (bootstrapBranch != config.branch) {
            client.createRef(config.branch, sha)
        }
        return Head(sha, fullPush = true)
    }

    /**
     * 读 head 并带上 etag：条件请求 304 时不消耗配额、也不再多发一次 ref 请求，
     * head 直接用上一轮缓存的 `sync.head`。
     */
    private suspend fun resolveHead(client: SyncClient, config: GitHubConfig): Head {
        val resp = tryHead(client, store.kv(KEY_ETAG)) ?: return ensureHead(client, config)
        return when (val result = resp.result) {
            is RefResult.Ok -> Head(result.sha, etag = resp.etag)
            RefResult.NotModified -> {
                val cached = store.kv(KEY_HEAD)
                if (!cached.isNullOrBlank()) {
                    Head(cached, etag = resp.etag, notModified = true)
                } else {
                    val full = tryHead(client, etag = null)
                    (full?.result as? RefResult.Ok)
                        ?.let { Head(it.sha, etag = full.etag) }
                        ?: ensureHead(client, config)
                }
            }
        }
    }

    private fun tryHead(client: SyncClient, etag: String?): RefResponse? =
        try {
            client.getRefHead(etag)
        } catch (e: GitHubException) {
            // 404 = 分支不存在；409/422-empty = 空仓库。都交给 ensureHead 处理。
            if (e.status == 404 || e.isEmptyRepo) null else throw e
        }

    // ---------------------------------------------------------------- 墓碑清理

    /**
     * 手动清理墓碑：从仓库里**真正删掉**这些文件（ADR D6 的补充决定）。
     *
     * 仍然不做自动 GC：没有服务端就无法判定“所有设备都已经看到这条删除”。
     * 把判断权交给用户，同时用两个条件把风险压到最低：
     *  - 只清 `dirty = 0` 的墓碑（否则下次推送会把它重新建出来）
     *  - 只清比 [olderThanDays] 更早的（时间窗足够长，
     *    "另一台设备还有未推送改动"的窗口基本不可能还在）
     */
    suspend fun purgeDeleted(olderThanDays: Int = DEFAULT_PURGE_DAYS): Outcome =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                val config = settings.config()
                    ?: return@withContext failRecord(null, "还没配置仓库或 PAT")
                val cutoff = Instant.now().minus(olderThanDays.toLong(), ChronoUnit.DAYS).toString()
                val tombstones = store.deletedOlderThan(cutoff)
                purgeTombstonesLocked(config, tombstones, "older than ${olderThanDays}d")
            }
        }

    /**
     * 回收站里选中的墓碑彻底删除（不检查年龄，但只删已同步的 `dirty = 0`）。
     *
     * 未推送的墓碑不能在远端删：下次拉取会把远端文件带回来。
     */
    suspend fun purgeDeletedByIds(items: List<Item>): Outcome =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                val config = settings.config()
                    ?: return@withContext failRecord(null, "还没配置仓库或 PAT")
                val tombstones = items.filter { it.deleted && !it.dirty }
                if (tombstones.isEmpty()) {
                    return@withContext failRecord(null, "选中的删除还没同步，先点一次同步再彻底删除")
                }
                purgeTombstonesLocked(config, tombstones, "from recycle bin")
            }
        }

    private suspend fun purgeTombstonesLocked(
        config: GitHubConfig,
        tombstones: List<Item>,
        label: String,
    ): Outcome {
        if (tombstones.isEmpty()) return Outcome.UpToDate
        return try {
            val purged = pushDeletions(clientFactory(config), tombstones, label)
            if (purged > 0) {
                store.deleteLocal(tombstones.map { it.id })
                val at = Item.nowIso()
                settings.lastSyncAt = at
                settings.lastSyncRecord = SyncRecord(at, ok = true, pushed = purged)
            }
            Outcome.Synced(0, purged)
        } catch (e: GitHubException) {
            failRecord(e.status, friendly(e, config), e.rateLimitReset)
        } catch (e: Exception) {
            failRecord(null, readable(e))
        }
    }

    private suspend fun pushDeletions(
        client: SyncClient,
        tombstones: List<Item>,
        label: String,
    ): Int {
        // content == null 在 Git 树里表示删除该路径
        val deletions: Map<String, String?> = tombstones.associate { tombstone ->
            Canonicalizer.repoPathFor(tombstone.id) to null
        }
        var attempt = 0
        while (true) {
            try {
                val head = (tryHead(client, etag = null)?.result as? RefResult.Ok)?.sha
                    ?: return 0 // 空仓库，无文件可删
                val newTree = client.createTree(client.getCommitTreeSha(head), deletions)
                val commit = client.createCommit(
                    "xflow: purge ${deletions.size} tombstone(s) $label",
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

    /**
     * 从 git 历史恢复一条只剩墓碑的条目。
     *
     * 墓碑只保留最小字段，远端正文已丢；但 git 历史里还有删除前那版 blob。
     * 查 path 最近几个 commit，跳过墓碑，取第一个可解析的正文。
     */
    suspend fun restoreFromHistory(id: String): Outcome =
        syncMutex.withLock {
            withContext(Dispatchers.IO) {
                val config = settings.config()
                    ?: return@withContext failRecord(null, "还没配置仓库或 PAT")
                val client = clientFactory(config)
                try {
                    val path = Canonicalizer.repoPathFor(id)
                    val commits = client.getCommitsForPath(path, limit = 10)
                    if (commits.isEmpty()) {
                        return@withContext failRecord(null, "仓库里没有这条的历史")
                    }
                    for (sha in commits) {
                        val text = runCatching { client.getFileAtRef(path, sha) }.getOrNull()
                            ?: continue
                        val item = runCatching { Item.fromJson(text) }.getOrNull() ?: continue
                        if (item.deleted) continue
                        val local = store.get(item.id)
                        store.upsert(
                            item.copy(
                                deleted = false,
                                updatedAt = Item.nowIso(),
                                linkHealth = local?.linkHealth ?: item.linkHealth,
                                linkCheckedAt = local?.linkCheckedAt,
                                linkCode = local?.linkCode,
                            ),
                            dirty = true,
                        )
                        val at = Item.nowIso()
                        settings.lastSyncAt = at
                        settings.lastSyncRecord = SyncRecord(at, ok = true, pulled = 1)
                        return@withContext Outcome.Synced(1, 0)
                    }
                    failRecord(null, "历史里没有找到完整版本（可能删除前就没存过正文）")
                } catch (e: GitHubException) {
                    failRecord(e.status, friendly(e, config), e.rateLimitReset)
                } catch (e: Exception) {
                    failRecord(null, readable(e))
                }
            }
        }

    // ---------------------------------------------------------------- 首次全量

    /** @return (成功合并的条数, 读不懂的条目数) */
    private suspend fun importZipball(client: SyncClient, ref: String): Pair<Int, Int> {
        var n = 0
        var unreadable = 0
        client.downloadZipball(ref).use { zip: ZipInputStream ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    // zipball 里的路径带仓库根目录前缀，只比文件名
                    if (entry.name.substringAfterLast('/') == FolderFile.PATH) {
                        val folderResult = applyRemoteFolderFile(String(zip.readBytes(), Charsets.UTF_8))
                        if (folderResult == null) unreadable++ else if (folderResult) n++
                    } else if (GitHubClient.isItemPath(entry.name)) {
                        val text = String(zip.readBytes(), Charsets.UTF_8)
                        val item = runCatching { Item.fromJson(text) }.getOrNull()
                        // 走统一的合并逻辑：本地有未推送改动时不能被全量倒入覆盖
                        if (item == null) {
                            unreadable++
                        } else {
                            when (applyRemote(item, blobSha = "")) {
                                ApplyOutcome.APPLIED -> n++
                                ApplyOutcome.UNCHANGED -> {}
                                ApplyOutcome.RETRY -> unreadable++
                            }
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        return n to unreadable
    }

    private fun parseInstant(s: String): Instant? = runCatching { Instant.parse(s) }.getOrNull()

    private fun String.idFromPath(): String? =
        substringAfterLast('/').removeSuffix(".json").takeIf { it.length == 12 }

    private fun failRecord(status: Int?, message: String, rateLimitReset: Long? = null): Outcome.Failure {
        settings.lastSyncRecord = SyncRecord(
            at = Item.nowIso(),
            ok = false,
            message = message,
            status = status,
            rateLimitReset = rateLimitReset,
        )
        return Outcome.Failure(message, status, rateLimitReset)
    }

    private fun readable(e: Exception): String =
        if (e is IOException) "网络不可用：${e.message ?: "连接失败"}" else e.message ?: e.toString()

    private fun friendly(e: GitHubException, config: GitHubConfig): String = when {
        e.status == 404 ->
            "仓库或分支不存在：${config.owner}/${config.repo}@${config.branch}"
        e.status == 401 ->
            "PAT 无效或已过期，请在设置里更新"
        else -> e.message ?: "GitHub API ${e.status}"
    }

    companion object {
        private const val KEY_HEAD = "sync.head"
        private const val KEY_ETAG = "sync.etag"
        private const val MAX_PUSH_ATTEMPTS = 5
        private const val MAX_MERGE_ATTEMPTS = 5

        /**
         * 变更文件超过这个数就改用 zipball。
         * 一次推送最多 1 个 commit，但一次拉取是 N 个 blob 请求；
         * 另一台设备导入 5000 条时逐条拉会打满主限额。
         */
        private const val ZIPBALL_THRESHOLD = 20

        /** 墓碑默认保留 30 天。 */
        const val DEFAULT_PURGE_DAYS = 30
    }
}
