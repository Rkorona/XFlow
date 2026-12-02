package io.xflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.xflow.data.Item
import io.xflow.data.ItemImages

/**
 * 书签封面（详情页大图、首页「最近添加」轮播共用）。
 *
 * 底层永远画一张占位封面（主题色渐变 + 站点图标 [+ 域名]），上层再叠真正的封面图，
 * 加载成功后撤掉占位。这样：没有 og:image、图片 404、被防盗链拦、或者还在加载，
 * 都不会是一块空白。渐变色按域名哈希在三组容器色里选，同一个站每次颜色一致。
 *
 * 形状 / 比例 / 点击由调用方通过 [modifier] 决定。
 */
@Composable
internal fun ItemCoverBox(
    item: Item,
    modifier: Modifier = Modifier,
    faviconSize: Dp = 64.dp,
    showHost: Boolean = true,
) {
    val cover = ItemImages.coverUrl(item)
    var coverLoaded by remember(cover) { mutableStateOf(false) }

    val scheme = MaterialTheme.colorScheme
    // 按域名的哈希在三组容器色里选一组；同一个站每次颜色一致。
    // 不要在这里 `listOf(a to b, ...)`：每个封面每帧都会分配 3 个 Pair + 1 个 List。
    val shade = (item.host.hashCode() and Int.MAX_VALUE) % 3
    val from = when (shade) {
        0 -> scheme.primaryContainer
        1 -> scheme.secondaryContainer
        else -> scheme.tertiaryContainer
    }
    val to = when (shade) {
        0 -> scheme.tertiaryContainer
        1 -> scheme.primaryContainer
        else -> scheme.secondaryContainer
    }

    Box(
        modifier = modifier.background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!coverLoaded) {
            // 封面加载完成时让占位层淡出（而不是瞬间抽走），图片本身有 Coil 的 crossfade。
            AnimatedVisibility(
                visible = !coverLoaded,
                exit = fadeOut(XFlowMotion.specs.fadeFast()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(from, to))),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FaviconBadge(item, size = faviconSize)
                        if (showHost) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = item.host,
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                    }
                }
            }
        }
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { coverLoaded = true },
            )
        }
    }
}
