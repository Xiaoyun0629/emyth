package me.rerere.ai.ui

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.util.json

/**
 * 消息部件 metadata 的类型化读写。
 *
 * [UIMessagePart.metadata] 在存储层始终是 [JsonObject]，这里只负责在编译期给它套一层
 * 类型，方便各 provider 读写自己的私有字段。读失败（比如字段结构变了）时静默返回 null，
 * 不会拖垮消息本体。
 */
sealed interface PartMetadata

/**
 * OpenRouter 的结构化思考明细（reasoning_details）。
 * 走 OpenRouter 中转、且开启思考时，工具调用续轮必须把它原样带回，否则服务端会拒收。
 */
@Serializable
data class OpenRouterReasoningRecall(
    @SerialName("openrouter_reasoning_details")
    val reasoningDetails: JsonArray? = null,
) : PartMetadata

inline fun <reified T : PartMetadata> UIMessagePart.typedMetadata(): T? = metadata?.let {
    runCatching { json.decodeFromJsonElement<T>(it) }.getOrNull()
}

inline fun <reified T : PartMetadata> T.intoMetadata(): JsonObject =
    json.encodeToJsonElement(this).jsonObject
