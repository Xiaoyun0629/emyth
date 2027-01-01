/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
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
                    DreamScheduler.ACTION_WAKE_UP -> wakeUp(context)
                    Intent.ACTION_BOOT_COMPLETED -> onBoot(context)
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

        // 取消临时复查闹钟残留（每日检查由 1004 重复闹钟驱动）
        DreamScheduler.cancel(context, DreamScheduler.REQUEST_CHECK)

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
            // 到起床时间自然醒
            DreamScheduler.scheduleWakeUp(context, dreamSetting.wakeHour, dreamSetting.wakeMinute)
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
        // 兜底：睡超 18 小时（起床闹钟失效的极端情况）强制醒
        if (sleepMinutes >= 18 * 60) {
            store.update { it.copy(sleepState = SleepState()) }
            Log.i(TAG, "睡了太久，强制醒")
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
            // 梦境通知：半梦半醒的一句话
            val dreamBody = if (dream.trail.isNotBlank()) "醒来只记得：${dream.trail}" else dream.content.take(50)
            postDreamNotification(context, "我做了个梦", dreamBody)
            if (dream.nightmare) {
                // 噩梦 / 重梦：惊醒，不再继续睡
                store.update { it.copy(sleepState = SleepState()) }
                Log.i(TAG, "噩梦惊醒")
                return
            }
        } else {
            // 模型调用失败 / 无 provider / 网络问题：写一条占位梦，保证日志有记录
            val fallback = Dream(
                id = java.util.UUID.randomUUID().toString(),
                content = "梦见了一片雾，什么也没能看清。",
                createdAt = System.currentTimeMillis(),
                sleepMinutes = sleepMinutes,
                trail = "一片模糊",
                nightmare = false,
            )
            DreamLogStore.addDream(context, fallback)
            Log.w(TAG, "做梦失败（模型未返回），写入占位梦")
        }

        // 继续：每小时再做一个梦
        DreamScheduler.scheduleDream(context, 60 * 60_000L)
    }

    /** 起床时间到，自然醒 */
    private suspend fun wakeUp(context: Context) {
        val store = getKoin().get<SettingsStore>()
        val settings = store.settingsFlow.first()
        // 无论当前是否还睡着，都取消做梦闹钟并重置睡眠状态。
        // 每晚的入睡检查由 1004 每日重复闹钟保证，不依赖这里重挂。
        DreamScheduler.cancel(context, DreamScheduler.REQUEST_DREAM)
        if (settings.sleepState.asleep) {
            store.update { it.copy(sleepState = SleepState()) }
        }
        Log.i(TAG, "起床时间到，自然醒")
    }

    /** 设备重启后，重新挂每日入睡检查 */
    private suspend fun onBoot(context: Context) {
        val store = getKoin().get<SettingsStore>()
        val settings = store.settingsFlow.first()
        val dreamSetting = settings.dreamSetting
        if (dreamSetting.enabled) {
            DreamScheduler.scheduleSleepCheck(context, dreamSetting.sleepHour, dreamSetting.sleepMinute)
            Log.i(TAG, "设备重启，重挂每日入睡检查")
        }
    }

    /** 发一条梦境通知（参考心潮：半梦半醒的一句话，第一人称） */
    private fun postDreamNotification(context: Context, title: String, body: String) {
        runCatching {
            val manager = NotificationManagerCompat.from(context)
            if (!manager.areNotificationsEnabled()) return
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(DREAM_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(DREAM_CHANNEL_ID, "梦乡", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "机做过的梦"
                    }
                )
            }
            val notification = NotificationCompat.Builder(context, DREAM_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            manager.notify((System.currentTimeMillis() / 1000).toInt(), notification)
        }.onFailure { Log.w(TAG, "发梦境通知失败", it) }
    }

    companion object {
        private const val DREAM_CHANNEL_ID = "rikkahub_dream"
    }
}
