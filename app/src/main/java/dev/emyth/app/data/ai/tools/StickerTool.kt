/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.tools

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import dev.emyth.app.data.datastore.SettingsStore
import org.koin.java.KoinJavaComponent.getKoin

/**
 * 发表情包：AI 从表情包库里挑一个发出去。
 * 传 -1 会列出所有表情包（含含义），选好序号后再发。
 */
fun createSendStickerTool(): Tool = Tool(
    name = "send_sticker",
    description = "发送一个表情包。参数 sticker_index 是表情包序号（从 0 开始）。不知道有哪些表情包时，先传 -1 列出所有表情包和它们的含义，再选合适的序号发送。",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                putJsonObject("sticker_index") {
                    put("type", "integer")
                    put("description", "表情包序号（从 0 开始），传 -1 列出所有表情包")
                }
            },
            required = listOf("sticker_index")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val index = params["sticker_index"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: -1
        try {
            val store = getKoin().get<SettingsStore>()
            val stickers = store.settingsFlow.first().stickers
            if (stickers.isEmpty()) {
                return@Tool listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", false)
                        put("error", "还没有添加表情包")
                    }.toString()
                ))
            }
            if (index < 0 || index >= stickers.size) {
                val listText = stickers.mapIndexed { i, s ->
                    "$i: ${s.meaning.ifBlank { s.name.ifBlank { "未命名" } }}"
                }.joinToString("\n")
                return@Tool listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("stickers", listText)
                        put("hint", "选好序号后，用 send_sticker(sticker_index=序号) 发送")
                    }.toString()
                ))
            }
            val sticker = stickers[index]
            listOf(UIMessagePart.Image(url = sticker.url))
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
