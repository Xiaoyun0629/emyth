/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.components.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Idea01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.ArrowDown01
import dev.emyth.app.ui.hooks.ChatInputState

/** 输入框上方的"思考链"折叠输入区：展开后可写多行想法，发送时作为用户思考链带给 AI。 */
@Composable
internal fun HumanThoughtInput(state: ChatInputState) {
    val ink = LocalContentColor.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var thoughtFocused by remember(state) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable {
                    if (state.humanThoughtExpanded && thoughtFocused) {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                    state.humanThoughtExpanded = !state.humanThoughtExpanded
                }
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(HugeIcons.Idea01, null, Modifier.size(16.dp))
            Text("思考链", style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f))
            Text(if (state.humanThoughtContent.text.isNotBlank()) "已填写" else "选填",
                style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = ink.alpha * .7f))
            Icon(if (state.humanThoughtExpanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                null, Modifier.size(16.dp))
        }
        if (state.humanThoughtExpanded) {
            TextField(
                state = state.humanThoughtContent,
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                    .onFocusChanged { thoughtFocused = it.isFocused },
                placeholder = { Text("写下想分享的想法，可以留空") },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                textStyle = MaterialTheme.typography.bodySmall,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                colors = TextFieldDefaults.colors().copy(
                    focusedTextColor = ink,
                    unfocusedTextColor = ink,
                    cursorColor = ink,
                    focusedPlaceholderColor = ink.copy(alpha = ink.alpha * .6f),
                    unfocusedPlaceholderColor = ink.copy(alpha = ink.alpha * .6f),
                ),
            )
        }
    }
}
