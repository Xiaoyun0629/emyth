/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 梦境日志存储：像崩溃日志一样直接存 Emyth 本地文件（filesDir/dreams.json）。
 */
object DreamLogStore {
    private const val FILE_NAME = "dreams.json"
    private const val MAX_DREAMS = 200

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun getDreams(context: Context): List<Dream> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<Dream>>(file.readText())
        }.getOrElse { emptyList() }
    }

    fun addDream(context: Context, dream: Dream) {
        val file = File(context.filesDir, FILE_NAME)
        val dreams = (listOf(dream) + getDreams(context)).take(MAX_DREAMS)
        runCatching { file.writeText(json.encodeToString(dreams)) }
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
