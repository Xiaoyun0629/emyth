/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.service

import android.content.Context

/**
 * 灵动岛的状态缓存（SharedPreferences）。
 *
 * 无障碍服务 onAccessibilityEvent 跑在无障碍线程，无法同步读 DataStore 的 Flow，
 * 所以灵动岛开关、拉回概率、最近回复摘要都缓存到 SharedPreferences，供切 App 时快速读取。
 */
object IslandPrefs {
    private const val PREFS = "island_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PROBABILITY = "probability"
    private const val KEY_LAST_REPLY = "last_reply"
    private const val KEY_COLOR = "color"

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setProbability(context: Context, probability: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_PROBABILITY, probability).apply()
    }

    fun getProbability(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_PROBABILITY, 15)

    fun setLastReply(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST_REPLY, text).apply()
    }

    fun getLastReply(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_REPLY, "").orEmpty()

    fun setColor(context: Context, color: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_COLOR, color).apply()
    }

    fun getColor(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_COLOR, 0xFF000000.toInt())
}
