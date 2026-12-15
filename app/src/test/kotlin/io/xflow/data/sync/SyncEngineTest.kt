package io.xflow.data.sync

import io.xflow.data.Canonicalizer
import io.xflow.data.Folder
import io.xflow.data.FolderFile
import io.xflow.data.Item
import io.xflow.data.SyncRecord
import io.xflow.data.net.GitHubConfig
import io.xflow.data.net.GitHubException
import io.xflow.data.net.RefResponse
import io.xflow.data.net.RefResult
import io.xflow.data.meta.LinkHealth
import io.xflow.data.net.TreeEntry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `SyncEngine` 的端到端契约（纯 JVM，无 Android / 无网络）：
 *
 *  - 空仓库必须先用 Contents API 初始化，不能直接 tree/commit/PATCH；
 *  - 分支不存在时从默认分支接 ref，并先拉再推；
 *  - 大增量用 1 次 zipball，而不是 N 次 blob；
 *  - tree 被截断时绝不能据此删本地；
 *  - 422 重试前必须重新拉取，否则 `collections.json` 会覆盖另一台设备的收藏夹；
 *  - LWW 平局按 device 决胜，且失败/成功都写 `lastSyncRecord`。
 */
class SyncEngineTest {

    private val store = FakeStore()
    private val settings = FakeSettings()
    private lateinit var git: FakeGit
    private lateinit var engine: SyncEngine

    @Before
    fun setUp() {
        git = FakeGit("main")
        engine = SyncEngine(store, settings) { git }
    }

    @Test
    fun `empty repo bootstraps then pushes all local items and folders`() = runBlocking {
        val item = item("aaaaaaaaaaaa", "Alpha")
        store.items[item.id] = item
        val folder = Folder.create("测试")
        store.folders[folder.id] = folder.copy(dirty = true)

        val outcome = engine.sync()

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        assertEquals("空仓库必须先用 Contents API 建初始 commit", 1, git.initialCommits)
        assertNotNull(git.content(Canonicalizer.repoPathFor(item.id)))
        assertNotNull(git.content(FolderFile.PATH))
        assertFalse(store.items[item.id]!!.dirty)
        assertFalse(store.folders[folder.id]!!.dirty)
        assertTrue(settings.lastSyncRecord!!.ok)
    }

    @Test
    fun `large delta uses one zipball instead of N blob requests`() = runBlocking {
        val remote = (1..60).map { item("%012x".format(it), "T$it", dirty = false) }
        git.seed(remote.associate { Canonicalizer.repoPathFor(it.id) to it.toJson() })
        // 非空 known：走"增量"分支，但变更数超过阈值必须切 zipball。
        store.remote[Canonicalizer.repoPathFor(remote.first().id)] = "stale-sha"

        val outcome = engine.sync()

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        assertEquals("一次 zipball 拿全量", 1, git.zipballReads)
        assertEquals("不能逐条 getBlob", 0, git.blobReads)
        assertEquals(60, store.items.size)
    }

    @Test
    fun `truncated tree never deletes local items`() = runBlocking {
        val remote = item("bbbbbbbbbbbb", "Remote")
        git.seed(mapOf(Canonicalizer.repoPathFor(remote.id) to remote.toJson()))
        val local = item("cccccccccccc", "Local", dirty = false)
        store.items[local.id] = local
        store.remote[Canonicalizer.repoPathFor(local.id)] = "local-sha"
        git.truncated = true

        engine.sync()

        assertNotNull("tree 不完整时不能走 gone 删除", store.items[local.id])
        assertEquals(1, git.zipballReads)
    }

    @Test
    fun `422 retry re-pulls and keeps concurrent folder changes`() = runBlocking {
        val local = Folder.create("Local")
        store.folders[local.id] = local.copy(dirty = true)
        git.seed(emptyMap())

        val remoteFolder = Folder.create("Remote")
        git.failNextUpdateRef = true
        git.beforeUpdateRef = {
            git.externalPush(
                mapOf(
                    FolderFile.PATH to FolderFile.of(listOf(remoteFolder)).toJson(),
                ),
            )
        }

        val outcome = engine.sync()

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        val file = git.folderFile()!!
        assertTrue("本地新建的收藏夹不能丢", file.folders.any { it.id == local.id })
        assertTrue("另一台设备并发新建的收藏夹也不能被旧快照覆盖", file.folders.any { it.id == remoteFolder.id })
    }

    @Test
    fun `LWW tie is decided by device and clears local dirty`() = runBlocking {
        val at = "2026-01-01T00:00:00Z"
        val remote = item("dddddddddddd", "Remote", updatedAt = at, device = "android-z", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(remote.id) to remote.toJson()))
        store.items[remote.id] = item(
            id = remote.id,
            title = "Local",
            updatedAt = at,
            device = "android-a",
        )

        engine.sync()

        assertEquals("device 字典序大的赢", "Remote", store.items[remote.id]!!.title)
        assertFalse("远端赢后本地改动必须被清掉", store.items[remote.id]!!.dirty)
    }

    @Test
    fun `missing branch is created from the default branch and pulled before pushing`() = runBlocking {
        val remote = item("eeeeeeeeeeee", "Remote", dirty = false)
        settings.configured = GitHubConfig("me", "repo", "xflow", "tok")
        val branchGit = FakeGit("xflow")
        branchGit.seed(
            mapOf(Canonicalizer.repoPathFor(remote.id) to remote.toJson()),
            branch = "main",
        )
        val branchEngine = SyncEngine(store, settings) { branchGit }

        branchEngine.sync()

        assertEquals(1, branchGit.createdRefs)
        assertEquals("不能给已有历史的仓库再建一个初始 commit", 0, branchGit.initialCommits)
        assertNotNull("接上新分支后要先拉取默认分支的历史", store.items[remote.id])
    }

    @Test
    fun `an unparseable remote blob stays pending instead of being marked as synced`() = runBlocking {
        val good = item("111111111111", "Good", dirty = false)
        val goodPath = Canonicalizer.repoPathFor(good.id)
        val badId = "222222222222"
        val badPath = Canonicalizer.repoPathFor(badId)

        git.seed(mapOf(goodPath to good.toJson(), badPath to "{ 半截写入"))
        // 非空 known → 走逐 blob 的增量分支，而不是 zipball
        store.remote[goodPath] = "blob-good"

        engine.sync()

        assertNull("坏 JSON 不能变成条目", store.items[badId])
        assertNull("坏 blob 不能被记成已知，否则以后不会再重试", store.remote[badPath])
        assertNull("有读不懂的条目时不确认 etag，否则 304 会把重试也挡掉", store.kv["sync.etag"])

        // 远端修好（比如别的设备重写了这个文件）之后，下一次同步要把条目补回来
        val fixed = item(badId, "Repaired", dirty = false)
        git.seed(mapOf(badPath to fixed.toJson()))
        engine.sync()

        assertEquals("Repaired", store.items[badId]?.title)
        assertNotNull("读完了就正常确认 etag", store.kv["sync.etag"])
    }

    @Test
    fun `304 short-circuits pull and still records success`() = runBlocking {
        val item = item("ffffffffffff", "Alpha")
        store.items[item.id] = item
        engine.sync()

        // 模拟上一次同步留下的 etag：下一次条件请求应命中 304。
        store.kv["sync.etag"] = git.etag
        git.refReads = 0
        val treeReadsBefore = git.treeReads
        val commitsBefore = git.commits.size

        val outcome = engine.sync()

        assertEquals(SyncEngine.Outcome.UpToDate, outcome)
        assertEquals("304 时不能读 tree", treeReadsBefore, git.treeReads)
        assertEquals("无改动不能产生 commit", commitsBefore, git.commits.size)
        assertEquals("304 时只发一次条件 ref 请求，不能先做一次无条件 GET", 1, git.refReads)
        assertTrue(settings.lastSyncRecord!!.ok)
    }

    @Test
    fun `concurrent edit during push stays dirty for the next round`() = runBlocking {
        val id = "abababababab"
        store.items[id] = item(id, "Original", dirty = true)
        git.duringUpdateRef = {
            val current = store.items[id]!!
            store.items[id] = current.copy(title = "Edited during push", dirty = true, rev = current.rev + 1)
        }

        engine.sync()

        assertEquals("推送期间的编辑不能被 markClean 覆盖", "Edited during push", store.items[id]!!.title)
        assertTrue("推送快照之后的新改动必须保留 dirty", store.items[id]!!.dirty)
    }

    @Test
    fun `remote tombstone keeps local content for recycle bin restore`() = runBlocking {
        val id = "cdcdcdcdcdcd"
        val local = item(id, "Local full title", updatedAt = "2026-01-01T00:00:00Z", dirty = false)
            .copy(tags = listOf("tag"), collections = listOf("folder"), excerpt = "desc")
        store.items[id] = local
        val tombstone = local.copy(deleted = true, updatedAt = "2026-01-02T00:00:00Z", device = "android-z")
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to tombstone.toJson()))

        engine.sync()

        val after = store.items[id]!!
        assertTrue("远端墓碑的删除语义仍要赢", after.deleted)
        assertEquals("本机保留标题供恢复", "Local full title", after.title)
        assertEquals(listOf("tag"), after.tags)
        assertEquals(listOf("folder"), after.collections)
        assertFalse("墓碑赢了就不该再产生一次空 commit", after.dirty)
    }

    @Test
    fun `unparseable collections json is not confirmed as synced`() = runBlocking {
        val good = item("efefefefefef", "Good", dirty = false)
        val goodPath = Canonicalizer.repoPathFor(good.id)
        git.seed(mapOf(goodPath to good.toJson(), FolderFile.PATH to "{ broken"))
        store.remote[goodPath] = "stale"

        engine.sync()

        assertNull("坏注册表不能确认 etag", store.kv["sync.etag"])
        assertNull("坏注册表不能写进 remoteBlobs", store.remote[FolderFile.PATH])
    }

    @Test
    fun `state edits survive a concurrent content update`() = runBlocking {
        val id = "aaaaaaaaaaaa"
        val remote = item(id, "Remote title", updatedAt = "2026-01-02T00:00:00Z", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to remote.toJson()))
        val local = item(id, "Local title", updatedAt = "2026-01-01T00:00:00Z", dirty = false)
            .copy(state = io.xflow.data.ItemState().withFavorite(
                value = true,
                at = "2026-01-03T00:00:00Z",
                device = "android-test-a",
            ))
        store.items[id] = local

        engine.sync()

        assertEquals("内容按 updatedAt 取远端", "Remote title", store.items[id]!!.title)
        assertTrue("本地较新的 favorite 不能被整条 LWW 冲掉", store.items[id]!!.state.isFavorite)
        val pushed = git.content(Canonicalizer.repoPathFor(id)).orEmpty()
        assertTrue("favorite 需要被推回仓库", pushed.contains("\"favorite\""))
    }

    @Test
    fun `sync preserves the local link health status`() = runBlocking {
        val id = "aaaaaaaaaaaa"
        val remote = item(id, "Remote", updatedAt = "2026-01-02T00:00:00Z", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to remote.toJson()))
        store.items[id] = item(id, "Local", updatedAt = "2026-01-01T00:00:00Z", dirty = false)
            .copy(
                linkHealth = LinkHealth.BROKEN.code,
                linkCheckedAt = "2026-01-03T00:00:00Z",
                linkCode = 404,
            )

        engine.sync()

        assertEquals(LinkHealth.BROKEN.code, store.items[id]!!.linkHealth)
        assertEquals(404, store.items[id]!!.linkCode)
    }

    @Test
    fun `restoreFromHistory recovers the content commit before the tombstone`() = runBlocking {
        val id = "aaaaaaaaaaaa"
        val content = item(id, "Full title", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to content.toJson()))
        val tombstone = content.copy(deleted = true, updatedAt = "2026-01-02T00:00:00Z")
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to tombstone.toJson()))
        store.items[id] = tombstone

        val outcome = engine.restoreFromHistory(id)

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        assertEquals("Full title", store.items[id]!!.title)
        assertFalse(store.items[id]!!.deleted)
        assertTrue(store.items[id]!!.dirty)
    }

    @Test
    fun `purgeDeletedByIds deletes the remote file and local tombstone`() = runBlocking {
        val id = "cccccccccccc"
        val content = item(id, "Doomed", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(id) to content.toJson()))
        val tombstone = content.copy(deleted = true, updatedAt = "2026-01-02T00:00:00Z")
        store.items[id] = tombstone

        val outcome = engine.purgeDeletedByIds(listOf(tombstone))

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        assertNull("远端文件必须删掉", git.content(Canonicalizer.repoPathFor(id)))
        assertNull("本地墓碑也要删掉", store.items[id])
    }

    @Test
    fun `rebuild clears local mirror then pulls the full remote`() = runBlocking {
        val remote = item("dddddddddddd", "Remote", dirty = false)
        git.seed(mapOf(Canonicalizer.repoPathFor(remote.id) to remote.toJson()))
        val local = item("eeeeeeeeeeee", "Local")
        store.items[local.id] = local

        val outcome = engine.rebuildFromRepo()

        assertTrue(outcome is SyncEngine.Outcome.Synced)
        assertNotNull("远端原有条目要回来", store.items[remote.id])
        assertNotNull("本地已推送的条目也要回来", store.items[local.id])
        assertFalse(store.items[local.id]!!.dirty)
    }

    @Test
    fun `failure records status and does not advance last success time`() = runBlocking {
        settings.configured = GitHubConfig("me", "repo", "main", "bad")
        git.repoError = GitHubException(
            status = 401,
            body = """{"message":"Bad credentials"}""",
            message = "PAT 无效或已过期",
        )

        val outcome = engine.sync()

        assertTrue(outcome is SyncEngine.Outcome.Failure)
        assertEquals(401, (outcome as SyncEngine.Outcome.Failure).status)
        assertEquals(401, settings.lastSyncRecord!!.status)
        assertFalse(settings.lastSyncRecord!!.ok)
        assertNull("失败不能推进 lastSyncAt", settings.lastSyncAt)
    }

    // ---------------------------------------------------------------- fakes

    private fun item(
        id: String,
        title: String,
        updatedAt: String = "2026-01-01T00:00:00Z",
        device: String = "android-test-a",
        dirty: Boolean = true,
    ): Item = Item(
        id = id,
        url = "https://example.com/$id",
        canonicalUrl = "https://example.com/$id",
        title = title,
        excerpt = null,
        cover = null,
        favicon = null,
        tags = emptyList(),
        collections = emptyList(),
        createdAt = updatedAt,
        updatedAt = updatedAt,
        deleted = false,
        source = "test",
        device = device,
        idAlgo = Canonicalizer.ID_ALGO,
        dirty = dirty,
        rawJson = "{}",
    )

    private class FakeSettings(
        var configured: GitHubConfig? = GitHubConfig("me", "repo", "main", "tok"),
        override var device: String = "android-test-a",
    ) : SyncSettings {
        override var lastSyncAt: String? = null
        override var lastSyncRecord: SyncRecord? = null
        override fun config(): GitHubConfig? = configured
    }

    private class FakeStore : SyncStore {
        val items = LinkedHashMap<String, Item>()
        val folders = LinkedHashMap<String, Folder>()
        val kv = mutableMapOf<String, String>()
        val remote = mutableMapOf<String, String>()

        override suspend fun kv(key: String): String? = kv[key]
        override suspend fun setKv(key: String, value: String?) {
            if (value == null) kv.remove(key) else kv[key] = value
        }

        override suspend fun remoteBlobs(): Map<String, String> = remote.toMap()
        override suspend fun replaceRemoteBlobs(paths: Map<String, String>) {
            remote.clear()
            remote.putAll(paths)
        }

        override suspend fun get(id: String): Item? = items[id]
        override suspend fun upsert(item: Item, dirty: Boolean, blobSha: String?) {
            val rev = (items[item.id]?.rev ?: 0L) + 1L
            items[item.id] = item.copy(dirty = dirty, rev = rev)
        }

        override suspend fun upsertIfVersion(
            item: Item,
            expectedRev: Long?,
            dirty: Boolean,
            blobSha: String?,
        ): Boolean {
            val existing = items[item.id]
            val same = if (expectedRev == null) existing == null else existing?.rev == expectedRev
            if (!same) return false
            items[item.id] = item.copy(dirty = dirty, rev = (expectedRev ?: 0L) + 1L)
            return true
        }

        override suspend fun all(): List<Item> = items.values.toList()
        override suspend fun dirty(): List<Item> = items.values.filter { it.dirty }

        override suspend fun markClean(marks: List<CleanItem>) {
            for (mark in marks) {
                val current = items[mark.id] ?: continue
                if (current.rev == mark.rev) items[mark.id] = current.copy(dirty = false)
                remote[Canonicalizer.repoPathFor(mark.id)] = mark.sha
            }
        }

        override suspend fun deleteLocalIfClean(ids: Collection<String>) {
            ids.forEach { id ->
                if (items[id]?.dirty == false) items.remove(id)
            }
        }

        override suspend fun deleteLocal(ids: Collection<String>) {
            ids.forEach(items::remove)
        }

        override suspend fun allFolders(): List<Folder> = folders.values.toList()
        override suspend fun folder(id: String): Folder? = folders[id]
        override suspend fun upsertFolder(folder: Folder, dirty: Boolean) {
            val rev = (folders[folder.id]?.rev ?: 0L) + 1L
            folders[folder.id] = folder.copy(dirty = dirty, rev = rev)
        }

        override suspend fun upsertFolderIfVersion(
            folder: Folder,
            expectedRev: Long?,
            dirty: Boolean,
        ): Boolean {
            val existing = folders[folder.id]
            val same = if (expectedRev == null) existing == null else existing?.rev == expectedRev
            if (!same) return false
            folders[folder.id] = folder.copy(dirty = dirty, rev = (expectedRev ?: 0L) + 1L)
            return true
        }

        override suspend fun hasDirtyFolders(): Boolean = folders.values.any { it.dirty }
        override suspend fun markFoldersClean(marks: List<CleanFolder>, collectionsSha: String?) {
            for (mark in marks) {
                val current = folders[mark.id] ?: continue
                if (current.rev == mark.rev) folders[mark.id] = current.copy(dirty = false)
            }
            if (collectionsSha != null) remote[FolderFile.PATH] = collectionsSha
        }

        override suspend fun deletedOlderThan(cutoffIso: String, limit: Int): List<Item> =
            items.values.filter { it.deleted && !it.dirty && it.updatedAt < cutoffIso }.take(limit)

        override suspend fun resetLocalMirror() {
            items.clear()
            folders.clear()
            remote.clear()
            kv.keys.removeAll { it.startsWith("sync.") }
        }
    }

    private class FakeGit(var branch: String = "main") : SyncClient {
        data class Commit(val tree: String, val parents: List<String>)

        val repoJson = JSONObject()
            .put("default_branch", "main")
            .put("private", true)
            .put("permissions", JSONObject().put("push", true))

        val branches = LinkedHashMap<String, String>()
        val commits = LinkedHashMap<String, Commit>()
        val trees = LinkedHashMap<String, LinkedHashMap<String, String>>()
        val blobs = LinkedHashMap<String, String>()

        var truncated = false
        var failNextUpdateRef = false
        var beforeUpdateRef: (() -> Unit)? = null
        var duringUpdateRef: (() -> Unit)? = null
        var refReads = 0
        var initialCommits = 0
        var createdRefs = 0
        var blobReads = 0
        var zipballReads = 0
        var treeReads = 0
        var etag = "etag-0"
        var repoError: GitHubException? = null

        private var seq = 0

        override fun getRepo(): JSONObject {
            repoError?.let { throw it }
            return repoJson
        }

        override fun getRefHead(etag: String?): RefResponse {
            refReads++
            val sha = branches[branch] ?: throw GitHubException(
                status = 409,
                body = """{"message":"Git Repository is empty."}""",
                message = "Git Repository is empty",
            )
            if (etag != null && etag == this.etag) return RefResponse(RefResult.NotModified, etag)
            return RefResponse(RefResult.Ok(sha), this.etag)
        }

        override fun getRef(branch: String): String? = branches[branch]

        override fun createRef(branch: String, sha: String) {
            branches[branch] = sha
            createdRefs++
            bumpEtag()
        }

        override fun createInitialCommit(branch: String, path: String, content: String): String {
            val tree = createTree(null, mapOf(path to content))
            val commit = createCommit("init", tree, emptyList())
            branches[branch] = commit
            initialCommits++
            bumpEtag()
            return commit
        }

        override fun getCommitTreeSha(commitSha: String): String =
            commits[commitSha]?.tree ?: error("unknown commit $commitSha")

        override fun getTree(treeSha: String): TreeSnapshot {
            treeReads++
            val map = trees[treeSha] ?: emptyMap()
            return TreeSnapshot(map.map { TreeEntry(it.key, it.value) }, truncated)
        }

        override fun getBlobText(sha: String): String {
            blobReads++
            return blobs[sha] ?: error("unknown blob $sha")
        }

        override fun createTree(baseTree: String?, files: Map<String, String?>): String {
            val map = baseTree?.let { trees[it] }?.toMutableMap() ?: LinkedHashMap()
            for ((path, content) in files) {
                if (content == null) {
                    map.remove(path)
                } else {
                    val sha = "blob-${seq++}"
                    blobs[sha] = content
                    map[path] = sha
                }
            }
            val treeSha = "tree-${seq++}"
            trees[treeSha] = LinkedHashMap(map)
            return treeSha
        }

        override fun createCommit(message: String, treeSha: String, parents: List<String>): String {
            val sha = "commit-${seq++}"
            commits[sha] = Commit(treeSha, parents)
            return sha
        }

        override fun updateRef(commitSha: String) {
            duringUpdateRef?.invoke()
            if (failNextUpdateRef) {
                failNextUpdateRef = false
                beforeUpdateRef?.invoke()
                beforeUpdateRef = null
                throw GitHubException(
                    status = 422,
                    body = """{"message":"Update is not a fast forward"}""",
                    message = "not a fast forward",
                )
            }
            val commit = commits[commitSha] ?: error("unknown commit $commitSha")
            val current = branches[branch]
            if (current != null && commit.parents.firstOrNull() != current) {
                throw GitHubException(
                    status = 422,
                    body = """{"message":"Update is not a fast forward"}""",
                    message = "not a fast forward",
                )
            }
            branches[branch] = commitSha
            bumpEtag()
        }

        override fun getCommitsForPath(path: String, limit: Int): List<String> =
            commits.keys.toList().asReversed().take(limit)

        override fun getFileAtRef(path: String, ref: String): String? {
            val commit = commits[ref] ?: return null
            val tree = trees[commit.tree] ?: return null
            val sha = tree[path] ?: return null
            return blobs[sha]
        }

        override fun downloadZipball(ref: String): ZipInputStream {
            zipballReads++
            val commit = commits[ref]
                ?: branches[ref]?.let { commits[it] }
                ?: error("unknown ref $ref")
            val tree = trees[commit.tree] ?: error("unknown tree")
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for ((path, sha) in tree) {
                    zip.putNextEntry(ZipEntry("me-repo-abc/$path"))
                    zip.write((blobs[sha] ?: "").toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            return ZipInputStream(ByteArrayInputStream(out.toByteArray()))
        }

        fun seed(files: Map<String, String>, branch: String = this.branch): String {
            val base = branches[branch]?.let { commits[it]?.tree }
            val tree = createTree(base, files)
            val commit = createCommit("seed", tree, listOfNotNull(branches[branch]))
            branches[branch] = commit
            bumpEtag()
            return commit
        }

        /** 模拟另一台设备提交：直接移动分支，不经过 updateRef 的 422 检查。 */
        fun externalPush(files: Map<String, String>, branch: String = this.branch): String {
            val base = branches[branch]
            val tree = createTree(base?.let { commits[it]?.tree }, files)
            val commit = createCommit("external", tree, listOfNotNull(base))
            branches[branch] = commit
            bumpEtag()
            return commit
        }

        fun content(path: String): String? {
            val head = branches[branch] ?: return null
            val tree = trees[commits[head]!!.tree] ?: return null
            val sha = tree[path] ?: return null
            return blobs[sha]
        }

        fun folderFile(): FolderFile? = content(FolderFile.PATH)?.let(FolderFile::fromJson)

        private fun bumpEtag() {
            etag = "etag-${seq++}"
        }
    }
}
