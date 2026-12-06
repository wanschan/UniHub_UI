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
import androidx.appcompat.widget.AppCompatTextView
import java.util.Locale

/** 成绩单：绩点总览 + 按学期筛选的成绩明细 */
class GradesActivity : BasePageActivity() {

    private data class Grade(
        val term: String,
        val name: String,
        val credit: Double,
        val score: Int,
        val type: String,
    )

    private val terms = listOf("本学期", "上学期", "全部")

    private val grades = listOf(
        Grade("本学期", "计算机组成原理", 3.5, 91, "专业必修"),
        Grade("本学期", "网络安全技术与实践", 2.5, 88, "专业必修"),
        Grade("本学期", "Web程序设计(C)", 3.0, 94, "专业必修"),
        Grade("本学期", "综合英语IV", 3.0, 82, "公共必修"),
        Grade("本学期", "毛泽东思想和中国特色社会主义理论体系概论", 3.0, 79, "公共必修"),
        Grade("本学期", "概率论与数理统计", 3.5, 86, "学科基础"),
        Grade("本学期", "大学体育（网球）", 1.0, 90, "公共必修"),
        Grade("上学期", "数据结构与算法", 4.0, 93, "专业必修"),
        Grade("上学期", "计算机网络", 3.0, 87, "专业必修"),
        Grade("上学期", "线性代数", 3.0, 84, "学科基础"),
        Grade("上学期", "大学英语III", 3.0, 89, "公共必修"),
        Grade("上学期", "操作系统", 3.5, 81, "专业必修"),
    )

    private lateinit var listBox: LinearLayout
    private lateinit var summaryValue: TextView
    private lateinit var creditValue: TextView
    private lateinit var rankValue: TextView
    private val pills = mutableListOf<Pair<AppCompatTextView, String>>()

    override fun pageTitle() = "成绩单"

    override fun pageSubtitle() = "2026-2027 学年第一学期 · 教务系统同步"

    override fun buildContent(container: LinearLayout) {
        container.addView(buildSummary(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("学期", top = 20f))
        container.addView(buildTermRow(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("明细", top = 18f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        selectTerm("本学期")
    }

    // ------------------------------------------------------------ 总览卡

    private fun buildSummary(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@GradesActivity, 0xFF15171C.toInt(), 20f)
        }

        card.addView(TextView(this).apply {
            text = "AVERAGE GPA"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })

        summaryValue = TextView(this).apply {
            text = "0.00"
            textSize = 44f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
            setPadding(0, sdpI(8f), 0, 0)
        }
        card.addView(summaryValue)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(16f), 0, 0)
        }
        card.addView(row, LinearLayout.LayoutParams(MP, WC))

        val statColor = 0x99FFFFFF.toInt()
        val valueColor = 0xFFFFFFFF.toInt()

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(this).apply {
            text = "已修学分"
            mono(10.5f, statColor)
            letterSpacing = 0.1f
        })
        creditValue = TextView(this).apply {
            text = "—"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(valueColor)
            setPadding(0, sdpI(5f), 0, 0)
        }
        left.addView(creditValue)
        row.addView(left, LinearLayout.LayoutParams(0, WC, 1f))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(TextView(this).apply {
            text = "专业排名"
            mono(10.5f, statColor)
            letterSpacing = 0.1f
        })
        rankValue = TextView(this).apply {
            text = "—"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(valueColor)
            setPadding(0, sdpI(5f), 0, 0)
        }
        right.addView(rankValue)
        row.addView(right, LinearLayout.LayoutParams(0, WC, 1f))

        return card
    }

    // ------------------------------------------------------------ 学期切换

    private fun buildTermRow(): View {
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(this@GradesActivity, Ui.color(this@GradesActivity, R.color.seg_track), 13f)
            setPadding(sdpI(4f), sdpI(4f), sdpI(4f), sdpI(4f))
        }
        terms.forEach { term ->
            val pill = AppCompatTextView(this).apply {
                text = term
                textSize = 13.5f
                gravity = Gravity.CENTER
                setPadding(0, sdpI(9f), 0, sdpI(9f))
                isClickable = true
                pressFeedback(0.96f)
                setOnClickListener { selectTerm(term) }
            }
            seg.addView(pill, LinearLayout.LayoutParams(0, WC, 1f))
            pills.add(pill to term)
        }
        return seg
    }

    private fun selectTerm(term: String) {
        pills.forEach { (pill, value) ->
            val on = value == term
            pill.setTextColor(if (on) Pal.onInk(this) else Pal.ink2(this))
            pill.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) Ui.rounded(this, Pal.ink(this), 10f) else null
        }

        val data = if (term == "全部") grades else grades.filter { it.term == term }
        updateSummary(data)
        fillList(data)
    }

    private fun updateSummary(data: List<Grade>) {
        var points = 0.0
        var credits = 0.0
        data.forEach {
            points += gpaOf(it.score) * it.credit
            credits += it.credit
        }
        val gpa = if (credits > 0) points / credits else 0.0
        summaryValue.text = String.format(Locale.US, "%.2f", gpa)
        creditValue.text = String.format(Locale.US, "%.1f", credits)
        rankValue.text = when {
            credits <= 0 -> "—"
            gpa >= 3.7 -> "12 / 156"
            gpa >= 3.3 -> "26 / 156"
            else -> "48 / 156"
        }
    }

    /** 常见的 4.0 制换算，够用且口径透明 */
    private fun gpaOf(score: Int): Double = when {
        score >= 90 -> 4.0
        score >= 85 -> 3.7
        score >= 82 -> 3.3
        score >= 78 -> 3.0
        score >= 75 -> 2.7
        score >= 72 -> 2.3
        score >= 68 -> 2.0
        score >= 64 -> 1.5
        score >= 60 -> 1.0
        else -> 0.0
    }

    private fun fillList(data: List<Grade>) {
        listBox.removeAllViews()
        if (data.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "这个学期还没有出成绩"
                mono(12.5f, Pal.ink3(this@GradesActivity))
                gravity = Gravity.CENTER
                setPadding(0, sdpI(30f), 0, sdpI(30f))
            })
            return
        }

        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        data.forEachIndexed { index, grade ->
            if (index > 0) box.addView(hairline())
            box.addView(gradeRow(grade), LinearLayout.LayoutParams(MP, WC))
        }
        listBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    private fun gradeRow(grade: Grade): View {
        val fail = grade.score < 60
        val high = grade.score >= 90
        val scoreColor = when {
            fail -> 0xFFD64545.toInt()
            high -> Pal.accent(this)
            else -> Pal.ink(this)
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            setOnClickListener {
                toast("${grade.name} · ${grade.type} · 平时 30% / 期末 70%")
            }
            pressFeedback(0.985f)

            addView(LinearLayout(this@GradesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@GradesActivity).apply {
                    text = grade.name
                    textSize = 14.5f
                    setTextColor(Pal.ink(this@GradesActivity))
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@GradesActivity).apply {
                    text = "${grade.type} · ${grade.credit} 学分"
                    mono(10.5f, Pal.ink3(this@GradesActivity))
                    setPadding(0, sdpI(4f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(this@GradesActivity).apply {
                text = grade.score.toString()
                mono(19f, scoreColor, bold = true)
                gravity = Gravity.CENTER_VERTICAL
            })

            addView(TextView(this@GradesActivity).apply {
                text = String.format(Locale.US, "%.1f", gpaOf(grade.score))
                mono(10.5f, Pal.ink4(this@GradesActivity))
                gravity = Gravity.END
                setPadding(sdpI(10f), 0, 0, 0)
            }, LinearLayout.LayoutParams(sdpI(34f), WC))
        }
    }
}

private const val MP = -1
private const val WC = -2
