package io.xflow.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
