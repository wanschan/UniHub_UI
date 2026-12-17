package com.example.applicationoneapp.ui.page

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Fonts
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.HomeGroups
import com.example.applicationoneapp.data.HomeworkStore
import com.example.applicationoneapp.data.Plugins
import com.example.applicationoneapp.data.TimetableStore
import com.example.applicationoneapp.ui.HomeworkActivity
import com.example.applicationoneapp.ui.widget.PageBackdrop
import com.example.applicationoneapp.ui.widget.ToolVisuals
import com.example.applicationoneapp.ui.widget.aiEntryButton
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 首页总览：在「首页」Tab 上再次点「首页」时叠在主页之上（底部导航条保持原样不动）。
 *
 * 信息层级：
 *  1. 最近一条作业 —— 「最近的作业」/「还有 X 天 Y 小时截止」两行华文中宋大字，水平居中
 *  2. 作业副标题 —— 课程名 · 截止时间
 *  3. 最近要上的课 —— 横向卡片（今日 / 明日 / 周X课程）
 *  4. 工具启动 —— 常驻「常用」入口 + 末尾「更多」（插件库）
 *
 * 不做校园卡余额 / 充值：本项目没有校园卡数据源，也没有充值链路。
 *
 * 内容整体在可视区（扣掉底部导航条）内垂直居中，不再顶在屏幕上方。
 */
class HomeOverviewPage(
    context: Context,
    private val onOpenItem: (String) -> Unit,
    private val onOpenMore: () -> Unit,
    private val onOpenAi: () -> Unit = {},
) : FrameLayout(context) {

    private val dark get() = ThemePrefs.isDark(context)

    /**
     * dp → px。本类是 View 不是 Context，`Context.sdpI` 扩展在这里没有隐式接收者，
     * 统一走这个入口，其余地方直接写 [dp]。
     */
    private fun dp(value: Float): Int = context.sdpI(value)

    private lateinit var column: LinearLayout
    private var countdownView: TextView? = null
    private var dueAt: Long = 0L

    /** 倒计时每 30 秒跟一次，页面隐藏时停 */
    private val ticker = object : Runnable {
        override fun run() {
            countdownView?.text = HomeworkStore.countdownText(dueAt)
            postDelayed(this, 30_000L)
        }
    }

    init {
        // 与主界面同一套底纹：本页盖在首页之上，底纹不能断
        background = PageBackdrop(context)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            // 底部让出悬浮导航条（56 + 底边距 14 + 呼吸 20），内容居中区不会压到它
            setPadding(0, 0, 0, dp(96f))
        }
        addView(scroll, LayoutParams(MP, MP))

        // fillViewport 保证 holder 至少有视口高，内容不足一屏时靠 gravity 垂直居中
        val holder = FrameLayout(context).apply { clipToPadding = false }
        scroll.addView(holder, LayoutParams(MP, MP))

        column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), 0, dp(22f), 0)
        }
        holder.addView(
            column,
            FrameLayout.LayoutParams(MP, WC).apply { gravity = Gravity.CENTER_VERTICAL },
        )

        buildContent()

        // 右上角 AI 助手入口：与首页本体的入口同款同位，总览层盖上来时也能一眼点到
        addView(aiEntryButton(context, onOpenAi), LayoutParams(dp(44f), dp(44f)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(44f)
            rightMargin = dp(20f)
        })
    }

    // ------------------------------------------------------------ 外部控制

    /** 显示时调用：重读作业 / 课表 / 常用并重画，然后启动倒计时 */
    fun onShow() {
        buildContent()
        removeCallbacks(ticker)
        postDelayed(ticker, 30_000L)
    }

    fun onHide() {
        removeCallbacks(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------ 页面内容

    private fun buildContent() {
        column.removeAllViews()

        // 远程插件的展示名缓存在 SP 里，先回填一次；否则常用格里的网页插件会显示成裸 id
        runCatching { Plugins.syncRemote(context) }

        val homework = HomeworkStore.nearest(context) ?: HomeworkStore.demo()

        // 1) 大字：水平居中
        column.addView(headline("最近的作业"))

        dueAt = homework.dueAt
        countdownView = headline(HomeworkStore.countdownText(dueAt)).apply {
            setPadding(0, dp(2f), 0, 0)
            isClickable = true
            setOnClickListener { openHomeworkPage() }
            pressFeedback(0.97f)
        }
        column.addView(countdownView)

        // 2) 副标题：课程名 · 截止时间（跟大字一起居中），点了也进作业清单
        column.addView(TextView(context).apply {
            text = "${homework.displayName} · ${HomeworkStore.dueText(homework.dueAt)}"
            textSize = 13f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Ui.color(context, R.color.ink_3))
            letterSpacing = 0.01f
            setPadding(0, dp(14f), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isClickable = true
            setOnClickListener { openHomeworkPage() }
        }, LinearLayout.LayoutParams(MP, WC))

        // 3) 最近要上的课
        column.addView(courseRail(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(24f) })

        // 4) 工具启动：常用 + 更多
        column.addView(TextView(context).apply {
            text = "工具启动"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink2(context))
            includeFontPadding = false
            setPadding(0, dp(30f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        column.addView(toolGrid(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(14f) })
    }

    /** 华文中宋大字，整行居中。字体缺失时 [Fonts] 已退回 serif，不会变方框 */
    private fun headline(text: String): TextView = TextView(context).apply {        this.text = text
        textSize = 30f
        gravity = Gravity.CENTER
        typeface = Fonts.display(context, bold = true)
        setTextColor(Pal.ink(context))
        includeFontPadding = false
        setLineSpacing(0f, 1.14f)
        maxLines = 2
    }

    /** 「最近的作业」大字点进去：作业清单页（导入 / 跳学习通作答都在那里） */
    private fun openHomeworkPage() {
        runCatching {
            context.startActivity(Intent(context, HomeworkActivity::class.java))
            (context as? android.app.Activity)?.overridePendingTransition(R.anim.route_in, R.anim.route_out)
        }
    }

    // ------------------------------------------------------------ 最近要上的课

    private fun courseRail(): View {
        val upcoming = runCatching { TimetableStore.upcoming(context, limit = 4) }
            .getOrElse { emptyList() }

        val rail = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (upcoming.isEmpty()) {
            rail.addView(emptyCourseCard(), LinearLayout.LayoutParams(dp(260f), WC))
        } else {
            upcoming.forEachIndexed { index, item ->
                rail.addView(
                    courseCard(item),
                    LinearLayout.LayoutParams(dp(198f), WC).apply {
                        if (index > 0) leftMargin = dp(10f)
                    },
                )
            }
        }

        return SnapRail(context).apply {
            addView(rail, FrameLayout.LayoutParams(WC, WC))
            // 内容建好后立刻算一次左右内边距，首帧就居中，不用等滑动
            post { centerFirstCard() }
        }
    }

    /**
     * 卡片横向轨道：首张居中，滑动停止后自动吸附到最近一张的正中。
     *
     * 做法是「左右内边距 = (视口宽 - 卡片宽) / 2」——首张与末张都能停在正中，
     * 滚动范围恰好是 `内容宽 - 卡片宽`。吸附不依赖 RecyclerView，
     * 用「滚动静默 140ms」判停，fling 结束时同样会触发。
     */
    private class SnapRail(context: Context) : HorizontalScrollView(context) {

        private val handler = android.os.Handler(android.os.Looper.getMainLooper())
        private val snapper = Runnable { snapToNearest() }

        private var touching = false
        private var settling = false
        private var settleTarget = 0
        private var sideInset = 0

        init {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            // 上下留 4dp：卡片 elevation 的投影不被滚动容器裁掉；左右由 centerFirstCard() 算
            clipToPadding = false
            setPadding(0, dp(4f), 0, dp(4f))
        }

        private fun dp(v: Float): Int = context.sdpI(v)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (!applyInsets(w)) {
                // 子 View 还没量出宽度（首帧），下一帧再算
                post { applyInsets(w) }
            }
        }

        /** 按首张卡片宽度重设左右内边距；返回是否成功（子 View 宽度未知时失败） */
        private fun applyInsets(width: Int = this.width): Boolean {
            if (width <= 0) return false
            val inner = getChildAt(0) as? ViewGroup ?: return false
            if (inner.childCount == 0) return false
            val firstWidth = inner.getChildAt(0).width
            if (firstWidth <= 0) return false
            val inset = ((width - firstWidth) / 2f).toInt().coerceAtLeast(0)
            if (inset != sideInset) {
                sideInset = inset
                setPadding(inset, dp(4f), inset, dp(4f))
            }
            return true
        }

        /** 内容重建后调用：重算内边距并把首张摆到正中 */
        fun centerFirstCard() {
            applyInsets()
            handler.removeCallbacks(snapper)
            if (scrollX != 0) scrollTo(0, 0)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true
                    settling = false
                    handler.removeCallbacks(snapper)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    scheduleSnap()
                }
            }
            return super.onTouchEvent(ev)
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            if (settling) {
                // 吸附动画已经落到目标位置：立刻放开标记，不用等超时
                if (l == settleTarget) settling = false
                return
            }
            // 手指离开后的惯性滚动也走这条：静默 140ms 即视为停下
            if (!touching) scheduleSnap()
        }

        private fun scheduleSnap() {
            handler.removeCallbacks(snapper)
            handler.postDelayed(snapper, 140L)
        }

        private fun snapToNearest() {
            val inner = getChildAt(0) as? ViewGroup ?: return
            if (inner.childCount == 0 || width <= 0) return
            if (!applyInsets()) return

            val center = width / 2f
            var target = scrollX
            var best = Float.MAX_VALUE
            for (i in 0 until inner.childCount) {
                val card = inner.getChildAt(i)
                if (card.width <= 0) continue
                // card.left 是相对内容容器的坐标；scrollX 的原点还在 paddingLeft 之前。
                // 漏掉左内边距，算出的目标 scrollX 会小 (视口宽 - 卡片宽) / 2，
                // 卡片就停在中央偏右，左边还露出上一张的半张。
                val want = (paddingLeft + card.left + card.width / 2f - center).toInt()
                val dist = kotlin.math.abs(want - scrollX).toFloat()
                if (dist < best) {
                    best = dist
                    target = want
                }
            }
            val maxScroll = (inner.width + paddingLeft + paddingRight - width).coerceAtLeast(0)
            target = target.coerceIn(0, maxScroll)
            if (kotlin.math.abs(target - scrollX) <= 2) return

            settleTarget = target
            settling = true
            smoothScrollTo(target, 0)
            // 兜底：动画被系统打断 / 目标被 clamp 时，700ms 后强制放开标记
            postDelayed({ settling = false }, 700L)
        }

        override fun onDetachedFromWindow() {
            handler.removeCallbacks(snapper)
            super.onDetachedFromWindow()
        }
    }

    private fun courseCard(item: TimetableStore.Upcoming): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15f), dp(13f), dp(15f), dp(15f))
            background = cardBackground()
            elevation = if (dark) 0f else Ui.dpF(context, 2.5f)
        }

        card.addView(TextView(context).apply {
            text = item.dayLabel
            textSize = 10f
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Ui.color(context, R.color.tint_purple_fg))
            background = Ui.rounded(context, Ui.color(context, R.color.tint_purple_bg), 8f)
            setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
        }, LinearLayout.LayoutParams(WC, WC))

        card.addView(TextView(context).apply {
            text = item.course.name
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(context))
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(11f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        val place = item.course.place.trim()
        card.addView(TextView(context).apply {
            text = if (place.isEmpty()) "第 ${item.course.start} 节起" else "第 ${item.course.start} 节起 · $place"
            mono(11f)
            setTextColor(Ui.color(context, R.color.ink_3))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(6f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        return card
    }

    private fun emptyCourseCard(): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(18f))
            background = cardBackground()
        }
        card.addView(TextView(context).apply {
            text = "还没有课表"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(context))
            includeFontPadding = false
        })
        card.addView(TextView(context).apply {
            text = "课表页导入后，这里显示最近要上的课"
            mono(11f)
            setTextColor(Ui.color(context, R.color.ink_3))
            setPadding(0, dp(7f), 0, 0)
        })
        return card
    }

    // ------------------------------------------------------------ 工具启动

    private fun toolGrid(): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        val favorites = runCatching { HomeGroups.favorites(context) }.getOrElse { emptyList() }
        val cells = ArrayList<String>(favorites.size + 1)
        cells.addAll(favorites)
        cells.add(CELL_MORE)

        if (favorites.isEmpty()) {
            box.addView(TextView(context).apply {
                text = "常用为空 · 首页长按任意功能可设为常用"
                textSize = 12f
                setTextColor(Ui.color(context, R.color.ink_4))
                includeFontPadding = false
            }, LinearLayout.LayoutParams(MP, WC))
        }

        var row: LinearLayout? = null
        cells.forEachIndexed { index, id ->
            if (index % COLUMNS == 0) {
                row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                box.addView(row, LinearLayout.LayoutParams(MP, WC).apply {
                    if (index > 0) topMargin = dp(18f)
                })
            }
            row?.addView(toolCell(id), LinearLayout.LayoutParams(0, WC, 1f))
        }
        return box
    }

    private fun toolCell(id: String): View {
        val isMore = id == CELL_MORE
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener { if (isMore) onOpenMore() else onOpenItem(id) }
            pressFeedback(0.94f)
        }

        val iconBox = FrameLayout(context)
        if (isMore) {
            iconBox.background = Ui.rounded(context, Ui.color(context, R.color.card_2), 13f)
            iconBox.addView(
                MoreGlyph(context),
                FrameLayout.LayoutParams(dp(22f), dp(22f)).apply { gravity = Gravity.CENTER },
            )
        } else {
            val tint = ToolVisuals.tint(context, id)
            iconBox.background = Ui.rounded(context, Ui.color(context, tint.first), 13f)
            iconBox.addView(ImageView(context).apply {
                setImageResource(ToolVisuals.iconRes(context, id))
                setColorFilter(Ui.color(context, tint.second), android.graphics.PorterDuff.Mode.SRC_IN)
            }, FrameLayout.LayoutParams(WC, WC).apply { gravity = Gravity.CENTER })
        }
        cell.addView(iconBox, LinearLayout.LayoutParams(dp(48f), dp(48f)))

        cell.addView(TextView(context).apply {
            text = if (isMore) "更多" else ToolVisuals.title(id)
            textSize = 12f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Ui.color(context, R.color.ink_2))
            setPadding(0, dp(9f), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(MP, WC))

        return cell
    }

    /** 卡片底：亮色纯白 + 投影，暗色卡片色 + 细描边（不用投影） */
    private fun cardBackground(): android.graphics.drawable.Drawable =
        if (dark) {
            Ui.rounded(context, Ui.color(context, R.color.card), 18f, 1f, Ui.color(context, R.color.hairline_2))
        } else {
            Ui.rounded(context, Color.WHITE, 18f)
        }

    /** 「更多」的 2×2 方块图标：不用第三方图标，四个圆角方块画出来最稳 */
    private class MoreGlyph(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ui.color(context, R.color.ink_2)
        }

        override fun onDraw(canvas: Canvas) {
            val size = minOf(width, height).toFloat()
            if (size <= 0f) return
            val gap = size * 0.16f
            val cell = (size - gap) / 2f
            val radius = cell * 0.3f
            for (row in 0..1) {
                for (col in 0..1) {
                    val left = col * (cell + gap)
                    val top = row * (cell + gap)
                    canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, paint)
                }
            }
        }
    }

    private companion object {
        const val COLUMNS = 4
        const val CELL_MORE = "__more__"
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
