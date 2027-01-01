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
 * 梦乡调度：用 AlarmManager 定时触发入睡检查 / 做梦 / 起床。
 */
object DreamScheduler {
    const val ACTION_CHECK_SLEEP = "dev.emyth.app.dream.CHECK_SLEEP"
    const val ACTION_DREAM = "dev.emyth.app.dream.DREAM"
    const val ACTION_WAKE_UP = "dev.emyth.app.dream.WAKE_UP"

    // requestCode 规划（互不冲突）：
    // 1001 = 临时复查（一次性，延迟 5/30 分钟再查）
    // 1002 = 做梦
    // 1003 = 起床
    // 1004 = 每日入睡检查（重复闹钟，每天固定时间）
    const val REQUEST_CHECK = 1001
    const val REQUEST_DREAM = 1002
    const val REQUEST_WAKE_UP = 1003
    const val REQUEST_DAILY_SLEEP = 1004

    /** 调度每日入睡检查：每天固定时间触发（重复闹钟，设备重启后由 BOOT_COMPLETED 重挂）。 */
    fun scheduleSleepCheck(context: Context, sleepHour: Int, sleepMinute: Int) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, sleepHour)
        cal.set(Calendar.MINUTE, sleepMinute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        var target = cal.timeInMillis
        if (target <= System.currentTimeMillis()) {
            // 今天的入睡时间已过，从明天开始
            target += 24 * 60 * 60_000L
        }
        scheduleRepeating(context, ACTION_CHECK_SLEEP, target, REQUEST_DAILY_SLEEP)
    }

    /** 延迟 delayMillis 后再次触发入睡检查（一次性）。 */
    fun scheduleCheck(context: Context, delayMillis: Long) {
        scheduleOnce(context, ACTION_CHECK_SLEEP, System.currentTimeMillis() + delayMillis, REQUEST_CHECK)
    }

    /** 调度做梦：delayMillis 毫秒后触发（一次性）。 */
    fun scheduleDream(context: Context, delayMillis: Long) {
        scheduleOnce(context, ACTION_DREAM, System.currentTimeMillis() + delayMillis, REQUEST_DREAM)
    }

    /** 调度起床：在下一个起床时间点自然醒（一次性）。 */
    fun scheduleWakeUp(context: Context, wakeHour: Int, wakeMinute: Int) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, wakeHour)
        cal.set(Calendar.MINUTE, wakeMinute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        var target = cal.timeInMillis
        if (target <= System.currentTimeMillis()) {
            target += 24 * 60 * 60_000L
        }
        scheduleOnce(context, ACTION_WAKE_UP, target, REQUEST_WAKE_UP)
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

    /** 一次性（尽量精确）闹钟 */
    private fun scheduleOnce(context: Context, action: String, triggerAt: Long, requestCode: Int) {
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

    /** 每日重复闹钟（不精确，但对入睡检查足够） */
    private fun scheduleRepeating(context: Context, action: String, triggerAt: Long, requestCode: Int) {
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, DreamReceiver::class.java).apply {
                this.action = action
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val interval = 24 * 60 * 60_000L
            alarmManager.setInexactRepeating(AlarmManager.RTC_WAKEUP, triggerAt, interval, pendingIntent)
        }
    }
}
