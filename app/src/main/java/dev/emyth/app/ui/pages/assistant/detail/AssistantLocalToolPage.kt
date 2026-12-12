/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.pages.assistant.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import dev.emyth.app.R
import dev.emyth.app.data.ai.tools.LocalToolOption
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.model.Assistant
import dev.emyth.app.ui.components.ai.ModelSelector
import dev.emyth.app.ui.components.nav.BackButton
import dev.emyth.app.ui.components.ui.CardGroup
import dev.emyth.app.ui.theme.CustomColors
import me.rerere.ai.provider.ModelType
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.dokar.sonner.ToastType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import dev.emyth.app.data.files.FileUtils
import dev.emyth.app.data.reference.ReferenceImageStore
import dev.emyth.app.ui.context.LocalToaster
import dev.emyth.app.utils.ImageUtils
import java.io.File
import org.koin.androidx.compose.koinViewModel
import org.koin.java.KoinJavaComponent.getKoin
import org.koin.core.parameter.parametersOf

@Composable
fun AssistantLocalToolPage(id: String) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_local_tools))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        AssistantLocalToolContent(
            modifier = Modifier.padding(innerPadding),
            assistant = assistant,
            onUpdate = { vm.update(it) }
        )
    }
}

@Composable
private fun AssistantLocalToolContent(
    modifier: Modifier = Modifier,
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit
) {
    val settingsStore = getKoin().get<SettingsStore>()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showReferenceSheet by remember { mutableStateOf(false) }
    fun toggleLocalTool(option: LocalToolOption, enabled: Boolean) {
        val newLocalTools = if (enabled) {
            assistant.localTools + option
        } else {
            assistant.localTools - option
        }
        onUpdate(assistant.copy(localTools = newLocalTools))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CardGroup {
            item(
                headlineContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_desc))
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.JavascriptEngine),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.JavascriptEngine, it) }
                    )
                }
            )
            item(
                headlineContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_time_info_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_time_info_desc))
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.TimeInfo),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.TimeInfo, it) }
                    )
                }
            )
            item(
                headlineContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_clipboard_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_clipboard_desc))
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Clipboard),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.Clipboard, it) }
                    )
                }
            )
            item(
                headlineContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_tts_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_tts_desc))
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Tts),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.Tts, it) }
                    )
                }
            )
            item(
                headlineContent = { Text("主动语音通话") },
                supportingContent = { Text("允许 AI 在合适时机主动发起语音通话, 弹出来电界面邀请你接听。开启后 AI 可能会在觉得语音更合适时打来电话") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.RequestVoiceCall),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.RequestVoiceCall, it) }
                    )
                }
            )
            item(
                headlineContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_ask_user_title))
                },
                supportingContent = {
                    Text(stringResource(R.string.assistant_page_local_tools_ask_user_desc))
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.AskUser),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.AskUser, it) }
                    )
                }
            )
            item(
                headlineContent = { Text("日历读写") },
                supportingContent = { Text("允许AI读取、创建和删除日历事件，需要日历权限") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Calendar),
                        onCheckedChange = { toggleLocalTool(LocalToolOption.Calendar, it) }
                    )
                }
            )
            item(
                headlineContent = { Text("允许跳过回复") },
                supportingContent = { Text("允许AI在认为无需回复时跳过，回复 [SKIP] 的消息将被隐藏") },
                trailingContent = {
                    Switch(
                        checked = assistant.allowSkipReply,
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.AllowSkipReply
                            } else {
                                assistant.localTools - LocalToolOption.AllowSkipReply
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools, allowSkipReply = it))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("工作流") },
                supportingContent = { Text("开启后 AI 可创建事件驱动的自动化工作流（触发器+条件->动作）") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Workflows),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.Workflows
                            } else {
                                assistant.localTools - LocalToolOption.Workflows
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("屏幕自动化") },
                supportingContent = { Text("点击/滑动/输入/读取界面元素/截图。需在系统设置->无障碍中启用Emyth") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.ScreenAutomation),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.ScreenAutomation
                            } else {
                                assistant.localTools - LocalToolOption.ScreenAutomation
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("SSH 远程连接") },
                supportingContent = { Text("远程执行命令、SFTP 上传下载、保存主机凭据") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Ssh),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.Ssh
                            } else {
                                assistant.localTools - LocalToolOption.Ssh
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("全局配置") },
                supportingContent = { Text("让 AI 帮你配置 MCP、设置开关等，无需手动操作") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.Configure),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.Configure
                            } else {
                                assistant.localTools - LocalToolOption.Configure
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("撤回消息") },
                supportingContent = { Text("让 AI 撤回自己最近的回复") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.MessageRecall),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.MessageRecall
                            } else {
                                assistant.localTools - LocalToolOption.MessageRecall
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("引用消息") },
                supportingContent = { Text("让 AI 引用本对话最近一条消息的正文") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.MessageQuote),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.MessageQuote
                            } else {
                                assistant.localTools - LocalToolOption.MessageQuote
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("DeepSeek 搜索") },
                supportingContent = { Text("让 AI 用 DeepSeek 自研搜索引擎联网搜索（需在设置里配置 baseUrl 为 api.deepseek.com 的供应商）") },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.DeepSeekSearch),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.DeepSeekSearch
                            } else {
                                assistant.localTools - LocalToolOption.DeepSeekSearch
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
            item(
                headlineContent = { Text("生图") },
                supportingContent = {
                    Column {
                        Text("让 AI 直接调用生图模型生成图片")
                        Spacer(Modifier.height(8.dp))
                        ModelSelector(
                            modelId = settings.imageGenerationModelId,
                            providers = settings.providers,
                            type = ModelType.IMAGE,
                            onSelect = { model ->
                                scope.launch {
                                    settingsStore.update { oldSettings ->
                                        oldSettings.copy(imageGenerationModelId = model.id)
                                    }
                                }
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { showReferenceSheet = true }) {
                            Text("管理参考图")
                        }
                    }
                },
                trailingContent = {
                    Switch(
                        checked = assistant.localTools.contains(LocalToolOption.GenerateImage),
                        onCheckedChange = {
                            val newLocalTools = if (it) {
                                assistant.localTools + LocalToolOption.GenerateImage
                            } else {
                                assistant.localTools - LocalToolOption.GenerateImage
                            }
                            onUpdate(assistant.copy(localTools = newLocalTools))
                        }
                    )
                }
            )
        }
        if (showReferenceSheet) {
            ReferenceSlotSheet(onDismiss = { showReferenceSheet = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReferenceSlotSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    var slots by remember { mutableStateOf(ReferenceImageStore.listSlots(context)) }
    var slotName by remember { mutableStateOf("") }
    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val paths = uris.mapNotNull { uri ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bitmap = ImageUtils.loadOptimizedBitmap(context, uri, maxSize = 2048) ?: return@runCatching null
                            val pngBytes = FileUtils.compressBitmapToPng(bitmap)
                            bitmap.recycle()
                            val file = File(context.cacheDir, "ref_upload_${System.currentTimeMillis()}.png")
                            file.writeBytes(pngBytes)
                            file.absolutePath
                        }.getOrNull()
                    }
                }
                if (paths.isNotEmpty()) {
                    if (ReferenceImageStore.saveToSlot(context, slotName, paths)) {
                        slots = ReferenceImageStore.listSlots(context)
                        toaster.show(message = "已保存到槽位 $slotName", type = ToastType.Success)
                    } else {
                        toaster.show(message = "保存失败", type = ToastType.Error)
                    }
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("生图参考图", style = MaterialTheme.typography.titleMedium)
            Text("上传三视图到槽位，AI 用 edit_image 生图时会带参考图锁定形象", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = slotName,
                    onValueChange = { slotName = it },
                    placeholder = { Text("槽位名，如：三视图") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { imagePickerLauncher.launch("image/*") }, enabled = slotName.isNotBlank()) {
                    Text("选图")
                }
            }

            if (slots.isEmpty()) {
                Text("还没有槽位，输入槽位名点选图上传", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                slots.forEach { slot ->
                    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${slot.name}（${slot.images.size} 张）", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { ReferenceImageStore.deleteSlot(context, slot.name); slots = ReferenceImageStore.listSlots(context) }) {
                                Icon(HugeIcons.Delete01, "删除", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
