package io.xflow.ui

import io.xflow.data.Item
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// 纯展示辅助函数。

internal fun splitList(raw: String): List<String> =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

internal fun Set<String>.toggle(value: String): Set<String> =
    if (value in this) this - value else this + value

internal fun formatDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}.getOrDefault("")

internal fun formatClock(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault("")

internal fun formatDay(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd"))
}.getOrDefault("")

// ---------------------------------------------------------------- 时间分组

/** 列表按「收藏时间」分段。声明顺序即显示顺序。 */
internal enum class DateBucket(val label: String) {
    TODAY("今天"),
    YESTERDAY("昨天"),
    THIS_WEEK("近 7 天"),
    EARLIER("更早"),
}

internal fun bucketOf(item: Item, today: LocalDate, zone: ZoneId): DateBucket {
    val date = item.createdAtInstant?.atZone(zone)?.toLocalDate() ?: return DateBucket.EARLIER
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days <= 0 -> DateBucket.TODAY
        days == 1L -> DateBucket.YESTERDAY
        days < 7 -> DateBucket.THIS_WEEK
        else -> DateBucket.EARLIER
    }
}

/** 行上的时间标签：今天/昨天显示时:分，更早显示月-日。 */
internal fun timeLabelOf(item: Item, zone: ZoneId, today: LocalDate): String =
    if (bucketOf(item, today, zone) <= DateBucket.YESTERDAY) {
        formatClock(item.createdAt)
    } else {
        formatDay(item.createdAt)
    }
