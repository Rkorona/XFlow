# XFlow

个人用的书签收藏管理器，参照 Raindrop 的形态，**Android 优先**。

数据存在一个**私有 GitHub 仓库**里，不需要服务器、不需要注册、零运维。
每条收藏是一个 JSON 文件，同步靠 GitHub REST API 的 Git Data API 批量提交。

---

## 当前状态

已完成：

| 部分 | 状态 |
|---|---|
| 同步协议（采集载荷 / 仓库布局 / 冲突策略 / 配额预算） | ✅ `docs/adr/0002-sync-via-github-repo.md` |
| URL 归一化 + 条目 ID 规范 + 测试向量 | ✅ `docs/spec/` + `tools/gen_spec.py` |
| Android：分享目标（`ACTION_SEND`） | ✅ 已在真机跑通 |
| Android：本地镜像（SQLite）+ 列表/搜索/集合筛选 | ✅ |
| Android：详情/编辑（标题、摘要、标签、集合） | ✅ |
| Android：与 GitHub 仓库双向同步 | ✅ 代码完成，**待你配 PAT 后实测** |
| Android：元数据抓取（标题 / 描述 / OG 图 / favicon） | ✅ 已在真机验证 |
| Android：图标与封面渲染 | ✅ 列表 favicon + 详情 16:9 封面 |
| **浏览器扩展（Chrome / Quetta / Firefox，MV3）** | ✅ 代码完成，**待你装载验收** |
| 单测 | ✅ Android 61 个 + 扩展 36 个 |

---

## 元数据抓取

分享进来时只有 URL，标题/描述/封面由客户端抓。

**为什么在客户端抓**：没有服务器（ADR 0002 的约束）；单条抓取成本很低，用 WorkManager 跑就行。

**三个真实世界的坑，都写了测试：**

1. **编码** —— 中文站大量还是 GBK/GB18030。按 UTF-8 硬解会得到一屏乱码标题。
   顺序是：`Content-Type` 里的 charset → 前 4KB 字节里的 `<meta charset>` → 最后才回落 UTF-8。
   并把 `gb2312`/`gbk` 统一按 `GB18030`（超集）解码，避免丢字。
2. **体积** —— 页面可能有几十 MB，只读前 **512KB** 就够 `<head>` 用了。
3. **相对链接** —— `og:image` 常写成 `/img/a.png`，必须按**跟随重定向之后的最终 URL** 解析；
   同时支持 `<base href>`。

**解析优先级**：OpenGraph > Twitter Card > 普通 `meta` / `<title>`。
（`<title>` 常带站名后缀，所以放最后。）

**两条不能违反的纪律：**

- **只填空字段**，绝不覆盖用户手写的标题。抓取期间用户编辑过这条（`updatedAt` 变了）就整体放弃。
- **抓完一定跑一次同步**，否则新标题要等下一个同步周期才推上去。

队列存在 SQLite 的 `pending_meta` 表里，所以进程被杀了抓取也不会丢。
失败重试 3 次后放弃，并记 `meta_done = 1` 避免每次都被反复重排。

存量条目可以在「同步设置 → 补全缺失的元数据」里补。

## 图怎么画

**列表只放 favicon（28dp），封面只放详情页。**

不是因为省事，而是两个界面的目标相反：列表是检索界面，一屏 8~10 条才有用，
每行塞一张 16:9 大图会让信息密度直接崩掉；详情页只有一个条目，封面反而是主体。

图片加载用 Coil 3：

- 内存缓存 15%、磁盘缓存 64MB（存放在 `cache/image_cache`）
- favicon 按域名复用，同一站点下几十条收藏只会产生一次请求
- 没抓到 `<link rel=icon>` 时猜 `https://<host>/favicon.ico`，猜错就走字母兑底
- 字母兑底用 [AsyncImage] 而不是 `SubcomposeAsyncImage`：后者会给每行开子组合，
  几百个 favicon 的滚动场景会拖帧率

该加载哪张图、字母取哪个字 —— 这些判断抽在 `ItemImages` 里（纯逻辑，可单测）。

---

## 浏览器扩展

```bash
npm run build:ext        # → dist/chrome/ 和 dist/firefox/
```

然后：

| 浏览器 | 怎么装 |
|---|---|
| Chrome / Edge / Quetta / Mises | `chrome://extensions` → 开开发者模式 → 「加载已解压的扩展程序」→ `dist/chrome` |
| Firefox（桌面 / Android） | `about:debugging#/runtime/this-firefox` → 「临时载入附加组件」→ 选 `dist/firefox/manifest.json` |

配置在扩展的「选项」里（与 APK 的「同步设置」填同一套 owner/仓库/PAT），
**两边的 `device` 标识要不一样**。

### 为什么扩展不发网络请求

APK 端要自己抓页面（`PageFetcher`），扩展**不用**：页面已经在用户浏览器里渲染好了，
直接读 DOM 就能拿到

- **登录态后面**的内容（付费文章、内部文档）
- JS 注入后的 OG 标签（很多 SPA 的 OG 是客户端渲染的）
- 用户当前选中的文本（存进 `extra.highlight`）和滚动位置

这些正是服务端抓取拿不到的 —— ADR 0002 里说的"扩展端元数据质量代差"就是这个意思。

### 几个实现取舍

- **`grabPage` 必须自包含**：`chrome.scripting.executeScript` 会把它 `toString()` 后注入页面，
  引用任何模块级变量都会 `ReferenceError`。所以它只负责原样搜集，
  挑选和解析交给扩展上下文里的纯函数 `extractMeta`（因此可单测）。
- **先落队列再推送**：收藏这个动作绝不能因为网络/限流失败而丢掉。
  推送失败就留在 `storage.local` 的队列里，由 `chrome.alarms` 每 5 分钟重试。
- **一批只产生一个 commit**：连续收藏几条会在同一个 flush 里合并提交
  （ADR D7 的限额红线）。无变化的条目直接跳过，不产生空 commit。
- **manifest 两份**：Chrome 用 `background.service_worker`，Firefox 用 event page
  （`background.scripts` + `type: module`，需要 Firefox 128+）。

扩展没有发布到任何商店，也没有内置任何 PAT —— 只能本机「加载已解压的扩展」。

---

## 设计要点（详见 ADR 0002）

**入口**：Android 端的通用入口是**分享目标** —— Chrome / Firefox / Quetta 的分享菜单都能走。
移动端浏览器扩展只覆盖 Firefox 那一小撮用户，所以不是主力路径。
桌面端则相反，扩展才是主力（也是元数据质量最高的入口）。

**身份**：`id = sha256(canonical_url)` 前 12 位。
同一个页面不管从哪台设备、哪个浏览器收藏，都落到同一个文件 —— 去重免费，跨 ID 冲突归零。

**仓库布局**

```
items/<id 前 2 位>/<id>.json     # 每条收藏一个文件，256 个分片目录
meta.json
collections.json
```

**配额红线**（这决定了整个同步层的写法）

| 限制 | 数值 |
|---|---|
| 主限额 | 5,000 请求/小时 |
| **内容创建限额** | **80/分钟、500/小时** ← 真正的瓶颈 |
| 304 条件请求 | **不计入配额** |

所以：**一次推送只能有一个 commit**。绝不为每条收藏单独提交，那样 17 分钟就能打满限额。
实现上一次推送是 3 个内容创建请求（tree / commit / ref），改 1 条和改 100 条一样贵。

**冲突**：同一条记录在两台设备并发编辑时按 `updated_at` 取新（LWW）；
时间戳相等时按 `device` 字典序决胜，保证两端算出的赢家一致。删除一律软删除（墓碑）。

---

## 删除与墓碑

删除**不会**把仓库里的文件拿掉，而是写成一条墓碑：

```json
{ "schema": 1, "id": "2dce0a4c5044", "id_algo": 1,
  "canonical_url": "https://example.com/a",
  "created_at": "...", "updated_at": "...",
  "deleted": true, "device": "android-sm-s9380" }
```

**为什么不能硬删**：没有墓碑，另一台设备就分不清“这条被删了”和“我本地丢了”。
一个离线设备带着**未推送的改动**重新推一次，死条目就复活了。墓碑把“删除”变成一个
有时间的、可比较的事件，LWW 让两端结论一致。

墓碑只保留定位和时间戳（~150B），不包含标题/摘要/标签，所以翻仓库时一眼能看出它是死的。
**“恢复”在本地仍然有效**，因为本地数据库保留着完整数据。

清理：设置页 →「已删除项」→ 清理。默认只清 **30 天前**的（让复活窗口过去），
也可以「全部清理」（不分年龄，给测试数据或确定已全同步的场景）。

---

## 构建与安装

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 Android SDK（`compileSdk 37.1`）。本机 SDK 路径写在 `local.properties` 或环境变量 `ANDROID_HOME`。

跑测试：

```bash
./gradlew :app:testDebugUnitTest   # Android：54 个
npm run test:ext                   # 扩展：35 个
```

测试覆盖：
- `CanonicalizerTest` —— 逐条比对 `docs/spec/canonicalize-v1.tsv`，保证三端 ID 算法一致
- `GitHubClientTest` —— 用 MockWebServer 验证请求形状：一次推送只有 3 个内容创建请求、
  内容内联而不是逐个 create blob、304 识别、422 走重试、`force: false`
- `PageParserTest` / `PageFetcherTest` —— 元数据解析：实体转义、单引号属性、
  `<base href>`、GBK 解码、512KB 截断、重定向后的相对图片、内网地址拦截
- `ItemImagesTest` —— 该加载哪张图、字母兑底
- 扩展侧同一份 TSV 也跑一遍，另加 `extract`（OG 优先级、相对链接）与
  `item`（只填空字段的合并、未知字段保留、空操作不产生 commit）与
  `github`（用假 fetch 验证请求序列与限额红线）

---

## 配置（第一次使用）

1. **建一个私有仓库**（不要用 Gist —— secret gist 不是私有的，只是"未列出"）
2. 建一个 **fine-grained PAT**：
   - Repository access：只选这一个仓库
   - Permissions：`Contents: Read and write`
   - 有效期建议 1 年
3. 打开 App → 右上角齿轮 → 填 `owner` / 仓库名 / 分支 / PAT → 「测试连接」→「保存并同步」

PAT 用 Android Keystore 里的 AES-256-GCM 密钥加密后存 SharedPreferences，明文不落盘。

**轮换 PAT**：GitHub 上新建一个 → App 里填新的 → 保存 → 撤销旧的。

---

## 目录结构

```
app/src/main/kotlin/io/xflow/
├── XFlowApp.kt                   手写 DI 容器
├── MainActivity.kt
├── ShareTargetActivity.kt        ACTION_SEND 分享目标
├── data/
│   ├── Canonicalizer.kt          canonicalize v1 + 条目 ID（冻结的规则）
│   ├── Item.kt                   采集载荷模型，保留未知字段
│   ├── Settings.kt               配置 + Keystore 加密的 PAT
│   ├── Store.kt                  SQLite 本地镜像 + 元数据队列
│   ├── meta/
│   │   ├── PageMeta.kt           元数据模型
│   │   ├── PageParser.kt         head 扫描器（纯 JVM，可单测）
│   │   ├── PageFetcher.kt        HTTP + 编码嗅探 + 体积上限（纯 JVM）
│   │   └── MetadataWorker.kt     抓取队列消费者
│   ├── net/GitHubClient.kt       Git Data API（纯 JVM，可单测）
│   └── sync/
│       ├── SyncEngine.kt         拉取 / 推送 / LWW 合并
│       └── SyncWorker.kt         WorkManager 周期同步
└── ui/
    ├── AppViewModel.kt
    ├── Screens.kt                列表 / 详情 / 设置
    └── theme/

docs/
├── adr/0002-sync-via-github-repo.md    同步协议（最重要的文档）
└── spec/canonicalize-v1.{json,tsv}     URL 归一化规范 + 测试向量

tools/gen_spec.py                      规范与测试向量的生成器

extension/
├── manifest.chrome.json / manifest.firefox.json
├── icons/                        tools/gen_icons.py 生成
├── src/
│   ├── canonicalize.js           spec 的 JS 实现（逐条跑 TSV）
│   ├── item.js                   采集载荷 + 合并规则（只填空字段）
│   ├── extract.js                grabPage（注入页面）+ extractMeta（纯函数）
│   ├── github.js                 Git Data API
│   ├── queue.js                  本地队列 + flush
│   ├── background.js             service worker
│   └── popup.html / options.html / ui.css
└── test/                         node --test

tools/
├── gen_spec.py                   规范与测试向量（JSON + TSV）
├── gen_icons.py                  纯标准库 PNG 图标生成
└── build-ext.mjs                 产出 dist/chrome 与 dist/firefox
```

---

## 已知限制

- **正文归档不做**：HTML 快照会把 Git 仓库撑爆，需要独立的存储（R2/Worker），已留作 v2。
- **不是实时同步**：后台 WorkManager 最短 15 分钟；前台轮询 5 分钟（条件请求 304 免费）。
- **提交历史会吵**：每次同步一个 commit。换来的是误删可恢复、改动可审计。
- **没有全文检索**：现在用 SQL `LIKE`，万条以内够用；需要时再上 FTS4。

## 明确不做

- 自建后端 / 数据库
- Gist 存数据
- Accessibility Service 嗅探 URL（Play 政策风险）
