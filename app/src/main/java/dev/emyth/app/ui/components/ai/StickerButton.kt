/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.components.ai

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Image02
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.datastore.Sticker
import org.koin.compose.koinInject

/**
 * 输入框旁的表情包按钮：点开弹出圆形表情包网格，点一个就发；底部可添加。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StickerButton(
    stickers: List<Sticker>,
    onSend: (String) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    val settingsStore: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Surface(
        onClick = { showSheet = true },
        modifier = Modifier.size(30.dp),
        shape = CircleShape,
        color = Color.Transparent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = HugeIcons.Image02,
                contentDescription = "表情包",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                Text("表情包", style = MaterialTheme.typography.titleMedium)
                Text(
                    "点按发送，长按删除",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                if (stickers.isEmpty()) {
                    Text(
                        "还没有表情包，点下面添加",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        stickers.forEach { sticker ->
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(sticker.url)
                                    .allowHardware(false)
                                    .build(),
                                contentDescription = sticker.meaning,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = {
                                            showSheet = false
                                            onSend(sticker.url)
                                        },
                                        onLongClick = {
                                            scope.launch {
                                                settingsStore.update { st ->
                                                    st.copy(stickers = st.stickers.filter { it.url != sticker.url })
                                                }
                                            }
                                        },
                                    ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { showAddDialog = true }) {
                    Text("＋ 添加表情包")
                }
            }
        }
    }

    if (showAddDialog) {
        StickerAddDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { url, meaning, name ->
                scope.launch {
                    settingsStore.update { st ->
                        if (st.stickers.any { it.url == url }) {
                            st // 已存在，去重
                        } else {
                            st.copy(stickers = st.stickers + Sticker(url = url, meaning = meaning, name = name))
                        }
                    }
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
