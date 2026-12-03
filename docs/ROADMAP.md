# ROADMAP

只追加、不改写：每一条后面跟日期，做完了就勾掉或挪走，不做就说明原因。
技术决策的理由在 [ADR 0002](adr/0002-sync-via-github-repo.md)，不在这个文件里复述。

## 下一步（按优先级）

- [ ] **正文归档**（抓 readability 全文 / 截图，存 R2 + Worker）：ADR D9 把它划出了
      Git 仓库，需要独立的存储，是 v2 的最大一块。
- [ ] **收藏夹规范成文**：`Folder` 的 path 派生 id、`collections.json` 注册表格式、
      收藏夹墓碑规则目前只在代码注释里，需要一份 `docs/spec/collections-v1.md`。
- [ ] **全文检索**：现在 `LIKE` 只够万条以内，量大后上 FTS4（ADR 未决问题 4）。
- [ ] **跨设备恢复只剩 URL**：墓碑按 D6 只留最小事实，另一台设备上恢复只能拿到
      `canonical_url`。要么在回收站对「无标题的墓碑」给一句提示，要么把恢复改成
      "从 git 历史取删除前那版 blob"（多 1~2 个请求，能恢复全文）。

## 待验证（代码完成 ≠ 验收过）

- [ ] **真实 GitHub 同步跑通**：配 PAT 后走一遍 首次全量 → 增量 → 冲突（两台设备改同一条）
      → 离线攒改动 → 回连；顺带确认 422 重试与限额没踩到。
- [ ] **扩展装载验收**：Chrome 与 Firefox（桌面 / Android）各装一次、各收藏一条，
      确认队列落盘、5 分钟重试、一批一个 commit。
- [ ] Quetta 能否共用 Chrome 那份 MV3 manifest（ADR 未决问题 2）。
- [ ] Firefox for Android 扩展与桌面是否同一份代码（ADR 未决问题 3）。
- [ ] 首次同步在 >5k 条时的 zipball 耗时（ADR 代价一条）。

## 明确不做

- 自建后端 / 数据库；Gist 存数据；Accessibility Service 嗅探 URL（Play 政策风险）。
- 实时推送：GitHub 没有推送通道，跨设备延迟就接受 15 分钟级。
