/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.components.richtext

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.emyth.app.ui.components.webview.WebView
import dev.emyth.app.ui.components.webview.rememberWebViewState

/**
 * HTML 预览卡片：把机发的 HTML 代码渲染成可交互的小网页，卡片大小可调。
 */
@Composable
fun HtmlPreviewCard(html: String, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    var cardHeight by remember { mutableStateOf(360) } // dp

    Column(modifier = modifier.fillMaxWidth()) {
        // 展开/收起
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起预览" else "▶ 运行预览")
        }

        if (expanded) {
            // 大小档位
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("大小", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SizeButton("小", 240, cardHeight) { cardHeight = it }
                SizeButton("中", 360, cardHeight) { cardHeight = it }
                SizeButton("大", 520, cardHeight) { cardHeight = it }
            }

            val state = rememberWebViewState(
                data = html,
                mimeType = "text/html",
                encoding = "utf-8",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            ) {
                WebView(state = state, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun SizeButton(label: String, targetHeight: Int, current: Int, onSelect: (Int) -> Unit) {
    val selected = current == targetHeight
    TextButton(onClick = { onSelect(targetHeight) }) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
