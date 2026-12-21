/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.dream

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * 梦乡调度：用 AlarmManager 定时触发入睡检查 / 做梦。
 */
object DreamScheduler {
    const val ACTION_CHECK_SLEEP = "dev.emyth.app.dream.CHECK_SLEEP"
    const val ACTION_DREAM = "dev.emyth.app.dream.DREAM"
    const val ACTION_WAKE_UP = "dev.emyth.app.dream.WAKE_UP"

    /** 调度入睡检查：在入睡时间后触发（如果已过则明天）。 */
    fun scheduleSleepCheck(context: Context, sleepHour: Int, sleepMinute: Int) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, sleepHour)
        cal.set(Calendar.MINUTE, sleepMinute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        var target = cal.timeInMillis
        if (target <= System.currentTimeMillis()) {
            // 入睡时间已过（但用户还醒着）：延迟 5 分钟立即检查一次，而不是推到明天
            target = System.currentTimeMillis() + 5 * 60_000L
        }
        schedule(context, ACTION_CHECK_SLEEP, target, 1001)
    }

    /** 延迟 delayMillis 后再次触发入睡检查。 */
    fun scheduleCheck(context: Context, delayMillis: Long) {
        schedule(context, ACTION_CHECK_SLEEP, System.currentTimeMillis() + delayMillis, 1001)
    }

    /** 调度做梦：delayMillis 毫秒后触发。 */
    fun scheduleDream(context: Context, delayMillis: Long) {
        val target = System.currentTimeMillis() + delayMillis
        schedule(context, ACTION_DREAM, target, 1002)
    }

    /** 调度起床：在下一个起床时间点自然醒（今天已过则明天）。 */
    fun scheduleWakeUp(context: Context, wakeHour: Int, wakeMinute: Int) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, wakeHour)
        cal.set(Calendar.MINUTE, wakeMinute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        var target = cal.timeInMillis
        if (target <= System.currentTimeMillis()) {
            // 今天的起床时间已过，调度到明天
            target += 24 * 60 * 60_000L
        }
        schedule(context, ACTION_WAKE_UP, target, 1003)
    }

    fun cancel(context: Context, requestCode: Int) {
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, DreamReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            pendingIntent?.let { alarmManager.cancel(it) }
        }
    }

    private fun schedule(context: Context, action: String, triggerAt: Long, requestCode: Int) {
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, DreamReceiver::class.java).apply {
                this.action = action
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            }
        }
    }
}
