package com.example.applicationoneapp.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Fonts
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.data.AiAssistant
import com.example.applicationoneapp.ui.widget.AuroraEdgeView
import com.example.applicationoneapp.ui.widget.PageBackdrop
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * AI 助手页：从首页右上角星芒入口进入，整页从屏幕顶部向下抽出。
 *
 * 入场节奏对照参考视频（ColorOS 16 召唤 AI）：
 *  1. 屏幕四周的彩色跑马灯（[AuroraEdgeView]）逐渐亮起并绕圈流动；
 *  2. 之后输入条从底部浮出（输入框 + 发送钮），背景只保留跑马灯与头部；
 *  3. 发出第一条消息时聊天框（消息列表）才淡入上移出现；
 *  4. 聊天区先显示「正在思考...」，再接 DeepSeek 流式正文（无 Key / 失败退回本机规则）。
 *
 * 视觉参考 Claude：用户暖色气泡、助手无气泡纯文本 + 星芒头像，配色全部走 [Pal] / [R.color]。
 */
class AiAssistantActivity : AppCompatActivity() {

    private val dark get() = ThemePrefs.isDark(this)

    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var send: TextView
    private lateinit var inputBar: View
    private lateinit var aurora: AuroraEdgeView
    private lateinit var backdrop: View

    private val handler = Handler(Looper.getMainLooper())
    private var thinking = false
    private var thinkView: TextView? = null
    private var thinkStep = 0
    private val typingTasks = mutableListOf<Runnable>()

    /** 本次会话的多轮上下文（发给 DeepSeek 的 history） */
    private val history = mutableListOf<AiAssistant.Message>()

    /** 当前进行中的流式请求；新对话 / 退出页面时 cancel */
    private var activeStream: AiAssistant.StreamHandle? = null

    /** 会话序号：新对话 / 新一轮发送后，旧回调按 id 丢弃 */
    private var sendId = 0

    /** 「正在思考...」的点数循环 */
    private val thinkTick = object : Runnable {
        override fun run() {
            val tv = thinkView ?: return
            thinkStep = thinkStep % 3 + 1
            tv.text = "正在思考" + ".".repeat(thinkStep)
            handler.postDelayed(this, 340L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)

        // 窗口是 translucent 的（见 Theme.UniHub.AiOverlay），root 自身不铺底色，
        // 而是用一层 backdrop 承载底纹：发出消息前只给半透明（透出底下的首页），
        // 发出第一条消息后淡入到不透明，聊天框才落在一整块实底上。
        val root = FrameLayout(this)

        backdrop = View(this).apply {
            background = PageBackdrop(this@AiAssistantActivity)
            alpha = PENDING_ALPHA
        }
        root.addView(backdrop, FrameLayout.LayoutParams(MP, MP))

        // 内容层单独承接状态栏 / 导航栏 / 输入法 inset，root 保持全屏，
        // 跑马灯才能贴着真正的屏幕边缘画，不被状态栏 padding 缩进去。
        val content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(MP, MP))

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(column, FrameLayout.LayoutParams(MP, MP))

        // 顶部小横条：呼应「从上往下抽出」的抽屉手感
        column.addView(buildGrabber(), LinearLayout.LayoutParams(MP, WC))
        column.addView(buildHeader(), LinearLayout.LayoutParams(MP, WC))

        val stage = FrameLayout(this)
        column.addView(stage, LinearLayout.LayoutParams(MP, 0, 1f))

        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            // 聊天框初始不出现：等用户发出第一条消息时再淡入上移
            visibility = View.GONE
        }
        messagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(20f))
        }
        scroll.addView(messagesBox, FrameLayout.LayoutParams(MP, WC))
        stage.addView(scroll, FrameLayout.LayoutParams(MP, MP))

        inputBar = buildInputBar().apply {
            // 先藏起来：跑马灯渐入之后再从底部浮上来
            visibility = View.INVISIBLE
            alpha = 0f
            translationY = sdpI(20f).toFloat()
        }
        column.addView(inputBar, LinearLayout.LayoutParams(MP, WC))

        // 彩色跑马灯：最后加，压在内容之上、只画边缘不拦触摸
        aurora = AuroraEdgeView(this)
        root.addView(aurora, FrameLayout.LayoutParams(MP, MP))

        setContentView(root)

        // 状态栏 / 导航栏 + 输入法：键盘弹出时输入条整体上移（adjustResize）
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            content.setPadding(0, sys.top, 0, maxOf(sys.bottom, ime.bottom))
            insets
        }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark

        updateSendState()
        playEntrance()
    }

    /**
     * 入场节奏（对照视频）：
     * 1. 屏幕四周的彩色跑马灯逐渐亮起；
     * 2. 之后输入条从底部浮出；
     * 3. 发出第一条消息时聊天框才出现（见 [showChatArea]）。
     */
    private fun playEntrance() {
        // 呼出瞬间震一下：由重到轻，和跑马灯从四周显现同步
        playHaptic()
        aurora.post {
            if (isFinishing || isDestroyed) return@post
            // 彩色边框自身从屏幕外缘收缩到贴边、逐层点亮（不再整页从上往下刷）
            aurora.startReveal()
            aurora.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                inputBar.visibility = View.VISIBLE
                inputBar.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(360L)
                    .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.28f, 1f))
                    .start()
            }, 760L)
        }
    }

    /**
     * 呼出震动：由重逐渐到轻。
     *
     * 波形 0→220→172→128→90→58→30 共 6 下，时长 55→10ms、间隔 85→170ms，
     * 总长约 820ms，和跑马灯渐入同步。设备不支持振幅控制时振幅会被忽略，
     * 但时长递减 + 间隔拉长仍然是从重到轻的手感。
     */
    private fun playHaptic() {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return

        val timings = longArrayOf(0L, 55L, 85L, 45L, 105L, 35L, 125L, 26L, 145L, 18L, 170L, 10L)
        val amps = intArrayOf(0, 220, 0, 172, 0, 128, 0, 90, 0, 58, 0, 30)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(timings, -1)
        }
    }

    /** 发出第一条消息时：底纹从半透明补成实底，聊天框（消息列表）才淡入上移出现 */
    private fun showChatArea() {
        backdrop.animate().cancel()
        backdrop.animate().alpha(1f).setDuration(340L).start()

        if (scroll.visibility == View.VISIBLE) return
        scroll.animate().cancel()
        scroll.visibility = View.VISIBLE
        scroll.alpha = 0f
        scroll.translationY = sdpI(18f).toFloat()
        scroll.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(300L)
            .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.28f, 1f))
            .start()
    }

    // ------------------------------------------------------------ 顶部

    private fun buildGrabber(): View {
        val box = FrameLayout(this).apply { setPadding(0, sdpI(8f), 0, 0) }
        box.addView(View(this).apply {
            background = Ui.rounded(
                this@AiAssistantActivity,
                Ui.color(this@AiAssistantActivity, R.color.ink_4),
                999f,
            )
            alpha = 0.45f
        }, FrameLayout.LayoutParams(sdpI(36f), sdpI(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        return box
    }

    private fun buildHeader(): View {
        val bar = FrameLayout(this).apply {
            setPadding(sdpI(16f), sdpI(6f), sdpI(16f), sdpI(10f))
        }

        // 左：收起
        val close = TextView(this).apply {
            text = "×"
            textSize = 20f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Pal.ink(this@AiAssistantActivity))
            background = Ui.rounded(
                this@AiAssistantActivity, Color.TRANSPARENT, 999f,
                1.3f, Pal.line(this@AiAssistantActivity), withStroke = true,
            )
            contentDescription = "收起"
            isClickable = true
            setOnClickListener { finish() }
            pressFeedback(0.9f)
        }
        bar.addView(close, FrameLayout.LayoutParams(sdpI(38f), sdpI(38f)).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        })

        // 中：星芒 + AI 助手（模型名移到输入条左侧，这里不再重复显示）
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_ai_sparkle)
        }, LinearLayout.LayoutParams(sdpI(17f), sdpI(17f)))
        titleRow.addView(TextView(this).apply {
            text = "AI 助手"
            textSize = 15.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@AiAssistantActivity))
            setPadding(sdpI(7f), 0, 0, 0)
            includeFontPadding = false
        })
        bar.addView(titleRow, FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })

        // 右：新对话
        val reset = TextView(this).apply {
            text = "新对话"
            textSize = 13f
            setTextColor(Pal.ink2(this@AiAssistantActivity))
            setPadding(sdpI(8f), sdpI(8f), sdpI(4f), sdpI(8f))
            isClickable = true
            setOnClickListener { resetChat() }
            pressFeedback(0.94f)
        }
        bar.addView(reset, FrameLayout.LayoutParams(WC, WC).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        })

        return bar
    }

    // ------------------------------------------------------------ 底部输入条

    private fun buildInputBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(10f))
        }

        val field = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(16f), sdpI(2f), sdpI(4f), sdpI(2f))
            background = if (dark) {
                Ui.rounded(
                    this@AiAssistantActivity,
                    Ui.color(this@AiAssistantActivity, R.color.card),
                    24f, 1f, Ui.color(this@AiAssistantActivity, R.color.hairline_2),
                    withStroke = true,
                )
            } else {
                Ui.rounded(
                    this@AiAssistantActivity, Color.WHITE, 24f,
                    1f, Ui.color(this@AiAssistantActivity, R.color.hairline),
                    withStroke = true,
                )
            }
            elevation = if (dark) 0f else dpF(this@AiAssistantActivity, 3f)
        }

        // placeholder「发消息…」单独用华文中宋（中宋体）自绘，输入正文仍是默认无衬线
        input = SerifHintEditText(this, "发消息…", Fonts.display(this)).apply {
            background = null
            setHintTextColor(Ui.color(this@AiAssistantActivity, R.color.ink_4))
            setTextColor(Pal.ink(this@AiAssistantActivity))
            textSize = 15f
            maxLines = 5
            setPadding(0, sdpI(10f), 0, sdpI(10f))
            includeFontPadding = false
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setLineSpacing(0f, 1.25f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateSendState()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        field.addView(input, LinearLayout.LayoutParams(0, WC, 1f))
        bar.addView(field, LinearLayout.LayoutParams(0, WC, 1f))

        send = TextView(this).apply {
            text = "↑"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.WHITE)
            background = Ui.oval(Ui.color(this@AiAssistantActivity, R.color.accent))
            contentDescription = "发送"
            isClickable = true
            setOnClickListener { sendCurrent() }
            pressFeedback(0.92f)
        }
        bar.addView(send, LinearLayout.LayoutParams(sdpI(42f), sdpI(42f)).apply {
            leftMargin = sdpI(10f)
        })
        return bar
    }

    // ------------------------------------------------------------ 对话逻辑

    private fun updateSendState() {
        if (!::send.isInitialized) return
        val can = input.text?.isNotBlank() == true && !thinking
        send.isEnabled = can
        send.alpha = if (can) 1f else 0.35f
    }

    private fun sendCurrent() {
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || thinking) return
        input.setText("")
        sendText(text)
    }

    private fun sendText(text: String) {
        if (thinking) return
        // 发出第一条消息，聊天框才出现（淡入 + 轻微上移）
        showChatArea()

        addUserBubble(text)
        scrollToBottom()
        history.add(AiAssistant.Message("user", text))

        thinking = true
        updateSendState()

        // 助手占位：先「正在思考...」，首个正文片段到达后原地替换为回复
        val tv = addAssistantRow()
        tv.text = "正在思考..."
        tv.setTextColor(Ui.color(this, R.color.ink_3))
        thinkView = tv
        thinkStep = 1
        handler.postDelayed(thinkTick, 340L)
        scrollToBottom()

        val id = ++sendId

        // 没配 Key：直接走本机规则，保留原打字机节奏
        if (!AiAssistant.isConfigured) {
            val wait = 850L + (text.length * 10L).coerceAtMost(600L)
            handler.postDelayed({
                if (id != sendId) return@postDelayed
                stopThinking(tv)
                val reply = AiAssistant.localReply(this, text)
                tv.setTextColor(Pal.ink(this))
                streamInto(tv, reply, id)
            }, wait)
            return
        }

        activeStream?.cancel()
        activeStream = AiAssistant.stream(
            ctx = applicationContext,
            history = history.dropLast(1),
            prompt = text,
            onDelta = { chunk -> handler.post { if (id == sendId) onRemoteDelta(tv, chunk) } },
            onDone = { full -> handler.post { if (id == sendId) onRemoteDone(tv, full, text) } },
            onError = { reason -> handler.post { if (id == sendId) onRemoteError(tv, text, reason) } },
        )
    }

    private fun stopThinking(tv: TextView?) {
        handler.removeCallbacks(thinkTick)
        if (thinkView === tv) thinkView = null
    }

    /** DeepSeek 流式正文片段：第一段到达时把「正在思考...」换成正文，之后直接追加 */
    private fun onRemoteDelta(tv: TextView, chunk: String) {
        if (thinkView === tv) {
            stopThinking(tv)
            tv.text = ""
            tv.setTextColor(Pal.ink(this))
        }
        if (chunk.isNotEmpty()) {
            tv.append(chunk)
            scrollToBottom()
        }
    }

    private fun onRemoteDone(tv: TextView, full: String, prompt: String) {
        val stillThinking = thinkView === tv
        if (stillThinking) stopThinking(tv)
        val shown = tv.text?.toString().orEmpty()
        val finalText = if (stillThinking) full else shown
        if (finalText.isBlank()) {
            onRemoteError(tv, prompt, "空回复")
            return
        }
        tv.text = finalText
        tv.setTextColor(Pal.ink(this))
        activeStream = null
        thinking = false
        history.add(AiAssistant.Message("assistant", finalText))
        updateSendState()
        scrollToBottom()
    }

    /** 联网失败 / 空回复：不把错误甩给用户，改用本机数据回答，并在开头注明 */
    private fun onRemoteError(tv: TextView, prompt: String, @Suppress("UNUSED_PARAMETER") reason: String) {
        stopThinking(tv)
        activeStream = null
        thinking = false
        val fallback = AiAssistant.localReply(this, prompt)
        val text = "（联网失败，先用本机数据回答）\n$fallback"
        tv.setTextColor(Pal.ink(this))
        tv.text = text
        history.add(AiAssistant.Message("assistant", text))
        updateSendState()
        scrollToBottom()
    }

    /** 本地规则回复：2 字一跳的逐字输出，观感接近流式返回；结束后才解锁发送 */
    private fun streamInto(tv: TextView, full: String, id: Int) {
        tv.text = ""
        val step = object : Runnable {
            override fun run() {
                if (id != sendId) return
                val shown = tv.text?.length ?: 0
                val next = (shown + 2).coerceAtMost(full.length)
                tv.text = full.substring(0, next)
                scrollToBottom()
                if (next < full.length) {
                    handler.postDelayed(this, 16L)
                } else {
                    typingTasks.remove(this)
                    thinking = false
                    history.add(AiAssistant.Message("assistant", full))
                    updateSendState()
                }
            }
        }
        typingTasks.add(step)
        handler.post(step)
    }

    private fun addUserBubble(text: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val bubble = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Pal.ink(this@AiAssistantActivity))
            setLineSpacing(0f, 1.4f)
            setPadding(sdpI(14f), sdpI(10f), sdpI(14f), sdpI(10f))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            background = bubbleBackground()
        }
        row.addView(bubble, LinearLayout.LayoutParams(WC, WC))
        messagesBox.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(18f) })
    }

    /** 用户气泡：暖色（亮色 tint_clay_bg / 暗色 card_2），右下角收一个 6dp 的小角 */
    private fun bubbleBackground(): GradientDrawable {
        val r = dpF(this, 19f)
        val s = dpF(this, 6f)
        val color = if (dark) {
            Ui.color(this, R.color.card_2)
        } else {
            Ui.color(this, R.color.tint_clay_bg)
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, s, s, r, r)
            setColor(color)
        }
    }

    /** 助手头像 + 文本行：文本列返回给调用方（思考中 / 逐字输出都改这一个 TextView） */
    private fun addAssistantRow(): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        row.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_ai_sparkle)
        }, LinearLayout.LayoutParams(sdpI(18f), sdpI(18f)).apply { topMargin = sdpI(3f) })

        val tv = TextView(this).apply {
            textSize = 15f
            setTextColor(Pal.ink(this@AiAssistantActivity))
            setLineSpacing(0f, 1.55f)
        }
        row.addView(tv, LinearLayout.LayoutParams(0, WC, 1f).apply { leftMargin = sdpI(10f) })
        messagesBox.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(20f) })
        return tv
    }

    private fun scrollToBottom() {
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun resetChat() {
        sendId++
        activeStream?.cancel()
        activeStream = null
        handler.removeCallbacksAndMessages(null)
        typingTasks.clear()
        thinking = false
        thinkView = null
        history.clear()
        messagesBox.removeAllViews()
        // 回到初始态：底纹退回半透明、聊天框收起，只剩跑马灯 + 输入条
        backdrop.animate().cancel()
        backdrop.animate().alpha(PENDING_ALPHA).setDuration(260L).start()
        scroll.animate().cancel()
        scroll.visibility = View.GONE
        scroll.alpha = 0f
        scroll.translationY = 0f
        input.setText("")
        updateSendState()
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        // 进入是原地淡入 + 边框从四周显现，退出对称地原地淡出
        overridePendingTransition(0, R.anim.ai_fade_out)
    }

    override fun onDestroy() {
        sendId++
        activeStream?.cancel()
        activeStream = null
        handler.removeCallbacksAndMessages(null)
        typingTasks.clear()
        super.onDestroy()
    }
}

/**
 * 只让 placeholder（「发消息…」）用中宋体的 EditText。
 *
 * 系统 EditText 的 hint 会跟着控件 typeface 走，没法只给 hint 换字体；
 * 这里把系统 hint 置空，空内容时用华文中宋自绘在同样的位置，输入正文仍是无衬线。
 */
private class SerifHintEditText(
    context: Context,
    private val hintText: String,
    private val hintFace: Typeface,
) : EditText(context) {

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        hint = ""
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!text.isNullOrEmpty()) return
        hintPaint.typeface = hintFace
        hintPaint.textSize = textSize
        hintPaint.color = currentHintTextColor
        val fm = hintPaint.fontMetrics
        val boxH = height - paddingTop - paddingBottom
        val baseline = paddingTop + (boxH - (fm.descent - fm.ascent)) / 2f - fm.ascent
        canvas.drawText(hintText, paddingLeft.toFloat(), baseline, hintPaint)
    }
}

private const val MP = -1
private const val WC = -2

/** 发出消息前的底纹透明度：半透明，透出底下的首页 */
private const val PENDING_ALPHA = 0.42f
