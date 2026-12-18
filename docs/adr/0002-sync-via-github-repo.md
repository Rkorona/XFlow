# ADR 0002 — 用私有 GitHub 仓库做同步后端

- **状态**: Accepted
- **日期**: 2026-12-01
- **相关**: 采集入口差异见 D2

> 本文件只记**决策和理由**。实现细节（请求序列、文件布局、存储位置、触发时机）
> 由代码和注释负责，不在这里复述 —— 复述过一次的那部分已经腐化过一次。

## 背景

个人自用项目。设备：PC（Firefox / Chrome 扩展）、手机（Firefox 扩展、Quetta、
XFlow APK 分享目标）。

约束：

1. **单用户、多设备**，写频率低（每天几条到几十条），读频率中等。
2. **不想维护服务器**：不跑 VPS、不跑 Cloudflare Worker、不要数据库。
3. 数据量小：5 年内 ≤ 20k 条元数据（每条 ~400 B → ~8 MB）。
4. 正文归档与元数据必须分开考虑：HTML 快照会撑爆任何 Git 方案。

目标：找到一个**免费、有版本历史、有备份、零运维**的多设备同步通道。

## 决策

### D1 — 传输通道：私有 GitHub 仓库 + Git Data API

用一个私有仓库作为唯一真源，客户端通过 GitHub REST API 读写。

**不用 Gist**：secret gist 不是私有的，只是"未列出"（拿到 URL 即可读，可能被索引），
而书签里会出现内网地址和私人笔记；Gist 也没有原子多文件提交，改一条要 PATCH 全量；
还不能用 `git` 协议绕开 API 限额。

**不自建**：违反约束 2。Cloudflare Worker + D1/R2 留作正文归档的 v2 备选。

### D2 — 统一采集载荷

所有入口（桌面扩展 / 移动扩展 / 分享目标 / 手动新增 / 导入）产出同一个结构：
`schema / id / id_algo / url / canonical_url / title / excerpt / cover / favicon /
tags / collections / created_at / updated_at / deleted / source / device / extra`。
`favorite / read / note / highlights` 等阅读状态在 `state` 对象里，结构与合并规则见
[ADR 0010](0010-field-level-item-state.md)。
后端只有一条入库路径，新增入口不需要改存储层。

- **未知字段必须原样写回**。`Item.toJson` 在入库时的原始 JSON 上原地改已知字段，
  就是为了这条：否则新端加的字段会被旧端静默抹掉。
- `source` 是自由字符串（现状 `ext-chrome | ext-firefox | ext | share-android |
  manual | import | legacy`），只用于排查，不参与任何判定；`legacy` 只用于修复过旧数据里
  被整段 JSON 污染的 source。
- `extra` 是入口私有字段（`scroll` / `lang` …），其它端原样保留。旧扩展写的
  `extra.highlight` 仍兼容读取并迁移成 `state.highlights`，但新写入不再产生它。

### D3 — 身份：由 canonical URL 派生，规则版本化

```
id = lowercase(hex(sha256(canonical_url)))[0:12]
```

内容派生 ID 而不是 UUID：同一个页面无论从哪台设备、哪个浏览器收藏，都落到同一个文件。
**去重免费，写冲突归零。**

`canonicalize(url)` **v1**（`id_algo = 1`）：

1. scheme 与 host 小写；host 含非 ASCII 时先转 IDNA
2. 丢弃 fragment
3. 丢弃追踪参数：`utm_*`、`fbclid`、`gclid`、`msclkid`、`yclid`、`mc_cid`、`mc_eid`、
   `igshid`、`spm`、`from`、`share_source`、`ref`、`ref_src`、`__twitter_impression`
4. 剩余 query 按 key 再按 value 排序；完全相同的 `key=value` 去重；空 query 丢弃
5. 去掉默认端口（80/443），非默认端口保留
6. 空 path 归一为 `/`；非 `/` 时去掉尾部 `/`
7. 只解码 unreserved 的 percent-encoding（`%7E` → `~`），保留 `%2F` 等
8. **不改写 scheme**（http 与 https 视为不同条目）
9. **path 大小写不动**（`/Path` 与 `/path` 可能是不同资源）

向量固化在 `docs/spec/canonicalize-v1.tsv`，Kotlin 与 JS 的单测逐行读同一份文件。

> ⚠️ **规则一旦上线就冻结。** 改规则会让同一 URL 产生新 ID、造成重复条目。
> 要改时把 `id_algo` 抬到 2 并写一次性迁移，所以 `id` 旁边永久保留 `id_algo`。

### D4 — 一文件一条，而不是单个 data.json

`items/<id 前 2 位>/<id>.json`（256 个分片目录，避免单目录堆几千个文件）。

- 改 1 条只产生 1 个 blob 变化，增量传输几百字节；
- git 层面永不冲突（不同 ID = 不同文件）；
- 首次同步可以用 1 个请求拉 zipball 全量。

单个 `data.json` 每次同步要全量 GET + 全量 PUT，JSON 合并还得自己写，已否决。

收藏夹（可嵌套）另存注册表 `collections.json`：小文件、全量覆盖，
和书签合并进同一次 commit，不额外消耗推送配额。

注册表是 App 端唯一会写的收藏夹来源：浏览器扩展只写条目、**不写** `collections.json`
（它只保存单条书签，写全量覆盖的文件会引入 422 重拉合并的并发问题，见 D5）。
所以 App 的收藏夹树 = 注册表 ∪ 条目 `collections` 里出现过的路径，派生节点只在内存里、
不落库也不标 dirty；它们用同一个 `sha256(path)` 派生 id，一旦在 App 里改名/移动/建子级，
落库的就是同一条记录，不会出现重复收藏夹。墓碑优先：路径或它的任一祖先被删过就不再派生。

### D5 — 同步：乐观并发 + 批量提交

- **拉取**：带 `If-None-Match` 读 head ref，304 即无变化且**不计配额**；首次同步、
  tree 被截断、本地没有 remote blob 快照、或变更文件超过 20 个时用 zipball 全量，
  其余走 tree + 逐 blob。读不懂的远端条目/收藏夹注册表不确认 `sync.etag`（ADR 0011 D11.2）。
- **推送**：新建 tree（文件内容内联，不需要逐个建 blob）→ commit → 更新 ref。
  改 1 条和改 100 条同样是 3 个内容创建请求；成功后按本地 `rev` 只清仍未变化的 `dirty`，
  推送期间用户刚做的编辑不会被误清。
- **冲突**：更新 ref 返回 422/409 说明另一设备期间推过，最多重试 5 次并指数退避；
  重试前先重拉并按 LWW/字段级 LWW 重新合并（含 `collections.json`），再判定本地改动是否还有效。
- **初始化**：空仓库先用 Contents API 写初始 `README.md` 建第一个 commit；配置的分支不存在
  时从默认分支建 ref，仓库有历史但分支缺失则先拉一次再推。
- **触发**：App 启动、退到后台、最后一次本地改动后 60 秒防抖、WorkManager 15 分钟周期、
  元数据抓取完成后、分享目标修改已有条目归类后立即安排一次后台同步，以及用户手动下拉
  刷新/点 sync chip。
  **没有前台自动轮询**（定时器）—— 手动刷新不是轮询，只是让用户不必等下一个时机；
  条件请求 304 也只在上面这些时机里省配额。

### D6 — 冲突与删除

- **跨 ID 冲突不存在**（不同文件）。
- **同 ID 冲突**（同一 URL 在两台设备并发编辑）：按 `updated_at` 取新（LWW）；
  时间戳相等时按 `device` 字典序决胜，保证两端算出同一个赢家，否则会互相覆盖形成震荡。
  前提是设备时钟大致正确。
- **删除一律软删除**：`deleted: true` 且推进 `updated_at`。硬删会让另一台离线设备
  在下次拉取时"复活"该条目。
- **墓碑只写最小事实**：保留 `schema / id / id_algo / canonical_url / created_at /
  updated_at / device`，标题摘要封面标签全部丢弃（~700B → ~150B），
  这样翻仓库时一眼能看出它是死的；本地库仍保留完整数据（远端墓碑合入时也不清本地正文），
  所以本机恢复不受影响。另一台设备需要完整正文时从 git 历史恢复（回收站的
  「从 git 历史恢复全文」/ `restoreFromHistory`）。
- **不做自动 GC**：没有服务端就无法判断"所有设备都看到了这条删除"。只提供手动清理，
  并用两个条件压风险：只清 `dirty = 0` 的（否则下次推送会把文件建回来）、
  默认只清超过 30 天的（让离线的未推送改动窗口过去）；另有「全部清理」给测试数据
  或确定已全同步的场景。

### D7 — 配额预算（GitHub 官方文档核对）

| 限制 | 数值 | 影响 |
|---|---|---|
| 主限额（PAT） | 5,000 请求/小时 | 拉取用不满 |
| **内容创建限额** | **80/分钟、500/小时** | ⚠️ 真正的瓶颈 |
| 并发 / 单端点 | 100 / 900 点每分钟 | 无影响 |
| **304 响应** | **不计入配额** | 轮询几乎免费 |

一次推送 = 3 个内容创建请求（tree / commit / ref），500 ÷ 3 ≈ **166 次推送/小时**。
**红线：绝不为单条书签建 commit** —— 逐条提交会在 17 分钟内打满 500/h 并触发 429。

### D8 — 凭据

Fine-grained PAT，只授权单个仓库的 `Contents: Read and write`，有效期 1 年。

- Android：Keystore 里的 AES-256-GCM 密钥加密后存 SharedPreferences；扩展：`storage.local`。
- **绝不**写入 git、日志、崩溃上报。
- 轮换：新 PAT → 各端更新 → 撤销旧的。
- 扩展不发布到公开商店、不内置 PAT；只能本机加载。

### D9 — 正文归档不进这个仓库

`items/*.json` 只存元数据 + ≤600 字符的 `excerpt`。HTML 快照 / 截图会让仓库涨到几百 MB，
手机端首次 zipball 直接不可用，且 Git 对二进制极不友好。

正文归档是独立问题（候选：Cloudflare R2 + Worker 抓取），与本 ADR 解耦，随时可加。

## 否决的替代方案

| 方案 | 否决原因 |
|---|---|
| Gist | secret ≠ private；无原子多文件提交；无法走 git 协议 |
| 单个 `data.json` | 每次全量读写；git 无法有效合并 JSON；改一条要重传全量 |
| Syncthing / 文件同步 | Android 端官方已停止维护；冲突丢给用户，不适合结构化数据 |
| 自建 VPS + Postgres | 违反"零运维"约束 |
| Cloudflare Worker + D1/R2 | 现在不必要；留作正文归档的 v2 |
| Raindrop / Linkding API | 只是做客户端，没解决"自己的数据"这个诉求 |

## 代价（接受这些才换来上面的好处）

- 写入受 500/h 内容创建限额约束，必须批量提交。
- 提交历史噪音大（每次同步一个 commit），换来误删可恢复、改动可审计。
- 跨设备延迟是 15 分钟级，不是实时。
- PAT 明文能力存在于每台设备上；1 年轮换 + 只授权单仓库把损失压到最小。
- Git Data API 的心智负担高于 REST CRUD，三端各实现一次同步层是真实成本。
