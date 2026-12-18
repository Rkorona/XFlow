# XFlow

个人用的书签收藏管理器，参照 Raindrop 的形态，**Android 优先**。

数据存在一个**私有 GitHub 仓库**里：不需要服务器、不需要注册、零运维。
每条收藏是一个 JSON 文件，同步走 GitHub REST API 的 Git Data API 批量提交。

- 为什么这么设计（通道 / 身份 / 布局 / 冲突 / 配额红线）：[ADR 0002](docs/adr/0002-sync-via-github-repo.md)
- 收藏/已读/笔记/高亮为什么字段级合并：[ADR 0010](docs/adr/0010-field-level-item-state.md)
- 下一步做什么、明确不做什么：[ROADMAP](docs/ROADMAP.md)

---

## 能做什么

- **Android**：分享目标收藏（顺手打标签/选收藏夹）；列表 / 网格双视图、搜索、标签
  （改名/合并/删除）、嵌套收藏夹（改名/移动/级联删除）；回收站；多选批量（移动、
  移除标签/收藏夹、撤销）；导入导出 Netscape HTML；GitHub 双向同步；分享进来后自动抓
  标题 / 摘要 / 封面；设置页分外观与主题 / GitHub 仓库与同步 / 数据与维护三个子页，
  内置硅青 / 赤陶双主题。
- **浏览器扩展（MV3）**：Chrome / Quetta / Firefox（桌面 + Android 128+），
  元数据取自当前页面的活 DOM，先落本地队列再推送。

## 构建与安装

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 Android SDK（compileSdk 37.1，minSdk 29）。SDK 路径写 `local.properties`
或环境变量 `ANDROID_HOME`。

### 测试

```bash
./gradlew :app:testDebugUnitTest   # 纯 JVM，不需要设备
npm run test:ext                   # 扩展（node --test）
python3 tools/gen_spec.py          # 重新生成 docs/spec/canonicalize-v1.{json,tsv}
```

`docs/spec/canonicalize-v1.tsv` 是**测试夹具**：两端单测逐行读它，保证 Kotlin 与 JS
的 URL 归一化结果一致。要改规则 = 抬 `id_algo` 并写迁移，不是改这个文件。

## 配置（第一次使用）

1. 建一个**私有仓库**（不要用 Gist：secret gist 不是私有的，只是"未列出"）
2. 建一个 fine-grained PAT：只授权这个仓库；`Contents: Read and write`；建议 1 年
3. App 右上角头像进设置页 →「GitHub 仓库与同步」：填 owner / 仓库名 / 分支 / PAT
   （本机标识已自动生成，可按需修改），点同步卡片里的「保存并同步」（会立刻同步一次；
   空仓库/分支不存在时会自动初始化或从默认分支接出）；想单独验证连通性与写权限时
   再点「测试」（它读的是已保存的配置，不是输入框草稿）。

PAT 用 Keystore 里的 AES-256-GCM 密钥加密后存 SharedPreferences，明文不落盘。
轮换：GitHub 建新的 → App 填新的 → 保存 → 撤销旧的。

扩展在「选项」里填同一套 owner / 仓库 / PAT，**两边的 `device` 标识要不一样**。
浏览器扩展没有 Keystore，PAT 明文存在 `storage.local`（只在本机加载，属于已接受的取舍）。

## 搜索与批量

搜索框支持最小操作符，其余词仍按标题 / URL / 摘要 / 标签 / 收藏夹匹配：

- `#标签`：按标签筛选
- `folder:工作/前端`：按收藏夹筛选
- `site:github.com`：按域名（含子域名）
- `is:untagged`：只看没打标签的条目
- `is:unfiled`：只看不属于任何收藏夹的条目（收藏夹页顶部的「未分类」就是这个筛选）
- `is:favorite`：只看收藏
- `is:unread` / `is:read`：未读 / 已读
- `is:highlighted`：只看有网页高亮（扩展抓到的选中文字）的条目
- `is:broken`：本机检查为失效的链接

标签和收藏夹筛选可以**叠加**；首页搜索框下面有「收藏 / 未读 / 失效」快捷 chip。详情页可以切换收藏/已读、写笔记，并展示扩展抓到的选中文字（高亮）。状态字段级同步，
不会因为在一台设备上标已读而冲掉另一台设备的标题编辑。
多选工具栏支持「全选当前结果 / 加标签 / 加入收藏夹 / 移动到收藏夹 / 移出收藏夹 / 移除标签 / 删除」，批量编辑可撤销。
收藏夹页也支持搜索、排序、列表/网格切换和直接添加书签。

**未分类**：没有放进任何收藏夹的条目（包括扩展里留空集合保存的）会在两处聚合：
首页「按收藏夹浏览」里的「未分类 · N」chip（选中后列表标题变成「未分类」，「全部」chip 不再高亮，
避免把总数当成筛选结果），以及收藏夹页概览卡里的「未分类 N」。它不是真的收藏夹，
也不写仓库 —— 点收藏夹页那张卡会跳到首页并选中这个 chip，多选后「加入收藏夹」即可清空。

**扩展里手填的收藏夹**：扩展只写条目、不写 `collections.json`，所以这些名字在 App 的注册表里
本来没有记录。收藏夹页把「注册表 ∪ 条目里出现过的路径」都当收藏夹显示，因此它们照样出现在
收藏夹页；对它改名/移动/建子级时才真正落库。删掉这种派生收藏夹会给旧路径补一条墓碑，
防止其它设备上的残留引用把它带回来。

设置 → 数据与维护里有两个整理工具：

- **查找重复书签**：按 http/https、www、amp、youtu.be 等 URL 变体分组，人工选 keeper 后合并
  （标签/收藏夹/收藏/笔记/高亮一起合并，其余条目标墓碑）；合并会改条目并标脏，下次同步推送。
- **链接巡检与失效管理**：独立页面，支持「巡检待查 / 全量重扫」、实时进度与停止，
  以及单条重测 / 忽略（标为正常）/ 删除（移入回收站）；结果只存本机，不写仓库；用 `is:broken` 筛选失效项。

## 添加网址

`https:/github.com`、`https:github.com`、`//github.com`、裸域名 `github.com` 都会在保存前
自动补成 `https://github.com`；结尾带不带 `/` 都可以（规范会把两者折叠成同一个 ID）。
只有真正无法解析的输入才会提示「以 http:// 或 https:// 开头」。

## 备份与恢复

- **Netscape HTML**：给浏览器用，导入 Chrome / Firefox / Safari；按 URL 去重。
- **完整 JSON**：设置 → 数据与维护 → 导出/导入 JSON。保留未知字段、墓碑和收藏夹注册表，
  换机或重建时用它，不要用 HTML 当唯一备份。
- **从仓库重建本地**：先尝试推送未同步改动（失败就中止），再清空本地缓存、从仓库 zipball
  全量拉取。设置、PAT 和最近搜索不受影响。
- **回收站**：支持多选批量恢复、彻底删除；无标题的墓碑只显示域名，并提供
  「墓碑已精简 · 从 git 历史恢复全文」入口，可从 git 历史恢复删除前的完整版本
  （需要已配置仓库）。

## 元数据抓取

分享进来时只有 URL，标题 / 描述 / 封面由客户端抓（没有服务器）。三个真实世界的坑：

1. **编码** —— 中文站大量还是 GBK/GB18030。顺序：`Content-Type` 的 charset →
   前 4KB 里的 `<meta charset>` → 回落 UTF-8；`gb2312`/`gbk` 统一按 `GB18030` 解码。
2. **体积** —— 只读前 **512KB**，够 `<head>` 用。
3. **相对链接** —— `og:image` 常写成 `/img/a.png`，必须按**重定向之后的最终 URL** 解析，
   并支持 `<base href>`。

抓取只允许公网 `http(s)` 地址：`localhost`、内网 IP 以及重定向到这些地址的目标会被拒绝
（`PageFetcher` 的内网护栏，避免误存内网链接后反向请求本机/内网）。
优先级 OpenGraph > Twitter Card > 普通 `meta` / `<title>`；摘要截断到 600 字符。

两条不能违反的纪律：

- **只填空字段**，绝不覆盖手写标题；抓取期间用户编辑过（`updatedAt` 变了）就整体放弃。
- **抓完跑一次同步**，否则新标题要等下一个同步周期。

队列在 SQLite 的 `pending_meta` 表里，进程被杀也不丢；自动重试 3 次后**停下但保留失败原因**，
详情页的抓取状态区会直接写「抓取失败：HTTP 403」并给一个「重试」按钮，更多菜单里的
「重新抓取网页信息」也会把次数清零重新排队。
存量条目在设置页「数据与维护 → 补全缺失的元数据」。

### 图

列表行放 favicon；网格卡片（16:9）、详情页顶部大封面和首页「最近收录」卡片用封面图。
首页和收藏夹页的列表标题右侧有列表/网格切换，选择在本次 App 会话内保持（重启后回到
默认列表）。Coil 3 内存 15%、磁盘 64MB；该加载哪张图、字母兜底取哪个字都在 `ItemImages`
（纯逻辑，可单测）。

## 浏览器扩展

```bash
npm run build:ext        # → dist/chrome/ 和 dist/firefox/
```

| 浏览器 | 怎么装 |
|---|---|
| Chrome / Edge / Quetta / Mises | `chrome://extensions` → 开发者模式 → 加载已解压 → `dist/chrome` |
| Firefox（桌面 / Android） | `about:debugging#/runtime/this-firefox` → 临时载入 → 选 `dist/firefox/manifest.json` |

扩展**不抓取网页正文**：页面已经在浏览器里渲染好，直接读 DOM 就能拿到登录态后面的内容、
客户端渲染出来的 OG、用户选中的文本和滚动位置 —— 这些是服务端抓取拿不到的。
扩展只访问 `api.github.com`：读写条目、读 ref/tree、在空仓库时写初始化 README；
不写 `collections.json`。

三个实现约束：

- `grabPage` 必须自包含（`executeScript` 会把它 `toString()` 注入页面），
  解析交给纯函数 `extractMeta`，所以可单测。
- 先落 `storage.local` 队列再推送；队列读改写有跨上下文锁（Web Locks，无则同上下文串行），
  推送轮次另有让路锁，避免多个上下文重复提交。
- 失败由 `chrome.alarms` 每 5 分钟重试，一批只产生一个 commit；推送读远端时绕过 HTTP 缓存，
  避免旧 ref 导致 422。

manifest 两份：Chrome 用 `background.service_worker`，Firefox 用 event page +
`browser_specific_settings`（需要 Firefox 128+）。没发布到商店，也没有内置 PAT。

## 删除与墓碑

删除写墓碑而不是删文件：`deleted: true` 并推进 `updated_at`，只保留
`schema / id / id_algo / canonical_url / created_at / updated_at / device`。

没有墓碑，另一台设备就分不清"被删了"和"本地丢了"，离线设备带着未推送改动一推就复活。
清理只在设置页「数据与维护」手动触发：只清 `dirty = 0` 的、默认只清 **30 天前**的；
另有一个不分年龄的「全部清理」，带更强警告。不做自动 GC —— 没有服务端就无法判断
"所有设备都已经看到这条删除"。

**同步不会把删掉的拉回来**，这是刻意的：推送的那一刻仓库里那条已经变成墓碑，
拉取（LWW）只会得到"它被删了"。误删有两个入口：删除后 Snackbar 上的「撤销」（按删除前
的快照恢复），或收藏夹页的回收站。恢复会推进 `updated_at` 并标脏，下次推送把墓碑改回
正常条目，其它设备也跟着恢复。

限制：墓碑是最小化的，所以**在本机直接恢复最小墓碑只能拿回 `canonical_url`**
（标题/摘要/标签在删除时就已经不在仓库里了）。需要完整内容时用回收站里的
「从 git 历史恢复全文」入口（`restoreFromHistory`，需要已配置仓库），从删除前的提交里
取回完整版本。

## 已知限制

- **正文归档不做**：HTML 快照会把 Git 仓库撑爆，需要独立存储（R2/Worker），留作 v2。
- **不是实时同步**：后台 WorkManager 15 分钟；写完后 60 秒防抖合并推送；没有前台轮询。
- **提交历史会吵**：每次同步一个 commit，换来可 revert、可审计。
- **没有全文检索**：用 SQL `LIKE`，万条以内够用。

## 明确不做

- 自建后端 / 数据库
- Gist 存数据
- Accessibility Service 嗅探 URL（Play 政策风险）
