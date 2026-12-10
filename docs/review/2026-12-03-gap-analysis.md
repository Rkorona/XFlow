# XFlow 差距分析：从「收藏入口」到「日常书签管理器」

- **日期**：2026-12-03
- **范围**：当前 HEAD 的 Android 端 + MV3 扩展 + 文档/ADR；分析之后按 §13 的顺序进入实施。
- **方法**：逐层读代码（`app/src/main/kotlin`、`extension/src`、`docs/`），按「每天真实会走的路径」找摩擦点，再对照 Chrome/Firefox 书签、Raindrop、Pocket 的基线能力。
- **实施状态**：Phase 0–4 均已完成（2026-12-04）：止损/可观测、组织/检索、数据保险、字段级状态、重复/坏链；另有 §17 source 自嵌套导崩溃热修、§20 URL 输入容错。
- **结论先行**：XFlow 的**数据层和采集层已经比多数同类项目扎实**；真正缺的不是「更多功能」，而是**消费端闭环**——桌面端只能存不能查/管，组织与检索还停在「能加不能减」，同步状态对用户不可见。把这三件事补齐，它才可能替代浏览器书签栏；否则它只是一个很好的「稍后整理」收件箱。

---

## 0. 六句话结论

1. **桌面端没有「库」**：扩展 popup 只能保存，不能列表、搜索、打开、编辑、删除。桌面浏览器里你无法用 XFlow 替代书签栏（P0）。
2. **组织只完成了「加法」**：能加标签/收藏夹，不能批量移除、不能移动书签/收藏夹、不能拖拽、没有全选、没有固定。（P0，Phase 1 已补批量减法/移动/全选/撤销；拖拽和固定仍在后续）
3. **检索漏了标签**：搜索只覆盖 `title / url / excerpt`，`#前端` 这种最常用的入口搜不到；没有操作符、没有匹配高亮、收藏夹页也没有搜索/排序。（P0；标签已进 Phase 0，其余 Phase 1）
4. **同步状态不可见**：首页绿点只表示「配置了」，不表示「同步健康」；后台失败只进 logcat；没有待推送数、没有下拉刷新、没有并发互斥。（P0，Phase 0 已修，见 §14）
5. **首次配置有真实阻塞**：空仓库（无 commit）的首次推送路径很可能直接 409；分支不存在时抛原始 404；没有引导。（P0，Phase 0 已修，真仓库验收待做，见 §14）
6. **阅读类能力几乎为零**：没有收藏/固定、没有已读/稍后读、没有笔记；扩展已经抓到的 `extra.highlight` 在 App 里从来没被显示过，且第二次保存无法更新（P1）。

### 如果只做三件事

1. **修首次配置 + 让同步状态可见**（4.1 / 4.3）——先建立信任，否则后面所有功能都建立在「不知道有没有存上」上。
2. **桌面端全页库**（4.2）——决定它能不能替代书签栏，而不是手机上的第二仓库。
3. **组织减法 + 标签检索**（4.4 / 4.5）——决定日常整理是 2 步还是 10 步。

---

## 1. 现在强在哪（别为了对标改坏）

这些是 XFlow 相对 Raindrop/浏览器书签的**真实差异点**，后续加功能时不要顺手破坏：

| 能力 | 现状 | 为什么重要 |
|---|---|---|
| 内容派生 ID | `id = sha256(canonical_url)[0:12]`，两端同一份夹具 | 同一页面从任何设备收藏都落到同一条，去重免费 |
| 归一化契约 | `docs/spec/canonicalize-v1.tsv` + Kotlin/JS 双端逐行测试 | 这是全项目最值钱的测试资产 |
| 软删除 + 墓碑 | 删除写 `deleted:true`，保留最小事实 | 离线设备不会把删掉的条目「复活」 |
| 批量提交纪律 | 一次推送一个 commit，60s 防抖 + 队列 | 直接对应 GitHub 500/h 内容创建限额这条红线 |
| 元数据抓取 | 编码回退、512KB 上限、重定向后解析相对链接、只填空字段 | 中文站/客户端渲染站点的真实坑都踩过了 |
| 未知字段保留 | `Item.toJson(baseRaw)` 原地改已知字段 | 三端演进不会互相抹字段 |
| 动效/主题 | Motion 2.0 token + 共享元素 + 对比度测试 | 观感已经不像「个人练手项目」 |
| 文档守门 | `DocsTest` 检查 ADR 引用与文档路径 | 文档腐化被测试拦住，很少见 |

**判断**：不要为了「像 Raindrop」去引入后端、实时推送、公开分享。XFlow 的定位应该是「数据完全自有、零运维的个人书签库」，对标的是**日常闭环**，不是功能数量。

---

## 2. 用一天的真实路径看摩擦

| 时间 | 场景 | 现在会发生什么 | 摩擦等级 |
|---|---|---|---|
| 07:50 | 手机浏览器分享一篇文章 | Toast「已收藏」，进默认位置；整理要再打开 App | 中 |
| 09:30 | 在桌面 Chrome 想找昨天存的东西 | 打不开库；只能掏手机，或去 GitHub 网页翻 JSON | **高** |
| 10:00 | 想给 20 条去掉某个标签 | 批量工具栏只有「加标签 / 加入收藏夹 / 删除」 | **高** |
| 10:10 | 想把一个收藏夹整体挪到另一个下面 | 只能改名，不能移动 | 中 |
| 12:00 | 搜「前端」 | 标题/URL/摘要里没有这两个字就搜不到，哪怕打了 `#前端` 标签 | **高** |
| 14:00 | 同事问某条链接 | 详情页「分享链接」可用 | 低 |
| 18:00 | 地铁上存 3 条 | 本地成功，但不知道什么时候推上去、有没有失败 | 中 |
| 21:00 | 整理收藏夹 | 不能拖拽、不能批量移出、收藏夹页不能搜索 | 中 |
| 周末 | 想备份/迁移 | 只有 Netscape HTML（未分组条目还丢 `ADD_DATE/TAGS`） | **高** |

> 这张表就是后文 P0 的来源：**桌面查找、批量减法、标签检索、同步可见、可迁移**。

---

## 3. 对标矩阵

图例：✅ 完整；⚠️ 有但不够；❌ 没有；— 不适用。

| 能力 | Chrome/Firefox 书签 | Raindrop | XFlow | 判定 |
|---|---|---|---|---|
| 桌面一键收藏 | ✅ 星标/右键/快捷键 | ✅ | ⚠️ 仅 popup | 缺右键/快捷键 |
| 桌面查找与管理 | ✅ 书签管理器 | ✅ 全页库 | ❌ | **P0** |
| 移动收藏 | ✅ 分享 | ✅ | ✅ 分享目标 | 好 |
| 移动查找/整理 | ✅ | ✅ | ✅ | 好，但缺批量减法 |
| 嵌套收藏夹 | ✅ | ✅ 集合 | ✅ | 好 |
| 标签 | Firefox ✅ | ✅ | ✅ | 好 |
| 收藏/固定 | ❌ | ✅ | ❌ | P1 |
| 已读/稍后读 | ❌ | ✅ | ❌ | P1 |
| 高亮/笔记 | ❌ | ✅ | ⚠️ 只存不显 | P1 |
| 全文/正文归档 | ❌ | ✅ | ❌ | P1/v2 |
| 搜索 | ✅ 标题/URL | ✅ 全文+操作符 | ⚠️ 无标签 | **P0** |
| 排序/筛选 | ⚠️ | ✅ | ⚠️ 三种排序 | P1 |
| 拖拽/移动 | ✅ | ✅ | ❌ | **P0/P1** |
| 批量编辑 | ⚠️ | ✅ | ⚠️ 只加不减 | **P0** |
| 导入/导出 | ✅ HTML | ✅ 多格式 | ⚠️ 仅 HTML | **P0/P1** |
| 去重 | ✅ URL | ✅ | ✅ canonical | 强 |
| 软删除/回收站 | ❌（部分） | ✅ | ✅ | 强 |
| 跨设备同步 | ✅ 实时 | ✅ 实时 | ⚠️ 15 分钟级 | 可接受 |
| 版本历史/回滚 | ❌ | ❌ | ⚠️ 仓库有，无 UI | P1 |
| 数据归属 | 厂商云 | 厂商云 | ✅ 自己的 Git | 强 |
| 离线可用 | ✅ | ⚠️ | ⚠️ 仅本地缓存 | P2 |
| 公开分享/协作 | ❌ | ✅ | ❌ | 不做（与定位冲突） |
| 浏览器集成 | 原生 | 扩展 | ⚠️ 只存 | **P0** |

---

## 4. P0：不做就不能当主力

### 4.1 首次配置与空仓库（真实阻塞）

**现象/证据**

- `SyncEngine.tryHead()` 把 `409` 当成「仓库还没有 commit」，随后直接走 tree → commit → `updateRef`；但空仓库这条路**从来没有被 bootstrap 过**：
  - GitHub 文档「Using the REST API to interact with your Git database」明确说空仓库的 Git Data API 返回 `409 "Git Repository is empty"`，建议先用 Contents API 建初始内容；近期实践也是先用 `PUT /contents/README.md` 建首个 commit。
  - 即使 tree/commit 能建，`GitHubClient.updateRef()` 用的是 `PATCH /git/refs/heads/{branch}`——**PATCH 不能创建不存在的分支**（需要 `POST /git/refs`）。
  - 具体卡在 createTree 还是 updateRef 取决于 GitHub 当前行为，但两端都没有「先初始化仓库」这一步，必须补上并用真仓库测试。
  - 扩展端 `headSha()` 至少把 404 当空仓库并用 `createRef()`，但同样没有 Contents API bootstrap；两端行为也不一致。
- `GitHubClient.getRefHead()` 不处理 404：配置了不存在的分支（或仓库默认分支不是 `main`）时，用户看到的是原始 `GitHub API 404: Not Found`。
- `testConnection()` 只 `GET /repos`，不检查分支是否存在、PAT 是否有 `Contents: Read and write`；「连通正常」之后第一次推送才失败。
- 没有首次引导：用户必须从 README 自己知道「建私有仓库 → 建 fine-grained PAT → 勾 Contents RW」。首页在未配置时只是一张空列表。

**建议**

1. 增加 `bootstrapRepoIfEmpty()`：空仓库时用 `PUT /repos/{owner}/{repo}/contents/README.md` 建一个初始 commit（或先让用户勾选 Add README），再走正常的 tree/commit/ref 流程；有 commit 但分支不存在时用 `POST /git/refs` 从默认分支创建。
2. `tryHead` 区分 `404 / 409 / 422 "Git Repository is empty"`，分别给出「分支不存在」「仓库为空」「PAT 无权限」的可操作文案。
3. `testConnection` 增加：`GET /git/ref/heads/{branch}` + `repo.permissions.push`；明确告诉用户缺的是哪一项。
4. 设置页做三步引导卡（新建私有仓库 / 建 PAT / 粘贴并测试），带 `https://github.com/new` 与 PAT 设置页深链；未配置时首页显示 setup banner。
5. 加 `SyncEngineTest`（MockWebServer）覆盖空仓库、分支不存在、无写权限三条路径。

**验收**：新建一个**完全空**的私有仓库 → 填配置 → 保存并同步 → 成功产生第一个 commit；分支写错 → 明确提示；只读 PAT → 明确提示。

**成本**：2–3 人日（含测试）。**风险**：低。

---

### 4.2 桌面端「库」：扩展不能只是保存按钮

**现象/证据**

- `extension/src/popup.js` 只有：抓当前页元数据 → 填标题/摘要/封面 → 手输逗号分隔的标签/集合 → 保存。没有列表、搜索、打开、编辑、删除。
- 扩展**从不拉取库**：`queue.flush()` 只对队列里的每一条 `readItem()` 再 push；没有 tree/index 读取。也就是说桌面端根本不知道你有哪些书签。
- 没有 `contextMenus` / `commands` / `tabs` / `bookmarks` 权限；不能右键收藏、不能快捷键、不能保存所有标签页、不能导入浏览器书签。
- 标签/集合是自由文本：打错一个字母就新建一个集合，事后只能在手机上清理。

**为什么是 P0**：这是「不弱于浏览器书签」的硬门槛。日常查找大多发生在桌面；如果桌面只能存不能查，XFlow 就永远只是手机上的第二仓库。

**建议**

- 做一个扩展全页库（`options.html` 升级，或独立 `library.html`）：
  - 列表/网格、搜索（标题/URL/标签/集合/摘要）、排序、按标签/集合筛选；
  - 打开（新标签页）、编辑标题/标签/集合、删除（软删除）；
  - 批量：加/移除标签、移动集合、删除；
  - 采集增强：右键菜单、`Ctrl+Shift+D`、保存所有标签页、从浏览器书签导入、标签/集合自动补全、保存前重复提示。
- **数据获取方式（关键，别逐条 GET blob）**：
  - **方案 1（推荐）**：首次打开库时用 `GET /repos/{owner}/{repo}/zipball/{branch}` 一次拿全量（1 个请求），在扩展里解析成 IndexedDB 的本地索引；之后每次打开先 `GET /git/ref/heads/{branch}`（带 ETag，304 免费），有变化再 `getTree` + 只拉变更的 blob。索引是纯派生缓存，可随时重建，不往仓库加文件。
  - **方案 2**：在仓库根加派生 `index.json`（或按 id 前缀分 16 片），与 items 在同一个 commit 原子写入；扩展用 ETag 增量刷新。好处是增量小；坏处是多一个需要维护一致性的文件，且并发 push 时要重读合并（和 `collections.json` 同类问题）。
  - 不建议「tree + 逐条 blob」：1000 条就是 1000 个请求，直接撞 5000/h。
- 桌面库的搜索在本地索引上做（标题/URL/标签/摘要），不要每次请求 GitHub。
- 导入浏览器书签用 `chrome.bookmarks`（Firefox `browser.bookmarks`）读树，映射成嵌套集合 + 一次 commit，比让用户导出 HTML 再进手机导入顺得多。

**验收**：在 Chrome 里把 XFlow 当书签管理器用一周：不打开手机也能完成 90% 的「找一条 → 打开 → 改标签 → 删掉」。

**成本**：10–15 人日（库 UI 6–8，索引/同步 4–6，采集增强 3–4）。**风险**：中（zipball 体积、IndexedDB 索引一致性）。

---

### 4.3 同步的可观测与可控

**现象/证据**

- 首页状态点（`HomeDashboardComponents`）：`syncing` / `configured` / 其它。`configured` 只看 `Settings.isConfigured`，**PAT 过期、仓库被删、分支写错都仍然显示绿色「已连接」**。
- 后台同步（WorkManager、metadata worker、60s 防抖）失败时 `announce=false`，用户看不到；失败信息不落库、不发通知，只有 logcat。
- 设置页「上次同步」是原始 ISO 字符串（`2026-12-03T17:01:00Z`），且只在设置页，不在首页。
- 没有下拉刷新、没有「立即同步」入口（只有设置页按钮）。
- 没有「待推送 N 条 / 上次失败原因」的常驻 UI；`dirty` 只在数据库里。
- `SyncEngine.sync()` 没有互斥：ViewModel 初始化同步、60s 防抖、`SyncWorker` 周期任务、`MetadataWorker` 收尾同步可以同时跑。Store 有锁，但两次 sync 的 pull/push 会交错，产生重复 commit/重复拉取；极端情况下两个 LWW 判定以不同顺序执行。
- 扩展的失败原因留在 `storage.local` 的 `lastError`，只在 options 页显示，popup 里看不到。
- 扩展「清空队列」没有二次确认（`options.js`），误点会丢未推送收藏。

**建议**

1. 首页顶部一个 **sync chip**：`已同步 · 3 分钟前` / `待推送 3 条` / `上次失败：PAT 无效 ↻`；点击展开/重试。设置页的 ISO 改成相对时间（点开显示精确时间）。
2. 持久化 **last outcome**（时间、pulled/pushed、错误分型）到 `kv` 或设置；后台失败也写。可选：失败通知（API 33+ 需 `POST_NOTIFICATIONS`）。
3. `SyncEngine` 内加 `Mutex`（或 `AppContainer` 级 single-flight），所有入口共用；`SyncWorker` 与前台同步不再可能并发。
4. 加下拉刷新（首页/收藏夹）与主页「立即同步」；收藏夹页也支持。
5. 错误分型与文案：
   - 401 → PAT 无效/过期（附「去 GitHub 更新」）
   - 403 → 权限不足 **或** 限流（显示 `x-ratelimit-reset` 倒计时）
   - 404 → 仓库/分支不存在
   - 409/422 → 空仓库 / 非快进（重试后仍失败→「另一台设备正在推送，稍后再试」）
   - 网络 → 离线，保留待推送
6. 诊断页：最近 10 次同步（时间、结果、计数、耗时、错误）、dirty 数、metadata 队列、DB 大小、复制到剪贴板。个人项目排障时这比日志平台有用。
7. 扩展：popup 显示待推送数与上次错误；清空队列加确认；options 的上次错误可复制。

**验收**：飞行模式改 3 条 → 首页显示「待推送 3」→ 恢复网络自动推；PAT 失效 → 首页红点 + 可操作文案；任何后台失败都不会静默消失。

**成本**：3–5 人日。**风险**：低。

---

### 4.4 组织闭环：从「能加」到「能减、能移、能批量」

**现象/证据**

- 批量工具栏（`SelectionFloatingToolbar`）只有：加标签、加入收藏夹、删除、取消。没有移除标签/移出收藏夹、没有全选、没有移动。
- 书签列表没有全选（收藏夹列表倒是有「全选可见收藏夹」）。
- 收藏夹只能改名/删除；不能移动到另一个父级，也不能拖拽（`renameFolder` 只改最后一段路径）。
- 收藏夹页没有「添加书签」入口，也没有搜索框；所有手动添加都在首页。
- 手动添加（`AddBookmarkSheet`）只有 URL + 标题，不能顺手打标签/选收藏夹。
- 分享目标（`ShareTargetActivity`）是静默 Toast，不能选收藏夹/标签，也不能「保存并打开」。
- 没有固定/收藏（favorite），没有手动排序，收藏夹内固定按 `created_at DESC`。
- 长按只进入多选，没有行级快捷菜单（打开/编辑/复制/删除）。

**建议**

1. **移动**：详情页「收藏夹」改为可多选已有 + 新建；批量「移动到…」；收藏夹列表支持拖拽排序/改父级（至少提供「移动到…」）。
2. **批量减法**：工具栏加「移除标签 / 移出收藏夹」；标签/收藏夹选择器支持「全选/清空」；操作后给可撤销 Snackbar。
3. **全选**：列表工具栏加「全选当前结果」（注意只选当前筛选结果，文案写清楚）。
4. **手动添加补齐**：URL/标题 + 标签 chips + 收藏夹选择（默认记住上次）。
5. **分享目标 quick sheet**：抓取标题的同时弹出 2–3 秒可操作的底部卡片（最近使用的收藏夹/标签 + 保存），不操作则自动保存并退出；避免「存完还要回去整理」。
6. **收藏夹页**：加搜索、加书签、排序（新建/更新/标题）、显示包含子收藏夹的总数。
7. **固定/收藏**：加 `favorite` 字段（同步语义见 §12 决策 3），首页加「收藏」区。
8. **行级操作**：长按菜单（打开/复制链接/编辑/删除）或滑动操作。

**验收**：从「存进来」到「归好类」≤ 2 次点击；给 50 条去掉一个标签 ≤ 3 步。

**成本**：5–7 人日。**风险**：低（主要是 UI 状态与撤销快照）。

---

### 4.5 检索闭环：标签不参与搜索是硬伤

**现象/证据**

- `Store.itemFilter()` 的搜索条件是 `title LIKE ? OR url LIKE ? OR excerpt LIKE ?`，**没有 `tags`**。所以「#前端」这种最自然的入口，只有点标签 chip 才有效，输入框搜不到。
- 没有搜索操作符（`#tag`、`folder:`、`site:`、`is:untagged`、`is:favorite`）。
- 没有匹配高亮、没有命中片段（只显示 excerpt 前两行）、没有「无结果」建议、没有搜索历史。
- 排序只有「最新/最早/标题」，且是客户端排序；没有「最近更新」「按域名」。
- 收藏夹页固定 `created_at DESC`，没有排序。
- `LIKE` 的 `%`/`_` 没有转义：标签或搜索词里带 `%` 会变成通配符（`memberLikePatterns` 只处理了 `/` 的 JSON 转义）。
- 标签/收藏夹筛选互斥（`setTag` 会清空 `collection`，反之亦然），不能叠加。

**建议（先做便宜的，别急着上 FTS）**

1. 搜索条件加 `tags`，并给 `%`/`_` 加 `ESCAPE`；`memberLikePatterns` 同步处理。
2. 支持最小操作符：`#tag`、`folder:路径`、`site:域名`、`is:untagged`、`is:favorite`；解析在 ViewModel 层，SQL 仍然参数化。
3. 结果里高亮匹配词（Compose `AnnotatedString`），只高亮标题/摘要，避免 URL 高亮噪音。
4. 最近搜索（本地 kv，最多 10 条）+ 搜索框聚焦时展示；无结果时给「清除筛选 / 新建这个标签」。
5. 排序加「最近更新」；排序下推到 SQL（`ORDER BY updated_at DESC`），顺手把 `created_at` 之外的分页也放进 SQL。
6. 标签 + 收藏夹筛选改为可叠加。
7. **FTS 决策**：中文 LIKE 在 20k 内够用（`Store` 注释已解释 FTS4 中文分词不可用、FTS5 trigram 需要 API 31）。不要为了「全文检索」现在抬 minSdk；等真的有 20k 且搜索慢，再单独决策（抬 minSdk 或内存索引）。

**验收**：输入「前端」能命中标题/摘要/标签；`site:github.com` 只出 GitHub；搜到 0 条时有下一步动作。

**成本**：3–5 人日（不含 FTS）。**风险**：低。

---

### 4.6 数据可迁移、可恢复：别让「数据在你手里」只停留在 README

**现象/证据**

- 导出只有 Netscape HTML（`BookmarkHtml.serialize`）：未分组条目**没有** `ADD_DATE` 和 `TAGS`；一条属于多个收藏夹会在 HTML 里重复出现。
- 导入只有 HTML；没有 JSON 备份/恢复，没有 Raindrop/Pocket/Chrome JSON 导入。
- 没有「从仓库重建本地库」：DB 损坏或想换机重来，只能清应用数据（设置/队列一起没）。
- 没有 git 历史浏览/回滚 UI；README 强调「有版本历史、可 revert」，但 App 里看不到。
- 回收站恢复跨设备只剩 URL（roadmap 已记）；UI 没有对「无标题墓碑」的解释。
- 备份规则等于没有：`AndroidManifest` 只有 `allowBackup="true"`，**没有引用** `fullBackupContent` / `dataExtractionRules`；`backup_rules.xml` / `data_extraction_rules.xml` 本身也只是注释示例。也就是默认全量备份。后果：
  - `xflow.xml`（含 AES-GCM 加密的 PAT blob）会被云备份，但 Keystore 密钥**不会**；恢复到新机后 `hasToken=false`（静默失效，不解释）。
  - `xflow.db` 会被备份，`device` 也一起恢复 → **两台设备拥有同一个 `device` 标识**。ADR D6 的 LWW 决胜前提被破坏：时间戳相同且 device 相同时两端都判「本地赢」，会互相覆盖形成震荡。
- `Settings.device` 默认是 `android-${Build.MODEL}`：两台同型号手机天然同 id（同类问题）。
- 扩展的 PAT 在 `storage.local` 明文（ADR 已接受，但值得在 options 里写清楚风险与轮换建议）。

**建议**

1. 备份规则：明确排除 `databases/` 与 `sharedpref/xflow.xml`（至少排除 token），或改成 `allowBackup=false` + 自有导出。恢复到新机后提示「请重新输入 PAT」。
2. `device` 改为安装时生成的随机后缀（如 `android-pixel8-3f9a`），存入 **no-backup** 文件；设置页允许改名但保留唯一性校验。
3. 增加 **JSON 导出/导入**：直接导出 `items/*.json` + `collections.json` 的合并包（含未知字段/`extra`/高亮），导入按 id 合并、显示「新增/跳过/冲突」报告。HTML 导出补齐 `ADD_DATE`/`TAGS`（未分组条目也要）。
4. 「维护」里加：
   - **从仓库重建本地索引**（保留 pending/dirty 需确认）；
   - **本地 vs 远端校验**（只读）：显示远端有本地无、本地脏、墓碑；
   - **重试失败的元数据抓取**（现在 3 次失败后 `meta_done=1`，设置页「补全」永远不会再排它）。
5. 回收站：对无标题墓碑显示「只能恢复 URL」；加「从 git 历史恢复」——`GET /repos/{owner}/{repo}/commits?path=items/xx/id.json` 找到删除前那版，再取 parent blob（2–3 个请求，按需触发）。
6. 扩展 options 写明 PAT 存储方式与轮换步骤。

**验收**：新手机填 PAT → 全量恢复（含收藏夹/标签）；误删 30 天后仍能从 git 历史恢复全文；备份恢复后不会出现两台同 `device` 的设备。

**成本**：5–7 人日。**风险**：低（导出/导入纯本地），中（git 历史恢复的 API 边界）。

---

## 5. P1：拉开体验差距

| 功能 | 现状 | 建议 | 成本 |
|---|---|---|---|
| 收藏/固定 | 无 | `favorite` 字段 + 首页「收藏」区 + `is:favorite` 搜索 | 2–3d |
| 已读/稍后读 | 无 | `read`/`read_at` + 「未读」筛选 + 「稍后读」集合 | 3–5d |
| 高亮/笔记 | 扩展抓了 `extra.highlight`，App 从不显示；`item.js` 合并时已有 `extra` 优先，第二次高亮无法更新 | 改成 `highlights: [{quote, note, created_at}]`，详情页展示/编辑，搜索高亮；保留旧字段兼容 | 3–5d |
| 重复检测/合并 | 只有 canonical 完全相同才去重；`http/https`、`amp`、`m.`、`youtu.be` 等变体各存一条 | 只做「建议」：按 host+title、路径变体分组，人工合并（合并标签/收藏夹 + 墓碑其余） | 3–5d |
| 坏链检查 | 无 | 手动/定期 HEAD（限速 1/s），结果只写本地 DB（不写 JSON，避免 commit），加「失效」筛选 | 2–3d |
| 元数据强制刷新 | 菜单「重新抓取」只填空字段，已有标题/封面时实际是 no-op | 强制模式（二次确认「覆盖现有标题/封面？」）+ 批量补全 + 手动改封面 | 1–2d |
| 导入更多格式 | 仅 HTML | Chrome/Firefox JSON、Raindrop CSV、Pocket HTML；导入前预览去重报告 | 2–3d |
| 桌面快速入口 | 无 | omnibox（`xflow <query>`）、side panel、快捷键打开库 | 3–5d |
| Android 快捷入口 | 只有分享目标 | widget / quick tile / app shortcut、`ACTION_VIEW` 接链接、`PROCESS_TEXT` 存选中文字、剪贴板预填 | 2–3d |
| 全文检索 | 无（ROADMAP） | 先不做；等量级/需求明确再决策 FTS5 或内存索引 | — |
| 正文归档 | 无（ROADMAP v2） | 需要 R2/Worker，和「零运维」冲突，单独 ADR 决策后再做 | 10–20d |
| 统计/回顾 | 无 | 本月新增、域名分布、On this day（纯本地查询） | 2–3d |
| 标签/收藏夹视觉 | 纯文字 | 颜色/图标、置顶、描述、saved searches | 3–5d |
| 阅读器 | 无 | 若不做归档，可用系统浏览器/Readability 外部方案，不要自建 | — |

---

## 6. P2 / 明确不做（与 ADR 一致）

- **公开分享/协作/多人**：需要服务端与权限模型，和「单用户私有仓库」冲突；不做。
- **实时推送**：GitHub 没有推送通道；15 分钟级延迟接受。
- **双向同步浏览器书签**：两个真源必然冲突；只做「导入」+「打开」。
- **Gist / 单 data.json / 自建后端 / 自建 DB**：ADR 已否决。
- **自动 GC 墓碑**：无法判断所有设备已看到；保持手动 + 30 天。
- **每条书签一个 commit**：配额红线，永远不做。
- **AI 摘要/推荐**：隐私、成本、非核心；不做。

---

## 7. 细节打磨清单

### 7.1 首次使用与文案

- 未配置时首页不是空列表，而是「三步配置」引导；「本地模式」点进去能直接配置。
- 设置页「上次同步」原始 ISO → 相对时间；点按显示精确时间、拉取/推送条数、耗时。
- 错误文案全部可操作：说明「哪一项错了 + 去哪里改 + 重试按钮」，不要只抛 `GitHub API 403`。
- 已知限制（墓碑跨设备只剩 URL、无正文归档、15 分钟延迟）在对应 UI 处就地解释，而不是只写在 README。
- 空态补齐：收藏夹空、回收站空、标签空、搜索无结果、未配置、离线。

### 7.2 交互与信息架构

- 批量：加/减标签、移动/移出收藏夹、全选、删除；所有破坏性批量操作都能撤销。
- 撤销覆盖：标签改名/合并/删除、收藏夹删除、批量移动（目前只有删除有撤销）。
- 收藏夹页：搜索框、添加书签、排序、面包屑可点击、显示子树总数。
- 回收站：多选、批量恢复、彻底删除、按年龄清理、显示删除时间。
- 详情页：上一条/下一条（或滑动）、复制「标题 + 链接」、分享为 Markdown、封面替换、打开方式（内置/外部）。
- 列表：滑动操作（删除/收藏）、行级溢出菜单、域名筛选；点击行为（打开链接 vs 详情）至少给一个设置项。
- 搜索：匹配高亮、最近搜索、无结果建议、筛选可叠加。
- 排序：最近更新、域名；收藏夹页复用。
- 大屏/折叠：两栏（列表 + 详情）或 NavigationRail；至少不要让详情页在平板上拉满 1200dp。
- 字号 2.0 / 显示大小最大时走查卡片、工具栏、深色主题；`supportsRtl` 目前是 true 但只有中文，要么补 RTL 走查要么先关掉。
- 无障碍：图标按钮的 `contentDescription` 补齐（现状约 39 处非空、43 处 `null`；装饰性可 null，但操作类不能）；TalkBack 走查列表/多选/详情。
- 触觉：滑动删除、批量操作、同步完成；沿用 `rememberLongPressHaptic` 的档位。
- 预测性返回（`enableOnBackInvokedCallback`）与现有 `BackHandler` 对齐。

### 7.3 同步与网络

- 同步串行化（Mutex/single-flight）。
- `collections.json` 冲突重试：每轮重读 head 后**重新拉取并逐条 LWW 合并**再写，否则另一台设备刚加的收藏夹会被旧快照覆盖。
- 大增量拉取：变更数超过阈值（如 20）时改用 zipball/compare，避免第二次设备/批量导入产生 N 次 blob 请求。
- `getTree` 检查 `truncated`：截断时**禁止**执行 `gone` 删除逻辑，否则会误删本地。
- 错误重试：区分瞬时/永久；429 按 `Retry-After`；403 二次限流单独文案。
- 扩展 flush 的 N 次 `readItem` 可改为一次 tree 快照；批量保存 100 条时少 100 个请求。
- `MetadataWorker` 失败 3 次后 `meta_done=1` 且没有重试入口；设置页加「失败列表/重试」。
- `MetadataWorker` 每次 `doWork()` 结束都 `engine.sync()`：500 条积压会跑 13 轮、可能产生 13 个 commit；改成队列清空后同步一次，或把抓取和推送拆成两个 worker。
- http-only 站点：Manifest 没开 cleartext（targetSdk 34 默认禁止），`PageFetcher`/Coil 对 `http://` 会失败；要么开 `networkSecurityConfig` 只允许抓取，要么明确提示。
- `startActivity(ACTION_VIEW)` 加 `try/catch`（无浏览器/无 handler 时不崩）。

### 7.4 数据正确性

- `LIKE` 通配符转义（`%`/`_`/`\`）。
- 标签/搜索统一：`tags` 参与搜索，`memberLikePatterns` 与 `itemFilter` 共用 ESCAPE。
- `Folder` 重命名要校验目标路径：重命名到已存在的兄弟路径会覆盖目标 `Folder` 记录（`upsert` REPLACE），相当于两个收藏夹被合并；应拒绝或明确询问。
- `excerpt` 长度统一（`Item.create` 2000 vs `PageParser` 600）。
- `extra.highlight` 只能保存一次（`mergeItem` 中 existing 优先）；做高亮功能时改成数组/深合并。
- `Item.fromJson` 校验 `id` 与 `canonical_url`/`id_algo` 的一致性（远端手工改坏/未来算法版本）；读到 `id_algo > 当前` 时至少标记只读，避免老端用 v1 规则改写新 ID。
- 扩展 `queue.enqueue` 对同 URL 二次保存是「后者覆盖」；应合并标签/集合（用户可能在 5 分钟内补标签）。
- 扩展「清空队列」加确认。
- `BookmarkHtml.serialize` 未分组条目的 `ADD_DATE`/`TAGS` 补齐。
- 导入时 `folderPath` 只支持单个路径（Netscape 本身如此），但 JSON 导入要支持多收藏夹。

### 7.5 性能与容量

- `queryForUi` 全量返回 + Compose 客户端排序；20k 时每次筛选/排序会明显。把排序下推 SQL，列表用 keyset/limit 分页（`HOME_PAGE_SIZE` 只是 UI 层截断，DB 仍然全量取）。
- `facets()` 每次写库全表扫描 + JSON 解析；可加 `Store.version` 缓存或增量维护计数。
- 收藏夹页没有分页，大收藏夹一次性组合；复用首页的 `visibleCount`。
- 封面是全尺寸 `og:image`，没有缩略图；Coil 只做解码下采样，流量/磁盘仍大。可接受，但值得在设置里加「仅 Wi-Fi 加载封面」。
- 首次 zipball（手机）>5k 条时耗时/内存要实测（ROADMAP 已列）。
- 扩展本地索引（IndexedDB）注意 5k–20k 条搜索的响应；用倒排/前缀索引，别每次全表 filter。

### 7.6 工程与发布

- **测试缺口（最该补的）**：
  - `SyncEngine` 完全没有单测（只有手动验收）：空仓库、增量、304、422 重试、LWW 平局、墓碑、zipball、collections.json 冲突、tree truncated。
  - `Store` 没有单测：搜索/标签匹配/墓碑清理/LIKE 转义。
  - 没有 `androidTest` / Compose 截图测试（列表、详情、多选、深色、2.0 字号）。
  - 扩展没有集成测试（mock fetch 走一遍 pull/index/push/queue）。
  - 归一化可以加 fuzz：随机 URL → canonicalize 幂等 + 双端一致。
- **CI**：GitHub Actions 跑 `:app:testDebugUnitTest` + `npm run test:ext` + `lint` + `assembleDebug`，缓存 Gradle；现在所有测试靠手动。
- **发布**：`versionCode 1` / `versionName 1.0` 没随功能推进；没有 release signing 配置、CHANGELOG、LICENSE；如果要分发，先把这些补上。
- **依赖风险**：AGP 9.6.0-alpha07、Kotlin 2.5.0-RC2、Compose BOM 2026.11.01、compileSdk 37.1——构建可复现性差；非必要不升 alpha，升级单独提交并锁 wrapper checksum。
- **静态检查**：没有 detekt/ktlint；`MotionTokensTest` 已经证明「用测试守规范」有效，可以再加「禁止裸 `Color(0x`」「禁止 `Text("` 硬编码」等（如果要做 i18n）。
- **死代码/陈旧注释**：`SyncWorker.enqueueOnce`/`enqueueDebounced` 未被调用；`SyncWorker` 注释说「前台 5 分钟轮询由 ViewModel 负责」，实际没有轮询（ADR 也明确不做）；要么删注释/代码，要么实现 304 轮询。
- **诊断**：没有结构化日志/崩溃上报；个人项目不需要 Sentry，但「同步结果表 + 导出诊断」值得做。
- **文档**：ROADMAP 里「收藏夹规范成文」还欠 `docs/spec/collections-v1.md`；另外补一份「首次配置/故障排查」用户文档，减少 README 的负担。

### 7.7 国际化

- 目前 `strings.xml` 只有 2 条，UI 文案全部硬编码在 Kotlin（`stringResource` 0 处）。如果只自己用没问题；一旦想发布/给英文用户，这是一次全量机械改造。建议在「决定发布」时再做，不要现在半途而废。

---

## 8. Bug 与风险清单（按严重度）

| # | 严重度 | 位置 | 现象 | 建议 |
|---|---|---|---|---|
| 1 | **P0** | `SyncEngine.tryHead` / `GitHubClient.updateRef` | 空仓库首次推送没有 bootstrap：Git Data API 可能 409，PATCH 也不能建分支 | Contents API 建初始 commit；`POST /git/refs` 建分支；加测试 |
| 2 | **P0** | `GitHubClient.getRefHead` | 分支不存在/仓库无权限时抛原始 404 | 区分子类 + 可操作文案；`testConnection` 预检 |
| 3 | **P0** | `AndroidManifest` + `Settings` + 未被引用的 backup rules | 默认全量备份：恢复后 PAT 解不开、`device` 与原机相同 | 引用并配置备份规则（排除 prefs/db）；随机 device + no-backup |
| 4 | **P0** | `SyncEngine.push`（422 重试） | 重读 head 但不重拉 `collections.json`，并发收藏夹改动会被旧快照覆盖 | 重试前重新 pull/逐条 LWW 合并 |
| 5 | **P0** | `SyncEngine` / 三个调用方 | 同步无互斥，可并发 pull/push | `Mutex` / single-flight |
| 6 | **P0** | `SyncEngine.pull` | 大增量逐条 blob（第二次设备/批量导入）会撞 5000/h | 变更数超阈值改 zipball/compare |
| 7 | **P0** | `GitHubClient.getTree` + `SyncEngine.pull` | 忽略 `truncated`，截断时 `gone` 会批量删本地 | 检查 `truncated` 时禁用 gone 删除 |
| 8 | **P0** | `Store.itemFilter` | 搜索不含 `tags` | 加 `tags LIKE ?` |
| 9 | **P0** | `Store.memberLikePatterns` / 搜索 | `%`/`_` 未转义 | `ESCAPE '\'` + 转义函数 |
| 10 | **P0** | `Settings.device` | 同型号设备同 id，LWW 平局无法决胜 | 随机后缀 + 唯一性校验 |
| 11 | P1 | `MetadataWorker.applyMetadata` | 「重新抓取」只填空，已有标题/封面时 no-op | 强制模式 + 二次确认；或改文案 |
| 12 | P1 | `Store.markMetaFailed` | 3 次失败后 `meta_done=1`，设置页「补全」不再排它，也没有重试入口 | 失败列表 + 重试；`last_error` 展示 |
| 13 | P1 | `options.js` | 「清空队列」无确认 | 二次确认 + 显示条数 |
| 14 | P1 | `queue.enqueue` | 同 URL 二次保存覆盖前一条（丢刚补的标签） | 合并 tags/collections |
| 15 | P1 | `AppViewModelFolders.renameFolder` | 重命名到已存在路径会覆盖目标 folder 记录 | 拒绝/询问合并 |
| 16 | P1 | `BookmarkHtml.serialize` | 未分组条目丢 `ADD_DATE`/`TAGS`；多收藏夹重复导出 | 补齐属性；按主收藏夹去重 |
| 17 | P1 | `HomeDashboardComponents` | 「已连接」只看配置，PAT 失效仍绿 | 用 last outcome/健康度 |
| 18 | P1 | `AppViewModelSync` | 后台失败静默；无待推送数 | sync chip + 持久化结果 + 通知 |
| 19 | P1 | `ShareTargetActivity` | 静默 Toast，无收藏夹/标签选择 | 2–3 秒 quick sheet |
| 20 | P1 | Manifest | 无 cleartext，http-only 站点抓不到元数据/封面 | networkSecurityConfig 或提示 |
| 21 | P1 | `Item.kt` | `excerpt` 2000 vs parser 600 不一致 | 统一常量 |
| 22 | P1 | `extension/src/item.js` | `extra` 合并 existing 优先，高亮无法更新 | `highlights` 数组 + 显式合并 |
| 23 | P2 | `ItemDetailScreen` | `startActivity` 无异常兜底 | runCatching + Toast |
| 24 | P2 | `SyncWorker` | 注释与实现不符；`enqueueOnce/enqueueDebounced` 未使用 | 删/实现 |
| 25 | P2 | `BookmarkListScreen` | 排序/筛选全在客户端；收藏夹页无分页 | 下推 SQL + keyset 分页 |
| 26 | P2 | `SyncEngine` | 无 `id_algo` 前向兼容策略 | `id_algo > 当前` 时只读/提示升级 |

---

## 9. 建议节奏（如果按 4 个迭代做）

### Iteration 0（1 周）：止损 + 可观测，不加新功能
- 空仓库 bootstrap + 分支/权限预检 + 首次配置引导
- 同步互斥、last outcome、首页 sync chip、下拉刷新
- 备份规则/device 唯一性
- `LIKE` 转义、tags 进搜索、`collections.json` 重试合并
- `SyncEngineTest` + `StoreTest` 骨架

**出口标准**：新建空仓库能一次成功；拔网/坏 PAT/坏分支都有可操作提示；两端测试进 CI。

### Iteration 1（2 周）：桌面库 + 采集增强
- 扩展全页库（zipball 首拉 + 本地索引 + 增量）
- 右键/快捷键/保存所有标签页/浏览器书签导入
- 标签/收藏夹自动补全、保存前重复提示
- 扩展失败可见、清空队列确认

**出口标准**：Chrome 里一周不掏手机能完成 90% 的查找/整理。

### Iteration 2（2 周）：组织与检索闭环
- 移动（书签/收藏夹）、批量减法、全选、撤销
- 收藏夹页搜索/添加/排序/面包屑
- 搜索操作符、匹配高亮、最近搜索、筛选可叠加
- 手动添加/分享目标补齐标签与收藏夹

**出口标准**：50 条批量整理 ≤ 3 步；搜「前端」能命中标签。

### Iteration 3（2–3 周）：阅读与保险
- favorite / read / 稍后读
- highlights/notes（含旧 `extra.highlight` 迁移）
- 重复检测/合并、坏链检查、元数据强制刷新
- JSON 导出/导入、从仓库重建、git 历史恢复
- 可选：统计/回顾

**出口标准**：换机演练（新手机全量恢复）通过；误删 30 天后可恢复全文。

> 正文归档（R2/Worker）单独作为 v2 决策，不塞进这条线。

---

## 10. 验收：Dogfood 一周清单

把 XFlow 当**唯一**书签工具，记录每次不得不回退到浏览器书签的瞬间：

- [ ] 桌面 Chrome：收藏当前页（不打开手机）
- [ ] 桌面 Chrome：找到上周存的一条并打开
- [ ] 桌面 Chrome：改标签/收藏夹/删除
- [ ] 手机：分享保存 + 顺手归类（≤ 3 秒）
- [ ] 手机：搜标签/标题/域名
- [ ] 手机：批量移动/移除标签
- [ ] 离线：存 3 条 → 联网 → 自动推送，状态可见
- [ ] 误删：撤销/回收站/git 历史恢复
- [ ] 换机：新设备填 PAT → 全量恢复
- [ ] 导入：Chrome 书签 → 嵌套收藏夹 + 标签
- [ ] 导出：HTML 能被 Chrome 正确导入；JSON 能原样恢复
- [ ] 一周内没有「不知道有没有同步」的时刻

---

## 11. 度量（个人项目也值得看）

- **首次配置成功率**：`test connection` → 首个 commit 成功 / 尝试次数
- **静默失败率**：后台同步失败但用户没看到的次数（目标 0）
- **采集到可检索**：保存 → 标题/封面出现的中位时间
- **检索成功率**：搜索后 30 秒内打开某条的比例（本地埋点，不上传）
- **待推送滞留**：dirty 条目超过 24h 的数量（目标 0）
- **恢复演练**：每季度做一次「清本地 → 全量恢复」，记录耗时与差异
- **配额**：每天 commit 数、每小时内容创建数（诊断页展示）

---

## 12. 需要你拍板的 4 个决策

1. **桌面端形态**：扩展全页库（推荐，无托管、PAT 不出浏览器） vs GitHub Pages SPA（任何设备可用，但 PAT 在 localStorage） vs 只做 omnibox 快速打开。
2. **索引策略**：zipball + 本地索引（推荐，不新增仓库文件） vs 仓库根 `index.json`（增量小，但要维护一致性）。
3. **阅读状态/收藏/笔记的同步语义**：继续整条 LWW（简单，但自动写已读可能覆盖另一台设备的手动编辑） vs 字段级/独立 `state.json`（更稳，工作量 +2–3d）。建议后者，并写成 ADR（D10）。
4. **正文归档**：是否接受 R2/Worker（会打破「零运维」的表述）？如果只是自己用，建议先不做，把「稍后读 + 高亮 + 笔记」做扎实。

---

## 附录 A：证据索引

| 结论 | 代码/文档位置 |
|---|---|
| 空仓库 409 / PATCH 不能建分支 | `app/.../sync/SyncEngine.kt` `tryHead`、`data/net/GitHubClient.kt` `updateRef`；GitHub 文档「Using the REST API to interact with your Git database」 |
| 分支 404 未处理 | `GitHubClient.getRefHead` |
| `testConnection` 只读 repo | `SyncEngine.testConnection` |
| 扩展只保存 | `extension/src/popup.js`、`background.js`、`github.js`（无 tree 全量读取） |
| 批量只有加 | `ui/BookmarkRow.kt` `SelectionFloatingToolbar`、`AppViewModelBookmarks` |
| 搜索不含 tags | `data/Store.kt` `itemFilter` |
| LIKE 未转义 | `Store.memberLikePatterns` / `itemFilter` |
| 同步无互斥 | `SyncEngine.sync()` 无 `Mutex`；调用方 `AppViewModelSync`、`SyncWorker`、`MetadataWorker` |
| 大增量逐条 blob | `SyncEngine.pull` 仅 `known.isEmpty()` 用 zipball |
| tree truncated 未处理 | `GitHubClient.getTree`、`SyncEngine.pull` 的 `gone` |
| 备份/device | `AndroidManifest.xml`、`res/xml/backup_rules.xml`、`data/Settings.kt` |
| 元数据只填空 | `MetadataWorker.applyMetadata` |
| 3 次失败永久放弃 | `Store.markMetaFailed` |
| 扩展二次入队覆盖 | `extension/src/queue.js` `enqueue` |
| 扩展清空无确认 | `extension/src/options.js` |
| 文件夹重命名无目标校验 | `ui/AppViewModelFolders.kt` `renameFolder` |
| 导出缺属性 | `data/BookmarkHtml.kt` `serialize` |
| 高亮只存不显 | `extension/src/extract.js` / `background.js`；`Item.kt` 注释；App 无 `highlight` 读取 |
| 无轮询但注释声称有 | `data/sync/SyncWorker.kt` 顶部注释 |
| 无 UI 测试/无 SyncEngine 测试 | `app/src/test` 目录；`app/src/androidTest` 不存在 |
| 无 CI/无发布配置 | 仓库根无 `.github/`；`app/build.gradle` 无 signing/release |

---

## 13. 决策与执行顺序（2026-12-03 确认）

### 已定

- **索引**：zipball + 扩展本地索引（不新增仓库文件）。
- **阅读状态 / 收藏 / 笔记**：字段级 / 独立状态，不跟正文整条 LWW 混在一起（需要 ADR D10）。
- **桌面端**：暂时没有电脑，**推迟** 4.2。这个选择不欠技术债：zipball + 本地索引不需要改仓库格式，等有 PC 再做也不会产生迁移。
- **正文归档**：暂不做。

### 先修 bug 还是先做功能？

**先修「信任 / 安全 / 会丢数据」的 bug，约一周；但不要停下来修完所有 bug。**
功能 bug 跟对应功能一起修（元数据和元数据刷新一起、导出和导出属性一起、桌面和采集一起）。
判断标准只有三条：会不会丢数据、会不会让用户以为没存上、会不会阻塞第一次使用。其余都排队。

### 推荐顺序

| 阶段 | 内容 | 工期 | 需要 PC | 出口标准 |
|---|---|---|---|---|
| **0. 止损 + 可观测** | 空仓库 bootstrap / 分支与权限预检 / 首次引导；同步互斥；last outcome + sync chip + 待推送数 + 相对时间 + 下拉刷新；备份规则 + 随机 device；大增量改 zipball；tree truncated 保护；`collections.json` 重试重拉；LIKE 转义 + tags 进搜索（顺手）；`SyncEngineTest`/`StoreTest` 骨架 + CI | 6–8d | 否 | 新建**空仓库**一次成功；坏 PAT/坏分支/离线都有可操作提示；两台设备不会同 `device`；测试进 CI |
| **1. 组织 + 检索** | 移动书签/收藏夹；批量减法 + 全选 + 撤销；收藏夹页搜索/添加/排序；搜索操作符/高亮/最近搜索/筛选叠加；手动添加与分享目标补标签/收藏夹 | 7–10d | 否 | 50 条批量整理 ≤ 3 步；搜「前端」命中标签；存完能顺手归类 |
| **2. 数据保险** | JSON 导出/导入（含 raw/未知字段/收藏夹）；从仓库重建本地；回收站批量恢复/彻底删除；无标题墓碑提示；单条「从 git 历史恢复」 | 4–6d | 否 | 新手机填 PAT 全量恢复；误删 30 天后仍可恢复全文；HTML 导出被 Chrome 正确导入 |
| **3. 状态语义 + 阅读功能** | 先写 ADR D10 + 字段级 merge 原语；再做 favorite、`read`/`read_at`、未读/收藏筛选；再做 highlights/notes（含 `extra.highlight` 迁移）；最后做重复检测/坏链检查 | 7–10d | 否 | 同一秒两台设备分别改标题和已读，两边都不丢；高亮可二次编辑；打开详情能看到笔记 |
| **4. 桌面库** | 扩展全页库（zipball 首拉 + IndexedDB 增量）；右键/快捷键/保存所有标签页/导入浏览器书签/自动补全 | 10–15d | **是**（见下） | Chrome 里一周不掏手机完成 90% 查找/整理 |
| **5. 可选** | 更多导入格式、widget/quick tile/ACTION_VIEW/PROCESS_TEXT、统计/回顾、标签视觉 | 按需 | 部分 | — |

### 为什么是这个顺序

1. **同步正确性先于更多同步状态**：Phase 3 的字段级状态会放大任何 merge 缺陷，先把「拉取→合并→422 再拉」这条链和测试打牢。
2. **组织/检索先于阅读**：它不改 schema、日常收益最大，且能立刻验证「桌面库」缺的到底是 UI 还是数据能力。
3. **导出/恢复先于笔记**：笔记让数据更值钱，先有保险再加资产。
4. **桌面库最后**：没有 PC 就验收不了；而且你选的 zipball + 本地索引不碰仓库格式，推迟没有迁移成本。
5. **FTS / i18n / 归档不进这条线**：都不是当前瓶颈。

### 没有电脑，桌面端能做到什么程度？

- **不建议盲写 UI**：popup/库页的布局、`chrome.bookmarks`、右键菜单、快捷键都只能在桌面浏览器里验收；写完不能验证，返工概率高。
- **可以做的准备（不写 UI）**：把扩展的数据层拆成纯模块（zipball 解析 → 本地索引 → 增量），用 Node 测试（`npm run test:ext`）覆盖；等 PC 到了只接 UI。即使不做，也不影响 Phase 0–3。
- **手机上的替代验证**：Firefox Android 128+ / Quetta 可以加载扩展，能做冒烟测试；但库页是给宽屏设计的，手机上的体验不能代表桌面。
- **如果只是想要「任何设备都能打开的库」**：静态 Web/PWA（GitHub Pages）理论上没有 PC 也能部署，但 PAT 在 localStorage、托管与移动端布局都是新问题，不建议现在做。

### 接下来 3 天（Phase 0 的第一段）

1. **Day 1**：`GitHubClient` + `SyncEngine` 的空仓库 bootstrap、分支/权限预检、错误分型；用一个**全新空仓库**实测（手机浏览器就能建仓/建 PAT）。
2. **Day 2**：`SyncEngine` 互斥；last outcome 持久化；首页 sync chip（相对时间 + 待推送数 + 失败原因）；下拉刷新。
3. **Day 3**：备份规则/随机 device；`getTree` truncated 保护；大增量 zipball 阈值；LIKE 转义 + tags 进搜索；补 `SyncEngineTest`（空仓库 / 422 / truncated / 大增量）与 CI。

> 三天后先验收再继续，不要一边修同步一边加新状态字段。

---

## 14. 实施记录

> 每完成一个阶段就追加在这里；上面的分析保留原样，作为当时的判断依据。

### Phase 0 — 止损 + 可观测 ✅（2026-12-03，代码完成）

**状态**：代码与单测完成；真机 / 真仓库 / 备份恢复仍需手工验收。

**已完成**

| 项 | 落点 | 验证 |
|---|---|---|
| 空仓库 bootstrap（Contents API 建首个 commit） | `GitHubClient.createInitialCommit`、`SyncEngine.ensureHead` | `SyncEngineTest` 空仓库用例 |
| 分支不存在 → 从默认分支 `createRef` | `GitHubClient.createRef`、`ensureHead` | `SyncEngineTest` missing branch |
| 分支 404 / 空仓库 409 不再抛原始错误 | `GitHubClient.getRef`、`GitHubException.isEmptyRepo` | `GitHubClientTest` |
| 权限/分支预检 | `SyncEngine.testConnection`（读 `permissions.push` + 分支） | 编译 + 手工待验 |
| 错误分型 + 限流恢复时间 | `GitHubException.rateLimitReset`、`ensureOk` | `GitHubClientTest` rate limit |
| 同步串行化 | `SyncEngine` 内 `Mutex`（`sync` / `purgeDeleted` 共用） | 代码审查；并发场景待真机 |
| 大增量改 zipball（阈值 20） | `SyncEngine.pull` | `SyncEngineTest` 60 条变更 0 次 blob |
| tree 截断保护 | `GitHubClient.getTree` → `TreeSnapshot.truncated` | `SyncEngineTest` truncated |
| 422 重试先重拉（保护 `collections.json`） | `SyncEngine.push` catch 分支 | `SyncEngineTest` 并发收藏夹 |
| LIKE 通配符转义 + tags/collections 进搜索 | `Store.itemFilterFor`、`memberLikePatterns` | `MemberLikePatternsTest` |
| 最近同步结果持久化 | `Settings.lastSyncRecord` | 编译 + UI 手工待验 |
| 首页 sync chip / 待推送数 / 相对时间 / 失败状态 | `BookmarkListScreen`、`DashboardBrandHeader` | 编译 + 手工待验 |
| 下拉刷新（首页 + 收藏夹非空列表） | `PullToRefreshBox` | 编译 + 手工待验 |
| 未配置引导 banner + 新建仓库/PAT 深链 | `DashboardSetupBanner`、`GithubConfigSection` | 编译 + 手工待验 |
| 备份规则：排除 `xflow.xml` / `xflow.db` | `AndroidManifest` + 两个 xml | 需真机备份恢复验证 |
| device 唯一化（随机后缀 + 旧默认值迁移） | `Settings.device` | 手工待验 |
| CI：Android 单测/APK + 扩展测试 | `.github/workflows/ci.yml` | 首次推送后看 runner |
| 测试护栏 | `SyncEngineTest`（8 例）、`GitHubClientTest` 新增 6 例、`FormattingTest` | 见下 |

**验证结果**

- `docs/adr/0002-sync-via-github-repo.md` 的 D5 触发时机已同步更新（手动下拉不是轮询）。
- `./gradlew :app:testDebugUnitTest`：**115 tests / 0 failures**（原 94 + 新增 21：SyncEngine 8 / GitHubClient 6 / Formatting 3 / LIKE 契约 +4）
- `./gradlew :app:assembleDebug`：通过
- `npm run test:ext`：**45 pass / 0 fail**
- 真实仓库 / 真机：**未验收**（见下）

**尚未验收 / 已知偏差**

- **真空白仓库首推**：单测用 FakeGit 覆盖状态机；真实 GitHub 的 Contents API 行为需要拿一个全新空仓库跑一次（这是 Phase 0 唯一必须人工确认的阻塞项）。
- **真机 UI**：sync chip 的点击、下拉刷新、设置页失败文案需要装 APK 走一遍。
- **备份恢复**：需要在两台设备/模拟器上验证「恢复后 PAT 为空、device 不同、重新配置后全量拉取」。
- **CI 首次运行**：本机无法验证 Actions runner 的 Android SDK 37.1 安装；如果失败，先降级为只跑 JVM 测试。
- 收藏夹页的下拉刷新只包了**非空列表**；空态要等下一阶段（不影响主路径；2026-12-04 后续已修：`CollectionScreen` 的 `PullToRefreshBox` 现在包住空态）。
- 扩展端（`extension/src/github.js`）**没有**做空仓库 bootstrap：桌面库在 Phase 4，届时和扩展全页库一起改、一起测。
- `MetadataWorker` 每轮 `engine.sync()` 的 commit 放大没改（500 条积压≈13 个 commit，未触红线）；留给后续。
- **Phase 0 没有做**：JSON 导出/重建、tags 搜索操作符、批量减法——分别是 Phase 2 / Phase 1。

**下一阶段**：Phase 1（组织 + 检索）。入口条件已满足：同步状态可见、失败可解释、空仓库可初始化。

### Phase 1 — 组织 + 检索 ✅（2026-12-04，代码完成）

**状态**：代码与单测完成；APK 构建通过；模拟器上确认了分享归类面板的渲染。

**已完成**

| 项 | 落点 | 说明 |
|---|---|---|
| 批量减法 | `AppViewModelBookmarks.removeTagFrom/removeTagsFrom/removeCollectionFrom` | 一次批量写库 + 一次推送 |
| 移动书签 | `moveToCollection` | 替换原收藏夹；null = 移出所有收藏夹 |
| 批量撤销 | `commitBulkEdit` / `restoreSnapshots` | 加标签/加收藏夹/移除/移动都带 Snackbar 撤销 |
| 全选 | `SelectionState.setAll` + 多选工具栏 | 选的是**当前筛选结果**，不是仅可见页 |
| 移动收藏夹 | `relocateFolder`、`moveFolder` | 阻止移动到自己的子树；目标同名拒绝；子树/成员一起改写 |
| 收藏夹页搜索 | `Item.matchesQuery` + `DashboardSearchRow` | 标题/URL/摘要/标签/收藏夹 |
| 收藏夹页添加/排序 | `AddBookmarkSheet(initialCollection)`、`HomeSortMode` 菜单 | 新建、最新/最早/最近更新/标题排序 |
| 收藏夹页状态保持 | `AppViewModel.folderQuery/folderSort` | 进详情再返回不丢（AnimatedContent 会重建页面） |
| 搜索操作符 | `SearchQuery.parse` | `#标签` / `folder:` / `site:` / `is:untagged` |
| 筛选叠加 | `setCollection`/`setTag` 不再互斥 | 标签 + 收藏夹可组合；操作符优先清掉旧 chip |
| 站内搜索 SQL | `itemFilterFor(site, untagged)` | 裸域名 + 子域名；空 tags 数组 |
| 匹配高亮 | `SearchHighlight.kt` | 首页列表/网格/收藏夹行；只高亮纯文本部分 |
| 最近搜索 | `AppViewModel.recentSearches` | 本地 kv，打开搜索结果时记录，最多 8 条 |
| 手动添加补归类 | `addUrl(collection, tags)` + `AddBookmarkSheet` | 首页/收藏夹页都能顺手打标签、选收藏夹 |
| 分享目标归类 | `ShareTargetActivity` + `ShareTargetScreen` | 先落库，再弹 6 秒面板；标签/收藏夹可多选，点选重置倒计时 |

**验证结果**

- `./gradlew :app:testDebugUnitTest`：**125 tests / 0 failures**（Phase 0 的 115 + SearchQuery/匹配 10）
- `./gradlew :app:assembleDebug`：通过
- `npm run test:ext`：**45 pass**
- 模拟器实机验证：
  - `folder:Harness` → 4 条，收藏夹 chip 自动高亮；`#AI` → 3 条；`is:untagged` → 10 条。
  - 搜索时顶部「13 条网页收藏 / 全部收藏」仍显示真实总量（新增 `AppViewModel.totalCount`，修掉了搜索时误显示 0 的问题）。
  - 分享目标面板正常渲染（标签/收藏夹 chip、6 秒倒计时、收藏按钮）；详情页标签/收藏夹 chip 的选中态正常。
  - 期间系统上另一个 App 抢占过焦点，完整点击链路未全部自动化，但关键页面/过滤结果已人工确认。

**已知偏差 / 取舍**

- 搜索高亮只做了**首页列表/网格 + 收藏夹行**；详情页不高亮。
- 最近搜索只在「打开一条搜索结果」时记录，不在每次按键时记录（避免存半截词）。
- 「全选」选当前筛选结果，不是当前可见的 100 条；按钮文案已是「全选当前结果」。
- 收藏夹页的书签还没有多选（只有子收藏夹能批量）；批量减法目前在首页。
- 移动收藏夹用「更多 → 移动到…」+ 选择器，没有做拖拽。
- 分享目标没有「取消」按钮：条目在弹面板前已经落库，返回/超时都会保留；删除仍需进 App 回收站。
- 收藏夹搜索不支持操作符（只是本地文本过滤）；首页搜索才解析操作符。
- 收藏夹页下拉刷新仍只包非空列表（Phase 0 的遗留）。（2026-12-04 后续已修：`PullToRefreshBox` 已覆盖空态。）

**下一阶段**：Phase 2（数据保险：JSON 导出/导入、从仓库重建、回收站批量、单条 git 历史恢复）。

### Phase 2 — 数据保险 ✅（2026-12-04，代码完成）

**状态**：代码与单测完成；APK 构建通过；模拟器锁屏导致最后一段 UI 验收未完整跑完。

**已完成**

| 项 | 落点 | 说明 |
|---|---|---|
| 完整 JSON 备份 | `data/Backup.kt`、`AppViewModel.exportJson` | 含 raw/未知字段、墓碑、收藏夹注册表 |
| JSON 导入 | `AppViewModel.importJson` | 按 `updated_at` LWW；本地更新则跳过；导入项标脏，一次推送 |
| 导入报告 | 同上 | 新增/更新/跳过/格式错误数量 |
| 从仓库重建 | `SyncEngine.rebuildFromRepo`、`Store.resetLocalMirror` | 持同步锁：先推送（失败中止）→ 清本地 → zipball 全量拉取 |
| 回收站批量恢复 | `TrashScreen` 多选 + `restoreItems` | 全选/单选/批量恢复 |
| 回收站彻底删除 | `purgeDeletedByIds` + `purgeTombstones` | 只删 `dirty=0`，未同步的明确跳过 |
| 墓碑提示 | `TrashScreen` | 无标题墓碑提示「直接恢复只能拿回 URL」 |
| git 历史恢复 | `restoreFromHistory`、`getCommitsForPath`、`getFileAtRef` | 逐 commit 找删除前的完整版本；恢复后标脏 |
| 安全约束 | `purgeDeletedByIds` / 重建 | 重建先推送；未同步墓碑不许彻底删除 |

> 2026-12-04 注：回收站实际文案是「墓碑已精简 · 从 git 历史恢复全文」，没有
> 「直接恢复只能拿回 URL」这句；README 已按 UI 修正。

**验证结果**

- `./gradlew :app:testDebugUnitTest`：**134 tests / 0 failures**
  （Phase 1 的 125 + Backup 3 + GitHub history 3 + SyncEngine purge/rebuild/history 3）
- `./gradlew :app:assembleDebug`：通过
- `npm run test:ext`：**45 pass**
- 覆盖的关键契约：
  - 备份 roundtrip 保留 `extra.highlight` / 墓碑 / 收藏夹；
  - 空/坏 JSON 不致命，计入 invalid；
  - purge 删远端文件 + 本地墓碑；
  - rebuild 清空后能拉回远端和已推送的本地条目；
  - 历史恢复跳过墓碑 commit，取删除前正文。

**已知偏差 / 取舍**

- JSON 导入是整条 LWW，不做字段级合并；字段级留给 Phase 3 的 `state` 方案。
- 「从仓库重建」必须已配置仓库；第二次拉取如果失败，本地是空的，需要再点同步重试（UI 已提示）。
- git 历史恢复依赖删除前确实推送过正文；只存过 URL 的条目会明确失败。
- 回收站「彻底删除」只接受已同步墓碑（`dirty=0`）；未同步的先同步。
- JSON 备份是明文（含 URL/标题/标签），没有加密；PAT 不在备份里。
- 没做「本地 vs 远端只读校验」；ROADMAP 里可作为后续维护项。

**下一阶段**：Phase 3（ADR D10 + 字段级状态：favorite / read / highlights / notes；随后重复检测/坏链）。

---

### Phase 2 热修 — `source` 自嵌套导致 JSON 导出崩溃 ✅（2026-12-04）

**现象**：设置页导出 JSON 时 App 停止运行，SAF 创建的文件为 0B。

**根因**

`Item.toJson()` 里写的是：

```kotlin
val source = rawJson.ifBlank { baseRaw.orEmpty() }   // 局部变量 = 整段 raw JSON
...
o.put("source", source)                              // 把整段 raw JSON 写进了 source
```

局部变量 `source` 和条目自己的 `source` 字段重名，结果每次序列化都把整段 raw 写进
`source`；下一次 `fromJson` 又把这段 `source` 读回来，再写回 raw —— 递归嵌套。
真实数据里单条 `raw` 涨到 **13 MB**、`source` 列 3 MB；导出时解析/格式化这条直接
把进程拖死，文件还没来得及写。

**修复**

- `Item.toJson`：局部变量改名 `raw`；`o.put("source", safeSource(source))`，超过 256 字符
  或形如 `{...}` 的 source 一律降级为 `legacy`（source 只用于排查，不参与判定）。
- `Item.fromJson`：读到坏 source 时把它改成 `legacy`、重写 `rawJson`，并带
  `sourceRepaired = true`；同步拉到这种条目时会标脏，把修复推回仓库。
- `Store` DB 版本 3 → 4：`repairCorruptSources()` 扫描膨胀 raw，就地重写、推进
  `updated_at`、标脏，下一次同步缩小远端 JSON。保留本地文件不影响读取（SQLite 会复用空闲页）。
- 扩展 `mergeItem` 同样清洗 `source`，避免旧数据被扩展再写回去。
- 断言：`Item.toJson` 不再输出整段 raw；`fromJson` 修复嵌套 source；1MB source 的
  raw 经 `toJson`/`Backup.serialize` 后输出 < 10KB。

**验证**

- `./gradlew :app:testDebugUnitTest` → **139 tests / 0 failures**
- `./gradlew :app:assembleDebug` → 通过
- `npm run test:ext` → **46 pass**（新增 source 修复用例）
- 旧库迁移：DB v3 → v4 时自动执行；模拟器实测 13MB raw 修复为 846 字符，导出恢复正常（见下）。

**用户侧操作**：安装新 APK → 打开一次 App（触发 DB 迁移）→ 设置 → 数据与维护 →
重新导出 JSON。第一次同步会把修复后的条目推到仓库，仓库里那条 13MB 的 JSON 会被缩回
正常大小。

#### 追加修复：迁移本身也会被 13MB 行打崩

第一次热修的 `repairCorruptSources()` 用 `SELECT id, raw` 取坏行，Android 的
`CursorWindow` 单行上限约 2MB，13MB 的 raw 直接抛
`SQLiteBlobTooBigException` —— App 启动即崩（`Store.kt:105`）。

修复：

- 只查 `SELECT id, length(raw)`（结果行很小）；
- 用 `substr(raw, offset, 256K)` 分片读，再拼成完整 JSON；每片远低于 CursorWindow 上限；
- 限制最大修复长度 64M 字符，异常行跳过，不再阻塞启动；
- 恢复被误删的 `createFoldersTable`，重新跑两端测试。

**模拟器实测（2026-12-04）**

- 安装新 APK 后启动：进程正常，`PRAGMA user_version = 4`；
- 那条 13MB 的 raw 被修复到 **846 字符**，`source = legacy`，`dirty` 同步后归零；
- 设置 → 数据与维护 → 导出 JSON：生成 **12KB** 文件，未崩溃；
- 文件内容：13 条 items、7 个 folders，`max source length = 6`，`extra` 等未知字段保留；
- `./gradlew :app:testDebugUnitTest` → **139 tests / 0 failures**；
- `npm run test:ext` → **46 pass**。

用户侧：安装新 APK → 打开一次（触发迁移）→ 重新导出 JSON 即可。旧的大 JSON 会在
下一次同步时被缩回正常大小。

---

## 18. Phase 3 — 字段级状态 / 收藏 / 已读 / 笔记 / 高亮 ✅（2026-12-04，代码完成）

**决策**：新增 [ADR 0010](../adr/0010-field-level-item-state.md)。状态字段不再吃整条 LWW，
而是 `state` 对象内逐字段 `(at, device, value)` 决胜。

**已完成**

| 项 | 落点 | 说明 |
|---|---|---|
| 状态模型 | `data/ItemState.kt` | favorite/read/note/highlights，纯数据 + 合并 |
| JSON 协议 | `Item.toJson/fromJson` | 写 `state`；旧 `extra.highlight` 自动迁移成 highlight，extra 保留 |
| 字段级合并 | `SyncEngine.mergeRemote` | 内容整条 LWW，状态逐字段 LWW；本地状态更新会标脏回推 |
| SQLite v5 | `Store` | `favorite/read/note/state_json` 四列；从 raw 回填 |
| 收藏/已读 | `AppViewModelState` + 详情页 | 详情页 chip 切换；首页列表星标 |
| 笔记 | 详情页「状态与笔记」 | 单条笔记，保存到 state.note |
| 高亮 | 详情页 | 展示 state.highlights；扩展抓的选中文字可见 |
| 检索 | `SearchQuery` / `Store.itemFilterFor` | `is:favorite`、`is:unread`、`is:read`、`is:highlighted` |
| 首页快捷筛选 | `DashboardStateFilters` | 「收藏 / 未读」两个 chip，可与文本搜索叠加 |
| 迁移安全 | `Store.onUpgrade` | v4 修复 source 后，v5 加列并回填；大行分片读 |

> 2026-12-04 后续注：Phase 4 增加了「失效」chip，首页现在是收藏 / 未读 / 失效三个。

**验证**

- `./gradlew :app:testDebugUnitTest` → **149 tests / 0 failures**
  - `ItemState` 字段合并/平局/高亮 union/清空笔记；
  - `Item` 旧 `extra.highlight` 迁移；
  - `SyncEngine` 状态与并发内容更新的合并；
  - `Backup` 对 state 的完整 roundtrip；
  - 状态搜索操作符 / chip token 切换。
- `./gradlew :app:assembleDebug` → 通过
- `npm run test:ext` → **46 pass**
- 模拟器：DB 从 v4 升到 **v5**，四列存在、13 条数据保留、`state_json` 默认 `{}`；
  App 正常启动。首页「收藏 / 未读」chip、详情页「状态与笔记 / 收藏 / 已读 / 保存笔记」
  均已渲染；详情页 tab 点击因模拟器上其它悬浮窗抢占未能稳定完成，但状态逻辑有单测覆盖。

**已知偏差 / 取舍**

- 高亮目前是**只读展示**：Android 没有文本选择入口，扩展 / 旧 `extra.highlight` 负责写入；
- 笔记只有一条纯文本，不做多条/富文本；
- `is:highlighted` 用 `state_json LIKE '%"quote"%'` 近似，够用但不做全文索引；
- `state` 内未知的子字段在 `Item.toJson` 时会被已知结构重写（顶层未知字段仍保留，D2）；
- 状态编辑不推进 `updated_at`，所以详情页的「保存」按钮和状态 chip 是两条独立路径；
- 自动标记已读没做（避免每次打开都写一次状态），目前是显式 chip；
- 收藏还没有「续读/收藏」首页专区，只有 chip + 列表星标；
- 重复检测/坏链检查还没做，放到 Phase 4/可选。

**下一阶段**：重复检测与合并、坏链检查；之后回到桌面库（有 PC 时）。

---

## 19. Phase 4 — 重复检测/合并 + 坏链检查 ✅（2026-12-04，代码完成）

> 2026-12-04 后续提交注：坏链检查已升级为独立「链接巡检与失效管理」页，支持全量重扫、
> 实时进度/停止、单条重测与标为正常；下文「最多 30 条」「不会自动重扫」是当时的记录。

**重复检测/合并**

- `data/Duplicates.kt` 只做保守的 URL 变体分组：
  http/https、`www.`/`m.`/`mobile.`/`amp.`、尾部 `/` 与 `/amp`、`?amp=1`、
  `youtu.be` / `youtube.com/shorts`、`twitter.com` / `x.com`；不同 path/query 不合并。
- `DuplicatesScreen`：按组列出，单选 keeper，默认最早的一条；手动确认后合并。
- `mergeDuplicates`：标签/收藏夹取并集，状态做字段级 merge，keeper 空的标题/摘要/封面用别的补；
  其余条目写墓碑（不硬删）。Snackbar 可撤销（恢复整组原快照）。

**坏链检查**

- `data/meta/LinkChecker.kt`：HEAD 为主，403/405/501 降级 GET + `Range: bytes=0-0`；
  2xx/3xx=OK、404/410=BROKEN、401/403/429/451=BLOCKED、5xx=ERROR、网络异常=ERROR。
- 结果只写 SQLite 的 `link_status/link_checked_at/link_code`，**不写 JSON、不产生 commit**。
- 设置 → 数据与维护 → 「检查失效链接」；最多 30 条，只检查 UNKNOWN/ERROR，避免重复扫。
- `is:broken` 搜索 + 列表红色 LinkOff 图标。
- DB v6 增加三列；迁移只加列，不改已有数据。

**验证**

- `./gradlew :app:testDebugUnitTest` → **161 tests / 0 failures**
  - Duplicates：协议/www/m/amp/短链/不同 path 不合并
  - LinkChecker：200/404/403+GET 降级/5xx/状态分类
  - 搜索操作符：`is:broken`
  - 同步拉取不会把本机坏链状态重置成 remote 的默认值
- `./gradlew :app:assembleDebug` → 通过
- `npm run test:ext` → **46 pass**
- 模拟器：DB v6、App 正常启动，13 条数据保留。

**已知偏差 / 取舍**

- 重复检测只按 URL 变体，不做标题/相似度模糊匹配（避免误合并）；
- 合并 keeper 手动选择，没有「全部自动合并」；
- 坏链检查是前台任务，最多 30 条/次；没有 WorkManager 定期扫描；
- 已标记 BROKEN 的条目不会自动重扫（要等后续加「重新检查」入口）；
- BLOCKED 不算失效（403/429 很常见，避免误报）；
- 坏链结果是本机状态，不跨设备同步。

**下一阶段**：桌面全页库（需要 PC 验收）；或可选：坏链「重新检查」、重复检测模糊匹配、统计/回顾。

---

## 20. 输入体验修复 — URL 少了斜杠（2026-12-04）

**反馈**：输入 `https:/github.com` 时提示 `not an absolute url`；看起来像“结尾必须要 `/`”。

**判断**：

- 尾部 `/` **不是必须的**：`https://github.com` 与 `https://github.com/` 都会被规范折叠成
  `https://github.com/`（`canonicalize-v1.tsv` 第 10/11 行已有向量）。
- `https:/github.com` 是 scheme 后面少了一个 `/`，严格来说不是正常的绝对 URL；拒绝本身没错。
- 不合理的部分是**输入体验**：英文异常直接透出，没有告诉用户怎么改。

**修复**：

- `Canonicalizer.normalizeInput` 在保存前修复常见写法：
  - `https:/host` / `https:host` → `https://host`
  - `//host` → `https://host`
  - 裸域名（含点）→ `https://host`
  - `http:` 保留 http，不强行升级 https
- 只在输入层修，不改 `canonicalize` 的冻结规则（D3），规范向量不受影响。
- 异常文案改为中文可操作提示：「网址格式不对：需要以 http:// 或 https:// 开头（例如 https://github.com）」。
- 手动添加、详情改链接、分享目标、HTML 导入都走 `Item.create`，自动生效。

**验证**：`CanonicalizerTest` 新增 2 例（输入修复 + 无效输入文案），
`./gradlew :app:testDebugUnitTest` → **163 tests / 0 failures**。
