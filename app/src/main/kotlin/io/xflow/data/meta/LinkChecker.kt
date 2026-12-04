package io.xflow.data.meta

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** 本地链接健康状态；不写进仓库，只用于筛选/维护。 */
enum class LinkHealth(val code: Int) {
    UNKNOWN(0),
    OK(1),
    BROKEN(2),
    BLOCKED(3),
    ERROR(4),
    ;

    companion object {
        fun of(code: Int): LinkHealth = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class LinkCheckResult(
    val health: LinkHealth,
    val httpCode: Int?,
    val note: String? = null,
)

/**
 * 失效链接检查。
 *
 * 只在本机执行/记录，不产生 commit。HEAD 被 403/405 拦时降级 GET（很多站点对 HEAD 返回 403），
 * 但只读一小段，不把整页拉下来。
 */
class LinkChecker(
    private val http: OkHttpClient = defaultHttp(),
) {

    suspend fun check(url: String): LinkCheckResult = withContext(Dispatchers.IO) {
        val request = runCatching {
            Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                .build()
        }.getOrNull() ?: return@withContext LinkCheckResult(
            LinkHealth.BROKEN,
            null,
            "不是有效的 http(s) 链接",
        )

        try {
            val head = execute(request)
            if (head.first !in setOf(403, 405, 501)) {
                return@withContext resultOf(head.first, head.second)
            }
            // HEAD 被拦：降级 GET，只取 1 字节。
            val get = request.newBuilder()
                .get()
                .header("Range", "bytes=0-0")
                .build()
            val fallback = execute(get)
            resultOf(fallback.first, fallback.second)
        } catch (e: Exception) {
            LinkCheckResult(
                LinkHealth.ERROR,
                null,
                e.message ?: e.javaClass.simpleName,
            )
        }
    }

    private fun execute(request: Request): Pair<Int, String?> {
        http.newCall(request).execute().use { response ->
            return response.code to response.message.takeIf { it.isNotBlank() }
        }
    }

    private fun resultOf(code: Int, note: String?): LinkCheckResult = LinkCheckResult(
        health = classify(code),
        httpCode = code,
        note = note,
    )

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun classify(code: Int): LinkHealth = when {
            code in 200..399 -> LinkHealth.OK
            code == 404 || code == 410 -> LinkHealth.BROKEN
            code == 401 || code == 403 || code == 429 || code == 451 -> LinkHealth.BLOCKED
            code in 500..599 -> LinkHealth.ERROR
            else -> LinkHealth.ERROR
        }
    }
}
