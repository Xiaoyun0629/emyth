/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import android.content.Context
import kotlinx.coroutines.flow.first
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import dev.emyth.app.data.datastore.Settings
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.datastore.findProvider
import dev.emyth.app.data.datastore.getCurrentChatModel
import dev.emyth.app.data.repository.ConversationRepository
import dev.emyth.app.data.repository.MemoryRepository
import org.koin.java.KoinJavaComponent.getKoin
import kotlin.random.Random

/**
 * 梦乡机制核心逻辑：入睡询问、做梦、吵醒判断。
 */
class DreamEngine(private val context: Context) {

    /** 判断用户发来的消息是否会把睡着的人吵醒（纯逻辑，不调模型）。 */
    fun shouldWakeUp(message: String, setting: DreamSetting, state: SleepState): Boolean {
        if (!state.asleep) return true
        // 紧急关键词：一定吵醒
        if (setting.emergencyKeywords.any { kw -> kw.isNotBlank() && message.contains(kw, ignoreCase = true) }) {
            return true
        }
        // 普通消息：小概率吵醒
        val probability = setting.wakeProbability.coerceIn(0, 100)
        return Random.nextInt(100) < probability
    }

    /** 入睡询问：让模型自己判断是否入睡。返回 true 表示要睡。 */
    suspend fun askSleep(): Boolean {
        val settings = getKoin().get<SettingsStore>().settingsFlow.first()
        val model = settings.getCurrentChatModel() ?: return false
        val provider = model.findProvider(settings.providers) ?: return false
        val providerHandler = getKoin().get<ProviderManager>().getProviderByType(provider)
        return runCatching {
            val result = providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(UIMessage.user(ASK_SLEEP_PROMPT)),
                params = TextGenerationParams(model = model, reasoningLevel = ReasoningLevel.OFF),
            )
            val answer = result.choices.firstOrNull()?.message?.toText()?.trim().orEmpty()
            // 只认「睡」且没有「不睡」
            answer.contains("睡") && !answer.contains("不睡")
        }.getOrDefault(false)
    }

    /** 生成一段梦境（独立调模型）。sleepMinutes 决定梦的长短。 */
    suspend fun generateDream(sleepMinutes: Int): Dream? {
        val settings = getKoin().get<SettingsStore>().settingsFlow.first()
        val model = settings.getCurrentChatModel() ?: return null
        val provider = model.findProvider(settings.providers) ?: return null
        val providerHandler = getKoin().get<ProviderManager>().getProviderByType(provider)

        // 做梦素材：最近记忆（取最后 12 条）
        val memoryRepo = getKoin().get<MemoryRepository>()
        val assistantId = settings.assistantId.toString()
        val memories = runCatching {
            memoryRepo.getMemoriesOfAssistant(assistantId)
        }.getOrDefault(emptyList()).takeLast(12)
        val content = memories.joinToString("\n") { "- ${it.content.take(200)}" }
            .ifBlank { "（最近没有什么特别的记忆，梦会是一片朦胧。）" }

        val lengthHint = when {
            sleepMinutes < 60 -> "这是一段短暂的梦，用 2~3 句话描述就够了。"
            sleepMinutes < 180 -> "这是一段中等长度的梦，写一小段（100 字左右）。"
            else -> "这是一个长梦，写一段较长的梦境（200 字左右）。"
        }

        val prompt = DREAM_PROMPT
            .replace("{length_hint}", lengthHint)
            .replace("{content}", content)

        return runCatching {
            val result = providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(UIMessage.user(prompt)),
                params = TextGenerationParams(model = model, reasoningLevel = ReasoningLevel.OFF),
            )
            val raw = result.choices.firstOrNull()?.message?.toText()?.trim().orEmpty()
            if (raw.isBlank()) {
                null
            } else {
                val content = extractBetween(raw, "【梦】", "【梦痕】")?.ifBlank { raw } ?: raw
                val trail = extractBetween(raw, "【梦痕】", "【惊醒】")?.trim()?.take(20) ?: ""
                val nightmareMark = extractBetween(raw, "【惊醒】", null)?.trim() ?: ""
                val nightmare = nightmareMark.contains("是") && !nightmareMark.contains("否")
                Dream(
                    id = java.util.UUID.randomUUID().toString(),
                    content = content.trim(),
                    createdAt = System.currentTimeMillis(),
                    sleepMinutes = sleepMinutes,
                    trail = trail,
                    nightmare = nightmare,
                )
            }
        }.getOrNull()
    }

    /** 截取两个标记之间的文本；end 为 null 时取到结尾 */
    private fun extractBetween(text: String, start: String, end: String?): String? {
        val startIdx = text.indexOf(start)
        if (startIdx == -1) return null
        val from = startIdx + start.length
        val endIdx = end?.let { text.indexOf(it, from) } ?: text.length
        if (endIdx == -1) return null
        return text.substring(from, endIdx).trim()
    }
}
