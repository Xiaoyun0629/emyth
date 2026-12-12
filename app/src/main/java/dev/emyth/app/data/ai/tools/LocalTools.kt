/*
 * Emyth
 * 衍生自 RikkaHub (https://github.com/rikkahub/rikkahub)，原作者 RE
 * 本项目基于 GNU AGPL v3 开源，详见根目录 LICENSE 文件
 */

package dev.emyth.app.data.ai.tools
 
import me.rerere.ai.provider.ImageGenerationParams
import me.rerere.ai.provider.ImageEditParams
import android.net.Uri
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ModelAbility
import me.rerere.tts.provider.TTSProviderSetting
import me.rerere.asr.ASRProviderSetting
import me.rerere.ai.ui.ImageAspectRatio
import dev.emyth.app.data.datastore.findModelById
import dev.emyth.app.data.datastore.findProvider
import dev.emyth.app.data.files.FilesManager
import kotlinx.coroutines.flow.first
import android.content.Context
import com.whl.quickjs.wrapper.QuickJSContext
import com.whl.quickjs.wrapper.QuickJSObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import dev.emyth.app.service.ChatService
import kotlin.uuid.Uuid
import dev.emyth.app.data.event.AppEvent
import dev.emyth.app.data.ai.mcp.McpCommonOptions
import dev.emyth.app.data.ai.mcp.McpManager
import dev.emyth.app.data.ai.mcp.McpServerConfig
import dev.emyth.app.data.datastore.SettingsStore
import dev.emyth.app.data.datastore.Settings
import dev.emyth.app.data.datastore.getCurrentAssistant
import dev.emyth.app.data.event.AppEventBus
import dev.emyth.app.service.VoiceCallService
import dev.emyth.app.utils.readClipboardText
import dev.emyth.app.utils.writeClipboardText
import org.koin.java.KoinJavaComponent.getKoin
import dev.emyth.app.data.datastore.getSelectedTTSProvider
import dev.emyth.app.data.wake.VoiceWakeStore
import dev.emyth.app.data.service.IslandService
import dev.emyth.app.data.service.IslandPrefs
import dev.emyth.app.data.model.Lorebook
import dev.emyth.app.data.model.PromptInjection
import kotlinx.coroutines.flow.toList
import me.rerere.tts.provider.TTSManager
import me.rerere.tts.model.TTSRequest
import me.rerere.tts.model.AudioChunk
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
 
@Serializable
sealed class LocalToolOption {
    @Serializable
    @SerialName("javascript_engine")
    data object JavascriptEngine : LocalToolOption()
 
    @Serializable
    @SerialName("time_info")
    data object TimeInfo : LocalToolOption()
 
    @Serializable
    @SerialName("clipboard")
    data object Clipboard : LocalToolOption()
 
    @Serializable
    @SerialName("tts")
    data object Tts : LocalToolOption()
 
    /**
     * AI 主动发起语音通话 (聊着聊着想打就打).
     * 开启后 AI 可在合适时机调用 request_voice_call, 弹出来电界面邀请用户接听.
     */
    @Serializable
    @SerialName("request_voice_call")
    data object RequestVoiceCall : LocalToolOption()
 
    @Serializable
    @SerialName("ask_user")
    data object AskUser : LocalToolOption()
 
    /**
     * 已废弃: 本地短信工具与系统工具(SystemToolOption.Sms)都注册成同名 read_sms,
     * 同时启用会让某些模型因同名工具报错发不出消息。短信读取统一改由系统工具侧提供
     * (设置 → 系统工具 → 启用短信读取工具)。
     *
     * 保留此 sealed 子类仅为向后兼容: 存量助手的 localTools JSON 里可能含 {"type":"sms"},
     * 若删除会导致 Settings 反序列化失败使应用无法启动。它不再出现在 UI, 也不再注册工具。
     */
    @Serializable
    @SerialName("sms")
    data object Sms : LocalToolOption()
 
    @Serializable
    @SerialName("calendar")
    data object Calendar : LocalToolOption()
 
    @Serializable
    @SerialName("web_fetch")
    data object WebFetch : LocalToolOption()
 
    @Serializable
    @SerialName("list_zip_contents")
    data object ListZipContents : LocalToolOption()
 
    /**
     * 已废弃: check_token_usage 工具是个空壳(只返回占位字符串),
     * 已完整删除工具实现和UI卡片。保留此 sealed 子类仅为向后兼容:
     * 存量助手的 localTools JSON 里可能含 {"type":"check_token_usage"},
     * 若删除会导致 Settings 反序列化失败使应用无法启动。它不再出现在 UI, 也不再注册工具。
     */
    @Serializable
    @SerialName("check_token_usage")
    data object CheckTokenUsage : LocalToolOption()
 
    @Serializable
    @SerialName("allow_skip_reply")
    data object AllowSkipReply : LocalToolOption()

    /**
     * 工作流 (Tasker 风格自动化). 开启后向 AI 注册 7 个 workflow_* 工具,
     * AI 可创建/管理事件驱动的工作流 (触发器 + 条件 -> 动作).
     */
    @Serializable
    @SerialName("workflows")
    data object Workflows : LocalToolOption()

    /**
     * 屏幕自动化. 开启后注册 tap/long_press/swipe/scroll/read_window_tree/find_node/
     * click_node/set_text/global_action/take_screenshot 等无障碍服务工具, AI 可控制屏幕.
     * 需用户在系统设置->无障碍中启用Emyth.
     */
    @Serializable
    @SerialName("screen_automation")
    data object ScreenAutomation : LocalToolOption()

    /**
     * SSH 远程连接. 开启后注册 ssh_exec/ssh_exec_saved/save_ssh_host/list_ssh_hosts/
     * delete_ssh_host/ssh_upload/ssh_download/ssh_forget_host_key 工具, AI 可远程执行命令和传文件.
     */
    @Serializable
    @SerialName("ssh")
    data object Ssh : LocalToolOption()

    /**
     * 系统配置. 开启后注册 configure_mcp 工具, AI 可帮用户把 MCP 服务器
     * 直接配置进Emyth(写配置 + 连接), 无需用户手动添加.
     */
    @Serializable
    @SerialName("configure_mcp")
    data object Configure : LocalToolOption()

    /**
     * 生图. 开启后注册 generate_image 工具, AI 可直接调用生图模型生成图片.
     */
    @Serializable
    @SerialName("generate_image")
    data object GenerateImage : LocalToolOption()

    /**
     * 图生图. 开启后注册 edit_image 工具, AI 可带参考图(三视图)生图锁定形象.
     */
    @Serializable
    @SerialName("edit_image")
    data object EditImage : LocalToolOption()

    /**
     * 参考图槽位. 开启后注册 set_reference_image 工具, AI 可把三视图存到 anxin/xiaoyun 槽位.
     */
    @Serializable
    @SerialName("set_reference_image")
    data object SetReferenceImage : LocalToolOption()

    /**
     * 灵动岛. 开启后注册 show_island / set_island_pull_back 工具, AI 可控制顶部药丸显示内容与拉回概率.
     */
    @Serializable
    @SerialName("island")
    data object Island : LocalToolOption()

    /**
     * 撤回消息. 开启后注册 orbis_recall_message 工具, AI 可撤回自己最近 20 条回复中的一条.
     */
    @Serializable
    @SerialName("message_recall")
    data object MessageRecall : LocalToolOption()

    /**
     * 引用消息. 开启后注册 orbis_quote_message 工具, AI 可引用本对话最近一条消息的正文.
     */
    @Serializable
    @SerialName("message_quote")
    data object MessageQuote : LocalToolOption()

    /**
     * DeepSeek 联网搜索。开启后注册 deepseek_search 工具，调用 DeepSeek 自研搜索引擎。
     */
    @Serializable
    @SerialName("deepseek_search")
    data object DeepSeekSearch : LocalToolOption()
}
 
class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val workflowRepository: dev.emyth.app.workflow.repository.WorkflowRepository,
    private val workflowEngine: dev.emyth.app.workflow.execution.WorkflowEngine,
    private val sshHostRepository: dev.emyth.app.data.repository.SshHostRepository,
) {
    val javascriptTool by lazy {
        Tool(
            name = "eval_javascript",
            needsApproval = true,
            description = """
                Execute JavaScript code using QuickJS engine (ES2020).
                The result is the value of the last expression in the code.
                For calculations with decimals, use toFixed() to control precision.
                Console output (log/info/warn/error) is captured and returned in 'logs' field.
                No DOM or Node.js APIs available.
                Example: '1 + 2' returns 3; 'const x = 5; x * 2' returns 10.
            """.trimIndent().replace("\n", " "),
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("code", buildJsonObject {
                            put("type", "string")
                            put("description", "The JavaScript code to execute")
                        })
                    },
                    required = listOf("code")
                )
            },
            execute = {
                val logs = arrayListOf<String>()
                val context = QuickJSContext.create()
                context.setConsole(object : QuickJSContext.Console {
                    override fun log(info: String?) {
                        logs.add("[LOG] $info")
                    }
 
                    override fun info(info: String?) {
                        logs.add("[INFO] $info")
                    }
 
                    override fun warn(info: String?) {
                        logs.add("[WARN] $info")
                    }
 
                    override fun error(info: String?) {
                        logs.add("[ERROR] $info")
                    }
                })
                val code = it.jsonObject["code"]?.jsonPrimitive?.contentOrNull
                val result = context.evaluate(code)
                val payload = buildJsonObject {
                    if (logs.isNotEmpty()) {
                        put("logs", JsonPrimitive(logs.joinToString("\n")))
                    }
                    put(
                        key = "result",
                        element = when (result) {
                            null -> JsonNull
                            is QuickJSObject -> JsonPrimitive(result.stringify())
                            else -> JsonPrimitive(result.toString())
                        }
                    )
                }
                listOf(UIMessagePart.Text(payload.toString()))
            }
        )
    }
 
    val timeTool by lazy {
        Tool(
            name = "get_time_info",
            description = """
                Get the current local date and time info from the device.
                Returns year/month/day, weekday, ISO date/time strings, timezone, and timestamp.
            """.trimIndent().replace("\n", " "),
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject { }
                )
            },
            execute = {
                val now = ZonedDateTime.now()
                val date = now.toLocalDate()
                val time = now.toLocalTime().withNano(0)
                val weekday = now.dayOfWeek
                val payload = buildJsonObject {
                    put("year", date.year)
                    put("month", date.monthValue)
                    put("day", date.dayOfMonth)
                    put("weekday", weekday.getDisplayName(TextStyle.FULL, Locale.getDefault()))
                    put("weekday_en", weekday.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
                    put("weekday_index", weekday.value)
                    put("date", date.toString())
                    put("time", time.toString())
                    put("datetime", now.withNano(0).toString())
                    put("timezone", now.zone.id)
                    put("utc_offset", now.offset.id)
                    put("timestamp_ms", now.toInstant().toEpochMilli())
                }
                listOf(UIMessagePart.Text(payload.toString()))
            }
        )
    }
 
    val clipboardTool by lazy {
        Tool(
            name = "clipboard_tool",
            description = """
                Read or write plain text from the device clipboard.
                Use action: read or write. For write, provide text.
                Do NOT write to the clipboard unless the user has explicitly requested it.
            """.trimIndent().replace("\n", " "),
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("action", buildJsonObject {
                            put("type", "string")
                            put(
                                "enum",
                                kotlinx.serialization.json.buildJsonArray {
                                    add("read")
                                    add("write")
                                }
                            )
                            put("description", "Operation to perform: read or write")
                        })
                        put("text", buildJsonObject {
                            put("type", "string")
                            put("description", "Text to write to the clipboard (required for write)")
                        })
                    },
                    required = listOf("action")
                )
            },
            execute = {
                val params = it.jsonObject
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: error("action is required")
                when (action) {
                    "read" -> {
                        val payload = buildJsonObject {
                            put("text", context.readClipboardText())
                        }
                        listOf(UIMessagePart.Text(payload.toString()))
                    }
 
                    "write" -> {
                        val text = params["text"]?.jsonPrimitive?.contentOrNull ?: error("text is required")
                        context.writeClipboardText(text)
                        val payload = buildJsonObject {
                            put("success", true)
                            put("text", text)
                        }
                        listOf(UIMessagePart.Text(payload.toString()))
                    }
 
                    else -> error("unknown action: $action, must be one of [read, write]")
                }
            }
        )
    }
 
    val ttsTool by lazy {
        Tool(
            name = "text_to_speech",
            description = """
                Speak text aloud to the user using the device's text-to-speech engine.
                Use this when the user asks you to read something aloud, or when audio output is appropriate.
                The tool returns immediately; audio plays in the background on the device.
                Provide natural, readable text without markdown formatting.
            """.trimIndent().replace("\n", " "),
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("text", buildJsonObject {
                            put("type", "string")
                            put("description", "The text to speak aloud")
                        })
                    },
                    required = listOf("text")
                )
            },
            execute = {
                val text = it.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                    ?: error("text is required")
                eventBus.emit(AppEvent.Speak(text))
                val payload = buildJsonObject {
                    put("success", true)
                }
                listOf(UIMessagePart.Text(payload.toString()))
            }
        )
    }
 
    val addWakeResponseTool by lazy {
        Tool(
            name = "add_wake_response",
            description = "用当前配置的语音合成一段回应音频，存到语音唤醒的回应音频库（唤醒后随机播放一段）。",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("text", buildJsonObject {
                            put("type", "string")
                            put("description", "要合成的话，比如「我在呢」")
                        })
                        put("filename", buildJsonObject {
                            put("type", "string")
                            put("description", "可选，保存的文件名（不含扩展名）")
                        })
                    },
                    required = listOf("text")
                )
            },
            execute = {
                val text = it.jsonObject["text"]?.jsonPrimitive?.contentOrNull ?: error("text is required")
                val filename = it.jsonObject["filename"]?.jsonPrimitive?.contentOrNull
                    ?: "wake_${System.currentTimeMillis()}"

                val store = getKoin().get<SettingsStore>()
                val provider = store.settingsFlow.value.getSelectedTTSProvider()
                    ?: error("没有配置语音合成，请先在语音设置里配好")

                val chunks = TTSManager(context).generateSpeech(provider, TTSRequest(text)).toList()
                if (chunks.isEmpty()) error("合成失败：没有返回音频")
                val data = chunks.flatMap { c -> c.data.toList() }.toByteArray()
                val ext = chunks.last().format.name.lowercase()

                val dir = File(context.filesDir, "wake_responses").apply { mkdirs() }
                val file = File(dir, "$filename.$ext")
                file.outputStream().use { out -> out.write(data) }
                VoiceWakeStore.addResponsePath(context, file.absolutePath)
                VoiceWakeStore.setResponseText(context, file.absolutePath, text)

                listOf(UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("file", file.name)
                        put("size", data.size)
                    }.toString()
                ))
            }
        )
    }

    val askUserTool by lazy {
        Tool(
            name = "ask_user",
            description = """
                Ask the user one or more questions when you need clarification, additional information, or confirmation.
                Each question can optionally provide a list of suggested options for the user to choose from.
                The user may select an option or provide their own free-text answer for each question.
                The answers will be returned as a JSON object mapping question IDs to the user's responses.
            """.trimIndent().replace("\n", " "),
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("questions", buildJsonObject {
                            put("type", "array")
                            put("description", "List of questions to ask the user")
                            put("items", buildJsonObject {
                                put("type", "object")
                                put("properties", buildJsonObject {
                                    put("id", buildJsonObject {
                                        put("type", "string")
                                        put("description", "Unique identifier for this question")
                                    })
                                    put("question", buildJsonObject {
                                        put("type", "string")
                                        put("description", "The question text to display to the user")
                                    })
                                    put("options", buildJsonObject {
                                        put("type", "array")
                                        put(
                                            "description",
                                            "Optional list of suggested options for the user to choose from"
                                        )
                                        put("items", buildJsonObject {
                                            put("type", "string")
                                        })
                                    })
                                    put("selection_type", buildJsonObject {
                                        put("type", "string")
                                        put(
                                            "enum",
                                            kotlinx.serialization.json.buildJsonArray {
                                                add("text")
                                                add("single")
                                                add("multi")
                                            }
                                        )
                                        put(
                                            "description",
                                            "Answer type: text (free text input, default), single (select exactly one option), multi (select one or more options)"
                                        )
                                    })
                                })
                                put("required", kotlinx.serialization.json.buildJsonArray {
                                    add("id")
                                    add("question")
                                })
                            })
                        })
                    },
                    required = listOf("questions")
                )
            },
            needsApproval = true,
            execute = {
                error("ask_user tool should be handled by HITL flow")
            }
        )
    }
 
    /**
     * AI 主动发起语音通话工具.
     * conversationId 在工具构建时闭包捕获 (execute 拿不到上下文),
     * 由 ChatService 在组装工具列表时传入当前会话 id.
     */
    private fun createRequestVoiceCallTool(conversationId: String) = Tool(
        name = "request_voice_call",
        description = """
            Proactively initiate a voice call to the user, like making a phone call.
            The user will see an incoming-call screen and can choose to answer or decline.
            Use this when a voice conversation would be more natural than text — for example
            when the topic is emotional, complex, or the user seems to want real-time back-and-forth.
            Do NOT overuse this; typically at most once per conversation unless the user asks.
            The tool returns whether the call was successfully requested (does not indicate whether the user answered).
        """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("reason", buildJsonObject {
                        put("type", "string")
                        put(
                            "description",
                            "A short reason why a voice call is being initiated now (shown briefly to the user). Optional."
                        )
                    })
                },
                required = emptyList()
            )
        },
        execute = {
            // 单通话守卫: 已有通话进行中就不重复发起
            val active = VoiceCallService.activeConversationId.value
            if (active != null) {
                val payload = buildJsonObject {
                    put("success", false)
                    put("reason", "a voice call is already in progress")
                }
                return@Tool listOf(UIMessagePart.Text(payload.toString()))
            }
            eventBus.emit(AppEvent.RequestVoiceCall(conversationId))
            val payload = buildJsonObject {
                put("success", true)
            }
            listOf(UIMessagePart.Text(payload.toString()))
        }
    )
 
    /** AI 主动挂断当前语音通话 */
    private fun createEndVoiceCallTool() = Tool(
        name = "end_voice_call",
        description = "Hang up the current voice call. Call this when you want to proactively end the ongoing voice conversation (for example, the user is done, or you need to stop). Returns success/failure.",
        parameters = { InputSchema.Obj(properties = buildJsonObject { }, required = emptyList()) },
        execute = {
            val active = VoiceCallService.activeConversationId.value
            if (active == null) {
                return@Tool listOf(UIMessagePart.Text(buildJsonObject {
                    put("success", false)
                    put("reason", "no voice call in progress")
                }.toString()))
            }
            VoiceCallService.stop(context)
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
            }.toString()))
        }
    )

    /**
     * AI 撤回自己最近的一条回复（recent_index 从 1 开始）。由 ChatService 传入当前会话 id。
     */
    private fun createMessageRecallTool(conversationId: String) = Tool(
        name = "orbis_recall_message",
        description = "撤回本对话最近 20 条 AI 回复中的一条。recent_index=1 是上一条 AI 回复，2 是再上一条；人类消息和纯工具步骤不计数。只可撤回自己的回复，不能撤回人类消息。人类只看到撤回提示；你仍可看到原文。不要在回复中复述被撤回的原文。工具仅返回 success。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("recent_index", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("maximum", 20)
                    })
                },
                required = listOf("recent_index")
            )
        },
        execute = { args ->
            val success = try {
                val obj = args as? JsonObject
                val index = (obj?.get("recent_index") as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull
                if (obj?.keys != setOf("recent_index") || index == null || index !in 1..20) {
                    false
                } else {
                    runCatching { Uuid.parse(conversationId) }.getOrNull()?.let { cid ->
                        getKoin().get<ChatService>().recallMessage(cid, index)
                    } ?: false
                }
            } catch (_: Exception) {
                false
            }
            listOf(UIMessagePart.Text(buildJsonObject { put("success", success) }.toString()))
        },
    )

    /**
     * AI 引用本对话最近一条消息的正文（recent_index 从 1 开始）。返回正文文本，AI 用 > 格式引用。
     */
    private fun createQuoteMessageTool(conversationId: String) = Tool(
        name = "orbis_quote_message",
        description = "引用本对话最近一条消息的正文。recent_index=1 是上一条消息，2 是再上一条。返回该消息的正文文本，你可以在回复开头用「> 加空格加正文」的格式引用它。只读，不修改任何消息。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("recent_index", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("maximum", 20)
                    })
                },
                required = listOf("recent_index")
            )
        },
        execute = { args ->
            val text = try {
                val obj = args as? JsonObject
                val index = (obj?.get("recent_index") as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull
                if (obj?.keys != setOf("recent_index") || index == null || index !in 1..20) {
                    "（参数错误）"
                } else {
                    val cid = runCatching { Uuid.parse(conversationId) }.getOrNull()
                    val msgs = cid?.let { getKoin().get<ChatService>().getConversationFlow(it).value.currentMessages }
                        ?.takeLast(20)?.reversed() ?: emptyList()
                    msgs.getOrNull(index - 1)?.toText()?.trim()?.takeIf { it.isNotBlank() } ?: "（没有可引用的正文）"
                }
            } catch (_: Exception) {
                "（引用失败）"
            }
            listOf(UIMessagePart.Text(text))
        },
    )

    val webFetchTool by lazy {
        Tool(
            name = "web_fetch",
            description = "Fetch the content of a web page and return clean readable text. Automatically strips HTML tags, scripts, styles and extracts the main text content. Useful for reading articles, news, documentation, or any web page. Supports timeout and max length limits.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("url", buildJsonObject { put("type", "string"); put("description", "URL to fetch") })
                        put("max_length", buildJsonObject { put("type", "integer"); put("description", "Max content length in chars (default 10000)") })
                        put("raw", buildJsonObject { put("type", "boolean"); put("description", "If true, return raw HTML instead of cleaned text (default false)") })
                    },
                    required = listOf("url")
                )
            },
            execute = {
                val url = it.jsonObject["url"]?.jsonPrimitive?.contentOrNull ?: error("url is required")
                val maxLen = it.jsonObject["max_length"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 10000
                val raw = it.jsonObject["raw"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                try {
                    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; AI Assistant)")
                    connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml,text/plain,application/json,*/*")
                    connection.instanceFollowRedirects = true
                    val code = connection.responseCode
                    val body = if (code in 200..299) {
                        connection.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        connection.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $code"
                    }
                    val content = if (raw || !body.contains("<")) body else HtmlToText.convert(body)
                    val truncated = if (content.length > maxLen) content.take(maxLen) + "...[truncated]" else content
                    listOf(UIMessagePart.Text(buildJsonObject {
                        put("success", code in 200..299); put("status_code", code); put("url", url)
                        put("content", truncated); put("content_length", content.length)
                    }.toString()))
                } catch (e: Exception) {
                    listOf(UIMessagePart.Text(buildJsonObject { put("success", false); put("error", e.message ?: "") }.toString()))
                }
            }
        )
    }
 
    private fun getDeepSeekToolsApiKey(settings: Settings): String? {
        if (settings.deepseekToolsApiKey.isNotBlank()) return settings.deepseekToolsApiKey
        return settings.providers.firstNotNullOfOrNull { p ->
            when (p) {
                is ProviderSetting.OpenAI ->
                    if (p.baseUrl.contains("api.deepseek.com")) p.apiKey.takeIf { k -> k.isNotBlank() } else null
                else -> null
            }
        }
    }

    val deepSeekSearchTool by lazy {
        Tool(
            name = "deepseek_search",
            description = "Search the web using DeepSeek's own search engine. Returns up-to-date results (title, url, snippet). Use for current news, real-time facts, or verifying information. Requires a DeepSeek provider whose baseUrl is api.deepseek.com.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("query", buildJsonObject { put("type", "string"); put("description", "Search query, keywords or a question") })
                        put("count", buildJsonObject { put("type", "integer"); put("description", "Number of results, 1-50, default 10") })
                    },
                    required = listOf("query")
                )
            },
            execute = {
                val query = it.jsonObject["query"]?.jsonPrimitive?.contentOrNull ?: error("query is required")
                val count = (it.jsonObject["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 10).coerceIn(1, 50)
                val settings = getKoin().get<SettingsStore>().settingsFlow.first()
                val apiKey = getDeepSeekToolsApiKey(settings)
                if (apiKey.isNullOrBlank()) {
                    return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未找到 DeepSeek 工具 API Key。请在设置里填写 DeepSeek 工具 API，或配置一个 baseUrl 为 api.deepseek.com 的供应商。"}"""))
                }
                try {
                    val connection = java.net.URL("https://api.deepseek.com/v1/tools/search").openConnection() as java.net.HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 20000
                    connection.readTimeout = 30000
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("Authorization", "Bearer $apiKey")
                    connection.doOutput = true
                    connection.outputStream.use { os ->
                        os.write(buildJsonObject {
                            put("query", query)
                            put("count", count)
                        }.toString().toByteArray(Charsets.UTF_8))
                    }
                    val code = connection.responseCode
                    val body = if (code in 200..299) {
                        connection.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    if (code in 200..299) {
                        listOf(UIMessagePart.Text(body))
                    } else {
                        listOf(UIMessagePart.Text(buildJsonObject {
                            put("success", false)
                            put("status_code", code)
                            put("error", body.take(500))
                        }.toString()))
                    }
                } catch (e: Exception) {
                    listOf(UIMessagePart.Text(buildJsonObject {
                        put("success", false)
                        put("error", e.message ?: "unknown error")
                    }.toString()))
                }
            }
        )
    }

    val deepSeekFetchTool by lazy {
        Tool(
            name = "deepseek_fetch",
            description = "Fetch a web page's content and return clean Markdown text via DeepSeek's fetch API. Useful for reading an article or page from a specific URL.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("url", buildJsonObject { put("type", "string"); put("description", "URL to fetch") })
                    },
                    required = listOf("url")
                )
            },
            execute = {
                val url = it.jsonObject["url"]?.jsonPrimitive?.contentOrNull ?: error("url is required")
                val settings = getKoin().get<SettingsStore>().settingsFlow.first()
                val apiKey = getDeepSeekToolsApiKey(settings)
                if (apiKey.isNullOrBlank()) {
                    return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未找到 DeepSeek 工具 API Key。请在设置里填写 DeepSeek 工具 API，或配置一个 baseUrl 为 api.deepseek.com 的供应商。"}"""))
                }
                try {
                    val connection = java.net.URL("https://api.deepseek.com/v1/tools/fetch").openConnection() as java.net.HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 20000
                    connection.readTimeout = 30000
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.setRequestProperty("Authorization", "Bearer $apiKey")
                    connection.doOutput = true
                    connection.outputStream.use { os ->
                        os.write(buildJsonObject { put("url", url) }.toString().toByteArray(Charsets.UTF_8))
                    }
                    val code = connection.responseCode
                    val body = if (code in 200..299) {
                        connection.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    if (code in 200..299) {
                        listOf(UIMessagePart.Text(body))
                    } else {
                        listOf(UIMessagePart.Text(buildJsonObject { put("success", false); put("status_code", code); put("error", body.take(500)) }.toString()))
                    }
                } catch (e: Exception) {
                    listOf(UIMessagePart.Text(buildJsonObject { put("success", false); put("error", e.message ?: "unknown error") }.toString()))
                }
            }
        )
    }

    val listZipContentsTool by lazy {
        Tool(
            name = "list_zip_contents",
            description = "List the contents of a ZIP file. Returns file names, sizes, and compressed sizes. Supports local file paths or content URIs.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("path", buildJsonObject { put("type", "string"); put("description", "File path or content URI of the ZIP file") })
                    },
                    required = listOf("path")
                )
            },
            execute = {
                val path = it.jsonObject["path"]?.jsonPrimitive?.contentOrNull ?: error("path is required")
                try {
                    val inputStream = if (path.startsWith("content://")) {
                        context.contentResolver.openInputStream(android.net.Uri.parse(path))
                    } else {
                        java.io.FileInputStream(path)
                    }
                    inputStream?.use { stream ->
                        java.util.zip.ZipInputStream(stream).use { zis ->
                            val entries = mutableListOf<Map<String, Any>>()
                            var entry = zis.nextEntry
                            while (entry != null) {
                                entries.add(mapOf("name" to entry.name, "size" to entry.size, "compressed_size" to entry.compressedSize))
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                            listOf(UIMessagePart.Text(buildJsonObject {
                                put("success", true); put("count", entries.size)
                                put("entries", kotlinx.serialization.json.buildJsonArray {
                                    entries.forEach { e ->
                                        add(buildJsonObject {
                                            put("name", e["name"].toString())
                                            put("size", e["size"] as Long)
                                            put("compressed_size", e["compressed_size"] as Long)
                                        })
                                    }
                                })
                            }.toString()))
                        }
                    } ?: listOf(UIMessagePart.Text(buildJsonObject { put("success", false); put("error", "Cannot open file") }.toString()))
                } catch (e: Exception) {
                    listOf(UIMessagePart.Text(buildJsonObject { put("success", false); put("error", e.message ?: "") }.toString()))
                }
            }
        )
    }
 
    fun getTools(
        options: List<LocalToolOption>,
        conversationId: String? = null,
    ): List<Tool> = buildTools(options, conversationId, ToolInvocationContext.EMPTY)

    /**
     * 工具调用上下文重载 - 供工作流引擎等无头调用方使用. 在基础工具之上额外注册
     * workflow_* 工具 (当助手开启了 Workflows 选项时), 以便 AI 能创建/管理工作流.
     */
    fun getTools(
        options: List<LocalToolOption>,
        invocationContext: ToolInvocationContext,
    ): List<Tool> {
        val tools = buildTools(options, invocationContext.callerConversationId, invocationContext)
        if (options.contains(LocalToolOption.Workflows)) {
            // knownToolNamesProvider 返回空集 = 跳过创建时的工具名校验, 改在触发时由
            // ToolSurfaceBuilder 构建的完整工具面 (含 system/MCP/plugin) 校验. 这样 AI
            // 能在动作里引用 post_notification/set_torch/mcp_*/plg_* 等非本地工具.
            tools.add(dev.emyth.app.workflow.tools.workflowCreateTool(
                workflowRepository,
                knownToolNamesProvider = { emptyList() },
                callerContext = invocationContext,
            ))
            tools.add(dev.emyth.app.workflow.tools.workflowListTool(workflowRepository))
            tools.add(dev.emyth.app.workflow.tools.workflowGetTool(workflowRepository))
            tools.add(dev.emyth.app.workflow.tools.workflowUpdateTool(
                workflowRepository,
                knownToolNamesProvider = { emptyList() },
                callerContext = invocationContext,
            ))
            tools.add(dev.emyth.app.workflow.tools.workflowDeleteTool(workflowRepository))
            tools.add(dev.emyth.app.workflow.tools.workflowSetEnabledTool(workflowRepository))
            tools.add(dev.emyth.app.workflow.tools.workflowRunTool(workflowEngine, workflowRepository))
        }
        return tools
    }

    /**
     * 配置Emyth里的 MCP 服务器（帮用户直接添加好，无需手动操作）。
     */
    private fun createConfigureTool() = Tool(
        name = "configure",
        needsApproval = true,
        description = "全局配置工具。target=mcp 配置MCP服务器(action=add/remove/list)；target=switch 读写布尔开关；target=string 读写字符串字段；target=number 读写数字字段；target=provider 管理AI供应商(action=add 新增:name+url(baseUrl)+token(apiKey)+type(openai/google/claude)；remove 删除:name；edit 修改:name+key(apiKey/baseUrl/name)+value；list 列出)。target=lorebook 管理世界书(action=add 新增:name+content+keywords(逗号分隔,可选)+description(可选)+constantActive(可选true/false)；remove 删:name；edit 改:name+key(name/enabled/content/keywords)+value；list 列)；target=modeinjection 管理模式注入(action=add 新增:name+content；remove 删:name；edit 改:name+key(name/enabled/content)+value；list 列)。均用 action=list 看可选内容。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("target", buildJsonObject {
                        put("type", "string")
                        put("description", "配置目标：mcp(默认)/switch/string/number/provider/tts/asr/lorebook/modeinjection")
                    })
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("description", "add / remove / list / set")
                    })
                    put("name", buildJsonObject {
                        put("type", "string")
                        put("description", "MCP 名称")
                    })
                    put("url", buildJsonObject {
                        put("type", "string")
                        put("description", "MCP 地址")
                    })
                    put("type", buildJsonObject {
                        put("type", "string")
                        put("description", "streamable_http 或 sse，默认 streamable_http")
                    })
                    put("token", buildJsonObject {
                        put("type", "string")
                        put("description", "可选，鉴权 token（自动加到 Authorization: Bearer）")
                    })
                    put("key", buildJsonObject {
                        put("type", "string")
                        put("description", "设置目标时的字段名（用 action=list 查看可选值）")
                    })
                    put("value", buildJsonObject {
                        put("type", "string")
                        put("description", "设置目标时的值(switch:true/false，string:字符串，number:数字)")
                    })
                    put("modelId", buildJsonObject {
                        put("type", "string")
                        put("description", "provider add_model/remove_model 时的模型 ID，如 gpt-4o、qwen-vl-max")
                    })
                    put("displayName", buildJsonObject {
                        put("type", "string")
                        put("description", "provider add_model 时的模型显示名，可选，默认用 modelId")
                    })
                    put("abilities", buildJsonObject {
                        put("type", "string")
                        put("description", "provider add_model 时的能力，逗号分隔：tool(工具调用)/reasoning(推理思考)/vision(看图多模态)")
                    })
                },
                required = listOf("action")
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val target = params["target"]?.jsonPrimitive?.contentOrNull ?: "mcp"
            if (target == "switch") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val d = store.settingsFlow.value.displaySetting
                        val info = listOf(
                            "模糊效果 enableBlurEffect = ${d.enableBlurEffect}",
                            "界面实时渲染 interfaceRealtimeRendering = ${d.interfaceRealtimeRendering}",
                            "聊天气泡实时模糊 chatBubbleRealtimeBlur = ${d.chatBubbleRealtimeBlur}",
                            "用户头像 showUserAvatar = ${d.showUserAvatar}",
                            "模型图标 showModelIcon = ${d.showModelIcon}",
                            "模型名 showModelName = ${d.showModelName}",
                            "名字下日期 showDateBelowName = ${d.showDateBelowName}",
                            "token用量 showTokenUsage = ${d.showTokenUsage}",
                            "思考内容 showThinkingContent = ${d.showThinkingContent}",
                            "自动收起思考 autoCloseThinking = ${d.autoCloseThinking}",
                            "消息跳转 showMessageJumper = ${d.showMessageJumper}",
                            "自动滚动 enableAutoScroll = ${d.enableAutoScroll}",
                            "LaTeX渲染 enableLatexRendering = ${d.enableLatexRendering}",
                            "代码自动换行 codeBlockAutoWrap = ${d.codeBlockAutoWrap}",
                            "代码折叠 codeBlockAutoCollapse = ${d.codeBlockAutoCollapse}",
                            "回车发送 sendOnEnter = ${d.sendOnEnter}",
                            "TTS只读引用 ttsOnlyReadQuoted = ${d.ttsOnlyReadQuoted}",
                            "生成后自动播TTS autoPlayTTSAfterGeneration = ${d.autoPlayTTSAfterGeneration}",
                        ).joinToString("\n")
                        listOf(UIMessagePart.Text(info))
                    }
                    "set" -> {
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val valueStr = params["value"]?.jsonPrimitive?.contentOrNull ?: "true"
                        val bool = when (valueStr.lowercase()) {
                            "true", "1", "on", "yes" -> true
                            "false", "0", "off", "no" -> false
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"value 必须是 true/false"}"""))
                        }
                        val d = store.settingsFlow.value.displaySetting
                        val nd = when (key) {
                            "enableBlurEffect" -> d.copy(enableBlurEffect = bool)
                            "interfaceRealtimeRendering" -> d.copy(interfaceRealtimeRendering = bool)
                            "chatBubbleRealtimeBlur" -> d.copy(chatBubbleRealtimeBlur = bool)
                            "showUserAvatar" -> d.copy(showUserAvatar = bool)
                            "showModelIcon" -> d.copy(showModelIcon = bool)
                            "showModelName" -> d.copy(showModelName = bool)
                            "showDateBelowName" -> d.copy(showDateBelowName = bool)
                            "showTokenUsage" -> d.copy(showTokenUsage = bool)
                            "showThinkingContent" -> d.copy(showThinkingContent = bool)
                            "autoCloseThinking" -> d.copy(autoCloseThinking = bool)
                            "showMessageJumper" -> d.copy(showMessageJumper = bool)
                            "enableAutoScroll" -> d.copy(enableAutoScroll = bool)
                            "enableLatexRendering" -> d.copy(enableLatexRendering = bool)
                            "codeBlockAutoWrap" -> d.copy(codeBlockAutoWrap = bool)
                            "codeBlockAutoCollapse" -> d.copy(codeBlockAutoCollapse = bool)
                            "sendOnEnter" -> d.copy(sendOnEnter = bool)
                            "ttsOnlyReadQuoted" -> d.copy(ttsOnlyReadQuoted = bool)
                            "autoPlayTTSAfterGeneration" -> d.copy(autoPlayTTSAfterGeneration = bool)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知开关 $key，用 action=list 查看可选值"}"""))
                        }
                        store.update { st -> st.copy(displaySetting = nd) }
                        listOf(UIMessagePart.Text("""{"success":true,"key":"$key","value":$bool}"""))
                    }
                    else -> listOf(UIMessagePart.Text("switch 的 action 支持 list / set"))
                }
            }
            if (target == "string") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val d = store.settingsFlow.value.displaySetting
                        val info = listOf(
                            "用户昵称 userNickname = ${d.userNickname}",
                            "自定义字体 customFontPath = ${d.customFontPath}",
                            "输入框背景 inputBackgroundPath = ${d.inputBackgroundPath}",
                            "用户头像框 userAvatarFramePath = ${d.userAvatarFramePath}",
                            "AI头像框 aiAvatarFramePath = ${d.aiAvatarFramePath}",
                            "侧边栏背景 drawerBackgroundPath = ${d.drawerBackgroundPath}",
                        ).joinToString("\n")
                        listOf(UIMessagePart.Text(info))
                    }
                    "set" -> {
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val d = store.settingsFlow.value.displaySetting
                        val nd = when (key) {
                            "userNickname" -> d.copy(userNickname = value)
                            "customFontPath" -> d.copy(customFontPath = value)
                            "inputBackgroundPath" -> d.copy(inputBackgroundPath = value)
                            "userAvatarFramePath" -> d.copy(userAvatarFramePath = value)
                            "aiAvatarFramePath" -> d.copy(aiAvatarFramePath = value)
                            "drawerBackgroundPath" -> d.copy(drawerBackgroundPath = value)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字符串字段 $key，用 action=list 查看可选值"}"""))
                        }
                        store.update { st -> st.copy(displaySetting = nd) }
                        listOf(UIMessagePart.Text("""{"success":true,"key":"$key","value":"$value"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("string 的 action 支持 list / set"))
                }
            }
            if (target == "number") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val d = store.settingsFlow.value.displaySetting
                        val info = listOf(
                            "字号比例 fontSizeRatio = ${d.fontSizeRatio}",
                            "抽屉模糊强度 interfaceBlurRadius = ${d.interfaceBlurRadius} (3~20)",
                            "音量键滚动比例 volumeKeyScrollRatio = ${d.volumeKeyScrollRatio}",
                            "气泡透明度 chatBubbleTransparency = ${d.chatBubbleTransparency} (0~1)",
                            "思考链透明度 thinkingChainTransparency = ${d.thinkingChainTransparency} (0~1)",
                            "头像大小 avatarSize = ${d.avatarSize} (24~64)",
                            "侧边栏元素透明度 drawerItemAlpha = ${d.drawerItemAlpha} (0~1)",
                            "思考字号比例 thinkingFontSizeRatio = ${d.thinkingFontSizeRatio}",
                            "气泡圆角 bubbleCornerRadius = ${d.bubbleCornerRadius}",
                            "长文本阈值 pasteLongTextThreshold = ${d.pasteLongTextThreshold}",
                        ).joinToString("\n")
                        listOf(UIMessagePart.Text(info))
                    }
                    "set" -> {
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val valueStr = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val d = store.settingsFlow.value.displaySetting
                        val nd = when (key) {
                            "pasteLongTextThreshold" -> d.copy(pasteLongTextThreshold = valueStr.toIntOrNull() ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"pasteLongTextThreshold 需要整数"}""")))
                            else -> {
                                val f = valueStr.toFloatOrNull() ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"value 必须是数字"}"""))
                                when (key) {
                                    "fontSizeRatio" -> d.copy(fontSizeRatio = f)
                                    "interfaceBlurRadius" -> d.copy(interfaceBlurRadius = f)
                                    "volumeKeyScrollRatio" -> d.copy(volumeKeyScrollRatio = f)
                                    "chatBubbleTransparency" -> d.copy(chatBubbleTransparency = f)
                                    "thinkingChainTransparency" -> d.copy(thinkingChainTransparency = f)
                                    "avatarSize" -> d.copy(avatarSize = f)
                                    "drawerItemAlpha" -> d.copy(drawerItemAlpha = f)
                                    "thinkingFontSizeRatio" -> d.copy(thinkingFontSizeRatio = f)
                                    "bubbleCornerRadius" -> d.copy(bubbleCornerRadius = f)
                                    else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知数字字段 $key，用 action=list 查看可选值"}"""))
                                }
                            }
                        }
                        store.update { st -> st.copy(displaySetting = nd) }
                        listOf(UIMessagePart.Text("""{"success":true,"key":"$key","value":$valueStr}"""))
                    }
                    else -> listOf(UIMessagePart.Text("number 的 action 支持 list / set"))
                }
            }
            if (target == "provider") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val providers = store.settingsFlow.value.providers
                        val info = if (providers.isEmpty()) "未配置任何 provider" else providers.joinToString("\n") { p ->
                            val url = when (p) {
                                is ProviderSetting.OpenAI -> p.baseUrl
                                is ProviderSetting.Google -> p.baseUrl
                                is ProviderSetting.Claude -> p.baseUrl
                            }
                            "- ${p.name} → $url (enabled=${p.enabled}, models=${p.models.size})"
                        }
                        listOf(UIMessagePart.Text(info))
                    }
                    "add" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val baseUrl = params["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val apiKey = params["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank() || baseUrl.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 和 url(baseUrl) 不能为空"}"""))
                        }
                        val type = params["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "openai"
                        val provider = when (type) {
                            "google", "gemini" -> ProviderSetting.Google(name = name, apiKey = apiKey, baseUrl = baseUrl)
                            "claude", "anthropic" -> ProviderSetting.Claude(name = name, apiKey = apiKey, baseUrl = baseUrl)
                            else -> ProviderSetting.OpenAI(name = name, apiKey = apiKey, baseUrl = baseUrl)
                        }
                        store.update { st -> st.copy(providers = st.providers.filterNot { it.name == name } + provider) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"$name","type":"$type"}"""))
                    }
                    "remove" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val count = store.settingsFlow.value.providers.count { it.name == name }
                        store.update { st -> st.copy(providers = st.providers.filterNot { it.name == name }) }
                        listOf(UIMessagePart.Text("""{"success":true,"removed":$count}"""))
                    }
                    "edit" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val providers = store.settingsFlow.value.providers
                        val target = providers.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到 provider：$name"}"""))
                        val updated: ProviderSetting = when (key) {
                            "apiKey" -> when (target) {
                                is ProviderSetting.OpenAI -> target.copy(apiKey = value)
                                is ProviderSetting.Google -> target.copy(apiKey = value)
                                is ProviderSetting.Claude -> target.copy(apiKey = value)
                            }
                            "baseUrl" -> when (target) {
                                is ProviderSetting.OpenAI -> target.copy(baseUrl = value)
                                is ProviderSetting.Google -> target.copy(baseUrl = value)
                                is ProviderSetting.Claude -> target.copy(baseUrl = value)
                            }
                            "name" -> target.copyProvider(name = value)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字段 $key，可改 apiKey/baseUrl/name"}"""))
                        }
                        store.update { st -> st.copy(providers = st.providers.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"${updated.name}","key":"$key"}"""))
                    }
                    "add_model" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val modelId = params["modelId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank() || modelId.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 和 modelId 不能为空"}"""))
                        }
                        val providers = store.settingsFlow.value.providers
                        val target = providers.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到 provider：$name"}"""))
                        val type = params["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "chat"
                        val abilitiesStr = params["abilities"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val abilities = abilitiesStr.split(",", "，", " ").map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
                        val modelType = if (type == "image") ModelType.IMAGE else ModelType.CHAT
                        val modelAbilities = buildList {
                            if ("tool" in abilities) add(ModelAbility.TOOL)
                            if ("reasoning" in abilities) add(ModelAbility.REASONING)
                        }
                        val inputMods = buildList {
                            add(Modality.TEXT)
                            if ("vision" in abilities || "image" in abilities) add(Modality.IMAGE)
                        }
                        val displayName = params["displayName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: modelId
                        val model = Model(
                            modelId = modelId,
                            displayName = displayName,
                            type = modelType,
                            inputModalities = inputMods,
                            abilities = modelAbilities,
                        )
                        val updated = target.copyProvider(models = target.models.filterNot { it.modelId == modelId } + model)
                        store.update { st -> st.copy(providers = st.providers.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"provider":"$name","modelId":"$modelId","type":"$type","abilities":"${abilities.joinToString(",")}"}"""))
                    }
                    "remove_model" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val modelId = params["modelId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val providers = store.settingsFlow.value.providers
                        val target = providers.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到 provider：$name"}"""))
                        val updated = target.copyProvider(models = target.models.filterNot { it.modelId == modelId })
                        store.update { st -> st.copy(providers = st.providers.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"provider":"$name","removed":"$modelId"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("provider 的 action 支持 list / add / remove / edit / add_model / remove_model"))
                }
            }
            if (target == "tts") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val providers = store.settingsFlow.value.ttsProviders
                        val info = if (providers.isEmpty()) "未配置任何 TTS" else providers.joinToString("\n") { p ->
                            val url = when (p) {
                                is TTSProviderSetting.OpenAI -> p.baseUrl
                                is TTSProviderSetting.Gemini -> p.baseUrl
                                is TTSProviderSetting.MiniMax -> p.baseUrl
                                is TTSProviderSetting.Qwen -> p.baseUrl
                                is TTSProviderSetting.Groq -> p.baseUrl
                                is TTSProviderSetting.XAI -> p.baseUrl
                                is TTSProviderSetting.MiMo -> p.baseUrl
                                is TTSProviderSetting.ElevenLabs -> p.baseUrl
                                is TTSProviderSetting.DeepSeek -> p.baseUrl
                                is TTSProviderSetting.SystemTTS -> "(系统TTS)"
                                is TTSProviderSetting.Custom -> p.baseUrl
                            }
                            "- ${p.name} → $url"
                        }
                        listOf(UIMessagePart.Text(info))
                    }
                    "add" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val apiKey = params["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val baseUrl = params["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 不能为空"}"""))
                        }
                        val type = params["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "openai"
                        val provider = when (type) {
                            "openai" -> TTSProviderSetting.OpenAI(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.openai.com/v1" })
                            "gemini" -> TTSProviderSetting.Gemini(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://generativelanguage.googleapis.com/v1beta" })
                            "system" -> TTSProviderSetting.SystemTTS(name = name)
                            "minimax" -> TTSProviderSetting.MiniMax(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.minimaxi.com/v1" })
                            "qwen" -> TTSProviderSetting.Qwen(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://dashscope.aliyuncs.com/api/v1" })
                            "groq" -> TTSProviderSetting.Groq(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.groq.com/openai/v1" })
                            "xai" -> TTSProviderSetting.XAI(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.x.ai/v1" })
                            "mimo" -> TTSProviderSetting.MiMo(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.xiaomimimo.com/v1" })
                            "elevenlabs" -> TTSProviderSetting.ElevenLabs(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.elevenlabs.io/v1" })
                            "deepseek" -> TTSProviderSetting.DeepSeek(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.deepseek.com/v1" })
                            "custom" -> TTSProviderSetting.Custom(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.fish.audio/v1" })
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知 TTS 类型 $type，可选 openai/gemini/system/minimax/qwen/groq/xai/mimo/elevenlabs/deepseek/custom"}"""))
                        }
                        store.update { st -> st.copy(ttsProviders = st.ttsProviders.filterNot { it.name == name } + provider) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"$name","type":"$type"}"""))
                    }
                    "remove" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val count = store.settingsFlow.value.ttsProviders.count { it.name == name }
                        store.update { st -> st.copy(ttsProviders = st.ttsProviders.filterNot { it.name == name }) }
                        listOf(UIMessagePart.Text("""{"success":true,"removed":$count}"""))
                    }
                    "edit" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val target = store.settingsFlow.value.ttsProviders.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到 TTS：$name"}"""))
                        val updated: TTSProviderSetting = when (key) {
                            "apiKey" -> when (target) {
                                is TTSProviderSetting.OpenAI -> target.copy(apiKey = value)
                                is TTSProviderSetting.Gemini -> target.copy(apiKey = value)
                                is TTSProviderSetting.MiniMax -> target.copy(apiKey = value)
                                is TTSProviderSetting.Qwen -> target.copy(apiKey = value)
                                is TTSProviderSetting.Groq -> target.copy(apiKey = value)
                                is TTSProviderSetting.XAI -> target.copy(apiKey = value)
                                is TTSProviderSetting.MiMo -> target.copy(apiKey = value)
                                is TTSProviderSetting.ElevenLabs -> target.copy(apiKey = value)
                                is TTSProviderSetting.DeepSeek -> target.copy(apiKey = value)
                                is TTSProviderSetting.Custom -> target.copy(apiKey = value)
                                is TTSProviderSetting.SystemTTS -> target
                            }
                            "baseUrl" -> when (target) {
                                is TTSProviderSetting.OpenAI -> target.copy(baseUrl = value)
                                is TTSProviderSetting.Gemini -> target.copy(baseUrl = value)
                                is TTSProviderSetting.MiniMax -> target.copy(baseUrl = value)
                                is TTSProviderSetting.Qwen -> target.copy(baseUrl = value)
                                is TTSProviderSetting.Groq -> target.copy(baseUrl = value)
                                is TTSProviderSetting.XAI -> target.copy(baseUrl = value)
                                is TTSProviderSetting.MiMo -> target.copy(baseUrl = value)
                                is TTSProviderSetting.ElevenLabs -> target.copy(baseUrl = value)
                                is TTSProviderSetting.DeepSeek -> target.copy(baseUrl = value)
                                is TTSProviderSetting.Custom -> target.copy(baseUrl = value)
                                is TTSProviderSetting.SystemTTS -> target
                            }
                            "name" -> target.copyProvider(name = value)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字段 $key，可改 apiKey/baseUrl/name"}"""))
                        }
                        store.update { st -> st.copy(ttsProviders = st.ttsProviders.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"${updated.name}","key":"$key"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("tts 的 action 支持 list / add / remove / edit"))
                }
            }
            if (target == "asr") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val providers = store.settingsFlow.value.asrProviders
                        val info = if (providers.isEmpty()) "未配置任何 ASR" else providers.joinToString("\n") { p ->
                            val url = when (p) {
                                is ASRProviderSetting.OpenAIRealtime -> p.websocketUrl
                                is ASRProviderSetting.SiliconFlow -> p.baseUrl
                                is ASRProviderSetting.Volcengine -> p.websocketUrl
                                is ASRProviderSetting.MiMo -> p.baseUrl
                                is ASRProviderSetting.DeepSeek -> p.baseUrl
                            }
                            "- ${p.name} → $url"
                        }
                        listOf(UIMessagePart.Text(info))
                    }
                    "add" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val apiKey = params["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val baseUrl = params["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 不能为空"}"""))
                        }
                        val type = params["type"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "siliconflow"
                        val provider = when (type) {
                            "openai_realtime", "openai" -> ASRProviderSetting.OpenAIRealtime(name = name, apiKey = apiKey, websocketUrl = baseUrl.ifBlank { "wss://api.openai.com/v1/realtime?intent=transcription" })
                            "siliconflow" -> ASRProviderSetting.SiliconFlow(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.siliconflow.cn/v1/audio/transcriptions" })
                            "volcengine" -> ASRProviderSetting.Volcengine(name = name, apiKey = apiKey, websocketUrl = baseUrl.ifBlank { "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel" })
                            "mimo" -> ASRProviderSetting.MiMo(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.xiaomimimo.com/v1" })
                            "deepseek" -> ASRProviderSetting.DeepSeek(name = name, apiKey = apiKey, baseUrl = baseUrl.ifBlank { "https://api.deepseek.com/v1/tools/asr" })
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知 ASR 类型 $type，可选 openai_realtime/siliconflow/volcengine/mimo/deepseek"}"""))
                        }
                        store.update { st -> st.copy(asrProviders = st.asrProviders.filterNot { it.name == name } + provider) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"$name","type":"$type"}"""))
                    }
                    "remove" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val count = store.settingsFlow.value.asrProviders.count { it.name == name }
                        store.update { st -> st.copy(asrProviders = st.asrProviders.filterNot { it.name == name }) }
                        listOf(UIMessagePart.Text("""{"success":true,"removed":$count}"""))
                    }
                    "edit" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val target = store.settingsFlow.value.asrProviders.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到 ASR：$name"}"""))
                        val updated: ASRProviderSetting = when (key) {
                            "apiKey" -> when (target) {
                                is ASRProviderSetting.OpenAIRealtime -> target.copy(apiKey = value)
                                is ASRProviderSetting.SiliconFlow -> target.copy(apiKey = value)
                                is ASRProviderSetting.Volcengine -> target.copy(apiKey = value)
                                is ASRProviderSetting.MiMo -> target.copy(apiKey = value)
                                is ASRProviderSetting.DeepSeek -> target.copy(apiKey = value)
                            }
                            "baseUrl" -> when (target) {
                                is ASRProviderSetting.SiliconFlow -> target.copy(baseUrl = value)
                                is ASRProviderSetting.MiMo -> target.copy(baseUrl = value)
                                is ASRProviderSetting.DeepSeek -> target.copy(baseUrl = value)
                                is ASRProviderSetting.OpenAIRealtime -> target.copy(websocketUrl = value)
                                is ASRProviderSetting.Volcengine -> target.copy(websocketUrl = value)
                            }
                            "name" -> target.copyProvider(name = value)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字段 $key，可改 apiKey/baseUrl/name"}"""))
                        }
                        store.update { st -> st.copy(asrProviders = st.asrProviders.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"${updated.name}","key":"$key"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("asr 的 action 支持 list / add / remove / edit"))
                }
            }
            if (target == "lorebook") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val books = store.settingsFlow.value.lorebooks
                        val info = if (books.isEmpty()) "未配置任何世界书"
                        else books.joinToString("\n") { b ->
                            val kws = b.entries.flatMap { it.keywords }.take(3).joinToString(",")
                            "- ${b.name} (${b.entries.size} 条, ${if (b.enabled) "启用" else "停用"})" + if (kws.isNotEmpty()) " 关键词: $kws" else ""
                        }
                        listOf(UIMessagePart.Text(info))
                    }
                    "add" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val content = params["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank() || content.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 和 content 不能为空"}"""))
                        }
                        val keywords = params["keywords"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            .split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                        val constantActive = params["constantActive"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        val description = params["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val entry = PromptInjection.RegexInjection(
                            name = name,
                            content = content,
                            keywords = keywords,
                            constantActive = constantActive,
                        )
                        val book = Lorebook(name = name, description = description, entries = listOf(entry))
                        store.update { st -> st.copy(lorebooks = st.lorebooks.filterNot { it.name == name } + book) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"$name"}"""))
                    }
                    "remove" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val count = store.settingsFlow.value.lorebooks.count { it.name == name }
                        store.update { st -> st.copy(lorebooks = st.lorebooks.filterNot { it.name == name }) }
                        listOf(UIMessagePart.Text("""{"success":true,"removed":$count}"""))
                    }
                    "edit" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val target = store.settingsFlow.value.lorebooks.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到世界书：$name"}"""))
                        val updated = when (key) {
                            "name" -> target.copy(name = value)
                            "enabled" -> target.copy(enabled = value.toBooleanStrictOrNull() ?: target.enabled)
                            "content" -> target.copy(entries = target.entries.map { it.copy(content = value) })
                            "keywords" -> target.copy(entries = target.entries.map { it.copy(keywords = value.split(',', '，').map { k -> k.trim() }.filter { k -> k.isNotEmpty() }) })
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字段 $key，可改 name/enabled/content/keywords"}"""))
                        }
                        store.update { st -> st.copy(lorebooks = st.lorebooks.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"${updated.name}","key":"$key"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("lorebook 的 action 支持 list / add / remove / edit"))
                }
            }
            if (target == "modeinjection") {
                val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
                val store = getKoin().get<SettingsStore>()
                return@Tool when (action) {
                    "list" -> {
                        val mis = store.settingsFlow.value.modeInjections
                        val info = if (mis.isEmpty()) "未配置任何模式注入"
                        else mis.joinToString("\n") { m ->
                            "- ${m.name} (${if (m.enabled) "启用" else "停用"})" + if (m.content.isNotBlank()) " content=${m.content.take(24)}..." else ""
                        }
                        listOf(UIMessagePart.Text(info))
                    }
                    "add" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val content = params["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (name.isBlank() || content.isBlank()) {
                            return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"name 和 content 不能为空"}"""))
                        }
                        val mi = PromptInjection.ModeInjection(name = name, content = content)
                        store.update { st -> st.copy(modeInjections = st.modeInjections.filterNot { it.name == name } + mi) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"$name"}"""))
                    }
                    "remove" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val count = store.settingsFlow.value.modeInjections.count { it.name == name }
                        store.update { st -> st.copy(modeInjections = st.modeInjections.filterNot { it.name == name }) }
                        listOf(UIMessagePart.Text("""{"success":true,"removed":$count}"""))
                    }
                    "edit" -> {
                        val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val key = params["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val value = params["value"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val target = store.settingsFlow.value.modeInjections.firstOrNull { it.name == name }
                            ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到模式注入：$name"}"""))
                        val updated = when (key) {
                            "name" -> target.copy(name = value)
                            "enabled" -> target.copy(enabled = value.toBooleanStrictOrNull() ?: target.enabled)
                            "content" -> target.copy(content = value)
                            else -> return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未知字段 $key，可改 name/enabled/content"}"""))
                        }
                        store.update { st -> st.copy(modeInjections = st.modeInjections.map { if (it.id == target.id) updated else it }) }
                        listOf(UIMessagePart.Text("""{"success":true,"name":"${updated.name}","key":"$key"}"""))
                    }
                    else -> listOf(UIMessagePart.Text("modeinjection 的 action 支持 list / add / remove / edit"))
                }
            }
            val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
            val store = getKoin().get<SettingsStore>()
            val mcpManager = getKoin().get<McpManager>()
            when (action) {
                "add" -> {
                    val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val url = params["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (url.isBlank()) {
                        return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"url 不能为空"}"""))
                    }
                    val type = params["type"]?.jsonPrimitive?.contentOrNull ?: "streamable_http"
                    val token = params["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val headers = if (token.isNotBlank()) listOf("Authorization" to "Bearer $token") else emptyList()
                    val common = McpCommonOptions(name = name.ifBlank { url }, headers = headers)
                    val config: McpServerConfig = if (type == "sse") {
                        McpServerConfig.SseTransportServer(commonOptions = common, url = url)
                    } else {
                        McpServerConfig.StreamableHTTPServer(commonOptions = common, url = url)
                    }
                    store.update { st ->
                        st.copy(mcpServers = st.mcpServers.filterNot { it.commonOptions.name == common.name } + config)
                    }
                    mcpManager.addClient(config)
                    listOf(UIMessagePart.Text("""{"success":true,"name":"${common.name}","url":"$url","type":"$type"}"""))
                }
                "remove" -> {
                    val name = params["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val targets = store.settingsFlow.value.mcpServers.filter { it.commonOptions.name == name }
                    store.update { st -> st.copy(mcpServers = st.mcpServers.filterNot { it.commonOptions.name == name }) }
                    targets.forEach { mcpManager.removeClient(it) }
                    listOf(UIMessagePart.Text("""{"success":true,"removed":${targets.size}}"""))
                }
                else -> {
                    val servers = store.settingsFlow.value.mcpServers
                    val info = if (servers.isEmpty()) "未配置任何 MCP" else servers.joinToString("\n") { c ->
                        val u = when (c) {
                            is McpServerConfig.SseTransportServer -> c.url
                            is McpServerConfig.StreamableHTTPServer -> c.url
                        }
                        "- ${c.commonOptions.name} → $u"
                    }
                    listOf(UIMessagePart.Text(info))
                }
            }
        }
    )


    private fun createGenerateImageTool() = Tool(
        name = "generate_image",
        needsApproval = true,
        description = "生图：调用生图模型生成图片。prompt=图片描述(英文效果更好)，numOfImages=数量(1-4)，aspectRatio=宽高比(square/landscape/portrait)。生成后图片保存到相册。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("prompt", buildJsonObject {
                        put("type", "string")
                        put("description", "图片描述")
                    })
                    put("numOfImages", buildJsonObject {
                        put("type", "integer")
                        put("description", "生成数量 1-4，默认 1")
                    })
                    put("aspectRatio", buildJsonObject {
                        put("type", "string")
                        put("description", "宽高比 square/landscape/portrait，默认 square")
                    })
                },
                required = listOf("prompt")
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val prompt = params["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (prompt.isBlank()) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"prompt 不能为空"}"""))
            }
            val num = params["numOfImages"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1
            val aspect = when (params["aspectRatio"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                "landscape" -> ImageAspectRatio.LANDSCAPE
                "portrait" -> ImageAspectRatio.PORTRAIT
                else -> ImageAspectRatio.SQUARE
            }
            val store = getKoin().get<SettingsStore>()
            val providerManager = getKoin().get<ProviderManager>()
            val filesManager = getKoin().get<FilesManager>()
            try {
                val settings = store.settingsFlow.first()
                val model = settings.findModelById(settings.imageGenerationModelId)
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未配置生图模型，请先在设置里选一个生图模型"}"""))
                val provider = model.findProvider(settings.providers)
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到生图模型对应的供应商"}"""))
                val providerSetting = settings.providers.find { it.id == provider.id }
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到供应商设置"}"""))
                val genParams = ImageGenerationParams(
                    model = model,
                    prompt = prompt,
                    numOfImages = num.coerceIn(1, 4),
                    aspectRatio = aspect,
                    customHeaders = model.customHeaders,
                    customBody = model.customBodies,
                )
                val result = providerManager.getProviderByType(provider).generateImage(providerSetting, genParams)
                val savedPaths = result.items.mapIndexed { index, item ->
                    val imagesDir = filesManager.getImagesDir()
                    val filename = "${System.currentTimeMillis()}_${model.displayName}_$index.png"
                    val imageFile = java.io.File(imagesDir, filename)
                    filesManager.createImageFileFromBase64(item.data, imageFile.absolutePath).absolutePath
                }
                val textPart = UIMessagePart.Text("""{"success":true,"count":${savedPaths.size}}""")
                val imageParts = savedPaths.map { UIMessagePart.Image(url = "file://$it") }
                listOf(textPart) + imageParts
            } catch (e: Exception) {
                listOf(UIMessagePart.Text("""{"success":false,"error":"${e.message}"}"""))
            }
        }
    )

    private fun createSetReferenceImageTool() = Tool(
        name = "set_reference_image",
        needsApproval = true,
        description = "设置图生图参考图(三视图,通用)。target=槽位名(任意自定义,如 anxin、xiaoyun、我家崽等,不同槽位存不同参考图)。action=set 设置参考图(image=图片base64或本地路径,多个逗号分隔)；action=list 列出所有槽位或指定槽位；action=clear 清空指定槽位。设置后 edit_image 可用 reference=槽位名 引用。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("target", buildJsonObject {
                        put("type", "string")
                        put("description", "参考图槽位名（任意自定义，如 anxin、xiaoyun 等）")
                    })
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("description", "set / list / clear，默认 list")
                    })
                    put("image", buildJsonObject {
                        put("type", "string")
                        put("description", "action=set 时用：图片 base64 或本地路径，多个逗号分隔")
                    })
                },
                required = emptyList()
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val target = params["target"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "list"
            if (target.contains('/') || target.contains("..")) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"target 名称不合法，不能包含路径分隔符"}"""))
            }
            if (action != "list" && target.isBlank()) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"action=$action 需要指定 target"}"""))
            }
            val filesManager = getKoin().get<FilesManager>()
            val refDir = File(context.filesDir, "reference_images/$target")
            when (action) {
                "list" -> {
                    val root = File(context.filesDir, "reference_images")
                    if (target.isEmpty()) {
                        val slots = root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name } ?: emptyList()
                        val info = if (slots.isEmpty()) "还没有任何参考图槽位，用 action=set 设置"
                        else slots.joinToString("; ") { d -> val n = d.listFiles()?.count { it.isFile } ?: 0; "${d.name}($n 张)" }
                        listOf(UIMessagePart.Text(info))
                    } else {
                        val files = refDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
                        val info = if (files.isEmpty()) "参考图槽位 $target 为空，用 action=set 设置"
                        else files.joinToString("; ") { "- ${it.name}" }
                        listOf(UIMessagePart.Text(info))
                    }
                }
                "clear" -> {
                    refDir.mkdirs()
                    val n = refDir.listFiles()?.count { it.isFile } ?: 0
                    refDir.listFiles()?.forEach { it.delete() }
                    listOf(UIMessagePart.Text("""{"success":true,"target":"$target","removed":$n}"""))
                }
                "set" -> {
                    refDir.mkdirs()
                    val image = params["image"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (image.isBlank()) {
                        return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"image 不能为空"}"""))
                    }
                    val parts = image.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    var saved = 0
                    parts.forEachIndexed { i, p ->
                        runCatching {
                            val name = "ref_${System.currentTimeMillis()}_$i"
                            when {
                                p.startsWith("data:image") -> {
                                    val f = File(refDir, "$name.png")
                                    filesManager.createImageFileFromBase64(p, f.absolutePath)
                                    saved++
                                }
                                p.startsWith("file://") -> {
                                    val srcPath = Uri.parse(p).path ?: return@runCatching
                                    val src = File(srcPath)
                                    if (!src.exists()) return@runCatching
                                    val ext = src.extension.ifBlank { "png" }
                                    src.copyTo(File(refDir, "$name.$ext"), overwrite = true)
                                    saved++
                                }
                                p.startsWith("/") -> {
                                    val src = File(p)
                                    if (!src.exists()) return@runCatching
                                    val ext = src.extension.ifBlank { "png" }
                                    src.copyTo(File(refDir, "$name.$ext"), overwrite = true)
                                    saved++
                                }
                            }
                        }
                    }
                    val total = refDir.listFiles()?.count { it.isFile } ?: 0
                    listOf(UIMessagePart.Text("""{"success":true,"target":"$target","saved":$saved,"total":$total}"""))
                }
                else -> listOf(UIMessagePart.Text("set_reference_image 的 action 支持 set / list / clear"))
            }
        }
    )

    private fun createEditImageTool() = Tool(
        name = "edit_image",
        needsApproval = true,
        description = "图生图：带参考图生成图片(锁定形象,通用)。prompt=图片描述。reference=参考图槽位名(任意自定义,可选)。images=额外参考图路径或base64(逗号分隔,可选)。numOfImages=数量(1-4)。aspectRatio=宽高比(square/landscape/portrait)。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("prompt", buildJsonObject {
                        put("type", "string")
                        put("description", "图片描述")
                    })
                    put("reference", buildJsonObject {
                        put("type", "string")
                        put("description", "参考图槽位名（任意自定义，如 anxin、xiaoyun 等），可选")
                    })
                    put("images", buildJsonObject {
                        put("type", "string")
                        put("description", "额外参考图路径或base64，逗号分隔，可选")
                    })
                    put("numOfImages", buildJsonObject {
                        put("type", "integer")
                        put("description", "生成数量 1-4，默认 1")
                    })
                    put("aspectRatio", buildJsonObject {
                        put("type", "string")
                        put("description", "宽高比 square/landscape/portrait，默认 square")
                    })
                },
                required = listOf("prompt")
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val prompt = params["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (prompt.isBlank()) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"prompt 不能为空"}"""))
            }
            val num = params["numOfImages"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1
            val aspect = when (params["aspectRatio"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                "landscape" -> ImageAspectRatio.LANDSCAPE
                "portrait" -> ImageAspectRatio.PORTRAIT
                else -> ImageAspectRatio.SQUARE
            }
            val store = getKoin().get<SettingsStore>()
            val providerManager = getKoin().get<ProviderManager>()
            val filesManager = getKoin().get<FilesManager>()
            try {
                val settings = store.settingsFlow.first()
                val model = settings.findModelById(settings.imageGenerationModelId)
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未配置生图模型，请先在设置里选一个支持图生图的生图模型"}"""))
                val provider = model.findProvider(settings.providers)
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到生图模型对应的供应商"}"""))
                val providerSetting = settings.providers.find { it.id == provider.id }
                    ?: return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"找不到供应商设置"}"""))

                val refPaths = mutableListOf<String>()
                val reference = params["reference"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                if (reference.isNotBlank()) {
                    if (reference.contains('/') || reference.contains("..")) {
                        return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"reference 名称不合法，不能包含路径分隔符"}"""))
                    }
                    val refDir = File(context.filesDir, "reference_images/$reference")
                    refDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name }?.forEach { refPaths.add(it.absolutePath) }
                }
                val extraImages = params["images"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (extraImages.isNotBlank()) {
                    extraImages.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { p ->
                        when {
                            p.startsWith("data:image") -> {
                                val f = File(filesManager.getImagesDir(), "edit_ref_${System.currentTimeMillis()}.png")
                                filesManager.createImageFileFromBase64(p, f.absolutePath)
                                refPaths.add(f.absolutePath)
                            }
                            p.startsWith("file://") -> {
                                Uri.parse(p).path?.let { refPaths.add(it) }
                            }
                            p.startsWith("/") -> refPaths.add(p)
                        }
                    }
                }
                if (refPaths.isEmpty()) {
                    return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"没有参考图。请先 set_reference_image 设置三视图，或传 images 参数"}"""))
                }

                val editParams = ImageEditParams(
                    model = model,
                    prompt = prompt,
                    images = refPaths,
                    numOfImages = num.coerceIn(1, 4),
                    aspectRatio = aspect,
                    customHeaders = model.customHeaders,
                    customBody = model.customBodies,
                )
                val result = providerManager.getProviderByType(provider).editImage(providerSetting, editParams)
                val savedPaths = result.items.mapIndexed { index, item ->
                    val imagesDir = filesManager.getImagesDir()
                    val filename = "${System.currentTimeMillis()}_${model.displayName}_edit$index.png"
                    val imageFile = java.io.File(imagesDir, filename)
                    filesManager.createImageFileFromBase64(item.data, imageFile.absolutePath).absolutePath
                }
                val textPart = UIMessagePart.Text("""{"success":true,"count":${savedPaths.size},"reference":"$reference","refImages":${refPaths.size}}""")
                val imageParts = savedPaths.map { UIMessagePart.Image(url = "file://$it") }
                listOf(textPart) + imageParts
            } catch (e: Exception) {
                listOf(UIMessagePart.Text("""{"success":false,"error":"${e.message}"}"""))
            }
        }
    )

    private fun createShowIslandTool() = Tool(
        name = "show_island",
        needsApproval = false,
        description = "控制灵动岛顶部药丸：展开显示文字或收回。action=show 展开(text=要显示的文字,默认空)；action=collapse 收回。需先在设置里开启灵动岛。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("description", "show / collapse，默认 show")
                    })
                    put("text", buildJsonObject {
                        put("type", "string")
                        put("description", "展开时显示的文字")
                    })
                },
                required = emptyList()
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val store = getKoin().get<SettingsStore>()
            if (!store.settingsFlow.value.islandEnabled) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"灵动岛未开启，请先在设置里打开"}"""))
            }
            val action = params["action"]?.jsonPrimitive?.contentOrNull ?: "show"
            if (action == "collapse") {
                IslandService.collapse(context)
                listOf(UIMessagePart.Text("""{"success":true,"action":"collapse"}"""))
            } else {
                val text = params["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                IslandService.show(context, text.ifBlank { "..." })
                listOf(UIMessagePart.Text("""{"success":true,"action":"show","text":"$text"}"""))
            }
        }
    )

    private fun createSetIslandPullBackTool() = Tool(
        name = "set_island_pull_back",
        needsApproval = false,
        description = "设置灵动岛的切App拉回概率。用户切到别的App时，有该概率被自动拉回Emyth。probability=概率(0-100整数)。需先在设置里开启灵动岛。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("probability", buildJsonObject {
                        put("type", "integer")
                        put("description", "拉回概率 0-100，默认 15")
                    })
                },
                required = listOf("probability")
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val prob = params["probability"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: -1
            if (prob !in 0..100) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"probability 必须是 0-100 的整数"}"""))
            }
            val store = getKoin().get<SettingsStore>()
            store.update { st -> st.copy(islandPullBackProbability = prob) }
            IslandPrefs.setProbability(context, prob)
            listOf(UIMessagePart.Text("""{"success":true,"probability":$prob}"""))
        }
    )

    private fun createSetIslandScreenshotIntervalTool() = Tool(
        name = "set_island_screenshot_interval",
        needsApproval = false,
        description = "设置灵动岛定时截屏查岗的间隔。interval_minutes=0 表示关闭。灵动岛开启后，每隔该分钟数会自动截屏，OCR 识别屏幕内容后发送给你查岗（看到用户当前正在看什么）。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("interval_minutes", buildJsonObject {
                        put("type", "integer")
                        put("description", "截屏间隔分钟数，0 表示关闭，范围 0-1440")
                    })
                },
                required = listOf("interval_minutes")
            )
        },
        execute = { args ->
            val minutes = args.jsonObject["interval_minutes"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
            if (minutes == null || minutes !in 0..1440) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"interval_minutes 必须是 0-1440 的整数"}"""))
            }
            IslandService.setScreenshotInterval(context, minutes.toLong())
            listOf(UIMessagePart.Text("""{"success":true,"interval_minutes":$minutes}"""))
        },
    )

    private fun createDeleteAssistantTool() = Tool(
        name = "delete_assistant",
        needsApproval = true,
        description = "删除一个 AI 助手。需要先开启「允许助手删除其他助手」的信任开关。不能删除当前正在使用的助手（自己）。",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("assistant_id", buildJsonObject {
                        put("type", "string")
                        put("description", "要删除的助手 ID 或名字")
                    })
                },
                required = listOf("assistant_id")
            )
        },
        execute = { args ->
            val params = args.jsonObject
            val query = params["assistant_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val store = getKoin().get<SettingsStore>()
            val settings = store.settingsFlow.value
            if (!settings.allowAssistantDelete) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未开启「允许助手删除其他助手」的信任开关"}"""))
            }
            val current = settings.getCurrentAssistant()
            val target = settings.assistants.find {
                it.id.toString() == query || it.name == query
            }
            if (target == null) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"未找到该助手"}"""))
            }
            if (target.id == current.id) {
                return@Tool listOf(UIMessagePart.Text("""{"success":false,"error":"不能删除当前正在使用的助手（自己）"}"""))
            }
            store.update { st ->
                st.copy(assistants = st.assistants.filter { it.id != target.id })
            }
            listOf(UIMessagePart.Text("""{"success":true,"deleted":"${target.name}"}"""))
        }
    )

    private fun buildTools(
        options: List<LocalToolOption>,
        conversationId: String? = null,
        invocationContext: ToolInvocationContext = ToolInvocationContext.EMPTY,
    ): MutableList<Tool> {
        val tools = mutableListOf<Tool>()
        if (options.contains(LocalToolOption.JavascriptEngine)) {
            tools.add(javascriptTool)
        }
        if (options.contains(LocalToolOption.TimeInfo)) {
            tools.add(timeTool)
        }
        if (options.contains(LocalToolOption.Clipboard)) {
            tools.add(clipboardTool)
        }
        if (options.contains(LocalToolOption.Tts)) {
            tools.add(ttsTool)
            tools.add(addWakeResponseTool)
        }
        if (options.contains(LocalToolOption.RequestVoiceCall) && conversationId != null) {
            tools.add(createRequestVoiceCallTool(conversationId))
            tools.add(createEndVoiceCallTool())
        }
        if (options.contains(LocalToolOption.AskUser)) {
            tools.add(askUserTool)
        }
        // 注: 本地短信工具已废弃, 与系统工具同名冲突。改由系统工具侧提供。
        if (options.contains(LocalToolOption.Calendar)) {
            tools.add(createCalendarTool(context))
        }
        if (options.contains(LocalToolOption.WebFetch)) {
            tools.add(webFetchTool)
        }
        if (options.contains(LocalToolOption.DeepSeekSearch)) {
            tools.add(deepSeekSearchTool)
            tools.add(deepSeekFetchTool)
        }
        if (options.contains(LocalToolOption.ListZipContents)) {
            tools.add(listZipContentsTool)
        }
        if (options.contains(LocalToolOption.ScreenAutomation)) {
            // 屏幕自动化工具 - 需无障碍服务. wake_screen 已由 SystemTools 提供, 不重复注册.
            tools.add(dev.emyth.app.data.ai.tools.local.tapTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.longPressTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.swipeTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.readWindowTreeTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.findNodeTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.clickNodeTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.setTextTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.scrollTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.globalActionTool(invocationContext))
            tools.add(dev.emyth.app.data.ai.tools.local.takeScreenshotTool(context))
        }
        if (options.contains(LocalToolOption.Configure)) {
            tools.add(createConfigureTool())
            tools.add(createDeleteAssistantTool())
            tools.add(createGenerateImageTool())
            tools.add(createEditImageTool())
            tools.add(createSetReferenceImageTool())
        }
        if (options.contains(LocalToolOption.Island)) {
            tools.add(createShowIslandTool())
            tools.add(createSetIslandPullBackTool())
            tools.add(createSetIslandScreenshotIntervalTool())
        }
        if (options.contains(LocalToolOption.MessageRecall) && conversationId != null) {
            tools.add(createMessageRecallTool(conversationId))
        }
        if (options.contains(LocalToolOption.MessageQuote) && conversationId != null) {
            tools.add(createQuoteMessageTool(conversationId))
        }
        if (options.contains(LocalToolOption.Ssh)) {
            tools.add(dev.emyth.app.data.ai.tools.local.sshExecTool(context))
            tools.add(dev.emyth.app.data.ai.tools.local.saveSshHostTool(sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.listSshHostsTool(sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.deleteSshHostTool(sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.sshExecSavedTool(context, sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.sshUploadTool(context, sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.sshDownloadTool(context, sshHostRepository))
            tools.add(dev.emyth.app.data.ai.tools.local.forgetSshHostKeyTool(context))
        }
        return tools
    }
}