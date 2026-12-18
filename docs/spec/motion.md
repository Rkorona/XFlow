# 动效规范（Motion 2.0）

> 规则本体写在 `app/src/main/kotlin/io/xflow/ui/MotionTokens.kt` 的 KDoc 里（那是唯一
> 需要跟着代码改的地方）。这里只记**组件之间必须对齐的约定**。
> 回归：`MotionTokensTest` 会扫描 UI 源码，禁止裸 `tween(` / `spring(` / `animateItem()`。

## 档位

下面 API 都在 `XFlowMotion.specs` 上。

| API | 底层 | 大致时长 | 用在哪 |
|---|---|---|---|
| `spatialFast<T>()` | `fastSpatialSpec()` | ≈250ms，收尾带轻微回弹 | 按压缩放、图标缩放、小范围位移、箭头旋转 |
| `spatial<T>()` | `defaultSpatialSpec()` | ≈380ms | 页面进退、展开收起、列表重排 |
| `fadeFast<T>()` | `fastEffectsSpec()` | ≈130ms | 退出淡出、颜色切换 |
| `fade<T>()` | `defaultEffectsSpec()` | ≈200ms | 进入淡入、交叉淡入 |
| `itemEnter()` / `itemExit()` / `itemPlacement()` | effects / spatial | — | `Modifier.animateItem()` 的三个 spec |

## 页面转场

根布局只有一个 `AnimatedContent`，按 `ScreenMotion` 分三档：

| 手势 | 进入 | 退出 |
|---|---|---|
| 顶层页签互切（首页/收藏夹/设置） | `fade + scaleIn(0.985)`，`spatial()` | `fadeFast + scaleOut(1.012)`，`spatialFast()` |
| 深入（→ 详情 / 子收藏夹） | 右侧滑入 `it/10` + `fade` | 向左退让 `-it/12` + `fadeFast` |
| 返回 | 左侧恢复 `-it/10` + `fade` | 向右退出 `it/12` + `fadeFast` |

进入永远比退出慢一档：新页面是主角，旧页面让位。

## 共享元素（列表 ↔ 详情）

- `Screens.kt` 用 `SharedTransitionLayout` 包住根 `AnimatedContent`，通过
  `LocalSharedTransitionScope` / `LocalNavAnimatedVisibilityScope` 下发，组件只写
  `Modifier.bookmarkSharedElement(itemId, BookmarkSharedElementKey.Element.Favicon|Title|Cover)`。
- 图标用 `sharedElement`；标题用 `sharedBounds` + `ResizeMode.scaleToBounds(FillWidth)`
  （字号不同，等比缩放比两个标题交叉淡入自然）。
- 网格卡片的封面块与详情页大封面也是 `sharedBounds`（元素 `Cover`）：网格侧是 16:9 图块，
  详情侧是高度固定的大封面，比例差交给 `ResizeMode.scaleToBounds(FillWidth)`；
  封面块从卡片顶部「长」进详情页顶部。列表行没有封面，从列表进详情时不参与配对，
  图标 / 标题照常动。
- 目标端必须有同一个 key 的落点：详情页顶部 Hero 大封面上的 Favicon + 标题 + 封面。
- 没有根作用域（preview）或系统动画缩放为 0 时，该 modifier 原样返回。

## 列表 ↔ 网格

Compose 的懒加载容器只能补间**位置**，补不了条目**尺寸**：直接换布局就是卡片瞬间
变大变小。所以先淡出列表主体、再换布局、再淡入（`BookmarkListScreen.switchLayoutMode` /
`CollectionScreen.switchLayoutMode`），尺寸跳变藏在 alpha=0 那一帧；`Modifier.layoutSwitchLayer()`
把 alpha 和 6% 缩放绑在一起，给一点"卡片收起来再展开"的尺寸线索。

两种布局的 item key 前缀不同（`<id>` vs `grid_<id>`），**不要**为了"更连续"强行对齐：
网格一行装两条，key 语义对不上，对齐只会得到跳帧。连点两个段时取消上一次切换。

## 触觉

长按进入多选用 `rememberLongPressHaptic()`，多选态点选用 `HapticFeedbackType.SegmentTick`。
动效只解决"看见"，长按这种没有即时视觉响应的操作必须有触觉。

## 新增动效 checklist

1. 是「空间」还是「效果」？各自挑 `spatial*` / `fade*`，不写 `tween(300)`。
2. 要跨页面？只有共享元素需要 scope，普通转场挂在根 `AnimatedContent`。
3. 在 LazyList 里？`animateItem(...)` 显式传三个 spec。
4. 跑 `./gradlew :app:testDebugUnitTest`，`MotionTokensTest` 会拦住硬编码 spec。
