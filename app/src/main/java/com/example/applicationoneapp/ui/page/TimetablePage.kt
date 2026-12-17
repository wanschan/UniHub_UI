package com.example.applicationoneapp.ui.page

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.data.TimetableParser
import com.example.applicationoneapp.data.TimetableStore
import com.example.applicationoneapp.data.TimetableStore.CourseItem
import com.example.applicationoneapp.ui.BrowserActivity
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.buildTodayHead
import com.example.applicationoneapp.ui.widget.todayText
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.common.Ui
import android.widget.Toast

/** 课程表：左侧节次时间轴 + 7 天网格，数据来自 [TimetableStore]（教务系统导入，可长按清空） */
@SuppressLint("ViewConstructor")
class TimetablePage(
    context: Context,
    private val toast: (String) -> Unit,
) : PageShell(context) {

    private var courses: List<CourseItem> = TimetableStore.load(context)

    /** 上次渲染时的数据版本（导入时间戳），用来判断要不要重画 */
    private var stamp: Long = TimetableStore.updatedAt(context)

    /** 当前正在看的那一周 */
    private var currentWeek: Int = TimetableStore.currentWeek(context)

    /** 周数条的中间文字（「第 X 周」），切换周数时同步刷新 */
    private var weekLabel: TextView? = null

    /** 「正在上课 / 即将上课」状态板块：长按可在最下面 ↔ 最上面之间切换 */
    private var statusOnTop = false

    companion object {
        /** 华文中宋统一走 [com.example.applicationoneapp.common.Fonts]，全进程只加载一份 */
        fun loadZhongSong(ctx: Context): Typeface? =
            com.example.applicationoneapp.common.Fonts.zhongsong(ctx)
    }

    private val cellH: Int get() = context.sdpI(64f)

    /**
     * 要画几节。
     *
     * 默认 8 节（上午 4 + 下午 4），有晚上课就顺延到 12 节——
     * 正方那类系统的课表本来就有 9-12 节，写死 8 行会把晚上的课全丢掉。
     */
    private val periodCount: Int
        get() = maxOf(8, courses.maxOfOrNull { it.start + it.span - 1 } ?: 8)
            .coerceIn(8, TimetableParser.MAX_PERIOD)

    init {
        addHead(buildTodayHead(context, "Today", todayText()))
        setBodyPadding(10f, bottom = 24f, top = 8f)
        buildBody()
    }

    /** 导入回来 / 从设置页返回时重建网格 */
    fun reload() {
        courses = TimetableStore.load(context)
        stamp = TimetableStore.updatedAt(context)
        currentWeek = TimetableStore.currentWeek(context)
        bodyContent.removeAllViews()
        buildBody()
    }

    /** 切到某一周：只重建网格（保留页面滚动位置与表头） */
    private fun selectWeek(week: Int) {
        val w = week.coerceIn(1, TimetableStore.totalWeeks(context))
        currentWeek = w
        TimetableStore.setCurrentWeek(context, w)
        weekLabel?.text = "第 $w 周"
        bodyContent.removeAllViews()
        buildBody()
    }

    /** 只有数据真的变了才重建，避免每次 onResume 把滚动位置清掉 */
    fun reloadIfChanged() {
        if (TimetableStore.updatedAt(context) != stamp) reload()
    }

    private fun buildBody() {
        val ctx = context
        val root = bodyContent
        root.setPadding(0, ctx.sdpI(14f), 0, 0)

        val status = buildStatusCard()
        if (statusOnTop) {
            root.addView(status, LinearLayout.LayoutParams(MP, WC))
        }

        root.addView(buildSourceBar(), LinearLayout.LayoutParams(MP, WC))

        val weekdays = listOf("一", "二", "三", "四", "五", "六", "日")
        // 表头日期跟着「当前查看的那一周」走：设过开学日期就按校历推算，没设就以本周为锚
        val monday = TimetableStore.mondayOfWeek(ctx, currentWeek)
        val nums = (0..6).map { d ->
            (monday.clone() as java.util.Calendar)
                .apply { add(java.util.Calendar.DAY_OF_MONTH, d) }
                .get(java.util.Calendar.DAY_OF_MONTH)
        }
        val monthLabel = "${monday.get(java.util.Calendar.MONTH) + 1}\n月"
        // 今天星期几（0 = 周一 … 6 = 周日）；只有正在看本周时才高亮
        val todayIdx = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
        val today = if (sameDay(monday, TimetableStore.mondayThisWeek())) todayIdx else -1

        // ---- 表头
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, ctx.sdpI(12f), 0, ctx.sdpI(8f))
        }
        root.addView(header, LinearLayout.LayoutParams(MP, WC))

        val timeColW = ctx.sdpI(40f)
        header.addView(TextView(ctx).apply {
            text = monthLabel
            mono(Ui.Type.LABEL)
            gravity = Gravity.CENTER
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setLineSpacing(0f, 1.05f)
            setPadding(0, 0, 0, ctx.sdpI(4f))
        }, LinearLayout.LayoutParams(timeColW, WC))

        weekdays.forEachIndexed { i, wd ->
            val isToday = i == today
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            col.addView(TextView(ctx).apply {
                text = wd
                mono(Ui.Type.LABEL)
                if (isToday) typeface = Ui.MONO_BOLD
                setTextColor(if (isToday) Pal.ink(ctx) else Ui.color(ctx, R.color.ink_3))
            })
            col.addView(TextView(ctx).apply {
                text = nums[i].toString()
                mono(Ui.Type.BODY)
                if (isToday) typeface = Ui.MONO_BOLD
                setTextColor(if (isToday) Pal.ink(ctx) else Ui.color(ctx, R.color.ink_2))
                setPadding(0, ctx.sdpI(2f), 0, ctx.sdpI(4f))
            })
            header.addView(col, LinearLayout.LayoutParams(0, WC, 1f))
        }

        // ---- 时间轴 + 网格
        val bodyRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(bodyRow, LinearLayout.LayoutParams(MP, WC))

        val times = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        bodyRow.addView(times, LinearLayout.LayoutParams(timeColW, WC))
        // 时间轴用「上课时间设置」里的作息；没设过就是默认表（8:00 起、每节 50 分钟 + 10 分钟课间）
        val slots = (1..periodCount).map { i ->
            val s = TimetableStore.periodSlot(ctx, i)
            "${TimetableStore.formatHhmm(s.startMin)}\n${TimetableStore.formatHhmm(s.endMin)}"
        }
        slots.forEachIndexed { idx, range ->
            times.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(TextView(ctx).apply {
                    text = (idx + 1).toString()
                    mono(Ui.Type.LABEL)
                    setTextColor(Ui.color(ctx, R.color.ink_2))
                })
                addView(TextView(ctx).apply {
                    text = range
                    mono(Ui.Type.MICRO)
                    setTextColor(Ui.color(ctx, R.color.ink_4))
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.05f)
                })
            }, LinearLayout.LayoutParams(MP, cellH))
        }

        val gridWrap = FrameLayout(ctx)
        bodyRow.addView(gridWrap, LinearLayout.LayoutParams(0, WC, 1f))

        val gridCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        gridWrap.addView(gridCol, FrameLayout.LayoutParams(MP, WC))
        val lineColor = if (ThemePrefs.isDark(ctx)) {
            Ui.color(ctx, R.color.line)
        } else {
            (Ui.color(ctx, R.color.line) and 0x00FFFFFF) or 0x80000000.toInt()
        }
        repeat(periodCount) {
            gridCol.addView(GridRow(ctx, lineColor), LinearLayout.LayoutParams(MP, cellH))
        }

        // 只画当前周有课的课程；周次为空（无周次信息）视为全程上课
        val snapshot = courses.filter { TimetableStore.weekMatches(it.weeks, currentWeek) }
        gridWrap.post {
            val cellW = gridWrap.width / 7f
            // 同一格可能有多门课（正方把不同周次的课塞在一个单元格里），
            // 按「星期 + 起始节次」归组后竖着均分这块高度，不然会叠在一起只看见最后一门。
            val blocks = snapshot.withIndex().groupBy { "${it.value.day}-${it.value.start}" }
            blocks.values.forEach { group ->
                val head = group.first().value
                val holder = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val lp = FrameLayout.LayoutParams(
                    (cellW - ctx.sdpI(3f)).toInt(),
                    (cellH * head.span - ctx.sdpI(3f)).toInt(),
                )
                lp.leftMargin = ((head.day - 1) * cellW).toInt() + ctx.sdpI(1.5f)
                lp.topMargin = (head.start - 1) * cellH + ctx.sdpI(1.5f)
                gridWrap.addView(holder, lp)

                group.forEachIndexed { i, indexed ->
                    holder.addView(
                        courseCard(indexed.value, indexed.index, group.size > 1),
                        LinearLayout.LayoutParams(MP, 0, 1f).apply {
                            if (i > 0) topMargin = ctx.sdpI(2f)
                        },
                    )
                }
            }
        }

        // 上课时间（第几节 = 几点到几点）：入口放在周数条上面
        root.addView(buildPeriodBar(), LinearLayout.LayoutParams(MP, WC))

        // 周数条永远固定在课程表网格下方，不随状态板块移动
        root.addView(buildWeekBar(), LinearLayout.LayoutParams(MP, WC))
        if (!statusOnTop) {
            root.addView(status, LinearLayout.LayoutParams(MP, WC))
        }
    }

    /**
     * 「正在上课 / 即将上课」状态板块。
     *
     * 读取当天（今天）且当前周有课的课程，结合节次作息算出此刻状态：
     *  - 正在上课：大字「正在上课 · <课程名>」+ 小字「距下课还有 <N> 分钟」
     *  - 距上课 30 分钟内：大字「还有 <N> 分钟上 <课程名>」
     *  - 其余有课：大字「今天上午 / 下午 / 晚上 上 <课程名>」
     *  - 今天没课：小字「今日无课程」
     * 长按板块在「最下面 ↔ 最上面」之间切换。
     */
    private fun buildStatusCard(): View {
        val ctx = context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = null // 背景透明
            setPadding(ctx.sdpI(18f), ctx.sdpI(44f), ctx.sdpI(18f), ctx.sdpI(44f))
        }

        // 今天星期几：0 = 周一 … 6 = 周日（与表头高亮同一算法）
        val todayIdx = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
        val day = todayIdx + 1 // CourseItem.day：1 = 周一 … 7 = 周日
        val now = java.util.Calendar.getInstance()
        val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)

        // 今天 + 当前周有课的课程
        val todays = courses.filter { it.day == day && TimetableStore.weekMatches(it.weeks, currentWeek) }
            .sortedBy { it.start }

        fun timeRangeOf(course: CourseItem): Pair<Int, Int> {
            val startMin = periodStartMin(course.start)
            val endMin = periodEndMin(course.start + course.span - 1)
            return startMin to endMin
        }

        // 找正在进行的课：now 落在 [start, end) 内
        val ongoing = todays.firstOrNull { c ->
            val (s, e) = timeRangeOf(c)
            nowMin >= s && nowMin < e
        }
        // 找即将到来的课：now < start，取 start 最近的一门
        val upcoming = todays.firstOrNull { c ->
            nowMin < timeRangeOf(c).first
        }

        val zs = loadZhongSong(ctx)
        val title = TextView(ctx).apply {
            textSize = Ui.Type.SECTION
            typeface = zs ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(ctx))
            setLineSpacing(0f, 1.3f)
        }
        val sub = TextView(ctx).apply {
            textSize = Ui.Type.LABEL
            typeface = zs
            gravity = Gravity.CENTER
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(0, ctx.sdpI(6f), 0, 0)
        }
        card.addView(title, LinearLayout.LayoutParams(MP, WC))
        card.addView(sub, LinearLayout.LayoutParams(MP, WC))

        when {
            ongoing != null -> {
                val (_, e) = timeRangeOf(ongoing)
                val left = ((e - nowMin).coerceAtLeast(0))
                title.text = "正在上课 · ${ongoing.name}"
                sub.text = "距下课还有 $left 分钟"
                sub.visibility = View.VISIBLE
            }

            upcoming != null -> {
                val (s, _) = timeRangeOf(upcoming)
                val left = s - nowMin
                sub.visibility = View.GONE
                if (left <= 30) {
                    title.text = "还有 $left 分钟上 ${upcoming.name}"
                } else {
                    title.text = "${periodTag(upcoming.start)} 上 ${upcoming.name}"
                }
            }

            todays.isNotEmpty() -> {
                sub.visibility = View.GONE
                title.text = "${periodTag(todays.first().start)} 上 ${todays.first().name}"
            }

            else -> {
                title.visibility = View.GONE
                sub.text = "今日无课程"
                sub.visibility = View.VISIBLE
                sub.setPadding(0, 0, 0, 0)
            }
        }

        // 长按切换板块位置
        card.setOnLongClickListener {
            statusOnTop = !statusOnTop
            bodyContent.removeAllViews()
            buildBody()
            toast(if (statusOnTop) "状态已置顶" else "状态已移到底部")
            true
        }
        card.pressFeedback(0.98f)
        return card
    }

    /** 节次 → 开始分钟（当日 00:00 起），取「上课时间设置」里的作息 */
    private fun periodStartMin(period: Int): Int = TimetableStore.periodStartMin(context, period)

    /** 节次 → 结束分钟（该节下课时间） */
    private fun periodEndMin(period: Int): Int = TimetableStore.periodEndMin(context, period)

    /** 两个 Calendar 是否同一天 */
    private fun sameDay(a: java.util.Calendar, b: java.util.Calendar): Boolean =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)

    /** 按起始节次给出「上午 / 下午 / 晚上」标签 */
    private fun periodTag(period: Int): String = when {
        period <= 4 -> "今天上午"
        period <= 8 -> "今天下午"
        else -> "今天晚上"
    }

    /**
     * 周数切换条：左「◀」上一周、右「▶」下一周，中间「第 X 周 · N 门课」，
     * 点中间弹出周数设置面板（自定义当前周 / 总周数 / 开学日期）。
     */
    private fun buildWeekBar(): View {
        val ctx = context
        val total = TimetableStore.totalWeeks(ctx)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, ctx.sdpI(10f))
        }

        val visibleCount = courses.count { TimetableStore.weekMatches(it.weeks, currentWeek) }
        weekLabel = TextView(ctx).apply {
            text = "第 $currentWeek 周 · $visibleCount 门课"
            mono(Ui.Type.LABEL)
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(ctx))
            background = Ui.rounded(ctx, Pal.card(ctx), 999f)
            setPadding(ctx.sdpI(18f), ctx.sdpI(9f), ctx.sdpI(18f), ctx.sdpI(9f))
            isClickable = true
            setOnClickListener { openWeekSheet() }
            pressFeedback(0.96f)
        }

        fun arrow(label: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
            text = label
            textSize = Ui.Type.SECTION
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(ctx))
            background = Ui.rounded(ctx, Pal.card(ctx), 999f)
            setPadding(ctx.sdpI(14f), ctx.sdpI(9f), ctx.sdpI(14f), ctx.sdpI(9f))
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.9f)
        }

        val prev = arrow("◀") {
            if (currentWeek > 1) selectWeek(currentWeek - 1)
        }
        val next = arrow("▶") {
            if (currentWeek < total) selectWeek(currentWeek + 1)
        }

        row.addView(prev)
        row.addView(weekLabel!!, LinearLayout.LayoutParams(0, WC, 1f).apply {
            leftMargin = ctx.sdpI(10f)
            rightMargin = ctx.sdpI(10f)
        })
        row.addView(next)
        return row
    }

    /**
     * 上课时间条：显示当前作息跨度（第 1 节开始 – 最后一节结束），点开可逐节改起止。
     * 位置在周数切换条上面，改完立刻重画时间轴与状态卡。
     */
    private fun buildPeriodBar(): View {
        val ctx = context
        val slots = TimetableStore.periodSlots(ctx)
        val first = slots.first()
        val last = slots[(periodCount - 1).coerceIn(0, slots.lastIndex)]
        val span = "${TimetableStore.formatHhmm(first.startMin)} – ${TimetableStore.formatHhmm(last.endMin)}"

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(ctx, Pal.card(ctx), 16f)
            setPadding(ctx.sdpI(16f), ctx.sdpI(11f), ctx.sdpI(14f), ctx.sdpI(11f))
            isClickable = true
            setOnClickListener { openPeriodSheet() }
            pressFeedback(0.98f)
        }
        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(ctx).apply {
                text = "上课时间"
                mono(Ui.Type.LABEL)
                setTextColor(Pal.ink(ctx))
            })
            addView(TextView(ctx).apply {
                text = "$span · 共 $periodCount 节 · 点按改每节起止"
                mono(Ui.Type.MICRO)
                setTextColor(Ui.color(ctx, R.color.ink_4))
                setPadding(0, ctx.sdpI(4f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(TextView(ctx).apply {
            text = "调整"
            textSize = Ui.Type.LABEL
            setTextColor(Ui.color(ctx, R.color.ink_3))
        })
        return row
    }

    /**
     * 上课时间设置面板：逐节填 `HH:mm – HH:mm`。
     *
     * 校验分两层：单节「结束晚于开始」，整表「后一节不早于前一节结束」。
     * 任一条不通过就停在面板里提示，不写脏数据。
     */
    private fun openPeriodSheet() {
        val ctx = context
        val current = TimetableStore.periodSlots(ctx)
        val inputs = ArrayList<Pair<android.widget.EditText, android.widget.EditText>>(current.size)

        com.google.android.material.bottomsheet.BottomSheetDialog(ctx, R.style.SheetDialog).apply {
            val container = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.sdpI(20f), ctx.sdpI(10f), ctx.sdpI(20f), ctx.sdpI(28f))
            }
            container.addView(View(ctx).apply {
                background = Ui.rounded(ctx, Ui.color(ctx, R.color.ink_4), 4f)
            }, LinearLayout.LayoutParams(ctx.sdpI(40f), ctx.sdpI(4f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = ctx.sdpI(16f)
            })

            container.addView(TextView(ctx).apply {
                text = "上课时间"
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(ctx))
            })
            container.addView(TextView(ctx).apply {
                text = "按学校作息改每一节的起止，课表左侧时间轴和「正在上课」会同步"
                textSize = 13f
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(5f), 0, ctx.sdpI(16f))
            })

            fun timeInput(value: String) = android.widget.EditText(ctx).apply {
                setText(value)
                textSize = 15f
                maxLines = 1
                inputType = android.text.InputType.TYPE_CLASS_DATETIME
                setTextColor(Pal.ink(ctx))
                gravity = Gravity.CENTER
                setPadding(ctx.sdpI(6f), ctx.sdpI(9f), ctx.sdpI(6f), ctx.sdpI(9f))
                background = Ui.rounded(ctx, Pal.card(ctx), 12f)
            }

            current.forEachIndexed { i, slot ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, ctx.sdpI(5f), 0, ctx.sdpI(5f))
                }
                row.addView(TextView(ctx).apply {
                    text = "第 ${i + 1} 节"
                    textSize = 14.5f
                    setTextColor(Pal.ink(ctx))
                }, LinearLayout.LayoutParams(0, WC, 1f))

                val start = timeInput(TimetableStore.formatHhmm(slot.startMin))
                val end = timeInput(TimetableStore.formatHhmm(slot.endMin))
                row.addView(start, LinearLayout.LayoutParams(ctx.sdpI(72f), WC))
                row.addView(TextView(ctx).apply {
                    text = "–"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(Ui.color(ctx, R.color.ink_4))
                }, LinearLayout.LayoutParams(ctx.sdpI(20f), WC))
                row.addView(end, LinearLayout.LayoutParams(ctx.sdpI(72f), WC))

                inputs.add(start to end)
                container.addView(row)
            }

            container.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ctx.sdpI(18f), 0, ctx.sdpI(10f))
                addView(TextView(ctx).apply {
                    text = "恢复默认"
                    textSize = 14f
                    setTextColor(Ui.color(ctx, R.color.ink_3))
                    isClickable = true
                    setPadding(ctx.sdpI(4f), ctx.sdpI(6f), ctx.sdpI(4f), ctx.sdpI(6f))
                    setOnClickListener {
                        inputs.forEachIndexed { i, pair ->
                            val def = TimetableStore.defaultSlots()[i]
                            pair.first.setText(TimetableStore.formatHhmm(def.startMin))
                            pair.second.setText(TimetableStore.formatHhmm(def.endMin))
                        }
                    }
                })
            }, LinearLayout.LayoutParams(MP, WC))

            container.addView(TextView(ctx).apply {
                text = "确定"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(ctx))
                background = Ui.rounded(ctx, Pal.ink(ctx), 14f)
                isClickable = true
                setPadding(0, ctx.sdpI(14f), 0, ctx.sdpI(14f))
                setOnClickListener {
                    val parsed = ArrayList<TimetableStore.PeriodSlot>(inputs.size)
                    inputs.forEachIndexed { i, pair ->
                        val s = TimetableStore.parseHhmm(pair.first.text.toString())
                        val e = TimetableStore.parseHhmm(pair.second.text.toString())
                        if (s == null || e == null) {
                            toast("第 ${i + 1} 节格式不对，按 08:00 这样填")
                            return@setOnClickListener
                        }
                        if (e <= s) {
                            toast("第 ${i + 1} 节结束要晚于开始")
                            return@setOnClickListener
                        }
                        parsed.add(TimetableStore.PeriodSlot(s, e))
                    }
                    for (i in 1 until parsed.size) {
                        if (parsed[i].startMin < parsed[i - 1].endMin) {
                            toast("第 ${i + 1} 节和上一节时间重叠了")
                            return@setOnClickListener
                        }
                    }
                    TimetableStore.setPeriodSlots(ctx, parsed)
                    dismiss()
                    reload()
                    toast("上课时间已更新")
                }
                pressFeedback(0.98f)
            }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(4f) })

            val scroll = androidx.core.widget.NestedScrollView(ctx).apply {
                isFillViewport = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(container)
            }
            setContentView(scroll)
            setCanceledOnTouchOutside(true)
            show()
            behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            behavior.isDraggable = true
        }
    }

    /** 周数设置面板：调整当前周、总周数、开学日期（用于自动推算） */
    private fun openWeekSheet() {
        val ctx = context
        com.google.android.material.bottomsheet.BottomSheetDialog(ctx, R.style.SheetDialog).apply {
            val container = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.sdpI(20f), ctx.sdpI(10f), ctx.sdpI(20f), ctx.sdpI(28f))
            }
            container.addView(View(ctx).apply {
                background = Ui.rounded(ctx, Ui.color(ctx, R.color.ink_4), 4f)
            }, LinearLayout.LayoutParams(ctx.sdpI(40f), ctx.sdpI(4f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = ctx.sdpI(16f)
            })

            fun sectionLabel(text: String) = TextView(ctx).apply {
                this.text = text
                mono(10.5f)
                letterSpacing = 0.12f
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, 0, 0, ctx.sdpI(9f))
            }

            fun rowOf(label: String, input: android.widget.EditText) = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(ctx).apply {
                    text = label
                    textSize = 14.5f
                    setTextColor(Pal.ink(ctx))
                }, LinearLayout.LayoutParams(0, WC, 1f))
                addView(input, LinearLayout.LayoutParams(ctx.sdpI(120f), WC))
            }

            fun numberInput(hint: String): android.widget.EditText =
                android.widget.EditText(ctx).apply {
                    this.hint = hint
                    textSize = 15f
                    maxLines = 1
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setTextColor(Pal.ink(ctx))
                    setHintTextColor(Ui.color(ctx, R.color.ink_3))
                    gravity = Gravity.CENTER
                    setPadding(ctx.sdpI(10f), ctx.sdpI(9f), ctx.sdpI(10f), ctx.sdpI(9f))
                    background = Ui.rounded(ctx, Pal.card(ctx), 12f)
                }

            container.addView(TextView(ctx).apply {
                text = "周数设置"
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(ctx))
            })
            container.addView(TextView(ctx).apply {
                text = "课表会按周次显示对应课程，周数可自定义"
                textSize = 13f
                setTextColor(Ui.color(ctx, R.color.ink_3))
                setPadding(0, ctx.sdpI(5f), 0, ctx.sdpI(16f))
            })

            container.addView(sectionLabel("当前周"))
            val curInput = numberInput("${currentWeek}").apply { setText("$currentWeek") }
            container.addView(rowOf("当前是第几周", curInput))

            container.addView(sectionLabel("总周数").apply {
                setPadding(0, ctx.sdpI(18f), 0, ctx.sdpI(9f))
            })
            val totalInput = numberInput("${TimetableStore.totalWeeks(ctx)}")
                .apply { setText("${TimetableStore.totalWeeks(ctx)}") }
            container.addView(rowOf("本学期共几周", totalInput))

            container.addView(sectionLabel("开学日期").apply {
                setPadding(0, ctx.sdpI(18f), 0, ctx.sdpI(9f))
            })
            val dateInput = numberInput("开学那周的周一，如 2026-09-07").apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
                setText(TimetableStore.startDate(ctx))
            }
            container.addView(rowOf("开学日期（可选）", dateInput))

            container.addView(TextView(ctx).apply {
                text = "设了开学日期后，当前周会自动按日期推算；没设就手动选周。"
                textSize = 12f
                setTextColor(Ui.color(ctx, R.color.ink_4))
                setPadding(0, ctx.sdpI(10f), 0, ctx.sdpI(16f))
                setLineSpacing(0f, 1.5f)
            })

            container.addView(TextView(ctx).apply {
                text = "确定"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(ctx))
                background = Ui.rounded(ctx, Pal.ink(ctx), 14f)
                isClickable = true
                setPadding(0, ctx.sdpI(14f), 0, ctx.sdpI(14f))
                setOnClickListener {
                    val total = totalInput.text.toString().trim().toIntOrNull()
                        ?.coerceIn(1, 30) ?: TimetableStore.totalWeeks(ctx)
                    val cur = curInput.text.toString().trim().toIntOrNull()
                        ?.coerceIn(1, total) ?: currentWeek.coerceIn(1, total)
                    val date = dateInput.text.toString().trim()
                    TimetableStore.setTotalWeeks(ctx, total)
                    TimetableStore.setStartDate(ctx, date)
                    dismiss()
                    selectWeek(cur)
                    toast("已切换到第 $cur 周")
                }
                pressFeedback(0.98f)
            }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = ctx.sdpI(8f) })

            val scroll = androidx.core.widget.NestedScrollView(ctx).apply {
                isFillViewport = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(container)
            }
            setContentView(scroll)
            setCanceledOnTouchOutside(true)
            show()
            behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            behavior.isDraggable = true
        }
    }

    /** 数据来源条：左侧说明导入状态，右侧「导入课表」按钮（长按清空课表） */
    private fun buildSourceBar(): View {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        row.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(ctx).apply {
                text = TimetableStore.summary(ctx)
                mono(Ui.Type.LABEL)
                setTextColor(Pal.ink(ctx))
            })
            addView(TextView(ctx).apply {
                text = "共 ${courses.size} 门课 · 长按导入课表清空"
                mono(Ui.Type.MICRO)
                setTextColor(Ui.color(ctx, R.color.ink_4))
                setPadding(0, ctx.sdpI(4f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))

        val import = TextView(ctx).apply {
            text = "导入课表"
            textSize = Ui.Type.LABEL
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(ctx))
            background = Ui.rounded(ctx, Pal.ink(ctx), 999f)
            setPadding(ctx.sdpI(15f), ctx.sdpI(8f), ctx.sdpI(15f), ctx.sdpI(8f))
            isClickable = true
            setOnClickListener { openBrowser() }
            setOnLongClickListener {
                TimetableStore.clear(ctx)
                reload()
                toast("已清空课表")
                true
            }
            pressFeedback(0.94f)
        }
        row.addView(import)
        return row
    }

    private fun openBrowser() {
        val ctx = context
        if (ctx !is AppCompatActivity) {
            toast("请在主界面里打开浏览器")
            return
        }
        ctx.startActivity(Intent(ctx, BrowserActivity::class.java))
        ctx.overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    /**
     * @param compact 同一格有两门以上课、只分到半格高度时收紧排版（字号缩小、地点只留一行）
     */
    private fun courseCard(course: CourseItem, index: Int, compact: Boolean = false): View {
        val ctx = context
        val (bg, fg) = TimetableStore.colorOf(index)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ctx.sdpI(2f), ctx.sdpI(if (compact) 3f else 5f), ctx.sdpI(2f), ctx.sdpI(if (compact) 3f else 5f))
            background = Ui.rounded(ctx, Ui.color(ctx, bg), 9f)
            isClickable = true
            setOnClickListener {
                val extra = if (course.weeks.isBlank()) "" else " · ${course.weeks}"
                toast("${course.name} · ${course.place}$extra")
            }
            pressFeedback(0.97f)
        }
        card.addView(TextView(ctx).apply {
            text = course.name
            textSize = if (compact) Ui.Type.MICRO else Ui.Type.CAPTION
            setTextColor(Ui.color(ctx, fg))
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = if (compact) 3 else 5
            setLineSpacing(0f, 1.26f)
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(WC, 0, 1f).apply { gravity = Gravity.CENTER })
        if (!compact) {
            card.addView(TextView(ctx).apply {
                text = "★"
                textSize = Ui.Type.MICRO
                setTextColor(Ui.color(ctx, fg))
                alpha = 0.6f
                gravity = Gravity.CENTER
                setPadding(0, ctx.sdpI(2f), 0, 0)
            })
        }
        card.addView(TextView(ctx).apply {
            text = course.place
            textSize = Ui.Type.MICRO
            setTextColor(Ui.color(ctx, fg))
            alpha = 0.78f
            gravity = Gravity.CENTER
            maxLines = if (compact) 1 else 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        return card
    }

    private class GridRow(context: Context, private val lineColor: Int) : LinearLayout(context) {
        private val paint = Paint().apply { strokeWidth = 1f; color = lineColor }

        init {
            setWillNotDraw(false)
            orientation = HORIZONTAL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            paint.color = lineColor
            canvas.drawLine(0f, height - 1f, width.toFloat(), height - 1f, paint)
        }
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
