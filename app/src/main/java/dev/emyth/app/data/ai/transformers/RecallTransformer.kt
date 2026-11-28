/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.transformers

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.recallModelInputs

/** 把已撤回的消息投影成模型可见的提示（AI 撤回后保留原文+提示，人类撤回后模型只看到"已撤回"）。 */
object RecallTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> = messages.recallModelInputs()
}
