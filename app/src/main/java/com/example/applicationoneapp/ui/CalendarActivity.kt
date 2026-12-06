package com.example.applicationoneapp.ui

import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.util.Calendar
import java.util.Locale

/** 校历：教学周进度 + 当月日历 + 学期关键节点 */
class CalendarActivity : BasePageActivity() {

    /** 第 1 教学周的周一 */
    private val termStart: Calendar = Calendar.getInstance().apply {
        set(2026, Calendar.SEPTEMBER, 7, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private val totalWeeks = 20

    private val holidays = mapOf(
        10 to listOf(1, 2, 3, 4, 5, 6, 7),
        11 to emptyList(),
        12 to listOf(25),
        1 to listOf(1),
    )

    private val milestones = listOf(
        "9 月 7 日" to "开学 · 第 1 教学周",
        "10 月 1–7 日" to "国庆假期",
        "11 月 9–13 日" to "期中教学检查",
        "12 月 12 日" to "全国大学英语四六级",
        "1 月 4–15 日" to "期末考试周",
        "1 月 18 日" to "寒假开始",
    )

    private val monthNames = arrayOf(
        "1 月", "2 月", "3 月", "4 月", "5 月", "6 月",
        "7 月", "8 月", "9 月", "10 月", "11 月", "12 月",
    )

    private lateinit var monthTitle: TextView
    private lateinit var gridBox: LinearLayout
    private var shownMonth: Calendar = Calendar.getInstance()

    override fun pageTitle() = "校历"

    override fun pageSubtitle() = "2026-2027 学年第一学期 · 共 $totalWeeks 教学周"

    override fun buildContent(container: LinearLayout) {
        shownMonth = Calendar.getInstance()
        container.addView(buildWeekCard(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildMonthCard(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(16f) })
        container.addView(buildLegend(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(14f) })

        container.addView(sectionLabel("学期节点"))
        container.addView(buildMilestones(), LinearLayout.LayoutParams(MP, WC))
    }

    // ------------------------------------------------------------ 教学周

    private fun currentWeek(): Int {
        val now = Calendar.getInstance()
        val diff = (now.timeInMillis - termStart.timeInMillis) / (24L * 3600 * 1000)
        return (diff / 7).toInt() + 1
    }

    private fun buildWeekCard(): View {
        val week = currentWeek().coerceIn(0, totalWeeks)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@CalendarActivity, 0xFF15171C.toInt(), 20f)
        }

        card.addView(TextView(this).apply {
            text = "TEACHING WEEK"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, sdpI(6f), 0, 0)
        }
        card.addView(row, LinearLayout.LayoutParams(MP, WC))

        row.addView(TextView(this).apply {
            text = week.coerceAtLeast(1).toString()
            textSize = 40f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
        })
        row.addView(TextView(this).apply {
            text = " / $totalWeeks 周"
            mono(13f, 0x99FFFFFF.toInt())
            setPadding(0, 0, 0, sdpI(7f))
        })

        // 进度条
        val track = LinearLayout(this).apply {
            background = Ui.rounded(this@CalendarActivity, 0x33FFFFFF.toInt(), 999f)
        }
        card.addView(track, LinearLayout.LayoutParams(MP, sdpI(6f)).apply { topMargin = sdpI(14f) })

        val fill = View(this).apply {
            background = Ui.rounded(this@CalendarActivity, 0xFFFFFFFF.toInt(), 999f)
        }
        track.addView(fill, LinearLayout.LayoutParams(0, sdpI(6f)).apply {
            weight = (week.toFloat() / totalWeeks).coerceIn(0.02f, 1f)
        })

        card.addView(TextView(this).apply {
            text = "距期末考试周还有 ${(totalWeeks - week).coerceAtLeast(0)} 周 · 寒假 1 月 18 日开始"
            mono(10.5f, 0x99FFFFFF.toInt())
            setPadding(0, sdpI(12f), 0, 0)
        })
        return card
    }

    // ------------------------------------------------------------ 月历

    private fun buildMonthCard(): View {
        val card = card().apply { setPadding(sdpI(14f), sdpI(14f), sdpI(14f), sdpI(12f)) }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(head, LinearLayout.LayoutParams(MP, WC))

        monthTitle = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@CalendarActivity))
        }
        head.addView(monthTitle, LinearLayout.LayoutParams(0, WC, 1f))

        head.addView(navButton("‹") { shiftMonth(-1) })
        head.addView(navButton("›") { shiftMonth(1) }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = sdpI(8f)
        })

        // 星期表头
        val week = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(12f), 0, sdpI(4f))
        }
        card.addView(week, LinearLayout.LayoutParams(MP, WC))
        listOf("一", "二", "三", "四", "五", "六", "日").forEachIndexed { i, label ->
            week.addView(TextView(this).apply {
                text = label
                mono(10.5f, if (i >= 5) Pal.ink4(this@CalendarActivity) else Pal.ink3(this@CalendarActivity))
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, WC, 1f))
        }

        gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(gridBox, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(4f) })

        renderMonth()
        return card
    }

    private fun navButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@CalendarActivity))
            background = Ui.rounded(
                this@CalendarActivity, Color.TRANSPARENT, 999f,
                1.4f, Pal.line(this@CalendarActivity), withStroke = true,
            )
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.9f)
            layoutParams = LinearLayout.LayoutParams(sdpI(32f), sdpI(32f))
        }

    private fun shiftMonth(delta: Int) {
        shownMonth = (shownMonth.clone() as Calendar).apply { add(Calendar.MONTH, delta) }
        renderMonth()
    }

    private fun renderMonth() {
        monthTitle.text = "${shownMonth.get(Calendar.YEAR)} 年 ${monthNames[shownMonth.get(Calendar.MONTH)]}"
        gridBox.removeAllViews()

        val first = (shownMonth.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
        }
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val leading = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7

        val today = Calendar.getInstance()
        val isThisMonth = today.get(Calendar.YEAR) == first.get(Calendar.YEAR) &&
            today.get(Calendar.MONTH) == first.get(Calendar.MONTH)

        var day = 1
        var row = 0
        while (day <= daysInMonth) {
            val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            gridBox.addView(rowView, LinearLayout.LayoutParams(MP, WC))

            for (col in 0 until 7) {
                val cellIndex = row * 7 + col
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                }
                rowView.addView(cell, LinearLayout.LayoutParams(0, sdpI(42f), 1f))

                if (cellIndex < leading || day > daysInMonth) continue

                val d = day
                val isToday = isThisMonth && today.get(Calendar.DAY_OF_MONTH) == d
                val isHoliday = holidays[first.get(Calendar.MONTH) + 1]?.contains(d) == true

                val label = TextView(this).apply {
                    text = d.toString()
                    mono(12.5f, if (isToday) Pal.onInk(this@CalendarActivity) else Pal.ink(this@CalendarActivity))
                    gravity = Gravity.CENTER
                    if (isToday) {
                        background = Ui.oval(Pal.ink(this@CalendarActivity))
                    }
                }
                cell.addView(label, LinearLayout.LayoutParams(sdpI(30f), sdpI(30f)))

                if (isHoliday) {
                    cell.addView(View(this).apply {
                        background = Ui.oval(Pal.accent(this@CalendarActivity))
                    }, LinearLayout.LayoutParams(sdpI(4f), sdpI(4f)).apply { topMargin = sdpI(2f) })
                }

                cell.isClickable = true
                cell.setOnClickListener {
                    toast("${first.get(Calendar.MONTH) + 1} 月 $d 日 · 第 ${weekOf(first, d)} 教学周")
                }
                day++
            }
            row++
        }
    }

    private fun weekOf(monthFirst: Calendar, day: Int): Int {
        val c = (monthFirst.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, day) }
        val diff = (c.timeInMillis - termStart.timeInMillis) / (24L * 3600 * 1000)
        return ((diff / 7).toInt() + 1).coerceAtLeast(1)
    }

    private fun buildLegend(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("今天" to Pal.ink(this), "假期" to Pal.accent(this)).forEachIndexed { index, (label, color) ->
            row.addView(View(this).apply {
                background = Ui.oval(color)
            }, LinearLayout.LayoutParams(sdpI(7f), sdpI(7f)).apply {
                if (index > 0) leftMargin = sdpI(16f)
            })
            row.addView(TextView(this).apply {
                text = label
                mono(10.5f, Pal.ink3(this@CalendarActivity))
                setPadding(sdpI(5f), 0, 0, 0)
            })
        }
        return row
    }

    private fun buildMilestones(): View {
        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        milestones.forEachIndexed { index, (dateText, title) ->
            if (index > 0) box.addView(hairline())
            box.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, sdpI(13f), 0, sdpI(13f))
                    addView(TextView(this@CalendarActivity).apply {
                        text = dateText
                        mono(11.5f, Pal.ink3(this@CalendarActivity))
                    }, LinearLayout.LayoutParams(sdpI(96f), WC))
                    addView(TextView(this@CalendarActivity).apply {
                        text = title
                        textSize = 14f
                        setTextColor(Pal.ink(this@CalendarActivity))
                    }, LinearLayout.LayoutParams(0, WC, 1f))
                },
                LinearLayout.LayoutParams(MP, WC)
            )
        }
        return box
    }
}

private const val MP = -1
private const val WC = -2
