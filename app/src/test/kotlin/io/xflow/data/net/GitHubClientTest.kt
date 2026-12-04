package io.xflow.data.net

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

/**
 * 协议层测试 —— 守住 ADR 0002 里最容易写错、也最贵的几条不变式：
 *
 *  - 一次推送只产生 **3 个内容创建请求**（tree / commit / ref），
 *    绝不能为每个文件单独 create blob（500 次/小时的限额会被打满）。
 *  - 304 必须被识别成"没变化"，否则每次轮询都在烧配额。
 *  - ref 更新必须 `force: false`，让非快进推送失败、走重试而不是覆盖别人的提交。
 */
class GitHubClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: GitHubClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = GitHubClient(
            config = GitHubConfig(owner = "me", repo = "xflow-data", branch = "main", token = "tok"),
            apiBase = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueueJson(body: String, code: Int = 200) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body),
        )
    }

    @Test
    fun `auth header and api version are sent`() {
        enqueueJson("""{"default_branch":"main","private":true,"full_name":"me/xflow-data"}""")
        client.getRepo()

        val request = server.takeRequest()
        assertEquals("/repos/me/xflow-data", request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("2022-11-28", request.getHeader("X-GitHub-Api-Version"))
    }

    @Test
    fun `createTree packs every file into a single request with inline content`() {
        enqueueJson("""{"sha":"new-tree-sha"}""")

        val files = mapOf(
            "items/3f/3fa8c1d2e4b5.json" to """{"id":"3fa8c1d2e4b5"}""",
            "items/a1/a1bc44e09012.json" to """{"id":"a1bc44e09012"}""",
            "items/a1/a107ab99c2de.json" to """{"id":"a107ab99c2de"}""",
        )
        val treeSha = client.createTree(baseTree = "base-tree", files = files)

        assertEquals("new-tree-sha", treeSha)
        assertEquals("必须只有一个请求（ADR D7 红线）", 1, server.requestCount)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/repos/me/xflow-data/git/trees", request.path)

        val payload = JSONObject(request.body.readUtf8())
        assertEquals("base-tree", payload.getString("base_tree"))
        val tree = payload.getJSONArray("tree")
        assertEquals(3, tree.length())
        val paths = (0 until tree.length()).map { tree.getJSONObject(it).getString("path") }.toSet()
        assertEquals(files.keys, paths)
        for (i in 0 until tree.length()) {
            val entry = tree.getJSONObject(i)
            assertEquals("blob", entry.getString("type"))
            assertEquals("100644", entry.getString("mode"))
            assertTrue("内容必须内联，而不是先 create blob", entry.has("content"))
            assertFalse(entry.has("sha"))
        }
    }

    @Test
    fun `createTree with null content deletes the path`() {
        enqueueJson("""{"sha":"new-tree"}""")

        client.createTree(
            baseTree = "base-tree",
            files = mapOf(
                "items/3f/3fa8c1d2e4b5.json" to null,
                "items/3f/3f07ab99c2de.json" to """{"id":"3f07ab99c2de"}""",
            ),
        )

        val payload = JSONObject(server.takeRequest().body.readUtf8())
        val tree = payload.getJSONArray("tree")
        assertEquals(2, tree.length())

        val deletion = tree.getJSONObject(0)
        assertEquals("items/3f/3fa8c1d2e4b5.json", deletion.getString("path"))
        assertTrue("删除靠 sha:null（Git Data API 的语义）", deletion.isNull("sha"))
        assertFalse(deletion.has("content"))

        val write = tree.getJSONObject(1)
        assertTrue(write.has("content"))
        assertFalse(write.has("sha"))
    }

    @Test
    fun `first commit omits base_tree`() {
        enqueueJson("""{"sha":"root-tree"}""")
        client.createTree(baseTree = null, files = mapOf("items/3f/3fa8c1d2e4b5.json" to "{}"))

        val payload = JSONObject(server.takeRequest().body.readUtf8())
        assertFalse("空仓库的首个 commit 不能带 base_tree", payload.has("base_tree"))
        assertTrue(payload.has("tree"))
    }

    @Test
    fun `updateRef is a PATCH with force false`() {
        enqueueJson("""{"object":{"sha":"commit-sha"}}""")
        client.updateRef("commit-sha")

        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/repos/me/xflow-data/git/refs/heads/main", request.path)
        val payload = JSONObject(request.body.readUtf8())
        assertEquals("commit-sha", payload.getString("sha"))
        assertFalse("必须让非快进推送失败，才能触发重试而不是覆盖", payload.getBoolean("force"))
    }

    @Test
    fun `createCommit sends parents so history stays linear`() {
        enqueueJson("""{"sha":"new-commit"}""")
        val sha = client.createCommit("msg", "tree-sha", listOf("parent-sha"))

        assertEquals("new-commit", sha)
        val payload = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("tree-sha", payload.getString("tree"))
        val parents = payload.getJSONArray("parents")
        assertEquals(1, parents.length())
        assertEquals("parent-sha", parents.getString(0))
    }

    @Test
    fun `304 is reported as NotModified and keeps the etag`() {
        server.enqueue(MockResponse().setResponseCode(304))
        val response = client.getRefHead(etag = "\"etag-1\"")

        assertEquals(RefResult.NotModified, response.result)
        assertEquals("\"etag-1\"", response.etag)
        assertEquals(
            "\"etag-1\"",
            server.takeRequest().getHeader("If-None-Match"),
        )
    }

    @Test
    fun `non-fast-forward push surfaces as a retryable conflict`() {
        enqueueJson("""{"message":"Update is not a fast forward"}""", code = 422)
        try {
            client.updateRef("stale-sha")
            fail("422 应该抛异常")
        } catch (e: GitHubException) {
            assertTrue(e.isConflict)
            assertEquals(422, e.status)
        }
    }

    @Test
    fun `bad token is reported as auth failure not conflict`() {
        enqueueJson("""{"message":"Bad credentials"}""", code = 401)
        try {
            client.getRepo()
            fail("401 应该抛异常")
        } catch (e: GitHubException) {
            assertTrue(e.isAuth)
            assertFalse(e.isConflict)
        }
    }

    @Test
    fun `blob text is base64 decoded including newlines`() {
        val raw = """{"id":"3f","title":"你好"}"""
        val encoded = Base64.getMimeEncoder(20, "\n".toByteArray())
            .encodeToString(raw.toByteArray(Charsets.UTF_8))
        // 真实响应里的 base64 带换行，需要作为 JSON 转义序列嵌入
        enqueueJson("""{"encoding":"base64","content":"${encoded.replace("\n", "\\n")}"}""")

        assertEquals(raw, client.getBlobText("blob-sha"))
    }

    @Test
    fun `tree listing only keeps blob entries`() {
        enqueueJson(
            """
            {"tree":[
              {"path":"items/3f/3fa8c1d2e4b5.json","sha":"a","type":"blob"},
              {"path":"items/3f","sha":"b","type":"tree"},
              {"path":"meta.json","sha":"c","type":"blob"}
            ]}
            """.trimIndent(),
        )
        val snapshot = client.getTree("tree-sha")
        assertEquals(2, snapshot.entries.size)
        assertEquals(
            listOf("items/3f/3fa8c1d2e4b5.json", "meta.json"),
            snapshot.entries.map { it.path },
        )
        assertFalse("普通 tree 不能被误判为截断", snapshot.truncated)
        assertEquals("/repos/me/xflow-data/git/trees/tree-sha?recursive=1", server.takeRequest().path)
    }

    @Test
    fun `item path matcher ignores non-item files`() {
        assertTrue(GitHubClient.isItemPath("items/3f/3fa8c1d2e4b5.json"))
        assertTrue("zipball 会有前缀目录", GitHubClient.isItemPath("me-xflow-abc123/items/3f/3fa8c1d2e4b5.json"))
        assertFalse(GitHubClient.isItemPath("meta.json"))
        assertFalse(GitHubClient.isItemPath("items/3f/not-a-hex-id.json"))
        assertFalse(GitHubClient.isItemPath("items/3f/3fa8c1d2e4b5.json.bak"))
    }

    @Test
    fun `truncated tree is surfaced so sync can skip deletion`() {
        enqueueJson(
            """{"truncated":true,"tree":[{"path":"items/3f/3fa8c1d2e4b5.json","sha":"a","type":"blob"}]}""",
        )
        val snapshot = client.getTree("tree-sha")
        assertTrue(snapshot.truncated)
        assertEquals(1, snapshot.entries.size)
    }

    @Test
    fun `missing branch ref returns null instead of throwing`() {
        enqueueJson("""{"message":"Not Found"}""", code = 404)
        assertNull(client.getRef("main"))
        assertEquals("/repos/me/xflow-data/git/ref/heads/main", server.takeRequest().path)
    }

    @Test
    fun `empty repository ref is treated as missing`() {
        enqueueJson("""{"message":"Git Repository is empty."}""", code = 409)
        assertNull(client.getRef("main"))
    }

    @Test
    fun `createRef posts to refs endpoint`() {
        enqueueJson("""{"ref":"refs/heads/main","object":{"sha":"base"}}""", code = 201)
        client.createRef("main", "base-sha")

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/repos/me/xflow-data/git/refs", request.path)
        val payload = JSONObject(request.body.readUtf8())
        assertEquals("refs/heads/main", payload.getString("ref"))
        assertEquals("base-sha", payload.getString("sha"))
    }

    @Test
    fun `initial commit uses contents API with base64 and branch`() {
        enqueueJson("""{"commit":{"sha":"first-commit"}}""", code = 201)
        val sha = client.createInitialCommit("main", "README.md", "hello")

        assertEquals("first-commit", sha)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/repos/me/xflow-data/contents/README.md", request.path)
        val payload = JSONObject(request.body.readUtf8())
        assertEquals("main", payload.getString("branch"))
        assertEquals(
            "hello",
            String(Base64.getDecoder().decode(payload.getString("content")), Charsets.UTF_8),
        )
    }

    @Test
    fun `rate limit exposes reset time`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setHeader("Content-Type", "application/json")
                .setHeader("x-ratelimit-remaining", "0")
                .setHeader("x-ratelimit-reset", "1800000000")
                .setBody("""{"message":"API rate limit exceeded"}"""),
        )
        try {
            client.getRepo()
            fail("403 应该抛异常")
        } catch (e: GitHubException) {
            assertEquals(1800000000L, e.rateLimitReset)
            assertTrue(e.message.orEmpty().contains("限流"))
        }
    }

    @Test
    fun `history lists commit shas newest first`() {
        enqueueJson("""[{"sha":"c3"},{"sha":"c2"},{"sha":"c1"}]""")
        val commits = client.getCommitsForPath("items/3f/3fa8c1d2e4b5.json", limit = 5)
        assertEquals(listOf("c3", "c2", "c1"), commits)
        assertEquals(
            "/repos/me/xflow-data/commits?path=items/3f/3fa8c1d2e4b5.json&sha=main&per_page=5",
            server.takeRequest().path,
        )
    }

    @Test
    fun `file at ref decodes contents API base64`() {
        val encoded = Base64.getMimeEncoder(20, "\n".toByteArray())
            .encodeToString("""{"title":"历史版本"}""".toByteArray(Charsets.UTF_8))
        enqueueJson("""{"encoding":"base64","content":"${encoded.replace("\n", "\\n")}"}""")

        val text = client.getFileAtRef("items/3f/3fa8c1d2e4b5.json", "old-commit")
        assertEquals("""{"title":"历史版本"}""", text)
        assertEquals(
            "/repos/me/xflow-data/contents/items/3f/3fa8c1d2e4b5.json?ref=old-commit",
            server.takeRequest().path,
        )
    }

    @Test
    fun `missing file at ref returns null`() {
        enqueueJson("""{"message":"Not Found"}""", code = 404)
        assertNull(client.getFileAtRef("items/3f/3fa8c1d2e4b5.json", "missing"))
    }

    @Test
    fun `missing etag means no conditional header`() {
        enqueueJson("""{"object":{"sha":"head-sha"}}""")
        client.getRefHead(etag = null)

        val request = server.takeRequest()
        assertNull(request.getHeader("If-None-Match"))
        assertEquals("/repos/me/xflow-data/git/ref/heads/main", request.path)
    }
}
