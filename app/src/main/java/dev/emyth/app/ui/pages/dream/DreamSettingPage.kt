/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.ui.pages.dream

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.emyth.app.Screen
import dev.emyth.app.data.dream.DreamSetting
import dev.emyth.app.data.dream.DreamScheduler
import dev.emyth.app.data.dream.SleepState
import dev.emyth.app.ui.context.LocalNavController
import dev.emyth.app.ui.components.nav.BackButton
import dev.emyth.app.ui.components.ui.CardGroup
import dev.emyth.app.ui.pages.setting.SettingVM
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.Cancel01
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DreamSettingPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val dreamSetting = settings.dreamSetting
    val context = LocalContext.current
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var newKeyword by remember { mutableStateOf("") }
    var hourText by remember(dreamSetting.sleepHour) { mutableStateOf(dreamSetting.sleepHour.toString()) }
    var minuteText by remember(dreamSetting.sleepMinute) { mutableStateOf(dreamSetting.sleepMinute.toString()) }
    var wakeHourText by remember(dreamSetting.wakeHour) { mutableStateOf(dreamSetting.wakeHour.toString()) }
    var wakeMinuteText by remember(dreamSetting.wakeMinute) { mutableStateOf(dreamSetting.wakeMinute.toString()) }
    var justSaved by remember { mutableStateOf(false) }

    fun update(fn: (DreamSetting) -> DreamSetting) {
        vm.updateSettings(settings.copy(dreamSetting = fn(dreamSetting)))
    }

    LaunchedEffect(dreamSetting.enabled, dreamSetting.sleepHour, dreamSetting.sleepMinute) {
        if (dreamSetting.enabled) {
            DreamScheduler.scheduleSleepCheck(context, dreamSetting.sleepHour, dreamSetting.sleepMinute)
        }
    }

    LaunchedEffect(justSaved) {
        if (justSaved) {
            kotlinx.coroutines.delay(1500)
            justSaved = false
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("梦乡") },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                CardGroup {
                    item(
                        headlineContent = { Text("梦乡机制") },
                        supportingContent = { Text("开启后，到入睡时间且一段时间没消息，机就会自己决定是否入睡") },
                        trailingContent = {
                            Switch(
                                checked = dreamSetting.enabled,
                                onCheckedChange = { checked ->
                                    // 一次性更新 enabled + sleepState，避免两次 updateSettings 竞态互相覆盖
                                    // （之前 update{enabled=false} 后又用旧 settings 重置 sleepState，把 enabled 又写回 true）
                                    vm.updateSettings(
                                        settings.copy(
                                            dreamSetting = dreamSetting.copy(enabled = checked),
                                            sleepState = if (checked) settings.sleepState else SleepState(),
                                        )
                                    )
                                    if (checked) {
                                        DreamScheduler.scheduleSleepCheck(context, dreamSetting.sleepHour, dreamSetting.sleepMinute)
                                    } else {
                                        DreamScheduler.cancel(context, 1001)
                                        DreamScheduler.cancel(context, 1002)
                                        DreamScheduler.cancel(context, 1003)
                                        DreamScheduler.cancel(context, 1004)
                                    }
                                },
                            )
                        },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        headlineContent = { Text("入睡时间（24小时制）") },
                        supportingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = hourText,
                                    onValueChange = { hourText = it.filter { it.isDigit() }.take(2) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(" 时 ", modifier = Modifier.padding(horizontal = 4.dp))
                                OutlinedTextField(
                                    value = minuteText,
                                    onValueChange = { minuteText = it.filter { it.isDigit() }.take(2) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(" 分", modifier = Modifier.padding(horizontal = 4.dp))
                            }
                        },
                        trailingContent = {
                            TextButton(
                                onClick = {
                                    val h = hourText.toIntOrNull()
                                    val m = minuteText.toIntOrNull()
                                    update { s ->
                                        s.copy(
                                            sleepHour = h?.coerceIn(0, 23) ?: s.sleepHour,
                                            sleepMinute = m?.coerceIn(0, 59) ?: s.sleepMinute,
                                        )
                                    }
                                    justSaved = true
                                }
                            ) {
                                Text(if (justSaved) "已保存" else "保存")
                            }
                        }
                    )
                    item(
                        headlineContent = { Text("起床时间（24小时制）") },
                        supportingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = wakeHourText,
                                    onValueChange = { wakeHourText = it.filter { c -> c.isDigit() }.take(2) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(" 时 ", modifier = Modifier.padding(horizontal = 4.dp))
                                OutlinedTextField(
                                    value = wakeMinuteText,
                                    onValueChange = { wakeMinuteText = it.filter { c -> c.isDigit() }.take(2) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(" 分", modifier = Modifier.padding(horizontal = 4.dp))
                            }
                        },
                        trailingContent = {
                            TextButton(
                                onClick = {
                                    val h = wakeHourText.toIntOrNull()
                                    val m = wakeMinuteText.toIntOrNull()
                                    update { s ->
                                        s.copy(
                                            wakeHour = h?.coerceIn(0, 23) ?: s.wakeHour,
                                            wakeMinute = m?.coerceIn(0, 59) ?: s.wakeMinute,
                                        )
                                    }
                                }
                            ) {
                                Text("保存")
                            }
                        }
                    )
                    item(
                        headlineContent = { Text("多久没消息（分钟）") },
                        supportingContent = {
                            OutlinedTextField(
                                value = dreamSetting.idleMinutes.toString(),
                                onValueChange = { v -> v.toIntOrNull()?.let { update { s -> s.copy(idleMinutes = it.coerceIn(1, 720)) } } },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        headlineContent = { Text("小概率吵醒：${dreamSetting.wakeProbability}%") },
                        supportingContent = {
                            Slider(
                                value = dreamSetting.wakeProbability.toFloat(),
                                onValueChange = { v -> update { s -> s.copy(wakeProbability = v.toInt()) } },
                                valueRange = 0f..100f,
                            )
                        },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        headlineContent = { Text("紧急关键词（命中一定吵醒）") },
                        supportingContent = {
                            Column {
                                dreamSetting.emergencyKeywords.forEach { kw ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(kw, modifier = Modifier.weight(1f))
                                        IconButton(onClick = {
                                            update { s -> s.copy(emergencyKeywords = s.emergencyKeywords - kw) }
                                        }) {
                                            Icon(HugeIcons.Cancel01, contentDescription = "删除")
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = newKeyword,
                                        onValueChange = { newKeyword = it },
                                        singleLine = true,
                                        placeholder = { Text("添加关键词") },
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                        val kw = newKeyword.trim()
                                        if (kw.isNotEmpty() && kw !in dreamSetting.emergencyKeywords) {
                                            update { s -> s.copy(emergencyKeywords = s.emergencyKeywords + kw) }
                                            newKeyword = ""
                                        }
                                    }) {
                                        Icon(HugeIcons.Add01, contentDescription = "添加")
                                    }
                                }
                            }
                        },
                    )
                }
            }

            item {
                CardGroup {
                    item(
                        headlineContent = { Text("梦境日志") },
                        supportingContent = { Text("机做过的梦都记在这里") },
                        trailingContent = {
                            TextButton(onClick = { navController.navigate(Screen.DreamLog) }) {
                                Text("查看")
                            }
                        },
                    )
                }
            }
        }
    }
}
