package io.xflow.ui

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** 同步状态的时间显示：只测纯函数，避免把「刚刚/3 分钟前」这种文案写死在 UI 里。 */
class FormattingTest {

    private val now = Instant.parse("2026-01-02T12:00:00Z")

    @Test
    fun `相对时间覆盖刚刚到天`() {
        assertEquals("刚刚", relativeTime("2026-01-02T11:59:30Z", now))
        assertEquals("3 分钟前", relativeTime("2026-01-02T11:57:00Z", now))
        assertEquals("2 小时前", relativeTime("2026-01-02T10:00:00Z", now))
        assertEquals("2 天前", relativeTime("2025-12-31T12:00:00Z", now))
    }

    @Test
    fun `时钟回拨不显示负数`() {
        assertEquals("刚刚", relativeTime("2026-01-02T12:05:00Z", now))
    }

    @Test
    fun `空值和时间格式错误返回空串`() {
        assertEquals("", relativeTime(null, now))
        assertEquals("", relativeTime("not-a-time", now))
    }
}
