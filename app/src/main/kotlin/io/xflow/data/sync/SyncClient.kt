package io.xflow.data.sync

import io.xflow.data.net.RefResponse
import io.xflow.data.net.TreeEntry
import org.json.JSONObject
import java.util.zip.ZipInputStream

/** 一棵 Git tree 的快照。[truncated] 为 true 时条目列表不完整，禁止据此删除本地数据。 */
data class TreeSnapshot(val entries: List<TreeEntry>, val truncated: Boolean)

/**
 * `SyncEngine` 用到的 GitHub 能力。
 *
 * 生产实现是 `io.xflow.data.net.GitHubClient`；单测用内存假实现，
 * 这样 `SyncEngine` 的 bootstrap / 增量 / 422 重试都能在纯 JVM 里跑。
 */
interface SyncClient {
    fun getRepo(): JSONObject

    fun getRefHead(etag: String? = null): RefResponse

    /** 读某个分支的 head；分支不存在或仓库为空时返回 null（不抛异常）。 */
    fun getRef(branch: String): String?

    /** 用已有 commit 创建一个新分支（空仓库请用 [createInitialCommit]）。 */
    fun createRef(branch: String, sha: String)

    /**
     * 空仓库的第一次提交：通过 Contents API 写一个文件，绕过
     * "Git Data API 不能给空仓库建首个 commit / PATCH 不能建分支"的限制。
     */
    fun createInitialCommit(branch: String, path: String, content: String): String

    fun getCommitTreeSha(commitSha: String): String

    fun getTree(treeSha: String): TreeSnapshot

    fun getBlobText(sha: String): String

    fun createTree(baseTree: String?, files: Map<String, String?>): String

    fun createCommit(message: String, treeSha: String, parents: List<String>): String

    fun updateRef(commitSha: String)

    /** 全量快照：1 个请求拿整个分支，用于首次同步 / 大增量 / tree 被截断时。 */
    fun downloadZipball(ref: String): ZipInputStream

    /** 某个文件最近的提交（新→旧），用于从 git 历史恢复墓碑。 */
    fun getCommitsForPath(path: String, limit: Int = 5): List<String>

    /** 读某个 commit 上的文件内容；文件在该 commit 不存在时返回 null。 */
    fun getFileAtRef(path: String, ref: String): String?
}
