package io.xflow.data

/**
 * 收藏夹树 = 注册表 ∪ 条目里出现的路径。
 *
 * 为什么需要派生：浏览器扩展只写条目，从不写 `collections.json`（ADR 0002 / D4）。
 * 所以在扩展 popup 里手填的收藏夹名在注册表里没有记录，条目虽然同步过来了，
 * 收藏夹页却"看不见"它 —— 只能在搜索里命中。派生把这类路径补成收藏夹节点。
 *
 * 派生节点**只在内存里**（不写库、不标 dirty）：
 * - 不产生 commit，扩展每次保存不必多读/多写一个全量覆盖的文件，也就没有
 *   `collections.json` 的 422 重拉合并问题（ADR D7 的内容创建配额同理）；
 * - 两端各自派生，结果天然一致，不需要同步协调。id 仍是 `sha256(path)[0:12]`，
 *   与真正建出来时完全同一个 id，所以一旦在 App 里改名/移动/建子级，落库的就是
 *   同一条记录，不会出现重复收藏夹。
 *
 * 墓碑优先：路径本身或它的任一祖先被删过时整条链都不派生 —— 另一台设备上残留的
 * `collections` 引用不该让已删除的收藏夹"复活"。
 *
 * @param registry 库里的全部收藏夹记录（**含墓碑**，墓碑用来压制派生）
 * @param referencedPaths 活着的条目引用到的收藏夹路径（通常取自 `Store.facets()`）
 */
internal fun deriveFolders(
    registry: List<Folder>,
    referencedPaths: Collection<String>,
    now: String = Item.nowIso(),
): List<Folder> {
    val deleted = registry.filter { it.deleted }.mapTo(HashSet()) { it.id }
    val live = registry.filterNot { it.deleted }
    val known = live.mapTo(HashSet()) { it.path }
    val out = ArrayList<Folder>(live.size + referencedPaths.size)
    out += live

    for (raw in referencedPaths) {
        val path = Folder.normalize(raw) ?: continue
        // 只认规范形态：手工/外部工具塞进来的 `工作/ `、` 工作` 这类脏值
        // 派生出来也查不到成员（查询用的是原始字符串），不如不显示
        if (path != raw) continue

        val chain = ArrayList<String>(2)
        var cumulative = ""
        for (segment in path.split('/')) {
            cumulative = if (cumulative.isEmpty()) segment else "$cumulative/$segment"
            chain += cumulative
        }
        // 祖先里有墓碑 = 子树被砍掉了，不再派生
        if (chain.any { Folder.idOf(it) in deleted }) continue

        for (prefix in chain) {
            if (!known.add(prefix)) continue
            out += Folder(
                id = Folder.idOf(prefix),
                path = prefix,
                createdAt = now,
                updatedAt = now,
                deleted = false,
            )
        }
    }
    return out
}
