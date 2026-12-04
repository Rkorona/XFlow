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
