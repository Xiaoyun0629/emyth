/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.repository.ConversationRepository
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.koin.java.KoinJavaComponent.getKoin

private const val TAG = "DreamReceiver"

class DreamReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.d(TAG, "onReceive action=${intent.action}")
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    DreamScheduler.ACTION_CHECK_SLEEP -> checkSleep(context)
                    DreamScheduler.ACTION_DREAM -> doDream(context)
                }
            } catch (e: Exception) {
                Log.w(TAG, "dream task failed", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun getLastMessageTimeMs(): Long {
        return try {
            val store = getKoin().get<SettingsStore>()
            val settings = store.settingsFlow.first()
            val conversationRepository = getKoin().get<ConversationRepository>()
            val recent = conversationRepository.getRecentConversations(settings.assistantId, limit = 1)
            if (recent.isEmpty()) {
                0L
            } else {
                val full = conversationRepository.getConversationById(recent.first().id)
                full?.messageNodes?.lastOrNull()?.messages?.lastOrNull()?.createdAt
                    ?.toInstant(TimeZone.currentSystemDefault())?.toEpochMilliseconds() ?: 0L
            }
        } catch (e: Exception) {
            Log.w(TAG, "getLastMessageTimeMs failed", e)
            0L
        }
    }

    private suspend fun checkSleep(context: Context) {
        val store = getKoin().get<SettingsStore>()
        val settings = store.settingsFlow.first()
        val dreamSetting = settings.dreamSetting
        if (!dreamSetting.enabled) return
        if (settings.sleepState.asleep) return // 已经睡着了

        // 检查是否已经 idle（多久没消息）
        val lastMsg = getLastMessageTimeMs()
        val idleMs = if (lastMsg > 0) System.currentTimeMillis() - lastMsg else Long.MAX_VALUE
        val idleThreshold = dreamSetting.idleMinutes * 60_000L
        if (idleMs < idleThreshold) {
            // 还没 idle，过 5 分钟再检查
            DreamScheduler.scheduleCheck(context, 5 * 60_000L)
            return
        }

        // 问机自己是否入睡
        val shouldSleep = DreamEngine(context).askSleep()
        if (shouldSleep) {
            val now = System.currentTimeMillis()
            store.update { it.copy(sleepState = SleepState(asleep = true, sleptAt = now)) }
            Log.i(TAG, "进入梦乡")
            // 30 分钟后做第一个梦
            DreamScheduler.scheduleDream(context, 30 * 60_000L)
        } else {
            Log.i(TAG, "机选择不睡")
            // 不睡的话，过 30 分钟再问一次
            DreamScheduler.scheduleCheck(context, 30 * 60_000L)
        }
    }

    private suspend fun doDream(context: Context) {
        val store = getKoin().get<SettingsStore>()
        val settings = store.settingsFlow.first()
        val dreamSetting = settings.dreamSetting
        if (!dreamSetting.enabled) return
        val sleepState = settings.sleepState
        if (!sleepState.asleep) return // 已经被吵醒了，不做梦

        val sleepMinutes = ((System.currentTimeMillis() - sleepState.sleptAt) / 60_000L).toInt()
        // 睡满 8 小时自然醒
        if (sleepMinutes >= 8 * 60) {
            store.update { it.copy(sleepState = SleepState()) }
            Log.i(TAG, "睡够了，自然醒")
            return
        }
        if (sleepMinutes < 30) {
            // 还没睡满 30 分钟
            DreamScheduler.scheduleDream(context, (30 - sleepMinutes) * 60_000L)
            return
        }

        // 做梦
        val dream = DreamEngine(context).generateDream(sleepMinutes)
        if (dream != null) {
            DreamLogStore.addDream(context, dream)
            Log.i(TAG, "做了一个梦（睡了 ${sleepMinutes} 分钟）")
            if (dream.nightmare) {
                // 噩梦 / 重梦：惊醒，不再继续睡
                store.update { it.copy(sleepState = SleepState()) }
                Log.i(TAG, "噩梦惊醒")
                return
            }
        }

        // 继续：每小时再做一个梦
        DreamScheduler.scheduleDream(context, 60 * 60_000L)
    }
}
