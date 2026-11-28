/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.service

import android.animation.ValueAnimator
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.emyth.app.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID
import dev.emyth.app.R

/**
 * 灵动岛：屏幕顶部常驻的黑色药丸悬浮窗。
 * AI 有回复时展开显示文字，4 秒后自动收回成小药丸，点击跳回 Emyth。
 */
class IslandService : Service() {

    companion object {
        private const val TAG = "IslandService"
        private const val FOREGROUND_NOTIF_ID = 20004
        const val ACTION_SHOW = "dev.emyth.app.ISLAND_SHOW"
        const val ACTION_COLLAPSE = "dev.emyth.app.ISLAND_COLLAPSE"
        const val ACTION_STOP = "dev.emyth.app.ISLAND_STOP"
        const val EXTRA_TEXT = "text"

        private const val PILL_WIDTH_DP = 96
        private const val PILL_HEIGHT_DP = 28
        private const val EXPAND_WIDTH_DP = 268
        private const val EXPAND_HEIGHT_DP = 46
        private const val COLLAPSE_DELAY_MS = 4000L

        /** 启动常驻药丸（不展开），开关开启时调用 */
        fun start(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_COLLAPSE }
            ContextCompat.startForegroundService(context, intent)
        }

        /** 展开显示文字（服务未启动则先启动常驻药丸） */
        fun show(context: Context, text: String) {
            val intent = Intent(context, IslandService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_TEXT, text)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /** 收回成小药丸 */
        fun collapse(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_COLLAPSE }
            context.startService(intent)
        }

        /** 停止服务并移除药丸（关闭开关时调用） */
        fun stop(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private lateinit var windowManager: WindowManager
    private var pillView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var sizeAnimator: ValueAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val collapseRunnable = Runnable { collapseInternal() }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensurePill()

        when (intent?.action) {
            ACTION_COLLAPSE -> collapseInternal()
            else -> expandInternal(intent?.getStringExtra(EXTRA_TEXT).orEmpty())
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(collapseRunnable)
        removePill()
    }

    // 常驻：任务被移除不自动停止，除非显式 stop
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    private fun startForegroundCompat() {
        val notification = NotificationCompat.Builder(this, CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Emyth")
            .setContentText("灵动岛运行中")
            .setSmallIcon(R.drawable.small_icon)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                FOREGROUND_NOTIF_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notification)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun ensurePill() {
        if (pillView != null) return

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(0xFF000000.toInt())
            cornerRadius = dp(14).toFloat()
        }

        val tv = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 13f
            setBackgroundDrawable(bg)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { openEmyth() }
        }
        pillView = tv

        val params = WindowManager.LayoutParams(
            dp(PILL_WIDTH_DP),
            dp(PILL_HEIGHT_DP),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = dp(26)
        layoutParams = params
        windowManager.addView(tv, params)
    }

    private fun expandInternal(text: String) {
        val tv = pillView ?: return
        val lp = layoutParams ?: return
        animateSize(dp(PILL_WIDTH_DP), dp(PILL_HEIGHT_DP), dp(EXPAND_WIDTH_DP), dp(EXPAND_HEIGHT_DP), 420) { f ->
            lp.width = (dp(PILL_WIDTH_DP) + (dp(EXPAND_WIDTH_DP) - dp(PILL_WIDTH_DP)) * f).toInt()
            lp.height = (dp(PILL_HEIGHT_DP) + (dp(EXPAND_HEIGHT_DP) - dp(PILL_HEIGHT_DP)) * f).toInt()
            windowManager.updateViewLayout(tv, lp)
        }
        handler.postDelayed({ tv.text = text.ifBlank { "\u2026" } }, 140)
        handler.removeCallbacks(collapseRunnable)
        handler.postDelayed(collapseRunnable, COLLAPSE_DELAY_MS)
    }

    private fun collapseInternal() {
        val tv = pillView ?: return
        val lp = layoutParams ?: return
        handler.removeCallbacks(collapseRunnable)
        tv.text = ""
        animateSize(dp(EXPAND_WIDTH_DP), dp(EXPAND_HEIGHT_DP), dp(PILL_WIDTH_DP), dp(PILL_HEIGHT_DP), 360) { f ->
            lp.width = (dp(EXPAND_WIDTH_DP) - (dp(EXPAND_WIDTH_DP) - dp(PILL_WIDTH_DP)) * f).toInt()
            lp.height = (dp(EXPAND_HEIGHT_DP) - (dp(EXPAND_HEIGHT_DP) - dp(PILL_HEIGHT_DP)) * f).toInt()
            windowManager.updateViewLayout(tv, lp)
        }
    }

    private fun animateSize(
        fromW: Int,
        fromH: Int,
        toW: Int,
        toH: Int,
        duration: Long,
        onProgress: (Float) -> Unit,
    ) {
        sizeAnimator?.cancel()
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = OvershootInterpolator(0.9f)
            addUpdateListener { a -> onProgress(a.animatedValue as Float) }
        }
        sizeAnimator = anim
        anim.start()
    }

    private fun removePill() {
        sizeAnimator?.cancel()
        pillView?.let { runCatching { windowManager.removeView(it) } }
        pillView = null
        layoutParams = null
    }

    private fun openEmyth() {
        runCatching {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                startActivity(launchIntent)
            }
        }
    }
}
