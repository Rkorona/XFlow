package io.xflow.data

/**
 * 列表 / 详情该加载哪张图，以及没图时的兜底文字。
 *
 * 纯逻辑，不依赖 Android，所以能单测 —— 这类"显示哪张图"的判断最容易出
 * 边界 bug（空串、协议相对 URL、没有点的主机名），而它们全都在 UI 之外。
 */
object ItemImages {

    /**
     * 列表行里用 favicon：一个 20dp 的小图标。
     *
     * 不用封面图：列表是密度优先的检索界面，每行塞一张 16:9 大图会让
     * 一屏少看到 3~4 条，还要为每个 item 单独下几百 KB。封面留给详情页
     * 和网格卡片顶部（网格是用户主动选的浏览模式，密度让位给辨识度）。
     */
    fun faviconUrl(item: Item): String? {
        val raw = item.favicon?.trim().orEmpty()
        when {
            raw.startsWith("//") -> return "https:$raw"
            raw.startsWith("http://") || raw.startsWith("https://") -> return raw
            // 其他形态（data:、写坏的相对路径）忽略，继续走下面的猜测
        }
        // 没抓到 <link rel=icon> 时按惯例猜一下；猜错也只是走字母兜底
        val host = item.host.trim()
        if (host.isEmpty() || '.' !in host) return null
        return "https://$host/favicon.ico"
    }

    fun coverUrl(item: Item): String? =
        item.cover?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

    /** 没有图时显示的字母。中文取首字，英文首字母大写。 */
    fun initials(item: Item): String {
        val source = item.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: item.host.trim().takeIf { it.isNotEmpty() }
            ?: return "?"
        val first = source.first()
        return if (first.code < 128) first.uppercaseChar().toString() else first.toString()
    }
}
