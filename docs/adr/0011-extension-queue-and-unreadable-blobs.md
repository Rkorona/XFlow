# ADR 0011 — 扩展队列跨上下文互斥；读不懂的远端条目必须重试

- **状态**: Accepted
- **日期**: 2026-12-12
- **相关**: ADR 0002 / D2（未知字段保留）、D5（批量提交）、D6（冲突与删除）、D7（配额）、
  ADR 0010（字段级 LWW）

## 背景

2026-12-12 的全量审查发现两处不会报错、只会静默出错的路径：

1. **扩展的待推队列是无锁的读改写**。`storage.local` 没有事务，popup、选项页、service worker
   的 alarm 是三个不同上下文，各自 `readPending()` 拿到同一份旧快照再写回，后写的覆盖先写的
   —— 用户看到 toast「已保存」，条目却没了。这是全项目唯一真正会丢数据的口子。
2. **远端 blob 解析失败被当成"已同步"**。`SyncEngine.pull()` 对 `Item.fromJson` 失败只是
   `continue`，随后把整个 tree 写进 `remoteBlobs`。下一次它的 sha 与 known 相同 → 不再算
   changed；而 `sync.etag` 已被确认 → 请求直接 304，连 tree 都不读。条目在这台设备上
   **永久消失且永不重试**。

## 决策

### D11.1 — 扩展队列用跨上下文锁，而不是"小心一点"

- 队列的读改写统一走 `withQueueLock()`：有 `navigator.locks` 就用
  `xflow:queue` 这把 Web Lock（Chrome MV3 service worker 与 Firefox 96+ 都支持，
  互斥范围是同 origin 的全部扩展上下文）；没有就退化成本模块内的 promise 链，
  保证同一上下文内至少不互相覆盖。
- 推送轮次用第二把锁 `xflow:flush`，`ifAvailable: true`：另一个上下文正在推送时
  **让路**而不是排队 —— 排队会让两个上下文先后拿同一份待推快照，把同一批文件提交两次，
  白烧 ADR D7 的内容创建配额。
- 网络 I/O 不进锁：锁只保护"读-改-写 storage"这一小段，否则 popup 的入队会被整轮推送卡住。
- 锁的获取顺序永远是 flush → queue；`enqueue` / `clearPending` 只拿 queue，不存在反向顺序。
- 选项页继续直接 `import queue`（不改成消息转发）：锁跨上下文，安全性不依赖谁调谁。

### D11.2 — 读不懂的远端条目：不记 known、不确认 etag

- 逐 blob 拉取时，解析失败的条目（含 `collections.json` 注册表）从 `remoteBlobs` 里剔除
  （下次仍是 changed）。
- 这一轮只要有一条读不懂，**就不写 `sync.etag`**。否则下一次条件请求 304，重试也被挡掉，
  剔除 known 等于白做。
- zipball 全量路径不知道是哪个文件坏了，整轮不更新 `remoteBlobs`，同样不确认 etag。
- 代价：坏文件存在期间，每轮同步多一次 ref + tree 读（不产生 commit，不烧内容创建配额）。
  换来的是"远端修好之后条目自己回来"，而不是要用户重建本地缓存。

### D11.3 — 扩展侧的合并边界（只针对 `mergeItem`）

扩展只推不拉，但它要在"仓库里已有这条"的基础上合并，所以必须和 App 的语义对齐：

- 内容仍然**只填空、不覆盖已有字段**，标签/收藏夹取并集（`AppViewModel.addUrl` 遇到已有
  活条目时则直接跳过，不合并任何改动）；
- `updated_at` 只进不退（`maxIso`）：慢钟写回更旧的时间戳，会让所有设备按 LWW 拒掉这次改动；
- 重新收藏只在时间戳确实比墓碑新时才算"取消删除"，避免慢钟把别的设备删掉的条目复活；
- `device` 只在内容真的变了时才换，否则每次重复收藏都白产生一次 commit 并漂移决胜键；
- 状态（`favorite` / `read` / `note` / `highlights`）走字段级 LWW，与 ADR 0010 D10.1 完全一致；
- 新抓的选中文字写进 `state.highlights`，不再产生 legacy 的 `extra.highlight`（读旧的时迁移）；
- `state` 里不认识的子键原样保留 —— 合并规则未知不等于可以删（D2）。

## 否决的替代方案

- **只用内存 Promise 链做队列锁**：跨上下文无效，正是要修的那个 bug。
- **改成"popup 只发消息、由 service worker 独占写队列"**：能消除竞争，但 MV3 的 service
  worker 会被回收，消息往返失败时还得回退到本地写；锁更小、更直接。
- **坏条目直接记进一个"隔离区"让用户处理**：多一套 UI 与状态；而且绝大多数坏 JSON 是
  写入截断，下一轮重写就好，自动重试足够。

## 代价

- 队列多两把锁与一层包装，`doFlush` 的读改写要在同一把锁里做完（不能嵌套获取）。
- 坏 blob 存在期间每次同步多一次条件请求失败（拿不到 304），日志里看不到，属于"安静的自愈"。
