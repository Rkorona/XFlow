package io.xflow.data.net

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
) : Exception(message) {

    val isConflict: Boolean get() = status == 409 || status == 422
    val isAuth: Boolean get() = status == 401 || status == 403

    companion object {
        fun from(status: Int, body: String?, hint: String? = null): GitHubException {
            val detail = runCatching { JSONObject(body.orEmpty()).optString("message") }
                .getOrNull()?.takeIf { it.isNotBlank() }
            val msg = buildString {
                append(hint ?: "GitHub API $status")
                if (detail != null) append(": ").append(detail)
            }
            return GitHubException(status, body, msg)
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
) {

    private val base = "${apiBase.trimEnd('/')}/repos/${config.owner}/${config.repo}"
    private val json = "application/vnd.github+json".toMediaType()

    /** 连通性测试 + 取默认分支。 */
    fun getRepo(): JSONObject {
        val body = get("$base")
        return JSONObject(body)
    }

    /**
     * 读 head ref。带 [etag] 时若远端没变会返回 304，**且不计入配额**（ADR D7）。
     */
    fun getRefHead(etag: String? = null): RefResponse {
        val builder = newRequest("$base/git/ref/heads/${config.branch}")
        if (etag != null) builder.header("If-None-Match", etag)
        http.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 304) return RefResponse(RefResult.NotModified, etag)
            val body = resp.body.string()
            ensureOk(resp.code, body)
            val sha = JSONObject(body).getJSONObject("object").getString("sha")
            return RefResponse(RefResult.Ok(sha), resp.header("ETag"))
        }
    }

    fun getCommitTreeSha(commitSha: String): String {
        val body = get("$base/git/commits/$commitSha")
        return JSONObject(body).getJSONObject("tree").getString("sha")
    }

    /** 递归列出整棵树。远端条目多时这是唯一一次全量遍历。 */
    fun getTree(treeSha: String): List<TreeEntry> {
        val body = get("$base/git/trees/$treeSha?recursive=1")
        val arr = JSONObject(body).optJSONArray("tree") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("type") != "blob") continue
                val path = o.optString("path")
                val sha = o.optString("sha")
                if (path.isNotBlank() && sha.isNotBlank()) add(TreeEntry(path, sha))
            }
        }
    }

    fun getBlobText(sha: String): String {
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
    fun createTree(baseTree: String?, files: Map<String, String?>): String {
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

    fun createCommit(message: String, treeSha: String, parents: List<String>): String {
        val payload = JSONObject()
            .put("message", message)
            .put("tree", treeSha)
            .put("parents", JSONArray(parents))
            .toString()
        val body = send("$base/git/commits", "POST", payload)
        return JSONObject(body).getString("sha")
    }

    fun updateRef(commitSha: String) {
        val payload = JSONObject().put("sha", commitSha).put("force", false).toString()
        send("$base/git/refs/heads/${config.branch}", "PATCH", payload)
    }

    /** 首次同步：1 个请求拿全量，避免 N 次 blob 请求。 */
    fun downloadZipball(): ZipInputStream {
        val builder = newRequest("$base/zipball/${config.branch}")
        val resp = http.newCall(builder.build()).execute()
        if (!resp.isSuccessful) {
            val body = resp.body.string()
            resp.close()
            ensureOk(resp.code, body)
        }
        return ZipInputStream(resp.body.byteStream())
    }

    // ---------------------------------------------------------------- 内部

    private fun get(url: String): String {
        http.newCall(newRequest(url).get().build()).execute().use { resp ->
            val body = resp.body.string()
            ensureOk(resp.code, body)
            return body
        }
    }

    private fun send(url: String, method: String, payload: String): String {
        val body = payload.toRequestBody(json)
        val request = newRequest(url).method(method, body).build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body.string()
            ensureOk(resp.code, text)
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

    private fun ensureOk(code: Int, body: String) {
        if (code in 200..299) return
        val hint = when (code) {
            401 -> "PAT 无效或已过期"
            403 -> "无权限或触发限流（检查 PAT 的 Contents 权限 / x-ratelimit-remaining）"
            404 -> "仓库不存在或 PAT 无权访问"
            409, 422 -> "云端已被其它设备推进，需要重试"
            429 -> "触发限流，稍后再试"
            else -> "GitHub API $code"
        }
        throw GitHubException.from(code, body, hint)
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
