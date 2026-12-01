# ADR 0002 — 用私有 GitHub 仓库做同步后端

- **状态**: Accepted
- **日期**: 2026-12-01
- **相关**: ADR 0001（采集架构，待补）

## 背景

个人自用项目。设备：

| 设备 | 浏览器 / 客户端 |
|---|---|
| PC | Firefox、Chrome（MV3 扩展） |
| 手机 | Firefox（MV3 扩展）、Quetta（Chromium fork，MV3 扩展） |
| 手机 | XFlow APK（`ACTION_SEND` 分享目标） |

特征决定了约束：

1. **单用户，多设备**，写频率低（每天几条到几十条），读频率中等。
2. **不想维护服务器**。不跑 VPS、不跑 Cloudflare Worker、不要数据库。
3. 数据量小：预期 5 年内 ≤ 20k 条元数据（每条 ~400 B → 合计 ~8 MB）。
4. 元数据和正文归档必须分开考虑：正文快照会把任何 Git 方案撑爆。

目标：找一个**免费、有版本历史、有备份、零运维**的多设备同步通道。

## 决策

### D1 — 传输通道：私有 GitHub 仓库 + REST API

用**一个私有仓库**作为唯一真源，客户端通过 GitHub REST API（Git Data API）读写。

不用 Gist。理由：

1. **secret gist 不是私有的**，只是"未列出"（unlisted）。拿到 URL 即可读，可能被索引。书签里会出现内网地址和私人笔记。
2. Gist API 没有原子多文件提交，改一条要 PATCH 全量。
3. Gist 无法用 `git` 协议绕过 API 限额。

不用自建后端：违反约束 2。不用 Cloudflare Worker + D1：留作 v2 存正文归档时的备选（见"未决问题"）。

### D2 — 统一采集载荷（capture payload）

所有入口（桌面扩展 / 移动扩展 / 分享目标 / 手动新增）都必须产出**同一个结构**，后端只有一条入库路径。新增入口不需要改存储层。

```jsonc
{
  "schema": 1,
  "id": "3fa8c1d2e4b5",          // 见 D3，由 canonical_url 派生
  "id_algo": 1,                  // 见 D3，canonicalization 版本

  "url": "https://example.com/post?utm_source=x#frag",
  "canonical_url": "https://example.com/post",

  "title": "Async Rust in practice",
  "excerpt": "前 2000 字符纯文本，可空",
  "cover": "https://...",        // OG image，可空
  "favicon": "https://...",      // 可空

  "tags": ["rust", "async"],
  "collections": ["engineering"],

  "created_at": "2026-01-02T03:04:05Z",   // 写入后永不修改
  "updated_at": "2026-01-02T03:04:05Z",   // 任一次修改都必须推进
  "deleted": false,                        // 软删除标记

  "source": "ext-firefox-desktop",         // 见下表
  "device": "pc-firefox",                  // 稳定设备标识，用于排查
  "extra": {}                              // 入口自定义字段，见下
}
```

`source` 枚举：`ext-chrome | ext-firefox-desktop | ext-firefox-android | ext-quetta | share-android | manual | import`

`extra` 是**入口私有**字段，其它端必须原样保留、不得丢弃：

```jsonc
{ "highlight": "选中的那段文本", "scroll": 0.42, "lang": "zh", "read_at": null }
```

**硬性规则：客户端读到未知字段必须原样写回。** 否则新端加的字段会被旧端静默抹掉——这是最容易埋雷的地方。

### D3 — 身份：由 canonical URL 派生，规则版本化

```
id = lowercase(hex(sha256(canonical_url)))[0:12]
```

选内容派生 ID 而不是 UUID 的原因：同一个页面不论从哪个浏览器、哪台设备保存，都会落到同一个文件。**去重免费，写冲突归零。**

`canonicalize(url)` 算法 **v1**（`id_algo = 1`）：

1. scheme 与 host 转小写；host 含非 ASCII 时先转 IDNA/punycode
2. 丢弃 fragment（`#...`）
3. 丢弃追踪参数：`utm_*`、`fbclid`、`gclid`、`msclkid`、`yclid`、`mc_cid`、`mc_eid`、`igshid`、`spm`、`from`、`share_source`、`ref`、`ref_src`、`__twitter_impression`
4. 剩余 query 按 key、再按 value 排序；完全相同的 `key=value` 去重；空 query 丢弃
5. 去掉默认端口（http:80、https:443），非默认端口保留
6. 空 path 归一为 `/`；path 非 `/` 时去掉尾部 `/`
7. 只解码 unreserved 的 percent-encoding（`%7E` → `~`），保留 `%2F` 等保留字符的编码
8. **不改写 scheme**（http 与 https 视为不同条目）
9. **path 大小写不动**（`/Path` 与 `/path` 可能是不同资源）

已固化的测试向量见 `docs/spec/canonicalize-v1.json`，三端必须全部通过。

> ⚠️ **规则一旦上线就冻结。** 改动规则会让同一 URL 产生新 ID，造成重复条目。需要改时：`id_algo` 递增到 2，并写一条一次性迁移，把旧 ID 的条目合并到新 ID。因此 `id` 旁边永久保留 `id_algo`。

### D4 — 存储布局

```
repo (private)
├── meta.json                       # {"schema": 1, "id_algo": 1}
├── collections.json                # 集合与已知标签枚举（小，全量覆盖）
├── items/
│   ├── 3f/3fa8c1d2e4b5.json
│   ├── 3f/3f07ab99c2de.json
│   └── a1/a1bc44e09012.json
└── tombstones/                     # 可选：见 D6 的 GC 说明
```

- 每条书签一个文件，放在 `items/<id 前 2 位>/<id>.json`：256 个分片目录，避免单目录堆几千个文件。
- 选"每条一文件"而不是一个大 `data.json`：
  - 改 1 条只产生 1 个 blob 变化，增量传输几百字节；
  - **git 层面永不冲突**（不同 ID = 不同文件）；
  - 首次同步可以用 1 个请求拉 zipball 全量。
- 一个大 `data.json` 的做法每次同步要全量 GET + 全量 PUT，且 JSON 合并需要自己写，已被否决（见"否决的替代方案"）。

### D5 — 同步算法

#### 拉取

```
首次（本地为空）:
  GET /repos/{o}/{r}/zipball/main        # 1 个请求拿全量

增量:
  1. GET /git/ref/heads/main             # 带 If-None-Match
     → 304 即无变化，结束。304 不计入配额。
  2. GET /git/commits/{sha}              # → tree_sha
  3. GET /git/trees/{tree_sha}?recursive=1   # → path → blob_sha 列表
  4. 与上次记住的 (path → blob_sha) 求差集
  5. GET /git/blobs/{sha}                # 只取变化的，通常 0~5 个
```

blob 内容按 sha 不可变，可**永久本地缓存**；重复请求还会命中 304（免费）。

#### 推送（乐观并发 + 重试）

```
1. GET /git/ref/heads/main             ← 新鲜读，不用 ETag
2. GET /git/commits/{sha}              → tree_sha
3. POST /git/trees
     { "base_tree": tree_sha,
       "tree": [ {"path": "items/3f/3fa8c1d2e4b5.json",
                  "mode": "100644", "type": "blob",
                  "content": "<文件全文>"} , ... ] }
4. POST /git/commits  { message, tree: <新 tree>, parents: [head_sha] }
5. PATCH /git/refs/heads/main  { sha: <新 commit> }
```

- 第 3 步可以内联 `content`，**不需要为每个文件单独建 blob**。改 1 条和改 100 条同样是 1 个请求。
- **必须批量**：所有待推改动合并进 1 个 commit。见 D7 的配额预算。
- 如果第 5 步返回 422/409（说明另一设备期间推过），回到第 1 步重来，最多 5 次，指数退避。重试时按 **(id, updated_at) 逐个 ID 做 LWW** 重新决定本地改动是否还有效。
- 只改 1 个文件时可以走捷径：`GET` + `PUT /contents/{path}`，2 个请求。

#### 触发时机

| 场景 | 动作 |
|---|---|
| 用户保存/编辑了一条 | 只写本地 DB，标记 dirty；**不立刻推** |
| 距最后一次本地改动 ≥ 60 s，或 App 进入后台，或 WorkManager 周期任务 | 合并推送 1 个 commit |
| App 启动 / 用户下拉刷新 | 拉取 |
| 前台轮询 | 每 5 分钟一次条件请求（304 免费） |

### D6 — 冲突与删除

- **跨 ID 冲突：不存在**（不同文件）。
- **同 ID 冲突**（同一 URL 在两台设备同时被编辑）：按 `updated_at` 取新者（LWW）。若时间戳相等，按 `device` 字典序决胜，保证确定性——否则两台设备会互相覆盖形成震荡。
- 时间戳要求**设备时钟大致正确**；错误可以容忍（LWW 只用于同一条记录的并发编辑，极少发生）。
- **删除用软删除**：`deleted: true` 且推进 `updated_at`。硬删除会让另一台离线设备在下次拉取时"复活"该条目。
- **墓碑不做自动 GC**。理由：没有服务端就无法判断"所有设备都已看到这条删除"。

#### D6 补充：墓碑瘦身 + 手动清理（2026-12）

最初的实现把整条书签原样留在仓库里、只把 `deleted` 置为 true，结果**死书签在仓库里
看起来和活的一样**，而且占了不必要的空间。两个调整：

**1. 墓碑只写最小事实。** 序列化时，已删除的条目只保留
`schema / id / id_algo / canonical_url / created_at / updated_at / device / deleted`，
标题、摘要、封面、标签全部丢弃。本地数据库仍保留完整数据，所以“恢复”不受影响。
体积从 ~700B 降到 ~150B，更重要的是：翻仓库时一眼就能看出它是墓碑。

**2. 提供手动清理。** 设置页可以真正从仓库删掉墓碑文件
（Git Data API 的 `sha: null`树条目）。仍然**不做自动 GC**，但把判断权交给用户，
并用两个条件把风险压到最小：

- 只清 `dirty = 0` 的墓碑 —— 否则下次推送会把文件重新建出来
- 默认只清**超过 30 天**的，让"另一台设备还有未推送改动"的窗口过去
- 另有一个“全部清理”（不分年龄），带更强的警告，给测试数据/确定已全同步的场景

复活风险其实很窄：只有“另一台设备上存在这些条目的**未推送**改动”时才会发生。
如果只是拉取过（clean），下次拉取发现路径消失会跟着本地删。

- **墓碑约 150 B/条**，且可手动清除，不再是无期限堆积。

### D7 — 配额预算（已按 GitHub 官方文档核对）

| 限制 | 数值 | 影响 |
|---|---|---|
| 主限额（PAT） | 5,000 请求/小时 | 拉取用不满 |
| 内容创建限额 | **80/分钟、500/小时** | ⚠️ 真正的瓶颈 |
| 并发 | 100 | 无影响 |
| 单端点 | 900 点/分钟 | 无影响 |
| **304 响应** | **不计入配额** | 轮询几乎免费 |

- 一次推送 = 3 个内容创建请求（tree / commit / ref）。500 ÷ 3 ≈ **166 次推送/小时**，远超需求。
- 一次拉取 = 2~4 个普通请求，且大部分返回 304。
- **红线：绝不为单条书签建 commit。** 逐条提交会在 17 分钟内打满 500/h 并触发 429。

### D8 — 凭据

- **Fine-grained PAT**，只授权单个仓库的 `Contents: Read and write`，有效期 1 年。
- 存放：Android 端进 `EncryptedSharedPreferences`（Keystore 支撑）；扩展端进 `storage.local`。
- **绝不**写入 git、日志、崩溃上报。
- 轮换流程：新 PAT → 各端更新 → 撤销旧 PAT。写在 README 里。
- 扩展**不要**发布到公开商店并内置 PAT。要么 unlisted，要么本地加载。

### D9 — 正文归档不进这个仓库

`items/*.json` 只存元数据 + ≤2000 字符的 `excerpt`。

理由：HTML 快照/截图会让仓库涨到几百 MB，手机端 zipball 首次同步直接不可用，且 Git 存储的是压缩文本，对二进制极不友好。

正文归档是**独立问题**，见"未决问题"。

## 后果

**好的**

- 零成本、零运维，不依赖任何第三方服务的生命周期。
- git 历史 = 天然版本控制 + 误删恢复 + 审计。改坏了 `git revert`。
- 手机上用 GitHub App 就能直接看/改数据，紧急情况下可手动修。
- 新增设备接入只需一个 PAT，没有注册流程。

**坏的**

- **写入受 500/h 内容创建限额约束**，设计上必须批量提交。
- 提交历史噪音大（每次同步一个 commit，一年几千个）。可接受，且换来误删恢复能力。缓解：tree 无变化时不提交。
- **没有实时推送**，跨设备延迟 = 轮询间隔（5 分钟）。
- PAT 明文存在于每台设备上；设备失窃 = 仓库失窃。1 年轮换 + 只授权单仓库把损失控制住。
- 首次同步在条目多（>5k）时 zipball 会偏慢。
- 依赖 GitHub 的 API 语义（Git Data API 心智负担高于 REST CRUD），三端各实现一次同步层是真实成本。

## 否决的替代方案

| 方案 | 否决原因 |
|---|---|
| Gist | secret ≠ private；无原子多文件提交；无法走 git 协议 |
| 单个 `data.json` | 每次全量读写；git 无法有效合并 JSON；改一条要重传全量 |
| Syncthing / 文件同步 | Android 端官方已停止维护；冲突留给用户解决，不适合结构化数据 |
| 自建 VPS + Postgres | 违反"零运维"约束 |
| Cloudflare Worker + D1/R2 | 现在不必要；留作正文归档的 v2 方案 |
| 用 Raindrop / Linkding API | 那只是做客户端，没有解决"自己的数据"这个诉求 |

## 未决问题

1. **正文归档存哪**（截图 / readability 全文 / 全文搜索）。候选：Cloudflare R2（10 GB 免费、无出网费）+ 一个 Worker 做抓取。与本 ADR 解耦，随时可加。
2. **Quetta 能否复用同一份 MV3 manifest 直连 Chrome Web Store 之外加载**，待实测。
3. Firefox for Android 的扩展是否与桌面共用同一份代码（预计只需加 `browser_specific_settings`，待验证）。
4. 是否引入本地全文搜索（Room FTS4）——取决于 `excerpt` 的长度是否够用。

## 实施顺序

1. 三端共享的 **capture payload + canonicalize v1 + repo 布局**（即本文档）——最贵的部分是协议，先冻结。
2. MV3 扩展（桌面 Chrome / Quetta 共用；Firefox 加 manifest 差异）。
3. APK 端：Room 镜像 + 同步层 + `ACTION_SEND` 分享目标。
