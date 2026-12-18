# ADR 0010 — 条目状态用字段级 LWW，而不是整条 LWW

- **状态**: Accepted
- **日期**: 2026-12-04
- **相关**: ADR 0002 / D2（未知字段保留）、D6（整条 LWW）

## 背景

Phase 1 之前，`Item` 只有内容字段（标题/摘要/标签/收藏夹…），冲突靠整条
`updated_at` + `device` 决胜。单用户、低频并发下够用。

Phase 3 要加：

- 收藏/固定（`favorite`）
- 已读/稍后读（`read`）
- 笔记（`note`）
- 扩展抓到的选中文字（`highlight`，可多条）

这些字段的写入频率和内容和完全不同：

- 内容编辑是**用户显式动作**，低频；
- 已读可能每天几十次，且是**自动/顺手**动作；
- 如果在另一台设备上改了标题，同时这台设备把条目标已读，整条 LWW 会让
  其中一边的改动凭空消失。

## 决策

### D10.1 — 状态放在 `state` 对象里，每个字段带自己的时间戳

```json
"state": {
  "favorite": { "value": "1", "at": "2026-12-04T08:00:00Z", "device": "android-..." },
  "read":     { "value": "1", "at": "2026-12-04T08:01:00Z", "device": "android-..." },
  "note":     { "value": "读完第二章", "at": "...", "device": "..." },
  "highlights": [
    { "quote": "选中的那句话", "note": null, "at": "...", "device": "..." }
  ]
}
```

- `favorite` / `read` 用 `"1"` / `"0"`，以后加三态也不用改结构；
- `note` 的 `value: null` 表示"显式清空"，同样按时间戳覆盖旧值；
- 状态编辑**不推进**条目的 `updated_at`：内容 LWW 与状态 LWW 互不干扰；
- 合并时逐字段比较 `(at, device)`，相同则值字典序，保证两端算出一致结果；
- `highlights` 按 `quote` 合并，取较新的那条；排序按 `at` 倒序（同 `at` 按 `quote` 升序）；
- `state` 里不认识的子键原样保留并按确定性规则合并（D2）；
- 老扩展写的 `extra.highlight` 在 `Item.fromJson` 时迁移成一条 highlight，
  但 `extra` 原样保留（D2）。

### D10.2 — 存储

- SQLite 增加 `favorite` / `read` / `note` / `state_json` 四列：
  - 前三个只为筛选/列表性能，`state_json` 是权威；
  - 查询列表不读 `raw`，所以状态必须在独立列里；
- DB 版本 5 迁移时从 `raw` 回填；迁移后第一次同步会把本地较新的状态推到仓库
  （远端可能还没 `state` 字段）。
- 当前是 DB v7：v6 追加 `link_status` / `link_checked_at` / `link_code` 三列（坏链检查，
  只存本机，不属于 item state）；v7 追加 `items.id_algo`、`items.rev` 与 `folders.rev`（本地
  乐观并发版本号，用于拉取合并和推送成功清 `dirty` 时避免覆盖并发编辑）。

### D10.3 — 不做的

- 不做 CRDT / 操作日志：单用户、低频，字段级 LWW 足够；
- 不做 highlight 的富文本锚点（XPath/偏移）：扩展目前只给纯文本 quote；
- 不把状态放进 `extra`：`extra` 是入口私有字段，语义不明确。

## 代价

- `Item` 变成"内容 + 状态"两套合并规则，同步层复杂度上升；
- 状态字段多了一次 JSON 解析/序列化；列表查询靠独立列避免读 raw；
- 两端（Kotlin / JS）必须实现完全相同的 merge。扩展端只 push 不 pull，但"仓库里已有这条"
  时仍要在其上合并，所以 `mergeItem` 同样实现了字段级 LWW（2026-12-12 补齐，边界见
  [ADR 0011](0011-extension-queue-and-unreadable-blobs.md) D11.3），并且不认识的 `state`
  子键也会原样写回（ADR 0002 / D2）。
