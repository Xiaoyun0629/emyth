/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.components.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.launch
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.datastore.Sticker
import org.koin.compose.koinInject

/**
 * 输入框旁的表情包按钮：点开弹出表情包列表，点一个就发；底部可添加。
 */
@Composable
fun StickerButton(
    stickers: List<Sticker>,
    onSend: (String) -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    val settingsStore: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Surface(
        onClick = { showMenu = true },
        modifier = Modifier.size(30.dp),
        shape = CircleShape,
        color = Color.Transparent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("😊", fontSize = 15.sp)
        }
    }

    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
        stickers.forEach { sticker ->
            DropdownMenuItem(
                text = {
                    Text(
                        sticker.meaning.ifBlank { sticker.name.ifBlank { "表情包" } },
                        maxLines = 1,
                    )
                },
                leadingIcon = {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(sticker.url)
                            .allowHardware(false)
                            .build(),
                        contentDescription = null,
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)),
                    )
                },
                onClick = {
                    showMenu = false
                    onSend(sticker.url)
                }
            )
        }
        if (stickers.isEmpty()) {
            DropdownMenuItem(
                text = { Text("还没有表情包，点下面添加") },
                onClick = {
                    showMenu = false
                    showAddDialog = true
                }
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("＋ 添加表情包") },
            onClick = {
                showMenu = false
                showAddDialog = true
            }
        )
    }

    if (showAddDialog) {
        StickerAddDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { url, meaning, name ->
                scope.launch {
                    settingsStore.update { it.copy(stickers = it.stickers + Sticker(url = url, meaning = meaning, name = name)) }
                }
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun StickerAddDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, meaning: String, name: String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var meaning by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加表情包") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("图片 URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名字（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    label = { Text("含义（写给机看的）") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(url.trim(), meaning.trim(), name.trim()) },
                enabled = url.isNotBlank(),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
