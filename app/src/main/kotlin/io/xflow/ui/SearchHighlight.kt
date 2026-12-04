package io.xflow.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * 把搜索命中的子串标出来。
 *
 * 只高亮纯文本部分（`SearchQuery.parse(...).text`）；操作符（`#tag`、`site:`）不参与，
 * 否则高亮会落在被剥离的语法上。
 */
@Composable
internal fun highlighted(text: String, query: String?): AnnotatedString {
    val q = query?.trim().orEmpty()
    if (q.isEmpty() || text.isEmpty()) return AnnotatedString(text)
    val colors = MaterialTheme.colorScheme
    val style = SpanStyle(
        background = colors.primaryContainer,
        color = colors.onPrimaryContainer,
        fontWeight = FontWeight.SemiBold,
    )
    return buildAnnotatedString {
        var start = 0
        while (start < text.length) {
            val index = text.indexOf(q, startIndex = start, ignoreCase = true)
            if (index < 0) {
                append(text.substring(start))
                break
            }
            if (index > start) append(text.substring(start, index))
            withStyle(style) {
                append(text.substring(index, index + q.length))
            }
            start = index + q.length
        }
    }
}
