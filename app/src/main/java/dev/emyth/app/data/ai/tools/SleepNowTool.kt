/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.tools

import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.dream.DreamScheduler
import dev.emyth.app.data.dream.SleepState
import org.koin.java.KoinJavaComponent.getKoin

/**
 * 立马入睡：AI 主动进入梦乡。
 * 睡着后除非被用户吵醒（紧急关键词或小概率），否则不回复；30 分钟后开始做梦。
 */
fun createSleepNowTool(context: Context): Tool = Tool(
    name = "sleep_now",
    description = "立刻入睡（进入梦乡）。调用后 AI 直接睡着，睡着期间除非被用户吵醒（紧急关键词或小概率）否则不回复。适合 AI 自己觉得困了、想睡，或者夜深了主动去睡。",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject { },
            required = emptyList()
        )
    },
    execute = {
        try {
            val store = getKoin().get<SettingsStore>()
            val settings = store.settingsFlow.first()
            if (!settings.dreamSetting.enabled) {
                return@Tool listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", false)
                        put("error", "梦乡机制未开启，无法入睡")
                    }.toString()
                ))
            }
            if (settings.sleepState.asleep) {
                return@Tool listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", false)
                        put("error", "已经在睡了")
                    }.toString()
                ))
            }
            val now = System.currentTimeMillis()
            store.update { it.copy(sleepState = SleepState(asleep = true, sleptAt = now)) }
            DreamScheduler.scheduleDream(context, 30 * 60_000L)
            // 到起床时间自然醒
            DreamScheduler.scheduleWakeUp(context, settings.dreamSetting.wakeHour, settings.dreamSetting.wakeMinute)
            listOf(UIMessagePart.Text(
                buildJsonObject {
                    put("success", true)
                    put("result", "已入睡")
                }.toString()
            ))
        } catch (e: Exception) {
            listOf(UIMessagePart.Text(
                buildJsonObject {
                    put("success", false)
                    put("error", e.message ?: "Unknown error")
                }.toString()
            ))
        }
    }
)
