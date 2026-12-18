# ROADMAP

只追加、不改写：每一条后面跟日期，做完了就勾掉或挪走，不做就说明原因。
技术决策的理由在 [ADR 0002](adr/0002-sync-via-github-repo.md)，不在这个文件里复述。

## 下一步（按优先级）

- [ ] **正文归档**（抓 readability 全文 / 截图，存 R2 + Worker）：ADR D9 把它划出了
      Git 仓库，需要独立的存储，是 v2 的最大一块。
- [x] **收藏夹规范成文**（2026-12-04）：`Folder` 的 path 派生 id、`collections.json` 注册表格式、
      收藏夹墓碑规则已整理至 `docs/spec/collections-v1.md`。
- [ ] **全文检索**：现在 `LIKE` 只够万条以内（2026-12-03 调研：FTS4 的中文分词不可用，
      trigram 需要 FTS5 + SQLite 3.34，即 API 31+，比 minSdk 29 高一档；量大后要么抬 minSdk
      上 FTS5 trigram，要么保持 LIKE，见 `Store.kt` 检索注释）。
- [x] **跨设备恢复只剩 URL**（2026-12-04）：墓碑按 D6 只留最小事实；回收站已提供
      「从 git 历史恢复全文」入口（`restoreFromHistory`，多 1~2 个请求），无标题墓碑会
      标出这个入口。

## 待验证（代码完成 ≠ 验收过）

- [x] **真实 GitHub 同步跑通**（2026-12-03）：首次全量、增量拉取、推送都是真仓库；
      删除 → 墓碑推送 → 撤销 → 条目复活（head 连续变化、dirty 归零）。
- [x] **Chrome 扩展装载验收**（2026-12-03）：popup 取活 DOM、入队、推送、重复收藏去重正常。
- [ ] **冲突场景**：两台设备改同一条（同一秒级时间戳 + 不同 device）、离线攒改动后回连，
      以及 422 重试实际走一遍 —— 这两条目前只有单测覆盖。
- [ ] **Firefox 扩展装载**（桌面 / Android）与 Quetta 共用 manifest（ADR 未决问题 2、3）。
      （2026-12-04 注：ADR 0002 已无「未决问题」章节；Quetta 走 Chrome manifest，
      Firefox 桌面/Android 走 `manifest.firefox.json`。）
- [ ] 首次同步在 >5k 条时的 zipball 耗时（ADR 代价一条）。

## 明确不做

- 自建后端 / 数据库；Gist 存数据；Accessibility Service 嗅探 URL（Play 政策风险）。
- 实时推送：GitHub 没有推送通道，跨设备延迟就接受 15 分钟级。

## 2026-12-12 审查后的六项修复

审查结论见对话记录（Android 端精装修、扩展同步内核精装修、桌面产品面仍是毛胚）；
这里只记改了什么、还没验收什么。

- [x] **两端合并语义对齐**（2026-12-12）：扩展 `mergeItem` 补上时间戳只进不退、
      慢钟不复活墓碑、`device` 只在内容真变时换、`state` 字段级 LWW、高亮改写入
      `state.highlights`（含 legacy `extra.highlight` 迁移），未知 `state` 子键原样保留。
      语义写在 [ADR 0011](adr/0011-extension-queue-and-unreadable-blobs.md) D11.3。
- [x] **扩展队列跨上下文互斥**（2026-12-12）：`withQueueLock` + `xflow:flush` 轮次锁，
      堵住"两个上下文同时收藏丢条目"（ADR 0011 D11.1）。
- [x] **坏远端条目不再静默消失**（2026-12-12）：解析失败的 path 不记 `remoteBlobs`、
      这一轮不确认 `sync.etag`，下一轮重试（ADR 0011 D11.2）。
- [x] **新用户第一公里**（2026-12-12）：首页空态加「添加书签 / 连接 GitHub 同步」按钮、
      0 条时不再显示「已全部归类」、分享面板常驻标签输入框与取消入口、倒计时只在完全
      没操作时生效（6s → 10s）。
- [x] **详情页保存语义统一**（2026-12-12）：系统返回、Hero 返回、「保存并返回」都走
      `commitAndLeave()`，分类改动不再静默蒸发。
- [x] **转屏不再弹回首页**（2026-12-12）：`screen` / `detailReturn` / `trashReturn` 改
      `rememberSaveable` + `ScreenSaver`。
- [ ] **本轮改动的人工验收**：真机转屏、分享面板键盘遮挡（`ADJUST_PAN`）、
      两个浏览器窗口同时收藏（真 Web Locks 而非 node 假锁）、坏 JSON 条目自愈。
      单测与构建已过（Android 177 项、扩展 68 项）。

## 2026-12-13 设置分层与双主题

- [x] **设置页分层**（2026-12-13）：一级页只留三段入口（外观与主题 / GitHub 仓库与同步 /
      数据与维护），二级子页共用 `SettingsSubpageScaffold`（左上角返回、底部导航隐藏）。
      查重 / 坏链改为从「数据与维护」进入，返回也回那里，不再落回一级页。
- [x] **第二套主题「赤陶」与主题切换**（2026-12-13）：`AppTheme` 枚举（硅青 / 赤陶）各带
      完整 colorScheme 与形状梯度，色值集中在 `TerracottaColor.kt`；选择落 SharedPreferences
      （`Settings.appThemeId` + `StateFlow`），脏值回落硅青，切换即时生效。
      `ThemeContrastTest` 按 WCAG 覆盖两套主题的明暗对比度（正文 4.5:1、描边 3:1）。
- [ ] **主题的人工验收**：赤陶在真机深色下的观感（对比度只是下限）、切换主题后已打开的
      详情页 Hero 与分享接收面板不闪回旧色、动态取色（`dynamicColor`）与两套品牌色的取舍。

## 2026-12-15 同步与扩展稳定性修复

- [x] **本地写入防覆盖**（2026-12-15）：DB v7 给 `items` / `folders` 增加本地 `rev`；拉取合并用
      `upsertIfVersion` 条件写重试，推送成功只清 `rev` 仍一致的 `dirty`，避免同步期间的用户编辑被
      覆盖或被误清。
- [x] **墓碑保留本机正文**（2026-12-15）：远端墓碑合入时保留本机已有的标题/摘要/封面/标签等
      正文（远端仍序列化为最小墓碑）；完整 JSON 备份对已删除条目也保留正文。
- [x] **空仓库 / 缺分支初始化**（2026-12-15）：空仓库先用 Contents API 写初始 `README.md` 建首个
      commit；配置分支不存在时从默认分支接出；扩展端同样处理。
- [x] **扩展稳定性**（2026-12-15）：推送读取远端加 `cache: 'no-store'` 避免陈旧 ref 导致 422；
      `flushUntilGone` 补推被旧批次漏掉的条目。
- [x] **元数据抓取内网护栏**（2026-12-15）：`PageFetcher` 只允许公网 http(s) 地址，重定向目标也在
      拦截范围内的 network interceptor 检查。
- [x] **发布脚本**（2026-12-16）：新增 `tools/release-box1.sh`（同步代码、上传签名材料、校验
      `apksigner` 并拉回 `dist/apk/app-release.apk`）。
- [ ] **本轮人工验收**：并发编辑期间同步不丢改动、墓碑跨设备历史恢复、空仓库首次同步。
      当前统计：Android 单测 186 项（本机不能跑 Gradle，待在 1 号机验证）；扩展测试
      `npm run test:ext` 本机实跑 70 项通过（上节记录的 177 / 68 是 2026-12-12 当时的值）。
