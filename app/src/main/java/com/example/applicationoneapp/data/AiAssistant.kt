package com.example.applicationoneapp.data

import android.content.Context
import com.example.applicationoneapp.BuildConfig
import com.example.applicationoneapp.auth.AuthStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AI 助手：接了 DeepSeek 官方 API（流式输出），请求体带本机课表 / 作业 / 时间作上下文。
 *
 * - Key / 模型 / 域名都来自 BuildConfig（源头是 local.properties，不入库）；
 * - Key 为空或联网失败时，界面层退回 [localReply] 的本机规则回答，保证离线也能用；
 * - [stream] 在后台线程读 SSE，回调也在后台线程，调用方自己 post 回主线程。
 */
object AiAssistant {

    data class Message(val role: String, val content: String)

    /** 当前请求句柄：新对话 / 退出页面时 cancel() 断开连接 */
    class StreamHandle internal constructor() {
        @Volatile internal var cancelled = false
        @Volatile internal var conn: HttpURLConnection? = null

        fun cancel() {
            cancelled = true
            runCatching { conn?.disconnect() }
        }
    }

    /** 是否配了 Key；没配就走本地规则 */
    val isConfigured: Boolean get() = BuildConfig.DEEPSEEK_API_KEY.isNotBlank()

    /** 接口里的模型 id，对应 local.properties 的 deepseek.model */
    val modelName: String get() = BuildConfig.DEEPSEEK_MODEL.ifBlank { "deepseek-flash" }

    /** 界面上展示的模型名（当前可选试用模型只有 deepseek-flash 一个） */
    val modelDisplayName: String
        get() = when (modelName) {
            "deepseek-flash" -> "DeepSeek-V4.1-Flash"
            "deepseek-v4-pro" -> "DeepSeek-V4-Pro"
            else -> modelName
        }

    /** 模型单选项：试用阶段只放当前这一个（输入条左侧点开就是它） */
    val availableModels: List<String>
        get() = if (isConfigured) listOf(modelDisplayName) else emptyList()

    private const val BASE_URL_DEFAULT = "https://api.deepseek.com"
    private const val MAX_HISTORY = 16

    /**
     * 调 DeepSeek `/chat/completions`（stream=true）。
     *
     * @param history 之前的对话（不含本次 prompt）
     * @param onDelta 每收到一段正文就回调一次（后台线程）
     * @param onDone  正常结束时回调完整正文（后台线程，和 onError 互斥）
     * @param onError 失败时回调错误说明（后台线程，取消时不回调）
     */
    fun stream(
        ctx: Context,
        history: List<Message>,
        prompt: String,
        onDelta: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ): StreamHandle {
        val handle = StreamHandle()
        val appCtx = ctx.applicationContext
        Thread({
            var conn: HttpURLConnection? = null
            try {
                val base = BuildConfig.DEEPSEEK_BASE_URL.ifBlank { BASE_URL_DEFAULT }.trimEnd('/')
                conn = (URL("$base/chat/completions").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "text/event-stream")
                    setRequestProperty("Authorization", "Bearer ${BuildConfig.DEEPSEEK_API_KEY}")
                }
                handle.conn = conn

                val payload = buildRequestBody(appCtx, history, prompt)
                    .toString().toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(payload) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val detail = runCatching {
                        val raw = conn.errorStream?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }.orEmpty()
                        JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    if (!handle.cancelled) onError("HTTP $code ${detail.take(120)}".trim())
                    return@Thread
                }

                val full = StringBuilder()
                var sawContent = false
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (handle.cancelled) break
                        val t = line.trim()
                        if (!t.startsWith("data:")) continue
                        val data = t.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val delta = runCatching {
                            JSONObject(data).optJSONArray("choices")
                                ?.optJSONObject(0)
                                ?.optJSONObject("delta")
                                ?.optString("content")
                                .orEmpty()
                        }.getOrDefault("")
                        if (delta.isNotEmpty()) {
                            sawContent = true
                            full.append(delta)
                            onDelta(delta)
                        }
                    }
                }

                if (handle.cancelled) return@Thread
                if (!sawContent || full.isBlank()) onError("空回复")
                else onDone(full.toString())
            } catch (e: Exception) {
                if (!handle.cancelled) {
                    onError(e.javaClass.simpleName + (e.message?.let { ": $it" } ?: ""))
                }
            } finally {
                runCatching { conn?.disconnect() }
            }
        }, "unihub-ai").start()
        return handle
    }

    private fun buildRequestBody(ctx: Context, history: List<Message>, prompt: String): JSONObject {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt(ctx)))
        history.takeLast(MAX_HISTORY).forEach { m ->
            messages.put(JSONObject().put("role", m.role).put("content", m.content))
        }
        messages.put(JSONObject().put("role", "user").put("content", prompt))
        return JSONObject().apply {
            put("model", modelName)
            put("messages", messages)
            put("stream", true)
            // 当前只开试用 Flash：关掉思维链，首字更快；界面的「正在思考...」覆盖网络等待段
            put("thinking", JSONObject().put("type", "disabled"))
            put("temperature", 0.7)
            put("max_tokens", 1200)
        }
    }

    /** 系统提示：身份 + 纯文本要求 + 当前时间 + 本机课表 / 作业摘要 */
    private fun systemPrompt(ctx: Context): String {
        val sb = StringBuilder()
        val name = AuthStore.displayName(ctx).trim()
        sb.append("你是 CJIntelligence，UniHub 校园 App 里的 AI 助手，用户是大学生")
        if (name.isNotBlank()) sb.append("（$name）")
        sb.append("。回答用简体中文，简洁、友好、口语化。\n")
        sb.append("自称 CJIntelligence：被问到名字 / 你是谁时，明确回答你叫 CJIntelligence，不要说自己是别的助手。\n")
        sb.append("输出纯文本：不要用 Markdown 的 #、*、**、`、表格等标记；分点用「1. 」「· 」开头。\n")
        sb.append("当前时间：")
        sb.append(SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", Locale.CHINA).format(Date()))
        sb.append("。\n")

        val upcoming = runCatching { TimetableStore.upcoming(ctx, limit = 6) }.getOrDefault(emptyList())
        if (upcoming.isNotEmpty()) {
            sb.append("【本机课表·接下来要上的课】\n")
            upcoming.forEach { up ->
                val day = dayText(up.dayLabel)
                val time = TimetableStore.formatHhmm(up.startMin)
                val place = if (up.course.place.isNotBlank()) "（${up.course.place}）" else ""
                sb.append("- $day $time ${up.course.name}$place\n")
            }
        } else {
            sb.append("【本机课表】暂无数据。\n")
        }

        val homework = runCatching { HomeworkStore.load(ctx) }.getOrDefault(emptyList())
        if (homework.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val pending = homework.filter { !it.isDone && (it.dueAt == 0L || it.dueAt >= now) }
                .sortedBy { if (it.dueAt == 0L) Long.MAX_VALUE else it.dueAt }
            val overdue = homework.filter { !it.isDone && it.dueAt in 1 until now }
                .sortedByDescending { it.dueAt }
            sb.append("【本机作业】未交 ${pending.size + overdue.size} 条，共 ${homework.size} 条：\n")
            pending.take(6).forEach { h ->
                val due = if (h.dueAt > 0L) {
                    "${HomeworkStore.dueText(h.dueAt)}（${HomeworkStore.countdownText(h.dueAt, now)}）"
                } else {
                    "无截止时间"
                }
                sb.append("- ${h.displayName} — $due\n")
            }
            overdue.take(4).forEach { h ->
                sb.append("- ${h.displayName} — 已截止（${HomeworkStore.dueText(h.dueAt)}）\n")
            }
        } else {
            sb.append("【本机作业】暂无数据。\n")
        }

        sb.append("涉及课表 / 作业 / 时间时以上面数据为准；没问到就不必主动罗列数据。")
        return sb.toString()
    }

    // ------------------------------------------------------------ 本地兜底（无 Key / 断网）

    /** 本机规则回复：不联网，按关键词读课表 / 作业 / 时间 */
    fun localReply(ctx: Context, prompt: String): String {
        val q = prompt.trim()
        if (q.isEmpty()) return "想聊点什么？"
        return when {
            has(q, "你好", "在吗", "嗨", "hello", "hi", "早上好", "中午好", "晚上好", "早安") ->
                greeting(ctx)
            has(q, "几点", "时间", "日期", "几号", "星期", "周几", "today") -> nowText()
            has(q, "作业", "截止", "待交", "没交", "要交", "ddl", "DDL", "任务") -> localHomework(ctx)
            has(q, "课", "上课", "早八", "课表", "下一节", "明天", "今天", "下午", "上午", "晚上") ->
                localTimetable(ctx)
            has(q, "你是谁", "介绍", "能做什么", "功能", "帮助", "怎么用") -> about()
            else -> "这个问题我暂时答不了——现在只接了本机的课表、作业和时间三块数据。\n" +
                "换个问法试试，比如「今天有什么课」或「最近要交什么作业」。"
        }
    }

    private fun has(q: String, vararg words: String): Boolean =
        words.any { q.contains(it, ignoreCase = true) }

    private fun dayText(label: String): String = when (label) {
        "今日课程" -> "今天"
        "明日课程" -> "明天"
        else -> label.removeSuffix("课程")
    }

    private fun greeting(ctx: Context): String {
        val name = AuthStore.displayName(ctx).trim()
        val who = if (name.isNotBlank()) "，$name" else ""
        return "在的$who。\n想先看今天的课，还是最近要交的作业？"
    }

    private fun nowText(): String {
        val now = Date()
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val date = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now)
        val hour = SimpleDateFormat("H", Locale.getDefault()).format(now).toIntOrNull() ?: 12
        val hint = when {
            hour < 6 -> "已经很晚了，早点休息。"
            hour < 9 -> "新的一天，先看下今天有没有早八。"
            hour < 12 -> "上午好。"
            hour < 14 -> "中午了，记得吃饭。"
            hour < 18 -> "下午好。"
            hour < 23 -> "晚上好。"
            else -> "夜深了，别熬太晚。"
        }
        return "现在是 $date $hm。\n$hint"
    }

    private fun localHomework(ctx: Context): String {
        val all = HomeworkStore.load(ctx)
        if (all.isEmpty()) {
            return "还没有导入作业。\n去首页「工具启动」里打开作业导入，我就能帮你盯截止时间了。"
        }
        val now = System.currentTimeMillis()
        val pending = all.filter { !it.isDone && (it.dueAt == 0L || it.dueAt >= now) }
            .sortedBy { if (it.dueAt == 0L) Long.MAX_VALUE else it.dueAt }
        val overdue = all.filter { !it.isDone && it.dueAt in 1 until now }
            .sortedByDescending { it.dueAt }

        if (pending.isEmpty() && overdue.isEmpty()) {
            return "作业都交完了，共 ${all.size} 条。\n可以安心做自己的事。"
        }

        val sb = StringBuilder()
        val count = pending.size + overdue.size
        sb.append("还有 $count 条作业没交：\n")
        pending.take(4).forEach { h ->
            val due = if (h.dueAt > 0L) {
                "${HomeworkStore.dueText(h.dueAt)}（${HomeworkStore.countdownText(h.dueAt, now)}）"
            } else {
                "无截止时间"
            }
            sb.append("· ${h.displayName} — $due\n")
        }
        if (pending.size > 4) sb.append("· …还有 ${pending.size - 4} 条\n")
        overdue.take(2).forEach { h ->
            sb.append("· ${h.displayName} — 已截止（${HomeworkStore.dueText(h.dueAt)}）\n")
        }
        if (overdue.size > 2) sb.append("· …还有 ${overdue.size - 2} 条已截止\n")
        sb.append("\n完整清单在首页的作业入口里。")
        return sb.toString().trimEnd()
    }

    private fun localTimetable(ctx: Context): String {
        if (TimetableStore.isEmpty(ctx)) {
            return "课表还是空的。\n先在首页导入课表，我就能提醒你下一节上什么了。"
        }
        val list = TimetableStore.upcoming(ctx, limit = 4)
        if (list.isEmpty()) {
            return "接下来 7 天没有课了。\n这段时间正好处理作业。"
        }
        val sb = StringBuilder("接下来要上的课：\n")
        list.forEach { up ->
            val c = up.course
            val day = dayText(up.dayLabel)
            val time = TimetableStore.formatHhmm(up.startMin)
            val place = if (c.place.isNotBlank()) "（${c.place}）" else ""
            sb.append("· $day $time ${c.name}$place\n")
        }
        sb.append("\n完整课表在底部「课表」里。")
        return sb.toString().trimEnd()
    }

    private fun about(): String {
        return "我是 CJIntelligence，UniHub 里的 AI 助手，能读本机的课表、作业和时间。\n" +
            "可以问我：\n" +
            "· 今天有什么课\n" +
            "· 最近要交哪些作业\n" +
            "· 现在几点"
    }
}
