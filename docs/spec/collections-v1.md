# Collections 规范（v1）

定义 XFlow 收藏夹（`Folder`）的路径语义、派生 ID、`collections.json` 注册表格式、内存派生规则与软删除墓碑语义。对应实现见 `app/src/main/kotlin/io/xflow/data/Folder.kt` 与 `app/src/main/kotlin/io/xflow/data/FolderDerive.kt`。

---

## 1. 路径与展示名

- 收藏夹层级通过**完整路径**表达，使用 `/` 分隔（例如 `工作/前端`）。
- 规范化规则（`Folder.normalize`）：按 `/` 分段，逐段 `trim()` 并过滤空段，再用 `/` 拼接；若无任何有效段则返回 `null`。
- 展示名（`name`）：完整路径最后一段（`path.substringAfterLast('/')`）。
- 书签通过 `collections` 字符串数组引用收藏夹的完整路径，不直接存储收藏夹 ID。

## 2. 确定性 ID 与父级索引

- `id = lowercase(hex(sha256(path)))[0:12]`（取 UTF-8 编码路径的 SHA-256 前 12 位小写十六进制字符）。
- 相同路径在任意设备上独立创建都会得到相同的 `id`，同步合并时天然幂等，无需重命名冲突或 ID 映射。
- `parentId`：若路径包含 `/`，则取 `idOf(path.substringBeforeLast('/'))`；否则为 `null`（顶级收藏夹）。

## 3. 注册表文件（`collections.json`）

按 `docs/adr/0002-sync-via-github-repo.md`（D4）预留，收藏夹注册表整体存放在仓库根目录 `collections.json`：

```json
{
  "schema": 1,
  "updated_at": "2026-12-04T09:00:00Z",
  "folders": [
    {
      "id": "a1b2c3d4e5f6",
      "path": "工作/前端",
      "created_at": "2026-12-01T10:00:00Z",
      "updated_at": "2026-12-01T10:00:00Z",
      "deleted": false
    }
  ]
}
```

- 与书签条目变更合并进同一次 Git Data API commit，不单独消耗推送配额。
- 冲突解决按 `folders` 数组逐条记录比较 `updated_at` 做 LWW（Last-Write-Wins），不是整文件覆盖；
  本地未推送的改动在推送冲突重试前会先与远端重新合并。

## 4. 内存派生（`deriveFolders`）

浏览器扩展只写书签条目，不读写 `collections.json`。为了避免扩展手填的收藏夹在 App 收藏夹页“不可见”，App 在内存中按以下规则派生收藏夹树：

1. 收集注册表中所有未删除记录（`live`）以及所有已删除记录的 ID 集合（`deleted`）。
2. 遍历所有活跃书签的 `collections` 路径，仅处理规范路径（`Folder.normalize(raw) == raw`）。
3. 沿 `/` 拆出从根到叶的整条祖先链；若链上**任一节点**的 `id` 存在于 `deleted` 墓碑集合中，整条链都不派生（墓碑优先，防止其他设备的残留引用令已删除目录复活）。
4. 对尚未出现在 `live` 中的前缀路径，在内存中临时构造 `Folder` 节点（不落盘、不标 `dirty`、不触发同步）；一旦用户在 App 中对其重命名、移动或创建子目录，再写入 `collections.json`。

## 5. 删除与墓碑

- 删除收藏夹一律采用软删除（墓碑）：保留 `id`、`created_at`、`updated_at` 与 `deleted: true`，不再保留目录结构字段。
- 删除父收藏夹时，其所有子收藏夹一并标为墓碑，并从受影响书签的 `collections` 数组中摘除对应路径。
- 删除通过 `deriveFolders` 派生的虚拟收藏夹时，也会为该路径写入一条墓碑记录到 `collections.json`，以压制其他设备上的旧引用。
