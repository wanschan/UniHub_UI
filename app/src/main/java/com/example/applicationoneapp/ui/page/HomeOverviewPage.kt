package com.example.applicationoneapp.ui.page

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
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
import com.example.applicationoneapp.ui.widget.PageBackdrop
import com.example.applicationoneapp.ui.widget.ToolVisuals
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
        }
        column.addView(countdownView)

        // 2) 副标题：课程名 · 截止时间（跟大字一起居中）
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
    private fun headline(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 30f
        gravity = Gravity.CENTER
        typeface = Fonts.display(context, bold = true)
        setTextColor(Pal.ink(context))
        includeFontPadding = false
        setLineSpacing(0f, 1.14f)
        maxLines = 2
    }

    // ------------------------------------------------------------ 最近要上的课

    private fun courseRail(): View {
        val upcoming = runCatching { TimetableStore.upcoming(context, limit = 4) }
            .getOrElse { emptyList() }

        val rail = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        if (upcoming.isEmpty()) {
            rail.addView(emptyCourseCard())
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

        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            // 上下留 4dp：卡片 elevation 的投影不被滚动容器裁掉
            setPadding(0, dp(4f), 0, dp(4f))
            addView(rail, FrameLayout.LayoutParams(WC, WC))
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
