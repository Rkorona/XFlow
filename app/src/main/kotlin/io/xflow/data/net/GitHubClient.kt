package io.xflow.data.net

import io.xflow.data.sync.SyncClient
import io.xflow.data.sync.TreeSnapshot
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class GitHubConfig(
    val owner: String,
    val repo: String,
    val branch: String,
    val token: String,
)

class GitHubException(
    val status: Int,
    val body: String?,
    message: String,
    /** 403/429 限流时 GitHub 给出的恢复时间（epoch seconds）。 */
    val rateLimitReset: Long? = null,
) : Exception(message) {

    val isConflict: Boolean get() = status == 409 || status == 422
    val isAuth: Boolean get() = status == 401 || status == 403

    /** 409，或 422 + "Git Repository is empty"：仓库还没有任何 commit。 */
    val isEmptyRepo: Boolean
        get() = status == 409 ||
            (status == 422 && body.orEmpty().contains("empty", ignoreCase = true))

    companion object {
        fun from(
            status: Int,
            body: String?,
            hint: String? = null,
            rateLimitReset: Long? = null,
        ): GitHubException {
            val detail = runCatching { JSONObject(body.orEmpty()).optString("message") }
                .getOrNull()?.takeIf { it.isNotBlank() }
            val msg = buildString {
                append(hint ?: "GitHub API $status")
                if (detail != null) append(": ").append(detail)
            }
            return GitHubException(status, body, msg, rateLimitReset)
        }
    }
}

data class TreeEntry(val path: String, val sha: String)

sealed interface RefResult {
    data object NotModified : RefResult
    data class Ok(val sha: String) : RefResult
}

data class RefResponse(val result: RefResult, val etag: String?)

/**
 * GitHub REST 客户端，只实现 ADR 0002 / D5 需要的那些端点。
 *
 * 不引第三方 GitHub SDK：这里只需要 7 个调用，且必须精确控制
 * "1 次推送 = 3 个内容创建请求" 的批量语义。
 */
class GitHubClient(
    private val config: GitHubConfig,
    private val http: OkHttpClient = defaultHttp(),
    apiBase: String = "https://api.github.com",
) : SyncClient {

    private val base = "${apiBase.trimEnd('/')}/repos/${config.owner}/${config.repo}"
    private val json = "application/vnd.github+json".toMediaType()

    /** 连通性测试 + 取默认分支。 */
    override fun getRepo(): JSONObject {
        val body = get("$base")
        return JSONObject(body)
    }

    /**
     * 读 head ref。带 [etag] 时若远端没变会返回 304，**且不计入配额**（ADR D7）。
     */
    override fun getRefHead(etag: String?): RefResponse {
        val builder = newRequest("$base/git/ref/heads/${config.branch}")
        if (etag != null) builder.header("If-None-Match", etag)
        http.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 304) return RefResponse(RefResult.NotModified, etag)
            val body = resp.body.string()
            if (resp.code == 404) {
                throw GitHubException.from(
                    404,
                    body,
                    "分支 ${config.branch} 不存在（或 PAT 无权访问仓库）",
                )
            }
            ensureOk(resp.code, body, resp.headers)
            val sha = JSONObject(body).getJSONObject("object").getString("sha")
            return RefResponse(RefResult.Ok(sha), resp.header("ETag"))
        }
    }

    /**
     * 读分支 head；不存在 / 空仓库返回 null。
     *
     * 与 [getRefHead] 的区别：这里把 404/409/"empty" 当成**正常的"还没有"**，
     * 让 `SyncEngine` 决定是建分支还是初始化仓库；带 etag 的条件请求仍走 [getRefHead]。
     */
    override fun getRef(branch: String): String? {
        http.newCall(newRequest("$base/git/ref/heads/$branch").get().build()).execute().use { resp ->
            if (resp.code == 404 || resp.code == 409) return null
            val body = resp.body.string()
            if (resp.code == 422 && body.contains("empty", ignoreCase = true)) return null
            ensureOk(resp.code, body, resp.headers)
            return JSONObject(body).getJSONObject("object").getString("sha")
        }
    }

    override fun createRef(branch: String, sha: String) {
        val payload = JSONObject()
            .put("ref", "refs/heads/$branch")
            .put("sha", sha)
            .toString()
        send("$base/git/refs", "POST", payload)
    }

    /**
     * 空仓库的第一个 commit。
     *
     * GitHub 的 Git Data API 不能给"没有任何 commit"的仓库建 tree/commit，
     * 而 `PATCH /git/refs` 也不能创建分支 —— 所以必须先用 Contents API
     * 写一个文件把仓库初始化出来（ADR D5 的补充）。
     */
    override fun createInitialCommit(branch: String, path: String, content: String): String {
        val payload = JSONObject()
            .put("message", "xflow: initialize data repository")
            .put("content", java.util.Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
            .put("branch", branch)
            .toString()
        val body = send("$base/contents/${path.trimStart('/')}", "PUT", payload)
        return JSONObject(body).getJSONObject("commit").getString("sha")
    }

    override fun getCommitTreeSha(commitSha: String): String {
        val body = get("$base/git/commits/$commitSha")
        return JSONObject(body).getJSONObject("tree").getString("sha")
    }

    /** 递归列出整棵树。远端条目多时这是唯一一次全量遍历。 */
    override fun getTree(treeSha: String): TreeSnapshot {
        val o = JSONObject(get("$base/git/trees/$treeSha?recursive=1"))
        val arr = o.optJSONArray("tree") ?: JSONArray()
        val entries = buildList {
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                if (entry.optString("type") != "blob") continue
                val path = entry.optString("path")
                val sha = entry.optString("sha")
                if (path.isNotBlank() && sha.isNotBlank()) add(TreeEntry(path, sha))
            }
        }
        return TreeSnapshot(entries, o.optBoolean("truncated", false))
    }

    override fun getBlobText(sha: String): String {
        val body = get("$base/git/blobs/$sha")
        val o = JSONObject(body)
        require(o.optString("encoding") == "base64") { "unexpected blob encoding: ${o.optString("encoding")}" }
        // MIME 解码器能容忍 GitHub 返回的换行；用 JDK 实现而不是 android.util，
        // 这样整个协议层可以在普通 JVM 单测里验证。
        return String(java.util.Base64.getMimeDecoder().decode(o.getString("content")), Charsets.UTF_8)
    }

    /**
     * 一次请求写入任意多个文件。返回新 tree 的 sha。
     *
     * 内联 `content` 是关键：**不要**为每个文件单独调 create blob，
     * 否则 500 次/小时的"内容创建"限额会被秒杀（ADR D7 红线）。
     *
     * `content == null` 表示**删除**该路径 —— Git 树里给 `sha: null` 即可。
     */
    override fun createTree(baseTree: String?, files: Map<String, String?>): String {
        val tree = JSONArray()
        files.forEach { (path, content) ->
            val entry = JSONObject().put("path", path).put("mode", "100644").put("type", "blob")
            if (content == null) entry.put("sha", JSONObject.NULL) else entry.put("content", content)
            tree.put(entry)
        }
        val payload = JSONObject().put("tree", tree).apply {
            // baseTree == null → 仓库首个 commit，tree 就是完整内容
            if (baseTree != null) put("base_tree", baseTree)
        }.toString()
        val body = send("$base/git/trees", "POST", payload)
        return JSONObject(body).getString("sha")
    }

    override fun createCommit(message: String, treeSha: String, parents: List<String>): String {
        val payload = JSONObject()
            .put("message", message)
            .put("tree", treeSha)
            .put("parents", JSONArray(parents))
            .toString()
        val body = send("$base/git/commits", "POST", payload)
        return JSONObject(body).getString("sha")
    }

    override fun updateRef(commitSha: String) {
        val payload = JSONObject().put("sha", commitSha).put("force", false).toString()
        send("$base/git/refs/heads/${config.branch}", "PATCH", payload)
    }

    override fun getCommitsForPath(path: String, limit: Int): List<String> {
        if (path.isBlank()) return emptyList()
        val body = get("$base/commits?path=$path&sha=${config.branch}&per_page=$limit")
        val arr = JSONArray(body)
        return buildList {
            for (i in 0 until arr.length()) {
                val sha = arr.optJSONObject(i)?.optString("sha").orEmpty()
                if (sha.isNotBlank()) add(sha)
            }
        }
    }

    override fun getFileAtRef(path: String, ref: String): String? {
        val body = try {
            get("$base/contents/$path?ref=$ref")
        } catch (e: GitHubException) {
            if (e.status == 404) return null else throw e
        }
        val o = JSONObject(body)
        if (o.optString("encoding") != "base64") return o.optString("content").ifBlank { null }
        return String(java.util.Base64.getMimeDecoder().decode(o.getString("content")), Charsets.UTF_8)
    }

    /** 1 个请求拿全量，避免 N 次 blob 请求；[ref] 可以是分支名或 commit sha。 */
    override fun downloadZipball(ref: String): ZipInputStream {
        val builder = newRequest("$base/zipball/$ref")
        val resp = http.newCall(builder.build()).execute()
        if (!resp.isSuccessful) {
            val body = resp.body.string()
            resp.close()
            ensureOk(resp.code, body, resp.headers)
        }
        return ZipInputStream(resp.body.byteStream())
    }

    // ---------------------------------------------------------------- 内部

    private fun get(url: String): String {
        http.newCall(newRequest(url).get().build()).execute().use { resp ->
            val body = resp.body.string()
            ensureOk(resp.code, body, resp.headers)
            return body
        }
    }

    private fun send(url: String, method: String, payload: String): String {
        val body = payload.toRequestBody(json)
        val request = newRequest(url).method(method, body).build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body.string()
            ensureOk(resp.code, text, resp.headers)
            return text
        }
    }

    private fun newRequest(url: String): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.token}")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "XFlow-Android")

    private fun ensureOk(code: Int, body: String, headers: Headers) {
        if (code in 200..299) return
        val reset = headers["x-ratelimit-reset"]?.toLongOrNull()
        val remaining = headers["x-ratelimit-remaining"]
        val rateLimited = code == 429 || (code == 403 && remaining == "0")
        val wait = reset?.let { seconds ->
            val minutes = ((seconds * 1000 - System.currentTimeMillis()).coerceAtLeast(0) / 60_000)
            if (minutes > 0) "约 $minutes 分钟后" else "稍后"
        } ?: "稍后"
        val hint = when {
            code == 401 -> "PAT 无效或已过期，请在设置里更新"
            rateLimited -> "触发 GitHub 限流，$wait 再试"
            code == 403 -> "PAT 缺少权限（需要 Contents: Read and write）"
            code == 404 -> "仓库不存在或 PAT 无权访问"
            code == 409 -> "仓库还是空的，首次同步会自动初始化"
            code == 422 -> "另一台设备刚推送过（非快进），需要重试"
            else -> "GitHub API $code"
        }
        throw GitHubException.from(code, body, hint, reset.takeIf { rateLimited })
    }

    companion object {
        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build()

        /** 只匹配仓库里真正的条目文件：`items/ab/abcdef012345.json` */
        private val ITEM_PATH = Regex("""(?:^|/)items/([0-9a-f]{2})/([0-9a-f]{12})\.json$""")

        fun isItemPath(path: String): Boolean = ITEM_PATH.containsMatchIn(path)
    }
}
