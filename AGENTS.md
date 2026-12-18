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
./tools/release-box1.sh           # 1 号机 release 构建并拉回 dist/apk/app-release.apk
```

Gradle 脚本一律 **Kotlin DSL**（`build.gradle.kts`，含 `app/`）：不要写 `def` / `minifyEnabled false` /
`compileSdk 37` 这类 Groovy 写法，`*.gradle` 不许再新增。release 签名靠 Gradle 属性注入，
不落库：`./gradlew :app:assembleRelease -PRELEASE_STORE_FILE=<abs path> -PRELEASE_STORE_PASSWORD=…
-PRELEASE_KEY_ALIAS=… -PRELEASE_KEY_PASSWORD=…`（路径建议用绝对路径，相对路径按 `app/` 解析）。

## 构建与测试在哪跑

本机（开发笔记本）**不能构建 Android**：`./gradlew` 哪一步都跑不起来。Android 端一律丢
**1 号机**（`instabox-1`，模板 `android`，JDK 21 + `/opt/android-sdk`）：

```bash
# API Key 必须注入，见 ~/.pi/agent/AGENTS.md；不要把 key 打到输出里
export INSTABOX_API_KEY="$(jq -r '.accounts[0].api_key' ~/.config/instabox/accounts.json)"
instabox push instabox-1 ./ /data/home/XFlow
instabox exec instabox-1 -- 'cd /data/home/XFlow && ANDROID_HOME=/opt/android-sdk \
  ./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug'
```

- **代码同步用 `instabox push`，不要为了编个包先 commit+push 到 GitHub 再在 box 里 clone**。
  仓库很小，push 秒级；而 clone 路线要给云端 VM 塞 PAT 或私钥
  （撞红线 5），还得先把 WIP 提交上去。push 发的是 tracked 文件的**当前工作树内容**，
  未提交改动也带得过去——这正是编包要的。代价是 box 里没有 `.git`：没历史、不能 diff。
- 需要 box 里有 git 历史（派 reviewer 看 diff、在 box 里提交）时，用 **git bundle**，
  仍然不碰远程凭据：`git bundle create /tmp/xflow.bundle --all` → `instabox push` →
  在 box 里 `git clone /data/home/xflow.bundle /data/home/XFlow`。
- box 里 `compileSdk 37.1` 要 `platforms;android-37.1` + `build-tools;37.0.0`；1 号机已装好，
  box 重建后缺了就用 `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager` 补。
  首次构建要下 Gradle 9.8.2 和依赖，约 2.5 分钟；重跑只剩增量。
- 发布构建用 `./tools/release-box1.sh [--clean]`：同步代码、把本机 `~/.gradle/gradle.properties`
  里的 `RELEASE_*` 与 `~/android-sdk/release.jks` 补齐到 box、校验 `apksigner` 后拉回
  `dist/apk/app-release.apk`；首次运行后重跑无需重复上传签名材料。
- 扩展端（`npm run test:ext`）在本机跑得动（本机有 node），不必上云。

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
- 元数据抓取默认只允许公网 `http(s)` 地址：`localhost`、内网 IP 及重定向到内网的目标会被
  `PageFetcher` 拒绝（单测通过 `blockPrivateHosts = false` 放行 MockWebServer）。
- 测试里的注释不是文档：本项目的单测有逐行读夹具的（见红线 1），改测试断言前先
  确认不是在改"契约"本身。
- `instabox push` 只发 `git ls-files`：**被 gitignore 的文件也发不过去**，所以
  `local.properties` 到不了 box，只能显式传 `ANDROID_HOME=/opt/android-sdk`
  （`--all` 也救不了 ignored 文件）；真要带本地文件用 `instabox cp 本地 box:/路径`。
- `node --test <目录>` 只在较新的 Node 上成立。box 上的 Node 22 会报
  `MODULE_NOT_FOUND: … extension/test`，在 box 里跑扩展测试要写成
  `node --test extension/test/*.test.mjs`；`package.json` 的脚本不用为此改。
