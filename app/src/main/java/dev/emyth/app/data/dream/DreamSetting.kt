/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import kotlinx.serialization.Serializable

/** 梦乡设置 */
@Serializable
data class DreamSetting(
    // 总开关
    val enabled: Boolean = true,
    // 入睡时间（24小时制，默认 0 点 = 午夜 12 点）
    val sleepHour: Int = 0,
    val sleepMinute: Int = 0,
    // 起床时间（24小时制，默认 8 点自然醒）
    val wakeHour: Int = 8,
    val wakeMinute: Int = 0,
    // 入睡时间之后，多久没发消息（分钟）就询问机是否入睡
    val idleMinutes: Int = 30,
    // 普通消息吵醒的概率（百分比）
    val wakeProbability: Int = 20,
    // 紧急关键词：命中一定吵醒
    val emergencyKeywords: List<String> = DEFAULT_EMERGENCY_KEYWORDS,
) {
    companion object {
        val DEFAULT_EMERGENCY_KEYWORDS = listOf(
            "救命", "出事", "难受", "想死", "紧急", "救我", "快回来", "陪我",
        )
    }
}

/** 当前睡眠状态（运行时状态） */
@Serializable
data class SleepState(
    val asleep: Boolean = false,
    // 入睡时间戳（用于算睡了多久）
    val sleptAt: Long = 0,
    // 睡着时攒下的、还没回的话
    val pendingMessages: List<String> = emptyList(),
)

/** 一条梦境记录 */
@Serializable
data class Dream(
    val id: String,
    val content: String,
    // 做梦时间戳
    val createdAt: Long,
    // 当时睡了多久（分钟）
    val sleepMinutes: Int,
    // 醒来只记得的这一缕（梦痕）
    val trail: String = "",
    // 是不是噩梦（噩梦会惊醒）
    val nightmare: Boolean = false,
)
