# AGENTS.md

给 AI agent 的项目守则。**事实来源是现有文档，不要在这里复述**：

- 设计与用法 → [README.md](README.md)
- 同步架构的决策与理由 → [docs/adr/0002-sync-via-github-repo.md](docs/adr/0002-sync-via-github-repo.md)
- 计划（只追加、不改写）→ [docs/ROADMAP.md](docs/ROADMAP.md)

## 项目速览

Android（Kotlin）+ 浏览器扩展（MV3 JS）两端，数据存私有 GitHub 仓库，无服务器。
两端必须保持行为一致：同一份 URL 归一化规则、同一套 JSON 条目结构。

## 命令

```bash
./gradlew :app:assembleDebug      # 构建 APK（需要 local.properties 或 ANDROID_HOME）
./gradlew :app:testDebugUnitTest  # Android 端测试：纯 JVM，不需要设备/模拟器
npm run test:ext                  # 扩展测试（node --test）
npm run build:ext                 # → dist/chrome/ 和 dist/firefox/
python3 tools/gen_spec.py         # 重新生成 docs/spec/canonicalize-v1.{json,tsv}
```

Gradle 脚本一律 **Kotlin DSL**（`build.gradle.kts`，含 `app/`）：不要写 `def` / `minifyEnabled false` /
`compileSdk 37` 这类 Groovy 写法，`*.gradle` 不许再新增。release 签名靠 Gradle 属性注入，
不落库：`./gradlew :app:assembleRelease -PRELEASE_STORE_FILE=<abs path> -PRELEASE_STORE_PASSWORD=…
-PRELEASE_KEY_ALIAS=… -PRELEASE_KEY_PASSWORD=…`（路径建议用绝对路径，相对路径按 `app/` 解析）。

## 红线（违反会造成数据损坏，改动前必须读 ADR）

1. **不要直接编辑 `docs/spec/canonicalize-v1.tsv` 来"改规则"**。它是测试夹具，
   两端单测逐行读同一份文件。归一化规则一旦上线即冻结（否则同一 URL 会产生新 ID、
   出现重复条目）；要改 = 抬 `id_algo` 并写一次性迁移。
2. **绝不为单条书签建 commit**。GitHub 内容创建限额 80/分钟、500/小时；
   逐条提交 17 分钟打满配额。改动必须批量合并进一次 commit（App 端 60 秒防抖，
   扩展端 storage 队列攒一批）。
3. **未知 JSON 字段必须原样写回**（ADR D2）。入库在原始 JSON 上原地改已知字段，
   不要把 Item "规范化"成只含已知字段的全新对象——否则新端加的字段被旧端抹掉。
4. **删除一律软删除**：`deleted: true` 且推进 `updated_at`。硬删会让离线设备
   下次拉取时"复活"条目。墓碑只保留最小字段集（schema/id/id_algo/canonical_url/
   created_at/updated_at/device），不要往墓碑里加内容。
5. **PAT 不进 git、不进日志、不硬编码**。Android 端用 Keystore AES-256-GCM 加密后存
   SharedPreferences；扩展端存 `storage.local`（浏览器扩展没有 Keystore，属于已接受的
   明文存储风险）。不要把 PAT 硬编码进 manifest 或脚本。
6. **App 与扩展两端的 `device` 标识必须不同**（LWW 冲突决胜依赖它）。

## 行为约定

- **抓元数据只填空字段**，绝不覆盖手写标题；抓取期间 `updatedAt` 变了就整体放弃。
- 扩展的 `grabPage` 必须自包含（`executeScript` 会 `toString()` 注入页面）；
  可测逻辑抽到 `extractMeta` 等纯函数，单测在 `extension/test/`。
- Android 端可单测的纯逻辑放在 `data/` 下（如 `ItemImages`），UI 层不塞逻辑。
- UI 动效只用 [MotionTokens](app/src/main/kotlin/io/xflow/ui/MotionTokens.kt) 的档位
  （`spatial*` / `fade*`），不写裸 `tween(` / `spring(` / `animateItem()`；
  规范见 [docs/spec/motion.md](docs/spec/motion.md)，`MotionTokensTest` 会拦截硬编码。
- ROADMAP 只追加；做完勾掉，不做就写原因。架构级决策写成/更新 ADR，不在 ROADMAP
  或代码注释里复述理由。
- "明确不做"清单（README 末尾 + ROADMAP）不要绕过：不引入后端、数据库、Gist、
  Accessibility Service、实时推送。
- 正文归档（全文/截图）不进 GitHub 仓库（ADR D9），当前也没有任何归档实现。

## 改动后的验证

- Android 端改动 → `./gradlew :app:testDebugUnitTest` 必须过。
- 扩展端改动 → `npm run test:ext` 必须过。
- 动了 URL 归一化（原则上不该发生，见红线 1）→ `python3 tools/gen_spec.py` 重新生成
  夹具，并确认两端测试都过。
- 动了同步逻辑 → 参考 ADR D5/D6 的请求序列与冲突语义，确认 LWW + device 决胜、
  422 重试路径没有被破坏。

## 已知坑

- 中文站点编码：`Content-Type charset` → 前 4KB 内 `<meta charset>` → UTF-8；
  `gb2312`/`gbk` 一律按 GB18030 解码。不要"简化"成只认 UTF-8。
- 元数据抓取只读响应前 512KB；`og:image` 相对链接必须按重定向后的最终 URL 解析。
- 测试里的注释不是文档：本项目的单测有逐行读夹具的（见红线 1），改测试断言前先
  确认不是在改"契约"本身。
