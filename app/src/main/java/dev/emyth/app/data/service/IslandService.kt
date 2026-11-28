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
import android.view.View
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.target.ImageViewTarget
import dev.emyth.app.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID
import dev.emyth.app.R
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.datastore.getCurrentAssistant
import dev.emyth.app.data.model.Avatar
import dev.emyth.app.data.model.Conversation
import dev.emyth.app.data.repository.ConversationRepository
import dev.emyth.app.service.ChatService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import me.rerere.ai.ui.UIMessagePart
import org.koin.java.KoinJavaComponent.getKoin
import kotlin.uuid.Uuid

/**
 * 灵动岛：屏幕顶部常驻的黑色药丸悬浮窗。
 * 左侧显示 AI 头像；AI 有回复时展开显示文字，10 秒后自动收回；
 * 点击弹出简易聊天浮窗，可直接跟 AI 对话。
 */
class IslandService : Service() {

    companion object {
        private const val TAG = "IslandService"
        private const val FOREGROUND_NOTIF_ID = 20004
        const val ACTION_SHOW = "dev.emyth.app.ISLAND_SHOW"
        const val ACTION_COLLAPSE = "dev.emyth.app.ISLAND_COLLAPSE"
        const val ACTION_STOP = "dev.emyth.app.ISLAND_STOP"
        const val EXTRA_TEXT = "text"

        private const val PILL_WIDTH_DP = 112
        private const val PILL_HEIGHT_DP = 30
        private const val EXPAND_WIDTH_DP = 280
        private const val EXPAND_HEIGHT_DP = 46
        private const val COLLAPSE_DELAY_MS = 10000L

        fun start(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_COLLAPSE }
            ContextCompat.startForegroundService(context, intent)
        }

        fun show(context: Context, text: String) {
            val intent = Intent(context, IslandService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_TEXT, text)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun collapse(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_COLLAPSE }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, IslandService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }

    private lateinit var windowManager: WindowManager
    private var pillView: LinearLayout? = null
    private var pillText: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var sizeAnimator: ValueAnimator? = null
    private val handler = Handler(Looper.getMainLooper())
    private val collapseRunnable = Runnable { collapseInternal() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // 聊天浮窗
    private var chatOverlayView: LinearLayout? = null
    private var chatLog: TextView? = null
    private var chatInput: EditText? = null
    private var chatConversationId: Uuid? = null
    private var watchingGeneration = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        watchGeneration()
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
        removeChatOverlay()
        scope.cancel()
    }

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
            startForeground(FOREGROUND_NOTIF_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notification)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---- 药丸 ----

    private fun ensurePill() {
        if (pillView != null) return

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(0xFF000000.toInt())
            cornerRadius = dp(15).toFloat()
        }

        // 头像
        val avatarIv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
        loadAvatar(avatarIv)

        // 文字
        val tv = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6), 0, dp(12), 0)
        }
        pillText = tv

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundDrawable(bg)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(avatarIv, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            setOnClickListener { toggleChatOverlay() }
        }
        pillView = container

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
        windowManager.addView(container, params)
    }

    private fun loadAvatar(imageView: ImageView) {
        scope.launch {
            runCatching {
                val settings = getKoin().get<SettingsStore>().settingsFlow.first()
                val assistant = settings.getCurrentAssistant()
                when (val avatar = assistant.avatar) {
                    is Avatar.Image -> {
                        val loader = SingletonImageLoader.get(this@IslandService)
                        val request = ImageRequest.Builder(this@IslandService)
                            .data(avatar.url)
                            .target(ImageViewTarget(imageView))
                            .build()
                        loader.execute(request)
                    }
                    is Avatar.Emoji -> {
                        handler.post { imageView.setBackgroundColor(0xFF444444.toInt()) }
                    }
                    else -> {
                        handler.post { imageView.setBackgroundColor(0xFF666666.toInt()) }
                    }
                }
            }
        }
    }

    private fun expandInternal(text: String) {
        val tv = pillView ?: return
        val lp = layoutParams ?: return
        animateSize(dp(PILL_WIDTH_DP), dp(PILL_HEIGHT_DP), dp(EXPAND_WIDTH_DP), dp(EXPAND_HEIGHT_DP), 420) { f ->
            lp.width = (dp(PILL_WIDTH_DP) + (dp(EXPAND_WIDTH_DP) - dp(PILL_WIDTH_DP)) * f).toInt()
            lp.height = (dp(PILL_HEIGHT_DP) + (dp(EXPAND_HEIGHT_DP) - dp(PILL_HEIGHT_DP)) * f).toInt()
            windowManager.updateViewLayout(tv, lp)
        }
        handler.postDelayed({ pillText?.text = text.ifBlank { "\u2026" } }, 140)
        handler.removeCallbacks(collapseRunnable)
        handler.postDelayed(collapseRunnable, COLLAPSE_DELAY_MS)
    }

    private fun collapseInternal() {
        val tv = pillView ?: return
        val lp = layoutParams ?: return
        handler.removeCallbacks(collapseRunnable)
        pillText?.text = ""
        animateSize(dp(EXPAND_WIDTH_DP), dp(EXPAND_HEIGHT_DP), dp(PILL_WIDTH_DP), dp(PILL_HEIGHT_DP), 360) { f ->
            lp.width = (dp(EXPAND_WIDTH_DP) - (dp(EXPAND_WIDTH_DP) - dp(PILL_WIDTH_DP)) * f).toInt()
            lp.height = (dp(EXPAND_HEIGHT_DP) - (dp(EXPAND_HEIGHT_DP) - dp(PILL_HEIGHT_DP)) * f).toInt()
            windowManager.updateViewLayout(tv, lp)
        }
    }

    private fun animateSize(fromW: Int, fromH: Int, toW: Int, toH: Int, duration: Long, onProgress: (Float) -> Unit) {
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
        pillText = null
        layoutParams = null
    }

    // ---- 聊天浮窗 ----

    private fun toggleChatOverlay() {
        if (chatOverlayView != null) {
            removeChatOverlay()
        } else {
            showChatOverlay()
        }
    }

    private fun showChatOverlay() {
        if (chatOverlayView != null) return

        val cardBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(0xFF1C1C1E.toInt())
            cornerRadius = dp(20).toFloat()
        }
        val inputBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(0xFF2C2C2E.toInt())
            cornerRadius = dp(10).toFloat()
        }

        val log = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        chatLog = log

        val input = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF888888.toInt())
            hint = "跟 AI 说点什么…"
            textSize = 14f
            background = inputBg
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setSingleLine(true)
        }
        chatInput = input

        val sendBtn = Button(this).apply {
            text = "发送"
            setOnClickListener { sendChatMessage() }
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val close = Button(this@IslandService).apply {
                text = "\u00d7"
                setOnClickListener { removeChatOverlay() }
            }
            addView(close, LinearLayout.LayoutParams(dp(44), dp(40)))
            val title = TextView(this@IslandService).apply {
                text = "AI 聊天"
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
            }
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        val inputBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(sendBtn, LinearLayout.LayoutParams(dp(64), dp(44)))
        }

        val scroll = ScrollView(this).apply {
            addView(log, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundDrawable(cardBg)
            setPadding(dp(12), dp(8), dp(12), dp(12))
            addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(inputBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))
        }
        chatOverlayView = container

        val params = WindowManager.LayoutParams(
            dp(320),
            dp(440),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.CENTER
        windowManager.addView(container, params)
    }

    private fun removeChatOverlay() {
        chatOverlayView?.let { runCatching { windowManager.removeView(it) } }
        chatOverlayView = null
        chatLog = null
        chatInput = null
    }

    private fun sendChatMessage() {
        val input = chatInput ?: return
        val log = chatLog ?: return
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isBlank()) return
        input.text = null
        appendChatLog(log, "我", text)
        scope.launch {
            runCatching {
                val chatService = getKoin().get<ChatService>()
                val settingsStore = getKoin().get<SettingsStore>()
                val conversationRepo = getKoin().get<ConversationRepository>()
                val settings = settingsStore.settingsFlow.first()
                val assistant = settings.getCurrentAssistant()
                val recent = conversationRepo.getRecentConversations(assistant.id, 1)
                val conversationId = recent.firstOrNull()?.id ?: run {
                    val newId = Uuid.random()
                    conversationRepo.insertConversation(Conversation.ofId(newId, assistant.id))
                    newId
                }
                chatConversationId = conversationId
                chatService.sendMessage(conversationId, listOf(UIMessagePart.Text(text)), true)
            }
        }
    }

    private fun appendChatLog(log: TextView, who: String, text: String) {
        val prefix = when (who) {
            "我" -> "\n我："
            else -> "\nAI："
        }
        handler.post { log.append(prefix + text) }
    }

    private fun watchGeneration() {
        if (watchingGeneration) return
        watchingGeneration = true
        scope.launch {
            runCatching {
                val chatService = getKoin().get<ChatService>()
                val conversationRepo = getKoin().get<ConversationRepository>()
                chatService.generationDoneFlow.collect { conversationId ->
                    if (chatConversationId != conversationId) return@collect
                    val conversation = conversationRepo.getConversationById(conversationId) ?: return@collect
                    val lastAssistant = conversation.messageNodes
                        .flatMap { it.messages }
                        .lastOrNull { it.role == me.rerere.ai.core.MessageRole.ASSISTANT }
                    val reply = lastAssistant?.toText()?.trim().orEmpty()
                    val log = chatLog ?: return@collect
                    if (reply.isNotBlank()) appendChatLog(log, "AI", reply)
                }
            }
        }
    }
}
