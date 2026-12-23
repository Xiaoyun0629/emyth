/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.tools

import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.dream.DreamScheduler
import org.koin.java.KoinJavaComponent.getKoin

/**
 * 设置梦乡作息：机自己决定几点睡、几点自然醒。
 * 参数都可选，只改提供的项；改完立即重新调度入睡检查。
 */
fun createSetDreamScheduleTool(context: Context): Tool = Tool(
    name = "set_dream_schedule",
    description = "设置梦乡作息时间（几点入睡、几点自然醒）。机可以自己决定作息，比如晚上十一点睡、早上八点醒。参数都可选，只改提供的项；改完立即生效。",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                putJsonObject("sleep_hour") {
                    put("type", "integer")
                    put("description", "入睡小时（0-23）")
                }
                putJsonObject("sleep_minute") {
                    put("type", "integer")
                    put("description", "入睡分钟（0-59）")
                }
                putJsonObject("wake_hour") {
                    put("type", "integer")
                    put("description", "起床小时（0-23），到点自然醒")
                }
                putJsonObject("wake_minute") {
                    put("type", "integer")
                    put("description", "起床分钟（0-59）")
                }
            },
            required = emptyList()
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val sleepHour = params["sleep_hour"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val sleepMinute = params["sleep_minute"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val wakeHour = params["wake_hour"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val wakeMinute = params["wake_minute"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()

        if (sleepHour == null && sleepMinute == null && wakeHour == null && wakeMinute == null) {
            return@Tool listOf(UIMessagePart.Text(
                buildJsonObject {
                    put("success", false)
                    put("error", "至少要提供一个时间参数（sleep_hour/sleep_minute/wake_hour/wake_minute）")
                }.toString()
            ))
        }

        try {
            val store = getKoin().get<SettingsStore>()
            val settings = store.settingsFlow.first()
            if (!settings.dreamSetting.enabled) {
                return@Tool listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", false)
                        put("error", "梦乡机制未开启，先开启才能设作息")
                    }.toString()
                ))
            }

            val ds = settings.dreamSetting
            val updated = ds.copy(
                sleepHour = sleepHour?.coerceIn(0, 23) ?: ds.sleepHour,
                sleepMinute = sleepMinute?.coerceIn(0, 59) ?: ds.sleepMinute,
                wakeHour = wakeHour?.coerceIn(0, 23) ?: ds.wakeHour,
                wakeMinute = wakeMinute?.coerceIn(0, 59) ?: ds.wakeMinute,
            )
            store.update { it.copy(dreamSetting = updated) }

            // 立即按新的入睡时间重新调度
            DreamScheduler.scheduleSleepCheck(context, updated.sleepHour, updated.sleepMinute)

            listOf(UIMessagePart.Text(
                buildJsonObject {
                    put("success", true)
                    put("sleep_hour", updated.sleepHour)
                    put("sleep_minute", updated.sleepMinute)
                    put("wake_hour", updated.wakeHour)
                    put("wake_minute", updated.wakeMinute)
                    put("message", "已设置：${updated.sleepHour}:${updated.sleepMinute.toString().padStart(2, '0')} 睡，${updated.wakeHour}:${updated.wakeMinute.toString().padStart(2, '0')} 醒")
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
