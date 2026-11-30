/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 *
 * 本文件（消息撤回）移植自 Orbis (https://github.com/AZHi-xinxin/Orbis)，
 * 原作者 AZHi-xinxin，同样以 AGPL-3.0 许可分发。
 */

package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole

const val HUMAN_RECALL_NOTICE = "该条消息已撤回"
const val AI_RECALL_NOTICE = "此条消息已被对方撤回"
const val AI_RECALL_CONTEXT_NOTE = "本消息已被你撤回，现在人类无法看到此条消息内容。"

fun UIMessage.recallNotice(): String = if (role == MessageRole.ASSISTANT) AI_RECALL_NOTICE else HUMAN_RECALL_NOTICE

/** 仅用于展示；撤回的消息在展示时替换成提示文本，AI 本地仍保留原文。 */
fun UIMessage.recallPresentation(): UIMessage = if (orbisRecalled) copy(
    parts = listOf(UIMessagePart.Text(recallNotice())),
    annotations = emptyList(),
    translation = null,
    orbisQuote = null,
    usage = null,
) else this

/** 发送给模型前的投影，绝不覆盖原始历史。 */
fun UIMessage.recallModelInput(): UIMessage = when {
    orbisRecalled && role == MessageRole.USER -> copy(
        parts = listOf(UIMessagePart.Text(HUMAN_RECALL_NOTICE)),
        annotations = emptyList(),
        translation = null,
        orbisQuote = null,
        usage = null,
    )
    orbisRecalled && role == MessageRole.ASSISTANT -> copy(
        parts = parts + UIMessagePart.Text(AI_RECALL_CONTEXT_NOTE),
    )
    else -> this
}

fun List<UIMessage>.recallModelInputs(): List<UIMessage> = map { it.recallModelInput() }
