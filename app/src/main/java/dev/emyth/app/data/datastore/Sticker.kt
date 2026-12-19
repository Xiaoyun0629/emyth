/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.datastore

import kotlinx.serialization.Serializable

/**
 * 一个表情包：图片 URL + 它的含义。
 * 含义写给机看的，让 AI 知道这个表情包表达什么、什么时候发合适。
 */
@Serializable
data class Sticker(
    val url: String,
    val meaning: String,
    val name: String = "",
)
